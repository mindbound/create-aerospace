package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static io.github.mindbound.createaerospace.aero.TestWings.cosineStations;
import static io.github.mindbound.createaerospace.aero.TestWings.elliptic;
import static io.github.mindbound.createaerospace.aero.TestWings.figures;
import static io.github.mindbound.createaerospace.aero.TestWings.flat;
import static io.github.mindbound.createaerospace.aero.TestWings.ideal;
import static io.github.mindbound.createaerospace.aero.TestWings.tapered;
import static io.github.mindbound.createaerospace.aero.TestWings.uniformStations;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The lifting line against textbook and published cases, thin flat wings (a0 = 2 pi). Wings built like aero panels
 * get eight strips per metre of span, as here unless a case needs the tips resolved.
 */
class LiftingLineTest {

    private static final Section THIN = ideal(1.5);

    private static double relative(double actual, double expected) {
        return Math.abs(actual / expected - 1);
    }

    @Test
    void rectangularWingsMatchExactLiftingSurfaceTheory() {
        // Tuck, "Some accurate solutions of the lifting surface integral equation", J. Austral. Math. Soc. B 35
        // (1993), table 1: flat rectangular wings, CL_alpha per radian
        double[][] cases = {{4, 3.61205}, {8, 4.58606}, {10, 4.83848}, {20, 5.43349}};
        for (double[] c : cases) {
            double ar = c[0];
            WingFigures f = figures(flat(uniformStations(ar, (int) (8 * ar)), y -> 1, 0, THIN));
            assertEquals(ar, f.aspectRatio(), 1e-9);
            assertTrue(relative(f.liftSlope(), c[1]) < 0.015, "AR " + ar + ": " + f.liftSlope() + " vs " + c[1]);
        }
    }

    @Test
    void sweptWingMatchesExperimentAndTheTextbookLattice() {
        // AR 5, untapered, quarter chord swept back 45 degrees. Weber & Brebner, ARC R&M 2882, as transcribed in BYU's
        // FLOWPanel.jl: CL 0.121, 0.238 and 0.350 at 2.1, 4.2 and 6.3 deg, a slope of 3.21 to 3.26 per radian (three
        // or two points). Bertin & Cummings' worked vortex-lattice example (5th ed., as quoted), 4 horseshoes per
        // semispan: 3.443 per radian.
        double sweep = Math.toRadians(45);
        WingFigures fine = figures(flat(uniformStations(5, 40), y -> 1, sweep, THIN));
        assertTrue(fine.liftSlope() > 3.21 * 0.97 && fine.liftSlope() < 3.26 * 1.03, "fine: " + fine.liftSlope());
        WingFigures coarse = figures(flat(uniformStations(5, 8), y -> 1, sweep, THIN));
        assertTrue(relative(coarse.liftSlope(), 3.443) < 0.015, "coarse: " + coarse.liftSlope());
    }

    @Test
    void ellipticWing() {
        // Glauert, The Elements of Aerofoil and Airscrew Theory, section 11.3: uniform downwash and section lift, e = 1.
        // Lift slope: below Helmbold's formula (Polhamus, NACA TN 1862, eq. 3: a0 / (sqrt(1 + (a0/(pi A))^2) + a0/(pi A)),
        // close to Krienes' lifting-surface values there, fig. 1) by under 3 %, and clearly below Prandtl's lifting
        // line a0 / (1 + a0/(pi A)), as a lifting surface is
        double ar = 8, span = ar * Math.PI / 4; // root chord 1: S = pi b / 4
        List<Strip> strips = flat(cosineStations(span, 160), elliptic(1, span), 0, THIN);
        WingFigures f = figures(strips);
        assertEquals(ar, f.aspectRatio(), 0.01);
        assertEquals(1, f.spanEfficiency(), 0.01);
        double k = 2 / ar;
        double helmbold = 2 * Math.PI / (Math.sqrt(1 + k * k) + k);
        assertTrue(f.liftSlope() < helmbold && f.liftSlope() > 0.97 * helmbold, "CLa " + f.liftSlope());
        assertTrue(f.liftSlope() < 0.98 * 2 * Math.PI / (1 + 2 / ar), "CLa " + f.liftSlope());
        double mean = f.linearLift(0.1);
        for (int i = 0; i < strips.size(); i++) {
            if (Math.abs(strips.get(i).quarterChord().getY()) < 0.4 * span) {
                assertTrue(relative(f.stripLift(i, 0.1), mean) < 0.03, "strip " + i + ": " + f.stripLift(i, 0.1));
            }
        }
        // very long elliptic wings reach the lifting-line value a0 / (1 + a0 / (pi A))
        double longSpan = 40 * Math.PI / 4;
        WingFigures slender = figures(flat(cosineStations(longSpan, 160), elliptic(1, longSpan), 0, THIN));
        assertTrue(relative(slender.liftSlope(), 2 * Math.PI / (1 + 2 / 40.0)) < 0.01, "AR 40: " + slender.liftSlope());
    }

    @Test
    void downwashBehindAnEllipticWing() {
        // Glauert section 12.33, flat trailing sheet, on the centre line l behind the lifting line (s the semispan):
        // epsilon / epsilon0 = 3.23, 2.43, 2.22, 2.06 at l/s = 1/3, 2/3, 1, 2, tending to 2; epsilon0 = CL / (pi A)
        double ar = 6, span = ar * Math.PI / 4;
        List<Strip> strips = flat(cosineStations(span, 160), elliptic(1, span), 0, THIN);
        LiftingSystem sys = TestWings.system(strips);
        double[] gamma = sys.circulation(uniform(strips.size(), Vector3D.PLUS_K));
        double eps0 = new WingFigures(sys, TestWings.UP, -1).liftSlope() / (Math.PI * ar);
        double[][] table = {{1 / 3.0, 3.23}, {2 / 3.0, 2.43}, {1, 2.22}, {2, 2.06}, {50, 2.0}};
        for (double[] row : table) {
            Vector3D p = new Vector3D(row[0] * span / 2, 0, 0);
            Vector3D w = Vector3D.ZERO;
            for (int j = 0; j < strips.size(); j++) {
                w = w.add(gamma[j], sys.influence(p, j));
            }
            assertTrue(relative(-w.getZ() / eps0, row[1]) < 0.025, "l/s " + row[0] + ": " + (-w.getZ() / eps0));
        }
    }

    @Test
    void rollDampingOfEllipticWings() {
        // Polhamus, NACA TN 1862, eq. 11 (lifting line corrected for lifting surface): C_lp = -(pi A / 4) / (2 sqrt(A^2/4
        // + 4) + 4), per p b / (2 V); the runtime, rolling the wing at a small rate
        for (double ar : new double[] {4, 6, 8, 10}) {
            double span = ar * Math.PI / 4;
            List<Strip> strips = flat(cosineStations(span, 160), elliptic(1, span), 0, ideal(10));
            LiftingSystem sys = TestWings.system(strips);
            double pBar = 0.01, rate = pBar * 2 / span;
            Vector3D[] air = new Vector3D[strips.size()];
            double area = 0;
            for (int i = 0; i < strips.size(); i++) {
                Vector3D own = new Vector3D(rate, 0, 0).crossProduct(strips.get(i).quarterChord());
                air[i] = Vector3D.PLUS_I.subtract(own);
                area += strips.get(i).area();
            }
            double roll = 0;
            for (LiftingSystem.StripLoad load : sys.loads(air, ones(strips.size()))) {
                roll += load.point().crossProduct(load.force()).getX() + load.moment().getX();
            }
            double clp = roll / (0.5 * area * span) / pBar;
            double expected = -(Math.PI * ar / 4) / (2 * Math.sqrt(ar * ar / 4 + 4) + 4);
            assertTrue(relative(clp, expected) < 0.04, "AR " + ar + ": " + clp + " vs " + expected);
        }
    }

    @Test
    void stallStartsWhereTheTextbooksSay() {
        // NACA Report 703 (Soule and Anderson 1940): the rectangular wing stalls first at the centre, taper moves it
        // progressively outboard; Prandtl lifting line puts the largest cl/CL at 2y/b = 0.52 (taper 0.5) and 0.74 (taper
        // 0.25) for AR 6 to 8 (our own Fourier solution, a cross-check, not a source)
        double ar = 8;
        double[][] cases = {{1, 0, 0.05}, {0.5, 0.4, 0.6}, {0.25, 0.62, 0.82}, {0, 0.9, 1}};
        double last = -1;
        for (double[] c : cases) {
            double taper = c[0], root = 2 / (1 + taper); // span ar, area ar
            WingFigures f = figures(flat(uniformStations(ar, 8 * (int) ar), tapered(root, taper, ar), 0, THIN));
            assertTrue(f.stallStation() >= c[1] && f.stallStation() <= c[2], "taper " + taper + ": " + f.stallStation());
            assertTrue(f.stallStation() > last);
            last = f.stallStation();
        }
    }

    @Test
    void taperChangesSpanEfficiencyAsInTheTextbooks() {
        // least induced drag near taper 0.4 (Mason, Applied Computational Aerodynamics, ch. 6; DeYoung, NACA TN
        // 1491: practically elliptic loading at taper 0.45), and a pointed wing much worse
        double ar = 8;
        double[] e = new double[3];
        double[] tapers = {1, 0.4, 0};
        for (int k = 0; k < 3; k++) {
            double root = 2 / (1 + tapers[k]);
            e[k] = figures(flat(uniformStations(ar, 64), tapered(root, tapers[k], ar), 0, THIN)).spanEfficiency();
        }
        assertTrue(e[1] > e[0] && e[1] > e[2], Arrays.toString(e));
        assertTrue(e[1] > 0.99 && e[2] < 0.92, Arrays.toString(e));
    }

    @Test
    void unsweptWingsHaveTheirNeutralPointAtTheQuarterChord() {
        // DeYoung, NACA TN 1491, p. 10: Weissinger's method places an unswept wing's aerodynamic centre at the quarter
        // chord. With the centre of mass 0.10 chord ahead of it, the static margin is 0.10.
        for (double ar : new double[] {2, 6, 10}) {
            WingFigures f = figures(flat(uniformStations(ar, (int) (8 * ar)), y -> 1, 0, THIN));
            for (double deg : new double[] {0, 4}) {
                WingFigures.Stability s = f.stability(new Vector3D(-0.1, 0, 0), Math.toRadians(deg)); // forward is -x
                assertEquals(0, s.neutralPoint().getX(), 1e-3);
                assertEquals(0.1, s.staticMargin(), 1e-3);
            }
        }
        // swept back 45 deg, AR 5, untapered: the centre moves forward, to about 18 % of the mean chord (DeYoung: forward
        // with sweepback for taper 1; a fine vortex lattice gives 0.18 to 0.19)
        WingFigures swept = figures(flat(uniformStations(5, 80), y -> 1, Math.toRadians(45), THIN));
        double macLeadingEdge = Math.tan(Math.toRadians(45)) * 5 / 4 - 0.25; // at the MAC's station b/4
        double xAc = (swept.stability(Vector3D.ZERO, 0).neutralPoint().getX() - macLeadingEdge) / swept.meanAerodynamicChord();
        assertTrue(xAc > 0.16 && xAc < 0.21, "x_ac " + xAc);
    }

    @Test
    void zeroLiftAngleFollowsIncidence() {
        // a wing whose every section is set 3 degrees nose up has no lift at -3 degrees
        double ar = 6;
        WingPatch p = TestWings.patch(uniformStations(ar, 48), y -> 1, y -> 0, y -> 0, y -> Math.toRadians(3), 9);
        List<Strip> strips = new java.util.ArrayList<>(Strips.cut(0, List.of(p)));
        strips.replaceAll(s -> s.withSection(THIN));
        WingFigures f = figures(strips);
        assertEquals(-3, Math.toDegrees(f.zeroLiftAngle()), 1e-3);
        // and washout lowers the lift at a given angle
        WingPatch washed = TestWings.patch(uniformStations(ar, 48), y -> 1, y -> 0, y -> 0,
                y -> Math.toRadians(3) * (1 - 2 * Math.abs(y) / ar), 9);
        List<Strip> ws = new java.util.ArrayList<>(Strips.cut(0, List.of(washed)));
        ws.replaceAll(s -> s.withSection(THIN));
        WingFigures fw = figures(ws);
        assertTrue(fw.liftAtZero() < f.liftAtZero() && fw.liftAtZero() > 0);
        assertEquals(f.liftSlope(), fw.liftSlope(), 0.01 * f.liftSlope());
    }

    @Test
    void symmetricFlowGivesNoRollYawOrSideForce() {
        List<Strip> strips = flat(uniformStations(8, 64), tapered(1.5, 0.5, 8), Math.toRadians(10), THIN);
        LiftingSystem sys = TestWings.system(strips);
        Vector3D v = new Vector3D(Math.cos(0.1), 0, Math.sin(0.1));
        Vector3D force = Vector3D.ZERO, moment = Vector3D.ZERO;
        for (LiftingSystem.StripLoad l : sys.loads(uniform(strips.size(), v), ones(strips.size()))) {
            force = force.add(l.force());
            moment = moment.add(l.point().crossProduct(l.force())).add(l.moment());
        }
        assertEquals(0, force.getY(), 1e-9);
        assertEquals(0, moment.getX(), 1e-9);
        assertEquals(0, moment.getZ(), 1e-9);
        assertTrue(force.getZ() > 0);
    }

    @Test
    void aSectionsOwnLiftSlopeCarriesToLongWings() {
        // the control point at c/4 + a0 c / (4 pi) (from the derivation in DeYoung and Harper, NACA Report 921, pp. 6-7;
        // AVL's CLAF moves it the same way): a very long elliptic wing reaches a0 / (1 + a0 / (pi A)) for any a0
        double ar = 100, span = ar * Math.PI / 4;
        for (double share : new double[] {0.9, 1.1}) {
            double a0 = 2 * Math.PI * share;
            Section s = new Section(a0, 0, 0, 1.5, -1.5, 0, 0, 0, 1.25, 0.12, 0);
            WingFigures f = figures(flat(cosineStations(span, 160), elliptic(1, span), 0, s));
            assertTrue(relative(f.liftSlope(), a0 / (1 + a0 / (Math.PI * ar))) < 0.01, "a0 x " + share + ": " + f.liftSlope());
        }
    }

    @Test
    void sectionCamberSetsTheWingsZeroLiftAngle() {
        // an untwisted wing whose sections all lift nothing at -3 degrees lifts nothing at -3 degrees
        Section cambered = new Section(2 * Math.PI, Math.toRadians(-3), -0.07, 1.5, -1.5, 0, 0, 0, 1.25, 0.12, 0.03);
        WingFigures f = figures(flat(uniformStations(6, 48), tapered(1.3, 0.6, 6), Math.toRadians(15), cambered));
        assertEquals(-3, Math.toDegrees(f.zeroLiftAngle()), 1e-3);
    }

    @Test
    void theSpanMayRunEitherWay() {
        // the same wing with its grid lines listed from the other tip: strips oriented the same, so everything agrees
        double[] up = uniformStations(8, 64);
        double[] down = new double[up.length];
        for (int k = 0; k < up.length; k++) {
            down[k] = up[up.length - 1 - k];
        }
        WingFigures a = figures(flat(up, tapered(1.5, 0.4, 8), Math.toRadians(10), TestWings.PLAIN));
        WingFigures b = figures(flat(down, tapered(1.5, 0.4, 8), Math.toRadians(10), TestWings.PLAIN));
        assertEquals(a.liftSlope(), b.liftSlope(), 1e-9);
        assertEquals(a.spanEfficiency(), b.spanEfficiency(), 1e-9);
        assertEquals(a.maxLift(), b.maxLift(), 1e-9);
        assertEquals(a.stallStation(), b.stallStation(), 1e-9);
        for (double deg : new double[] {4, 12, 40}) {
            double[] ca = a.runtimeCoefficients(Math.toRadians(deg)), cb = b.runtimeCoefficients(Math.toRadians(deg));
            assertEquals(ca[0], cb[0], 1e-9);
            assertEquals(ca[1], cb[1], 1e-9);
        }
    }

    @Test
    void aHighWingIsStablerInPitch() {
        // with the centre of mass h below the quarter-chord line, the lift turning with the air (it stays square to it)
        // moves the neutral point back by h CL0 / CL_alpha, and the induced drag growing with it forward by
        // h dCDi/dCL = h 2 CL0 / (pi e A): a section lifting nothing at -4 deg, no profile drag, h = 1, chord 1, alpha 0
        Section cambered = new Section(2 * Math.PI, Math.toRadians(-4), 0, 1.5, -1.5, 0, 0, 0, 1.25, 0.12, 0.04);
        WingFigures f = figures(flat(uniformStations(8, 64), y -> 1, 0, cambered));
        double expected = f.liftAtZero() / f.liftSlope() - 2 * f.liftAtZero() / (Math.PI * f.spanEfficiency() * f.aspectRatio());
        assertEquals(Math.tan(Math.toRadians(4)), f.liftAtZero() / f.liftSlope(), 1e-9);
        assertEquals(expected, f.stability(new Vector3D(0, 0, -1), 0).staticMargin(), 2e-3);
        assertEquals(-expected, f.stability(new Vector3D(0, 0, 1), 0).staticMargin(), 2e-3);
        assertEquals(0, f.stability(Vector3D.ZERO, 0).staticMargin(), 1e-4);
    }

    static Vector3D[] uniform(int n, Vector3D v) {
        Vector3D[] a = new Vector3D[n];
        Arrays.fill(a, v);
        return a;
    }

    static double[] ones(int n) {
        double[] a = new double[n];
        Arrays.fill(a, 1);
        return a;
    }
}
