package dev.binah.sigils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Logical projectiles, not YSM Projectile instances: the universal replacement
 * must only render the column. Every segment is tracked on the server, and the
 * clients receive its endpoints to draw independent slashing trails.
 */
public final class FairySeekers {
    private static final double SPEED = 2.0;
    private static final int MAX_AGE = 30, MAX_COUNT = 3;
    private static final List<Volley> ACTIVE = new ArrayList<>();
    private FairySeekers() {}

    static void launch(ServerLevel level, LivingEntity owner, Vec3 origin, Arts arts) {
        if (!(owner instanceof ServerPlayer player) || !player.isAlive() || player.level()!=level) return;
        Volley volley = new Volley(level, player.getUUID(), origin, arts);
        List<LivingEntity> nearby = volley.nearest(player,arts.seekers());
        for (int i=0; i<Math.min(arts.seekers(), nearby.size()); i++) {
            var target = nearby.get(i);
            volley.claimed.add(target.getUUID());
            volley.spirits.add(new Spirit(origin,target.getUUID(),i));
        }
        if (!volley.spirits.isEmpty()) {
            ACTIVE.add(volley);
            // All spirits in a volley share the same launch position and frame.
            SigilSounds.play(level, origin, SigilSounds.FAIRY, .075f);
        }
    }

    private static final class Spirit {
        Vec3 pos;
        UUID target;
        final int index;
        Spirit(Vec3 pos, UUID target,int index) {
            this.pos=pos; this.target=target; this.index=index;
        }
    }

    private static final class Volley {
        final ServerLevel level;
        final UUID owner;
        final Arts arts;
        final Vec3 origin;
        final long born;
        final Set<UUID> claimed=new HashSet<>();
        final List<Spirit> spirits=new ArrayList<>(MAX_COUNT);

        Volley(ServerLevel level,UUID owner,Vec3 origin,Arts arts) {
            this.arts=arts;
            this.level=level; this.owner=owner; this.origin=origin; this.born=level.getGameTime();
        }
        List<LivingEntity> nearest(ServerPlayer player,int limit) {
            List<LivingEntity> candidates=level.getEntitiesOfClass(LivingEntity.class,
                new AABB(origin,origin).inflate(Balance.seekerRange.get()+1e-6), entity->
                    !claimed.contains(entity.getUUID()) && Combat.valid(player,entity)
                    && entity.getBoundingBox().distanceToSqr(origin)<=Balance.seekerRange.get()*Balance.seekerRange.get());
            // Only the selected prefix is consumed. Avoid sorting a large crowd for one replacement.
            for(int i=0;i<Math.min(limit,candidates.size());i++){
                int best=i;double score=candidates.get(i).getBoundingBox().distanceToSqr(origin);
                for(int k=i+1;k<candidates.size();k++){
                    LivingEntity v=candidates.get(k);double d=v.getBoundingBox().distanceToSqr(origin);
                    if(d<score||d==score&&v.getId()<candidates.get(best).getId()){best=k;score=d;}
                }
                if(best!=i)java.util.Collections.swap(candidates,i,best);
            }
            return candidates;
        }
        boolean finished() {
            long age=level.getGameTime()-born;
            if (age<1) return false;
            if (age>MAX_AGE || !(level.getEntity(owner) instanceof ServerPlayer player)
                    || !player.isAlive() || player.isSpectator()) return true;
            for (var it=spirits.iterator(); it.hasNext();) {
                Spirit spirit=it.next();
                LivingEntity enemy=level.getEntity(spirit.target) instanceof LivingEntity e ? e : null;
                if (enemy==null || !Combat.valid(player,enemy)) {
                    // Retarget only the vanished spirit, never strike an existing target twice.
                    List<LivingEntity> nearby=nearest(player,1);
                    if (nearby.isEmpty()) { it.remove(); continue; }
                    enemy=nearby.get(0);
                    spirit.target=enemy.getUUID();
                    claimed.add(spirit.target);
                }
                Vec3 aim=enemy.getBoundingBox().getCenter();
                Vec3 delta=aim.subtract(spirit.pos);
                boolean contact=delta.lengthSqr()<=SPEED*SPEED;
                Vec3 end=aim;
                if (!contact) {
                    double angle=spirit.index*(Math.PI*2/arts.seekers());
                    double bend=Math.max(0,1.0-age/5.0);
                    Vec3 tangent=delta.normalize().cross(new Vec3(0,1,0));
                    if (tangent.lengthSqr()<1e-6) tangent=new Vec3(1,0,0);
                    tangent=tangent.normalize();
                    Vec3 arc=tangent.scale(Math.cos(angle)).add(0,.7+.55*Math.sin(angle),0);
                    end=spirit.pos.add(delta.normalize().add(arc.scale(.5*bend)).normalize().scale(SPEED));
                }
                Net.fx(level,7+spirit.index%3,spirit.pos,end);
                spirit.pos=end;
                if (!contact) continue;
                it.remove();
                if (Combat.damage(enemy,player,arts.damage(Balance.seekerDamage.get()))) {
                    FairyActions.markHit(enemy,player,2,arts,Balance.Attack.SEEKER);
                    Net.fx(level,5,aim,aim);
                }
            }
            return spirits.isEmpty();
        }
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent e) {
        if (e.phase!=TickEvent.Phase.END || ACTIVE.isEmpty()) return;
        // Damage callbacks may launch another volley. Do not advance a new volley this tick.
        for (int i=ACTIVE.size()-1;i>=0;--i) if (ACTIVE.get(i).finished()) ACTIVE.remove(i);
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload e) {
        if(e.getLevel() instanceof ServerLevel) ACTIVE.removeIf(v->v.level==e.getLevel());
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent e) { ACTIVE.clear(); }
}
