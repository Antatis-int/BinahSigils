package dev.binah.sigils;

import java.util.Random;

/** Visual coordinates in a plane perpendicular to the shot. No camera, clock or world RNG. */
final class SlashPattern {
    private SlashPattern() {}

    // Signed distances from the aim line. Endpoints are always on the line.
    private static final double[][] PROFILES = {
            {0, .65, 1, .60, 0},
            {0, .68, 1, -1, -.63, 0},
            {0, 1, .48, -.95, -.42, .71, 0}
    };

    record Style(long seed, int shape, int heading) {
        Style {
            if (shape < 0 || shape >= PROFILES.length || heading < 0 || heading >= 360)
                throw new IllegalArgumentException("Unknown slash style");
        }
    }

    record Blade(double distance, double x, double y, double angle, double width, double height, double trail) {}

    static Style choose(Random random, Style previous) {
        int roll = random.nextInt(100);
        int shape = roll < 35 ? 0 : roll < 80 ? 1 : 2;
        int heading = previous != null && previous.shape == shape
                ? (previous.heading + 60 + random.nextInt(241)) % 360 : random.nextInt(360);
        return new Style(random.nextLong(), shape, heading);
    }

    /** Resolve a whole cast once, including the extents of fully opened blades and trails. */
    static Blade[] build(Style style, boolean mirror, double length, double radius) {
        if (!Double.isFinite(length) || length < .15 || !Double.isFinite(radius) || radius <= 0)
            return new Blade[0];
        // Allow for small coordinate subtraction errors at long world coordinates.
        int count = Math.max(3, (int)Math.ceil(Math.min(54, length) * 34 / 30 - 1e-6));
        Blade[] blades = new Blade[count];
        Random rng = new Random(style.seed);
        double[] profile = PROFILES[style.shape];
        int last = profile.length - 1;
        double[] knots = new double[last+1], x = new double[last+1], y = new double[last+1];
        knots[last] = 1;
        double peak = radius * (.20 + .15 * rng.nextDouble());
        for (int j = 1; j < last; j++) {
            knots[j] = (j + jitter(rng, .22)) / last;
            double a = Math.toRadians(style.heading + (j == 1 ? 0 : jitter(rng, 22)));
            double r = peak * profile[j];
            x[j] = r * StrictMath.cos(a);
            y[j] = r * StrictMath.sin(a);
        }

        int segment = 0, nextShort = 3 + rng.nextInt(3);
        int firstSide = rng.nextBoolean() ? 1 : -1;
        int secondSide = rng.nextBoolean() ? 1 : -1;
        double previous = 0, twoBack = 0;
        for (int i = 0; i < count; i++) {
            // Alternate the long cuts too. Prevent every other blade from retracing
            // the same diagonal when the viewer looks straight down the aim line.
            double tilt = inclination(rng, previous, twoBack);
            twoBack = previous;
            previous = tilt;
            boolean odd = (i & 1) != 0;
            double angle = Math.toRadians(tilt) * (mirror != odd ? 1 : -1);
            double c = StrictMath.cos(angle), s = StrictMath.sin(angle);
            double u = (i + .5 + jitter(rng, .2)) / count;
            double distance = u * length;
            while (u > knots[segment+1]) segment++;
            double blend = smooth((u - knots[segment]) / (knots[segment+1] - knots[segment]));
            double spread = smooth(distance / 2) * smooth((1 - u) * 10);
            double noise = .075 * radius * StrictMath.sqrt(rng.nextDouble());
            double phase = 2 * Math.PI * rng.nextDouble();
            // Shift across the blade, reversing the offset on its next pass.
            // The first crossings fan out, then the world-space arc takes over.
            int side = (odd ? secondSide : firstSide) * ((i & 2) == 0 ? 1 : -1);
            double near = 1 - smooth(distance / Math.min(8, length * .24));
            double across = side * radius * (.025 + .165 * near) * (.68 + .32 * rng.nextDouble());
            double cx = x[segment] + (x[segment+1] - x[segment]) * blend + noise * StrictMath.cos(phase) - s*across;
            double cy = y[segment] + (y[segment+1] - y[segment]) * blend + noise * StrictMath.sin(phase) + c*across;
            double scale = spread / Math.max(1, StrictMath.hypot(cx, cy) / (.425 * radius));
            cx *= scale;
            cy *= scale;
            boolean shortCut = i == nextShort;
            if (shortCut) nextShort += 3 + rng.nextInt(3);
            double width = radius * spread * (shortCut ? .7 + .4 * rng.nextDouble() : 1.3 + .5 * rng.nextDouble());
            double height = radius * spread * (.25 + .175 * Math.min(1, distance / 30));
            // Leave space between the camera and the nearest end of each trail.
            double trail = i % 2 == 0 ? 2 * Math.min(2, Math.min(.55 * distance, length-distance)) : 0;

            // Clip the two ends independently. The farthest of the two long edges
            // determines the available chord, so all four corners stay in the hit disk.
            double along = cx*c + cy*s;
            double edge = Math.abs(cy*c - cx*s) + height/2;
            double limit = StrictMath.sqrt(Math.max(0, radius*radius - edge*edge));
            double low = Math.max(-width/2, -limit - along);
            double high = Math.min(width/2, limit - along);
            double shift = (low + high)/2;
            blades[i] = new Blade(distance, cx + c*shift, cy + s*shift, angle, high-low, height, trail);
        }
        return blades;
    }

    // Adjacent slopes cross at an acute angle of at least 55 degrees.
    // Of the 33+ available degrees, omit the 32 nearest the last same-side cut.
    private static double inclination(Random rng, double previous, double twoBack) {
        double lo = previous == 0 ? 20 : Math.max(20, 55 - previous);
        double hi = Math.min(68, 125 - previous);
        double before = Math.max(0, twoBack - 16 - lo);
        double after = Math.max(lo, twoBack + 16);
        double pick = rng.nextDouble() * (before + Math.max(0, hi - after));
        return pick < before ? lo + pick : after + (pick - before);
    }

    private static double jitter(Random rng, double amplitude) {
        return (2 * rng.nextDouble() - 1) * amplitude;
    }

    private static double smooth(double t) {
        t = Math.min(1, Math.max(0, t));
        return t * t * (3 - 2*t);
    }
}
