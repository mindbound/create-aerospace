package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/**
 * Wings for the tests, in the tests' frame: air flows along +x (the wake), up is +z, the span runs along y. A wing is
 * one patch with as many spanwise grid lines as asked for, so the strips can be spaced as a textbook case needs.
 */
final class TestWings {

    static final Vector3D WAKE = Vector3D.PLUS_I;
    static final Vector3D UP = Vector3D.PLUS_K;

    private TestWings() {}

    /** Thin-airfoil slope, some profile drag, a stall at 1.2. */
    static final Section PLAIN = new Section(2 * Math.PI, 0, 0, 1.2, -1.2, 0.01, 0.01, 0, 1.25, 0.12, 0);

    /** Section for textbook cases: thin-airfoil lift slope 2 pi, no camber, no profile drag, a given maximum lift. */
    static Section ideal(double clMax) {
        return new Section(2 * Math.PI, 0, 0, clMax, -clMax, 0, 0, 0, 1.25, 0.12, 0);
    }

    /** {@code n} strips, edges at -b/2 cos(pi j / n): fine at the tips. */
    static double[] cosineStations(double span, int n) {
        double[] y = new double[n + 1];
        for (int j = 0; j <= n; j++) {
            y[j] = -0.5 * span * Math.cos(Math.PI * j / n);
        }
        return y;
    }

    static double[] uniformStations(double span, int n) {
        double[] y = new double[n + 1];
        for (int j = 0; j <= n; j++) {
            y[j] = -0.5 * span + span * j / n;
        }
        return y;
    }

    /**
     * A flat wing (no camber, a small symmetric thickness so no cell is a hole) whose quarter-chord line is swept back
     * by {@code sweep} radians, with chord {@code chord(y)} at each station; the sections are then replaced by
     * {@code section}.
     */
    static List<Strip> flat(double[] stations, DoubleUnaryOperator chord, double sweep, Section section) {
        WingPatch p = patch(stations, chord, y -> Math.tan(sweep) * Math.abs(y), y -> 0, y -> 0, 9);
        List<Strip> strips = new ArrayList<>(Strips.cut(0, List.of(p)));
        strips.replaceAll(s -> s.withSection(section));
        return strips;
    }

    /**
     * One patch: at station y the quarter chord lies at x = quarter(y), z = height(y); the section is turned nose up
     * by twist(y) radians about its quarter chord; a symmetric 2 % thickness (closing at both edges) keeps every cell
     * solid.
     */
    static WingPatch patch(double[] stations, DoubleUnaryOperator chord, DoubleUnaryOperator quarter,
                           DoubleUnaryOperator height, DoubleUnaryOperator twist, int chordPoints) {
        int ns = stations.length;
        Vector3D[][] up = new Vector3D[chordPoints][ns];
        Vector3D[][] lo = new Vector3D[chordPoints][ns];
        for (int j = 0; j < ns; j++) {
            double y = stations[j];
            double c = Math.max(chord.applyAsDouble(y), 1e-4);
            double xq = quarter.applyAsDouble(y), zq = height.applyAsDouble(y), th = twist.applyAsDouble(y);
            for (int i = 0; i < chordPoints; i++) {
                double xi = i / (double) (chordPoints - 1);
                double half = 0.01 * c * Math.sin(Math.PI * xi) + 1e-5;
                up[i][j] = place(xq, y, zq, (xi - 0.25) * c, half, th);
                lo[i][j] = place(xq, y, zq, (xi - 0.25) * c, -half, th);
            }
        }
        return new WingPatch(0, 0, up, lo, UP, Vector3D.PLUS_J);
    }

    // A point d behind the quarter chord and h above the chord line, the section turned nose up by th.
    private static Vector3D place(double xq, double y, double zq, double d, double h, double th) {
        return new Vector3D(xq + d * Math.cos(th) + h * Math.sin(th), y, zq - d * Math.sin(th) + h * Math.cos(th));
    }

    static LiftingSystem system(List<Strip> strips) {
        return LiftingSystem.of(strips, WAKE);
    }

    static WingFigures figures(List<Strip> strips) {
        return new WingFigures(system(strips), UP, -1);
    }

    static DoubleUnaryOperator elliptic(double rootChord, double span) {
        return y -> rootChord * Math.sqrt(Math.max(0, 1 - 4 * y * y / (span * span)));
    }

    static DoubleUnaryOperator tapered(double rootChord, double taper, double span) {
        return y -> rootChord * (1 - (1 - taper) * 2 * Math.abs(y) / span);
    }
}
