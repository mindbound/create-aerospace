package io.github.mindbound.createaerospace.aero;

/**
 * Steady gliding flight from a lift and drag polar: stall speed, best glide and minimum sink, with Sable's universal
 * drag (a damping force mu m v along the velocity) or without it. Exact glide equilibrium: lift = W cos(gamma),
 * drag + mu m V = W sin(gamma).
 */
public final class Glide {

    private Glide() {}

    /**
     * Air density per unit of Sable's air pressure (1.0 at sea level): Wind Tunnel's scale, so a block weighing about
     * a tonne can fly on wings of a few blocks (decided 2026-12-20).
     */
    public static final double DENSITY_PER_PRESSURE = 0.2;

    /** Lift and drag coefficients at an angle of attack (radians): {CL, CD}, and what else a polar adds after them. */
    @FunctionalInterface
    public interface Polar {
        double[] at(double alpha);
    }

    /**
     * @param density        air density, mass units per m^3 (0.2 x Sable's pressure in the pack)
     * @param area           reference area, m^2 (the area the polar's coefficients are based on)
     * @param mass           the craft's mass (Sable's units)
     * @param gravity        m/s^2 (11 in Sable's Overworld)
     * @param universalDrag  Sable's linear damping, 1/s (0.09), or 0 for none
     * @param extraDragArea  drag area of everything that isn't a wing strip (CD x area), m^2
     */
    public record Conditions(double density, double area, double mass, double gravity, double universalDrag,
                             double extraDragArea) {
        public double weight() {
            return mass * gravity;
        }

        /** Without what the wings can't help: Sable's drag and that of all that isn't wing. */
        public Conditions wingsAlone() {
            return new Conditions(density, area, mass, gravity, 0, 0);
        }
    }

    /** One steady glide: at angle of attack {@code alpha}, airspeed {@code speed}, the glide ratio and sink rate. */
    public record Point(double alpha, double lift, double drag, double speed, double ratio, double sinkRate,
                        double aeroDrag, double universalDrag) {}

    /**
     * What a polar gives over {@code alphaMin..alphaMax}, the angles flown (up to the stall). With Sable's universal
     * drag the best glide often lies at the stall: compare its angle with alphaMax. Null points if nothing glides.
     */
    public record Result(double maxLift, double stallSpeed, Point bestGlide, Point minSink) {}

    /**
     * The polar sampled at {@code n + 1} evenly spaced angles over {@code lo..hi} and interpolated linearly between
     * them (the end values outside): {@link #solve} asks a polar about 1,700 times, and a craft's runtime polar costs
     * a lifting-system solve each time. With the 240 intervals solve samples, its sampled maximum lift is unchanged
     * and the glide optima move by a fraction of a sample step.
     */
    public static Polar tabulate(Polar polar, double lo, double hi, int n) {
        if (!(hi > lo) || n < 1) {
            throw new IllegalArgumentException("a polar needs a range and at least one interval");
        }
        double[][] table = new double[n + 1][];
        for (int s = 0; s <= n; s++) {
            table[s] = polar.at(lo + (hi - lo) * s / n).clone();
        }
        return alpha -> {
            double x = (alpha - lo) / (hi - lo) * n;
            if (!(x > 0)) { // NaN too
                return table[0].clone();
            }
            if (x >= n) {
                return table[n].clone();
            }
            int s = (int) x;
            double t = x - s;
            double[] a = table[s].clone(), b = table[s + 1];
            for (int k = 0; k < a.length; k++) {
                a[k] += t * (b[k] - a[k]);
            }
            return a;
        };
    }

    /** The steady glide at one angle of attack, or null if the polar gives no lift there or there is no air. */
    public static Point at(Polar polar, double alpha, Conditions k) {
        if (!(k.density() > 0 && k.area() > 0 && k.weight() > 0)) {
            return null;
        }
        double[] c = polar.at(alpha);
        double cl = c[0];
        double cd = c[1] + k.extraDragArea() / k.area();
        if (!(cl > 1e-9) || !(cd >= 0)) {
            return null;
        }
        double w = k.weight();
        double half = 0.5 * k.density() * k.area();
        // (q S CL)^2 + (q S CD + mu m V)^2 = W^2 rises with V from -W^2 at V = 0; bracket and bisect.
        double hi = Math.sqrt(w / (half * Math.hypot(cl, cd)));
        double lo = 0;
        for (int it = 0; it < 200; it++) {
            double v = 0.5 * (lo + hi);
            double l = half * v * v * cl;
            double d = half * v * v * cd + k.universalDrag() * k.mass() * v;
            if (l * l + d * d > w * w) {
                hi = v;
            } else {
                lo = v;
            }
        }
        double v = 0.5 * (lo + hi);
        double aero = half * v * v * cd;
        double damp = k.universalDrag() * k.mass() * v;
        double lift = half * v * v * cl;
        double drag = aero + damp;
        return new Point(alpha, cl, cd, v, lift / drag, v * drag / w, aero, damp);
    }

    public static Result solve(Polar polar, double alphaMin, double alphaMax, Conditions k) {
        int samples = 240;
        double maxLift = 0;
        for (int s = 0; s <= samples; s++) {
            double cl = polar.at(alphaMin + (alphaMax - alphaMin) * s / samples)[0];
            if (cl > maxLift) { // NaN never is
                maxLift = cl;
            }
        }
        double stall = maxLift > 0 && k.density() > 0 && k.area() > 0
                ? Math.sqrt(2 * k.weight() / (k.density() * k.area() * maxLift)) : Double.NaN;
        Point best = optimise(polar, alphaMin, alphaMax, k, samples, true);
        Point sink = optimise(polar, alphaMin, alphaMax, k, samples, false);
        return new Result(maxLift, stall, best, sink);
    }

    // The best glide ratio (or the least sink) over the range: sampled, then refined by golden section around the best
    // sample.
    private static Point optimise(Polar polar, double lo, double hi, Conditions k, int samples, boolean ratio) {
        double step = (hi - lo) / samples;
        int bestIndex = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int s = 0; s <= samples; s++) {
            Point p = at(polar, lo + step * s, k);
            double score = score(p, ratio);
            if (score > bestScore) {
                bestScore = score;
                bestIndex = s;
            }
        }
        if (bestIndex < 0 || bestScore == Double.NEGATIVE_INFINITY) {
            return null;
        }
        double a = lo + step * Math.max(0, bestIndex - 1);
        double b = lo + step * Math.min(samples, bestIndex + 1);
        double g = (Math.sqrt(5) - 1) / 2;
        double x1 = b - g * (b - a), x2 = a + g * (b - a);
        double f1 = score(at(polar, x1, k), ratio), f2 = score(at(polar, x2, k), ratio);
        for (int it = 0; it < 60; it++) {
            if (f1 > f2) {
                b = x2;
                x2 = x1;
                f2 = f1;
                x1 = b - g * (b - a);
                f1 = score(at(polar, x1, k), ratio);
            } else {
                a = x1;
                x1 = x2;
                f1 = f2;
                x2 = a + g * (b - a);
                f2 = score(at(polar, x2, k), ratio);
            }
        }
        Point refined = at(polar, 0.5 * (a + b), k);
        Point sampled = at(polar, lo + step * bestIndex, k);
        return score(refined, ratio) >= score(sampled, ratio) ? refined : sampled;
    }

    private static double score(Point p, boolean ratio) {
        if (p == null) {
            return Double.NEGATIVE_INFINITY;
        }
        return ratio ? p.ratio() : -p.sinkRate();
    }
}
