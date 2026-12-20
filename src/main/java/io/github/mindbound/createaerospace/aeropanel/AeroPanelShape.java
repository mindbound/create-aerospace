package io.github.mindbound.createaerospace.aeropanel;

import java.util.Arrays;

/**
 * An aero panel's shape: a 9 x 9 grid of points (8 x 8 cells, a step of 1/8 block) over the panel's cell, each
 * with an upper and a lower height in blocks along the panel's FACING, 0 being the cell's bottom face and 1 its top
 * face. Point (i, j) has index {@code i + 9 j}; i runs along the frame's u axis and j along its v axis
 * ({@link AeroPanelFrame}). Immutable.
 *
 * <p>Heights are kept as signed 16-bit fixed point, value / 8192 blocks, within -0.5 to 1.5, with lower at or below
 * upper; anything outside is clamped when a shape is made, so every shape in the game is valid.
 */
public final class AeroPanelShape {

    public static final int GRID = 9;
    public static final int CELLS = GRID - 1;
    public static final int POINTS = GRID * GRID;
    /** Fixed-point steps per block. */
    public static final int SCALE = 8192;
    public static final double MIN_HEIGHT = -0.5;
    public static final double MAX_HEIGHT = 1.5;
    private static final int MIN_RAW = (int) (MIN_HEIGHT * SCALE);
    private static final int MAX_RAW = (int) (MAX_HEIGHT * SCALE);

    /** A 2-pixel plate across the middle of the cell, 7/16 to 9/16: the shape when no other is known. */
    public static final AeroPanelShape DEFAULT = of((i, j) -> 9 / 16.0, (i, j) -> 7 / 16.0);

    private final short[] upper;
    private final short[] lower;
    private final int hash;

    private AeroPanelShape(short[] upper, short[] lower) {
        this.upper = new short[POINTS];
        this.lower = new short[POINTS];
        for (int k = 0; k < POINTS; k++) {
            int u = clamp(upper[k]);
            this.upper[k] = (short) u;
            this.lower[k] = (short) Math.min(clamp(lower[k]), u);
        }
        this.hash = 31 * Arrays.hashCode(this.upper) + Arrays.hashCode(this.lower);
    }

    /** A height in blocks at grid point (i, j). */
    @FunctionalInterface
    public interface HeightField {
        double at(int i, int j);
    }

    /** Where grid point (i, j) goes, as an index of the new grid. */
    @FunctionalInterface
    public interface PointMapping {
        int targetIndex(int i, int j);
    }

    /** A shape sampled from two height fields, rounded to the fixed-point step and clamped. */
    public static AeroPanelShape of(HeightField upper, HeightField lower) {
        short[] up = new short[POINTS];
        short[] lo = new short[POINTS];
        for (int j = 0; j < GRID; j++) {
            for (int i = 0; i < GRID; i++) {
                up[index(i, j)] = toRaw(upper.at(i, j));
                lo[index(i, j)] = toRaw(lower.at(i, j));
            }
        }
        return new AeroPanelShape(up, lo);
    }

    /** A shape from raw fixed-point values (81 each, in index order), clamped as every shape is. */
    public static AeroPanelShape fromRaw(short[] upper, short[] lower) {
        if (upper.length != POINTS || lower.length != POINTS) {
            throw new IllegalArgumentException("an aero panel shape needs " + POINTS + " points per surface");
        }
        return new AeroPanelShape(upper, lower);
    }

    public static int index(int i, int j) {
        return i + GRID * j;
    }

    public double upper(int i, int j) {
        return upper[index(i, j)] / (double) SCALE;
    }

    public double lower(int i, int j) {
        return lower[index(i, j)] / (double) SCALE;
    }

    public short[] rawUpper() {
        return upper.clone();
    }

    public short[] rawLower() {
        return lower.clone();
    }

    /** True if the cell with corner (ci, cj) has no thickness at any of its four corners, so it draws nothing. */
    public boolean isCellEmpty(int ci, int cj) {
        for (int dj = 0; dj <= 1; dj++) {
            for (int di = 0; di <= 1; di++) {
                int k = index(ci + di, cj + dj);
                if (upper[k] != lower[k]) {
                    return false;
                }
            }
        }
        return true;
    }

    /** True if every height lies within the cell (0 to 1), false if the shape reaches into a neighbouring cell. */
    public boolean isInsideCell() {
        for (int k = 0; k < POINTS; k++) {
            if (upper[k] > SCALE || lower[k] < 0) {
                return false;
            }
        }
        return true;
    }

    /** The same heights moved to new grid points; the mapping must be one to one. */
    public AeroPanelShape mapPoints(PointMapping mapping) {
        short[] up = new short[POINTS];
        short[] lo = new short[POINTS];
        boolean[] filled = new boolean[POINTS];
        for (int j = 0; j < GRID; j++) {
            for (int i = 0; i < GRID; i++) {
                int target = mapping.targetIndex(i, j);
                if (filled[target]) {
                    throw new IllegalArgumentException("two grid points map to index " + target);
                }
                filled[target] = true;
                up[target] = upper[index(i, j)];
                lo[target] = lower[index(i, j)];
            }
        }
        return new AeroPanelShape(up, lo);
    }

    private static short toRaw(double height) {
        return (short) clamp(Math.round(height * SCALE));
    }

    private static int clamp(long raw) {
        return (int) Math.max(MIN_RAW, Math.min(MAX_RAW, raw));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AeroPanelShape other && Arrays.equals(upper, other.upper) && Arrays.equals(lower, other.lower);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return "AeroPanelShape[" + Integer.toHexString(hash) + "]";
    }
}
