package io.github.mindbound.createaerospace.aero;

import java.util.Arrays;
import java.util.List;

/**
 * A wing section's shape as a designer holds it, all over chord: the camber line's height and the thickness at six
 * chord stations, the leading-edge radius and the trailing-edge thickness. Between the stations both are monotone
 * cubic (PCHIP, Fritsch and Carlson, SIAM J. Numer. Anal. 17, 1980, with SciPy's end slopes), so a handle on the
 * outline moves only its own stretch (from two stations before it to two after) and nothing overshoots.
 *
 * <p>The camber line runs through (0, 0), the six stations and (1, 0). The thickness is Kulfan's class and shape form
 * (J. Aircraft 45(1), 2008, N1 = 0.5, N2 = 1): t(x) = sqrt(x) (1 - x) S(x) + x t_TE, with S monotone cubic through
 * 2 sqrt(2 r) at the nose (a round nose of radius r), the stations' values and the last station's again at the
 * trailing edge. S never goes below zero, so every shape is valid: the upper surface never below the lower, and some
 * thickness everywhere strictly inside the chord. The surfaces are the camber line plus and minus half the thickness,
 * measured square to the chord, as {@link Strips} reads a panel's.
 *
 * <p>Values are whole numbers of {@link #STEP}, and every limit is one too, so a section saved and read back, or
 * built on another side, is the same bit for bit. Evaluating takes only + - * / and square roots.
 */
public final class Airfoil {

    /** The chord stations in percent: NACA's 15 % (230 camber), 30 % (largest thickness), 40 % (4-digit camber). */
    private static final int[] PERCENT = {5, 15, 30, 40, 60, 80};
    public static final int STATIONS = PERCENT.length;
    private static final int UNIT = 65536;
    /** The step every value is held to: exact in binary. */
    public static final double STEP = 1.0 / UNIT;
    /** Limits, in steps: camber 15 %, thickness 0.5 to 40 %, nose radius and trailing edge 10 %. */
    static final int MAX_CAMBER = 9830, MIN_THICKNESS = 328, MAX_THICKNESS = 26214, MAX_NOSE = 6553, MAX_TAIL = 6553;
    /**
     * A nose radius or trailing edge dragged below this many steps (0.2 %) is taken as none: sharp, closed (one
     * already below it, as NACA 0006's and 0009's trailing edges, stays until dragged lower; one at none stays none).
     */
    static final int NONE = 131;

    private static final double[] X = new double[STATIONS + 2];

    static {
        for (int k = 0; k < STATIONS; k++) {
            X[k + 1] = PERCENT[k] / 100.0;
        }
        X[STATIONS + 1] = 1;
    }

    private final int[] camber, thickness;
    private final int nose, tail;
    private final double[] zy, zd, sy, sd;

    private Airfoil(int[] camber, int[] thickness, int nose, int tail) {
        this.camber = camber;
        this.thickness = thickness;
        this.nose = nose;
        this.tail = tail;
        if (!valid(camber, thickness, nose, tail)) {
            throw new IllegalArgumentException("not a valid section: " + this);
        }
        int n = X.length;
        zy = new double[n];
        sy = new double[n];
        sy[0] = 2 * Math.sqrt(2 * nose * STEP);
        for (int k = 0; k < STATIONS; k++) {
            double x = X[k + 1];
            zy[k + 1] = camber[k] * STEP;
            // from whole steps, so a thickness at its floor gives S exactly 0, never a little below
            long over = 100L * thickness[k] - (long) PERCENT[k] * tail;
            sy[k + 1] = over * (STEP / 100) / (Math.sqrt(x) * (1 - x));
        }
        sy[n - 1] = sy[n - 2];
        zd = slopes(zy);
        sd = slopes(sy);
    }

    /** Station k's place along the chord, over chord. */
    public static double station(int k) {
        return X[k + 1];
    }

    // ---- making one --------------------------------------------------------------------------------------------------

    /**
     * The section of these values (over chord), held to {@link #STEP}, or null if they don't make one: six camber and
     * six thickness values, |camber| at most 15 %, thickness 0.5 % to 40 % and at least the trailing edge's share
     * (x t_TE: the shape's class function needs it), nose radius and trailing edge 0 to 10 %.
     */
    public static Airfoil tryOf(double[] camber, double[] thickness, double nose, double tail) {
        if (camber == null || thickness == null || camber.length != STATIONS || thickness.length != STATIONS) {
            return null;
        }
        int[] z = new int[STATIONS], t = new int[STATIONS];
        for (int k = 0; k < STATIONS; k++) {
            if (!small(camber[k]) || !small(thickness[k])) {
                return null;
            }
            z[k] = steps(camber[k]);
            t[k] = steps(thickness[k]);
        }
        if (!small(nose) || !small(tail)) {
            return null;
        }
        int r = steps(nose), e = steps(tail);
        return valid(z, t, r, e) ? new Airfoil(z, t, r, e) : null;
    }

    /** {@link #tryOf}, throwing if the values don't make a section. */
    public static Airfoil of(double[] camber, double[] thickness, double nose, double tail) {
        Airfoil a = tryOf(camber, thickness, nose, tail);
        if (a == null) {
            throw new IllegalArgumentException("not a valid section");
        }
        return a;
    }

    /**
     * The section a share {@code w} (0 to 1) of the way from {@code a} to {@code b}, every value between theirs: always
     * valid, as every limit is a straight one (rounding a thickness under its floor is made up).
     */
    public static Airfoil blend(Airfoil a, Airfoil b, double w) {
        if (w <= 0 || a.equals(b)) {
            return a;
        }
        if (w >= 1) {
            return b;
        }
        int[] z = new int[STATIONS], t = new int[STATIONS];
        int e = (int) Math.floor(a.tail + w * (b.tail - a.tail));
        for (int k = 0; k < STATIONS; k++) {
            z[k] = (int) Math.round(a.camber[k] + w * (b.camber[k] - a.camber[k]));
            t[k] = (int) Math.max(minThickness(k, e), Math.round(a.thickness[k] + w * (b.thickness[k] - a.thickness[k])));
        }
        return new Airfoil(z, t, (int) Math.round(a.nose + w * (b.nose - a.nose)), e);
    }

    /** This section upside down. */
    public Airfoil inverted() {
        return new Airfoil(Arrays.stream(camber).map(z -> -z).toArray(), thickness, nose, tail);
    }

    private static boolean small(double v) {
        return Double.isFinite(v) && Math.abs(v) <= 1;
    }

    private static int steps(double v) {
        return (int) Math.round(v * UNIT);
    }

    private static boolean valid(int[] z, int[] t, int nose, int tail) {
        if (nose < 0 || nose > MAX_NOSE || tail < 0 || tail > MAX_TAIL) {
            return false;
        }
        for (int k = 0; k < STATIONS; k++) {
            if (Math.abs(z[k]) > MAX_CAMBER || t[k] < minThickness(k, tail) || t[k] > MAX_THICKNESS) {
                return false;
            }
        }
        return true;
    }

    /** Station k's thinnest, in steps, with this trailing edge: 0.5 %, and at least x t_TE. */
    private static int minThickness(int k, int tail) {
        return Math.max(MIN_THICKNESS, -Math.floorDiv(-PERCENT[k] * tail, 100));
    }

    /** The thickest trailing edge, in steps, these station thicknesses allow. */
    private static int maxTail(int[] t) {
        int max = MAX_TAIL;
        for (int k = 0; k < STATIONS; k++) {
            max = Math.min(max, Math.floorDiv(100 * t[k], PERCENT[k]));
        }
        return max;
    }

    // ---- the shape ---------------------------------------------------------------------------------------------------

    /** The camber line's height at x over chord. */
    public double camber(double x) {
        return pchip(zy, zd, clamp01(x));
    }

    /** The thickness at x over chord. */
    public double thickness(double x) {
        x = clamp01(x);
        return Math.sqrt(x) * (1 - x) * pchip(sy, sd, x) + x * (tail * STEP);
    }

    public double upper(double x) {
        return camber(x) + thickness(x) / 2;
    }

    public double lower(double x) {
        return camber(x) - thickness(x) / 2;
    }

    public double camberAt(int k) {
        return camber[k] * STEP;
    }

    public double thicknessAt(int k) {
        return thickness[k] * STEP;
    }

    public double[] camber() {
        double[] out = new double[STATIONS];
        for (int k = 0; k < STATIONS; k++) {
            out[k] = camberAt(k);
        }
        return out;
    }

    public double[] thickness() {
        double[] out = new double[STATIONS];
        for (int k = 0; k < STATIONS; k++) {
            out[k] = thicknessAt(k);
        }
        return out;
    }

    /** The leading-edge radius over chord; 0 for a sharp nose. */
    public double nose() {
        return nose * STEP;
    }

    /** The trailing-edge thickness over chord; 0 for a closed one. */
    public double tail() {
        return tail * STEP;
    }

    /** {largest thickness, where}, over chord (sampled at 401 points). */
    public double[] largestThickness() {
        double best = 0, at = 0;
        for (int i = 0; i <= 400; i++) {
            double x = i / 400.0, t = thickness(x);
            if (t > best) {
                best = t;
                at = x;
            }
        }
        return new double[] {best, at};
    }

    /** {largest camber (signed), where}, over chord: a monotone cubic's extremes are at its stations. */
    public double[] largestCamber() {
        int best = 0;
        for (int k = 1; k < STATIONS; k++) {
            if (Math.abs(camber[k]) > Math.abs(camber[best])) {
                best = k;
            }
        }
        return camber[best] == 0 ? new double[] {0, 0} : new double[] {camberAt(best), station(best)};
    }

    /** The section model of this shape sampled at {@code points} evenly spaced points, as a panel grid holds it. */
    public Section section(int points) {
        double[] x = new double[points], z = new double[points], t = new double[points];
        for (int k = 0; k < points; k++) {
            x[k] = k / (double) (points - 1);
            z[k] = camber(x[k]);
            t[k] = thickness(x[k]);
        }
        return Section.fromShape(x, z, t);
    }

    // ---- editing -----------------------------------------------------------------------------------------------------

    /** The handles on the outline: a station's upper surface, lower surface or camber point, the nose, the tail. */
    public enum Handle { UPPER, LOWER, CAMBER, NOSE, TAIL }

    /**
     * This section with a handle dragged {@code delta} (over chord, up positive), held to the limits; always valid.
     * A station's upper or lower handle moves its own surface there and leaves the other where it was (with
     * {@code symmetric}, both move apart or together and the camber stays); its camber handle moves the camber line
     * and keeps the thickness (with {@code symmetric}, it thickens about the camber line instead). The nose handle
     * sets the radius (below 0.2 %, sharp), the tail handle opens the trailing edge by twice the drag (below 0.2 %,
     * closed). With {@code snap}, the moved surface or camber point goes to whole 0.5 %, a thickness to whole percent,
     * the nose and tail to 0.1 %.
     *
     * @param k the station, 0 to 5, for the first three handles
     */
    public Airfoil moved(Handle h, int k, double delta, boolean symmetric, boolean snap) {
        int[] z = camber.clone(), t = thickness.clone();
        int r = nose, e = tail;
        switch (h) {
            case NOSE -> {
                double v = r * STEP + delta;
                r = clampSteps(snap ? Math.round(v * 1000) / 1000.0 : v, 0, MAX_NOSE);
                r = r < NONE && (nose == 0 || r < nose) ? 0 : r;
            }
            case TAIL -> {
                double v = e * STEP + 2 * delta;
                e = clampSteps(snap ? Math.round(v * 1000) / 1000.0 : v, 0, maxTail(t));
                e = e < NONE && (tail == 0 || e < tail) ? 0 : e;
            }
            default -> {
                // each unit of n moves (z, t) by (uz, ut) steps; the dragged quantity q = qz z + qt t follows the mouse
                int uz, ut;
                double qz, qt, gain, grid;
                if (symmetric) {
                    uz = 0;
                    ut = h == Handle.LOWER ? -2 : 2;
                    qz = 0;
                    qt = 1;
                    gain = ut;
                    grid = 0.01;
                } else {
                    uz = 1;
                    ut = h == Handle.UPPER ? 2 : h == Handle.LOWER ? -2 : 0;
                    qz = 1;
                    qt = ut / 4.0;
                    gain = 1;
                    grid = 0.005;
                }
                double q0 = (qz * z[k] + qt * t[k]) * STEP;
                double target = q0 + gain * delta;
                if (snap) {
                    target = Math.round(target / grid) * grid;
                }
                long n = Math.round((target - q0) * UNIT / (qz * uz + qt * ut));
                n = clampUnits(n, z[k], uz, -MAX_CAMBER, MAX_CAMBER);
                n = clampUnits(n, t[k], ut, minThickness(k, e), MAX_THICKNESS);
                z[k] += (int) (uz * n);
                t[k] += (int) (ut * n);
            }
        }
        return new Airfoil(z, t, r, e);
    }

    /** This section with a nose radius of {@code radius} over chord, held to 0 to 10 %. */
    public Airfoil withNose(double radius) {
        return new Airfoil(camber.clone(), thickness.clone(), clampSteps(radius, 0, MAX_NOSE), tail);
    }

    /**
     * This section with a round nose: a library section's own when it is one but for the nose, else NACA's radius for
     * its largest thickness (at least 0.2 %).
     */
    public Airfoil withRoundNose() {
        Airfoil sharp = withNose(0);
        for (Entry e : LIBRARY) {
            if (e.airfoil().withNose(0).equals(sharp)) {
                return e.airfoil();
            }
        }
        return withNose(Math.max(0.002, roundNose(largestThickness()[0])));
    }

    /** NACA's leading-edge radius for a 4-digit section this thick: 1.1019 t^2 (Abbott and von Doenhoff, 6.2). */
    public static double roundNose(double thickness) {
        return 1.1019 * thickness * thickness;
    }

    private static int clampSteps(double v, int min, int max) {
        long s = Math.round(v * UNIT);
        return (int) Math.max(min, Math.min(max, s));
    }

    // n held so that v + u n stays in [min, max]; v is inside already, so n = 0 always is
    private static long clampUnits(long n, int v, int u, int min, int max) {
        if (u == 0) {
            return n;
        }
        long hi = u > 0 ? Math.floorDiv(max - v, u) : Math.floorDiv(v - min, -u);
        long lo = u > 0 ? -Math.floorDiv(v - min, u) : -Math.floorDiv(max - v, -u);
        return Math.max(lo, Math.min(hi, n));
    }

    // ---- the NACA library --------------------------------------------------------------------------------------------

    /** A library section: its id (NACA's digits, or {@code reflex12}). */
    public record Entry(String id, Airfoil airfoil) {}

    /**
     * NACA 00xx, 24xx, 44xx and 230xx sections as Report 460 and 537 define them (thickness and mean line sampled at
     * the stations, nose radius 1.1019 t^2, the formulas' own open trailing edge of 0.021 t), and a reflexed 12 %
     * section with no pitching moment for craft without a tail.
     */
    public static final List<Entry> LIBRARY = List.of(
            entry("0006"), entry("0009"), entry("0012"), entry("0015"), entry("0018"), entry("0021"),
            entry("2412"), entry("2415"), entry("2418"), entry("4412"), entry("4415"), entry("4418"),
            entry("23012"), entry("23015"), entry("23018"), new Entry("reflex12", reflex()));

    private static Entry entry(String digits) {
        return new Entry(digits, naca(digits));
    }

    /** The library entry this section is, or null. */
    public static Entry entryOf(Airfoil a) {
        for (Entry e : LIBRARY) {
            if (e.airfoil().equals(a)) {
                return e;
            }
        }
        return null;
    }

    /**
     * A NACA 4-digit (mpxx) or 230xx section. Thickness: 10 t times Report 460's polynomial; camber: Report 460's
     * mean line (m at p) or Report 537's 230 line (r = 0.2025, k1 = 15.957: design lift 0.3, maximum camber at 15 %).
     */
    public static Airfoil naca(String digits) {
        double t, m = 0, p = 0;
        boolean five = digits.length() == 5;
        if (five && digits.startsWith("230")) {
            t = Integer.parseInt(digits.substring(3)) / 100.0;
        } else if (digits.length() == 4) {
            m = (digits.charAt(0) - '0') / 100.0;
            p = (digits.charAt(1) - '0') / 10.0;
            t = Integer.parseInt(digits.substring(2)) / 100.0;
        } else {
            throw new IllegalArgumentException("not a NACA 4-digit or 230xx section: " + digits);
        }
        double[] z = new double[STATIONS], th = new double[STATIONS];
        for (int k = 0; k < STATIONS; k++) {
            double x = station(k);
            th[k] = 10 * t * SectionData.naca(x);
            z[k] = five ? mean230(x) : m == 0 ? 0 : x < p ? m / (p * p) * (2 * p * x - x * x)
                    : m / ((1 - p) * (1 - p)) * (1 - 2 * p + 2 * p * x - x * x);
        }
        return of(z, th, roundNose(t), 0.021 * t);
    }

    static double mean230(double x) {
        double r = 0.2025, k1 = 15.957;
        return x < r ? k1 / 6 * (x * x * x - 3 * r * x * x + r * r * (3 - r) * x) : k1 * r * r * r / 6 * (1 - x);
    }

    // 2412's mean line with the 60 and 80 % stations lowered 1.13 % of chord: thin-airfoil theory's moment about the
    // quarter chord is zero there
    private static Airfoil reflex() {
        Airfoil base = naca("2412"), thick = naca("0012");
        double[] z = base.camber();
        z[4] -= 0.0113;
        z[5] -= 0.0113;
        return of(z, thick.thickness(), thick.nose(), thick.tail());
    }

    // ---- monotone cubics ---------------------------------------------------------------------------------------------

    // Slopes at the nodes X of the monotone cubic through y: Fritsch and Carlson's weighted harmonic mean inside,
    // SciPy's three-point ends (zero if of the wrong sign, at most three times the end interval's slope)
    private static double[] slopes(double[] y) {
        int n = X.length;
        double[] h = new double[n - 1], delta = new double[n - 1], d = new double[n];
        for (int k = 0; k < n - 1; k++) {
            h[k] = X[k + 1] - X[k];
            delta[k] = (y[k + 1] - y[k]) / h[k];
        }
        for (int k = 1; k < n - 1; k++) {
            if (delta[k - 1] == 0 || delta[k] == 0 || Math.signum(delta[k - 1]) != Math.signum(delta[k])) {
                d[k] = 0;
            } else {
                double w1 = 2 * h[k] + h[k - 1], w2 = h[k] + 2 * h[k - 1];
                d[k] = (w1 + w2) / (w1 / delta[k - 1] + w2 / delta[k]);
            }
        }
        d[0] = end(h[0], h[1], delta[0], delta[1]);
        d[n - 1] = end(h[n - 2], h[n - 3], delta[n - 2], delta[n - 3]);
        return d;
    }

    private static double end(double h0, double h1, double m0, double m1) {
        double d = ((2 * h0 + h1) * m0 - h0 * m1) / (h0 + h1);
        if (Math.signum(d) != Math.signum(m0)) {
            return 0;
        }
        if (Math.signum(m0) != Math.signum(m1) && Math.abs(d) > 3 * Math.abs(m0)) {
            return 3 * m0;
        }
        return d;
    }

    private static double pchip(double[] y, double[] d, double x) {
        int i = 0;
        while (i < X.length - 2 && x >= X[i + 1]) {
            i++;
        }
        double h = X[i + 1] - X[i], s = (x - X[i]) / h, s2 = s * s, s3 = s2 * s;
        return y[i] * (2 * s3 - 3 * s2 + 1) + h * d[i] * (s3 - 2 * s2 + s) + y[i + 1] * (3 * s2 - 2 * s3)
                + h * d[i + 1] * (s3 - s2);
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    // ---- values ------------------------------------------------------------------------------------------------------

    @Override
    public boolean equals(Object o) {
        return o instanceof Airfoil a && nose == a.nose && tail == a.tail && Arrays.equals(camber, a.camber)
                && Arrays.equals(thickness, a.thickness);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * Arrays.hashCode(camber) + Arrays.hashCode(thickness)) + nose) + tail;
    }

    @Override
    public String toString() {
        return "Airfoil[camber " + Arrays.toString(camber()) + ", thickness " + Arrays.toString(thickness()) + ", nose "
                + nose() + ", tail " + tail() + "]";
    }
}
