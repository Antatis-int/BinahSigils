package dev.binah.sigils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Server-only effects. None of these can spawn a new full-sized pillar. */
public final class PillarEffects {
    private static final ResourceKey<DamageType> FAIRY = ResourceKey.create(Registries.DAMAGE_TYPE, Sigils.id("fairy"));
    private static final int SEARCH = 12, MAX_FLIGHT = 16;
    private static final double SPLASH = 3;
    private static final int WAVE_INTERVAL = 10;
    private static final List<Mini> MINIS = new ArrayList<>();
    private static final List<Field> FIELDS = new ArrayList<>();
    private static final List<Wave> WAVES = new ArrayList<>();
    private static final Map<LivingEntity, Pending> DEFERRED = new IdentityHashMap<>();
    private static final Map<LivingEntity, Shield> SHIELDS = new IdentityHashMap<>();
    private static int nextId;

    private PillarEffects() {}

    private static ServerPlayer caster(ServerLevel level, UUID id) {
        if (level.getEntity(id) instanceof ServerPlayer player && player.isAlive() && !player.isRemoved()
                && !player.isSpectator() && player.level() == level) return player;
        return null;
    }

    private static boolean clear(ServerPlayer user, Vec3 from, Vec3 to) {
        ServerLevel level = user.serverLevel();
        AABB region = new AABB(from, to).inflate(.001);
        return level.hasChunksAt(BlockPos.containing(region.minX, region.minY, region.minZ),
                BlockPos.containing(region.maxX, region.maxY, region.maxZ))
                && level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, user))
                        .getType() == HitResult.Type.MISS;
    }

    // Distances are measured from the player's eye, along right, up, and forward.
    private static final Vec3[] OFFSETS = {
        new Vec3(-1.15, 0, .18), new Vec3(1.15, 0, .18),
        new Vec3(-.68, .98, .12), new Vec3(.68, .98, .12),
        new Vec3(-1.4, .62, -.46), new Vec3(1.4, .62, -.46),
        new Vec3(0, 1.45, .2), new Vec3(0, .58, -1.1)
    };

    static void pursue(ServerPlayer user, List<LivingEntity> hit, Arts arts) {
        if (hit.isEmpty() || !arts.has(7)) return;
        ServerLevel level = user.serverLevel();
        if (caster(level, user.getUUID()) == null) return;
        double strength = arts.s(7);
        int count = 1 + (int) Math.round(3 * strength);
        int stunTicks = 10 + (int) Math.round(30 * strength);
        Vec3 eye = user.getEyePosition(), front = Vec3.directionFromRotation(0, user.getYRot());
        Vec3 right = new Vec3(-front.z, 0, front.x);
        List<Vec3> slots = new ArrayList<>();
        for (Vec3 offset : OFFSETS) {
            Vec3 pos = eye.add(right.scale(offset.x)).add(0, offset.y, 0).add(front.scale(offset.z));
            if (level.isInWorldBounds(BlockPos.containing(pos)) && clear(user, eye, pos)
                    && level.noCollision(AABB.ofSize(pos, .4, .4, .4))) slots.add(pos);
        }
        if (slots.isEmpty()) return;
        Set<LivingEntity> pushed = new HashSet<>(hit);
        List<LivingEntity> candidates = new ArrayList<>();
        for (LivingEntity e : pushed) if (Combat.autoTarget(user, e)) candidates.add(e);
        candidates.addAll(level.getEntitiesOfClass(LivingEntity.class,
                new AABB(user.position(), user.position()).inflate(SEARCH + .001), e ->
                        !pushed.contains(e) && (e instanceof Enemy || e.getType().getCategory() == MobCategory.MONSTER)
                        && e.distanceToSqr(user) <= SEARCH * SEARCH && Combat.autoTarget(user, e)));
        candidates.sort(Comparator.comparing((LivingEntity e) -> !pushed.contains(e))
                .thenComparingDouble(e -> e.distanceToSqr(user)).thenComparingInt(Entity::getId));

        // A target with a single available firing position can displace an earlier lock
        // to a spare position, but never remove an earlier lock.
        LivingEntity[] assigned = new LivingEntity[slots.size()];
        int used = 0;
        for (LivingEntity candidate : candidates) {
            if (assign(user, candidate, slots, assigned, new boolean[slots.size()])) used++;
            if (used >= count || used == slots.size()) break;
        }
        Set<UUID> stunned = new HashSet<>();
        for (int i = 0; i < slots.size(); i++) {
            LivingEntity target = assigned[i];
            if (target == null) continue;
            Vec3 pos = slots.get(i);
            MINIS.add(new Mini(level, user.getUUID(), target.getUUID(), pos, stunTicks, stunned, arts));
            Vec3 dir = target.getBoundingBox().getCenter().subtract(pos).normalize();
            Net.fx(level, 20, pos, pos.add(dir.scale(.05)));
        }
    }

    private static boolean assign(ServerPlayer user, LivingEntity target, List<Vec3> slots,
                                  LivingEntity[] assigned, boolean[] seen) {
        Vec3 aim = target.getBoundingBox().getCenter();
        for (int pass = 0; pass <= 1; pass++) {
            for (int i = 0; i < slots.size(); ++i) {
                if (seen[i] || (assigned[i] == null) != (pass == 0)) continue;
                if (!clear(user, slots.get(i), aim)) continue;
                seen[i] = true;
                if (assigned[i] == null || assign(user, assigned[i], slots, assigned, seen)) {
                    assigned[i] = target;
                    return true;
                }
            }
        }
        return false;
    }

    private static final class Mini {
        final ServerLevel level;
        final UUID owner, victim;
        final long born;
        final int stunTicks;
        final Arts arts;
        final Set<UUID> stunned;
        Vec3 pos;

        Mini(ServerLevel level, UUID owner, UUID victim, Vec3 pos, int stunTicks, Set<UUID> stunned, Arts arts) {
            this.arts = arts;
            this.level = level;
            this.owner = owner;
            this.victim = victim;
            this.pos = pos;
            this.born = level.getGameTime();
            this.stunTicks = stunTicks;
            this.stunned = stunned;
        }

        boolean finished() {
            long age = level.getGameTime() - born;
            if (age < 1) return false;
            ServerPlayer user = caster(level, owner);
            if (age > MAX_FLIGHT || user == null || !(level.getEntity(victim) instanceof LivingEntity target)
                    || !Combat.autoTarget(user, target)) return true;
            AABB body = target.getBoundingBox();
            Vec3 aim = body.getCenter(), delta = aim.subtract(pos);
            Vec3 step = delta.lengthSqr() <= 1 ? aim : pos.add(delta.normalize());
            Vec3 impact = body.contains(pos) ? pos : body.clip(pos, step).orElse(null);
            if (impact == null && body.distanceToSqr(step) <= 1e-12) impact = step;
            Vec3 end = impact == null ? step : impact;
            if (!clear(user, pos, end)) return true;
            Net.fx(level, 20, pos, end);
            pos = end;
            if (impact == null) return age >= MAX_FLIGHT;

            Net.fx(level, 19, pos, new Vec3(SPLASH, 0, 0));
            SigilSounds.impact(level, user, pos, .21f);
            for (LivingEntity e : nearby(level, pos, SPLASH)) {
                if (Combat.autoTarget(user, e) && Combat.damage(e, user, arts.damage(Balance.miniDamage.get())) && e.isAlive()
                        && stunned.add(e.getUUID())) Combat.stun(e, user, stunTicks);
            }
            return true;
        }
    }

    private static List<LivingEntity> nearby(ServerLevel level, Vec3 origin, double radius) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(origin, origin).inflate(radius + .001),
                e -> e.getBoundingBox().distanceToSqr(origin) <= radius * radius);
    }

    static int gloomDuration(double strength) { return 120 + (int) Math.round(160 * strength); }
    static double gloomRadius(double baseRadius, double strength) { return baseRadius * (.8 + .7 * strength); }
    static int surgeWaves(double strength) { return 1 + (int) Math.round(3 * strength); }
    static double surgeRadius(int wave, Arts arts) { return Balance.burstRadius.get() * (1+arts.stat(Stat.C05)) * Math.pow(1.5, wave); }

    static void afterBurst(ServerLevel level, ServerPlayer owner, Vec3 at, Vec3 direction, Arts arts) {
        if ((!arts.has(8) && !arts.has(9)) || caster(level, owner.getUUID()) != owner) return;
        if (arts.has(9)) {
            WAVES.add(new Wave(level, owner.getUUID(), at, direction, level.getGameTime(), surgeWaves(arts.s(9)), arts));
        } else {
            createField(level, owner.getUUID(), at, surgeRadius(0, arts), arts);
        }
    }

    private static void createField(ServerLevel level, UUID owner, Vec3 at, double baseRadius, Arts arts) {
        double strength = arts.s(8);
        if (!level.hasChunkAt(BlockPos.containing(at)) || caster(level, owner) == null) return;
        Field field = new Field(level, owner, at, level.getGameTime(), gloomDuration(strength),
                gloomRadius(baseRadius, strength), ++nextId, arts);
        FIELDS.add(field);
        field.visual(21);
    }

    private record Wave(ServerLevel level, UUID owner, Vec3 at, Vec3 direction, long born, int count, Arts arts) {
        boolean finished() {
            long age = level.getGameTime() - born;
            int last = WAVE_INTERVAL * count;
            ServerPlayer user = caster(level, owner);
            if (user == null || !level.hasChunkAt(BlockPos.containing(at)) || age > last) return true;
            if (age > 0 && age % WAVE_INTERVAL == 0) {
                double radius = surgeRadius((int) (age / WAVE_INTERVAL), arts);
                PillarEntity.burst(level, user, at, direction, radius, true, arts);
                // Let the last blast finish before starting the field's own timer and hit reactions.
                if (age == last && arts.has(8)) createField(level, owner, at, radius, arts);
            }
            return age >= last;
        }
    }

    private record Field(ServerLevel level, UUID owner, Vec3 at, long born, int duration, double radius, int id, Arts arts) {
        void visual(int kind) {
            Net.fx(level, kind, at, new Vec3(radius, duration, id));
        }
        ServerPlayer activeCaster() {
            return level.hasChunkAt(BlockPos.containing(at)) ? caster(level, owner) : null;
        }
        boolean finished() {
            long age = level.getGameTime() - born;
            ServerPlayer user = activeCaster();
            if (user == null) {
                visual(22);
                return true;
            }
            if (age > 0 && age <= duration && age % Balance.gloomInterval.get() == 0) {
                for (LivingEntity target : nearby(level, at, radius)) {
                    Combat.fieldPulse(target, user, arts);
                }
            }
            return age >= duration;
        }
    }

    /** Burst stacks must be resolved before an existing field's extra stack. */
    private static final class Pending {
        int depth;
        final List<Field> sources = new ArrayList<>(2);
    }

    static void defer(LivingEntity target) {
        if (!FIELDS.isEmpty() || DEFERRED.containsKey(target))
            DEFERRED.computeIfAbsent(target, k -> new Pending()).depth++;
    }

    static void flush(LivingEntity target) {
        Pending pending = DEFERRED.get(target);
        if (pending == null || --pending.depth > 0) return;
        DEFERRED.remove(target);
        for (Field field : pending.sources) {
            ServerPlayer source=field.activeCaster();
            if (source!=null && Combat.autoTarget(source, target) && Balance.Attack.GLOOM_HURT.rolls(target)) FairyActions.apply(target, source, 1, field.arts);
        }
    }

    static void damaged(LivingEntity target) {
        if (FIELDS.isEmpty() || !target.isAlive() || target.isRemoved()) return;
        // Newest eligible field supplies attribution. One actual hit earns one stack.
        for (int i = FIELDS.size() - 1; i >= 0; i--) {
            Field field = FIELDS.get(i);
            if (field.level != target.level() || field.level.getGameTime() - field.born > field.duration
                    || target.getBoundingBox().distanceToSqr(field.at) > field.radius * field.radius) continue;
            ServerPlayer user = field.activeCaster();
            if (user == null || !Combat.autoTarget(user, target)) continue;
            Pending pending = DEFERRED.get(target);
            if (pending != null) pending.sources.add(field);
            else if (Balance.Attack.GLOOM_HURT.rolls(target)) FairyActions.apply(target, user, 1, field.arts);
            return;
        }
    }

    private record Shield(DamageSource source, float before) {}

    // Forge posts LivingDamageEvent after absorption. An empty health hit can still
    // have consumed absorption, but a fully blocked hit should not create a stack.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeAbsorption(LivingHurtEvent event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel) || FIELDS.isEmpty() || event.getSource().is(FAIRY)) return;
        if (event.getAmount() > 0 && target.getAbsorptionAmount() > 0)
            SHIELDS.put(target, new Shield(event.getSource(), target.getAbsorptionAmount()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void external(LivingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel) || FIELDS.isEmpty() || event.getSource().is(FAIRY)) return;
        Shield shield = SHIELDS.remove(target);
        if (event.getAmount() > 0 || (shield != null && shield.source == event.getSource()
                && target.getAbsorptionAmount() < shield.before)) damaged(target);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // Damage can create a new effect, kill a caster, or remove an entity.
        for (Mini m : List.copyOf(MINIS)) if (m.finished()) MINIS.remove(m);
        for (Wave w : List.copyOf(WAVES)) if (w.finished()) WAVES.remove(w);
        for (Field f : List.copyOf(FIELDS)) if (f.finished()) FIELDS.remove(f);
        SHIELDS.clear();
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer user)) return;
        UUID owner = user.getUUID();
        MINIS.removeIf(m -> m.level == level && (m.owner.equals(owner) || m.victim.equals(owner)));
        WAVES.removeIf(w -> w.level == level && w.owner.equals(owner));
        FIELDS.removeIf(f -> {
            if (f.level != level || !f.owner.equals(owner)) return false;
            f.visual(22);
            return true;
        });
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        MINIS.removeIf(m -> m.level == level);
        WAVES.removeIf(w -> w.level == level);
        FIELDS.removeIf(f -> f.level == level);
        SHIELDS.keySet().removeIf(e -> e.level() == level);
        DEFERRED.keySet().removeIf(e -> e.level() == level);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        MINIS.clear();
        WAVES.clear();
        FIELDS.clear();
        SHIELDS.clear();
        DEFERRED.clear();
    }
}
