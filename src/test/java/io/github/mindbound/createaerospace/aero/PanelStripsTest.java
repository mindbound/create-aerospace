package io.github.mindbound.createaerospace.aero;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelPatch;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelTestShapes;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Strips cut from real aero panel shapes: chord along +x (downstream), span along +y, FACING +z. */
class PanelStripsTest {

    private static WingPatch panel(AeroPanelShape shape, int chord, int span) {
        return AeroPanelPatch.of(shape, chord, span, new Vector3D(chord, span, 0), Vector3D.PLUS_I, Vector3D.PLUS_J,
                Vector3D.PLUS_K, false, false, false);
    }

    private static double area(List<Strip> strips) {
        return strips.stream().mapToDouble(Strip::area).sum();
    }

    @Test
    void aRowOfPlainPanels() {
        List<WingPatch> row = new ArrayList<>();
        for (int s = 0; s < 4; s++) {
            row.add(panel(AeroPanelShape.DEFAULT, 0, s));
        }
        List<Strip> strips = Strips.cut(0, row);
        assertEquals(32, strips.size());
        assertEquals(4, area(strips), 1e-9);
        assertEquals(4, Strips.aspectRatio(strips), 1e-9);
        for (Strip s : strips) {
            assertEquals(1, s.chord(), 1e-9);
            assertEquals(1 / 8.0, s.width(), 1e-9);
            assertEquals(0, s.leadingEdge().getX(), 1e-9);
            assertEquals(0.5, s.leadingEdge().getZ(), 1e-9);
            assertEquals(0.125, s.section().thickness(), 1e-9);
            assertEquals(0, s.section().zeroLiftAngle(), 1e-12);
            assertEquals(1, s.normal().getZ(), 1e-12);
            assertEquals(Section.normalForceAt90(4), s.section().normalForce(), 1e-12);
        }
    }

    @Test
    void panelsAlongTheChordMakeOneSectionAndAGapMakesTwo() {
        List<WingPatch> joined = new ArrayList<>();
        List<WingPatch> slotted = new ArrayList<>();
        for (int s = 0; s < 3; s++) {
            joined.add(panel(AeroPanelShape.DEFAULT, 0, s));
            joined.add(panel(AeroPanelShape.DEFAULT, 1, s));
            slotted.add(panel(AeroPanelShape.DEFAULT, 0, s));
            slotted.add(panel(AeroPanelShape.DEFAULT, 2, s));
        }
        List<Strip> one = Strips.cut(0, joined);
        assertEquals(24, one.size());
        one.forEach(s -> assertEquals(2, s.chord(), 1e-9));
        one.forEach(s -> assertEquals(0.0625, s.section().thickness(), 1e-9));
        List<Strip> two = Strips.cut(0, slotted);
        assertEquals(48, two.size());
        two.forEach(s -> assertEquals(1, s.chord(), 1e-9));
        assertEquals(6, area(two), 1e-9);
    }

    @Test
    void aGridListedFromTheOtherTipFacesTheSameWay() {
        // grid lines listed against the span axis: the strips still face up, with their thickness on the upper side
        double[] up = TestWings.uniformStations(4, 32);
        double[] down = new double[up.length];
        for (int k = 0; k < up.length; k++) {
            down[k] = up[up.length - 1 - k];
        }
        for (double[] stations : List.of(up, down)) {
            for (Strip s : Strips.cut(0, List.of(TestWings.patch(stations, y -> 1, y -> 0, y -> 0, y -> 0, 9)))) {
                assertEquals(1, s.normal().getZ(), 1e-12);
                assertEquals(0.02, s.section().thickness(), 1e-3);
                assertTrue(s.bound().getY() > 0);
            }
        }
    }

    @Test
    void cellsWithNoThicknessAreHoles() {
        // a plate that has no thickness from line j = 7 on: the last strip (lines 7..8) is a hole
        AeroPanelShape tip = AeroPanelShape.of((i, j) -> j >= 7 ? 0.5 : 9 / 16.0, (i, j) -> j >= 7 ? 0.5 : 7 / 16.0);
        List<Strip> strips = Strips.cut(0, List.of(panel(tip, 0, 0)));
        assertEquals(7, strips.size());
        // thickness running out at the trailing edge only shortens nothing: those cells still have a thick corner
        AeroPanelShape wedge = AeroPanelShape.of((i, j) -> 0.5 + 0.05 * (8 - i) / 8, (i, j) -> 0.5 - 0.05 * (8 - i) / 8);
        List<Strip> w = Strips.cut(0, List.of(panel(wedge, 0, 0)));
        assertEquals(8, w.size());
        w.forEach(s -> assertEquals(1, s.chord(), 1e-9));
    }

    @Test
    void camberIsMeasuredFromTheChord() {
        // a NACA 4412-like panel (4 % camber at 40 %, 10 % thick), level: every strip's section is thin-airfoil theory
        // on the panel's nine camber points; that comes within 5 % of the mean line's closed form, 2 x -2.077 deg
        // (linear in camber; NACA 2412's -2.077 deg, as in ThinAirfoilTest)
        AeroPanelShape cambered = AeroPanelShape.of((i, j) -> 0.4 + ThinAirfoilTest.naca4(0.04, 0.4, i / 8.0) + 0.05 * Math.sin(Math.PI * i / 8),
                (i, j) -> 0.4 + ThinAirfoilTest.naca4(0.04, 0.4, i / 8.0) - 0.05 * Math.sin(Math.PI * i / 8));
        double[] x = new double[9], z = new double[9];
        for (int k = 0; k < 9; k++) {
            x[k] = k / 8.0;
            z[k] = ThinAirfoilTest.naca4(0.04, 0.4, x[k]);
        }
        double expected = Section.thinAirfoil(x, z)[0];
        for (Strip s : Strips.cut(0, List.of(panel(cambered, 0, 0)))) {
            assertEquals(expected, s.section().zeroLiftAngle(), 5e-4); // heights are rounded to 1/8192 block
            assertEquals(-2 * 2.077, Math.toDegrees(s.section().zeroLiftAngle()), 0.05 * 2 * 2.077);
            assertEquals(0.1, s.section().thickness(), 1e-3);
            assertEquals(0.04, s.section().camber(), 1e-3);
        }
    }

    @Test
    void twistIsTheChordsIncidence() {
        // AeroPanelTestShapes.CAMBER_TWIST: -5 to +5 degrees nose up across the span, as a shear about the quarter chord
        List<Strip> strips = Strips.cut(0, List.of(panel(AeroPanelTestShapes.CAMBER_TWIST, 0, 0)));
        assertEquals(8, strips.size());
        for (int k = 0; k < 8; k++) {
            Strip s = strips.get(k);
            double twist = -5 + 10 * (k + 0.5) / 8;
            double incidence = Math.toDegrees(Math.atan2(-s.chordDir().getZ(), s.chordDir().getX()));
            assertEquals(twist, incidence, 0.01, "strip " + k);
            assertTrue(s.section().zeroLiftAngle() < 0 && s.section().zeroLiftMoment() < 0);
        }
    }

    @Test
    void rolledAndReversedPanelsGiveTheSameWing() {
        AeroPanelShape shape = AeroPanelTestShapes.CAMBER_TWIST;
        AeroPanelShape transposed = AeroPanelShape.of((i, j) -> shape.upper(j, i), (i, j) -> shape.lower(j, i));
        List<Strip> plain = Strips.cut(0, List.of(panel(shape, 0, 0)));
        // the same panel rolled a quarter turn: its grid's u runs along the span (+y), v along the chord (+x)
        WingPatch rolled = AeroPanelPatch.of(transposed, 0, 0, Vector3D.ZERO, Vector3D.PLUS_J, Vector3D.PLUS_I,
                Vector3D.PLUS_K, true, false, false);
        List<Strip> fromRolled = Strips.cut(0, List.of(rolled));
        // and mirrored along the chord: u runs upstream from the far corner, so the leading edge is its high end
        AeroPanelShape flipped = AeroPanelShape.of((i, j) -> shape.upper(8 - i, j), (i, j) -> shape.lower(8 - i, j));
        WingPatch reversed = AeroPanelPatch.of(flipped, 0, 0, new Vector3D(1, 0, 0), Vector3D.MINUS_I, Vector3D.PLUS_J,
                Vector3D.PLUS_K, false, true, false);
        List<Strip> fromReversed = Strips.cut(0, List.of(reversed));
        // and mirrored along the span: v runs from the far side, the wing's span the other way
        AeroPanelShape across = AeroPanelShape.of((i, j) -> shape.upper(i, 8 - j), (i, j) -> shape.lower(i, 8 - j));
        WingPatch spanReversed = AeroPanelPatch.of(across, 0, 0, new Vector3D(0, 1, 0), Vector3D.PLUS_I, Vector3D.MINUS_J,
                Vector3D.PLUS_K, false, false, true);
        List<Strip> fromSpanReversed = Strips.cut(0, List.of(spanReversed));
        for (List<Strip> other : List.of(fromRolled, fromReversed, fromSpanReversed)) {
            assertEquals(plain.size(), other.size());
            for (int k = 0; k < plain.size(); k++) {
                assertEquals(0, plain.get(k).leadingEdge().distance(other.get(k).leadingEdge()), 1e-9);
                assertEquals(0, plain.get(k).trailingEdge().distance(other.get(k).trailingEdge()), 1e-9);
                assertEquals(0, plain.get(k).boundStart().distance(other.get(k).boundStart()), 1e-9);
                assertEquals(plain.get(k).section(), other.get(k).section());
            }
        }
    }

    @Test
    void rakedTipsKeepStreamwiseSections() {
        // tips raked by edges in the plane (step 3's shaping): the tip panels' grid lines fan out, but sections stay
        // streamwise, so the wing lifts like the same planform cut into streamwise strips (TestWings, 8 per metre)
        for (double rake : new double[] {0.25, 0.5}) {
            int raw = (int) Math.round(rake * AeroPanelShape.SCALE);
            AeroPanelLayer design = AeroPanelLayer.heightsOf(AeroPanelShape.DEFAULT);
            AeroPanelShape right = AeroPanelShape.resolve(design, AeroPanelLayer.ZERO.toBuilder().edgeV(8, 8, -raw).build());
            AeroPanelShape left = AeroPanelShape.resolve(design, AeroPanelLayer.ZERO.toBuilder().edgeV(8, 0, raw).build());
            assertTrue(right.isPlanformValid() && left.isPlanformValid());
            List<WingPatch> row = new ArrayList<>();
            for (int k = 0; k < 8; k++) {
                row.add(panel(k == 0 ? left : k == 7 ? right : AeroPanelShape.DEFAULT, 0, k));
            }
            List<Strip> strips = Strips.cut(0, row);
            for (Strip st : strips) {
                assertEquals(1, st.chordDir().getX(), 1e-12);
            }
            // the planform: 8 m of span at the leading edge, the tips cut back to 8 - 2 rake at the trailing edge
            assertEquals(8 - rake, strips.stream().mapToDouble(Strip::area).sum(), 1e-9);
            // the reference: chord 1 inboard, falling linearly to 0 over the last rake of each tip
            double r = rake;
            java.util.function.DoubleUnaryOperator chord = y -> Math.min(1, (4 - Math.abs(y - 4)) / r);
            double[] stations = TestWings.uniformStations(8, 256);
            for (int k = 0; k < stations.length; k++) {
                stations[k] += 4;
            }
            WingPatch ref = TestWings.patch(stations, chord, y -> chord.applyAsDouble(y) / 4, y -> 0, y -> 0, 9);
            List<Strip> refStrips = new ArrayList<>(Strips.cut(0, List.of(ref)));
            Section plain = strips.get(20).section();
            refStrips.replaceAll(st -> st.withSection(plain));
            List<Strip> same = new ArrayList<>(strips);
            same.replaceAll(st -> st.withSection(plain));
            WingFigures f = TestWings.figures(same), g = TestWings.figures(refStrips);
            assertEquals(g.liftSlope(), f.liftSlope(), 0.02 * g.liftSlope(), "rake " + rake);
            assertTrue(f.spanEfficiency() > 0.95, "rake " + rake + ": e " + f.spanEfficiency());
        }
    }

    @Test
    void dihedralFromHeightsTurnsTheStrips() {
        // a wing bent up 30 degrees each side by its heights: strips square to the bent surface, a smaller projected
        // area, and in sideslip the wing the air comes from lifts more, rolling the craft away from it
        double gamma = Math.toRadians(30);
        double[] stations = TestWings.uniformStations(8, 64);
        WingPatch bent = TestWings.patch(stations, y -> 1, y -> 0, y -> Math.tan(gamma) * Math.abs(y), y -> 0, 9);
        List<Strip> strips = new ArrayList<>(Strips.cut(0, List.of(bent)));
        strips.replaceAll(st -> st.withSection(TestWings.PLAIN));
        for (Strip st : strips) {
            double side = Math.signum(st.quarterChord().getY());
            assertEquals(Math.cos(gamma), st.normal().getZ(), 1e-9);
            assertEquals(-side * Math.sin(gamma), st.normal().getY(), 1e-9);
        }
        WingFigures f = TestWings.figures(strips);
        assertEquals(8, f.area(), 1e-9); // projected: 8 / cos(30) of surface, times cos(30)
        WingFigures level = TestWings.figures(TestWings.flat(stations, y -> 1, 0, TestWings.PLAIN));
        assertTrue(f.liftSlope() < 0.97 * level.liftSlope() && f.liftSlope() > 0.75 * level.liftSlope(), "CLa " + f.liftSlope());
        // sideslip 5 degrees, air coming from +y: rolling moment about the forward axis (-x), rolling +y up is negative
        double beta = Math.toRadians(5), alpha = Math.toRadians(4);
        Vector3D air = new Vector3D(Math.cos(alpha) * Math.cos(beta), -Math.sin(beta), Math.sin(alpha));
        LiftingSystem sys = TestWings.system(strips);
        double roll = 0;
        for (LiftingSystem.StripLoad l : sys.loads(LiftingLineTest.uniform(strips.size(), air), LiftingLineTest.ones(strips.size()))) {
            roll += l.point().crossProduct(l.force()).getX();
        }
        double cl = roll / (0.5 * 8 * 8); // about +x: +y rising is positive
        double strip = level.liftSlope() * beta * gamma / 4; // strip theory, a rough guide
        assertTrue(cl > 0.5 * strip && cl < 2 * strip, "C_l " + cl + " vs strip theory " + strip);
    }

    @Test
    void aWingFacingDownStallsLikeOneFacingUp() {
        // the same wing built upside down: the same lift slope, stall and runtime; its strips stall at their minLift
        double[] stations = TestWings.uniformStations(8, 64);
        WingPatch upright = TestWings.patch(stations, y -> 1, y -> 0, y -> 0, y -> 0, 9);
        List<Strip> a = new ArrayList<>(Strips.cut(0, List.of(upright)));
        List<Strip> b = new ArrayList<>(Strips.cut(0, List.of(upright.flipped())));
        a.replaceAll(st -> st.withSection(TestWings.PLAIN));
        b.replaceAll(st -> st.withSection(TestWings.PLAIN));
        WingFigures fa = TestWings.figures(a), fb = TestWings.figures(b);
        assertEquals(fa.liftSlope(), fb.liftSlope(), 1e-9);
        assertEquals(fa.maxLift(), fb.maxLift(), 1e-9);
        assertEquals(fa.stallAngle(), fb.stallAngle(), 1e-9);
        assertEquals(fa.runtimeCoefficients(0.2)[0], fb.runtimeCoefficients(0.2)[0], 1e-9);
    }

    @Test
    void panelsFacingEitherWayInOneRunJoin() {
        // a plain panel and, behind it in the same plane, one placed facing down: one 2-block section
        List<WingPatch> mixed = new ArrayList<>();
        for (int s = 0; s < 2; s++) {
            mixed.add(panel(AeroPanelShape.DEFAULT, 0, s));
            mixed.add(AeroPanelPatch.of(AeroPanelShape.DEFAULT, 1, s, new Vector3D(1, s, 1), Vector3D.PLUS_I,
                    Vector3D.PLUS_J, Vector3D.MINUS_K, false, false, false));
        }
        List<Strip> strips = Strips.cut(0, mixed);
        assertEquals(16, strips.size());
        for (Strip st : strips) {
            assertEquals(2, st.chord(), 1e-9);
            assertEquals(0.0625, st.section().thickness(), 1e-9);
            assertEquals(1, st.normal().getZ(), 1e-12);
        }
        // a wall panel (facing +y) behind a plain one is a separate element, not an average
        List<WingPatch> corner = List.of(panel(AeroPanelShape.DEFAULT, 0, 0), AeroPanelPatch.of(AeroPanelShape.DEFAULT, 1, 0,
                new Vector3D(1, 0, 0), Vector3D.PLUS_I, Vector3D.PLUS_K, Vector3D.PLUS_J, false, false, false));
        for (Strip st : Strips.cut(0, corner)) {
            assertEquals(1, st.chord(), 1e-9);
        }
    }

    @Test
    void halfAWingFacingDownKeepsItsAspectRatio() {
        // two plain panels, then two placed facing down beside them: span 4, area 4, whichever way each faces
        List<WingPatch> row = new ArrayList<>();
        for (int s = 0; s < 4; s++) {
            row.add(s < 2 ? panel(AeroPanelShape.DEFAULT, 0, s) : AeroPanelPatch.of(AeroPanelShape.DEFAULT, 0, s,
                    new Vector3D(0, s, 1), Vector3D.PLUS_I, Vector3D.PLUS_J, Vector3D.MINUS_K, false, false, false));
        }
        List<Strip> strips = Strips.cut(0, row);
        assertTrue(strips.get(0).spanDir().dotProduct(strips.get(strips.size() - 1).spanDir()) < 0,
                "the halves' span directions are opposite");
        assertEquals(4, Strips.aspectRatio(strips), 1e-9);
        assertEquals(Section.normalForceAt90(4), strips.get(0).section().normalForce(), 1e-12);
    }
}
