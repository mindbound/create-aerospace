package io.github.mindbound.createaerospace.aeropanel;

import java.util.Arrays;

/**
 * One layer of an aero panel's shape data, the design or the hand-edit offsets ({@link AeroPanelData}): an upper
 * and a lower height for each of the 9 x 9 grid points, and the in-plane offsets of the edge points. Values are
 * signed 16-bit fixed point, value / 8192 blocks, kept as they were given: limits apply to the sum of the layers
 * ({@link AeroPanelShape#resolve}).
 *
 * <p>{@code edgeU} holds the offsets along u of the points on the edges i = 0 (index j) and i = 8 (index 9 + j);
 * {@code edgeV} the offsets along v of the points on the edges j = 0 (index i) and j = 8 (index 9 + i). A corner has
 * one value in each. Immutable; {@link #toBuilder} makes a changed copy.
 */
public final class AeroPanelLayer {

    public static final int GRID = AeroPanelShape.GRID;
    public static final int POINTS = AeroPanelShape.POINTS;
    /** Values per edge array: two edges of nine points. */
    public static final int EDGE = 2 * GRID;

    /** No offsets anywhere. */
    public static final AeroPanelLayer ZERO = new AeroPanelLayer(new short[POINTS], new short[POINTS], new short[EDGE], new short[EDGE]);

    private final short[] upper;
    private final short[] lower;
    private final short[] edgeU;
    private final short[] edgeV;
    private final int hash;

    private AeroPanelLayer(short[] upper, short[] lower, short[] edgeU, short[] edgeV) {
        this.upper = upper;
        this.lower = lower;
        this.edgeU = edgeU;
        this.edgeV = edgeV;
        this.hash = ((Arrays.hashCode(upper) * 31 + Arrays.hashCode(lower)) * 31 + Arrays.hashCode(edgeU)) * 31 + Arrays.hashCode(edgeV);
    }

    /** A layer from raw values (copied). */
    public static AeroPanelLayer fromRaw(short[] upper, short[] lower, short[] edgeU, short[] edgeV) {
        if (upper.length != POINTS || lower.length != POINTS || edgeU.length != EDGE || edgeV.length != EDGE) {
            throw new IllegalArgumentException("an aero panel layer needs " + POINTS + " heights per surface and "
                    + EDGE + " offsets per edge axis");
        }
        return new AeroPanelLayer(upper.clone(), lower.clone(), edgeU.clone(), edgeV.clone());
    }

    /** The heights of a shape as a design layer, with no in-plane offsets. */
    public static AeroPanelLayer heightsOf(AeroPanelShape shape) {
        return new AeroPanelLayer(shape.rawUpper(), shape.rawLower(), new short[EDGE], new short[EDGE]);
    }

    /** Which edge array, and where in it, holds the u offset of point (i, j); -1 if the point isn't on edge i = 0 or 8. */
    public static int edgeUIndex(int i, int j) {
        return i == 0 ? j : i == GRID - 1 ? GRID + j : -1;
    }

    /** Where {@code edgeV} holds the v offset of point (i, j); -1 if the point isn't on edge j = 0 or 8. */
    public static int edgeVIndex(int i, int j) {
        return j == 0 ? i : j == GRID - 1 ? GRID + i : -1;
    }

    public int upperRaw(int i, int j) {
        return upper[AeroPanelShape.index(i, j)];
    }

    public int lowerRaw(int i, int j) {
        return lower[AeroPanelShape.index(i, j)];
    }

    /** The u offset of point (i, j), 0 for a point not on edge i = 0 or 8. */
    public int edgeURaw(int i, int j) {
        int k = edgeUIndex(i, j);
        return k < 0 ? 0 : edgeU[k];
    }

    /** The v offset of point (i, j), 0 for a point not on edge j = 0 or 8. */
    public int edgeVRaw(int i, int j) {
        int k = edgeVIndex(i, j);
        return k < 0 ? 0 : edgeV[k];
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

    public boolean isZero() {
        return equals(ZERO);
    }

    /** True if any height of either surface isn't zero. */
    public boolean hasHeights() {
        for (int k = 0; k < upper.length; k++) {
            if (upper[k] != 0 || lower[k] != 0) {
                return true;
            }
        }
        return false;
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    /** A changed copy of a layer. Values beyond 16 bits are clamped to it. */
    public static final class Builder {
        private final short[] upper;
        private final short[] lower;
        private final short[] edgeU;
        private final short[] edgeV;

        private Builder(AeroPanelLayer from) {
            upper = from.upper.clone();
            lower = from.lower.clone();
            edgeU = from.edgeU.clone();
            edgeV = from.edgeV.clone();
        }

        public Builder upper(int i, int j, int raw) {
            upper[AeroPanelShape.index(i, j)] = toShort(raw);
            return this;
        }

        public Builder lower(int i, int j, int raw) {
            lower[AeroPanelShape.index(i, j)] = toShort(raw);
            return this;
        }

        /** Sets the u offset of an edge point; ignored for a point not on edge i = 0 or 8. */
        public Builder edgeU(int i, int j, int raw) {
            int k = edgeUIndex(i, j);
            if (k >= 0) {
                edgeU[k] = toShort(raw);
            }
            return this;
        }

        /** Sets the v offset of an edge point; ignored for a point not on edge j = 0 or 8. */
        public Builder edgeV(int i, int j, int raw) {
            int k = edgeVIndex(i, j);
            if (k >= 0) {
                edgeV[k] = toShort(raw);
            }
            return this;
        }

        public AeroPanelLayer build() {
            return new AeroPanelLayer(upper.clone(), lower.clone(), edgeU.clone(), edgeV.clone());
        }

        private static short toShort(int raw) {
            return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, raw));
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AeroPanelLayer other && hash == other.hash && Arrays.equals(upper, other.upper)
                && Arrays.equals(lower, other.lower) && Arrays.equals(edgeU, other.edgeU) && Arrays.equals(edgeV, other.edgeV);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return "AeroPanelLayer[" + Integer.toHexString(hash) + "]";
    }
}
