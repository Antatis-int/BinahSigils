package dev.binah.sigils;

import java.util.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.*;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.*;
import static dev.binah.sigils.BondFrame.*;
import static dev.binah.sigils.Sigils.Kind;

/** Active casts and controls are transient, per world/target/source. Only cooldown deadlines survive logout. */
public final class Bonds {
    private Bonds(){}
    static final String LOCK_LEFT="binah_sigils:closure", CHAIN_LEFT="binah_sigils:snare", LOCK_RIGHT="binah_sigils:prison", CHAIN_RIGHT="binah_sigils:release";
    static final String PILLAR_RIGHT="binah_sigils:pillar_until";
    static final String[] TIMERS={LOCK_LEFT,LOCK_RIGHT,CHAIN_LEFT,CHAIN_RIGHT,Combat.SHOVE,PILLAR_RIGHT};
    static final Map<ServerPlayer,Cast> CASTS=new IdentityHashMap<>();
    private static final Map<LivingEntity,State> TARGETS=new IdentityHashMap<>();
    private static final Map<ServerPlayer,Shield> SHIELDS=new IdentityHashMap<>();
    private static final Map<LivingEntity,Long> IMMUNE=new IdentityHashMap<>();
    private static final List<Close> CLOSURES=new ArrayList<>();
    private static final List<Motion> MOTIONS=new ArrayList<>();
    private static final UUID SLOW=UUID.fromString("72869331-e1f5-484d-9a9a-0a86487c682c");
    private static int serial;
    static int next(){return ++serial;}
    static long now(Entity e){return e.level().getGameTime();}
    static boolean live(ServerPlayer p){return p.isAlive() && !p.isRemoved() && !p.isSpectator() && p.serverLevel().getEntity(p.getUUID())==p;}
    static boolean legal(ServerPlayer p,LivingEntity v){return live(p) && Combat.valid(p,v) && !v.isAlliedTo(p) && !p.isAlliedTo(v);}
    static void register(){
        MinecraftForge.EVENT_BUS.register(Bonds.class);
        MinecraftForge.EVENT_BUS.register(Prisons.class);
        MinecraftForge.EVENT_BUS.register(BondControl.class);
        BondSpells.register();
    }
    static boolean usable(ServerPlayer p,ItemStack stack){return live(p) && p.containerMenu==p.inventoryMenu && !PlayerStun.active(p)
            && p.getMainHandItem()==stack && !p.isUsingItem() && !p.getCooldowns().isOnCooldown(stack.getItem());}
    static int left(ServerPlayer p,String key){return (int)Math.max(0,p.getPersistentData().getLong(key)-now(p));}
    static void timer(ServerPlayer p,String key,int ticks){
        if(ticks<=0)p.getPersistentData().remove(key);else p.getPersistentData().putLong(key,now(p)+ticks);
        timers(p);
    }
    static void timers(ServerPlayer p){
        Net.to(p,new BondFrame(0,TIMER,p.getId(),0,now(p),left(p,LOCK_LEFT),left(p,LOCK_RIGHT),
                new Vec3(left(p,CHAIN_LEFT),left(p,CHAIN_RIGHT),left(p,Combat.SHOVE)),0,0,left(p,PILLAR_RIGHT),LIVE));
    }
    private record Shield(float base,float grant,long end){}
    private static void refund(ServerPlayer user,Arts a){
        var old=SHIELDS.get(user);
        float current=user.getAbsorptionAmount();
        float base=old==null?current:Math.min(old.base,current);
        float grant=a.absorption();
        user.setAbsorptionAmount(base+grant);
        SHIELDS.put(user,new Shield(base,grant,now(user)+100));
        BondCooldown.reduce(user,Sigils.FAIRY.get(),20);
        timer(user,PILLAR_RIGHT,left(user,PILLAR_RIGHT)-20);
        long shove=user.getPersistentData().getLong(Combat.SHOVE);
        if(shove>now(user))user.getPersistentData().putLong(Combat.SHOVE,Math.max(now(user),shove-20));
        timer(user,CHAIN_LEFT,left(user,CHAIN_LEFT)-20);
    }
    private static void unshield(ServerPlayer p){
        Shield shield=SHIELDS.remove(p);
        if(shield!=null){float value=p.getAbsorptionAmount();p.setAbsorptionAmount(Math.max(Math.min(shield.base,value),value-shield.grant));}
    }
    static Vec3 center(LivingEntity e){return e.getBoundingBox().getCenter();}
    static boolean clear(LivingEntity context,Vec3 a,Vec3 b){
        return a.distanceToSqr(b)<1e-7 || context.level().clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,context)).getType()==HitResult.Type.MISS;
    }
    static boolean sees(ServerPlayer p,Vec3 from,LivingEntity target){
        AABB b=target.getBoundingBox();Vec3 c=b.getCenter();
        if(b.contains(from))return true;
        double x=b.getXsize()*.43,y=b.getYsize()*.43,z=b.getZsize()*.43;
        return clear(p,from,c)||clear(p,from,c.add(0,y,0))||clear(p,from,c.add(0,-y,0))
                ||clear(p,from,c.add(x,0,0))||clear(p,from,c.add(-x,0,0))||clear(p,from,c.add(0,0,z))||clear(p,from,c.add(0,0,-z));
    }
    record Aim(LivingEntity target,Vec3 point){}
    static Aim aim(ServerPlayer p,double range,boolean surface){
        Vec3 start=p.getEyePosition(),end=start.add(p.getLookAngle().scale(range));
        var wall=p.level().clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        boolean block=wall.getType()==HitResult.Type.BLOCK;
        if(block)end=wall.getLocation();
        double nearest=start.distanceToSqr(end)+1e-7;
        LivingEntity picked=null;
        for(var v:p.level().getEntitiesOfClass(LivingEntity.class,new AABB(start,end).inflate(.1),t->legal(p,t) && t.isPickable() && t.isAttackable() && !t.isInvulnerable() && (!surface || Combat.autoTarget(p,t)))){
            AABB b=v.getBoundingBox();Vec3 touch=b.contains(start)?start:b.clip(start,end).orElse(null);
            if(touch==null)continue;
            double dist=start.distanceToSqr(touch);
            if(dist<nearest || dist==nearest && picked!=null && v.getId()<picked.getId()){nearest=dist;picked=v;}
        }
        if(picked!=null)return new Aim(picked,picked.onGround()?picked.position().add(0,.04,0):center(picked));
        return surface && block?new Aim(null,end.add(Vec3.atLowerCornerOf(wall.getDirection().getNormal()).scale(.035))):null;
    }
    static final class Cast {
        final int id=next(),slot,total; final ServerPlayer p;final ServerLevel level;final ItemStack stack;final Kind kind;final Arts arts;
        final boolean self; Aim aim; boolean fixed;float yaw;int progress;
        Cast(ServerPlayer p,ItemStack stack,Kind kind,Aim aim){
            this.p=p;this.level=p.serverLevel();this.stack=stack;this.kind=kind;this.arts=Arts.read(stack);this.aim=aim;
            self=kind==Kind.CHAIN && p.isShiftKeyDown();
            if(self){this.aim=new Aim(null,p.position());fixed=true;}
            total=self?Balance.selfTicks():stack.getUseDuration();slot=p.getInventory().selected;yaw=p.getYRot();
        }
        boolean valid(){return live(p)&&p.level()==level && p.isUsingItem() && p.getUsedItemHand()==InteractionHand.MAIN_HAND
                && p.getInventory().selected==slot && p.getMainHandItem()==stack && p.getUseItem()==stack && !PlayerStun.active(p)
                && !BondControl.silent(p) && p.containerMenu==p.inventoryMenu;}
        boolean update(int age){
            if(!valid())return false;
            if(kind==Kind.LOCK){
                aim=aim(p,Balance.prisonRange.get(),true);yaw=p.getYRot();
                if(age>=total && (aim==null||!level.hasChunkAt(net.minecraft.core.BlockPos.containing(aim.point))))return false;
            }else if(self){
                aim=new Aim(null,p.position());yaw=p.getYRot();
            }else if(!fixed){
                aim=aim(p,Balance.sealRange.get(),true);yaw=p.getYRot();
                if(age>=Balance.markAt()){
                    if(aim==null || !reachable())return false;
                    fixed=true;
                }
            }else if(aim.target!=null){
                var target=aim.target;
                if(!tracked(target))return false;
                aim=new Aim(target,target.onGround()?target.position():center(target));
            }
            boolean changed=age!=progress;
            progress=age;
            if(changed && (age%2==0 || age==total-1))signal(null,LIVE);
            return true;
        }
        boolean tracked(LivingEntity target){
            return target.level()==level && legal(p,target) && Combat.autoTarget(p,target)
                    && target.isAttackable() && !target.isInvulnerable() && level.getEntity(target.getUUID())==target;
        }
        boolean reachable(){
            if(aim==null || !level.hasChunkAt(net.minecraft.core.BlockPos.containing(aim.point)))return false;
            if(self)return true;
            if(fixed && aim.target!=null)return tracked(aim.target);
            var eye=p.getEyePosition();return eye.distanceToSqr(aim.point)<=Balance.sealRange.get()*Balance.sealRange.get()+.0001 && clear(p,eye,aim.point);
        }
        void signal(ServerPlayer viewer,int reason){
            var f=new BondFrame(id,kind==Kind.LOCK?AIM:PREVIEW,p.getId(),aim==null||aim.target==null?0:aim.target.getId(),now(p),progress,total,
                    aim==null?p.position():aim.point,yaw,(float)(kind==Kind.LOCK?arts.fieldRadius():arts.sealRadius()),self?3:aim==null?0:fixed?2:1,reason);
            if(viewer!=null)Net.to(viewer,f);else Net.follow(p,f);
        }
    }
    static InteractionResultHolder<ItemStack> start(Player user,ItemStack stack,Kind kind){
        if(user.level().isClientSide){user.startUsingItem(InteractionHand.MAIN_HAND);return InteractionResultHolder.consume(stack);}
        if(!(user instanceof ServerPlayer p))return InteractionResultHolder.fail(stack);
        if(!usable(p,stack) || left(p,kind==Kind.LOCK?LOCK_RIGHT:CHAIN_RIGHT)>0)return reject(p,stack,kind);
        boolean lock=kind==Kind.LOCK;
        var aim=!lock && p.isShiftKeyDown()?null:aim(p,lock?Balance.prisonRange.get():Balance.sealRange.get(),true);
        if(lock && aim==null)return reject(p,stack,kind);
        p.startUsingItem(InteractionHand.MAIN_HAND);
        if(!p.isUsingItem() || p.getUseItem()!=stack)return reject(p,stack,kind);
        var cast=new Cast(p,stack,kind,aim);CASTS.put(p,cast);cast.signal(null,LIVE);
        
        return InteractionResultHolder.consume(stack);
    }
    private static InteractionResultHolder<ItemStack> reject(ServerPlayer p,ItemStack stack,Kind kind){
        Net.to(p,new BondFrame(0,kind==Kind.LOCK?AIM:PREVIEW,p.getId(),0,now(p),0,0,p.position(),0,0,0,CANCEL));
        return InteractionResultHolder.fail(stack);
    }
    public static void cancel(ServerPlayer p){var cast=CASTS.remove(p);if(cast!=null && !p.isRemoved())cast.signal(null,CANCEL);}
    static void finish(ServerPlayer p,ItemStack stack){
        var c=CASTS.get(p);
        if(c==null||c.stack!=stack||!c.valid()||p.getUseItemRemainingTicks()>0 || c.progress<c.total-1 || !c.update(c.total)
                || (c.kind==Kind.CHAIN && (!c.fixed || !c.reachable()))){cancel(p);return;}
        CASTS.remove(p);c.signal(null,FINISH);
        if(c.kind==Kind.LOCK)Prisons.open(c);else release(c);
    }
    public static boolean checkCharge(LivingEntity actor){
        if(!(actor instanceof ServerPlayer p))return true;
        var cast=CASTS.get(p);
        if(cast==null)return !Sigils.bond(p.getUseItem());
        if(cast.update(p.getTicksUsingItem()))return true;
        cancel(p);return false;
    }
    static void attack(ServerPlayer p,ItemStack stack,Kind kind){
        boolean lock=kind==Kind.LOCK;String key=lock?LOCK_LEFT:CHAIN_LEFT;
        if(!live(p)||p.isUsingItem()||p.containerMenu!=p.inventoryMenu||left(p,key)>0 || PlayerStun.active(p))return;
        var arts=Arts.read(stack);var aimed=lock?aim(p,arts.leftRange(kind),false):snareAim(p,arts.leftRange(kind));
        if(BondControl.deny(p,"attack"))return;
        FairyActions.attempt(p,"attack");
        if(lock){
            if(aimed!=null)close(p,aimed.target,arts);
            return;
        }
        int duration=BondCooldown.custom(p,arts.cooldown(Balance.snareCooldown.get()));
        timer(p,key,duration);
        p.swing(InteractionHand.MAIN_HAND,true);Net.hand(p,Net.HAND_CHAIN);
        if(aimed==null)return;
        var v=aimed.target;
        impact(p,v,TETHER,10);
        strikes.add(new Strike(p,v,arts,null,TETHER,now(p)+TETHER_TRAVEL));
    }
    private static Aim snareAim(ServerPlayer p,double range){
        Aim direct=aim(p,range,false);
        if(direct!=null)return direct;
        Vec3 start=p.getEyePosition(),dir=p.getLookAngle().normalize();
        Vec3 end=p.level().clip(new ClipContext(start,start.add(dir.scale(range)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getLocation();
        double len=start.distanceTo(end),r=Balance.snareRadius.get();
        LivingEntity nearest=null;double best=Double.POSITIVE_INFINITY;
        for(var v:p.level().getEntitiesOfClass(LivingEntity.class,new AABB(start,end).inflate(r),v->legal(p,v)&&v.isPickable()&&v.isAttackable()&&!v.isInvulnerable())){
            AABB box=v.getBoundingBox();double along=box.getCenter().subtract(start).dot(dir);
            double extent=.5*(Math.abs(dir.x)*box.getXsize()+Math.abs(dir.y)*box.getYsize()+Math.abs(dir.z)*box.getZsize());
            if(along+extent<0||along-extent>len)continue;
            Vec3 axis=start.add(dir.scale(Math.max(0,Math.min(len,along)))),point=FairyArts.closest(axis,box);
            if(point.distanceToSqr(axis)>r*r||!clear(p,start,point))continue;
            double d=v.distanceToSqr(start);
            if(d<best||d==best&&nearest!=null&&v.getId()<nearest.getId()){nearest=v;best=d;}
        }
        return nearest==null?null:new Aim(nearest,center(nearest));
    }
    private static void snareHit(ServerPlayer p,LivingEntity v,Arts arts){
        if(!FairyActions.shoveHit(v,p,arts.damage(Balance.snareDamage.get()),arts,Balance.Attack.SNARE))return;
        sound(p,center(v),SigilSounds.CHAIN);
        if(!legal(p,v))return;
        Combat.chainStun(v,p,Balance.snareStun.get());
        Mark mark=snare(p,v,arts,arts.snareDuration(v instanceof Player),false);
        if(mark!=null)BondControl.interrupt(v);
    }
    static void sound(ServerPlayer caster,Vec3 at,net.minecraftforge.registries.RegistryObject<net.minecraft.sounds.SoundEvent> s){
        var level=caster.serverLevel();
        if(caster.connection!=null)caster.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundEntityPacket(s.getHolder().orElseThrow(),net.minecraft.sounds.SoundSource.PLAYERS,caster,.25f,1,level.random.nextLong()));
        level.playSound(caster,at.x,at.y,at.z,s.get(),net.minecraft.sounds.SoundSource.PLAYERS,.4f,1);
    }
    private record Close(ServerPlayer p,LivingEntity target,ServerLevel level,long when,Arts arts){}
    private static void close(ServerPlayer p,LivingEntity v,Arts a){
        if(!legal(p,v)||!FairyActions.hitWithBacklash(v,p,a.damage(Balance.lockDamage.get(),Stat.D03),1))return;
        timer(p,LOCK_LEFT,BondCooldown.custom(p,a.cooldown(Balance.lockCooldown.get())));
        p.swing(InteractionHand.MAIN_HAND,true);refund(p,a);sound(p,center(v),SigilSounds.LOCK); Net.hand(p,Net.HAND_CLOSE);
        impact(p,v,CLOSE,10);
        if(!legal(p,v))return;
        FairyActions.markHit(v,p,2,a,Balance.Attack.LOCK);
        if(!legal(p,v))return;
        CLOSURES.add(new Close(p,v,p.serverLevel(),now(p)+6,a));
        Mark m=put(p,v,LOCK,a.lockDuration(v instanceof Player),a);
        if(m!=null){BondCooldown.enter(v);combine(m);}
    }
    private static final int BOUND=30, MUTE=31;
    private static void bind(ServerPlayer p,LivingEntity v,Arts a){put(p,v,BOUND,Balance.bindTicks.get(),a);}
    static void impact(ServerPlayer p,LivingEntity v,int type,int duration){
        Net.follow(v,new BondFrame(next(),type,p.getId(),v.getId(),now(v),0,duration,center(v),p.getYRot(),0,0,LIVE));
    }
    static final class Mark {
        final int id,type;final ServerPlayer p;final LivingEntity v;final ServerLevel level;final long start;long end;
        final Vec3 at;final float yaw;final double radius;final Arts a;final boolean resist;
        Prisons.Field joint;int stacks=1;double groundDrop;boolean ready,combined,ended;int cracks;
        Mark(ServerPlayer p,LivingEntity v,int type,int ticks,Arts arts,Cast cast){
            this(p,v,type,ticks,arts,cast==null?next():cast.id,cast==null?center(v):cast.aim.point,
                    cast==null?p.getYRot():cast.yaw,cast==null?0:arts.sealRadius());
        }
        Mark(ServerPlayer p,LivingEntity v,int type,int ticks,Arts arts,int id,Vec3 at,float yaw,double radius){
            this.p=p;this.v=v;this.type=type;this.level=p.serverLevel();a=arts;start=now(v);end=start+ticks;
            this.at=at;this.yaw=yaw;this.radius=radius;this.id=id;
            ready=type==SNARE||seal();resist=seal() && IMMUNE.getOrDefault(v,0L)>start;
        }
        boolean seal(){return type==MAIN||type==GATE;}
        MobEffect effect(){return switch(type){case LOCK->Sigils.LOCKDOWN.get();case SNARE->Sigils.SNARE.get();case BOUND->Sigils.BIND.get();case MUTE->Sigils.SILENCE.get();default->Sigils.SEAL.get();};}
        boolean valid(){return !ended && p.level()==level && v.level()==level && legal(p,v) && (!seal()||Combat.autoTarget(p,v)) && v.hasEffect(effect());}
        void signal(ServerPlayer viewer,int reason){
            if(type==BOUND||type==MUTE)return;
            // Negative value carries the joint pulse period. Original and supplemental
            // chains share the same visual clock even when they hit on different ticks.
            long epoch=joint==null?start:joint.joined;
            var f=new BondFrame(id,type,p.getId(),v.getId(),now(v),(int)(now(v)-epoch),(int)(end-epoch),at,yaw,(float)radius,joint==null?cracks:-joint.interval,reason);
            if(viewer!=null)Net.to(viewer,f);else Net.follow(v,f);
        }
        boolean inside(){if(joint!=null)return joint.active()&&joint.holds(v);Vec3 d=v.position().subtract(at);return d.horizontalDistanceSqr()<=radius*radius+1e-6 && d.y>=-Balance.sealHeight.get()-groundDrop-1.e-6 && d.y<=Balance.sealHeight.get()+1.e-6;}
        int age(){return (int)(now(v)-start);}
        boolean root(){return seal()&&!resist && age()<(v instanceof Player?40:100);}
        boolean blockWarp(){return seal()&&!resist && age()<(v instanceof Player?80:end-start);}
        int slow(){return switch(type){case BOUND->a.bindPercent();case SNARE->Balance.snareSlow.get();case MAIN,GATE-> !resist&&!root() && blockWarp()?40:0;default->0;};}
        boolean matches(int k){return k==type || k==MAIN && seal();}
    }
    static final class State {
        final List<Mark> list=new ArrayList<>();
        long nextMelee,nextRanged,blocked=-1,shot=-1,melee=-1;
        int slow,flags;boolean activeLock;
    }
    static State state(LivingEntity v){return TARGETS.get(v);}
    static boolean has(LivingEntity v,int type){var s=state(v);if(s==null)return false;for(var m:s.list)if(m.matches(type)&&m.valid() && now(v)<m.end)return true;return false;}
    static boolean muted(LivingEntity v){return has(v,MUTE);}
    static boolean root(LivingEntity v){var s=state(v);if(s!=null)for(var m:s.list)if(m.root()&&m.valid())return true;return false;}
    static boolean warp(LivingEntity v){var s=state(v);if(s!=null)for(var m:s.list)if(m.blockWarp()&&m.valid())return true;return false;}
    static Mark nextCut(LivingEntity v){
        var s=state(v);if(s==null)return null;
        Mark result=null;
        for(var m:s.list)if(m.ready && now(v)<m.end && m.valid() && (result==null
                || m.type==SNARE&&result.type!=SNARE || m.seal()==result.seal()&&m.end<result.end))result=m;
        return result;
    }
    static void cut(Mark mark){
        if(!mark.ready||!mark.valid())return;
        mark.ready=false;var v=mark.v;var p=mark.p;
        State s=state(v);s.blocked=now(v);
        if(!mark.seal()){
            if(--mark.stacks==0)remove(mark,CLEAR);
            else {mark.ready=true;showSnare(v,s);}
        }
        impact(p,v,CUT,7);
        if(!mark.seal())Combat.damage(v,p,mark.a.damage(Balance.interruptDamage.get(),Stat.E03));
    }
    // Rebuild a single amplifier, avoiding vanilla's hidden weaker effect on a downgrade.
    private static void showSnare(LivingEntity v,State s){
        int count=0;long end=0;
        for(var m:s.list)if(m.type==SNARE&&!m.ended&&m.end>now(v)){
            count+=m.stacks;end=Math.max(end,m.end);
        }
        if(count>0&&v.isAlive()&&!v.isRemoved())v.forceAddEffect(new MobEffectInstance(Sigils.SNARE.get(),
                (int)(end-now(v))+2,count-1,false,false,true),null);
    }
    private static Mark snare(ServerPlayer p,LivingEntity v,Arts a,int ticks,boolean extend){
        if(!legal(p,v))return null;
        var s=state(v);Mark old=null;int total=0;
        if(s!=null)for(var m:s.list)if(m.type==SNARE&&m.valid()&&now(v)<m.end){
            total+=m.stacks;if(m.p==p)old=m;
        }
        if(old==null && total>=Balance.snareCap.get()){
            // At the shared cap, extend an existing stack without transferring its owner.
            if(!extend)return null;
            for(var x:s.list)if(x.type==SNARE&&x.valid()&&now(v)<x.end&&(old==null||x.end>old.end))old=x;
        }
        if(old==null){
            var created=put(p,v,SNARE,ticks,a);
            if(created!=null&&total>0)showSnare(v,state(v));
            return created;
        }
        if(!v.canBeAffected(new MobEffectInstance(Sigils.SNARE.get(),ticks)))return null;
        if(extend&&total<Balance.snareCap.get())old.stacks++;
        old.end=extend?Math.min(now(v)+1000000000L,old.end+ticks):Math.max(old.end,now(v)+ticks);
        showSnare(v,s);old.signal(null,LIVE);return old;
    }
    private static Mark put(ServerPlayer p,LivingEntity v,int type,int ticks,Arts a){return add(new Mark(p,v,type,ticks,a,null));}
    private static Mark add(Mark m){
        var v=m.v;if(!legal(m.p,v))return null;
        State s=state(v);
        Mark old=null;
        if(s!=null)for(var x:List.copyOf(s.list))if(x.effect()==m.effect() && x.p==m.p){
            if(!x.valid()||now(v)>=x.end)remove(x,CLEAR);else old=x;
        }
        // An extra two ticks keep vanilla's entity tick from expiring the marker before the final server pulse.
        var effect=new MobEffectInstance(m.effect(),(int)(m.end-now(v))+2,0,false,false,true);
        if(!v.canBeAffected(effect))return null;
        v.addEffect(effect,m.p);
        if(!v.hasEffect(m.effect()) || !legal(m.p,v))return null;
        s=TARGETS.computeIfAbsent(v,x->new State());
        if(old!=null && !old.ended && m.type==LOCK){old.end=Math.max(old.end,m.end);old.signal(null,LIVE);return old;}
        if(m.type==LOCK)for(var existing:s.list)if(existing.type==LOCK)m.cracks=Math.max(m.cracks,existing.cracks);
        s.list.add(m);
        if(old!=null)remove(old,CLEAR);
        m.signal(null,LIVE);refresh(v,s);
        return m;
    }
    private static void refresh(LivingEntity v,State s){
        int slow=0,flags=0;
        for(var mark:s.list){
            if(!mark.valid())continue;
            slow=Math.max(slow,mark.slow());
            if(mark.root())flags|=1;
            if(mark.blockWarp())flags|=2;
            if(mark.type==MUTE)flags|=4;
            if(mark.type==LOCK)flags|=8;
        }
        if((flags&8)==0 && s.activeLock){s.activeLock=false;s.nextMelee=s.nextRanged=0;BondSpells.unlock(v);}
        if(s.slow!=slow){
            for(var attr:List.of(Attributes.MOVEMENT_SPEED,Attributes.FLYING_SPEED)){
                var inst=v.getAttribute(attr);if(inst==null)continue;
                inst.removeModifier(SLOW);
                if(slow>0)inst.addTransientModifier(new AttributeModifier(SLOW,"Sigil restraint",-slow/100d,AttributeModifier.Operation.MULTIPLY_TOTAL));
            }
            s.slow=slow;
        }
        if(flags!=s.flags){int prev=s.flags;s.flags=flags;control(v,null,flags);if(((prev^flags)&8)!=0)BondControl.changed(v);}
        if(s.list.isEmpty())TARGETS.remove(v,s);
    }
    static void control(LivingEntity v,ServerPlayer viewer,int flags){
        var f=new BondFrame(0,CONTROL,0,v.getId(),now(v),0,0,v.position(),0,0,flags,LIVE);
        if(viewer!=null)Net.to(viewer,f);else Net.follow(v,f);
    }
    private static void remove(Mark m,int reason){
        if(m.ended)return;
        m.ended=true;State s=state(m.v);if(s==null)return;
        s.list.remove(m);
        if(!m.v.isRemoved())m.signal(null,reason);
        if(m.joint!=null)Combat.endJoint(m);
        if(m.seal() && m.v.isAlive() && !m.v.isRemoved())IMMUNE.put(m.v,now(m.v)+60);
        if(s.list.stream().noneMatch(x->x.effect()==m.effect()))m.v.removeEffect(m.effect());
        if(m.type==SNARE&&m.v.hasEffect(Sigils.SNARE.get()))showSnare(m.v,s);
        refresh(m.v,s);
    }
    private static void release(Cast c){
        var p=c.p; var level=c.level; Vec3 at=c.aim.point; var a=c.arts;
        timer(p,CHAIN_RIGHT,BondCooldown.custom(p,Balance.sealCooldown.get())); Net.hand(p,Net.HAND_RELEASE);sound(p,at,SigilSounds.CHAIN);
        Net.follow(p,new BondFrame(c.id,RELEASE,p.getId(),0,now(p),0,14,at,c.yaw,(float)a.sealRadius(),c.self?3:0,LIVE));
        double r=a.sealRadius();Vec3 from=at.add(0,.18,0);
        var targets=level.getEntitiesOfClass(LivingEntity.class,new AABB(at,at).inflate(r+1,Balance.sealHeight.get()+1,r+1),v->{
            Vec3 d=v.position().subtract(at);
            return d.horizontalDistanceSqr()<=r*r && Math.abs(d.y)<=Balance.sealHeight.get() && Combat.autoTarget(p,v) && !v.isInvulnerable()
                    && v.isAttackable();
        });
        targets.sort(Comparator.comparingInt((LivingEntity v)->v==c.aim.target?0:1).thenComparingDouble(v->v.distanceToSqr(at)).thenComparingInt(Entity::getId));
        int remaining=c.self?a.chainBudget():a.sealCount();boolean first=!c.self;
        for(LivingEntity v:targets){
            if(remaining==0)break;
            if(!sees(p,from,v))continue;
            int role=first?MAIN:GATE;
            first=false;remaining--;
            Net.follow(v,new BondFrame(c.id,role,p.getId(),v.getId(),now(p),0,STRIKE_TICKS,at,c.yaw,(float)r,0,LIVE));
            strikes.add(new Strike(p,v,a,c,role,now(p)+DESCENT));
        }
    }
    // Lock the target at launch. Only a confirmed contact creates a mark or applies damage.
    private record Strike(ServerPlayer p,LivingEntity v,Arts arts,Cast cast,int role,long due){
        void hit(){
            if(!legal(p,v)||!v.isAttackable()||v.isInvulnerable())return;
            if(role==TETHER){
                double range=arts.leftRange(Kind.CHAIN);
                Vec3 eye=p.getEyePosition();
                if(FairyArts.closest(eye,v.getBoundingBox()).distanceToSqr(eye)<=range*range&&sees(p,eye,v))snareHit(p,v,arts);
                return;
            }
            Vec3 at=cast.aim.point,d=v.position().subtract(at);
            if(!Combat.autoTarget(p,v)||Math.abs(d.y)>Balance.sealHeight.get()||d.horizontalDistanceSqr()>arts.sealRadius()*arts.sealRadius()
                    ||!sees(p,at.add(0,.18,0),v)||!Combat.damage(v,p,arts.damage(role==MAIN?Balance.mainHit.get():Balance.otherHit.get())))return;
            if(!legal(p,v))return;
            FairyActions.markHit(v,p,2,arts,role==MAIN?Balance.Attack.MAIN_HIT:Balance.Attack.OTHER_HIT);
            if(!legal(p,v))return;
            // Inspect navigation and descent before the AI stop can change either.
            land(v);
            if(!legal(p,v))return;
            Combat.chainStun(v,p,Balance.sealStun.get(),cast.id);
            Mark mark=add(new Mark(p,v,role,Balance.sealDuration.get(),arts,cast));
            if(mark!=null){
                mark.groundDrop=Math.max(0,at.y-Balance.sealHeight.get()-v.getY());
                Prisons.link(mark);combine(mark);if(mark.valid())BondControl.interrupt(v);
            }
        }
    }
    static void extendSeal(Mark m){
        int left=(int)(m.end-now(m.v));
        m.v.addEffect(new MobEffectInstance(m.effect(),left+2,0,false,false,true),m.p);
        Combat.holdJoint(m);
        m.signal(null,LIVE);
    }
    static void supplement(Prisons.Field f,LivingEntity v){
        ServerPlayer p=f.owner;Arts arts=f.chainArts;
        if(!legal(p,v)||!Combat.damage(v,p,arts.damage(Balance.otherHit.get()))||!legal(p,v))return;
        FairyActions.markHit(v,p,2,arts,Balance.Attack.OTHER_HIT);
        if(!legal(p,v)||!f.active()||!f.holds(v))return;
        land(v);
        if(!legal(p,v)||!f.active()||!f.holds(v))return;
        Mark m=new Mark(p,v,GATE,(int)(f.end-now(v)),arts,f.id,f.shape.center(),f.yaw,f.shape.radius());
        m.joint=f;
        if(add(m)!=null){
            Combat.holdJoint(m);
            combine(m);if(m.valid())BondControl.interrupt(v);
        }
    }
    // Some hybrid flyers use ground controls and gravity during descent or while AI is disabled.
    private static final net.minecraft.tags.TagKey<EntityType<?>> HYBRID_FLYERS=net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ENTITY_TYPE,Sigils.id("seal_flyers"));
    // Move through the collision solver. Never change the mob's gravity or flight abilities.
    private static void land(LivingEntity v){
        if(v.onGround()||v.isPassenger()||v.isInWaterOrBubble()||v.isInLava())return;
        boolean descending=v instanceof Mob && !v.onClimbable() && v.getDeltaMovement().y < -1.0e-4;
        if(!(descending || v.getType().is(HYBRID_FLYERS) || v instanceof FlyingMob || v instanceof net.minecraft.world.entity.animal.FlyingAnimal || v.isNoGravity() || v.isFallFlying()
                || v instanceof Player player && player.getAbilities().flying
                || v instanceof Mob mob && (mob.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.FlyingPathNavigation
                || mob.getMoveControl() instanceof net.minecraft.world.entity.ai.control.FlyingMoveControl)
                || v.getAttribute(Attributes.FLYING_SPEED)!=null || v.getType()==EntityType.BLAZE
                || v.getType()==EntityType.WITHER || v.getType()==EntityType.ENDER_DRAGON))return;
        Vec3 feet=v.position();
        var hit=v.level().clip(new ClipContext(feet.add(0,.001,0),feet.add(0,-Balance.landDistance.get()-.001,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,v));
        double drop=feet.y-hit.getLocation().y;
        if(Balance.landDistance.get()<=0 || hit.getType()!=HitResult.Type.BLOCK || drop<=0 || drop>Balance.landDistance.get()+.00001)return;
        v.fallDistance=0;
        if(v.isFallFlying() && v instanceof Player player)player.stopFallFlying();
        // Include the full hitbox: a wing or shoulder may intersect a ledge before the center ray.
        Vec3 step=new Vec3(0,-drop-.0001,0);
        Vec3 safe=Entity.collideBoundingBox(v,step,v.getBoundingBox(),v.level(),List.of());
        v.move(MoverType.SELF,safe);
        v.setDeltaMovement(v.getDeltaMovement().multiply(1,0,1));v.fallDistance=0;v.hurtMarked=true;
        if(v instanceof ServerPlayer player)player.connection.teleport(v.getX(),v.getY(),v.getZ(),v.getYRot(),v.getXRot());
    }
    private static final List<Strike> strikes=new ArrayList<>();
    private static void combine(Mark latest){
        var v=latest.v;var s=state(v);if(s==null)return;
        for(var other:List.copyOf(s.list)){
            if(other.p!=latest.p || now(v)>=other.end || !other.valid() || !latest.valid())continue;
            Mark seal=latest.seal()?latest:other;
            if(!seal.seal() || (latest.seal()?other:latest).type!=LOCK || seal.combined)continue;
            seal.combined=true;
            if(Combat.damage(v,latest.p,(float)(v.getMaxHealth()*Balance.combinePercent.get()/100)) && seal.valid()){
                FairyActions.trigger(v,latest.p);
                if(!seal.valid())return;
                impact(latest.p,v,COMBINE,12);
                put(latest.p,v,MUTE,v instanceof Player?15:20,Arts.EMPTY);
                BondControl.silenceCast(v);
            }
        }
    }
    static void direct(ServerPlayer p,LivingEntity v,Set<LivingEntity> splash){
        var s=state(v);if(s==null||!legal(p,v))return;
        for(var m:List.copyOf(s.list)){
            if(m.type!=LOCK||!m.valid()||m.cracks>=3||now(v)>=m.end)continue;
            int count=++m.cracks;m.signal(null,LIVE);
            if(count==1){
                double r=m.a.fractureRadius();Vec3 at=center(v);
                impact(p,v,FRACTURE,8);Combat.damage(v,p,Balance.fractureDamage.get().floatValue());
                for(var t:p.level().getEntitiesOfClass(LivingEntity.class,new AABB(at,at).inflate(r))){
                    if(t!=v && Combat.autoTarget(p,t) && t.getBoundingBox().distanceToSqr(at)<=r*r && sees(p,at,t) && splash.add(t))Combat.damage(t,p,Balance.fractureSplash.get().floatValue());
                }
            }else if(count==3){impact(p,v,SNAP,8);FairyActions.trigger(v,p);FairyActions.markHit(v,p,2,m.a,Balance.Attack.SNAP);}
            // One progress counter per locked victim, even when several owners refresh it.
            for(var other:s.list)if(other.type==LOCK && other!=m){other.cracks=count;other.signal(null,LIVE);}
            break;
        }
    }
    static final class Motion {
        final Mark mark;final Object key;final Vec3 start;final boolean carry;long last;boolean broken,wall;
        Motion(Mark m,Object key,Vec3 start,boolean carry){this.mark=m;this.key=key;this.start=start;this.carry=carry;last=now(m.v);}
    }
    static void pushed(LivingEntity v,ServerPlayer p,Object key){
        MOTIONS.removeIf(x->x.mark.v==v && !x.carry);
        var s=state(v);if(s==null)return;
        for(var m:s.list)if(m.seal() && m.p==p && m.valid())MOTIONS.add(new Motion(m,key,v.position(),false));
    }
    static void cancelPush(LivingEntity v){MOTIONS.removeIf(x->x.mark.v==v && !x.carry);}
    static void moved(LivingEntity v,LivingEntity source,Object key,Vec3 start,boolean wall,boolean carry){
        if(!(source instanceof ServerPlayer p) || !legal(p,v))return;
        var s=state(v);
        if(carry && s!=null)for(var m:s.list)if(m.seal() && m.p==p && m.valid() && MOTIONS.stream().noneMatch(x->x.mark==m&&x.key==key))
            MOTIONS.add(new Motion(m,key,start,true));
        for(var move:List.copyOf(MOTIONS)){
            Mark m=move.mark;if(m.v!=v||m.p!=p||move.key!=key||move.wall)continue;
            move.last=now(v);
            Vec3 delta=v.position().subtract(move.start);
            double d=carry?delta.lengthSqr():delta.horizontalDistanceSqr();
            if(!move.broken && (wall||d>=Balance.breakDistance.get()*Balance.breakDistance.get()) && m.valid()){
                move.broken=true;finishMark(m,true);
            }
            if(move.broken && wall && legal(p,v) && Combat.autoTarget(p,v)){
                move.wall=true;Combat.damage(v,p,m.a.damage(Balance.breakWallDamage.get(),Stat.E08));impact(p,v,WALL,9);
            }
        }
    }
    private static void finishMark(Mark m,boolean early){
        if(!m.valid())return;
        boolean linked=Prisons.linked(m);
        remove(m,early?BREAK:FINISH);
        if(Combat.damage(m.v,m.p,m.a.damage(m.type==MAIN?Balance.mainFinish.get():Balance.otherFinish.get(),Stat.E07)) && legal(m.p,m.v)){
            if(linked)FairyActions.trigger(m.v,m.p);
            int layers=(early?2:0)+(linked?2:0);
            if(layers>0 && legal(m.p,m.v))FairyActions.markHit(m.v,m.p,layers,m.a,early?Balance.Attack.BREAK_CHAIN:Balance.Attack.FINISH);
        }
    }
    private static void advance(Mark m){
        if(m.ended)return;
        if(!m.valid()){remove(m,CLEAR);return;}
        int age=m.age();
        if(m.seal()){
            long t=now(m.v);
            if(t<m.end&&m.joint==null)Prisons.link(m);
            if(!m.inside() && (m.joint!=null || !(m.v instanceof Player) || age>=80 || m.resist)){
                if(MOTIONS.stream().noneMatch(x->x.mark==m && t-x.last<=1)){remove(m,CLEAR);return;}
            }
            boolean joint=m.joint!=null;
            int duration=(int)(m.end-m.start);
            int quarter=age*4/duration;
            boolean pulse=joint ? t>m.joint.joined && (t-m.joint.joined)%m.joint.interval==0
                    : age<duration && age==((2*quarter+1)*duration+4)/8;
            if(pulse){
                double base=m.type==MAIN?Balance.mainPulse.get():Balance.otherPulse.get();
                float damage=m.a.damage(base*(joint?Balance.jointMultiplier.get():1),Stat.E06);
                if(Combat.damage(m.v,m.p,damage)&&m.valid()){
                    FairyActions.markHit(m.v,m.p,1,m.a,m.type==MAIN?Balance.Attack.MAIN_PULSE:Balance.Attack.OTHER_PULSE);
                    if(joint&&m.valid()&&snare(m.p,m.v,m.a,Balance.snareExtension.get(),true)!=null){
                        // After conversion only the visible stacks should cancel actions.
                        m.ready=false;
                        BondControl.interrupt(m.v);
                    }
                }
            }
            if(t>=m.end){finishMark(m,false);return;}
        }
        if(now(m.v)>=m.end)remove(m,CLEAR);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void tick(TickEvent.ServerTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        for(var c:List.copyOf(CASTS.values())){
            if(!c.valid() || !c.update(c.p.getTicksUsingItem())){cancel(c.p);if(c.p.getUseItem()==c.stack)c.p.stopUsingItem();}
            else if(c.self && c.progress>=c.total){
                // Use effective vanilla ticks so Lockdown slows either cast mode identically.
                CASTS.remove(c.p);c.signal(null,FINISH);c.p.stopUsingItem();release(c);
            }
        }
        for(var s:List.copyOf(strikes))if(now(s.p)>=s.due && strikes.remove(s))s.hit();
        for(var c:List.copyOf(CLOSURES))if(now(c.p)>=c.when && CLOSURES.remove(c) && now(c.p)==c.when && c.p.level()==c.level && legal(c.p,c.target)){
            if(Combat.damage(c.target,c.p,c.arts.damage(Balance.claspDamage.get(),Stat.D03)) && legal(c.p,c.target)){
                FairyActions.markHit(c.target,c.p,1,c.arts,Balance.Attack.CLASP);bind(c.p,c.target,c.arts);impact(c.p,c.target,CLASP,7);
            }
        }
        for(var v:List.copyOf(TARGETS.keySet())){
            var s=state(v);if(s==null)continue;
            for(var mark:List.copyOf(s.list))advance(mark);
            if(state(v)==s){
                refresh(v,s);
                if(s.flags!=0 && (now(v)+v.getId())%100==0)control(v,null,s.flags);
            }
        }
        for(var e:List.copyOf(SHIELDS.keySet()))if(!live(e)||SHIELDS.get(e).end<=now(e))unshield(e);
        IMMUNE.entrySet().removeIf(e->now(e.getKey())>=e.getValue());
        MOTIONS.removeIf(x->!legal(x.mark.p,x.mark.v) || x.wall || (!x.broken&&x.mark.ended) || now(x.mark.v)-x.last>(x.carry?0:1));
        Prisons.tick();
        BondControl.tick();
    }
    @SubscribeEvent public static void track(PlayerEvent.StartTracking event){
        if(!(event.getEntity() instanceof ServerPlayer p) || !(event.getTarget() instanceof LivingEntity v))return;
        var s=state(v);if(s!=null){control(v,p,s.flags);for(var m:s.list)m.signal(p,LIVE);}
        var cast=CASTS.get(v);if(cast!=null)cast.signal(p,LIVE);
        if(v.isUsingItem())BondControl.syncUse(v,p);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event){if(event.getEntity() instanceof ServerPlayer p)timers(p);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent event){if(event.getEntity() instanceof ServerPlayer p)timers(p);}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event){if(event.getEntity() instanceof ServerPlayer p)timers(p);}
    @SubscribeEvent public static void clone(PlayerEvent.Clone event){
        for(String k:TIMERS){long end=event.getOriginal().getPersistentData().getLong(k);if(end>now(event.getEntity()))event.getEntity().getPersistentData().putLong(k,end);}
    }
    static void clear(LivingEntity v){
        if(v instanceof ServerPlayer p){cancel(p);unshield(p);Prisons.drop(p);}
        strikes.removeIf(s->s.p==v||s.v==v);
        CLOSURES.removeIf(c->c.p==v||c.target==v);MOTIONS.removeIf(x->x.mark.v==v||x.mark.p==v);
        IMMUNE.remove(v);BondControl.clear(v);BondCooldown.clear(v);
        if(v instanceof ServerPlayer){
            for(var s:List.copyOf(TARGETS.values()))for(var m:List.copyOf(s.list))if(m.p==v || m.v==v)remove(m,CLEAR);
        }else{var s=state(v);if(s!=null)for(var m:List.copyOf(s.list))remove(m,CLEAR);}
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent e){if(!e.getLevel().isClientSide && e.getEntity() instanceof LivingEntity v)clear(v);}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e){if(!e.getEntity().level().isClientSide)clear(e.getEntity());}
    @SubscribeEvent public static void join(EntityJoinLevelEvent e){
        if(e.getLevel().isClientSide || !(e.getEntity() instanceof LivingEntity v) || TARGETS.containsKey(v))return;
        if(e.loadedFromDisk() || v instanceof Player)for(var k:List.of(Sigils.BIND,Sigils.SNARE,Sigils.SEAL,Sigils.LOCKDOWN,Sigils.SILENCE))v.removeEffect(k.get());
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent e){CASTS.clear();TARGETS.clear();SHIELDS.clear();IMMUNE.clear();strikes.clear();CLOSURES.clear();MOTIONS.clear();BondControl.stop();BondCooldown.stop();Prisons.stop();}
}



