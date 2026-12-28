package dev.binah.sigils;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.*;
import static dev.binah.sigils.Bonds.*;
import static dev.binah.sigils.PrisonFrame.*;

/** Server-owned fields. The only persisted value is the item-independent cooldown. */
public final class Prisons {
    private static final List<Field> fields=new ArrayList<>();
    static final class Field {
        final ServerPlayer owner;final ServerLevel level;final int id;final Arts arts;final Cylinder shape;
        final long start;final float yaw;long end;boolean closed;
        long joined=-1;
        Arts chainArts;
        int interval;
        boolean expand;
        // Supplementary strands share the field's expiry, not the ordinary cast budget.
        final Map<LivingEntity,Long> incoming=new LinkedHashMap<>();
        final Map<UUID,Boolean> viewers=new HashMap<>();
        final Map<UUID,Long> contacts=new HashMap<>();
        final Map<LivingEntity,Long> lastPick=new WeakHashMap<>();
        final Map<LivingEntity,Boolean> sides=new WeakHashMap<>();
        boolean side(LivingEntity v){
            Vec3 at=center(v),d=at.subtract(shape.center());
            double gap=Math.max(Math.sqrt(d.horizontalDistanceSqr())-shape.radius(),Math.abs(d.y)-shape.half());
            Boolean prior=sides.get(v);
            if(prior!=null&&Math.abs(gap)<.0005)return prior;
            boolean in=gap<=0;sides.put(v,in);return in;
        }
        Field(Cast c){owner=c.p;level=c.level;arts=c.arts;id=c.id;yaw=c.yaw;shape=new Cylinder(c.aim.point(),arts.fieldRadius(),Balance.prisonHeight.get());start=now(owner);end=start+arts.fieldDuration();}
        boolean active(){return !closed&&owner.level()==level&&live(owner)&&now(owner)<=end&&level.hasChunkAt(BlockPos.containing(shape.center()));}
        boolean affects(LivingEntity v){return v.level()==level&&Combat.autoTarget(owner,v)&&!v.isInvulnerable()&&v.isAttackable();}
        boolean holds(LivingEntity v){return affects(v)&&side(v);}
        PrisonFrame frame(int kind,int target,Vec3 pt,Vec3 normal,boolean barred){
            return new PrisonFrame(kind,id,owner.getId(),level.dimension().location(),shape.center(),(float)shape.radius(),(float)shape.half(),yaw,start,end,level.getGameTime(),target,pt,normal,barred);
        }
        void sync(boolean force){
            for(var p:level.players()){
                boolean near=!closed&&p.distanceToSqr(shape.center())<128*128;
                if(!near){if(viewers.remove(p.getUUID())!=null)Net.to(p,frame(REMOVE,0,shape.center(),Vec3.ZERO,false));continue;}
                boolean barred=affects(p);Boolean prev=viewers.put(p.getUUID(),barred);
                if(force||prev==null||prev!=barred)Net.to(p,frame(FIELD,0,shape.center(),Vec3.ZERO,barred));
            }
        }
        void event(int kind,LivingEntity v,Vec3 point,Vec3 normal){
            var packet=frame(kind,v.getId(),point,normal,false);
            for(var p:level.players())if(viewers.containsKey(p.getUUID()))Net.to(p,packet);
        }
        void contact(LivingEntity v,Cylinder.Hit hit){
            long time=now(owner);if(time-contacts.getOrDefault(v.getUUID(),-100L)<6)return;
            contacts.put(v.getUUID(),time);event(HIT,v,hit.point(),hit.normal());
            SigilSounds.impact(level,owner,hit.point(),.13f);
        }
        void attach(Mark m){
            if(m.p!=owner||!m.seal()||m.joint!=null||!m.valid()||!holds(m.v)||!m.inside()||now(owner)>=m.end)return;
            if(joined<0){
                joined=now(owner);end=joined+arts.fieldDuration();chainArts=m.a;
                interval=Balance.jointInterval.get();expand=true;
                falling.clear();lastPick.clear();sync(true);
            }
            if(end<=now(owner))return;
            m.joint=this;m.end=end;
            Bonds.extendSeal(m);
            event(LINK,m.v,center(m.v),Vec3.ZERO);
        }
        List<LivingEntity> occupants(){
            Vec3 c=shape.center();double r=shape.radius();
            return level.getEntitiesOfClass(LivingEntity.class,new AABB(c,c).inflate(r,shape.half(),r),this::holds);
        }
        void reinforce(long t){
            // Run after the original volley so its other strands cannot get duplicate impacts.
            if(expand){
                expand=false;
                for(var v:occupants()){
                    var s=state(v);
                    if(s!=null)for(var m:List.copyOf(s.list))if(m.seal()&&m.p==owner)attach(m);
                    if(has(v,BondFrame.MAIN)||t+BondFrame.DESCENT>=end)continue;
                    incoming.put(v,t+BondFrame.DESCENT);
                    Net.follow(v,new BondFrame(id,BondFrame.GATE,owner.getId(),v.getId(),t,0,BondFrame.STRIKE_TICKS,
                            shape.center(),yaw,(float)shape.radius(),0,BondFrame.LIVE));
                }
            }
            if(incoming.isEmpty())return;
            for(var v:List.copyOf(incoming.keySet())){
                if(!active())return;
                Long due=incoming.get(v);if(due==null||t<due)continue;
                incoming.remove(v);
                if(t<end&&holds(v)&&!has(v,BondFrame.MAIN))Bonds.supplement(this,v);
            }
        }
        final List<LivingEntity> falling=new ArrayList<>(3);
        void launch(long t){
            falling.clear();
            Vec3 c=shape.center();
            var candidates=occupants();
            candidates.sort(Comparator.comparingLong((LivingEntity v)->lastPick.getOrDefault(v,Long.MIN_VALUE))
                    .thenComparingDouble(v->v.distanceToSqr(c)).thenComparingInt(Entity::getId));
            for(var v:candidates.subList(0,Math.min(Balance.rainCount.get(),candidates.size()))){
                lastPick.put(v,t);falling.add(v);
                Vec3 at=center(v);
                event(RAIN,v,at,new Vec3(at.x,c.y+shape.half(),at.z));
            }
        }
        void update(){
            long t=level.getGameTime();sync((t-start)%40==0);
            if((t-start)%40==0)contacts.values().removeIf(last->t-last>12);
            if(t==start&&joined<0)for(var v:occupants()){
                var s=state(v);if(s==null)continue;
                for(var m:List.copyOf(s.list))if(m.seal()&&m.p==owner)attach(m);
            }
            if(joined>=0){reinforce(t);return;}
            int period=arts.fieldPeriod();
            // Launch early so the hit (not the wind-up) stays on the existing pulse schedule.
            if(t+FALL_TICKS<=end&&(t-start+FALL_TICKS)%period==0)launch(t);
            boolean rain=t>start&&t<=end&&(t-start)%period==0;
            if(!rain)return;
            var candidates=occupants();
            List<Vec3> cuts=new ArrayList<>(3);
            for(var v:falling){
                if(!holds(v))continue;
                Vec3 at=center(v);
                if(cuts.stream().noneMatch(prev->prev.distanceToSqr(at)<=9))
                    SigilSounds.play(level,at,SigilSounds.FAIRY,.075f);
                cuts.add(at);
            }
            falling.clear();
            if(cuts.isEmpty())return;
            // One damage attempt per victim even where several cuts overlap.
            for(var v:candidates){
                if(!active())break;
                if(!holds(v))continue;
                boolean hit=false;
                for(Vec3 at:cuts)if(v.getBoundingBox().distanceToSqr(at)<=Balance.rainRadius.get()*Balance.rainRadius.get()&&sees(owner,at,v)){hit=true;break;}
                if(!hit)continue;
                if(FairyActions.hitWithBacklash(v,owner,arts.damage(Balance.rainDamage.get(),Stat.D10),0)&&holds(v))
                    FairyActions.markHit(v,owner,1,arts,Balance.Attack.RAIN);
            }
        }
        void close(){closed=true;incoming.clear();sync(false);fields.remove(this);}
    }
    static void open(Cast c){
        Field f=new Field(c);if(!f.active())return;
        fields.add(f);f.update();timer(c.p,LOCK_RIGHT,BondCooldown.custom(c.p,c.arts.cooldown(Balance.prisonCooldown.get())));
        Net.hand(c.p,Net.HAND_LOCK);sound(c.p,c.aim.point(),SigilSounds.LOCK);
    }
    static void link(Mark m){if(fields.isEmpty())return;for(Field f:List.copyOf(fields))if(m.p==f.owner&&m.joint==null&&f.active())f.attach(m);}
    static boolean linked(Mark m){
        for(Field f:fields)if(m.joint==f&&f.owner==m.p&&f.active()&&f.holds(m.v)){
            f.event(LINK,m.v,center(m.v),Vec3.ZERO);return true;
        }
        return false;
    }
    static void tick(){
        for(Field f:List.copyOf(fields)){
            if(f.active()&&f.level.getGameTime()!=f.start)f.update();
            if(!f.active()||f.level.getGameTime()>=f.end)f.close();
        }
    }
    static void drop(ServerPlayer p){for(Field f:List.copyOf(fields)){if(f.owner==p)f.close();else f.viewers.remove(p.getUUID());}}
    static void stop(){fields.clear();}
    @SubscribeEvent public static void unload(ChunkEvent.Unload e){
        if(!(e.getLevel() instanceof ServerLevel level))return;
        var pos=e.getChunk().getPos();
        for(Field f:List.copyOf(fields))if(f.level==level&&pos.equals(new net.minecraft.world.level.ChunkPos(BlockPos.containing(f.shape.center()))))f.close();
    }
    private static LivingEntity subject(Field f,Entity root){
        if(root instanceof LivingEntity v){if(f.affects(v))return v;f.sides.remove(v);}
        if(root.isVehicle())for(Entity rider:root.getIndirectPassengers())if(rider instanceof LivingEntity v&&f.affects(v))return v;
        return null;
    }
    private static boolean near(Field f,Entity e,Vec3 d){
        Vec3 c=f.shape.center();double r=f.shape.radius()+e.getBbWidth()+4;
        return Math.abs(c.x-e.getX())<=r+Math.abs(d.x)&&Math.abs(c.z-e.getZ())<=r+Math.abs(d.z)&&Math.abs(c.y-e.getY())<=f.shape.half()+4+e.getBbHeight()+Math.abs(d.y);
    }
    static Vec3 limit(Entity e,Vec3 step,boolean carry){
        if(fields.isEmpty()||step.lengthSqr()<1e-14||(!(e instanceof LivingEntity)&&!e.isVehicle()))return step;
        Vec3 result=step;
        for(int pass=0;pass<=fields.size();pass++){
            Field barrier=null;LivingEntity victim=null;Cylinder.Hit hit=null;
            for(Field f:fields){
                if(f.level!=e.level()||!near(f,e,result)||!f.active())continue;
                var v=subject(f,e);if(v==null)continue;
                var h=f.shape.sweep(center(v),result,f.side(v));
                if(h!=null&&(hit==null||h.fraction()<hit.fraction())){hit=h;barrier=f;victim=v;}
            }
            if(hit==null)break;
            barrier.contact(victim,hit);
            if(!carry&&victim==e){
                if(Combat.forced(victim))Combat.fieldContact(victim,hit.point(),step);
                else if(!victim.hurtMarked&&!victim.hasImpulse&&victim instanceof Mob mob&&mob.getSpeed()>0&&
                    (mob.xxa!=0||mob.zza!=0||mob.yya>0))FairyActions.struggle(victim,"move");
            }
            if(carry||pass==fields.size()){result=result.scale(Math.max(0,hit.fraction()-.0001));break;}
            result=hit.allowed();
        }
        if(result==step)return step;
        if(!e.level().hasChunkAt(BlockPos.containing(e.position().add(result))))return Vec3.ZERO;
        return Entity.collideBoundingBox(e,result,e.getBoundingBox(),e.level(),List.of());
    }
    // No-physics travel and direct position writes bypass Entity.collide. Only guard
    // registered server bodies changing sides. Do not touch construction or client interpolation.
    public static Vec3 crossing(Entity e,double x,double y,double z){
        if(fields.isEmpty() || !e.isAddedToWorld() || e.isRemoved() || e.isPassenger()
                || (!(e instanceof LivingEntity) && !e.isVehicle()) || !Double.isFinite(x+y+z))return null;
        Vec3 step=new Vec3(x-e.getX(),y-e.getY(),z-e.getZ());
        if(step.lengthSqr()<1e-14)return null;
        // Normal move already clipped the step and advanced the bounding box.
        var box=e.getBoundingBox();
        if(Math.abs(box.minY-y)<1e-8 && Math.abs(box.minX+box.maxX-2*x)<1e-8 && Math.abs(box.minZ+box.maxZ-2*z)<1e-8)return null;
        for(Field f:fields){
            if(e.level()!=f.level || !near(f,e,step) || !f.active())continue;
            var v=subject(f,e);if(v==null)continue;
            Vec3 start=center(v);
            if(f.shape.contains(start)==f.shape.contains(start.add(step)))continue;
            if(step.lengthSqr()>1024)return e.position();
            Vec3 safe=limit(e,step,false);
            if(safe==step || !e.level().noCollision(e,e.getBoundingBox().move(safe)))return e.position();
            return e.position().add(safe);
        }
        return null;
    }
    public static Vec3 collision(Entity entity,Vec3 allowed){
        if(entity.level().isClientSide)return PrisonView.limit(entity,allowed);
        return limit(entity,allowed,false);
    }
    public static boolean teleport(Entity root,double x,double y,double z){
        if(root.level().isClientSide||fields.isEmpty())return false;
        Vec3 step=new Vec3(x,y,z).subtract(root.position());
        for(Field f:fields){
            if(root.level()!=f.level||!f.active())continue;
            var v=subject(f,root);if(v==null)continue;
            Vec3 a=center(v);if(f.side(v)==f.shape.contains(a.add(step)))continue;
            var hit=f.shape.sweep(a,step);if(hit!=null)f.contact(v,hit);
            FairyActions.struggle(v,"teleport");return true;
        }
        return false;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void warpEvent(EntityTeleportEvent e){
        if(e.isCancelable()&&teleport(e.getEntity(),e.getTargetX(),e.getTargetY(),e.getTargetZ()))e.setCanceled(true);
    }
    // A predicted client slide ends just short of the mathematical surface. Recheck
    // that small gap on the server, using the actual displacement or active push.
    public static void arrived(ServerPlayer p){
        if(fields.isEmpty()||p.isPassenger()||p.isRemoved())return;
        Vec3 step=p.position().subtract(p.xo,p.yo,p.zo);
        if(step.lengthSqr()<1e-9)return;
        for(Field f:fields){
            if(f.level!=p.level()||!f.active()||!f.affects(p))continue;
            Vec3 at=center(p),rel=at.subtract(f.shape.center());
            double r=Math.sqrt(rel.horizontalDistanceSqr());
            double side=r-f.shape.radius(),cap=Math.abs(rel.y)-f.shape.half();
            if(Math.abs(Math.max(side,cap))>.0035)continue;
            Vec3 n=side>cap?rel.multiply(1,0,1).normalize():new Vec3(0,Math.copySign(1,rel.y),0);
            if((f.side(p)?1:-1)*n.dot(step)<=1e-6)continue;
            Vec3 point=at.subtract(n.scale(Math.max(side,cap)));
            f.contact(p,new Cylinder.Hit(point,n,step,1));
            if(Combat.forced(p))Combat.fieldContact(p,point,step);
        }
    }
    public static boolean packet(ServerPlayer p,Entity e,double x,double y,double z){
        if(fields.isEmpty()||!Double.isFinite(x+y+z))return false;
        Vec3 delta=new Vec3(x,y,z).subtract(e.position());
        // Never grant extra player movement while validating a boundary contact.
        if(delta.lengthSqr()>1024){
            for(Field f:fields)if(f.level==e.level()&&f.active()){
                var v=subject(f,e);if(v!=null&&f.shape.sweep(center(v),delta)!=null)return true;
            }
            return false;
        }
        Vec3 step=limit(e,delta,false);
        if(step==delta)return false;
        if(e==p&&!Combat.forced(p)&&!p.hurtMarked&&!p.hasImpulse&&delta.horizontalDistanceSqr()>.0001)FairyActions.struggle(p,"move");
        if(delta.lengthSqr()<=4 && !BondControl.rooted(p) && !PlayerStun.active(p) && step.lengthSqr()>1e-9 && e.level().noCollision(e,e.getBoundingBox().move(step)))e.move(MoverType.PLAYER,step);
        return true;
    }
}
