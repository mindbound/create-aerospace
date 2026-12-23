package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;

/**
 * One piece of a wing's surface as a grid of points, in the craft's frame (metres): an aero panel's 9 x 9 grid, or
 * any grid a test builds. Index {@code i} runs chordwise from the leading edge downstream, {@code j} spanwise; the
 * patch sits at {@code (chordIndex, spanIndex)} on its wing's lattice, so the patch at chord index + 1 continues it
 * downstream and the one at span index + 1 continues it along the span, their shared rows lying on one another.
 * A cell whose four corners all have no thickness is a hole, as on an aero panel.
 *
 * @param upper  {@code upper[i][j]}, the upper surface
 * @param lower  {@code lower[i][j]}, the lower surface, at or below the upper one along {@code normal}
 * @param normal the side the upper surface faces (a panel's FACING); any length
 * @param span   the grid's span axis, the way index j and the span index run (a panel's u or v axis, not moved by
 *               edge offsets); sections are taken square to it. Any length
 * @param source what the patch was made from, for its maker to find the strips over it again ({@link Strip#first}); may be null
 */
public record WingPatch(int chordIndex, int spanIndex, Vector3D[][] upper, Vector3D[][] lower, Vector3D normal,
                        Vector3D span, Object source) {

    public WingPatch(int chordIndex, int spanIndex, Vector3D[][] upper, Vector3D[][] lower, Vector3D normal, Vector3D span) {
        this(chordIndex, spanIndex, upper, lower, normal, span, null);
    }

    public WingPatch {
        if (upper.length < 2 || upper[0].length < 2) {
            throw new IllegalArgumentException("a wing patch needs at least 2 x 2 points");
        }
        if (lower.length != upper.length) {
            throw new IllegalArgumentException("upper and lower surfaces differ in size");
        }
        for (int i = 0; i < upper.length; i++) {
            if (upper[i].length != upper[0].length || lower[i].length != upper[0].length) {
                throw new IllegalArgumentException("a wing patch must be a full grid");
            }
        }
        if (normal.getNorm() < 1e-9 || span.getNorm() < 1e-9) {
            throw new IllegalArgumentException("a wing patch needs a normal and a span axis");
        }
        normal = normal.normalize();
        span = span.normalize();
    }

    public int chordPoints() {
        return upper.length;
    }

    public int spanPoints() {
        return upper[0].length;
    }

    /** The same surface seen from its other side: upper and lower swapped, the normal turned round. */
    public WingPatch flipped() {
        return new WingPatch(chordIndex, spanIndex, lower, upper, normal.negate(), span, source);
    }

    public WingPatch from(Object source) {
        return new WingPatch(chordIndex, spanIndex, upper, lower, normal, span, source);
    }
}
