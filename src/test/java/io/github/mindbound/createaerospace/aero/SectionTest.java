package io.github.mindbound.createaerospace.aero;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The section model: its curves, and what shapes give against published NACA section data. */
class SectionTest {

    /** NACA 4-digit thickness over chord (both surfaces), open trailing edge. */
    static double naca4Thickness(double t, double x) {
        return 10 * t * (0.2969 * Math.sqrt(x) - 0.1260 * x - 0.3516 * x * x + 0.2843 * x * x * x - 0.1015 * x * x * x * x);
    }

    /** NACA mpxx sampled at n points, cosine spaced unless {@code even} (as on a panel grid). */
    static Section naca(double m, double p, double t, int n, boolean even) {
        double[] x = new double[n], z = new double[n], th = new double[n];
        for (int k = 0; k < n; k++) {
            double s = k / (double) (n - 1);
            x[k] = even ? s : 0.5 * (1 - Math.cos(Math.PI * s));
            z[k] = m == 0 ? 0 : ThinAirfoilTest.naca4(m, p, x[k]);
            th[k] = naca4Thickness(t, x[k]);
        }
        return Section.fromShape(x, z, th);
    }

    @Test
    void naca4DigitSectionsAgainstReport669() {
        // NACA Report 669 (Jacobs and Abbott 1939), table III: cl_max, alpha_L0 (deg), cm_ac; variable-density tunnel,
        // effective Re about 8e6
        double[][] data = {
                // m, p, t, cl_max, alpha_L0, cm_ac
                {0, 0, 0.06, 0.91, 0, 0}, {0, 0, 0.09, 1.39, 0, 0}, {0, 0, 0.12, 1.66, 0, 0},
                {0, 0, 0.15, 1.66, 0, 0}, {0, 0, 0.18, 1.53, 0, 0}, {0, 0, 0.21, 1.48, 0, 0},
                {0.02, 0.4, 0.12, 1.72, -2.0, -0.043}, {0.02, 0.4, 0.15, 1.66, -1.7, -0.040}, {0.02, 0.4, 0.18, 1.53, -1.9, -0.038},
                {0.04, 0.4, 0.12, 1.74, -4.0, -0.088}, {0.04, 0.4, 0.15, 1.72, -4.0, -0.085}, {0.04, 0.4, 0.18, 1.57, -3.7, -0.078},
        };
        for (double[] d : data) {
            Section s = naca(d[0], d[1], d[2], 101, false);
            String name = String.format("NACA %d%d%02d", (int) Math.round(d[0] * 100), (int) Math.round(d[1] * 10), (int) Math.round(d[2] * 100));
            assertEquals(d[3], s.maxLift(), 0.06, name + " cl_max");
            assertEquals(d[4], Math.toDegrees(s.zeroLiftAngle()), 0.5, name + " alpha_L0");
            assertEquals(d[5], s.zeroLiftMoment(), 0.008, name + " cm");
            assertTrue(s.minLift() < 0 && -s.minLift() <= s.maxLift() + 1e-12, name + " negative stall");
        }
    }

    @Test
    void naca0012AgainstLadson() {
        // Ladson, NASA TM-4074 (1988), Re 6e6: a0 0.107 to 0.109 per degree; cd at zero lift 0.0080 with fixed
        // transition (0.0065 free)
        Section s = naca(0, 0, 0.12, 101, false);
        assertEquals(0.108, Math.toRadians(s.liftSlope()), 0.0015);
        assertEquals(0.0080, s.drag(0), 0.0006);
        // NACA Report 824, p. 31: thin-airfoil slope, 0.110 per degree, for 6 to 10 % sections
        assertEquals(0.110, Math.toRadians(naca(0, 0, 0.06, 101, false).liftSlope()), 0.001);
        // NACA Report 669, table III: the 0021's slope is 0.093 per degree against the 0012's 0.099
        assertEquals(0.093 / 0.099, naca(0, 0, 0.21, 101, false).liftSlope() / s.liftSlope(), 0.01);
    }

    @Test
    void theShapeOfTheNoseDecidesTheStall() {
        // a NACA 0012 drawn on a panel grid (one or two blocks of chord) keeps its round-nose maximum lift
        assertEquals(1.66, naca(0, 0, 0.12, 9, true).maxLift(), 0.02);
        assertEquals(1.66, naca(0, 0, 0.12, 17, true).maxLift(), 0.02);
        // a wedge nose and a slab's flat face stall like thin plates, at DATCOM's 0.80
        int n = 17;
        double[] x = new double[n], z = new double[n], wedge = new double[n], slab = new double[n];
        for (int k = 0; k < n; k++) {
            x[k] = k / (n - 1.0);
            wedge[k] = 0.12 * (1 - Math.abs(2 * x[k] - 1));
            slab[k] = 0.12;
        }
        assertEquals(0.80, Section.fromShape(x, z, wedge).maxLift(), 1e-9);
        Section flat = Section.fromShape(x, z, slab);
        assertEquals(0.80, flat.maxLift(), 1e-9);
        // and the slab pays for both blunt edges: Hoerner's base drag behind, the flat face in front
        assertTrue(flat.minDrag() > 10 * naca(0, 0, 0.12, 101, false).minDrag(), "slab cd0 " + flat.minDrag());
        assertEquals(0.97 * 0.12, flat.minDrag(), 0.02, "a slab as a long rectangle, CD about 1 on its depth");
        // a nose half as thick as the section lies in between
        double[] half = slab.clone();
        half[0] = 0.06;
        double mid = Section.fromShape(x, z, half).maxLift();
        assertTrue(mid > 0.8 && mid < 1.66);
    }

    @Test
    void theCurvesAreSmoothAllTheWayRound() {
        for (Section s : new Section[] {naca(0.04, 0.4, 0.12, 101, false), naca(0, 0, 0.06, 101, false), naca(0.06, 0.4, 0.15, 17, true)}) {
            double step = Math.toRadians(0.01);
            double[] prev = new double[3], cur = new double[3], next = new double[3];
            s.coefficients(-Math.PI - step, prev);
            s.coefficients(-Math.PI, cur);
            double best = Double.NEGATIVE_INFINITY, worst = Double.POSITIVE_INFINITY;
            for (double a = -Math.PI; a <= Math.PI; a += step) {
                s.coefficients(a + step, next);
                for (int k = 0; k < 3; k++) {
                    // no jumps: never steeper than 1 per degree (the stall's drop is the steepest part)
                    assertTrue(Math.abs(next[k] - cur[k]) < 0.01, "jump " + k + " at " + Math.toDegrees(a));
                    // the slope changes smoothly too: second differences stay small
                    assertTrue(Math.abs(next[k] - 2 * cur[k] + prev[k]) < 2e-5, "kink " + k + " at " + Math.toDegrees(a));
                }
                assertTrue(cur[1] > 0);
                best = Math.max(best, cur[0]);
                worst = Math.min(worst, cur[0]);
                double[] t = prev;
                prev = cur;
                cur = next;
                next = t;
            }
            assertEquals(s.maxLift(), best, 1e-6);
            assertEquals(s.minLift(), worst, 1e-6);
            assertEquals(s.maxLift(), s.lift(s.stallAngle()), 1e-9);
            assertEquals(0, s.lift(s.zeroLiftAngle()), 1e-12);
            assertEquals(s.zeroLiftMoment(), s.moment(s.zeroLiftAngle()), 1e-12);
            // a flat plate's broadside, and reversed flow
            assertEquals(0, s.lift(Math.PI / 2), 1e-12);
            assertEquals(s.normalForce(), s.drag(Math.PI / 2), 1e-12);
            assertEquals(0, s.lift(Math.PI), 1e-12);
            assertEquals(s.minDrag(), s.drag(Math.PI), 1e-12);
        }
    }

    @Test
    void camberedThinPlatesWorkAroundTheirIdealAngle() {
        // a circular-arc plate (sharp-edged, 6 % thick, on 17 grid points): it stalls at the leading edge, so camber
        // moves its whole working range with the ideal angle (0 for an arc) instead of shrinking it (estimate)
        int n = 17;
        for (double h : new double[] {0.02, 0.04, 0.08}) {
            double[] x = new double[n], z = new double[n], t = new double[n];
            for (int k = 0; k < n; k++) {
                x[k] = k / (n - 1.0);
                z[k] = 4 * h * x[k] * (1 - x[k]);
                t[k] = 0.06;
            }
            Section s = Section.fromShape(x, z, t);
            double up = s.stallAngle(), down = s.zeroLiftAngle() + (1 + Section.ROUNDING) * s.minLift() / s.liftSlope();
            assertTrue(Math.toDegrees(up) > 6 && Math.toDegrees(down) < -6, "h " + h + ": " + Math.toDegrees(up) + ", " + Math.toDegrees(down));
            assertTrue(s.maxLift() > 0.8 && s.maxLift() <= 1.6 + 1e-12);
            assertTrue(s.lift(Math.toRadians(4)) > s.lift(0), "lift must still rise at 4 deg");
        }
    }

    @Test
    void deepCamberIsHeld() {
        // a panel bent into a U: thin-airfoil theory would give -50 degrees; held to -15
        int n = 17;
        double[] x = new double[n], z = new double[n], t = new double[n];
        for (int k = 0; k < n; k++) {
            x[k] = k / (n - 1.0);
            z[k] = 1.6 * x[k] * (1 - x[k]);
            t[k] = 0.06;
        }
        Section s = Section.fromShape(x, z, t);
        assertEquals(-15, Math.toDegrees(s.zeroLiftAngle()), 1e-9);
        assertTrue(s.stallAngle() > 0 && s.lift(0) > 0, "stalls at " + Math.toDegrees(s.stallAngle()));
    }

    @Test
    void thickPiecesDragLikeBluffBodies() {
        // a slab twice as thick as its chord, and a round one: no more than a few times their thickness in drag
        // (NACA TN 3038, Delany and Sorensen: about 2.2 for a sharp-edged rectangle twice as wide as it is deep)
        int n = 9;
        double[] x = new double[n], z = new double[n], slab = new double[n], round = new double[n];
        for (int k = 0; k < n; k++) {
            x[k] = k / (n - 1.0);
            slab[k] = 2;
            round[k] = 2 * Math.sqrt(Math.max(0, 1 - Math.pow(2 * x[k] - 1, 2)));
        }
        double flat = Section.fromShape(x, z, slab).minDrag() / 2;
        double curved = Section.fromShape(x, z, round).minDrag() / 2;
        assertTrue(flat > 1.5 && flat < 2.5, "slab cd on its thickness " + flat);
        assertTrue(curved > 0.5 && curved < 1.5, "round cd on its thickness " + curved);
    }

    @Test
    void anglesWrapRound() {
        Section s = naca(0.04, 0.4, 0.12, 101, false);
        double[] a = new double[3], b = new double[3];
        for (double deg = -170; deg <= 170; deg += 17) {
            s.coefficients(Math.toRadians(deg), a);
            for (double turns : new double[] {-2, -1, 1, 3}) {
                s.coefficients(Math.toRadians(deg) + 2 * Math.PI * turns, b);
                assertEquals(a[0], b[0], 1e-9);
                assertEquals(a[1], b[1], 1e-9);
                assertEquals(a[2], b[2], 1e-9);
            }
        }
    }

    @Test
    void viternaAndCorrigansNormalForce() {
        // NASA CP-2230 (1982), eq. 13: CDmax = 1.11 + 0.018 AR, for AR up to 50
        assertEquals(1.11, Section.normalForceAt90(0), 1e-12);
        assertEquals(1.11 + 0.018 * 8, Section.normalForceAt90(8), 1e-12);
        assertEquals(2.01, Section.normalForceAt90(80), 1e-12);
    }
}
