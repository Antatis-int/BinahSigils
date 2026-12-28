package dev.binah.sigils;

import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

/** A level tracks projectile positions only while a column with Interception is in flight. */
public final class Interception {
    private static final Map<ServerLevel,Flight> FLIGHTS = new IdentityHashMap<>();
    private static final double REACH = PillarEntity.GRAB;
    private static final double EPS = 1.e-8;
    private record Path(ServerPlayer user, Vec3 from, Vec3 end, long tick) {}

    private static final class Flight {
        final Map<PillarEntity,Path> columns = new IdentityHashMap<>();
        final Map<Projectile,Vec3> shots = new IdentityHashMap<>();

        Flight(ServerLevel level) {
            for (Entity entity : level.getAllEntities()) track(entity);
        }
        void track(Entity entity) {
            if (entity instanceof Projectile p && !(p instanceof PillarEntity) && !(p instanceof FishingHook))
                shots.put(p, p.position());
        }
    }

    static void arm(PillarEntity shot, ServerPlayer user, Vec3 from, Vec3 end) {
        ServerLevel level = user.serverLevel();
        Flight flight = FLIGHTS.computeIfAbsent(level, Flight::new);
        flight.columns.put(shot, new Path(user, from, end, level.getGameTime()));
        // The muzzle offset is instantaneous. Do not replay a projectile's earlier path here.
        for (Projectile p : List.copyOf(flight.shots.keySet())) {
            if (p.isRemoved() || p.getDeltaMovement().lengthSqr() < EPS) continue;
            intercept(level, user, from, end, p, p.position(), p.position());
        }
    }

    static void sweep(PillarEntity shot, ServerPlayer user, Vec3 from, Vec3 end) {
        ServerLevel level = user.serverLevel();
        Flight flight = FLIGHTS.get(level);
        if (flight != null) flight.columns.put(shot, new Path(user, from, end, level.getGameTime()));
    }

    /** Stop hit effects before they run, even if the projectile ticks before the column. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void impact(ProjectileImpactEvent event) {
        Projectile p = event.getProjectile();
        if (!(p.level() instanceof ServerLevel level) || p instanceof PillarEntity || p instanceof FishingHook
                || p.isRemoved() || event.getRayTraceResult().getType() == HitResult.Type.MISS) return;
        Flight flight = FLIGHTS.get(level);
        if (flight == null) return;
        Vec3 start = flight.shots.getOrDefault(p, p.position()), stop = event.getRayTraceResult().getLocation();
        for (var entry : flight.columns.entrySet()) {
            PillarEntity pillar = entry.getKey();
            Path path = entry.getValue();
            Vec3 from = path.from(), end = path.end();
            if (path.tick() != level.getGameTime()) {
                if (pillar.isRemoved()) continue;
                from = pillar.position();
                end = pillar.shieldEnd(level);
                if (end == null) continue;
            }
            if (!intercept(level, path.user(), from, end, p, start, stop)) continue;
            event.setImpactResult(ProjectileImpactEvent.ImpactResult.STOP_AT_CURRENT_NO_DAMAGE);
            return;
        }
    }

    /** For near misses, both swept segments are now known. Preserve the final wall-clipped
     * segment until this phase even when the triggering column was discarded earlier. */
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event) {
        if (!(event.level instanceof ServerLevel level)) return;
        Flight flight = FLIGHTS.get(level);
        if (flight == null) return;
        if (event.phase == TickEvent.Phase.START) {
            // A spawner may reposition an entity after adding it to the level. The actual
            // start of the next physics step is the authoritative end of that setup.
            flight.shots.replaceAll((p, ignored) -> p.position());
            return;
        }
        long now = level.getGameTime();
        for (Projectile p : List.copyOf(flight.shots.keySet())) {
            Vec3 start = flight.shots.get(p), stop = p.position();
            if (p.isRemoved() || start == null) continue;
            // Embedded arrows, unloaded entities and other stationary remnants aren't flying.
            if (start.distanceToSqr(stop) < EPS && p.getDeltaMovement().lengthSqr() < EPS) continue;
            for (Path path : flight.columns.values()) {
                if (path.tick() == now && intercept(level, path.user(), path.from(), path.end(), p, start, stop))
                    break;
            }
        }
        flight.columns.keySet().removeIf(Entity::isRemoved);
        if (flight.columns.isEmpty()) FLIGHTS.remove(level);
    }

    private static boolean intercept(ServerLevel level, ServerPlayer user, Vec3 a, Vec3 b,
                                     Projectile p, Vec3 from, Vec3 end) {
        if (!new AABB(a, b).inflate(REACH + EPS).intersects(new AABB(from, end))) return false;
        if (!user.isAlive() || user.isRemoved() || user.isSpectator() || user.level() != level
                || (p instanceof AbstractArrow arrow && arrow.isNoPhysics())) return false;
        Entity owner = p.getOwner();
        if (owner != null && (owner == user || user.isAlliedTo(owner) || owner.isAlliedTo(user)
                || (owner instanceof Player other && !Combat.valid(user, other))
                || (owner instanceof OwnableEntity pet && user.getUUID().equals(pet.getOwnerUUID())))) return false;

        // Closest points on finite segments, including parallel and zero-length segments.
        Vec3 u = b.subtract(a), v = end.subtract(from), w = a.subtract(from);
        double uu = u.lengthSqr(), vv = v.lengthSqr(), uv = u.dot(v), uw = u.dot(w), vw = v.dot(w);
        double det = uu * vv - uv * uv;
        double s = det > EPS ? Mth.clamp((uv * vw - vv * uw) / det, 0, 1) : 0;
        double t = vv > EPS ? Mth.clamp((uv * s + vw) / vv, 0, 1) : 0;
        s = uu > EPS ? Mth.clamp((uv * t - uw) / uu, 0, 1) : 0;
        Vec3 center = a.lerp(b, s), hit = from.lerp(end, t);
        if (center.distanceToSqr(hit) > REACH * REACH + EPS) return false;
        // A lodged arrow can retain a nonzero velocity until it falls. It isn't a flying shot.
        if (vv < EPS && p instanceof AbstractArrow arrow) {
            CompoundTag data = new CompoundTag();
            arrow.addAdditionalSaveData(data);
            if (data.getBoolean("inGround")) return false;
        }
        // Offset the endpoints inward so a collision directly on a block face is unambiguous.
        Vec3 near = center.subtract(u.normalize().scale(.001)), far = hit.subtract(v.normalize().scale(.001));
        if (!clear(level, p, near, far) || (t > EPS && !clear(level, p, from, far))) return false;
        if (!recover(level, p, owner, hit)) return false;
        p.discard();
        Net.fx(level, 17, hit, hit);
        return true;
    }

    private static boolean clear(ServerLevel level, Entity context, Vec3 from, Vec3 to) {
        return level.hasChunksAt(BlockPos.containing(from), BlockPos.containing(to))
                && level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, context)).getType() == HitResult.Type.MISS;
    }

    private static Method pickup;

    /** Use the actual pickup stack, including enchantments and Forge capabilities. If a
     * custom weapon cannot safely be recovered, let it continue through its own lifecycle. */
    private static boolean recover(ServerLevel level, Projectile p, Entity owner, Vec3 hit) {
        if (!(p instanceof AbstractArrow arrow))
            return !(p instanceof ItemSupplier item && item.getItem().isDamageableItem());
        if (arrow.pickup != AbstractArrow.Pickup.ALLOWED || p.getClass() == Arrow.class
                || p.getClass() == SpectralArrow.class) return true;
        ItemStack stack;
        try {
            if (pickup == null) pickup = ObfuscationReflectionHelper.findMethod(AbstractArrow.class, "m_7941_");
            stack = ((ItemStack) pickup.invoke(arrow)).copy();
        } catch (ReflectiveOperationException | RuntimeException ex) { return false; }
        if (stack.isEmpty()) return !(p instanceof ThrownTrident);
        if (!(p instanceof ThrownTrident) && !stack.isDamageableItem() && stack.getMaxStackSize() > 1) return true;
        if (owner instanceof ServerPlayer user && !user.isRemoved() && user.isAlive()
                && !user.getAbilities().instabuild && user.getInventory().add(stack)) return true;
        ItemEntity drop = new ItemEntity(level, hit.x, hit.y, hit.z, stack);
        if (owner instanceof Player player) drop.setTarget(player.getUUID());
        return level.addFreshEntity(drop);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Flight flight = FLIGHTS.get(level);
        if (flight != null) flight.track(event.getEntity());
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Projectile p)) return;
        Flight flight = FLIGHTS.get(level);
        if (flight != null) flight.shots.remove(p);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) FLIGHTS.remove(level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) { FLIGHTS.clear(); }
}
