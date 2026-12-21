package io.github.mindbound.createaerospace.aeropanel;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The maths of shaping by hand, kept apart from the client so tests can run it: which grid point the view ray picks,
 * where along a drag axis the ray points, and snapping. Positions and directions are in one space (the world, or a
 * Sable craft's plot space with the ray brought into it).
 */
public final class AeroPanelGizmo {

    private AeroPanelGizmo() {}

    /** The fine drag step, 1/128 block. */
    public static final double FINE_STEP = 1 / 128.0;
    /** The coarse (snap) drag step, 1/16 block: one pixel. */
    public static final double COARSE_STEP = 1 / 16.0;
    /** How far off the view ray, as an angle, a point may lie and still be picked. */
    public static final double PICK_ANGLE = Math.toRadians(2.5);

    /**
     * Where along the axis line {@code point + s * axis} the view ray {@code eye + t * look} passes closest, as s, or
     * NaN when the ray runs (nearly) along the axis or the closest place is behind the eye.
     */
    public static double closestOnAxis(Vec3 point, Vec3 axis, Vec3 eye, Vec3 look) {
        Vec3 w = point.subtract(eye);
        double a = axis.dot(axis);
        double b = axis.dot(look);
        double c = look.dot(look);
        double d = axis.dot(w);
        double e = look.dot(w);
        double denominator = a * c - b * b;
        if (a == 0 || c == 0 || denominator < 1e-9 * a * c) {
            return Double.NaN;
        }
        double s = (b * e - c * d) / denominator;
        double t = (a * e - b * d) / denominator;
        return t < 0 ? Double.NaN : s;
    }

    /**
     * The index of the point the view ray picks: the one at the smallest angle from the ray, within
     * {@code maxAngle} radians and {@code reach} blocks of the eye; a nearer point wins a tie. -1 if none.
     */
    public static int pick(List<Vec3> points, Vec3 eye, Vec3 look, double maxAngle, double reach) {
        Vec3 dir = look.normalize();
        double cosLimit = Math.cos(maxAngle);
        int best = -1;
        double bestCos = cosLimit;
        double bestDistance = Double.MAX_VALUE;
        for (int k = 0; k < points.size(); k++) {
            Vec3 to = points.get(k).subtract(eye);
            double distance = to.length();
            if (distance > reach || distance < 1e-6) {
                continue;
            }
            double cos = to.dot(dir) / distance;
            if (cos > bestCos + 1e-9 || (Math.abs(cos - bestCos) <= 1e-9 && distance < bestDistance)) {
                best = k;
                bestCos = cos;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** The value rounded to the nearest multiple of {@code step}. */
    public static double snap(double value, double step) {
        return Math.round(value / step) * step;
    }
}
