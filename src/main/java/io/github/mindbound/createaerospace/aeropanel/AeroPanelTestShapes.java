package io.github.mindbound.createaerospace.aeropanel;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fixed shapes for the aero panel spike (a dev tool, set with {@code /aerospace panel shape}): chord along u
 * (grid index i, leading edge at i = 0), span along v (index j). Heights are in blocks along FACING.
 */
public final class AeroPanelTestShapes {

    private AeroPanelTestShapes() {}

    public static final AeroPanelShape FLAT = AeroPanelShape.DEFAULT;

    /**
     * A cambered, twisted wing section: a NACA 4-digit camber line 0.12 block high peaking at 40 % chord, a
     * 0.10-block thickness closing to 0 at the trailing edge (and at the leading-edge point), and -5 to +5 degrees of
     * twist across the span, as a height change about the quarter-chord (positive raises the leading edge).
     */
    public static final AeroPanelShape CAMBER_TWIST = AeroPanelShape.of(
            (i, j) -> camberTwist(i, j, +1), (i, j) -> camberTwist(i, j, -1));

    /** A stress shape: a bumpy, tilting surface whose thickness runs out before the trailing edge (empty cells). */
    public static final AeroPanelShape WAVE = AeroPanelShape.of((i, j) -> wave(i, j, +1), (i, j) -> wave(i, j, -1));

    /** Heights out to the limits, -0.5 and 1.5: geometry outside the cell, to check culling, lighting and Sodium. */
    public static final AeroPanelShape TALL = AeroPanelShape.of(
            (i, j) -> 0.75 + 0.75 * tent(chord(i)),
            (i, j) -> 0.25 - 0.75 * tent(chord(j)));

    /** By the names the dev command uses, in this order. */
    public static final Map<String, AeroPanelShape> BY_NAME;

    static {
        Map<String, AeroPanelShape> shapes = new LinkedHashMap<>();
        shapes.put("flat", FLAT);
        shapes.put("camber_twist", CAMBER_TWIST);
        shapes.put("wave", WAVE);
        shapes.put("tall", TALL);
        BY_NAME = Collections.unmodifiableMap(shapes);
    }

    private static double chord(int index) {
        return index / (double) AeroPanelShape.CELLS;
    }

    private static double camberTwist(int i, int j, int side) {
        double x = chord(i);
        double span = chord(j);
        double m = 0.12;
        double p = 0.4;
        double camber = x < p
                ? m / (p * p) * (2 * p * x - x * x)
                : m / ((1 - p) * (1 - p)) * ((1 - 2 * p) + 2 * p * x - x * x);
        double t = 0.10;
        double halfThickness = 5 * t * (0.2969 * Math.sqrt(x) - 0.1260 * x - 0.3516 * x * x
                + 0.2843 * x * x * x - 0.1036 * x * x * x * x);
        double twist = Math.toRadians(-5 + 10 * span);
        double twistLift = -(x - 0.25) * Math.tan(twist);
        return 0.42 + camber + twistLift + side * halfThickness;
    }

    private static double wave(int i, int j, int side) {
        double x = chord(i);
        double span = chord(j);
        double middle = 0.5 + 0.3 * Math.sin(2 * Math.PI * x) * Math.cos(2 * Math.PI * span);
        double thickness = Math.max(0, 0.16 * (0.75 - x));
        return middle + side * thickness / 2;
    }

    private static double tent(double t) {
        return 1 - Math.abs(2 * t - 1);
    }
}
