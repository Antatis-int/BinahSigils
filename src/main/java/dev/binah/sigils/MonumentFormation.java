package dev.binah.sigils;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Client-only charge poses. The actual launch points and target selection belong to Barrage. */
final class MonumentFormation {
    private static final double[][] ROWS = {
            // Offset to either side, height from feet, distance behind the player.
            {1.72, 1.48, .50}, {1.42, 2.44, .60}, {.80, 3.13, .70}, {0, 3.38, .78}
    };
    private static final double HEIGHT = 1.23, FOCUS = 5, SCALE = .24;
    private static final double LENGTH = 4.5 * SCALE, RADIUS = .131;
    private static final double[] FIT = {1, .85, .70, .55};
    private final Player player;
    private final Vec3 pivot, flat, side, look, focus;
    private final AABB body;
    private final double tilt, close;

    record Pose(Vec3 rear, Vec3 axis, float scale) {}

    // Both views share this 50-tick reference timeline. A charge reduction speeds up all phases.
    static double growth(double age, int index) {
        // Starts at 0,4,...,24. The seventh cue reaches full size at tick 30.
        return smooth((age - 4 * index) / 6);
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t*t*(3-2*t);
    }

    MonumentFormation(Player player, float partial, double age) {
        this.player = player;
        Vec3 feet = player.getPosition(partial);
        pivot = feet.add(0, HEIGHT, 0);
        body = player.getBoundingBox().move(feet.subtract(player.position()));
        flat = Vec3.directionFromRotation(0, player.getViewYRot(partial)).normalize();
        side = new Vec3(-flat.z, 0, flat.x);
        look = player.getViewVector(partial).normalize();
        focus = pivot.add(look.scale(FOCUS));
        tilt = 1 - smooth((Math.abs(player.getViewXRot(partial)) - 45) / 30);
        close = smooth((age - 30) / 7);
    }

    Pose pose(int index, double growth) {
        if (growth <= 0) return null;
        double[] row = ROWS[index / 2];
        double x = index % 2 == 0 ? -row[0] : row[0];
        Vec3 offset = side.scale(x).add(0, row[1] - HEIGHT, 0).subtract(flat.scale(row[2]));
        double inward = tilt * (.73 * growth + .27 * close);
        for (double fit : FIT) {
            Vec3 rear = pivot.add(offset.scale(fit)).add(0, -.24 * (1 - growth), 0);
            Vec3 axis = look.lerp(focus.subtract(rear).normalize(), inward).normalize();
            // Reserve the full length even when only the first sliver has appeared.
            // Test the path to the tail as well, so a cue cannot appear beyond a thin wall.
            AABB bounds = new AABB(rear, rear.add(axis.scale(LENGTH))).inflate(RADIUS);
            if (bounds.intersects(body)) continue;
            if (player.level().getBlockCollisions(player, bounds).iterator().hasNext()) continue;
            if (player.level().clip(new ClipContext(pivot, rear, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS)
                return new Pose(rear, axis, (float)(SCALE * growth));
        }
        return null;
    }
}
