package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;

/**
 * One spanwise strip of a wing: a chordwise section between two neighbouring spanwise grid lines, with what the
 * lifting line needs. Positions are in the craft's frame (metres).
 *
 * @param wing         which wing (patch group) the strip came from, as its caller numbered them
 * @param leadingEdge  the section's leading edge, midway between the strip's two grid lines (mean of the surfaces)
 * @param trailingEdge the section's trailing edge, the same way (off the chord line if the grid lines fan out)
 * @param boundStart   the quarter-chord point on one of the strip's grid lines, where its bound vortex starts
 * @param boundEnd     the quarter-chord point on the other line, so that boundEnd - boundStart runs along +spanDir
 *                     (and back with any sweep)
 * @param chordDir     unit, streamwise along the section, leading edge to trailing edge
 * @param normal       unit, square to the chord and to the bound vortex, toward the upper surface: positive lift
 *                     points this way
 * @param spanDir      unit, normal x chordDir
 * @param chord        section chord, metres
 * @param width        the strip's mean width across the chord, metres: its planform area over its chord
 * @param section      the section's aerodynamic model
 * @param first        what the patch at its leading edge was made from ({@link WingPatch#source}); null: nothing its maker knows
 * @param last         the same at its trailing edge
 */
public record Strip(int wing, Vector3D leadingEdge, Vector3D trailingEdge, Vector3D boundStart, Vector3D boundEnd,
                    Vector3D chordDir, Vector3D normal, Vector3D spanDir, double chord, double width, Section section,
                    Object first, Object last) {

    public double area() {
        return chord * width;
    }

    /** Where the strip's force acts: the middle of its bound vortex, on the quarter-chord line. */
    public Vector3D quarterChord() {
        return boundStart.add(boundEnd).scalarMultiply(0.5);
    }

    /**
     * Where the lifting line enforces flow along the zero-lift line: Weissinger's three-quarter-chord point, moved so
     * that an unbounded strip of this section would have its own lift slope a0: a0 c/(4 pi) streamwise behind the
     * middle of the bound vortex (half a chord, the 3/4-chord point, for a0 = 2 pi; it follows from DeYoung and
     * Harper's correction, NACA Report 921, pp. 6-7, and AVL's CLAF moves the control point the same way). It lies
     * along the wake, not along a tilted chord: once incidence or twist takes it more than a strip's width off the
     * sheet of trailing legs, the matrix goes bad and neighbouring strips' lifts alternate. The tilt acts through
     * {@link #zeroLiftNormal()} alone, as AVL's section incidence does.
     *
     * @param wake unit, the direction the trailing legs run
     */
    public Vector3D controlPoint(Vector3D wake) {
        return quarterChord().add(section.liftSlope() / (4 * Math.PI) * chord, wake);
    }

    /** Unit normal of the zero-lift line: air along it gives no lift. */
    public Vector3D zeroLiftNormal() {
        double a = section.zeroLiftAngle();
        return normal.scalarMultiply(Math.cos(a)).subtract(Math.sin(a), chordDir);
    }

    /** The bound vortex, boundStart to boundEnd. */
    public Vector3D bound() {
        return boundEnd.subtract(boundStart);
    }

    public Strip withSection(Section other) {
        return new Strip(wing, leadingEdge, trailingEdge, boundStart, boundEnd, chordDir, normal, spanDir, chord, width, other, first, last);
    }
}
