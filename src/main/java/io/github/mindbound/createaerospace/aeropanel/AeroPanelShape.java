package io.github.mindbound.createaerospace.aeropanel;

import java.util.Arrays;

/**
 * An aero panel's resolved shape, what is drawn: a 9 x 9 grid of points (8 x 8 cells, a step of 1/8 block) over the
 * panel's cell, each with an upper and a lower height in blocks along the panel's FACING (0 the cell's bottom face,
 * 1 its top face) and a place in the panel's plane. Point (i, j) has index {@code i + 9 j}; i runs along the frame's
 * u axis and j along its v axis ({@link AeroPanelFrame}). Immutable.
 *
 * <p>Edge points can move in the plane across their edge: the points of the edges i = 0 and 8 along u, those of
 * j = 0 and 8 along v, a corner both ways ({@link AeroPanelLayer} has the layout). The points of an edge spread
 * evenly between its two corners, and every other point's place comes from a discrete Coons patch over the four
 * edges, which with such edges keeps every row and column evenly spaced.
 *
 * <p>Values are signed 16-bit fixed point, value / 8192 blocks. Every shape is valid: heights lie within -0.5 to
 * 1.5 with lower at or below upper; edge offsets within -0.5 to 0.5 block; every row's chord and every column's span
 * at least 1/16 block. A planform whose cells would fold over (a corner moved across its neighbours, edges pulled
 * in past each other) is drawn flat in the plane, every point at its own place, and {@link #isPlanformValid} says so;
 * its values are kept. Edits never make one ({@link AeroPanelEdits}). A shape is made from its layers
 * ({@link #resolve}) or, for fixed test shapes, from heights.
 */
public final class AeroPanelShape {

    public static final int GRID = 9;
    public static final int CELLS = GRID - 1;
    public static final int POINTS = GRID * GRID;
    /** Fixed-point steps per block. */
    public static final int SCALE = 8192;
    public static final double MIN_HEIGHT = -0.5;
    public static final double MAX_HEIGHT = 1.5;
    /** How far an edge point may move across its edge, either way, in blocks. */
    public static final double MAX_EDGE_OFFSET = 0.5;
    /** The shortest chord (along u) of any row and span (along v) of any column, in blocks. */
    public static final double MIN_EXTENT = 1 / 16.0;
    public static final int MIN_RAW = (int) (MIN_HEIGHT * SCALE);
    public static final int MAX_RAW = (int) (MAX_HEIGHT * SCALE);
    public static final int MAX_EDGE_RAW = (int) (MAX_EDGE_OFFSET * SCALE);
    public static final int MIN_EXTENT_RAW = (int) (MIN_EXTENT * SCALE);
    /**
     * How far an edge may reach out of its cell: half a block less half the shortest chord, so two panels reaching
     * into one cell from both sides leave a panel placed there its shortest chord.
     */
    public static final int MAX_OUTWARD_RAW = MAX_EDGE_RAW - MIN_EXTENT_RAW / 2;
    /**
     * The smallest turn a cell's corner may make, as the cross product of its two sides in blocks squared: 1/1024
     * of a flat cell's, small enough for a 1/16 chord and span at once, large enough to stop slivers.
     */
    private static final double MIN_CORNER_CROSS = 1.0 / (CELLS * CELLS) / 1024;

    /** A 2-pixel plate across the middle of the cell, 7/16 to 9/16: the shape when no other is known. */
    public static final AeroPanelShape DEFAULT = of((i, j) -> 9 / 16.0, (i, j) -> 7 / 16.0);

    private final short[] upper;
    private final short[] lower;
    private final short[] edgeU;
    private final short[] edgeV;
    /** Each point's place in the plane, in blocks along u and v (0 to 1 when nothing moved). */
    private final double[] u = new double[POINTS];
    private final double[] v = new double[POINTS];
    private final boolean planformValid;
    private final boolean extentsHeld;
    private final int hash;

    private AeroPanelShape(int[] upper, int[] lower, int[] edgeU, int[] edgeV) {
        this.upper = new short[POINTS];
        this.lower = new short[POINTS];
        for (int k = 0; k < POINTS; k++) {
            int up = clamp(upper[k], MIN_RAW, MAX_RAW);
            this.upper[k] = (short) up;
            this.lower[k] = (short) Math.min(clamp(lower[k], MIN_RAW, MAX_RAW), up);
        }
        this.edgeU = keepExtent(edgeU);
        this.edgeV = keepExtent(edgeV);
        this.extentsHeld = moved(edgeU, this.edgeU) || moved(edgeV, this.edgeV);
        place();
        this.planformValid = cellsConvex();
        if (!planformValid) {
            for (int j = 0; j < GRID; j++) {
                for (int i = 0; i < GRID; i++) {
                    u[index(i, j)] = i / (double) CELLS;
                    v[index(i, j)] = j / (double) CELLS;
                }
            }
        }
        this.hash = ((Arrays.hashCode(this.upper) * 31 + Arrays.hashCode(this.lower)) * 31
                + Arrays.hashCode(this.edgeU)) * 31 + Arrays.hashCode(this.edgeV);
    }

    /** A height in blocks at grid point (i, j). */
    @FunctionalInterface
    public interface HeightField {
        double at(int i, int j);
    }

    /** A shape with no in-plane offsets sampled from two height fields, rounded to the fixed-point step and clamped. */
    public static AeroPanelShape of(HeightField upper, HeightField lower) {
        int[] up = new int[POINTS];
        int[] lo = new int[POINTS];
        for (int j = 0; j < GRID; j++) {
            for (int i = 0; i < GRID; i++) {
                up[index(i, j)] = (int) Math.max(Integer.MIN_VALUE / 2, Math.min(Integer.MAX_VALUE / 2, Math.round(upper.at(i, j) * SCALE)));
                lo[index(i, j)] = (int) Math.max(Integer.MIN_VALUE / 2, Math.min(Integer.MAX_VALUE / 2, Math.round(lower.at(i, j) * SCALE)));
            }
        }
        return new AeroPanelShape(up, lo, new int[AeroPanelLayer.EDGE], new int[AeroPanelLayer.EDGE]);
    }

    /** A shape with no in-plane offsets from raw heights (81 each, in index order), clamped as every shape is. */
    public static AeroPanelShape fromRaw(short[] upper, short[] lower) {
        if (upper.length != POINTS || lower.length != POINTS) {
            throw new IllegalArgumentException("an aero panel shape needs " + POINTS + " points per surface");
        }
        return new AeroPanelShape(widen(upper), widen(lower), new int[AeroPanelLayer.EDGE], new int[AeroPanelLayer.EDGE]);
    }

    /** The shape a panel shows: design plus offsets, each value summed and then held to the limits. */
    public static AeroPanelShape resolve(AeroPanelLayer design, AeroPanelLayer offset) {
        return new AeroPanelShape(sum(design.rawUpper(), offset.rawUpper()), sum(design.rawLower(), offset.rawLower()),
                sum(design.rawEdgeU(), offset.rawEdgeU()), sum(design.rawEdgeV(), offset.rawEdgeV()));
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

    public int upperRaw(int i, int j) {
        return upper[index(i, j)];
    }

    public int lowerRaw(int i, int j) {
        return lower[index(i, j)];
    }

    /** The point's u offset across its edge in fixed point (0 for a point not on edge i = 0 or 8). */
    public int edgeURaw(int i, int j) {
        int k = AeroPanelLayer.edgeUIndex(i, j);
        return k < 0 ? 0 : edgeU[k];
    }

    /** The point's v offset across its edge in fixed point (0 for a point not on edge j = 0 or 8). */
    public int edgeVRaw(int i, int j) {
        int k = AeroPanelLayer.edgeVIndex(i, j);
        return k < 0 ? 0 : edgeV[k];
    }

    /** Where point (i, j) lies along u, in blocks from the cell's u = 0 side. */
    public double u(int i, int j) {
        return u[index(i, j)];
    }

    /** Where point (i, j) lies along v, in blocks from the cell's v = 0 side. */
    public double v(int i, int j) {
        return v[index(i, j)];
    }

    public short[] rawUpper() {
        return upper.clone();
    }

    public short[] rawLower() {
        return lower.clone();
    }

    public short[] rawEdgeU() {
        return edgeU.clone();
    }

    public short[] rawEdgeV() {
        return edgeV.clone();
    }

    /** True if any edge point moved in the plane. */
    public boolean hasInPlaneOffsets() {
        for (int k = 0; k < AeroPanelLayer.EDGE; k++) {
            if (edgeU[k] != 0 || edgeV[k] != 0) {
                return true;
            }
        }
        return false;
    }

    /** False if the edge offsets would fold a cell over; the shape is then drawn with every point at its own place. */
    public boolean isPlanformValid() {
        return planformValid;
    }

    /**
     * True if some row's chord or column's span came out shorter than {@link #MIN_EXTENT} and its two ends were moved
     * apart about their middle, so they don't lie where the layers put them (neighbours sharing them would draw them
     * elsewhere). Edits never cause it.
     */
    public boolean areExtentsHeld() {
        return extentsHeld;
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

    /** True if the whole shape lies within the cell, false if any height or edge reaches into a neighbouring cell. */
    public boolean isInsideCell() {
        for (int k = 0; k < POINTS; k++) {
            if (upper[k] > SCALE || lower[k] < 0) {
                return false;
            }
        }
        for (int k = 0; k < AeroPanelLayer.EDGE; k++) {
            boolean lowSide = k < GRID; // the edge at i = 0 (j = 0): inside when the offset is >= 0
            if (lowSide ? edgeU[k] < 0 || edgeV[k] < 0 : edgeU[k] > 0 || edgeV[k] > 0) {
                return false;
            }
        }
        return true;
    }

    // The edges' in-plane places, then the Coons patch over them.
    private void place() {
        int last = GRID - 1;
        // corners: u from edgeU, v from edgeV
        double u00 = edgeU[0] / (double) SCALE, v00 = edgeV[0] / (double) SCALE;
        double u80 = 1 + edgeU[GRID] / (double) SCALE, v80 = edgeV[last] / (double) SCALE;
        double u08 = edgeU[last] / (double) SCALE, v08 = 1 + edgeV[GRID] / (double) SCALE;
        double u88 = 1 + edgeU[GRID + last] / (double) SCALE, v88 = 1 + edgeV[GRID + last] / (double) SCALE;
        for (int j = 0; j < GRID; j++) {
            double t = j / (double) CELLS;
            for (int i = 0; i < GRID; i++) {
                double s = i / (double) CELLS;
                // edge points: across the edge from the offset, along it evenly between the edge's corners
                double lu = edgeU[j] / (double) SCALE, lv = lerp(v00, v08, t);           // i = 0
                double ru = 1 + edgeU[GRID + j] / (double) SCALE, rv = lerp(v80, v88, t); // i = 8
                double bu = lerp(u00, u80, s), bv = edgeV[i] / (double) SCALE;           // j = 0
                double tu = lerp(u08, u88, s), tv = 1 + edgeV[GRID + i] / (double) SCALE; // j = 8
                int k = index(i, j);
                u[k] = (1 - s) * lu + s * ru + (1 - t) * bu + t * tu
                        - ((1 - s) * (1 - t) * u00 + s * (1 - t) * u80 + (1 - s) * t * u08 + s * t * u88);
                v[k] = (1 - s) * lv + s * rv + (1 - t) * bv + t * tv
                        - ((1 - s) * (1 - t) * v00 + s * (1 - t) * v80 + (1 - s) * t * v08 + s * t * v88);
            }
        }
    }

    // Every cell convex and turning the right way: at each corner, the cross product of the side to the next corner
    // and the side to the previous one (corners taken round the cell) at least MIN_CORNER_CROSS.
    private boolean cellsConvex() {
        int[] di = {0, 1, 1, 0};
        int[] dj = {0, 0, 1, 1};
        for (int cj = 0; cj < CELLS; cj++) {
            for (int ci = 0; ci < CELLS; ci++) {
                for (int c = 0; c < 4; c++) {
                    int here = index(ci + di[c], cj + dj[c]);
                    int next = index(ci + di[(c + 1) % 4], cj + dj[(c + 1) % 4]);
                    int prev = index(ci + di[(c + 3) % 4], cj + dj[(c + 3) % 4]);
                    double ax = u[next] - u[here], ay = v[next] - v[here];
                    double bx = u[prev] - u[here], by = v[prev] - v[here];
                    if (ax * by - ay * bx < MIN_CORNER_CROSS) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // Edge offsets held to +-0.5 block, then each row's (column's) two ends kept at least MIN_EXTENT apart, about
    // their middle; with both ends within +-0.5 that never pushes one past the limit.
    private static short[] keepExtent(int[] edge) {
        short[] out = new short[AeroPanelLayer.EDGE];
        for (int k = 0; k < GRID; k++) {
            int low = clamp(edge[k], -MAX_EDGE_RAW, MAX_EDGE_RAW);
            int high = SCALE + clamp(edge[GRID + k], -MAX_EDGE_RAW, MAX_EDGE_RAW);
            if (high - low < MIN_EXTENT_RAW) {
                int middle2 = low + high; // twice the middle, kept integral
                low = (middle2 - MIN_EXTENT_RAW) / 2;
                high = low + MIN_EXTENT_RAW;
            }
            out[k] = (short) low;
            out[GRID + k] = (short) (high - SCALE);
        }
        return out;
    }

    // Whether keepExtent moved a value beyond holding it to +-MAX_EDGE_RAW.
    private static boolean moved(int[] edge, short[] kept) {
        for (int k = 0; k < edge.length; k++) {
            if (clamp(edge[k], -MAX_EDGE_RAW, MAX_EDGE_RAW) != kept[k]) {
                return true;
            }
        }
        return false;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static int[] sum(short[] a, short[] b) {
        int[] out = new int[a.length];
        for (int k = 0; k < a.length; k++) {
            out[k] = a[k] + b[k];
        }
        return out;
    }

    private static int[] widen(short[] a) {
        int[] out = new int[a.length];
        for (int k = 0; k < a.length; k++) {
            out[k] = a[k];
        }
        return out;
    }

    private static int clamp(int raw, int min, int max) {
        return Math.max(min, Math.min(max, raw));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AeroPanelShape other && hash == other.hash && Arrays.equals(upper, other.upper)
                && Arrays.equals(lower, other.lower) && Arrays.equals(edgeU, other.edgeU) && Arrays.equals(edgeV, other.edgeV);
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
