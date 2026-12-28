package dev.binah.sigils;

import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.phys.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Server combat. All timers use the level clock, never wall time. */
public final class Combat {
    static final ResourceKey<DamageType> FAIRY_DAMAGE=ResourceKey.create(Registries.DAMAGE_TYPE,Sigils.id("fairy"));
    private static final String STUN="binah_sigils:stunned_until";
    private static final String STUN_PULSE="binah_sigils:stun_pulse";
    private static final String STUN_OWNER="binah_sigils:stun_owner";
    private static final int STUN_DURATION=100, PULSE_INTERVAL=20;
    static final String SHOVE="binah_sigils:shove_until";
    private static final Map<LivingEntity,Push> pushes=new IdentityHashMap<>();
    private static final Map<Mob,Slide> slides=new IdentityHashMap<>();
    private record Slide(Vec3 step,long end) {}
    private static final Map<ServerPlayer,Long> swings=new IdentityHashMap<>();
    private static final String CUT_END="binah_sigils:cut_until",CUT_OWNER="binah_sigils:cut_owner";
    private static final Set<Mob> stuns=Collections.newSetFromMap(new IdentityHashMap<>());
    private record ChainSource(UUID owner,int cast) {}
    private static final Map<Mob,Map<ChainSource,Long>> chainSources=new IdentityHashMap<>();
    private static LivingEntity controlledHit;
    private record Push(ServerPlayer source,Vec3 direction,Vec3 origin,long expires,boolean bonusDamage,Arts arts) {}

    static boolean valid(LivingEntity owner,LivingEntity victim) {
        if (owner==null || owner==victim || owner.level()!=victim.level() || owner.isRemoved() || !owner.isAlive() || owner.isSpectator()
                || !victim.isAlive() || victim.isRemoved() || victim.isSpectator()) return false;
        // Neutrality, ownership, vanilla mob classification and AI state do not decide damage.
        // Player hits, including delayed hits, always need a live server-side PvP decision.
        if (victim instanceof Player other) return owner instanceof ServerPlayer user
                && user.isAlive() && !user.isSpectator() && !other.getAbilities().invulnerable
                && user.serverLevel().getServer().isPvpAllowed()
                && user.canHarmPlayer(other) && other.canHarmPlayer(user);
        return true;
    }

    static boolean autoTarget(LivingEntity owner, LivingEntity target) {
        return valid(owner,target) && owner.isAlive() && !owner.isSpectator()
                && !owner.isAlliedTo(target) && !target.isAlliedTo(owner)
                && !(target instanceof TamableAnimal pet && pet.isTame())
                && !(target instanceof AbstractHorse horse && horse.isTamed())
                && !(target instanceof OwnableEntity pet && pet.getOwnerUUID()!=null);
    }

    static boolean damage(LivingEntity target, LivingEntity owner,float points) {
        return valid(owner,target) && fairyHit(target,owner,points,true);
    }
    static void fieldPulse(LivingEntity target, ServerPlayer owner, Arts arts) {
        // The pulse is itself the field's one mark attempt, including in overlapping fields.
        if (autoTarget(owner,target) && fairyHit(target,owner,Balance.gloomDamage.get().floatValue(),false))
            FairyActions.markHit(target,owner,1,arts,Balance.Attack.GLOOM);
    }
    static void rejectedMark(LivingEntity target, LivingEntity owner) {
        // No secondary mark attempts for the compensation itself.
        if (Balance.rejectionPercent.get() > 0 && valid(owner,target)) fairyHit(target,owner,(float)(target.getMaxHealth() * Balance.rejectionPercent.get() / 100),false);
    }
    static void retaliate(LivingEntity target, LivingEntity owner,float points) {
        // A mark may outlive its caster on a mob. Players always require a fresh PvP check.
        if (!(target instanceof Player) || valid(owner,target)) fairyHit(target,owner,points,true);
    }
    private static boolean fairyHit(LivingEntity target,LivingEntity owner,float points,boolean reactToFields) {
        if (!(target.level() instanceof ServerLevel level) || !target.isAlive() || points<=0) return false;
        // The damage type supplies the bypass tags. The caster still earns the hit and kill.
        var kind=level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(FAIRY_DAMAGE);
        DamageSource source=new DamageSource(kind,owner,owner);
        LivingEntity previous=controlledHit;
        controlledHit=target;
        // A sigil hit must not extend invulnerability to unrelated attacks or impart vanilla melee knockback.
        int before=target.invulnerableTime;
        float health=target.getHealth(), shield=target.getAbsorptionAmount();
        try {
            // Forge can cancel LivingHurtEvent / LivingDamageEvent inside actuallyHurt
            // even though the outer vanilla hurt method still returns true.
            boolean landed=target.hurt(source,points) && (target.getHealth()<health
                    || target.getAbsorptionAmount()<shield || !target.isAlive());
            if (reactToFields && landed && target.isAlive()) PillarEffects.damaged(target);
            return landed;
        }
        finally { target.invulnerableTime=before; controlledHit=previous; }
    }
    @SubscribeEvent public static void knock(LivingKnockBackEvent e) {
        if (e.getEntity()==controlledHit) e.setCanceled(true);
        else if (!e.getEntity().level().isClientSide) {Bonds.cancelPush(e.getEntity()); pushes.remove(e.getEntity()); slides.remove(e.getEntity());}
    }
    @SubscribeEvent public static void cancelMelee(AttackEntityEvent e) {
        if (e.getEntity().getMainHandItem().getItem() instanceof Sigils.Sigil) e.setCanceled(true);
    }
    static void afterRelease(ServerPlayer user) { swings.put(user,user.level().getGameTime()+1); }
    public static void left(ServerPlayer user) {
        if (!user.isAlive() || user.isSpectator() || PlayerStun.active(user)) return;
        var stack=user.getMainHandItem();
        if(Sigils.bond(stack)){Bonds.attack(user,stack,Sigils.kind(stack));return;}
        if (stack.is(Sigils.FAIRY.get()) && !user.isUsingItem()) slash(user,false);
        else if (stack.is(Sigils.PILLAR.get())) {

            long now=user.level().getGameTime();
            if (user.getPersistentData().getLong(SHOVE)>now) return;
            if(BondControl.deny(user,"attack"))return;
            FairyActions.attempt(user,"attack");
            if (user.isUsingItem()) {
                if (user.getUsedItemHand()!=InteractionHand.MAIN_HAND) return;
                user.stopUsingItem();
            }
            Arts arts=Arts.read(stack);
            Bonds.timer(user,SHOVE,BondCooldown.custom(user,arts.cooldown(Balance.shoveCooldown.get())));
            user.swing(InteractionHand.MAIN_HAND,true);
            shove(user,arts);
        }
    }
    public static void slash(ServerPlayer user, boolean mirror) { FairyArts.slash(user,mirror); }
    private static void shove(ServerPlayer user,Arts arts) {
        ServerLevel level=user.serverLevel(); Vec3 start=user.position().add(0,user.getBbHeight()*.55,0);
        double range=arts.shoveRange();
        List<LivingEntity> hit=new ArrayList<>();
        Vec3 look=Vec3.directionFromRotation(0,user.getYRot());
        Net.fx(level,2,start,start.add(look.scale(range)));
        Net.hand(user, Net.HAND_SHOVE);
        SigilSounds.cast(user, SigilSounds.SHOCKWAVE, .17f);
        for (LivingEntity v:level.getEntitiesOfClass(LivingEntity.class,new AABB(start,start).inflate(range,3,range), t->valid(user,t))) {
            Vec3 delta=v.position().subtract(user.position()).multiply(1,0,1);
            if (delta.horizontalDistanceSqr()>range*range || !user.hasLineOfSight(v)) continue;
            Vec3 dir=delta.lengthSqr()<1e-5?look:delta.normalize();
            if (dir.dot(look)+1e-6<Math.cos(Math.toRadians(Balance.shoveAngle.get()*.5)) || !FairyActions.shoveHit(v,user,arts.damage(Balance.shoveDamage.get()),arts,Balance.Attack.SHOVE)) continue;
            hit.add(v);
            if (!valid(user,v)) continue;
            v.setDeltaMovement(dir.scale(Balance.shovePower.get()).add(0,.18,0).scale(1+arts.stat(Stat.C08))); v.hurtMarked=true; v.hasImpulse=true;
            carryInert(v);
            pushes.put(v,new Push(user,dir,v.position(),level.getGameTime()+12,true,arts));
            Bonds.pushed(v,user,pushes.get(v));
        }
        if (!hit.isEmpty() && arts.has(7)) PillarEffects.pursue(user,hit,arts);
    }
    static void trackBlast(LivingEntity target,LivingEntity owner,Vec3 direction,Arts arts) {
        if (!(target instanceof Mob || target instanceof ServerPlayer)
                || !(owner instanceof ServerPlayer user) || !valid(user,target)) return;
        Vec3 dir=direction.multiply(1,0,1).normalize();
        if (dir.lengthSqr()<.9) return;
        pushes.put(target,new Push(user,dir,target.position(),target.level().getGameTime()+12,false,arts));
        Bonds.pushed(target,user,pushes.get(target));
    }
    // Mob.travel skips server-side physics when NoAI is set. Move its collision
    // box explicitly without ever enabling its AI or leaving latent velocity.
    static void carryInert(LivingEntity v) {
        if(v instanceof Mob m && m.isNoAi()) {
            Vec3 horizontal=v.getDeltaMovement().multiply(1,0,1);
            if(horizontal.lengthSqr()>1e-6) slides.put(m,new Slide(horizontal,v.level().getGameTime()+12));
            v.setDeltaMovement(Vec3.ZERO);
        }
    }
    private static void advanceSlides() {
        if(slides.isEmpty()) return;
        for(Mob m:List.copyOf(slides.keySet())) {
            Slide s=slides.get(m); if(s==null) continue;
            long left=s.end-m.level().getGameTime();
            if(!m.isAlive() || m.isRemoved() || !m.isNoAi() || left<0) { slides.remove(m);continue; }
            if(left>=12) continue;
            Vec3 start=m.position();
            m.move(MoverType.SELF,s.step);
            m.setDeltaMovement(Vec3.ZERO);
            if(left==0 || m.horizontalCollision || start.distanceToSqr(m.position())<1e-5)slides.remove(m);
            else slides.replace(m,s,new Slide(s.step.scale(.8),s.end));
        }
    }
    /** Only a solid shape on the forward face can convert this specific push into a wall hit. */
    private static Vec3 wallContact(ServerLevel level,LivingEntity v,Push push) {
        Vec3 dir=push.direction; AABB box=v.getBoundingBox().deflate(.00001,.045,.00001);
        AABB probe=box.move(dir.scale(.001));
        for (var shape:level.getBlockCollisions(v,probe)) for (AABB solid:shape.toAabbs()) {
            if (!solid.intersects(probe) || solid.maxY<=box.minY+.08) continue;
            Vec3 c=box.getCenter();
            if (Math.abs(dir.x)>.1 && (dir.x>0 ? solid.minX>=box.maxX-.02 : solid.maxX<=box.minX+.02))
                return new Vec3(dir.x>0?solid.minX:solid.maxX,c.y,c.z);
            if (Math.abs(dir.z)>.1 && (dir.z>0 ? solid.minZ>=box.maxZ-.02 : solid.maxZ<=box.minZ+.02))
                return new Vec3(c.x,c.y,dir.z>0?solid.minZ:solid.maxZ);
        }
        return null;
    }
    private static void impact(LivingEntity v,Push push,ServerLevel level,Vec3 contact) {
        Vec3 center=v.getBoundingBox().getCenter();
        if (push.bonusDamage && !damage(v,push.source,push.arts.damage(Balance.wallDamage.get()))) return;
        Vec3 c=v.getBoundingBox().getCenter();
        // FX 5 normally repeats the hit position. The shove variant also carries
        // its actual wall plane, so older clients retain their original impact.
        if (push.bonusDamage) Net.fx(level,5,center,contact,Net.SHOVE_WALL);
        else Net.fx(level,5,c,c);
        SigilSounds.impact(level, push.source, c, .30f);
        stun(v,push.source,push.arts);
    }
    static void stun(LivingEntity v,LivingEntity source,Arts arts) {
        if (!valid(source,v)) return;
        // Only actual wall contacts use this overload. Pursuit splashes use the AI timer below.
        PlayerStun.onImpact(v,source);
        stun(v,source,arts.stun());
    }
    private static final Map<Push,Vec3> fieldHits=new IdentityHashMap<>();
    static void fieldContact(LivingEntity v,Vec3 at,Vec3 step){
        Push push=pushes.get(v);
        if(push!=null && step.dot(push.direction)>1e-6)fieldHits.putIfAbsent(push,at);
    }
    static boolean forced(LivingEntity v){return pushes.containsKey(v)||slides.containsKey(v);}
    static void holdJoint(Bonds.Mark mark){
        // Replace this cast's original deadline only. A left click and other owners remain independent.
        if(mark.v instanceof Mob mob){
            var sources=chainSources.get(mob);
            if(sources!=null)sources.remove(new ChainSource(mark.p.getUUID(),mark.id));
        }
        chainStun(mark.v,mark.p,(int)(mark.end-mark.v.level().getGameTime()),mark.id);
    }
    static void endJoint(Bonds.Mark mark){
        if(!(mark.v instanceof Mob mob))return;
        var sources=chainSources.get(mob);
        if(sources==null)return;
        sources.remove(new ChainSource(mark.p.getUUID(),mark.id));
        if(sources.isEmpty())releaseCut(mob);
    }
    static void chainStun(LivingEntity v,ServerPlayer p,int ticks){chainStun(v,p,ticks,0);}
    static void chainStun(LivingEntity v,ServerPlayer p,int ticks,int cast){
        if(!(v instanceof Mob mob)||!valid(p,mob))return;
        var data=mob.getPersistentData();
        if(mob.isNoAi()&&!data.contains(STUN)&&!data.contains(CUT_END))return;
        long until=mob.level().getGameTime()+ticks;
        chainSources.computeIfAbsent(mob,k->new HashMap<>()).merge(new ChainSource(p.getUUID(),cast),until,Math::max);
        if(data.getLong(CUT_END)>=until)return;
        data.putLong(CUT_END,until);data.putUUID(CUT_OWNER,p.getUUID());
        mob.getNavigation().stop();mob.setNoAi(true);stuns.add(mob);
    }
    static void releaseCut(Mob m){
        chainSources.remove(m);
        var data=m.getPersistentData();if(!data.contains(CUT_END))return;
        data.remove(CUT_END);data.remove(CUT_OWNER);
        if(!data.contains(STUN)){stuns.remove(m);if(m.isNoAi())m.setNoAi(false);}
    }
    static void stun(LivingEntity v,LivingEntity source,int ticks) {
        if (!(v instanceof Mob mob) || !mob.isAlive() || mob.isRemoved()) return;
        var data=mob.getPersistentData();
        if (ticks<=0 || (mob.isNoAi() && !data.contains(STUN) && !data.contains(CUT_END))) return;
        long now=mob.level().getGameTime();
        if (mob.isNoAi() && data.getLong(STUN)>=now+ticks) return;
        // Refresh the end time without delaying or duplicating an upcoming pulse.
        if (!mob.isNoAi() || data.getLong(STUN)<now || !data.contains(STUN_PULSE))
            data.putLong(STUN_PULSE,now+PULSE_INTERVAL);
        mob.getNavigation().stop();
        mob.setNoAi(true);
        data.putLong(STUN,now+ticks);
        data.putUUID(STUN_OWNER,source.getUUID());
        stuns.add(mob);
    }
    private static void advanceStuns() {
        if (stuns.isEmpty()) return;
        // Hurt callbacks can remove mobs from the world, including during the last pulse.
        for (Mob mob : List.copyOf(stuns)) {
            if (mob.isRemoved()) { chainSources.remove(mob);stuns.remove(mob); continue; }
            var data=mob.getPersistentData();
            long now=mob.level().getGameTime(), end=data.getLong(STUN);
            if(data.contains(CUT_END)){
                var sources=chainSources.get(mob);
                if(sources!=null)sources.entrySet().removeIf(e->now>=e.getValue()
                        || !(((ServerLevel)mob.level()).getEntity(e.getKey().owner()) instanceof ServerPlayer p) || !Bonds.legal(p,mob));
                if(sources==null || sources.isEmpty() || !mob.isNoAi())releaseCut(mob);
            }
            if (data.contains(STUN) && mob.isAlive() && mob.isNoAi() && now<=end) {
                long next=data.contains(STUN_PULSE) ? data.getLong(STUN_PULSE) : end-STUN_DURATION+PULSE_INTERVAL;
                // Skip elapsed pulses while unloaded; keep the original cadence on reload.
                if (now>=next && (now-next)%PULSE_INTERVAL==0) {
                    data.putLong(STUN_PULSE,now+PULSE_INTERVAL);
                    var caster=data.hasUUID(STUN_OWNER) ? ((ServerLevel)mob.level()).getEntity(data.getUUID(STUN_OWNER)) : null;
                    FairyActions.stunPulse(mob,caster instanceof LivingEntity owner ? owner : null);
                }
            }
            if (mob.isAlive() && mob.isNoAi() && now<data.getLong(STUN)) continue;
            if (!data.contains(CUT_END) && data.contains(STUN) && mob.isNoAi()) mob.setNoAi(false);
            data.remove(STUN);
            data.remove(STUN_PULSE);
            data.remove(STUN_OWNER);
            if(!data.contains(CUT_END))stuns.remove(mob);
        }
    }
    @SubscribeEvent public static void join(EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide && e.getEntity() instanceof Mob mob){releaseCut(mob);if(mob.getPersistentData().contains(STUN))stuns.add(mob);}
    }
    @SubscribeEvent public static void leave(EntityLeaveLevelEvent e) {
        if (e.getLevel().isClientSide) return;
        if(e.getEntity() instanceof Mob m)releaseCut(m);
        if(e.getEntity() instanceof LivingEntity v){ pushes.remove(v); stuns.remove(v); swings.remove(v); slides.remove(v); }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent e){ fieldHits.clear(); pushes.clear(); chainSources.clear(); stuns.clear(); swings.clear(); slides.clear(); }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent ev) {
        if(ev.phase!=TickEvent.Phase.END)return;
        swings.entrySet().removeIf(entry->{
            ServerPlayer p=entry.getKey(); if(p.level().getGameTime()<entry.getValue())return false;
            if(p.isAlive() && !PlayerStun.active(p) && p.getMainHandItem().is(Sigils.PILLAR.get())) p.swing(InteractionHand.MAIN_HAND,true);
            return true;
        });
        advanceStuns();
        advanceSlides();
        if(!fieldHits.isEmpty())fieldHits.keySet().removeIf(p->p.expires<p.source.level().getGameTime()||!pushes.containsValue(p));
        if(pushes.isEmpty()) return;
        for(var v:List.copyOf(pushes.keySet())) {
            Push p=pushes.get(v); if(p==null)continue;
            ServerLevel level=(ServerLevel)v.level(); long remaining=p.expires-level.getGameTime();
            if(remaining>=12)continue;
            Vec3 contact=fieldHits.remove(p);
            if(!valid(p.source,v) || remaining<0 || (contact==null && (v.position().distanceToSqr(p.origin)>144*Math.pow(1+p.arts.stat(Stat.C08),2)
                    || v.getDeltaMovement().dot(p.direction)<-.06))) {pushes.remove(v);continue;}
            if(contact==null)contact=wallContact(level,v,p);
            if(v.position().subtract(p.origin).dot(p.direction)>0 || contact!=null)
                Bonds.moved(v,p.source,p,p.origin,contact!=null,false);
            if(contact!=null) { pushes.remove(v); slides.remove(v); impact(v,p,level,contact); }
            // Player movement is reported by the client. A zero server velocity can precede the wall packet.
            else if(remaining==0 || (remaining<9 && !(v instanceof ServerPlayer) && !slides.containsKey(v)
                    && v.getDeltaMovement().horizontalDistanceSqr()<.0009)) pushes.remove(v);
        }
    }
}

