package dev.binah.sigils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** One straight segment of a slash or a ricochet. Distances are measured along the ray. */
final class FairyPath {
    private static final double EPS = 1.0e-6;
    private record Span(double start, double end) {}
    private final Vec3 from, dir;
    private final List<Span> crossings;
    final Vec3 end;
    final boolean reached;
    final double left;

    private FairyPath(Vec3 from, Vec3 dir, Vec3 end, boolean reached, double left, List<Span> crossings) {
        this.from = from;
        this.dir = dir;
        this.end = end;
        this.reached = reached;
        this.left = left;
        this.crossings = crossings;
    }

    void show(ServerLevel level) {
        for (Span span : crossings) {
            Net.fx(level, 13, from.add(dir.scale(span.start)), from.add(dir.scale(span.end)));
        }
    }

    static FairyPath trace(ServerLevel level, LivingEntity user, Vec3 from, Vec3 to, double budget) {
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (length < EPS) return new FairyPath(from, Vec3.ZERO, to, true, budget, List.of());
        Vec3 dir = delta.scale(1 / length);
        // Retain vanilla's exact clip for unmodified attacks in loaded chunks.
        boolean ordinary = budget < 0;
        if (ordinary && level.hasChunksAt(BlockPos.containing(Math.min(from.x, to.x), Math.min(from.y, to.y), Math.min(from.z, to.z)),
                BlockPos.containing(Math.max(from.x, to.x), Math.max(from.y, to.y), Math.max(from.z, to.z)))) {
            Vec3 end = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, user)).getLocation();
            return new FairyPath(from, dir, end, end.distanceToSqr(to) <= .00001, -1, List.of());
        }
        budget = Math.max(0, budget);
        List<Span> walls = new ArrayList<>();
        var context = CollisionContext.of(user);
        // DDA visits only cells along the ray, not the entire enclosing box. Never ask
        // for the block state of a cell in a missing chunk, even for a delayed hit.
        Double boundary = BlockGetter.traverseBlocks(from, to, walls, (spans, pos) -> {
            if (!level.hasChunkAt(pos)) {
                Span unloaded = intersect(from, dir, length, new AABB(pos));
                return unloaded == null ? null : unloaded.start;
            }
            var state = level.getBlockState(pos);
            if (!state.isAir()) {
                for (AABB part : state.getCollisionShape(level, pos, context).toAabbs()) {
                    Span hit = intersect(from, dir, length, part.move(pos));
                    if (hit != null) spans.add(hit);
                }
            }
            // Fence/wall shapes may project above their own block. Duplicate spans
            // and intersecting boxes from a compound shape are merged below.
            BlockPos below = pos.below();
            var lower = level.getBlockState(below);
            if (lower.hasLargeCollisionShape()) {
                for (AABB part : lower.getCollisionShape(level, below, context).toAabbs()) {
                    if (part.maxY <= 1) continue;
                    Span hit = intersect(from, dir, length, part.move(below));
                    if (hit != null) spans.add(hit);
                }
            }
            return null;
        }, spans -> null);
        double stop = boundary == null ? length : boundary;
        walls.sort(Comparator.comparingDouble(Span::start));
        List<Span> crossings = new ArrayList<>();
        for (int i = 0; i < walls.size();) {
            Span first = walls.get(i++);
            if (first.start >= stop) break;
            double end = first.end;
            while (i < walls.size() && walls.get(i).start <= end + EPS)
                end = Math.max(end, walls.get(i++).end);
            end = Math.min(stop, end);
            double thickness = end - first.start;
            if (thickness > budget + EPS) {
                stop = first.start + budget;
                budget = 0;
                break;
            }
            crossings.add(new Span(first.start, end));
            budget = Math.max(0, budget - thickness);
        }
        return new FairyPath(from, dir, from.add(dir.scale(stop)), stop >= length - EPS, ordinary ? -1 : budget, crossings);
    }

    /** Slab intersection handles starting inside a shape and ignores isolated edge touches. */
    private static Span intersect(Vec3 origin, Vec3 direction, double length, AABB box) {
        double enter = 0, exit = length;
        for (int axis = 0; axis < 3; axis++) {
            double v = axis == 0 ? direction.x : axis == 1 ? direction.y : direction.z;
            double p = axis == 0 ? origin.x : axis == 1 ? origin.y : origin.z;
            double lo = axis == 0 ? box.minX : axis == 1 ? box.minY : box.minZ;
            double hi = axis == 0 ? box.maxX : axis == 1 ? box.maxY : box.maxZ;
            if (Math.abs(v) < 1.0e-12) {
                if (p < lo || p >= hi) return null;
            } else {
                double a = (lo - p) / v, b = (hi - p) / v;
                enter = Math.max(enter, Math.min(a, b));
                exit = Math.min(exit, Math.max(a, b));
                if (exit - enter < EPS) return null;
            }
        }
        return new Span(enter, exit);
    }
}
