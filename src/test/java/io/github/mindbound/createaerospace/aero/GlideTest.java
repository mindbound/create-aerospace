package io.github.mindbound.createaerospace.aero;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Glide figures against the closed forms of a parabolic polar, and the design doc's worked estimate. */
class GlideTest {

    // the design doc's example: S = 18 m^2, AR 8, mass 40, g = 11, CD0 0.025, e = 0.85, CLmax 1.3
    private static final double S = 18, AR = 8, MASS = 40, G = 11, CD0 = 0.025, E = 0.85, CL_MAX = 1.3;
    private static final double K = 1 / (Math.PI * E * AR);
    private static final double ALPHA_MAX = CL_MAX / (2 * Math.PI);

    // CL = 2 pi alpha up to CLmax; CD = CD0 + K CL^2
    private static final Glide.Polar PARABOLIC = alpha -> {
        double cl = 2 * Math.PI * alpha;
        return new double[] {cl, CD0 + K * cl * cl};
    };

    private static Glide.Conditions conditions(double rho, double mu) {
        return new Glide.Conditions(rho, S, MASS, G, mu, 0);
    }

    @Test
    void parabolicPolarWithoutUniversalDrag() {
        Glide.Result r = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(0.2, 0));
        double w = MASS * G;
        double ldMax = 1 / (2 * Math.sqrt(CD0 * K));
        double clBest = Math.sqrt(CD0 / K);
        assertEquals(ldMax, r.bestGlide().ratio(), 1e-6 * ldMax);
        assertEquals(clBest, r.bestGlide().lift(), 1e-3);
        // exact glide: L = W cos(gamma), so V = sqrt(2 W cos(gamma) / (rho S CL))
        double gamma = Math.atan(1 / ldMax);
        assertEquals(Math.sqrt(2 * w * Math.cos(gamma) / (0.2 * S * clBest)), r.bestGlide().speed(), 1e-3);
        assertEquals(Math.sqrt(2 * w / (0.2 * S * CL_MAX)), r.stallSpeed(), 1e-6);
        // minimum sink at CL = sqrt(3 CD0 / K) with lift = weight; the exact equilibrium moves it by under 1 %
        assertEquals(Math.sqrt(3 * CD0 / K), r.minSink().lift(), 0.01 * Math.sqrt(3 * CD0 / K));
    }

    @Test
    void theDesignDocsWorkedEstimate() {
        // the doc's table (rho 0.2): stall 13.7 m/s, best glide 14.6:1 at 18.3 m/s, drag there 30 (aerodynamic) and
        // 66 (Sable's universal drag 0.09/s); with universal drag 5.2:1 at about 13.8 m/s, at the stall (the doc took
        // lift = weight; in a 5:1 glide lift is weight cos(gamma), so the speed at CLmax comes out a little lower).
        Glide.Result clean = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(0.2, 0));
        assertEquals(13.7, clean.stallSpeed(), 0.05);
        assertEquals(14.6, clean.bestGlide().ratio(), 0.05);
        assertEquals(18.3, clean.bestGlide().speed(), 0.1);
        assertEquals(30, clean.bestGlide().aeroDrag(), 0.5);
        assertEquals(66, 0.09 * MASS * clean.bestGlide().speed(), 0.5);
        Glide.Result damped = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(0.2, 0.09));
        assertEquals(5.2, damped.bestGlide().ratio(), 0.1);
        assertEquals(13.59, damped.bestGlide().speed(), 0.02); // held to the stall: the optimum lies below it
        assertTrue(damped.bestGlide().lift() > 0.99 * CL_MAX);
        // the doc's other column, rho 0.1: stall 19.4, best glide 25.9 m/s, with universal drag 4.2:1 at 19.4 m/s
        Glide.Result thin = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(0.1, 0));
        assertEquals(19.4, thin.stallSpeed(), 0.05);
        assertEquals(25.9, thin.bestGlide().speed(), 0.1);
        Glide.Result thinDamped = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(0.1, 0.09));
        assertEquals(4.2, thinDamped.bestGlide().ratio(), 0.1);
        assertEquals(19.12, thinDamped.bestGlide().speed(), 0.02); // at the stall again
    }

    @Test
    void universalDragOnlyEverLowersTheGlide() {
        for (double rho : new double[] {0.05, 0.1, 0.2, 0.4}) {
            double clean = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(rho, 0)).bestGlide().ratio();
            double damped = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(rho, 0.09)).bestGlide().ratio();
            assertTrue(damped < clean);
        }
    }

    @Test
    void aTabulatedPolarGlidesAsTheDirectOne() {
        // a curved polar (the stall rounding off) through solve directly and through a 240-interval table
        Glide.Polar curved = alpha -> {
            double cl = 2 * Math.PI * alpha - 2 * alpha * alpha * alpha * 40;
            return new double[] {cl, CD0 + K * cl * cl + 0.5 * alpha * alpha * alpha * alpha};
        };
        double hi = 0.28;
        for (double mu : new double[] {0, 0.09}) {
            Glide.Result direct = Glide.solve(curved, 0, hi, conditions(0.2, mu));
            Glide.Result table = Glide.solve(Glide.tabulate(curved, 0, hi, 240), 0, hi, conditions(0.2, mu));
            assertEquals(direct.maxLift(), table.maxLift(), 1e-12);
            assertEquals(direct.stallSpeed(), table.stallSpeed(), 1e-12);
            assertEquals(direct.bestGlide().ratio(), table.bestGlide().ratio(), 1e-4 * direct.bestGlide().ratio());
            assertEquals(direct.bestGlide().speed(), table.bestGlide().speed(), 2e-3 * direct.bestGlide().speed());
            assertEquals(direct.minSink().sinkRate(), table.minSink().sinkRate(), 1e-4 * direct.minSink().sinkRate());
        }
        // the table holds copies (of a polar that reuses its array too) and hands out copies, inside and at the ends
        double[] shared = new double[2];
        Glide.Polar reusing = alpha -> {
            shared[0] = 2 * Math.PI * alpha;
            shared[1] = CD0;
            return shared;
        };
        Glide.Polar t = Glide.tabulate(reusing, 0, 0.2, 4);
        t.at(-1)[0] = 99;
        t.at(5)[0] = 99;
        t.at(0.13)[0] = 99;
        assertEquals(0, t.at(-1)[0], 1e-12);
        assertEquals(2 * Math.PI * 0.2, t.at(5)[0], 1e-12);
        assertEquals(2 * Math.PI * 0.1, t.at(0.1)[0], 1e-12);
        assertEquals(2 * Math.PI * 0.125, t.at(0.125)[0], 1e-12); // CL is linear here, so interpolation is exact
        Glide.Polar p = Glide.tabulate(PARABOLIC, 0, 0.2, 4);
        double[] mid = p.at(0.125), a = PARABOLIC.at(0.1), b = PARABOLIC.at(0.15);
        assertEquals(0.5 * (a[1] + b[1]), mid[1], 1e-12); // drag interpolated between the nodes
        assertEquals(0, t.at(-1)[0], 1e-12);
        assertEquals(2 * Math.PI * 0.2, t.at(5)[0], 1e-12);
        assertEquals(t.at(0)[0], t.at(Double.NaN)[0], 0);
    }

    @Test
    void noAirNoGlide() {
        Glide.Result r = Glide.solve(PARABOLIC, 0, ALPHA_MAX, conditions(0, 0.09));
        assertTrue(r.bestGlide() == null && r.minSink() == null && Double.isNaN(r.stallSpeed()));
        assertTrue(Glide.at(PARABOLIC, 0.1, conditions(0, 0.09)) == null);
        assertTrue(Glide.at(alpha -> new double[] {Double.NaN, 0.02}, 0.1, conditions(0.2, 0)) == null);
    }

    @Test
    void theEquilibriumHolds() {
        Glide.Conditions k = conditions(0.2, 0.09);
        for (double alpha = 0.02; alpha < ALPHA_MAX; alpha += 0.02) {
            Glide.Point p = Glide.at(PARABOLIC, alpha, k);
            double q = 0.5 * 0.2 * p.speed() * p.speed() * S;
            double lift = q * p.lift();
            double drag = q * p.drag() + 0.09 * MASS * p.speed();
            assertEquals(MASS * G, Math.hypot(lift, drag), 1e-6 * MASS * G);
            assertEquals(lift / drag, p.ratio(), 1e-9);
        }
    }

    @Test
    void aTableHoldsWhateverThePolarReturns() {
        Glide.Polar table = Glide.tabulate(a -> new double[] {a, 2 * a, 7 - 3 * a}, 0, 1, 4);
        double[] c = table.at(0.3);
        assertArrayEquals(new double[] {0.3, 0.6, 6.1}, c, 1e-12);
        c[0] = c[2] = 99; // the caller's to change
        assertArrayEquals(new double[] {0.3, 0.6, 6.1}, table.at(0.3), 1e-12);
        assertArrayEquals(new double[] {1, 2, 4}, table.at(2), 1e-12);
    }
}
