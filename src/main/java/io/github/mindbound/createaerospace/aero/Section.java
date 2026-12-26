package io.github.mindbound.createaerospace.aero;

/**
 * A wing section's aerodynamic model: lift, drag and quarter-chord pitching moment coefficients at any angle of
 * attack, all the way round. Attached flow is linear in the angle with a rounded cap at the maximum lift; past the
 * stall the curves blend into those of a flat plate (normal force {@code normalForce sin(alpha)}), which also covers
 * reversed flow, roughly (a real section flown backwards lifts more near 180 degrees: NACA 0012's cl is -0.85 at 170
 * degrees in Sheldahl and Klimas, SAND80-2114, this curve -0.2). Every curve is continuous with a continuous slope.
 * Angles are radians from the chord, positive with air coming from below (the lower surface).
 *
 * @param liftSlope     a0, per radian
 * @param zeroLiftAngle alpha at zero lift (negative for positive camber)
 * @param zeroLiftMoment cm about the quarter chord in attached flow (negative for positive camber: nose down)
 * @param maxLift       the largest lift coefficient of attached flow, reached at the positive stall (a flat plate's
 *                      lift past 45 degrees can exceed it on thin sections)
 * @param minLift       the most negative one, at the negative stall (a negative number)
 * @param minDrag       profile drag at {@code minDragLift}
 * @param dragRise      how profile drag grows with lift in attached flow: cd = minDrag + dragRise (cl - minDragLift)^2
 * @param minDragLift   the lift coefficient of least drag
 * @param normalForce   the flat-plate normal-force coefficient at 90 degrees
 * @param thickness     largest thickness over chord, as built
 * @param camber        largest camber-line height over chord, as built (signed)
 * @param tilt          how far a turned flap tilts the line from the leading to the trailing edge, nose up: a stalled section
 *                      works as a flat plate along that line
 */
public record Section(double liftSlope, double zeroLiftAngle, double zeroLiftMoment, double maxLift, double minLift,
                      double minDrag, double dragRise, double minDragLift, double normalForce, double thickness,
                      double camber, double tilt) {

    /** The share of the maximum lift over which the attached curve rounds into it, either side. */
    static final double ROUNDING = 0.1;
    /** How far past the peak (radians of angle) the curves take to become a flat plate's. */
    static final double STALL_BLEND = Math.toRadians(8);
    /** A flap works in proportion to its angle up to this one. */
    private static final double FLAP_LINEAR = Math.toRadians(15);

    /** A section with no flap turned. */
    public Section(double liftSlope, double zeroLiftAngle, double zeroLiftMoment, double maxLift, double minLift, double minDrag,
                   double dragRise, double minDragLift, double normalForce, double thickness, double camber) {
        this(liftSlope, zeroLiftAngle, zeroLiftMoment, maxLift, minLift, minDrag, dragRise, minDragLift, normalForce, thickness, camber, 0);
    }

    /**
     * The flat-plate normal force at 90 degrees for a wing of aspect ratio {@code ar}: Viterna and Corrigan's
     * CDmax = 1.11 + 0.018 AR, aspect ratio up to 50 (NASA CP-2230, 1982).
     */
    public static double normalForceAt90(double ar) {
        return 1.11 + 0.018 * Math.max(0, Math.min(50, ar));
    }

    /** For a wing's piece that runs through a body: it carries lift across, and rubs no air. */
    public Section withoutProfileDrag() {
        return new Section(liftSlope, zeroLiftAngle, zeroLiftMoment, maxLift, minLift, 0, 0, minDragLift, normalForce, thickness, camber, tilt);
    }

    public Section withNormalForce(double cd90) {
        return new Section(liftSlope, zeroLiftAngle, zeroLiftMoment, maxLift, minLift, minDrag, dragRise, minDragLift,
                cd90, thickness, camber, tilt);
    }

    /**
     * This section with a plain flap, the rear share {@code e} of its chord, turned by {@code delta} radians, trailing edge down
     * positive; {@code e} = 1 turns the section as a whole. The angle of zero lift and the moment are thin-airfoil theory's
     * (Glauert) cut to what NACA TN 796 measured on a sealed flap on a NACA 0009; the maximum lift is DATCOM's for plain flaps, its curves read
     * by eye; the drag is Young's as McCormick gives it. Past 15 degrees a flap gives less and less more: an estimate, near DATCOM's.
     */
    public Section flapped(double e, double delta) {
        if (delta == 0 || !(e > 0)) { // a hinge behind the section turns nothing of it
            return this;
        }
        double sin = Math.sin(delta), turned = Math.atan2(e * sin, 1 - e + e * Math.cos(delta));
        if (e >= 1) {
            return new Section(liftSlope, zeroLiftAngle - delta, zeroLiftMoment, maxLift, minLift, minDrag, dragRise, minDragLift,
                    normalForce, thickness, camber, tilt + turned);
        }
        double hinge = Math.acos(2 * e - 1), size = Math.abs(delta), degrees = Math.toDegrees(size);
        double works = Math.copySign(size / (1 + Math.max(0, size - FLAP_LINEAR) / Math.toRadians(25)), delta);
        double share = Math.pow(e, 0.12) * (1 - (hinge - Math.sin(hinge)) / Math.PI);
        double moment = 0.8 * -0.5 * Math.sin(hinge) * (1 - Math.cos(hinge));
        double lift = Math.copySign(0.9 * Math.min(1.1, Math.pow(4 * e, 0.47)) * 1.08 * (1 - Math.exp(-degrees / 25)), delta);
        return new Section(liftSlope, zeroLiftAngle - share * works, zeroLiftMoment + moment * works,
                Math.max(0.2, maxLift + lift), Math.min(-0.2, minLift + lift), minDrag + 1.7 * Math.pow(e, 1.38) * sin * sin,
                dragRise, minDragLift, normalForce, thickness, camber, tilt + turned);
    }

    /** Writes {cl, cd, cm} at {@code alpha} into {@code out}. */
    public void coefficients(double alpha, double[] out) {
        double geo = wrap(alpha + tilt);
        double a = wrap(alpha - zeroLiftAngle);
        double limit = a >= 0 ? maxLift : -minLift;
        double x = liftSlope * Math.abs(a) / limit;
        double attached = Math.copySign(limit * round(x), a);
        double peak = (1 + ROUNDING) * limit / liftSlope;
        double blend = smoothstep((Math.abs(a) - peak) / STALL_BLEND);
        double sin = Math.sin(geo), cos = Math.cos(geo);
        double plateLift = normalForce * sin * cos;
        double plateDrag = minDrag * cos * cos + normalForce * sin * sin; // broadside, the plate's normal force alone
        double plateMoment = -0.25 * normalForce * sin * (1 - cos); // centre of pressure 0.5 - 0.25 cos(alpha) of chord
        double rise = attached - minDragLift;
        out[0] = (1 - blend) * attached + blend * plateLift;
        out[1] = (1 - blend) * (minDrag + dragRise * rise * rise) + blend * plateDrag;
        out[2] = (1 - blend) * zeroLiftMoment + blend * plateMoment;
    }

    public double lift(double alpha) {
        double[] c = new double[3];
        coefficients(alpha, c);
        return c[0];
    }

    public double drag(double alpha) {
        double[] c = new double[3];
        coefficients(alpha, c);
        return c[1];
    }

    public double moment(double alpha) {
        double[] c = new double[3];
        coefficients(alpha, c);
        return c[2];
    }

    /** The angle of attack at which the lift reaches {@link #maxLift}. */
    public double stallAngle() {
        return zeroLiftAngle + (1 + ROUNDING) * maxLift / liftSlope;
    }

    // x for x <= 1 - h, 1 for x >= 1 + h, a parabola between that meets both with their slopes.
    static double round(double x) {
        double h = ROUNDING;
        if (x <= 1 - h) {
            return x;
        }
        if (x >= 1 + h) {
            return 1;
        }
        double d = x - (1 - h);
        return x - d * d / (4 * h);
    }

    static double smoothstep(double t) {
        if (t <= 0) {
            return 0;
        }
        if (t >= 1) {
            return 1;
        }
        return t * t * (3 - 2 * t);
    }

    static double wrap(double a) {
        a = Math.IEEEremainder(a, 2 * Math.PI);
        return a <= -Math.PI ? a + 2 * Math.PI : a;
    }

    /**
     * Thin-airfoil theory for a camber line given as points: {alpha at zero lift, cm about the quarter chord, ideal
     * lift coefficient}. The camber line is taken as straight between the points, so its slope is constant on each
     * piece and every integral is exact: with x = (1 - cos theta) / 2, alpha_L0 = (I0 - I1) / pi,
     * cm_c/4 = (I2 - I1) / 2 and cl_ideal = 2 I1, where In is the integral of dz/dx cos(n theta) d theta over 0..pi.
     *
     * @param x chordwise positions over chord, 0 at the leading edge to 1 at the trailing edge, not decreasing
     * @param z camber-line heights over chord
     */
    public static double[] thinAirfoil(double[] x, double[] z) {
        double i0 = 0, i1 = 0, i2 = 0;
        double prevX = clamp01(x[0]);
        double prevT = Math.acos(1 - 2 * prevX);
        for (int k = 1; k < x.length; k++) {
            double xk = Math.max(prevX, clamp01(x[k]));
            double tk = Math.acos(1 - 2 * xk);
            double dx = xk - prevX;
            if (dx > 1e-12) {
                double m = (z[k] - z[k - 1]) / dx;
                i0 += m * (tk - prevT);
                i1 += m * (Math.sin(tk) - Math.sin(prevT));
                i2 += m * (Math.sin(2 * tk) - Math.sin(2 * prevT)) / 2;
            }
            prevX = xk;
            prevT = tk;
        }
        return new double[] {(i0 - i1) / Math.PI, (i2 - i1) / 2, 2 * i1};
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /**
     * The section of a shape as built, from points along its chord.
     *
     * @param x chordwise positions over chord, 0 at the leading edge to 1 at the trailing edge
     * @param z camber-line heights over chord (the mean of the two surfaces)
     * @param t thickness over chord
     */
    public static Section fromShape(double[] x, double[] z, double[] t) {
        double[] thin = thinAirfoil(x, z);
        double tMax = 0, camber = 0;
        for (int k = 0; k < x.length; k++) {
            tMax = Math.max(tMax, t[k]);
            if (Math.abs(z[k]) > Math.abs(camber)) {
                camber = z[k];
            }
        }
        return SectionData.section(x, t, tMax, camber, thin[0], thin[1], thin[2]);
    }
}
