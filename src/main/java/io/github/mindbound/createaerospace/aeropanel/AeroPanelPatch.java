package io.github.mindbound.createaerospace.aeropanel;

import io.github.mindbound.createaerospace.aero.WingPatch;
import org.hipparchus.geometry.euclidean.threed.Vector3D;

/**
 * An aero panel's resolved shape as a {@link WingPatch} for the aerodynamics core: every grid point placed in the
 * craft's frame. Plain Java (no Minecraft), so the caller passes the panel's axes as vectors, e.g. from
 * {@link AeroPanelFrame#axes}.
 */
public final class AeroPanelPatch {

    private AeroPanelPatch() {}

    /**
     * @param corner       where the cell's point u = v = 0 at height 0 lies (metres; 1 block = 1 m)
     * @param u            unit vector the grid's u axis (index i) runs along
     * @param v            unit vector of the v axis (index j)
     * @param facing       unit vector of the panel's FACING (heights)
     * @param chordAlongV  true if the wing's chord runs along v (a rolled panel), false for u
     * @param reverseChord true if the leading edge is at the high end of the chord axis
     * @param reverseSpan  true if the wing's span runs toward the low end of the span axis
     */
    public static WingPatch of(AeroPanelShape shape, int chordIndex, int spanIndex, Vector3D corner, Vector3D u,
                               Vector3D v, Vector3D facing, boolean chordAlongV, boolean reverseChord, boolean reverseSpan) {
        int n = AeroPanelShape.GRID;
        Vector3D[][] upper = new Vector3D[n][n];
        Vector3D[][] lower = new Vector3D[n][n];
        for (int a = 0; a < n; a++) {
            for (int b = 0; b < n; b++) {
                int chord = reverseChord ? n - 1 - a : a;
                int along = reverseSpan ? n - 1 - b : b;
                int i = chordAlongV ? along : chord;
                int j = chordAlongV ? chord : along;
                Vector3D base = corner.add(shape.u(i, j), u).add(shape.v(i, j), v);
                upper[a][b] = base.add(shape.upper(i, j), facing);
                lower[a][b] = base.add(shape.lower(i, j), facing);
            }
        }
        Vector3D spanAxis = chordAlongV ? u : v; // the way the patch's index b runs
        return new WingPatch(chordIndex, spanIndex, upper, lower, facing, reverseSpan ? spanAxis.negate() : spanAxis);
    }
}
