package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Rotation;
import org.hipparchus.geometry.euclidean.threed.RotationConvention;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.hipparchus.linear.Array2DRowRealMatrix;
import org.hipparchus.linear.ArrayRealVector;
import org.hipparchus.linear.LUDecomposition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The wings' impulse on a rigid body that is stepped as Sable steps a craft: a 12 x 2 wing with a tail and a fin, flying
 * towards -x with z up. Its glide is held against the figures, its fast flight against the same flight in short steps.
 */
class FlightStepTest {

    private static final double DT = 0.025, RHO = 0.2, UNIVERSAL_DRAG = 0.09;
    private static final Vector3D GRAVITY = new Vector3D(0, 0, -11);
    /** How many small steps Sable's solver takes gravity and the motion in. */
    private static final int ITERATIONS = 18;
    private static final double LATE = (1 - 1.0 / ITERATIONS) / 2;

    private static final Section CAMBERED = new Section(2 * Math.PI, Math.toRadians(-2), -0.05, 1.3, -1.0, 0.012, 0.01, 0.2, 1.25, 0.12, 0.02);
    private static final Vector3D CENTRE = new Vector3D(0.1, 0, -0.2);

    /** The strips, the tail turned nose up by {@code tail} radians. */
    private static LiftingSystem craft(double tail) {
        List<Strip> strips = new ArrayList<>(Strips.cut(0, List.of(
                TestWings.patch(TestWings.uniformStations(12, 48), y -> 2, y -> 0, y -> 0.1 * Math.abs(y), y -> 0, 9))));
        strips.replaceAll(s -> s.withSection(CAMBERED));
        List<WingPatch> rest = List.of(TestWings.patch(TestWings.uniformStations(4, 16), y -> 1, y -> 8, y -> 0, y -> tail, 9),
                upright(TestWings.patch(TestWings.uniformStations(2, 8), y -> 1, y -> 8, y -> 0, y -> 0, 9)));
        for (int k = 0; k < 2; k++) {
            Strips.cut(1 + k, List.of(rest.get(k))).forEach(s -> strips.add(s.withSection(TestWings.PLAIN)));
        }
        return TestWings.system(strips);
    }

    // a flat surface along y, stood up on the ground: its span runs up, its upper side faces -y
    private static WingPatch upright(WingPatch p) {
        return new WingPatch(p.chordIndex(), p.spanIndex(), stand(p.upper()), stand(p.lower()), Vector3D.MINUS_J, Vector3D.PLUS_K);
    }

    private static Vector3D[][] stand(Vector3D[][] points) {
        return Arrays.stream(points).map(row -> Arrays.stream(row).map(a -> new Vector3D(a.getX(), -a.getZ(), a.getY() + 1)).toArray(Vector3D[]::new))
                .toArray(Vector3D[][]::new);
    }

    /** What Sable does with a body in one step of its physics. */
    private static final class Body {
        final double mass;
        final double[][] inertia;
        Vector3D x = Vector3D.ZERO, v = Vector3D.ZERO, w = Vector3D.ZERO;
        Vector3D[] axes = {Vector3D.PLUS_I, Vector3D.PLUS_J, Vector3D.PLUS_K};

        Body(double mass) {
            this.mass = mass;
            inertia = new double[][] {{9 * mass, 0, 3 * mass}, {0, 7 * mass, 0}, {3 * mass, 0, 15 * mass}};
        }

        Vector3D world(Vector3D a) {
            return new Vector3D(a.getX(), axes[0], a.getY(), axes[1], a.getZ(), axes[2]);
        }

        Vector3D own(Vector3D a) {
            return new Vector3D(a.dotProduct(axes[0]), a.dotProduct(axes[1]), a.dotProduct(axes[2]));
        }

        void push(FlightStep.Impulse j) {
            v = v.add(world(j.linear()).scalarMultiply(1 / mass));
            w = w.add(world(solve(inertia, j.angular())));
        }

        void move(double dt) {
            Vector3D spin = own(w);
            w = world(spin.subtract(solve(inertia, spin.crossProduct(times(inertia, spin))).scalarMultiply(dt)));
            double h = dt / ITERATIONS;
            for (int k = 0; k < ITERATIONS; k++) {
                v = v.add(h, GRAVITY);
                x = x.add(h, v);
            }
            turn(w, w.getNorm() * dt);
            v = v.scalarMultiply(1 / (1 + UNIVERSAL_DRAG * dt));
            w = w.scalarMultiply(1 / (1 + UNIVERSAL_DRAG * dt));
        }

        void turn(Vector3D about, double angle) {
            if (angle != 0) {
                Rotation r = new Rotation(about, angle, RotationConvention.VECTOR_OPERATOR);
                axes = Arrays.stream(axes).map(r::applyTo).toArray(Vector3D[]::new);
            }
        }

        double kinetic() {
            return 0.5 * mass * v.getNorm2Sq() + 0.5 * own(w).dotProduct(times(inertia, own(w)));
        }
    }

    private static Vector3D times(double[][] m, Vector3D a) {
        return new Vector3D(new Array2DRowRealMatrix(m).operate(a.toArray()));
    }

    private static Vector3D solve(double[][] m, Vector3D a) {
        return new Vector3D(new LUDecomposition(new Array2DRowRealMatrix(m)).getSolver().solve(new ArrayRealVector(a.toArray())).toArray());
    }

    private static FlightStep.Impulse impulse(FlightStep step, LiftingSystem wing, Body b, double dt) {
        return step.step(wing, RHO, b.axes, CENTRE, b.mass, b.inertia, b.v, b.w, GRAVITY, dt, LATE);
    }

    /** At the angle of attack that carries the craft's weight at that speed, flying level. */
    private static Body level(LiftingSystem wing, double mass, double speed) {
        WingFigures f = new WingFigures(wing, TestWings.UP, 0);
        double cl = mass * 11 / (0.5 * RHO * speed * speed * f.area());
        Body b = new Body(mass);
        b.turn(Vector3D.PLUS_J, (cl - f.liftAtZero()) / f.liftSlope());
        b.v = new Vector3D(-speed, 0, 0);
        return b;
    }

    // ---- the glide -------------------------------------------------------------------------------------------------

    // Flies from a little off its trim for 80 s with part of its weight carried from outside; the last 20 s against the figures.
    private static void glides(double carried, double within) {
        LiftingSystem wing = craft(Math.toRadians(-3));
        WingFigures f = new WingFigures(wing, TestWings.UP, 0);
        double lo = f.zeroLiftAngle() + 0.01, hi = f.stallAngle(), mass = 40;
        double trim = f.trimAngle(Glide.tabulate(f.polar(), lo, hi, 240), lo, hi, CENTRE);
        Glide.Point p = Glide.at(f.polar(), trim, new Glide.Conditions(RHO, f.area(), mass, 11 * (1 - carried), UNIVERSAL_DRAG, 0));
        Body b = new Body(mass);
        double path = Math.atan2(1, p.ratio());
        b.turn(Vector3D.PLUS_J, trim - path);
        b.v = new Vector3D(-Math.cos(path), 0, -Math.sin(path)).scalarMultiply(1.1 * p.speed());
        FlightStep step = new FlightStep();
        Vector3D from = Vector3D.ZERO;
        for (int i = 0; i < 3200; i++) {
            if (i == 2400) {
                from = b.x;
            }
            b.push(impulse(step, wing, b, DT));
            b.v = b.v.add(-carried * DT, GRAVITY);
            b.move(DT);
        }
        Vector3D flown = b.x.subtract(from).scalarMultiply(1 / 20.0);
        assertEquals(p.speed(), flown.getNorm(), within * p.speed());
        assertEquals(p.sinkRate(), -flown.getZ(), within * p.sinkRate());
    }

    @Test
    void glidesAsTheFiguresSay() {
        glides(0, 0.005);
    }

    @Test
    void aSteadyOutsidePushIsLearned() {
        glides(0.5, 0.005);
    }

    // ---- fast ------------------------------------------------------------------------------------------------------

    @Test
    void aFastRollDiesOut() {
        LiftingSystem wing = craft(0);
        Body b = level(wing, 4, 100), plain = level(wing, 4, 100);
        b.w = plain.w = new Vector3D(0.5, 0, 0);
        FlightStep step = new FlightStep();
        for (int i = 0; i < 12; i++) {
            b.push(impulse(step, wing, b, DT));
            b.move(DT);
            FlightStep once = new FlightStep(); // its loads, put on as they are
            impulse(once, wing, plain, DT);
            Vector3D force = Vector3D.ZERO, moment = Vector3D.ZERO;
            for (LiftingSystem.StripLoad l : once.loads()) {
                force = force.add(l.force());
                moment = moment.add(l.point().subtract(CENTRE).crossProduct(l.force())).add(l.moment());
            }
            plain.push(new FlightStep.Impulse(force.scalarMultiply(DT), moment.scalarMultiply(DT)));
            plain.move(DT);
        }
        assertTrue(Math.abs(b.own(b.w).getX()) < 0.05, "roll left: " + b.w);
        assertFalse(Math.abs(plain.own(plain.w).getX()) < 2, "the plain force should throw it about: " + plain.w);
    }

    // Some flight in steps of dt, with a steady twist from outside (angular impulse a second over the mass, craft axes).
    private static Body flown(double mass, double speed, Vector3D spin, Vector3D twist, double seconds, double dt) {
        LiftingSystem wing = craft(0);
        Body b = level(wing, mass, speed);
        b.w = spin;
        FlightStep step = new FlightStep();
        for (int i = 0; i < Math.round(seconds / dt); i++) {
            b.push(impulse(step, wing, b, dt));
            b.push(new FlightStep.Impulse(Vector3D.ZERO, twist.scalarMultiply(mass * dt)));
            b.move(dt);
        }
        return b;
    }

    /** A second of rolling flight at 200 m/s, against the same in steps 20 times as short. */
    @Test
    void aFastTurnKeepsItsPath() {
        Vector3D spin = new Vector3D(1.5, 0.5, 0.3);
        Body b = flown(60, 200, spin, Vector3D.ZERO, 1, DT), exact = flown(60, 200, spin, Vector3D.ZERO, 1, DT / 20);
        double off = b.x.distance(exact.x), turned = 0;
        for (int k = 0; k < 3; k++) {
            turned = Math.max(turned, Math.toDegrees(Vector3D.angle(b.axes[k], exact.axes[k])));
        }
        assertTrue(off < 1 && turned < 2, off + " m, " + turned + " deg");
    }

    /** Twisted from outside (an engine off its middle), a light craft rolls as fast as its wings let it. */
    @Test
    void aSteadyOutsideTwistIsLearned() {
        Vector3D twist = new Vector3D(100, 0, 0);
        double roll = flown(4, 60, Vector3D.ZERO, twist, 0.5, DT).w.getNorm(), exact = flown(4, 60, Vector3D.ZERO, twist, 0.5, DT / 20).w.getNorm();
        assertEquals(exact, roll, 0.05 * exact);
    }

    /** The craft is lighter than the step believes: no shaking. */
    @Test
    void aWrongMassDoesntShakeIt() {
        LiftingSystem wing = craft(0);
        Body b = level(wing, 4, 100);
        b.w = new Vector3D(0.5, 0.1, 0.1);
        FlightStep step = new FlightStep();
        Vector3D last = b.w, before = b.w;
        double most = 0;
        for (int i = 0; i < 40; i++) {
            FlightStep.Impulse j = impulse(step, wing, b, DT);
            b.push(new FlightStep.Impulse(j.linear().scalarMultiply(1 / 0.6), j.angular().scalarMultiply(1 / 0.6)));
            b.move(DT);
            Vector3D w = b.own(b.w);
            if (i > 1) {
                most = Math.max(most, w.add(before).subtract(last.scalarMultiply(2)).getNorm() / 4);
            }
            before = last;
            last = w;
        }
        assertTrue(most < 0.1, "turns over from step to step by " + most);
    }

    /** Held at its spin and its sink by a joint (a rotor on a bearing), a light craft gets the lift its strips have. */
    @Test
    void aJointsHoldIsLearnedWhileItTurns() {
        List<Strip> bar = Strips.cut(0, List.of(TestWings.patch(TestWings.uniformStations(9, 36), y -> 1, y -> -0.4, y -> 0, y -> 0, 9)))
                .stream().map(s -> s.withSection(TestWings.PLAIN)).toList();
        LiftingSystem wing = TestWings.system(bar);
        Body b = new Body(1.1);
        FlightStep step = new FlightStep();
        double given = 0;
        for (int i = 0; i < 400; i++) {
            b.v = new Vector3D(0, 0, -2.5);
            b.w = new Vector3D(0, 0, 10);
            given = impulse(step, wing, b, DT).linear().getZ() / DT;
            b.turn(b.w, 10 * DT);
        }
        double lift = Arrays.stream(step.loads()).mapToDouble(l -> l.force().getZ()).sum();
        assertEquals(lift, given, 0.03 * lift);
    }

    @Test
    void theAirNeverAddsEnergy() {
        LiftingSystem wing = craft(0);
        Random r = new Random(1);
        int guarded = 0;
        for (int i = 0; i < 2000; i++) {
            Body b = new Body(i % 2 == 0 ? 4 : 60);
            b.turn(direction(r), 3 * r.nextDouble());
            b.v = direction(r).scalarMultiply(300 * r.nextDouble());
            b.w = direction(r).scalarMultiply(6 * r.nextDouble());
            double before = b.kinetic() + 0.5 * b.mass * GRAVITY.getNorm2Sq() * DT * DT;
            b.push(impulse(new FlightStep(), wing, b, DT));
            assertTrue(b.kinetic() <= before * (1 + 1e-9), () -> "gained " + (b.kinetic() / before - 1));
            guarded += b.kinetic() > before * (1 - 1e-9) ? 1 : 0;
        }
        assertTrue(guarded > 20, "the guard had nothing to do: " + guarded);
    }

    private static Vector3D direction(Random r) {
        return new Vector3D(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize();
    }

    // ---- what isn't a flight ---------------------------------------------------------------------------------------

    @Test
    void aNumberThatIsntOneIsNeverHandedOn() {
        LiftingSystem wing = craft(0);
        Body b = level(wing, 40, 20);
        FlightStep step = new FlightStep();
        impulse(step, wing, b, DT);
        Vector3D v = b.v;
        b.v = new Vector3D(Double.NaN, 0, 0);
        assertSame(FlightStep.Impulse.NONE, impulse(step, wing, b, DT));
        b.v = v.add(new Vector3D(0, 0, -3));
        FlightStep.Impulse after = impulse(step, wing, b, DT), fresh = impulse(new FlightStep(), wing, b, DT);
        assertArrayEquals(fresh.linear().toArray(), after.linear().toArray());
        assertArrayEquals(fresh.angular().toArray(), after.angular().toArray());
    }

    // ---- the trim angle --------------------------------------------------------------------------------------------

    private static double noseUp(LiftingSystem wing, double alpha, Vector3D centre) {
        Vector3D[] air = new Vector3D[wing.size()];
        Arrays.fill(air, new Vector3D(Math.cos(alpha), 0, Math.sin(alpha)));
        double[] rho = new double[wing.size()];
        Arrays.fill(rho, 1);
        Vector3D m = Vector3D.ZERO;
        for (LiftingSystem.StripLoad l : wing.loads(air, rho)) {
            m = m.add(l.point().subtract(centre).crossProduct(l.force())).add(l.moment());
        }
        return m.getY();
    }

    private static double trim(WingFigures f, Vector3D centre) {
        double lo = f.zeroLiftAngle() + 0.01, hi = f.stallAngle();
        return f.trimAngle(Glide.tabulate(f.polar(), lo, hi, 240), lo, hi, centre);
    }

    @Test
    void trimIsWhereTheMomentGoesFromNoseUpToNoseDown() {
        LiftingSystem wing = craft(Math.toRadians(-3));
        WingFigures f = new WingFigures(wing, TestWings.UP, 0);
        double at = trim(f, CENTRE);
        assertTrue(at > 0 && at < f.stallAngle(), "trims at " + Math.toDegrees(at));
        assertTrue(noseUp(wing, at - Math.toRadians(0.1), CENTRE) > 0);
        assertTrue(noseUp(wing, at + Math.toRadians(0.1), CENTRE) < 0);
        // weight behind the neutral point: the moment can only pass the other way, which is no steady glide
        Vector3D aft = CENTRE.add(new Vector3D(1.5, 0, 0));
        int passed = 0;
        for (int tail = -4; tail <= 16; tail += 2) {
            LiftingSystem unsteady = craft(Math.toRadians(tail));
            WingFigures u = new WingFigures(unsteady, TestWings.UP, 0);
            assertTrue(Double.isNaN(trim(u, aft)), "tail at " + tail);
            passed += noseUp(unsteady, u.zeroLiftAngle() + 0.01, aft) < 0 && noseUp(unsteady, u.stallAngle() - 0.05, aft) > 0 ? 1 : 0;
        }
        assertTrue(passed > 0, "no tail setting made the moment pass at all");
        // the tail holds the nose down at every angle that lifts
        assertTrue(Double.isNaN(trim(new WingFigures(craft(Math.toRadians(6)), TestWings.UP, 0), CENTRE)));
    }

    /** Trimmed just above no lift, below where the polar's table starts: a steep dive, but a steady one. */
    @Test
    void trimIsFoundCloseToNoLift() {
        double lo = Math.toRadians(-3), hi = Math.toRadians(6);
        for (int i = 0; i < 40; i++) { // the tail setting that trims a quarter of a degree above no lift
            double mid = 0.5 * (lo + hi);
            LiftingSystem wing = craft(mid);
            if (noseUp(wing, new WingFigures(wing, TestWings.UP, 0).zeroLiftAngle() + Math.toRadians(0.25), CENTRE) > 0) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        WingFigures f = new WingFigures(craft(lo), TestWings.UP, 0);
        assertEquals(0.25, Math.toDegrees(trim(f, CENTRE) - f.zeroLiftAngle()), 0.05);
    }
}
