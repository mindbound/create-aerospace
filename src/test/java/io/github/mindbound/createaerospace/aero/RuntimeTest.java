package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static io.github.mindbound.createaerospace.aero.LiftingLineTest.ones;
import static io.github.mindbound.createaerospace.aero.LiftingLineTest.uniform;
import static io.github.mindbound.createaerospace.aero.TestWings.cosineStations;
import static io.github.mindbound.createaerospace.aero.TestWings.elliptic;
import static io.github.mindbound.createaerospace.aero.TestWings.figures;
import static io.github.mindbound.createaerospace.aero.TestWings.flat;
import static io.github.mindbound.createaerospace.aero.TestWings.ideal;
import static io.github.mindbound.createaerospace.aero.TestWings.uniformStations;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The per-step runtime ({@link LiftingSystem#loads}) against the linear lifting line and the glide figures. */
class RuntimeTest {

    private static final Section PLAIN = TestWings.PLAIN;

    @Test
    void attachedFlowIsTheLinearLiftingLine() {
        WingFigures f = figures(flat(uniformStations(8, 64), y -> 1, 0, ideal(1.5)));
        for (double deg = -4; deg <= 6; deg += 2) {
            double a = Math.toRadians(deg);
            assertEquals(f.linearLift(a), f.runtimeCoefficients(a)[0], 0.01 * Math.abs(f.liftSlope() * a) + 1e-12, "at " + deg);
        }
    }

    @Test
    void inducedDragAgreesWithTheTrefftzPlane() {
        // with no profile drag the runtime's drag is all induced: it must give CL^2 / (pi e AR) with the Trefftz-plane e,
        // also on a swept wing, where summing the downwash at the bound vortices would fail
        double ar = 8, span = ar * Math.PI / 4;
        List<WingFigures> wings = List.of(
                figures(flat(cosineStations(span, 160), elliptic(1, span), 0, ideal(1.5))),
                figures(flat(uniformStations(5, 40), y -> 1, Math.toRadians(45), ideal(1.5))),
                figures(flat(uniformStations(8, 64), TestWings.tapered(1.4, 0.4, 8), Math.toRadians(20), ideal(1.5))));
        for (WingFigures f : wings) {
            double k = 1 / (Math.PI * f.spanEfficiency() * f.aspectRatio());
            assertTrue(f.spanEfficiency() > 0.85 && f.spanEfficiency() < 1.03, "e " + f.spanEfficiency());
            for (double deg : new double[] {2, 4, 8}) {
                double[] c = f.runtimeCoefficients(Math.toRadians(deg));
                assertEquals(k * c[0] * c[0], c[1], 0.02 * k * c[0] * c[0], "at " + deg);
            }
        }
    }

    @Test
    void theRuntimeStallsNearTheCriticalSectionEstimate() {
        WingFigures f = figures(flat(uniformStations(8, 64), y -> 1, 0, PLAIN));
        double best = 0, bestAlpha = 0;
        for (double deg = 0; deg <= 30; deg += 0.05) {
            double cl = f.runtimeCoefficients(Math.toRadians(deg))[0];
            if (cl > best) {
                best = cl;
                bestAlpha = deg;
            }
        }
        // the sections round off 10 % past their linear angle, so the runtime peaks a little above the critical-section
        // estimate, and later
        assertTrue(best >= f.maxLift() && best < 1.08 * f.maxLift(), "peak " + best + " at " + bestAlpha + " vs " + f.maxLift());
        assertTrue(bestAlpha >= Math.toDegrees(f.stallAngle()) && bestAlpha < Math.toDegrees(f.stallAngle()) + 2.5);
        assertTrue(f.runtimeCoefficients(Math.toRadians(bestAlpha + 6))[0] < 0.9 * best, "no lift break after the stall");
    }

    /** In straight flight at n times the stall speed 1 / n^2 of the lift is in use, whichever way the panels face; the sheet's stall is 1, and past it the share goes on. */
    @Test
    void theShareOfTheLiftIsTheSheetsStall() {
        Section cambered = new Section(6, Math.toRadians(-3), -0.07, 1.6, -0.9, 0.01, 0.01, 0.3, 1.25, 0.12, 0.04);
        WingPatch washedOut = TestWings.patch(uniformStations(8, 64), TestWings.tapered(1.4, 0.4, 8), y -> 0, y -> 0, y -> -Math.toRadians(Math.abs(y) / 2), 9);
        List<Strip> flipped = new ArrayList<>(Strips.cut(0, List.of(washedOut.flipped())));
        assertTrue(flipped.getFirst().normal().dotProduct(TestWings.UP) < 0);
        flipped.replaceAll(s -> s.withSection(new Section(6, Math.toRadians(3), 0.07, 0.9, -1.6, 0.01, 0.01, -0.3, 1.25, 0.12, -0.04)));
        List<Strip> twisted = new ArrayList<>(Strips.cut(0, List.of(washedOut)));
        twisted.replaceAll(s -> s.withSection(cambered));
        for (WingFigures f : List.of(figures(flat(uniformStations(8, 64), y -> 1, 0, PLAIN)), figures(flat(uniformStations(8, 64), y -> 1, 0, cambered)), figures(twisted), figures(flipped))) {
            for (double n : new double[] {1.3, 1.1, 1}) {
                double lift = f.maxLift() / (n * n), low = f.zeroLiftAngle(), high = f.stallAngle();
                for (int i = 0; i < 60; i++) {
                    double mid = (low + high) / 2;
                    low = f.linearLift(mid) < lift ? mid : low;
                    high = f.linearLift(mid) < lift ? high : mid;
                }
                double share = share(f, low, 0);
                assertEquals(1 / (n * n), share, 0.05, "at " + n + " times the stall speed");
            }
            assertTrue(share(f, f.stallAngle() + 0.1, 0) > 1.2, "no more past the stall");
            assertEquals(0, share(f, f.stallAngle(), 1), "another wing's strips count");
        }
        // pushed down the section gives less: the other end of its curve
        WingFigures f = figures(flat(uniformStations(8, 64), y -> 1, 0, cambered));
        double down = share(f, f.zeroLiftAngle() - 0.45 * (f.stallAngle() - f.zeroLiftAngle()), 0);
        assertEquals(0.45 * 1.6 / 0.9, down, 0.02);
    }

    private static double share(WingFigures f, double alpha, int wing) {
        LiftingSystem system = f.system();
        return system.share(system.loads(uniform(system.size(), new Vector3D(Math.cos(alpha), TestWings.WAKE, Math.sin(alpha), TestWings.UP)), ones(system.size())), wing);
    }

    @Test
    void finiteAndContinuousAllTheWayRound() {
        WingFigures f = figures(flat(uniformStations(8, 64), y -> 1, 0, PLAIN));
        double[] last = f.runtimeCoefficients(-Math.PI);
        for (double deg = -180; deg <= 180; deg += 0.05) {
            double[] c = f.runtimeCoefficients(Math.toRadians(deg));
            assertTrue(Double.isFinite(c[0]) && Double.isFinite(c[1]));
            assertTrue(Math.abs(c[0] - last[0]) < 0.02 && Math.abs(c[1] - last[1]) < 0.02, "jump at " + deg);
            assertTrue(c[1] > 0, "drag must oppose the flow at " + deg);
            last = c;
        }
        // broadside: no lift, the flat plate's normal force all as drag; reversed: only friction
        double[] side = f.runtimeCoefficients(Math.PI / 2);
        assertEquals(0, side[0], 0.01);
        assertEquals(PLAIN.normalForce(), side[1], 0.01);
        double[] back = f.runtimeCoefficients(Math.PI);
        assertEquals(0, back[0], 0.01);
        assertEquals(PLAIN.minDrag(), back[1], 0.005);
    }

    @Test
    void pastTheBroadsideStripsFeelNoDownwash() {
        // from 100 to 170 degrees the plate's lift has turned against the attached flow's: no share of the downwash
        List<Strip> strips = flat(uniformStations(8, 64), y -> 1, 0, PLAIN);
        LiftingSystem sys = TestWings.system(strips);
        for (double deg = 100; deg <= 170; deg += 5) {
            double a = Math.toRadians(deg);
            Vector3D v = new Vector3D(Math.cos(a), 0, Math.sin(a));
            for (LiftingSystem.StripLoad l : sys.loads(uniform(strips.size(), v), ones(strips.size()))) {
                assertEquals(deg, Math.toDegrees(l.angleOfAttack()), 1e-6, "at " + deg);
            }
        }
    }

    @Test
    void sectionMomentsReachTheCraft() {
        // a cambered wing at its zero-lift angle: no lift, a nose-down moment cm0 q S c about its quarter-chord line
        Section cambered = new Section(2 * Math.PI, Math.toRadians(-4), -0.1, 1.5, -1.5, 0.01, 0, 0, 1.25, 0.12, 0.04);
        WingFigures f = figures(flat(uniformStations(8, 64), y -> 1, 0, cambered));
        List<Strip> strips = flat(uniformStations(8, 64), y -> 1, 0, cambered);
        Vector3D v = f.air(f.zeroLiftAngle());
        Vector3D moment = Vector3D.ZERO;
        for (LiftingSystem.StripLoad l : TestWings.system(strips).loads(uniform(strips.size(), v), ones(strips.size()))) {
            moment = moment.add(l.point().crossProduct(l.force())).add(l.moment());
        }
        assertEquals(0, f.runtimeCoefficients(f.zeroLiftAngle())[0], 1e-4);
        // nose up is about +y here (forward -x, up +z): the moment is nose down
        assertEquals(-0.1 * 0.5 * 8 * 1, moment.getY(), 0.002);
    }

    @Test
    void aSimulatedGliderSettlesWhereTheFiguresSay() {
        // a point mass with a fixed attitude, flown by the runtime at 40 steps a second with Sable's damping
        // v <- v / (1 + 0.09 dt); it must settle on the glide the figures give for the angle it ends at
        List<Strip> strips = flat(uniformStations(8, 64), y -> 1, 0, PLAIN);
        LiftingSystem sys = TestWings.system(strips);
        WingFigures f = new WingFigures(sys, TestWings.UP, -1);
        double mass = 1.2, g = 11, rho = 0.2, mu = 0.09, dt = 0.025;
        double pitch = Math.toRadians(4);
        Vector3D gravity = new Vector3D(g * Math.sin(pitch), 0, -g * Math.cos(pitch)); // craft frame, nose up by pitch
        Vector3D worldUp = new Vector3D(-Math.sin(pitch), 0, Math.cos(pitch));
        Vector3D v = new Vector3D(-15, 0, 0); // flying forward (-x)
        double[] density = new double[strips.size()];
        java.util.Arrays.fill(density, rho);
        for (int step = 0; step < 40 * 400; step++) {
            Vector3D force = Vector3D.ZERO;
            for (LiftingSystem.StripLoad l : sys.loads(uniform(strips.size(), v.negate()), density)) {
                force = force.add(l.force());
            }
            v = v.add(dt / mass, force).add(dt, gravity).scalarMultiply(1 / (1 + mu * dt));
        }
        Vector3D air = v.negate();
        double alpha = Math.atan2(air.dotProduct(TestWings.UP), air.dotProduct(TestWings.WAKE));
        Glide.Point p = Glide.at(f.polar(), alpha, new Glide.Conditions(rho, f.area(), mass, g, mu, 0));
        assertEquals(p.speed(), v.getNorm(), 0.005 * p.speed());
        assertEquals(p.sinkRate(), -v.dotProduct(worldUp), 0.01 * p.sinkRate());
    }

    @Test
    void aTailInTheWingsWakeLiftsLess() {
        // the wing's downwash lowers the tail's angle by d eps / d alpha, its trailing and bound vortices' downwash at the
        // tail (more than far behind, as the bound vortex adds to it): the tail's lift slope falls by just that share
        List<Strip> wing = flat(uniformStations(8, 64), y -> 1, 0, ideal(1.5));
        List<Strip> tail = shifted(flat(uniformStations(3, 24), y -> 0.6, 0, ideal(1.5)), new Vector3D(5, 0, 0), 1);
        List<Strip> both = new java.util.ArrayList<>(wing);
        both.addAll(tail);
        double alone = tailSlope(new WingFigures(TestWings.system(tail), TestWings.UP, 1), 0);
        double behind = tailSlope(new WingFigures(TestWings.system(both), TestWings.UP, 1), wing.size());
        LiftingSystem wingAlone = TestWings.system(wing);
        double[] g = wingAlone.circulation(uniform(wing.size(), Vector3D.PLUS_K));
        double downwash = 0;
        for (Strip t : tail) {
            Vector3D w = Vector3D.ZERO;
            for (int j = 0; j < wing.size(); j++) {
                w = w.add(g[j], wingAlone.influence(t.controlPoint(TestWings.WAKE), j));
            }
            downwash -= w.getZ() / tail.size();
        }
        assertEquals(1 - downwash, behind / alone, 0.03, "tail slope ratio");
        // and that downwash is of the size lifting-line theory gives, 2 CL_alpha / (pi A) far behind an elliptic wing
        // (Glauert, 12.33); a rectangular wing sheds more of it near its tips, so less reaches the tail's span
        double farField = 2 * figures(wing).liftSlope() / (Math.PI * 8);
        assertTrue(downwash > 0.75 * farField && downwash < 1.5 * farField, "d eps / d alpha " + downwash + " vs " + farField);
        // the tail's own figures in the wing's flow: its area, and that same lift slope
        WingFigures own = new WingFigures(TestWings.system(both), TestWings.UP, s -> s.wing() == 1, true);
        assertEquals(1.8, own.area(), 1e-9, "the tail's area");
        assertEquals(behind, own.liftSlope(), 0.01 * behind, "the tail's own lift slope");
        WingFigures ownAlone = new WingFigures(TestWings.system(tail), TestWings.UP, s -> s.wing() == 1, true);
        WingFigures whole = new WingFigures(TestWings.system(tail), TestWings.UP, 1);
        assertEquals(whole.liftSlope(), ownAlone.liftSlope(), 1e-12, "on its own, a surface's figures are the system's");
        assertEquals(whole.spanEfficiency(), ownAlone.spanEfficiency(), 1e-12, "and so is its span efficiency");
        // the whole craft's figures on the tail's area would be the wing's lift too: several times larger
        assertTrue(new WingFigures(TestWings.system(both), TestWings.UP, 1).liftSlope() > 3 * own.liftSlope(), "the system's, not the tail's");
        // its span efficiency is its own loading's: behind the wing much as alone (the wing's downwash, stronger near
        // the tail's middle, unloads the middle a little)
        assertEquals(ownAlone.spanEfficiency(), own.spanEfficiency(), 0.1 * ownAlone.spanEfficiency(),
                "e behind the wing " + own.spanEfficiency() + " vs " + ownAlone.spanEfficiency());
    }

    @Test
    void aSurfacesOwnLiftAtZeroIsItsOwn() {
        // a cambered wing makes lift at zero angle; a symmetric tail behind it, in its downwash, makes its own (less
        // than none): the tail's own figures count only its strips, not the wing's lift over the tail's area
        Section cambered = new Section(2 * Math.PI, Math.toRadians(-3), 0, 1.5, -1.5, 0, 0, 0, 1.25, 0.12, 0);
        List<Strip> wing = flat(uniformStations(8, 64), y -> 1, 0, cambered);
        List<Strip> tail = shifted(flat(uniformStations(3, 24), y -> 0.6, 0, ideal(1.5)), new Vector3D(5, 0, 0), 1);
        List<Strip> both = new java.util.ArrayList<>(wing);
        both.addAll(tail);
        WingFigures own = new WingFigures(TestWings.system(both), TestWings.UP, s -> s.wing() == 1, true);
        double lift = 0, area = 0;
        for (int i = wing.size(); i < both.size(); i++) {
            double a = own.system().strip(i).area();
            lift += own.stripLift(i, 0) * a;
            area += a;
        }
        assertEquals(lift / area, own.liftAtZero(), 1e-9 + 1e-6 * Math.abs(lift / area), "the tail's own lift at zero");
        assertTrue(own.liftAtZero() < 0, "in the wing's downwash the tail lifts down at zero: " + own.liftAtZero());
        WingFigures whole = new WingFigures(TestWings.system(both), TestWings.UP, 1);
        assertTrue(whole.liftAtZero() > 0.5, "the system's on the tail's area is the wing's lift: " + whole.liftAtZero());
    }

    @Test
    void aTailCrossingAWingsTrailingVortexStaysSmooth() {
        // a flap's edge sheds a strong trailing vortex; a tail strip passing through its wake gets the sheet, not a line
        Section flap = new Section(2 * Math.PI, Math.toRadians(-8), 0, 1.5, -1.5, 0, 0, 0, 1.25, 0.12, 0.05);
        List<Strip> wing = new java.util.ArrayList<>(flat(uniformStations(8, 64), y -> 1, 0, ideal(1.5)));
        wing.replaceAll(s -> Math.abs(s.quarterChord().getY()) < 1 ? s.withSection(flap) : s);
        double least = Double.POSITIVE_INFINITY, most = Double.NEGATIVE_INFINITY;
        for (double shift = 0; shift <= 0.125; shift += 0.005) {
            List<Strip> both = new java.util.ArrayList<>(wing);
            both.addAll(shifted(flat(uniformStations(3, 24), y -> 0.6, 0, ideal(1.5)), new Vector3D(5, shift, 0), 1));
            LiftingSystem sys = TestWings.system(both);
            double z = 0;
            for (LiftingSystem.StripLoad l : sys.loads(uniform(both.size(), Vector3D.PLUS_I), ones(both.size()))) {
                if (l.point().getX() > 4) {
                    z += l.force().getZ();
                }
            }
            least = Math.min(least, z);
            most = Math.max(most, z);
        }
        assertTrue(most - least < 0.05 * Math.abs(most + least) / 2, "tail lift from " + least + " to " + most);
    }

    @Test
    void reversedFlowHasNoInducedThrust() {
        WingFigures f = figures(flat(uniformStations(8, 64), y -> 1, 0, PLAIN));
        for (double deg = 95; deg <= 265; deg += 5) {
            double a = Math.toRadians(deg);
            assertTrue(f.runtimeCoefficients(a)[1] >= PLAIN.drag(a) - 1e-9, "at " + deg);
        }
    }

    @Test
    void coincidentStripsActAsOne() {
        // two wings in one place (panels whose heights put them on one another): a solve, and about one wing's lift
        // (the core between wings softens the other's trailing legs, so a little more)
        List<Strip> one = flat(uniformStations(8, 64), y -> 1, 0, ideal(1.5));
        List<Strip> two = new java.util.ArrayList<>(one);
        two.addAll(shifted(one, Vector3D.ZERO, 1));
        WingFigures single = figures(one);
        WingFigures pair = new WingFigures(TestWings.system(two), TestWings.UP, 0);
        assertEquals(single.liftSlope(), pair.liftSlope(), 0.06 * single.liftSlope());
        // and two strips of one wing in one place: the pseudo-inverse shares their circulation, so the lift is one
        // wing's (on twice the counted area)
        List<Strip> doubled = new java.util.ArrayList<>(one);
        doubled.addAll(one);
        assertEquals(single.liftSlope() / 2, new WingFigures(TestWings.system(doubled), TestWings.UP, 0).liftSlope(), 1e-6 * single.liftSlope());
        assertTrue(Double.isFinite(pair.runtimeCoefficients(0.1)[0]));
    }

    @Test
    void aSurfaceEdgeOnToTheFlightIsALoneSection() {
        // a wing whose span runs along the wake has no lifting line: no solve, finite plate forces
        List<Strip> strips = flat(uniformStations(8, 64), y -> 1, 0, PLAIN);
        LiftingSystem sys = LiftingSystem.of(strips, Vector3D.PLUS_J);
        for (int i = 0; i < sys.size(); i++) {
            assertTrue(!sys.isActive(i));
        }
        Vector3D v = new Vector3D(Math.cos(0.1), 0, Math.sin(0.1)); // air along the chord, which is across this wake
        Vector3D force = Vector3D.ZERO;
        for (LiftingSystem.StripLoad l : sys.loads(uniform(strips.size(), v), ones(strips.size()))) {
            force = force.add(l.force());
        }
        // each strip on its own: the 2D section's lift, no downwash
        assertEquals(0.5 * 8 * PLAIN.lift(0.1), force.dotProduct(new Vector3D(-Math.sin(0.1), 0, Math.cos(0.1))), 1e-9);
    }

    @Test
    void badInputGivesNoForce() {
        List<Strip> strips = flat(uniformStations(8, 64), y -> 1, 0, PLAIN);
        LiftingSystem sys = TestWings.system(strips);
        Vector3D[] air = uniform(strips.size(), new Vector3D(10, 0, 1));
        air[3] = new Vector3D(Double.NaN, 0, 0);
        double[] rho = ones(strips.size());
        rho[5] = -1;
        LiftingSystem.StripLoad[] loads = sys.loads(air, rho);
        for (LiftingSystem.StripLoad l : loads) {
            assertTrue(Double.isFinite(l.force().getNorm()));
        }
        assertEquals(0, loads[5].force().getNorm(), 0);
    }

    static List<Strip> shifted(List<Strip> strips, Vector3D by, int wing) {
        List<Strip> out = new java.util.ArrayList<>();
        for (Strip s : strips) {
            out.add(new Strip(wing, s.leadingEdge().add(by), s.trailingEdge().add(by), s.boundStart().add(by),
                    s.boundEnd().add(by), s.chordDir(), s.normal(), s.spanDir(), s.chord(), s.width(), s.section(), s.first(), s.last()));
        }
        return out;
    }

    // the lift slope of the strips from index first on, on their own area
    private static double tailSlope(WingFigures f, int first) {
        double lift = 0, area = 0;
        for (int i = first; i < f.system().size(); i++) {
            double a = f.system().strip(i).area();
            lift += (f.stripLift(i, 0.01) - f.stripLift(i, 0)) / 0.01 * a;
            area += a;
        }
        return lift / area;
    }
}
