package io.github.mindbound.createaerospace.aero;

import org.hipparchus.exception.MathRuntimeException;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.hipparchus.linear.Array2DRowRealMatrix;
import org.hipparchus.linear.ArrayRealVector;
import org.hipparchus.linear.LUDecomposition;

import java.util.Arrays;

/**
 * One craft's wings over one physics step: the impulse that changes its motion as the air would over the step, not as
 * the air at the step's start would if it held. The wings damp a craft so hard that the plain force times the step
 * throws a light one about (in roll first, from about 30 m/s), so the change of motion is solved for together with the
 * damping it meets. The drag of all that isn't wing goes along with it. What everything else but its weight does to the craft (thrust, joints) is learned over its last
 * steps; a very light craft on a joint takes a second or so for that at speed.
 */
public final class FlightStep {

    /** The share of the strips' lift slope the damping takes: the whole of it overstates what a wing in its own downwash feels. */
    private static final double DAMPING = 0.7;
    /** How much of a new reading of the other forces is taken in each step. */
    private static final double LEARN = 0.2;

    /** What to add to the craft: kpg m/s, and about its centre of mass kpg m^2/s; craft axes. */
    public record Impulse(Vector3D linear, Vector3D angular) {
        public static final Impulse NONE = new Impulse(Vector3D.ZERO, Vector3D.ZERO);
    }

    // world axes: the velocity and spin before the last step, and what the wings added
    private Vector3D lastV, lastW, addedV = Vector3D.ZERO, addedW = Vector3D.ZERO;
    private Vector3D[] lastAxes;
    // what the rest but the weight adds in a step; craft axes, as a joint's hold on a rotor turns with it
    private Vector3D otherV, otherW;
    private LiftingSystem.StripLoad[] loads = {};
    // the push on all that isn't wing, and where from the centre of mass
    private Vector3D drag = Vector3D.ZERO, arm = Vector3D.ZERO;
    private Vector3D way = Vector3D.ZERO;

    /** The craft's velocity through the air the last loads were worked out at, craft axes. */
    public Vector3D way() {
        return way;
    }

    /** The strips' loads of the last step, in the lifting system's order; empty if there was none. */
    public LiftingSystem.StripLoad[] loads() {
        return loads;
    }

    /** The drag of all that isn't wing in the last step, craft axes. */
    public Vector3D drag() {
        return drag;
    }

    /** The last loads just as they are, on a craft that something holds so that it doesn't give way to them. */
    public Impulse unyielding(Vector3D centre, double dt) {
        Vector3D[] sum = sum(centre);
        return new Impulse(sum[0].scalarMultiply(dt), sum[1].scalarMultiply(dt));
    }

    // the loads' force, and their moment about the centre of mass
    private Vector3D[] sum(Vector3D centre) {
        Vector3D force = drag, moment = arm.crossProduct(drag);
        for (LiftingSystem.StripLoad l : loads) {
            force = force.add(l.force());
            moment = moment.add(l.point().subtract(centre).crossProduct(l.force())).add(l.moment());
        }
        return new Vector3D[] {force, moment};
    }

    /** Forgets the last step: the wings did nothing for a while (at rest, no air, no wing). */
    public void reset() {
        lastV = null;
        loads = new LiftingSystem.StripLoad[0];
        drag = Vector3D.ZERO;
    }

    /**
     * @param body    all that isn't wing, in the lifting system's frame
     * @param axes    the craft's x, y and z axes in the world
     * @param centre  its centre of mass in the lifting system's frame
     * @param inertia about the centre of mass, craft axes
     * @param v       the velocity of its centre of mass, world axes; {@code w} its spin
     * @param wind    how the air itself moves at each strip, world axes, m/s; null: it doesn't
     * @param gravity world axes, m/s^2
     * @param late    the share of the step by which the integrator's own velocity runs ahead of the one it moves the craft with
     */
    public Impulse step(LiftingSystem wing, BodyDrag body, double density, Vector3D[] axes, Vector3D centre, double mass, double[][] inertia,
                        Vector3D v, Vector3D w, Vector3D[] wind, Vector3D gravity, double dt, double late) {
        if (lastV == null) {
            otherV = Vector3D.ZERO;
            otherW = Vector3D.ZERO;
        } else {
            otherV = otherV.scalarMultiply(1 - LEARN).add(LEARN, toCraft(lastAxes, v.subtract(lastV).subtract(addedV).subtract(dt, gravity)));
            otherW = otherW.scalarMultiply(1 - LEARN).add(LEARN, toCraft(lastAxes, w.subtract(lastW).subtract(addedW)));
        }
        // from here on as seen by someone who drifts with the air: a steady wind carries a craft along and changes nothing else
        Vector3D drift = mean(wing, wind);
        Vector3D v0 = toCraft(axes, v.subtract(drift)), spin = toCraft(axes, w), g = toCraft(axes, gravity), u = v0.subtract(late * dt, g);
        way = u;
        int n = wing.size();
        Vector3D[] air = new Vector3D[n], gust = new Vector3D[n];
        double[] rho = new double[n];
        Arrays.fill(rho, density);
        double[][] a = new double[6][6], d = new double[6][6];
        for (int i = 0; i < n; i++) {
            Strip s = wing.strip(i);
            Vector3D r = s.quarterChord().subtract(centre);
            gust[i] = wind == null ? Vector3D.ZERO : toCraft(axes, wind[i].subtract(drift));
            air[i] = gust[i].subtract(u).subtract(spin.crossProduct(r));
            double k = DAMPING * 0.5 * density * air[i].getNorm() * s.area() * s.section().liftSlope();
            damp(d, k, s.normal(), r);
        }
        loads = wing.loads(air, rho);
        // the body's drag grows with the square of the speed: along its way it damps twice as hard as across it
        arm = body.arm(centre, wing.wake());
        Vector3D past = u.add(spin.crossProduct(arm)).negate();
        double hold = 0.5 * density * body.area() * past.getNorm();
        drag = past.scalarMultiply(hold);
        if (hold > 0) {
            for (Vector3D along : new Vector3D[] {Vector3D.PLUS_I, Vector3D.PLUS_J, Vector3D.PLUS_K, past.normalize()}) {
                damp(d, hold, along, arm);
            }
        }
        double given = 0; // what the air's own motion about its mean can add to the craft's energy
        for (int i = 0; i < n; i++) {
            given += Math.max(0, 2 * dt * loads[i].force().dotProduct(gust[i]));
        }
        // (M + dt D) x = dt (F - D e): e is what the rest adds meanwhile, and the turning of the craft under its velocity
        Vector3D[] sum = sum(centre);
        double[] f = six(sum[0], sum[1]), rhs = new double[6];
        double[] e = six(otherV.add(dt, g.add(u.crossProduct(spin))), otherW);
        for (int p = 0; p < 6; p++) {
            double met = 0;
            for (int q = 0; q < 6; q++) {
                met += d[p][q] * e[q];
                a[p][q] = dt * d[p][q];
            }
            rhs[p] = dt * (f[p] - met);
        }
        for (int p = 0; p < 3; p++) {
            a[p][p] += mass;
            for (int q = 0; q < 3; q++) {
                a[3 + p][3 + q] += inertia[p][q];
            }
        }
        double[] x;
        try {
            x = new LUDecomposition(new Array2DRowRealMatrix(a, false)).getSolver().solve(new ArrayRealVector(rhs, false)).toArray();
        } catch (MathRuntimeException singular) {
            reset();
            return Impulse.NONE;
        }
        Vector3D dv = new Vector3D(x[0], x[1], x[2]), dw = new Vector3D(x[3], x[4], x[5]);
        // air that moves as one takes energy from a craft, never gives it any (what gravity gives in a step aside)
        Vector3D v1 = v0.add(dv), w1 = spin.add(dw);
        double before = mass * (v0.getNorm2Sq() + g.getNorm2Sq() * dt * dt) + spin.dotProduct(times(inertia, spin)) + given;
        double after = mass * v1.getNorm2Sq() + w1.dotProduct(times(inertia, w1));
        if (after > before) {
            double k = Math.sqrt(before / after);
            dv = v1.scalarMultiply(k).subtract(v0);
            dw = w1.scalarMultiply(k).subtract(spin);
        }
        Impulse out = new Impulse(dv.scalarMultiply(mass), times(inertia, dw));
        if (!Double.isFinite(out.linear().getNorm()) || !Double.isFinite(out.angular().getNorm())) {
            reset(); // never hand the physics a number that isn't one
            return Impulse.NONE;
        }
        lastV = v;
        lastW = w;
        lastAxes = axes;
        addedV = toWorld(axes, dv);
        addedW = toWorld(axes, dw);
        return out;
    }

    // a force along n at r from the centre of mass, k for each m/s of its place's motion along n
    private static void damp(double[][] d, double k, Vector3D n, Vector3D r) {
        double[] b = six(n, r.crossProduct(n));
        for (int p = 0; p < 6; p++) {
            for (int q = 0; q < 6; q++) {
                d[p][q] += k * b[p] * b[q];
            }
        }
    }

    /** The wind over the wings as a whole; world axes. */
    public static Vector3D mean(LiftingSystem wing, Vector3D[] wind) {
        Vector3D sum = Vector3D.ZERO;
        double area = 0;
        for (int i = 0; wind != null && i < wind.length; i++) {
            sum = sum.add(wing.strip(i).area(), wind[i]);
            area += wing.strip(i).area();
        }
        return area > 0 ? sum.scalarMultiply(1 / area) : Vector3D.ZERO;
    }

    private static double[] six(Vector3D a, Vector3D b) {
        return new double[] {a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ()};
    }

    private static Vector3D toCraft(Vector3D[] axes, Vector3D a) {
        return new Vector3D(a.dotProduct(axes[0]), a.dotProduct(axes[1]), a.dotProduct(axes[2]));
    }

    private static Vector3D toWorld(Vector3D[] axes, Vector3D a) {
        return new Vector3D(a.getX(), axes[0], a.getY(), axes[1], a.getZ(), axes[2]);
    }

    private static Vector3D times(double[][] m, Vector3D a) {
        double[] x = a.toArray();
        return new Vector3D(m[0][0] * x[0] + m[0][1] * x[1] + m[0][2] * x[2], m[1][0] * x[0] + m[1][1] * x[1] + m[1][2] * x[2],
                m[2][0] * x[0] + m[2][1] * x[1] + m[2][2] * x[2]);
    }
}
