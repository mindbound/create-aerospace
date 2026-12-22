package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the diagram's Span tab needs of the core: blended sections, sections laid on a rising wing, dihedral, twist. */
class SpanTest {

    private static final int N = Airfoil.STATIONS;

    @Test
    void blendsLieBetweenAndAreAlwaysSections() {
        Random rnd = new Random(41);
        for (int n = 0; n < 3000; n++) {
            Airfoil a = AirfoilTest.random(rnd), b = AirfoilTest.random(rnd);
            if (n % 3 == 0) { // both with every thickness at its floor, where rounding has no room
                a = floor(rnd);
                b = floor(rnd);
            }
            double w = n % 7 == 0 ? 0.5 : rnd.nextDouble();
            Airfoil m = Airfoil.blend(a, b, w);
            assertNotNull(Airfoil.tryOf(m.camber(), m.thickness(), m.nose(), m.tail()), a + " and " + b + " at " + w);
            for (int k = 0; k < N; k++) {
                assertEquals(a.camberAt(k) + w * (b.camberAt(k) - a.camberAt(k)), m.camberAt(k), 0.51 * Airfoil.STEP);
                assertEquals(a.thickness()[k] + w * (b.thickness()[k] - a.thickness()[k]), m.thickness()[k], 2.01 * Airfoil.STEP);
            }
            assertEquals(a.nose() + w * (b.nose() - a.nose()), m.nose(), 0.51 * Airfoil.STEP);
            assertEquals(a.tail() + w * (b.tail() - a.tail()), m.tail(), 1.01 * Airfoil.STEP);
            assertSame(a, Airfoil.blend(a, b, 0));
            assertSame(b, Airfoil.blend(a, b, 1));
            assertSame(a, Airfoil.blend(a, b, -0.1));
        }
    }

    private static Airfoil floor(Random rnd) {
        double tail = rnd.nextDouble() * 0.1;
        double[] t = new double[N];
        for (int k = 0; k < N; k++) {
            t[k] = 0.005;
            while (Airfoil.tryOf(new double[N], with(t, k), 0, tail) == null) {
                t[k] += Airfoil.STEP;
            }
        }
        Airfoil a = Airfoil.tryOf(new double[N], t, 0, tail);
        assertNotNull(a);
        return a;
    }

    // t with the stations after k thick enough for any tail
    private static double[] with(double[] t, int k) {
        double[] out = t.clone();
        for (int j = k + 1; j < N; j++) {
            out[j] = 0.2;
        }
        return out;
    }

    /** A wing with its heights laid straight up over a flat grid, as the sampler lays them, one half (y from 1 to 5). */
    private static List<Strip> laid(Airfoil a, double degrees, double dihedral, double sweep, double stretch) {
        double tau = Math.tan(Math.toRadians(degrees)), g = Math.tan(Math.toRadians(dihedral)), s = Math.tan(Math.toRadians(sweep)), c = 2;
        int points = 65, lines = 33;
        Vector3D[][] up = new Vector3D[points][lines], lo = new Vector3D[points][lines];
        for (int j = 0; j < lines; j++) {
            double y = 1 + 4.0 * j / (lines - 1);
            for (int i = 0; i < points; i++) {
                double xi = i / (double) (points - 1), z = g * y - c * tau * (xi - 0.25);
                up[i][j] = new Vector3D(s * y + c * (xi - 0.25), y, z + c * stretch * (a.camber(xi) + a.thickness(xi) / 2));
                lo[i][j] = new Vector3D(s * y + c * (xi - 0.25), y, z + c * stretch * (a.camber(xi) - a.thickness(xi) / 2));
            }
        }
        return Strips.cut(0, List.of(new WingPatch(0, 0, up, lo, TestWings.UP, Vector3D.PLUS_J)));
    }

    @Test
    void sectionsOnARisingWingReadAsDesigned() {
        Airfoil a = Airfoil.naca("4415");
        double thickness = a.section(65).thickness(), zero = a.section(65).zeroLiftAngle();
        for (double incidence : new double[] {0, 10, -10}) {
            for (double dihedral : new double[] {0, 5, 30, 45, -45}) {
                for (double sweep : new double[] {0, 30, -30}) {
                    double tau = Math.tan(Math.toRadians(incidence)), g = Math.tan(Math.toRadians(dihedral)), s = Math.tan(Math.toRadians(sweep));
                    String what = incidence + " / " + dihedral + " / " + sweep;
                    for (Strip st : laid(a, incidence, dihedral, sweep, Strips.layStretch(tau, g, s))) {
                        // without dihedral the sweep is left out: up to 1 % at 30 degrees of it
                        double tolerance = dihedral == 0 ? 0.011 : 0.003;
                        assertEquals(thickness, st.section().thickness(), tolerance * thickness, what);
                        assertEquals(zero, st.section().zeroLiftAngle(), Math.toRadians(0.1), what);
                    }
                }
            }
        }
        assertEquals(1, Strips.layStretch(0, 0, 1));
        // unstretched at 45 degrees the strips would read it thinner by the cosine
        assertEquals(thickness * Math.sqrt(0.5), laid(a, 0, 45, 0, 1).getFirst().section().thickness(), 1e-3);
    }

    private static List<Strip> wing(double span, double taper, double dihedral, double washout) {
        double g = Math.tan(Math.toRadians(dihedral));
        WingPatch p = TestWings.patch(TestWings.uniformStations(span, 64), TestWings.tapered(1, taper, span), y -> 0, y -> g * Math.abs(y),
                y -> -Math.toRadians(washout) * 2 * Math.abs(y) / span, 9);
        List<Strip> strips = new ArrayList<>(Strips.cut(0, List.of(p)));
        strips.replaceAll(s -> s.withSection(TestWings.PLAIN));
        return strips;
    }

    private static double roll(double dihedral) {
        return TestWings.figures(wing(8, 1, dihedral, 0)).rollPerSideslip(Vector3D.ZERO, Math.toRadians(4));
    }

    @Test
    void dihedralRollsAwayFromSideslip() {
        // lifting-line theory for AR 8 (a0 = 2 pi): -0.00146 per degree at 5 degrees; a lifting surface's slope is lower
        assertEquals(-0.00133, roll(5), 0.00004);
        assertEquals(2.0, roll(10) / roll(5), 0.08);
        assertEquals(-roll(5), roll(-5), 0.0002);
        assertEquals(0, roll(0), 1e-5);
    }

    /** A rectangular wing of 12 m span in strips an eighth of a metre wide, as panels cut it. */
    private static WingFigures deep(double chord, double incidence, double washout) {
        WingPatch p = TestWings.patch(TestWings.uniformStations(12, 96), y -> chord, y -> 0, y -> 0,
                y -> Math.toRadians(incidence - washout * Math.abs(y) / 6), 9);
        List<Strip> strips = new ArrayList<>(Strips.cut(0, List.of(p)));
        strips.replaceAll(s -> s.withSection(TestWings.PLAIN));
        return TestWings.figures(strips);
    }

    @Test
    void aTiltedDeepChordLiftsLikeALevelOne() {
        // the strips' control points must stay in their own wake's sheet: half a deep chord behind, a few degrees of tilt
        // take them more than a strip's width off it, and neighbouring strips' lifts then alternate
        for (double chord : new double[] {1, 4, 6}) {
            WingFigures level = deep(chord, 0, 0);
            for (double incidence : new double[] {5, 10, -10}) {
                WingFigures tilted = deep(chord, incidence, 0);
                String what = "chord " + chord + " at " + incidence;
                assertEquals(level.liftSlope(), tilted.liftSlope(), 0.02 * level.liftSlope(), what);
                assertEquals(level.spanEfficiency(), tilted.spanEfficiency(), 0.01, what);
                assertEquals(Math.toDegrees(level.stallAngle()) - incidence, Math.toDegrees(tilted.stallAngle()), 0.6, what);
            }
            // washed out, the loading falls smoothly to the tips
            WingFigures washed = deep(chord, 0, 10);
            int n = washed.system().size(), falls = 0;
            for (int i = n / 2; i < n - 1; i++) {
                falls += washed.stripLoading(i + 1, washed.stallAngle()) < washed.stripLoading(i, washed.stallAngle()) + 1e-9 ? 1 : 0;
            }
            assertTrue(falls >= n / 2 - 2 && washed.stallStation() < 0.3, "chord " + chord + " washed out: " + falls + " of " + (n / 2 - 1)
                    + " fall, the stall starts at " + washed.stallStation());
        }
    }

    private static final double FLAP_DOWN = 0.1;

    // Columns of panels, 12 across, 4 deep over the inner 6 and 2 deep outboard with the leading edge straight, each run's
    // chord line through its quarter chord at height 0 (outboard: at raised) and turned by the incidence; on the line where
    // the chord steps the shorter run's points, as the panels share them. A flap a block deep behind a slot outboard, if asked.
    private static List<Strip> steppedChord(double incidence, double raised, boolean flap, boolean turnedOver) {
        double tan = Math.tan(Math.toRadians(incidence));
        List<WingPatch> patches = new ArrayList<>();
        for (int column = -6; column < 6; column++) {
            boolean inner = column >= -3 && column < 3;
            for (int x = 0; x < 4; x++) {
                if (!inner && x > 1 && !(flap && x == 3)) {
                    continue;
                }
                Vector3D[][] up = new Vector3D[9][9], lo = new Vector3D[9][9];
                for (int i = 0; i <= 8; i++) {
                    for (int j = 0; j <= 8; j++) {
                        double at = x + i / 8.0, y = column + j / 8.0;
                        boolean onFlap = at >= 3 && flap && (!inner || Math.abs(y) == 3), outer = !inner || Math.abs(y) == 3 && (at <= 2 || onFlap) && raised == 0;
                        double z = onFlap ? -(at - 3.25) * tan - FLAP_DOWN : outer ? raised - (at - 0.5) * tan : -(at - 1) * tan;
                        up[i][j] = new Vector3D(at, y, z + 0.01);
                        lo[i][j] = new Vector3D(at, y, z - 0.01);
                    }
                }
                WingPatch p = new WingPatch(x, column, up, lo, TestWings.UP, Vector3D.PLUS_J);
                patches.add(turnedOver && column % 2 != 0 ? p.flipped() : p);
            }
        }
        List<Strip> strips = new ArrayList<>(Strips.cut(0, patches));
        strips.replaceAll(s -> s.withSection(TestWings.PLAIN));
        return strips;
    }

    // The height of a strip's end on the line y = 3 or -3.
    private static double endAtStep(List<Strip> strips, int side, boolean inner, boolean flap) {
        Strip s = strips.stream().filter(k -> Math.abs(side * k.quarterChord().getY() - (inner ? 2.9375 : 3.0625)) < 1e-9 && k.leadingEdge().getX() > 2.5 == flap)
                .findFirst().orElseThrow();
        return Math.abs(side * s.boundStart().getY() - 3) < 1e-9 ? s.boundStart().getZ() : s.boundEnd().getZ();
    }

    @Test
    void aChordStepIsNoSlitInATiltedWing() {
        WingFigures level = TestWings.figures(steppedChord(0, 0, false, false));
        for (double incidence : new double[] {5, 10, -10}) {
            for (boolean turnedOver : new boolean[] {false, true}) {
                List<Strip> strips = steppedChord(incidence, 0, false, turnedOver);
                WingFigures tilted = TestWings.figures(strips);
                String what = "at " + incidence + (turnedOver ? ", every other column facing down" : "");
                assertEquals(level.liftSlope(), tilted.liftSlope(), 0.02 * level.liftSlope(), what);
                assertEquals(level.spanEfficiency(), tilted.spanEfficiency(), 0.005, what);
                for (Strip s : strips) {
                    assertEquals(0, s.normal().getY(), 1e-9, what + ": no strip banks");
                }
            }
        }
        // where the wing really steps up the two ends stay apart
        List<Strip> open = steppedChord(5, 0.3, false, false);
        // and the inner strip goes with the wing, not with a flap behind a slot, of which it shares less
        List<Strip> slotted = steppedChord(5, 0, true, false);
        for (int side : new int[] {1, -1}) {
            assertEquals(0.3, endAtStep(open, side, false, false) - endAtStep(open, side, true, false), 1e-9);
            assertEquals(0, endAtStep(slotted, side, true, false), 1e-9);
            assertEquals(0, endAtStep(slotted, side, false, false), 1e-9);
            assertEquals(-FLAP_DOWN, endAtStep(slotted, side, false, true), 1e-9);
        }
    }

    // A plate all in one plane, tilted: its columns of panels from the centre out, each from and to a block along the chord.
    private static WingFigures tiltedPlate(double degrees, int[][] columns) {
        double tan = Math.tan(Math.toRadians(degrees));
        List<WingPatch> patches = new ArrayList<>();
        for (int n = 0; n < columns.length; n++) {
            for (int column : new int[] {n, -1 - n}) {
                for (int x = columns[n][0]; x < columns[n][1]; x++) {
                    Vector3D[][] up = new Vector3D[9][9], lo = new Vector3D[9][9];
                    for (int i = 0; i <= 8; i++) {
                        for (int j = 0; j <= 8; j++) {
                            up[i][j] = new Vector3D(x + i / 8.0, column + j / 8.0, 0.06 - (x + i / 8.0) * tan);
                            lo[i][j] = up[i][j].subtract(0.12, TestWings.UP);
                        }
                    }
                    patches.add(new WingPatch(x, column, up, lo, TestWings.UP, Vector3D.PLUS_J));
                }
            }
        }
        return TestWings.figures(Strips.cut(0, patches));
    }

    @Test
    void aPlateTiltedByHandReadsLikeALevelOne() {
        int[][][] outlines = {{{0, 4}, {0, 4}, {0, 4}, {2, 4}, {2, 4}, {2, 4}}, {{0, 4}, {0, 4}, {1, 5}, {1, 5}, {2, 5}, {2, 5}}, {{0, 6}, {0, 6}, {0, 1}, {0, 1}}};
        for (int[][] outline : outlines) {
            WingFigures level = tiltedPlate(0, outline);
            for (double tilt : new double[] {6, 8, -8}) {
                WingFigures f = tiltedPlate(tilt, outline);
                String what = java.util.Arrays.deepToString(outline) + " tilted " + tilt;
                assertEquals(level.spanEfficiency(), f.spanEfficiency(), 0.005, what);
                assertEquals(level.area(), f.area(), 0.015 * level.area(), what);
                assertEquals(Math.toDegrees(level.stallAngle()), Math.toDegrees(f.stallAngle()) + tilt, 0.2, what);
                for (int i = 0; i < f.system().size(); i++) {
                    assertTrue(f.system().strip(i).normal().getZ() > Math.cos(Math.toRadians(16)), what + ": a strip banks");
                }
            }
        }
    }

    @Test
    void onlyStepsAreJoined() {
        // two columns as deep as each other, their quarter chords along a curve: read as they stand
        List<WingPatch> patches = new ArrayList<>();
        for (int column : new int[] {-1, 0}) {
            Vector3D[][] up = new Vector3D[9][9], lo = new Vector3D[9][9];
            for (int i = 0; i <= 8; i++) {
                for (int j = 0; j <= 8; j++) {
                    double y = column + j / 8.0;
                    up[i][j] = new Vector3D(i / 8.0, y, 0.3 * y * y + 0.06);
                    lo[i][j] = up[i][j].subtract(0.12, TestWings.UP);
                }
            }
            patches.add(new WingPatch(0, column, up, lo, TestWings.UP, Vector3D.PLUS_J));
        }
        for (Strip s : Strips.cut(0, patches)) {
            for (Vector3D q : new Vector3D[] {s.boundStart(), s.boundEnd()}) {
                assertEquals(0.3 * q.getY() * q.getY(), q.getZ(), 1e-9);
            }
        }
    }

    // A wing 2 deep in the middle and 1 deep beside it, a flap behind a slot there that touches it in one corner, whose
    // points are the flap's; its columns beside the middle facing down or not.
    @Test
    void aCornerTouchedByAFlapIsNotItsStripsSection() {
        for (boolean turnedOver : new boolean[] {false, true}) {
            List<WingPatch> patches = new ArrayList<>();
            for (int[] at : new int[][] {{0, 0}, {1, 0}, {2, 1}, {2, -1}}) {
                Vector3D[][] up = new Vector3D[9][9], lo = new Vector3D[9][9];
                for (int i = 0; i <= 8; i++) {
                    for (int j = 0; j <= 8; j++) {
                        boolean corner = at[0] == 1 && i == 8 && (j == 0 || j == 8);
                        up[i][j] = new Vector3D(at[0] + i / 8.0, at[1] + j / 8.0, (at[0] == 2 || corner ? 0.3 : 0) + 0.02);
                        lo[i][j] = up[i][j].subtract(0.04, TestWings.UP);
                    }
                }
                WingPatch p = new WingPatch(at[0], at[1], up, lo, TestWings.UP, Vector3D.PLUS_J);
                patches.add(turnedOver && at[1] != 0 ? p.flipped() : p);
            }
            for (Strip s : Strips.cut(0, patches)) {
                assertEquals(0, s.normal().getY(), 1e-9, "level across");
                assertEquals(0, s.normal().getX(), 1e-9, "level along the chord");
            }
        }
    }

    @Test
    void aWingFacingDownIsDrawnAsOneFacingUp() {
        WingPatch up = TestWings.patch(TestWings.uniformStations(8, 64), y -> 1, y -> 0, y -> 0, y -> 0, 9);
        Section cambered = new Section(2 * Math.PI, 0, 0, 1.4, -0.9, 0.01, 0.01, 0, 1.25, 0.12, 0);
        Section turned = new Section(2 * Math.PI, 0, 0, 0.9, -1.4, 0.01, 0.01, 0, 1.25, 0.12, 0);
        List<Strip> a = new ArrayList<>(Strips.cut(0, List.of(up))), b = new ArrayList<>(Strips.cut(0, List.of(up.flipped())));
        a.replaceAll(s -> s.withSection(cambered));
        b.replaceAll(s -> s.withSection(turned));
        WingFigures fa = TestWings.figures(a), fb = TestWings.figures(b);
        double lift = 0;
        for (int i = 0; i < a.size(); i++) {
            assertEquals(1.4, fa.stripLimit(i), 1e-9);
            assertEquals(1.4, fb.stripLimit(i), 1e-9);
            assertTrue(fa.stripLoading(i, 0.1) > 0 && fb.stripLoading(i, 0.1) > 0, "both lift upward");
            lift += fa.stripLoading(i, 0.1) - fb.stripLoading(i, 0.1);
        }
        assertEquals(0, lift, 1e-9);
    }

    @Test
    void onlyTheReferenceWingsOwnStripsRoll() {
        List<Strip> both = new ArrayList<>(wing(8, 1, 0, 0));
        double g = Math.tan(Math.toRadians(20));
        WingPatch tail = TestWings.patch(TestWings.uniformStations(3, 16), y -> 0.7, y -> 6, y -> g * Math.abs(y), y -> 0, 9);
        both.addAll(Strips.cut(1, List.of(tail)));
        LiftingSystem system = TestWings.system(both);
        double main = new WingFigures(system, TestWings.UP, 0).rollPerSideslip(Vector3D.ZERO, Math.toRadians(4));
        double own = new WingFigures(system, TestWings.UP, s -> s.wing() == 1, true).rollPerSideslip(Vector3D.ZERO, Math.toRadians(4));
        assertEquals(0, main, 1e-4, "a flat wing with a dihedral tail behind");
        assertTrue(own < -0.002, "the tail's own: " + own);
    }

    // A fin standing on z = 0, 2 high and 1 deep, its quarter chord at x; its upper side the craft's right (+y, flying to -x).
    private static List<Strip> fin(double x) {
        WingPatch flat = TestWings.patch(TestWings.uniformStations(2, 16), y -> 1, y -> x, y -> 0, y -> 0, 9);
        Vector3D[][] up = flat.upper().clone(), low = flat.lower().clone();
        for (Vector3D[][] side : List.of(up, low)) {
            for (int i = 0; i < side.length; i++) {
                side[i] = Arrays.stream(side[i]).map(p -> new Vector3D(p.getX(), p.getZ(), p.getY() + 1)).toArray(Vector3D[]::new);
            }
        }
        List<Strip> strips = new ArrayList<>(Strips.cut(1, List.of(new WingPatch(0, 0, up, low, Vector3D.PLUS_J, Vector3D.PLUS_K))));
        strips.replaceAll(s -> s.withSection(TestWings.PLAIN));
        return strips;
    }

    @Test
    void aFinTurnsTheNoseIntoTheSideslip() {
        // the arm times the fin's force: l S_v a_v / (S b), the wing at no angle of attack in the way of nothing
        double slope = new WingFigures(TestWings.system(fin(0)), Vector3D.PLUS_J, -1).liftSlope();
        assertTrue(slope > 2 && slope < 3, "aspect ratio 2: " + slope);
        for (double x : new double[] {6, -4}) {
            List<Strip> both = new ArrayList<>(wing(8, 1, 0, 0));
            both.addAll(fin(x));
            WingFigures f = new WingFigures(TestWings.system(both), TestWings.UP, 0);
            double want = Math.toRadians(x * 2 * slope / (8 * 8));
            assertEquals(want, f.yawPerSideslip(Vector3D.ZERO, 0), 0.02 * Math.abs(want), "a fin at " + x);
            assertEquals(0, f.yawPerSideslip(new Vector3D(x, 0, 0), 0), 1e-5, "about the fin itself at " + x);
        }
    }

    @Test
    void washoutMovesTheZeroLiftAngleAndTheStall() {
        // 4 degrees of linear washout on a rectangular wing: the lift is lost by a little under half of it
        double flat = Math.toDegrees(TestWings.figures(wing(8, 1, 0, 0)).zeroLiftAngle());
        double washed = Math.toDegrees(TestWings.figures(wing(8, 1, 0, 4)).zeroLiftAngle());
        assertEquals(1.83, washed - flat, 0.03);
        // a tapered wing stalls outboard; washout brings the stall in
        WingFigures tapered = TestWings.figures(wing(8, 0.4, 0, 0)), twisted = TestWings.figures(wing(8, 0.4, 0, 3));
        assertTrue(tapered.stallStation() > 0.5 && twisted.stallStation() < tapered.stallStation() - 0.08,
                tapered.stallStation() + " and washed out " + twisted.stallStation());
        // the loading the Span tab draws: at the stall one strip is at its limit and none past it
        int touching = 0;
        for (int i = 0; i < twisted.system().size(); i++) {
            double room = twisted.stripLimit(i) - twisted.stripLoading(i, twisted.stallAngle());
            assertTrue(twisted.isReference(i) && room > -1e-9, "strip " + i + " past its limit by " + -room);
            touching += room < 1e-9 ? 1 : 0;
        }
        assertTrue(touching >= 1 && touching <= 2, touching + " strips at their limit");
    }
}
