package io.github.mindbound.createaerospace.aero;

/**
 * The empirical half of a section's model: what a shape as built gives for lift slope, maximum lift, profile drag and
 * moment, fitted to published section data at a Reynolds number of about 6 to 9 million. Drag is taken fully
 * turbulent (blocks are no smooth wind-tunnel models), maximum lift from smooth models; rough leading edges would
 * lower it by about a quarter (Ladson's 0012 with wraparound grit, 1.22 against 1.66: a balance choice left open). How
 * a coarse grid's leading and trailing edges change these numbers (the leading-edge roundness, the drag of blunt
 * edges, camber on sharp sections, the negative stall, the limits) is Aerospace's own estimate, built on the sources
 * at each and marked as estimates.
 */
final class SectionData {

    private SectionData() {}

    /**
     * Maximum lift of a symmetric section with a round nose against the leading-edge parameter dy (DATCOM's
     * y_upper(6 %) - y_upper(0.15 %), in % chord; 26 t/c for NACA 4-digit sections, DATCOM 2.2.1): NACA 0006 to 0021
     * from NACA Report 669, table III (variable-density tunnel, effective Re about 8e6: 0.91, 1.39, 1.66, 1.66, 1.53,
     * 1.48; Ladson, NASA TM-4074, measured 1.61 to 1.66 for the 0012 at 6e6), and DATCOM's 0.80 for leading-edge and
     * thin-airfoil stall below dy = 1.05 (USAF DATCOM 4.1.1.4, as in Scholz, Aircraft Design, fig. 8.6).
     */
    private static final double[] DY = {0, 1.05, 1.56, 2.34, 3.12, 3.90, 4.68, 5.46};
    private static final double[] BASE_LIFT = {0.80, 0.80, 0.91, 1.39, 1.66, 1.66, 1.53, 1.48};
    /** Past 21 % thickness the maximum lift keeps falling as from 18 to 21 %, to no less than this (estimate). */
    private static final double THICK_FLOOR = 1.0;
    /** dy per unit t/c for NACA 4- and 5-digit sections (DATCOM table 2.2.1-8). */
    private static final double DY_PER_THICKNESS = 26;
    /**
     * Round noses: camber raises the maximum lift by about this much per unit camber (NACA Report 669, table III: 2412,
     * 4412 and 23012 lie 0.06 to 0.08 above the 0012), up to {@link #ROUND_CAMBER_LIMIT}.
     */
    private static final double ROUND_CAMBER_LIFT = 2;
    private static final double ROUND_CAMBER_LIMIT = 0.12;
    /**
     * Sharp noses stall at the leading edge, so camber moves their whole working range with the ideal angle: the stall
     * comes base lift past the ideal lift coefficient (estimate), up to this much more than a flat plate's.
     */
    private static final double SHARP_CAMBER_LIMIT = 0.8;
    /**
     * Thin-airfoil theory holds for small camber; deeper camber (a panel bent into a U) is held to this zero-lift
     * angle, its moment and ideal lift scaled with it (estimate; NACA 4-digit sections reach about -4 degrees).
     */
    private static final double MAX_ZERO_LIFT = Math.toRadians(15);
    /** No stall below this lift, however sharp or cambered the section (estimate). */
    private static final double MIN_STALL_LIFT = 0.2;

    /**
     * Skin friction of both surfaces, 2 Cf: turbulent flat plate at Re 6e6 (Cf = 0.455 / (log10 Re)^2.58, Raymer and
     * DATCOM 4.1.5.1, 0.00326). With Mason's form factor 1 + 1.8 t/c + 50 (t/c)^4 (Applied Computational
     * Aerodynamics, FRICTION) a 12 % section gets 0.0080, Ladson's measured 0.0080 for the 0012 with fixed transition.
     */
    private static final double FRICTION = 2 * 0.00326;
    /**
     * The form factor is a wing's; for very thick or short pieces friction and form together are held to this much
     * per unit of thickness over chord, a bluff body's (estimate: a circular cylinder's 1.2 below the drag crisis).
     */
    private static final double BLUFF_DRAG = 1.2;
    /**
     * Hoerner's base drag of a blunt trailing edge: 0.135 h^(4/3) / cd^(1/3) (Grasso, AIAA 2014-0168, eq. 1, who found
     * it low for flatback sections; {@link #NOSE_DRAG} was set with it).
     */
    private static final double BASE_DRAG = 0.135;
    /**
     * Pressure drag of a blunt (flat-faced) leading edge per unit of its thickness over chord: Aerospace's estimate,
     * set so that a 5:1 rectangle comes to CD = 0.97 on its depth with the base drag above (measured 0.94 to 1.05,
     * Bruno, Salvetti and Ricciardelli, BARC overview, 2014). The split between nose and base is not calibrated.
     */
    private static final double NOSE_DRAG = 0.55;
    /** Profile drag growth with lift: Ladson's 0012 at 6e6 with grit gives 0.003 to 0.004 from cl 0.9 to 1.4. */
    private static final double DRAG_RISE = 0.0035;
    /**
     * Measured cm_ac are about 0.6 to 0.8 of thin-airfoil theory's (NACA Report 669: 2412 0.81, 4412 0.83 (its cm read
     * as -0.088 from the table's own consistency), 23012 0.62; Report 824 gives about three quarters for 6-series mean
     * lines).
     */
    private static final double MOMENT_SHARE = 0.8;
    /** The least-drag lift against the ideal lift coefficient of thin-airfoil theory (Report 669: 0.55 and 0.63). */
    private static final double OPTIMUM_SHARE = 0.6;

    static Section section(double[] x, double[] t, double tMax, double camber, double alpha0, double cm0, double clIdeal) {
        int n = x.length;
        if (Math.abs(alpha0) > MAX_ZERO_LIFT) {
            double hold = MAX_ZERO_LIFT / Math.abs(alpha0);
            alpha0 *= hold;
            cm0 *= hold;
            clIdeal *= hold;
        }
        // NACA Report 824, p. 31: the thin-airfoil slope, 0.110 per degree, for 6 to 10 % sections, falling with
        // thickness; Ladson's 0012 at 6e6 has 0.107 to 0.108, and Report 669's 21 % sections 6 % less than its 12 %
        double a0 = 2 * Math.PI * Math.max(0.8, 1 - 0.65 * Math.max(0, tMax - 0.09));
        double round = roundness(x, t, tMax);
        double base = baseLift(DY_PER_THICKNESS * tMax * round);
        double up = round * Math.min(ROUND_CAMBER_LIMIT, ROUND_CAMBER_LIFT * Math.max(0, camber))
                + (1 - round) * Math.min(SHARP_CAMBER_LIMIT, Math.max(0, clIdeal));
        double down = round * Math.min(ROUND_CAMBER_LIMIT, ROUND_CAMBER_LIFT * Math.max(0, -camber))
                + (1 - round) * Math.min(SHARP_CAMBER_LIMIT, Math.max(0, -clIdeal));
        // the other side of the camber stalls sooner by the lift the camber gives at zero angle (estimate; the notes
        // have no negative-stall data)
        double maxLift = Math.max(MIN_STALL_LIFT, base + up - a0 * Math.max(0, alpha0));
        double minLift = -Math.max(MIN_STALL_LIFT, base + down - a0 * Math.max(0, -alpha0));
        double friction = Math.min(FRICTION * (1 + 1.8 * tMax + 50 * Math.pow(tMax, 4)), FRICTION + BLUFF_DRAG * tMax);
        double tail = t[n - 1];
        double drag = friction + BASE_DRAG * Math.pow(tail, 4.0 / 3) / Math.cbrt(friction) + NOSE_DRAG * t[0];
        return new Section(a0, alpha0, MOMENT_SHARE * cm0, maxLift, minLift, drag, DRAG_RISE, OPTIMUM_SHARE * clIdeal,
                Section.normalForceAt90(0), tMax, camber);
    }

    /**
     * How round the nose is, 0 to 1 (Aerospace's estimate): none if the leading edge is as thick as the section (a
     * slab's flat face), and as sharp as the thickness rises more slowly from the nose than a NACA 00xx section's
     * does at the first grid point behind it. A round nose drawn on the grid gives 1; a wedge or a slab, about 0. On a
     * coarse grid a nose closed to a point over one cell also counts as round: the grid can't tell the two apart.
     */
    static double roundness(double[] x, double[] t, double tMax) {
        if (tMax <= 0 || x.length < 3) {
            return 0;
        }
        double blunt = Math.min(1, t[0] / tMax);
        double reference = nacaThicknessShare(x[1]);
        double rise = reference > 0 ? Math.min(1, t[1] / tMax / reference) : 1;
        return Math.max(0, (1 - blunt) * rise);
    }

    /** A NACA 00xx section's thickness at x over its largest thickness (at x = 0.3). */
    static double nacaThicknessShare(double x) {
        if (x >= 0.3) {
            return 1;
        }
        return naca(Math.max(0, x)) / naca(0.3);
    }

    private static double naca(double x) {
        return 0.2969 * Math.sqrt(x) - 0.1260 * x - 0.3516 * x * x + 0.2843 * x * x * x - 0.1015 * x * x * x * x;
    }

    static double baseLift(double dy) {
        int last = DY.length - 1;
        if (dy >= DY[last]) {
            double slope = (BASE_LIFT[last] - BASE_LIFT[last - 1]) / (DY[last] - DY[last - 1]);
            return Math.max(THICK_FLOOR, BASE_LIFT[last] + slope * (dy - DY[last]));
        }
        for (int k = 1; k <= last; k++) {
            if (dy <= DY[k]) {
                double s = (dy - DY[k - 1]) / (DY[k] - DY[k - 1]);
                return BASE_LIFT[k - 1] + s * (BASE_LIFT[k] - BASE_LIFT[k - 1]);
            }
        }
        return BASE_LIFT[last];
    }
}
