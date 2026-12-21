package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Biot-Savart against the closed forms for straight filaments. */
class VortexTest {

    private static final double EPS = 1e-6;

    @Test
    void longSegmentIsAnInfiniteLineVortex() {
        // a filament along +y through the origin, seen at x = 2: speed 1 / (2 pi h), downward behind it
        Vector3D v = Vortex.segment(new Vector3D(2, 0, 0), new Vector3D(0, -1e6, 0), new Vector3D(0, 1e6, 0), EPS);
        assertEquals(0, v.getX(), 1e-12);
        assertEquals(0, v.getY(), 1e-12);
        assertEquals(-1 / (2 * Math.PI * 2), v.getZ(), 1e-9);
    }

    @Test
    void segmentMatchesTheAngleFormula() {
        // v = (cos b1 - cos b2) / (4 pi h) for a segment seen at distance h: here from -1 to 2 along y, h = 1
        Vector3D v = Vortex.segment(new Vector3D(0, 0, 1), new Vector3D(0, -1, 0), new Vector3D(0, 2, 0), EPS);
        double expected = (1 / Math.sqrt(2) + 2 / Math.sqrt(5)) / (4 * Math.PI);
        assertEquals(expected, v.getNorm(), 1e-12);
        assertEquals(expected, v.getX(), 1e-12); // y x z = +x
    }

    @Test
    void semiInfiniteIsHalfALineAtItsStart() {
        Vector3D v = Vortex.semiInfinite(new Vector3D(0, 0, 3), Vector3D.ZERO, Vector3D.PLUS_I, EPS);
        assertEquals(1 / (4 * Math.PI * 3), v.getNorm(), 1e-12);
        assertEquals(-1 / (4 * Math.PI * 3), v.getY(), 1e-12); // x x z = -y
        Vector3D far = Vortex.semiInfinite(new Vector3D(-1e6, 0, 1), Vector3D.ZERO, Vector3D.PLUS_I, EPS);
        assertEquals(0, far.getNorm(), 1e-9); // far upstream of its start it does almost nothing
    }

    @Test
    void semiInfiniteIsTheLimitOfLongSegments() {
        Vector3D p = new Vector3D(0.3, -0.7, 0.4);
        Vector3D a = new Vector3D(0.1, 0.2, -0.1);
        Vector3D semi = Vortex.semiInfinite(p, a, Vector3D.PLUS_I, EPS);
        Vector3D seg = Vortex.segment(p, a, a.add(1e7, Vector3D.PLUS_I), EPS);
        assertEquals(0, semi.subtract(seg).getNorm(), 1e-9);
    }

    @Test
    void theCoreKeepsPointsOnAFilamentFinite() {
        Vector3D v = Vortex.segment(new Vector3D(0, 0.5, 0), Vector3D.ZERO, Vector3D.PLUS_J, 0.01);
        assertEquals(0, v.getNorm(), 1e-12);
        Vector3D near = Vortex.segment(new Vector3D(0, 0.5, 1e-9), Vector3D.ZERO, Vector3D.PLUS_J, 0.01);
        assertEquals(true, near.getNorm() < 1);
    }
}
