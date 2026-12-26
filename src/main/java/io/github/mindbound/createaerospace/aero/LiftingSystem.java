package io.github.mindbound.createaerospace.aero;

import org.hipparchus.exception.MathIllegalArgumentException;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.hipparchus.linear.LUDecomposition;
import org.hipparchus.linear.MatrixUtils;
import org.hipparchus.linear.RealMatrix;
import org.hipparchus.linear.SingularValueDecomposition;

import java.util.List;

/**
 * Every strip of a craft's wings in one lifting line, built once per shape change: a horseshoe vortex per strip, its
 * bound part on the quarter-chord line and its trailing legs running downstream along {@code wake}, with flow along
 * the zero-lift line enforced at each strip's control point (Weissinger's three-quarter-chord method, the control
 * point moved for the section's lift slope; see {@link Strip#controlPoint}). Wings, tails and fins solved together
 * feel one another's downwash.
 *
 * <p>The solve is linear: {@link #circulation} gives the attached-flow circulation for any local air velocities.
 * {@link #loads} is the per-step runtime: from the same matrix it takes each strip's induced velocity, then the
 * section's own non-linear curves (stall, post-stall, reversed flow) at the angle the strip really sees, so forces
 * stay finite and smooth at any attitude. Thread-safe once built; immutable.
 *
 * <p>A strip whose bound vortex runs nearly along the wake (a surface turned edge-on to the flight direction) has no
 * lifting line to speak of: it takes no part in the solve and works as a lone section.
 */
public final class LiftingSystem {

    /** The vortex core on one wing, as a share of its narrowest strip: small enough to leave a strip's own legs alone. */
    private static final double CORE_SHARE = 0.05;
    /**
     * Between wings, a core of about the inducing strip's width, so a tail's control point near a wing's trailing leg
     * feels the sheet, not the line (AVL's default between components is twice the width; Drela and Youngren).
     */
    private static final double CROSS_CORE_SHARE = 1.0;
    /** Bound vortices within about 14.5 degrees of the wake (this sine) take no part in the solve. */
    private static final double MIN_CROSS = 0.25;
    /** Singular values below this share of the largest are dropped if the matrix is singular (coincident strips). */
    private static final double SVD_CUT = 1e-9;

    private final Strip[] strips;
    private final Vector3D wake;
    private final boolean[] active;
    private final Vector3D[] zeroLiftNormals;
    private final double core;
    /** The inverse of the influence matrix: circulation = -inverse . (air . zero-lift normals). */
    private final double[][] inverse;
    /**
     * Induced velocity normal to each zero-lift line, per unit of each strip's "forcing" (air speed across its
     * zero-lift line): (I - R) with R = -diag(2 / (c a0)) A^-1, flattened row by row.
     */
    private final double[] induce;
    /**
     * Each strip's downwash for tilting its force (the induced drag), per unit circulation of each strip, along the
     * strip's normal: half the far wake's, from the trailing legs as 2D vortices in the Trefftz plane (square to the
     * wake), at the trace of the strip's bound vortex; flattened row by row. Summed over the strips it gives the
     * Trefftz plane's induced drag, also on swept wings, where the downwash at the bound vortex itself is
     * log-singular and its near-field sum fails (Munk's stagger theorem keeps the total).
     */
    private final double[] lineDownwash;

    private LiftingSystem(Strip[] strips, Vector3D wake) {
        this.strips = strips;
        this.wake = wake;
        int n = strips.length;
        active = new boolean[n];
        Vector3D[] controlPoints = new Vector3D[n];
        zeroLiftNormals = new Vector3D[n];
        double narrowest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            Vector3D bound = strips[i].bound();
            active[i] = bound.crossProduct(wake).getNorm() >= MIN_CROSS * bound.getNorm();
            controlPoints[i] = strips[i].controlPoint(this.wake);
            zeroLiftNormals[i] = strips[i].zeroLiftNormal();
            narrowest = Math.min(narrowest, strips[i].width());
        }
        core = n == 0 ? 0 : Math.max(1e-4, CORE_SHARE * narrowest);
        double[][] a = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (active[i] && active[j]) {
                    a[i][j] = Vortex.horseshoe(controlPoints[i], strips[j].boundStart(), strips[j].boundEnd(), wake,
                            coreBetween(i, j)).dotProduct(zeroLiftNormals[i]);
                } else {
                    a[i][j] = i == j ? 1 : 0; // a lone section: no circulation, no influence
                }
            }
        }
        inverse = n == 0 ? new double[0][0] : invert(a);
        induce = new double[n * n];
        lineDownwash = new double[n * n];
        for (int i = 0; i < n; i++) {
            if (!active[i]) {
                continue;
            }
            double scale = 2 / (strips[i].chord() * strips[i].section().liftSlope());
            Vector3D mid = flatten(strips[i].quarterChord());
            for (int j = 0; j < n; j++) {
                if (active[j]) {
                    induce[i * n + j] = (i == j ? 1 : 0) + scale * inverse[i][j];
                    lineDownwash[i * n + j] = 0.5 * trefftz(mid, j, coreBetween(i, j)).dotProduct(strips[i].normal());
                }
            }
        }
    }

    private LiftingSystem(LiftingSystem of, Section[] sections) {
        int n = of.strips.length;
        strips = new Strip[n];
        zeroLiftNormals = new Vector3D[n];
        for (int i = 0; i < n; i++) {
            strips[i] = sections[i] == null ? of.strips[i] : of.strips[i].withSection(sections[i]);
            zeroLiftNormals[i] = sections[i] == null ? of.zeroLiftNormals[i] : strips[i].zeroLiftNormal();
        }
        wake = of.wake;
        active = of.active;
        core = of.core;
        inverse = of.inverse;
        induce = of.induce;
        lineDownwash = of.lineDownwash;
    }

    /**
     * This system with other sections on some strips (null: as they are), for flaps that turn: they must keep their lift slope. What the
     * strips do to each other stays as built with the flaps at home, which costs 1 to 3 % of a flap's lift at 10 to 20 degrees.
     */
    public LiftingSystem with(Section[] sections) {
        return new LiftingSystem(this, sections);
    }

    // LU; if the matrix is singular (two strips in one place), the pseudo-inverse, which shares their circulation.
    private static double[][] invert(double[][] a) {
        RealMatrix m = MatrixUtils.createRealMatrix(a);
        try {
            return new LUDecomposition(m).getSolver().getInverse().getData();
        } catch (MathIllegalArgumentException singular) {
            SingularValueDecomposition svd = new SingularValueDecomposition(m);
            double[] sigma = svd.getSingularValues();
            double cut = SVD_CUT * sigma[0];
            double[][] u = svd.getU().getData(), v = svd.getV().getData();
            int n = a.length;
            double[][] out = new double[n][n];
            for (int k = 0; k < sigma.length; k++) {
                if (sigma[k] <= cut) {
                    continue;
                }
                for (int i = 0; i < n; i++) {
                    double vik = v[i][k] / sigma[k];
                    for (int j = 0; j < n; j++) {
                        out[i][j] += vik * u[j][k];
                    }
                }
            }
            return out;
        }
    }

    private double coreBetween(int i, int j) {
        return strips[i].wing() == strips[j].wing() ? core : Math.max(core, CROSS_CORE_SHARE * strips[j].width());
    }

    /** A point's trace in the Trefftz plane through the origin, square to the wake. */
    Vector3D flatten(Vector3D p) {
        return p.subtract(p.dotProduct(wake), wake);
    }

    /**
     * The far wake's velocity at a Trefftz-plane point {@code p}, per unit circulation of strip j: its trailing legs
     * as infinite 2D vortices, +circulation along the wake at boundEnd, - at boundStart.
     */
    Vector3D trefftz(Vector3D p, int j, double coreRadius) {
        if (!active[j]) {
            return Vector3D.ZERO;
        }
        return pointVortex(p, flatten(strips[j].boundEnd()), coreRadius)
                .subtract(pointVortex(p, flatten(strips[j].boundStart()), coreRadius));
    }

    /** {@link #trefftz(Vector3D, int, double)} as strip i sees strip j. */
    Vector3D trefftz(int i, int j) {
        return trefftz(flatten(strips[i].quarterChord()), j, coreBetween(i, j));
    }

    private Vector3D pointVortex(Vector3D p, Vector3D x, double coreRadius) {
        Vector3D r = p.subtract(x);
        return wake.crossProduct(r).scalarMultiply(1 / (2 * Math.PI * (r.getNorm2Sq() + coreRadius * coreRadius)));
    }

    /**
     * @param strips every lifting strip of the craft
     * @param wake   the direction air flows past the craft in its nominal flight, nose to tail; any length
     */
    public static LiftingSystem of(List<Strip> strips, Vector3D wake) {
        return new LiftingSystem(strips.toArray(Strip[]::new), wake.normalize());
    }

    public int size() {
        return strips.length;
    }

    public Strip strip(int i) {
        return strips[i];
    }

    /** False for a strip turned edge-on to the wake, which works as a lone section. */
    public boolean isActive(int i) {
        return active[i];
    }

    /** Unit, nose to tail. */
    public Vector3D wake() {
        return wake;
    }

    /** The velocity strip {@code j}'s horseshoe vortex induces at {@code p}, per unit circulation (its own wing's core). */
    public Vector3D influence(Vector3D p, int j) {
        return active[j] ? Vortex.horseshoe(p, strips[j].boundStart(), strips[j].boundEnd(), wake, core) : Vector3D.ZERO;
    }

    /**
     * The attached-flow (linear) circulation of every strip, m^2/s, for the air velocity at each strip (air
     * relative to the strip, m/s). Positive circulation lifts along the strip's normal.
     */
    public double[] circulation(Vector3D[] air) {
        int n = strips.length;
        double[] b = new double[n];
        for (int i = 0; i < n; i++) {
            b[i] = active[i] ? air[i].dotProduct(zeroLiftNormals[i]) : 0;
        }
        double[] gamma = new double[n];
        for (int i = 0; i < n; i++) {
            double s = 0;
            for (int j = 0; j < n; j++) {
                s += inverse[i][j] * b[j];
            }
            gamma[i] = -s;
        }
        return gamma;
    }

    /** What {@link #loads} gives for one strip. */
    public record StripLoad(Vector3D point, Vector3D force, Vector3D moment, double angleOfAttack, double lift) {}

    /**
     * The runtime: every strip's aerodynamic force and moment for the air velocity at each strip (air relative to
     * the strip, m/s: wind minus the strip's own velocity) and the air density there. Forces act at each strip's
     * quarter-chord point; moments are about it. Air that isn't finite counts as none, and so does a density that
     * isn't finite or is below zero.
     *
     * <p>The angle each section works at comes from two passes over the induced velocity. The first takes every strip
     * as attached and gives the angle it would then see; where its section has stalled at that angle, its share of the
     * downwash is scaled down to what its lift really is; the second pass gives the final angles. In attached flow
     * both passes give the linear lifting line exactly; past the stall a strip's downwash follows its lift, so a fully
     * stalled wing feels none. The section's lift then acts square to the air at its bound vortex, turned by the
     * downwash there from the circulation of the second pass: that tilt is the induced drag, which in attached flow is
     * the Trefftz plane's.
     */
    public StripLoad[] loads(Vector3D[] air, double[] density) {
        int n = strips.length;
        double[] uc = new double[n], un = new double[n], b = new double[n];
        double[] sin0 = new double[n], cos0 = new double[n];
        for (int i = 0; i < n; i++) {
            Strip s = strips[i];
            Vector3D v = air[i];
            if (!Double.isFinite(v.getX()) || !Double.isFinite(v.getY()) || !Double.isFinite(v.getZ())) {
                v = Vector3D.ZERO;
            }
            uc[i] = v.dotProduct(s.chordDir());
            un[i] = v.dotProduct(s.normal());
            double a0 = s.section().zeroLiftAngle();
            sin0[i] = Math.sin(a0);
            cos0[i] = Math.cos(a0);
            b[i] = active[i] ? un[i] * cos0[i] - uc[i] * sin0[i] : 0; // air across the zero-lift line
        }
        double[] w = multiply(induce, b);
        double[] scaled = new double[n];
        for (int i = 0; i < n; i++) {
            Section sec = strips[i].section();
            double alpha = Math.atan2(un[i] - w[i] * cos0[i], uc[i] + w[i] * sin0[i]);
            double attached = sec.liftSlope() * Math.sin(alpha - sec.zeroLiftAngle());
            double share = Math.abs(attached) < 1e-9 ? 1 : Math.max(0, Math.min(1, sec.lift(alpha) / attached));
            scaled[i] = share * b[i];
        }
        w = multiply(induce, scaled);
        double[][] coefficients = new double[n][3];
        double[] alphas = new double[n], gamma = new double[n];
        for (int i = 0; i < n; i++) {
            Strip s = strips[i];
            alphas[i] = Math.atan2(un[i] - w[i] * cos0[i], uc[i] + w[i] * sin0[i]);
            s.section().coefficients(alphas[i], coefficients[i]);
            // the circulation the second pass carries: (forcing - induced) = 2 gamma / (c a0)
            gamma[i] = 0.5 * s.chord() * s.section().liftSlope() * (scaled[i] - w[i]);
        }
        double[] upwash = multiply(lineDownwash, gamma);
        StripLoad[] out = new StripLoad[n];
        for (int i = 0; i < n; i++) {
            Strip s = strips[i];
            double[] c = coefficients[i];
            double rho = Double.isFinite(density[i]) ? Math.max(0, density[i]) : 0;
            double q = 0.5 * rho * (uc[i] * uc[i] + un[i] * un[i]) * s.area();
            double flow = Math.atan2(un[i] + upwash[i], uc[i]);
            double cf = Math.cos(flow), sf = Math.sin(flow);
            Vector3D liftDir = s.normal().scalarMultiply(cf).subtract(sf, s.chordDir());
            Vector3D dragDir = s.chordDir().scalarMultiply(cf).add(sf, s.normal());
            Vector3D force = liftDir.scalarMultiply(q * c[0]).add(q * c[1], dragDir);
            Vector3D moment = s.spanDir().scalarMultiply(q * s.chord() * c[2]);
            out[i] = new StripLoad(s.quarterChord(), force, moment, alphas[i], c[0]);
        }
        return out;
    }

    /**
     * How much of the lift its hardest working section can give a wing has in use: 1 where {@link WingFigures#stallAngle} is. Past that it goes on growing with the angle.
     *
     * @param loads what {@link #loads} gave
     * @param wing  the number of its strips
     */
    public double share(StripLoad[] loads, int wing) {
        double most = 0;
        for (int i = 0; i < loads.length; i++) {
            if (strips[i].wing() == wing) {
                Section s = strips[i].section();
                double lift = s.liftSlope() * Math.sin(loads[i].angleOfAttack() - s.zeroLiftAngle());
                most = Math.max(most, lift / (lift > 0 ? s.maxLift() : s.minLift()));
            }
        }
        return most;
    }

    private double[] multiply(double[] matrix, double[] v) {
        int n = strips.length;
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double s = 0;
            int row = i * n;
            for (int j = 0; j < n; j++) {
                s += matrix[row + j] * v[j];
            }
            out[i] = s;
        }
        return out;
    }
}
