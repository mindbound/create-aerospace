package io.github.mindbound.createaerospace.aero;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Thin-airfoil theory on sampled camber lines against its closed forms. */
class ThinAirfoilTest {

    /** NACA 4-digit mean line: maximum camber m at p of the chord. */
    static double naca4(double m, double p, double x) {
        return x < p ? m / (p * p) * (2 * p * x - x * x) : m / ((1 - p) * (1 - p)) * (1 - 2 * p + 2 * p * x - x * x);
    }

    static double[][] sample(java.util.function.DoubleUnaryOperator z, int n, boolean cosine) {
        double[] x = new double[n], zz = new double[n];
        for (int k = 0; k < n; k++) {
            double s = k / (double) (n - 1);
            x[k] = cosine ? 0.5 * (1 - Math.cos(Math.PI * s)) : s;
            zz[k] = z.applyAsDouble(x[k]);
        }
        return new double[][] {x, zz};
    }

    @Test
    void flatPlateHasNoZeroLiftAngleOrMoment() {
        double[] r = Section.thinAirfoil(new double[] {0, 0.5, 1}, new double[] {0, 0, 0});
        assertEquals(0, r[0], 1e-15);
        assertEquals(0, r[1], 1e-15);
        assertEquals(0, r[2], 1e-15);
    }

    @Test
    void parabolicArc() {
        // z = 4 h x (1 - x): alpha_L0 = -2h, cm_c/4 = -pi h, cl_ideal = 4 pi h (dz/dx = 4h cos(theta); A1 = 4h, A2 = 0)
        double h = 0.04;
        double[][] s = sample(x -> 4 * h * x * (1 - x), 2001, true);
        double[] r = Section.thinAirfoil(s[0], s[1]);
        assertEquals(-2 * h, r[0], 1e-5);
        assertEquals(-Math.PI * h, r[1], 1e-5);
        assertEquals(4 * Math.PI * h, r[2], 1e-4);
    }

    @Test
    void theResultsAreLinearInCamber() {
        double[][] a = sample(x -> 4 * 0.02 * x * (1 - x), 801, true);
        double[][] b = sample(x -> 4 * 0.04 * x * (1 - x), 801, true);
        double[] ra = Section.thinAirfoil(a[0], a[1]);
        double[] rb = Section.thinAirfoil(b[0], b[1]);
        assertEquals(2 * ra[0], rb[0], 1e-12);
        assertEquals(2 * ra[1], rb[1], 1e-12);
    }

    @Test
    void naca2412MeanLine() {
        // closed form: alpha_L0 = -2.077 deg, cm_c/4 = -0.053 (Anderson, Fundamentals of Aerodynamics, example 4.6, as
        // quoted; the research notes get -2.0772 deg and -0.0531 by quadrature)
        double[][] s = sample(x -> naca4(0.02, 0.4, x), 4001, true);
        double[] r = Section.thinAirfoil(s[0], s[1]);
        assertEquals(-2.077, Math.toDegrees(r[0]), 0.005);
        assertEquals(-0.053, r[1], 0.0005);
    }

    @Test
    void aPanelGridIsCloseEnough() {
        // a two-block chord sampled at the panel grid's 17 even points: within 3 % of the closed form
        double[][] fine = sample(x -> naca4(0.04, 0.4, x), 4001, true);
        double[][] grid = sample(x -> naca4(0.04, 0.4, x), 17, false);
        double[] rf = Section.thinAirfoil(fine[0], fine[1]);
        double[] rg = Section.thinAirfoil(grid[0], grid[1]);
        assertEquals(rf[0], rg[0], 0.03 * Math.abs(rf[0]));
        assertEquals(rf[1], rg[1], 0.03 * Math.abs(rf[1]));
    }
}
