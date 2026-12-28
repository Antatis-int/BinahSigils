package dev.binah.sigils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Server-side Fairy volley. Each route owns its wall allowance and each cast owns its hit set. */
public final class FairyArts {
    private static final String MIRROR_READY = "binah_sigils:mirror_ready";
    private static final List<SecondCut> SECOND_CUTS = new ArrayList<>();
    private static final Random VISUAL_RANDOM = new Random();
    private static final Map<ServerPlayer, SlashPattern.Style> LAST_SLASH = new IdentityHashMap<>();
    private record Route(LivingEntity origin, Vec3 from, double budget) {}
    private record Choice(LivingEntity target, Vec3 point, FairyPath path) {}
    private record SecondCut(ServerLevel level, ServerPlayer user, LivingEntity target, long tick,
                        Vec3 point, Vec3 diagonal, double budget, float damage, double echoRadius, Arts arts) {}
    private FairyArts() {}

    static void slash(ServerPlayer user, boolean mirror) {
        if (!user.isAlive() || user.isRemoved() || user.isSpectator() || user.isUsingItem() || PlayerStun.active(user)
                || user.getCooldowns().isOnCooldown(Sigils.FAIRY.get()) || !user.getMainHandItem().is(Sigils.FAIRY.get())) return;
        if(BondControl.deny(user,mirror?"use":"attack"))return;
        FairyActions.attempt(user, mirror ? "use" : "attack");
        Arts arts = Arts.read(user.getMainHandItem());
        user.getCooldowns().addCooldown(Sigils.FAIRY.get(), arts.cooldown(Balance.fairyCooldown.get()));
        user.swing(InteractionHand.MAIN_HAND, true);
        ServerLevel level = user.serverLevel();
        double radius = arts.slashRadius();
        double echoRadius = arts.has(4) ? FairyActions.echoRadius(arts.s(4)) : 0;
        double budget = arts.has(5) ? 2 + 4 * arts.s(5) : -1;
        Vec3 start = user.getEyePosition(), dir = user.getLookAngle().normalize();
        var ray = FairyPath.trace(level, user, start, start.add(dir.scale(arts.range())), budget);
        double len = ray.end.distanceTo(start);
        SlashPattern.Style style = SlashPattern.choose(VISUAL_RANDOM, LAST_SLASH.get(user));
        LAST_SLASH.put(user, style);
        Net.slash(level, mirror, start, ray.end, radius / Sigils.SLASH_RADIUS, style);
        Net.hand(user, Net.HAND_SLASH);
        ray.show(level);
        SigilSounds.cast(user, SigilSounds.FAIRY, .22f);
        Set<LivingEntity> direct = new HashSet<>(), splash = new HashSet<>();
        List<Route> routes = new ArrayList<>();
        var targets = level.getEntitiesOfClass(LivingEntity.class, new AABB(start, ray.end).inflate(radius),
                t -> Combat.valid(user, t));
        targets.sort(Comparator.comparingDouble((LivingEntity t) -> t.distanceToSqr(start)).thenComparingInt(Entity::getId));
        for (LivingEntity target : targets) {
            AABB box = target.getBoundingBox();
            Vec3 center = box.getCenter();
            double along = center.subtract(start).dot(dir);
            double extent = .5 * (Math.abs(dir.x) * box.getXsize() + Math.abs(dir.y) * box.getYsize() + Math.abs(dir.z) * box.getZsize());
            if (along + extent < 0 || along - extent > len) continue;
            Vec3 axis = start.add(dir.scale(Mth.clamp(along, 0, len)));
            Vec3 point = closest(axis, box);
            if (axis.distanceToSqr(point) > radius * radius) continue;
            var path = FairyPath.trace(level, user, start, point, budget);
            if (!path.reached || !FairyActions.strike(target, user, arts.damage(Balance.directDamage.get(), Stat.B01), echoRadius, arts)) continue;
            if (direct.isEmpty() && arts.has(1)) schedule(level, user, target, point, dir, mirror, budget, arts.s(1), echoRadius, arts);
            if(direct.add(target) && target.isAlive())Bonds.direct(user,target,splash);
            routes.add(new Route(target, center, path.left));
            if (point.distanceToSqr(axis) > 1.0e-6) path.show(level);
            if (target.isAlive() && !target.isRemoved()) FairyActions.direct(target, user, arts);
            Net.fx(level, 5, center, center);
        }
        // No child can pick its parent's original direct target, and no two routes
        // can hit the same ricochet target. Dead direct hits still leave an origin.
        Set<LivingEntity> bounced = new HashSet<>();
        for (int hop = 1; hop <= arts.bounces() && !routes.isEmpty(); hop++) {
            boolean split = hop == 2 && arts.has(3);
            int branches = split ? 2 + (int) Math.round(2 * arts.s(3)) : 1;
            List<Route> next = new ArrayList<>();
            // Give every first-hop endpoint a choice before any gets a second pick.
            for (int branch = 0; branch < branches; branch++) {
                for (var it = routes.iterator(); it.hasNext();) {
                    Route route = it.next();
                    Choice choice = choose(level, user, route, direct, bounced, split, arts.hop());
                    if (choice == null) {
                        it.remove();
                        continue;
                    }
                    bounced.add(choice.target);
                    if (!FairyActions.strike(choice.target, user, arts.damage(Balance.bounceDamage.get(), Stat.B04), echoRadius, arts, Balance.Attack.BOUNCE)) continue;
                    choice.path.show(level);
                    Net.fx(level, split ? 14 : 10, route.from, choice.point);
                    Net.fx(level, 5, choice.point, choice.point);
                    if (hop == 1 && arts.has(3)) Net.fx(level, 16, choice.point, route.from);
                    if (hop < arts.bounces()) next.add(new Route(route.origin, choice.point, choice.path.left));
                }
            }
            routes = next;
        }
    }

    private static Choice choose(ServerLevel level, ServerPlayer user, Route route, Set<LivingEntity> direct,
                                 Set<LivingEntity> bounced, boolean split, double hopRange) {
        Choice best = null;
        double score = Double.POSITIVE_INFINITY;
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, new AABB(route.from, route.from).inflate(hopRange))) {
            if (target == route.origin || bounced.contains(target)) continue;
            Vec3 to = target.getBoundingBox().getCenter();
            double dist = route.from.distanceToSqr(to);
            if (dist > hopRange * hopRange) continue;
            double rank = dist + (direct.contains(target) ? hopRange * hopRange + 1 : 0);
            if (rank > score || (rank == score && best != null && target.getId() > best.target.getId())) continue;
            if (!(split ? Combat.autoTarget(user,target) : Combat.valid(user,target))) continue;
            var path = FairyPath.trace(level, user, route.from, to, route.budget);
            if (!path.reached) continue;
            best = new Choice(target, to, path);
            score = rank;
        }
        return best;
    }

    static Vec3 closest(Vec3 point, AABB box) {
        return new Vec3(Mth.clamp(point.x, box.minX, box.maxX), Mth.clamp(point.y, box.minY, box.maxY),
                Mth.clamp(point.z, box.minZ, box.maxZ));
    }

    private static void schedule(ServerLevel level, ServerPlayer user, LivingEntity target, Vec3 point,
                                 Vec3 dir, boolean mirror, double budget, double strength, double echoRadius, Arts arts) {
        long now = level.getGameTime();
        if (user.getPersistentData().getLong(MIRROR_READY) > now) return;
        user.getPersistentData().putLong(MIRROR_READY, now + 60);
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 diagonal = side.scale(1.35).add(side.cross(dir).scale(mirror ? -.9 : .9));
        SECOND_CUTS.add(new SecondCut(level, user, target, now + 4, point, diagonal, budget, arts.damage(2 + 2 * strength), echoRadius, arts));
    }

    static boolean active(ServerLevel level, ServerPlayer user, LivingEntity target) {
        return user.level() == level && user.isAlive() && !user.isSpectator() && !user.isRemoved()
                && level.getEntity(user.getUUID()) == user && Combat.valid(user, target)
                && Combat.autoTarget(user, target) && level.hasChunkAt(target.blockPosition());
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SECOND_CUTS.isEmpty()) return;
        // Detach before hurt callbacks, which can synchronously remove entities.
        for (SecondCut cut : List.copyOf(SECOND_CUTS)) {
            long now = cut.level.getGameTime();
            if (now < cut.tick || !SECOND_CUTS.remove(cut)) continue;
            if (now != cut.tick || !active(cut.level, cut.user, cut.target)
                    || !cut.level.hasChunkAt(BlockPos.containing(cut.point))) continue;
            AABB box = cut.target.getBoundingBox();
            Vec3 start = cut.user.getEyePosition();
            Vec3 point = closest(cut.point, box);
            if (cut.point.distanceToSqr(point) > 1.5 * 1.5 || start.distanceToSqr(point) > cut.arts.range() * cut.arts.range()) continue;
            var path = FairyPath.trace(cut.level, cut.user, start, point, cut.budget);
            if (!path.reached) continue;
            path.show(cut.level);
            Net.fx(cut.level, 11, cut.point.subtract(cut.diagonal), cut.point.add(cut.diagonal));
            if (FairyActions.strike(cut.target, cut.user, cut.damage, cut.echoRadius, cut.arts, Balance.Attack.SECOND)) Net.fx(cut.level, 5, point, point);
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel) {
            if (event.getEntity() instanceof ServerPlayer player) LAST_SLASH.remove(player);
            SECOND_CUTS.removeIf(e -> e.user == event.getEntity() || e.target == event.getEntity());
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        LAST_SLASH.clear();
        SECOND_CUTS.clear();
    }
}

