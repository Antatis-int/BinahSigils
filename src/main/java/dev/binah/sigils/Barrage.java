package dev.binah.sigils;

import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** The sneak decision belongs to the start of the charge, the cooldown to the shooter. */
public final class Barrage {
    private static final String READY = "binah_sigils:barrage_ready";
    private static final double LOCK_RANGE = 32;
    private static final Map<ServerPlayer,Charge> CHARGES = new IdentityHashMap<>();
    private static final List<Volley> VOLLEYS = new ArrayList<>();
    private record Charge(ServerLevel level, ItemStack stack) {}
    private static final double[][] SLOTS = {
            {-1.4,.25}, {1.4,.25}, {-1.15,1.05}, {1.15,1.05}, {-.65,1.65}, {.65,1.65}, {0,1.9}
    };

    static void begin(ServerPlayer user, ItemStack stack) {
        cancel(user);
        if (!user.isShiftKeyDown() || !Arts.read(stack).has(10)
                || user.getPersistentData().getLong(READY) > user.level().getGameTime()) return;
        CHARGES.put(user, new Charge(user.serverLevel(), stack));
        Net.fx(user.serverLevel(), 18, user.position(), new Vec3(user.getId(), stack.getUseDuration(), 0));
    }

    private static Charge cancel(ServerPlayer user) {
        Charge charge = CHARGES.remove(user);
        if (charge != null && user.level() == charge.level())
            Net.fx(charge.level(), 18, user.position(), new Vec3(user.getId(), 0, 0));
        return charge;
    }

    static Vec3 hand(ServerPlayer user) {
        return user.position().add(0, Math.min(1.23, user.getEyeHeight() - .10), 0);
    }

    static void release(ServerPlayer user, Arts arts, boolean launched) {
        Charge charge = cancel(user);
        if (!launched || charge == null || !arts.has(10) || charge.level() != user.level()
                || charge.stack() != user.getMainHandItem() || !user.isAlive() || user.isRemoved()) return;
        long now = user.level().getGameTime();
        if (user.getPersistentData().getLong(READY) > now) return;
        user.getPersistentData().putLong(READY, now + Math.round(1200 - 800 * arts.s(10)));
        VOLLEYS.add(new Volley(user, arts, now));
    }

    private static final class Volley {
        final ServerPlayer user;
        final ServerLevel level;
        final Arts arts;
        final long start;
        final Set<UUID> assigned = new HashSet<>();
        int index;

        Volley(ServerPlayer user, Arts arts, long now) {
            this.user = user;
            this.level = user.serverLevel();
            this.arts = arts;
            this.start = now;
        }

        boolean tick() {
            if (user.isRemoved() || !user.isAlive() || user.isSpectator() || user.level() != level
                    || level.getPlayerByUUID(user.getUUID()) != user) return true;
            if (level.getGameTime() < start + 2L * (index + 1)) return false;
            // Only the effects are snapshotted at charge completion. Sample the
            // shooter's position and both view angles for each separate release.
            Vec3 hand = Barrage.hand(user);
            Vec3 look = user.getLookAngle().normalize();
            double yaw = Math.toRadians(user.getYRot());
            Vec3 side = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
            double[] slot = SLOTS[index++];
            Vec3 start = hand.add(side.scale(slot[0])).add(0, slot[1], 0);
            // When the slot is obstructed, use the normal wall-checked muzzle.
            if (!PillarEntity.clearRoute(level, user, hand, start) || !lockAndFire(start, look))
                PillarEntity.launch(user, hand, look, arts, true);
            return index == SLOTS.length;
        }

        private boolean lockAndFire(Vec3 start, Vec3 look) {
            List<Mob> mobs = level.getEntitiesOfClass(Mob.class, user.getBoundingBox().inflate(LOCK_RANGE),
                    m -> (m instanceof Enemy || m instanceof NeutralMob) && !assigned.contains(m.getUUID())
                            && m.isAttackable() && !m.isInvulnerable() && m.distanceToSqr(user) <= LOCK_RANGE * LOCK_RANGE
                            && Combat.autoTarget(user, m));
            mobs.sort(Comparator.comparingInt((Mob m) -> m instanceof Enemy && !(m instanceof NeutralMob) ? 0 : 1)
                    .thenComparingDouble(m -> m.distanceToSqr(user)).thenComparingInt(Mob::getId));
            for (Mob target : mobs) {
                Vec3 aim = target.getBoundingBox().getCenter();
                if (!PillarEntity.clearRoute(level, user, start, aim)) continue;
                Vec3 direction = aim.subtract(start).normalize();
                if (direction.lengthSqr() < .9) direction = look;
                if (!PillarEntity.launch(user, start, direction, arts, false)) continue;
                assigned.add(target.getUUID());
                return true;
            }
            return false;
        }
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (ServerPlayer user : List.copyOf(CHARGES.keySet())) {
            Charge charge = CHARGES.get(user);
            if (charge != null && (user.isRemoved() || !user.isAlive() || user.isSpectator() || !user.isUsingItem()
                    || user.level() != charge.level() || user.getUseItem() != charge.stack()
                    || user.getMainHandItem() != charge.stack())) cancel(user);
        }
        // Entity spawns and damage events can synchronously remove the shooter.
        for (Volley volley : List.copyOf(VOLLEYS)) if (volley.tick()) VOLLEYS.remove(volley);
    }

    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        long ready = event.getOriginal().getPersistentData().getLong(READY);
        if (ready > event.getEntity().level().getGameTime()) event.getEntity().getPersistentData().putLong(READY, ready);
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel)) return;
        PillarEntity.detach(event.getEntity());
        if (event.getEntity() instanceof ServerPlayer user) {
            CHARGES.remove(user);
            VOLLEYS.removeIf(v -> v.user == user);
        }
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        CHARGES.values().removeIf(c -> c.level() == level);
        VOLLEYS.removeIf(v -> v.level == level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        CHARGES.clear();
        VOLLEYS.clear();
        PillarEntity.stop();
    }
}
