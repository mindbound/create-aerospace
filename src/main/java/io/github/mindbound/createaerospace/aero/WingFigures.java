package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;

/**
 * A craft's wing figures for the design diagram, from its lifting system: reference geometry, the linear lift
 * (lift slope, zero-lift angle, span efficiency, each strip's loading), the stall by the critical-section method
 * (where the first strip reaches its section's maximum lift: the textbook estimate, a little below the peak the
 * runtime flies, as the sections round off past it), the neutral point and static margin, and the lift and drag
 * polar as the runtime flies it ({@link #polar}), for {@link Glide}.
 *
 * <p>Axes: forward is against the system's wake, up is the given direction made square to it, and angles of attack
 * turn the air about the pitch axis (forward x up, to the right): positive means air coming from below. Coefficients
 * are the whole system's forces over the reference area: the reference wing's strips projected onto the plane square
 * to up, so fins add nothing. Or, for one surface of a craft (a tailplane, a canard), its own forces alone over its
 * own area, in the flow the rest of the system makes (a tail in the wing's downwash lifts less).
 */
public final class WingFigures {

    private final LiftingSystem system;
    private final Vector3D forward, up, pitch, left;
    private final boolean[] reference;
    private final double area, span, meanAerodynamicChord;
    private final double liftAtZero, liftSlope;
    private final double[] stripLiftAtZero, stripLiftSlope;
    private final double spanEfficiency;
    private final double stallAngle, maxLift;
    private final int stallStrip;
    private final double stallAcross;

    /**
     * @param referenceWing the wing number whose strips give the reference area, span and chord, and whose stall
     *                      sets the maximum lift; -1 for all strips
     */
    public WingFigures(LiftingSystem system, Vector3D up, int referenceWing) {
        this(system, up, s -> referenceWing < 0 || s.wing() == referenceWing, false);
    }

    /**
     * @param references the strips that give the reference area, span and chord, and whose stall sets the maximum lift
     * @param alone      true: the lift, zero-lift angle and span efficiency are those strips' own (their forces in the
     *                   whole system's flow; the span efficiency of their loading), not the whole system's
     */
    public WingFigures(LiftingSystem system, Vector3D up, java.util.function.Predicate<Strip> references, boolean alone) {
        this.system = system;
        this.forward = system.wake().negate();
        this.up = up.subtract(up.dotProduct(forward), forward).normalize();
        this.pitch = forward.crossProduct(this.up);
        this.left = this.up.crossProduct(forward);
        int n = system.size();
        reference = new boolean[n];
        double s = 0, cs = 0;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            Strip st = system.strip(i);
            reference[i] = references.test(st);
            if (!reference[i]) {
                continue;
            }
            double projected = st.area() * Math.abs(st.normal().dotProduct(this.up));
            s += projected;
            cs += st.chord() * projected;
            if (Math.abs(st.normal().dotProduct(this.up)) > 0.1) {
                for (Vector3D p : new Vector3D[] {st.boundStart(), st.boundEnd()}) {
                    min = Math.min(min, p.dotProduct(left));
                    max = Math.max(max, p.dotProduct(left));
                }
            }
        }
        area = s;
        span = max > min ? max - min : 0;
        meanAerodynamicChord = s > 0 ? cs / s : 0;

        double[] g0 = system.circulation(uniform(system.wake()));
        double[] g1 = system.circulation(uniform(this.up));
        stripLiftAtZero = new double[n];
        stripLiftSlope = new double[n];
        double l0 = 0, l1 = 0;
        for (int i = 0; i < n; i++) {
            Strip st = system.strip(i);
            double k = st.bound().crossProduct(system.wake()).getNorm() * 2 / st.area();
            stripLiftAtZero[i] = k * g0[i];
            stripLiftSlope[i] = k * g1[i];
            if (alone && !reference[i]) {
                continue;
            }
            double perUnit = system.wake().crossProduct(st.bound()).dotProduct(this.up);
            l0 += g0[i] * perUnit;
            l1 += g1[i] * perUnit;
        }
        liftAtZero = area > 0 ? 2 * l0 / area : 0;
        liftSlope = area > 0 ? 2 * l1 / area : 0;
        double induced = area > 0 ? inducedDrag(g1, alone ? reference : null) / (0.5 * area) : 0;
        spanEfficiency = induced > 0 ? liftSlope * liftSlope / (Math.PI * aspectRatio() * induced) : Double.NaN;

        // critical section: strip i reaches its maximum where cl0 cos(a) + cl1 sin(a) = clMax; a strip facing down
        // (its lift falling as the angle rises) reaches its negative stall instead
        double first = Double.POSITIVE_INFINITY;
        int which = -1;
        for (int i = 0; i < n; i++) {
            if (!reference[i] || Math.abs(stripLiftSlope[i]) <= 1e-6) {
                continue;
            }
            double sign = facing(i);
            double r = Math.hypot(stripLiftAtZero[i], stripLiftSlope[i]);
            double limit = stripLimit(i);
            if (limit >= r) {
                continue;
            }
            double a = Math.asin(limit / r) - Math.atan2(sign * stripLiftAtZero[i], sign * stripLiftSlope[i]);
            if (a < first) {
                first = a;
                which = i;
            }
        }
        stallAngle = which < 0 ? Double.NaN : first;
        maxLift = which < 0 ? Double.NaN : liftAtZero * Math.cos(first) + liftSlope * Math.sin(first);
        stallStrip = which;
        if (which >= 0 && span > 0) {
            double mid = 0.5 * (min + max);
            double y = system.strip(which).quarterChord().dotProduct(left);
            stallAcross = Math.clamp(2 * (y - mid) / span, -1, 1);
        } else {
            stallAcross = Double.NaN;
        }
    }

    private Vector3D[] uniform(Vector3D air) {
        Vector3D[] v = new Vector3D[system.size()];
        java.util.Arrays.fill(v, air);
        return v;
    }

    // Induced drag (rho = 1, unit speed) in the Trefftz plane: the trailing legs as 2D point vortices, their velocity
    // taken at each bound vortex's trace; D = rho/2 sum Gamma_i (w_i x l_i) . wake. With {@code only}, the drag of
    // those strips' own wake on themselves: the span efficiency of their loading (the rest of the system's downwash
    // drags on them too, but that is the craft's, not the surface's).
    private double inducedDrag(double[] gamma, boolean[] only) {
        int n = system.size();
        double d = 0;
        for (int i = 0; i < n; i++) {
            if (only != null && !only[i]) {
                continue;
            }
            Strip st = system.strip(i);
            Vector3D w = Vector3D.ZERO;
            for (int j = 0; j < n; j++) {
                if (only == null || only[j]) {
                    w = w.add(gamma[j], system.trefftz(i, j));
                }
            }
            Vector3D l = system.flatten(st.boundEnd()).subtract(system.flatten(st.boundStart()));
            d += 0.5 * gamma[i] * w.crossProduct(l).dotProduct(system.wake());
        }
        return d;
    }

    public LiftingSystem system() {
        return system;
    }

    public double area() {
        return area;
    }

    public double span() {
        return span;
    }

    public double aspectRatio() {
        return area > 0 ? span * span / area : 0;
    }

    public double meanAerodynamicChord() {
        return meanAerodynamicChord;
    }

    /** CL per radian, at zero angle of attack. */
    public double liftSlope() {
        return liftSlope;
    }

    public double liftAtZero() {
        return liftAtZero;
    }

    /** Radians. */
    public double zeroLiftAngle() {
        return Math.atan2(-liftAtZero, liftSlope);
    }

    /** The lifting line's CL at an angle of attack (attached flow, no stall). */
    public double linearLift(double alpha) {
        return liftAtZero * Math.cos(alpha) + liftSlope * Math.sin(alpha);
    }

    /** Strip i's section lift coefficient in the lifting line at an angle of attack (attached flow). */
    public double stripLift(int i, double alpha) {
        return stripLiftAtZero[i] * Math.cos(alpha) + stripLiftSlope[i] * Math.sin(alpha);
    }

    // 1 for a strip whose lift grows with the angle of attack, -1 for one facing down
    private double facing(int i) {
        return stripLiftSlope[i] < 0 ? -1 : 1;
    }

    /** Whether strip i is one of the reference wing's. */
    public boolean isReference(int i) {
        return reference[i];
    }

    /** Strip i's lift coefficient toward {@link #stripLimit}: {@link #stripLift}, turned over for a strip facing down. */
    public double stripLoading(int i, double alpha) {
        return facing(i) * stripLift(i, alpha);
    }

    /** The section lift coefficient strip i stalls at as the angle of attack rises. */
    public double stripLimit(int i) {
        Section sec = system.strip(i).section();
        return facing(i) > 0 ? sec.maxLift() : -sec.minLift();
    }

    /** Oswald's span efficiency of the loading that grows with angle of attack: CDi = CL^2 / (pi e AR). */
    public double spanEfficiency() {
        return spanEfficiency;
    }

    /** Radians: where the first reference strip reaches its section's maximum lift, or NaN if none does. */
    public double stallAngle() {
        return stallAngle;
    }

    /** CL at {@link #stallAngle}. */
    public double maxLift() {
        return maxLift;
    }

    /** The strip that stalls first, or -1. */
    public int stallStrip() {
        return stallStrip;
    }

    /** Where the stall starts: 0 at the middle of the reference span, 1 at a tip. */
    public double stallStation() {
        return Math.abs(stallAcross);
    }

    /** The same place with its side: -1 at the right tip (a fin's lower end), 1 at the left one (its upper end). */
    public double stallAcross() {
        return stallAcross;
    }

    /**
     * The neutral point, on the line through the centre of mass along forward, and the static margin: how far the
     * centre of mass lies ahead of it, in mean aerodynamic chords (positive is stable in pitch).
     */
    public record Stability(Vector3D neutralPoint, double staticMargin) {}

    /**
     * The neutral point and static margin at angle of attack {@code alpha}, as the runtime flies it: from how its
     * pitching moment about the centre of mass and its lift change with the angle (lift, drag and its change with the
     * angle, and the sections' moments all count; above or below the wing, drag and the turning lift move the
     * neutral point). It depends on the angle, so take it where the craft flies, e.g. at its best glide.
     */
    public Stability stability(Vector3D centreOfMass, double alpha) {
        double h = Math.toRadians(0.25);
        double[] above = pitchAndLift(centreOfMass, alpha + h), below = pitchAndLift(centreOfMass, alpha - h);
        double ahead = (above[0] - below[0]) / (above[1] - below[1]); // the neutral point lies this far ahead
        return new Stability(centreOfMass.add(ahead, forward), meanAerodynamicChord > 0 ? -ahead / meanAerodynamicChord : Double.NaN);
    }

    /**
     * The dihedral effect: how much rolling moment (coefficient over area and span, right wing down positive) about
     * {@code centre} the reference wing's own strips give per degree of sideslip (air from the right positive), at angle
     * of attack {@code alpha}, in the whole system's flow. Negative rolls the wing away from the sideslip: stable.
     */
    public double rollPerSideslip(Vector3D centre, double alpha) {
        return perSideslip(centre, alpha, forward, false);
    }

    /**
     * The weathercock effect: how much yawing moment (coefficient over area and span, nose right positive) about
     * {@code centre} the whole system gives per degree of sideslip (air from the right positive), at angle of attack
     * {@code alpha}. Positive turns the nose into the sideslip: stable.
     */
    public double yawPerSideslip(Vector3D centre, double alpha) {
        return perSideslip(centre, alpha, up.negate(), true);
    }

    // the moment coefficient about an axis, of the reference wing's strips or of all
    private double perSideslip(Vector3D centre, double alpha, Vector3D axis, boolean all) {
        double h = Math.toRadians(0.5), moment = 0;
        for (int side = -1; side <= 1; side += 2) {
            LiftingSystem.StripLoad[] loads = loads(air(alpha).scalarMultiply(Math.cos(h)).add(side * Math.sin(h), left));
            for (int i = 0; i < loads.length; i++) {
                if (all || reference[i]) {
                    LiftingSystem.StripLoad l = loads[i];
                    moment += side * l.point().subtract(centre).crossProduct(l.force()).add(l.moment()).dotProduct(axis);
                }
            }
        }
        return area > 0 && span > 0 ? moment / (0.5 * area * span) : Double.NaN; // the two sides are one degree apart
    }

    // {nose-up moment about the point, lift} at unit speed and density
    private double[] pitchAndLift(Vector3D about, double alpha) {
        Vector3D f = Vector3D.ZERO, m = Vector3D.ZERO;
        for (LiftingSystem.StripLoad load : loads(alpha)) {
            f = f.add(load.force());
            m = m.add(load.point().subtract(about).crossProduct(load.force())).add(load.moment());
        }
        return new double[] {m.dotProduct(pitch), f.dotProduct(liftDir(alpha))};
    }

    /**
     * What a change to the wing does to a craft that flies straight and turns freely about its centre of mass, once it has settled.
     *
     * @param nose how much further it flies nose up, radians; NaN where the wing doesn't hold its nose (unstable in pitch)
     * @param roll how fast it rolls, right wing down positive, radians for every metre flown
     * @param slip how far it flies with its nose to the left of its way, radians; NaN, as the roll, where it doesn't settle
     */
    public record Response(double nose, double roll, double slip) {}

    /**
     * The response of {@code still} (this wing, its flaps as may be) to {@code turned}, one of them turned a little further, at angle of attack {@code alpha}: linear, so of a small
     * change. The roll and the sideslip settle together, each giving moments about both axes (a rolling wing yaws its nose, a yawed one
     * with dihedral rolls).
     */
    public Response response(LiftingSystem still, LiftingSystem turned, Vector3D centre, double alpha) {
        double h = Math.toRadians(0.5), spin = 0.02 / Math.max(span, 1); // its tips' way: a hundredth of the craft's
        Vector3D air = air(alpha), change = moment(turned, air, 0, centre).subtract(moment(still, air, 0, centre));
        Vector3D nose = moment(still, air(alpha + h), 0, centre).subtract(moment(still, air(alpha - h), 0, centre)).scalarMultiply(0.5 / h);
        Vector3D slip = moment(still, air.scalarMultiply(Math.cos(h)).add(Math.sin(h), left), 0, centre)
                .subtract(moment(still, air.scalarMultiply(Math.cos(h)).add(-Math.sin(h), left), 0, centre)).scalarMultiply(0.5 / h);
        Vector3D roll = moment(still, air, spin, centre).subtract(moment(still, air, -spin, centre)).scalarMultiply(0.5 / spin);
        Vector3D right = up.negate(); // about it the nose goes right
        double lp = roll.dotProduct(forward), lb = slip.dotProduct(forward), np = roll.dotProduct(right), nb = slip.dotProduct(right);
        double ld = change.dotProduct(forward), nd = change.dotProduct(right), det = lp * nb - lb * np;
        boolean settles = lp < 0 && nb > 0 && det < 0;
        return new Response(nose.dotProduct(pitch) < 0 ? -change.dotProduct(pitch) / nose.dotProduct(pitch) : Double.NaN,
                settles ? (lb * nd - nb * ld) / det : Double.NaN, settles ? (np * ld - lp * nd) / det : Double.NaN);
    }

    // The whole system's moment about a point in even air of unit density, the craft rolling right wing down {@code spin} radians a second.
    private Vector3D moment(LiftingSystem system, Vector3D air, double spin, Vector3D centre) {
        Vector3D[] at = uniform(air);
        double[] rho = new double[at.length];
        java.util.Arrays.fill(rho, 1.0);
        for (int i = 0; i < at.length; i++) {
            at[i] = at[i].subtract(forward.scalarMultiply(spin).crossProduct(system.strip(i).quarterChord().subtract(centre)));
        }
        Vector3D m = Vector3D.ZERO;
        for (LiftingSystem.StripLoad l : system.loads(at, rho)) {
            m = m.add(l.point().subtract(centre).crossProduct(l.force())).add(l.moment());
        }
        return m;
    }

    /** Air at unit speed from angle of attack alpha. */
    public Vector3D air(double alpha) {
        return system.wake().scalarMultiply(Math.cos(alpha)).add(Math.sin(alpha), up);
    }

    private Vector3D liftDir(double alpha) {
        return up.scalarMultiply(Math.cos(alpha)).subtract(Math.sin(alpha), system.wake());
    }

    private LiftingSystem.StripLoad[] loads(double alpha) {
        return loads(air(alpha));
    }

    private LiftingSystem.StripLoad[] loads(Vector3D air) {
        double[] rho = new double[system.size()];
        java.util.Arrays.fill(rho, 1.0);
        return system.loads(uniform(air), rho);
    }

    /**
     * {CL, CD, nose-up moment about the frame's origin over the area} as the runtime flies it: every strip's loads at unit
     * speed and density, summed (zeros with no area).
     */
    public double[] runtimeCoefficients(double alpha) {
        if (area <= 0) {
            return new double[3];
        }
        Vector3D f = Vector3D.ZERO, m = Vector3D.ZERO;
        for (LiftingSystem.StripLoad load : loads(alpha)) {
            f = f.add(load.force());
            m = m.add(load.point().crossProduct(load.force())).add(load.moment());
        }
        return new double[] {f.dotProduct(liftDir(alpha)) / (0.5 * area), f.dotProduct(air(alpha)) / (0.5 * area), m.dotProduct(pitch) / (0.5 * area)};
    }

    /** The runtime's polar, for {@link Glide}. */
    public Glide.Polar polar() {
        return this::runtimeCoefficients;
    }

    /**
     * The angle of attack a craft settles at by itself: the lowest from no lift up to {@code hi} where its moment about the
     * centre of mass passes from nose up to nose down as the angle rises, by {@code polar} ({@link #polar}, tabulated over
     * {@code lo..hi}), and the drag of {@code body}. NaN if there is none: it noses over, or up into the stall.
     */
    public double trimAngle(Glide.Polar polar, double lo, double hi, Vector3D centreOfMass, BodyDrag body) {
        int samples = 240;
        // plain level panels trim below the table's start, close to no lift at all
        double last = zeroLiftAngle(), before = noseUp(runtimeCoefficients(last), last, centreOfMass, body);
        for (int s = 0; s <= samples; s++) {
            double alpha = lo + (hi - lo) * s / samples, moment = noseUp(polar.at(alpha), alpha, centreOfMass, body);
            if (before > 0 && moment <= 0) {
                return alpha - (alpha - last) * moment / (moment - before);
            }
            last = alpha;
            before = moment;
        }
        return Double.NaN;
    }

    // a runtime polar's moment, about another point than the origin, and that of the body's drag
    private double noseUp(double[] c, double alpha, Vector3D about, BodyDrag body) {
        return c[2] - about.crossProduct(liftDir(alpha).scalarMultiply(c[0]).add(c[1], air(alpha))).dotProduct(pitch)
                + body.arm(about, system.wake()).crossProduct(air(alpha)).dotProduct(pitch) * body.area() / area;
    }
}
