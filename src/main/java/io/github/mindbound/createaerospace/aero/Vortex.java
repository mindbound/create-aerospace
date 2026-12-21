package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;

/**
 * Velocities induced by straight vortex filaments of unit circulation (Biot-Savart), with a small core so that a
 * point on a filament gets a finite velocity. The core enters as {@code eps^2 |r0|^2} added to the usual
 * {@code |r1 x r2|^2}, eps the distance from the filament where it acts (a common cut-off; beyond a few core radii it
 * changes nothing).
 */
final class Vortex {

    private static final double INV_4PI = 1 / (4 * Math.PI);

    private Vortex() {}

    /** Velocity at {@code p} from a filament running from {@code a} to {@code b} (circulation along a to b). */
    static Vector3D segment(Vector3D p, Vector3D a, Vector3D b, double eps) {
        Vector3D r1 = p.subtract(a);
        Vector3D r2 = p.subtract(b);
        Vector3D r0 = b.subtract(a);
        double n1 = r1.getNorm();
        double n2 = r2.getNorm();
        if (n1 < 1e-12 || n2 < 1e-12) {
            return Vector3D.ZERO;
        }
        Vector3D c = r1.crossProduct(r2);
        double denom = c.getNorm2Sq() + eps * eps * r0.getNorm2Sq();
        if (denom < 1e-24) {
            return Vector3D.ZERO;
        }
        double k = INV_4PI * r0.dotProduct(r1.scalarMultiply(1 / n1).subtract(r2.scalarMultiply(1 / n2))) / denom;
        return c.scalarMultiply(k);
    }

    /** Velocity at {@code p} from a filament leaving {@code a} along the unit vector {@code dir} to infinity. */
    static Vector3D semiInfinite(Vector3D p, Vector3D a, Vector3D dir, double eps) {
        Vector3D r1 = p.subtract(a);
        double n1 = r1.getNorm();
        if (n1 < 1e-12) {
            return Vector3D.ZERO;
        }
        Vector3D c = dir.crossProduct(r1);
        double denom = c.getNorm2Sq() + eps * eps;
        if (denom < 1e-24) {
            return Vector3D.ZERO;
        }
        return c.scalarMultiply(INV_4PI * (1 + dir.dotProduct(r1) / n1) / denom);
    }

    /**
     * Velocity at {@code p} from a horseshoe vortex: a filament coming in from infinity downstream to {@code a}, the
     * bound part from {@code a} to {@code b}, and a filament leaving {@code b} downstream ({@code wake}, unit).
     */
    static Vector3D horseshoe(Vector3D p, Vector3D a, Vector3D b, Vector3D wake, double eps) {
        return segment(p, a, b, eps).add(semiInfinite(p, b, wake, eps)).subtract(semiInfinite(p, a, wake, eps));
    }
}
