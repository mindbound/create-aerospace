package io.github.mindbound.createaerospace.aeropanel;

import java.util.ArrayList;
import java.util.List;

/**
 * The hinge as it shows in the wing: a round bar along the edge a flap turns about, a little thicker than the wing there. At rest it is a thin
 * line above and below; turned, the flap's front corners stay inside it and it fills the wedge that opens. It follows the panels' edge: where
 * that is straight it lies about the hinge line and looks the same at any angle; where it is bent, the bar swings out of the wing with it. Its
 * rings stand square to the panel's grid, so the bars of two panels side by side run on as one. Plain Java, in the panel's frame: u, height and v, 0 to 1
 * across the cell.
 */
public final class AeroPanelHingeBar {

    private AeroPanelHingeBar() {}

    public static final int SIDES = 8;
    /** How far it stands out of the wing, and its smallest radius, in blocks. */
    public static final double PROUD = 1 / 64.0, LEAST = 1 / 32.0;
    /** How far its ends stand out of the panel's sides: level with a wing tip they would flicker. */
    public static final double END = 1 / 256.0;

    /** Four corners {u, height, v}, counterclockwise seen from outside with u, height and v right-handed, for each how far along the bar (0 to 1), and which side of the bar, counted round it; -1 for an end. */
    public record Face(double[][] corners, double[] along, int side) {}

    /** {u, height, v, radius} of the bar at the k-th grid point of the panel's side {@code front} (as {@link AeroPanelHinge#front}). */
    public static double[] point(AeroPanelShape shape, int front, int k) {
        int i = front == 0 ? 0 : front == 1 ? AeroPanelShape.CELLS : k, j = front == 2 ? 0 : front == 3 ? AeroPanelShape.CELLS : k;
        double upper = shape.upper(i, j), lower = shape.lower(i, j);
        return new double[] {shape.u(i, j), 0.5 * (upper + lower), shape.v(i, j), Math.max(0.5 * (upper - lower) + PROUD, LEAST)};
    }

    public static List<Face> faces(AeroPanelShape shape, int front) {
        List<double[][]> rings = new ArrayList<>();
        List<Double> along = new ArrayList<>();
        double[] before = null, at = point(shape, front, 0);
        for (int k = 0; k <= AeroPanelShape.CELLS; k++) {
            double[] next = k < AeroPanelShape.CELLS ? point(shape, front, k + 1) : null;
            if (before == null || next == null || !isStraight(before, at, next)) {
                rings.add(ring(at, front, before == null ? -END : next == null ? END : 0));
                along.add(k / (double) AeroPanelShape.CELLS);
            }
            before = at;
            at = next;
        }
        List<Face> faces = new ArrayList<>();
        for (int r = 0; r + 1 < rings.size(); r++) {
            for (int s = 0; s < SIDES; s++) {
                int t = (s + 1) % SIDES;
                double a = along.get(r), b = along.get(r + 1);
                Face face = new Face(new double[][] {rings.get(r)[s], rings.get(r)[t], rings.get(r + 1)[t], rings.get(r + 1)[s]}, new double[] {a, a, b, b}, s);
                faces.add(front < 2 ? back(face) : face); // along v or along u
            }
        }
        for (double[][] end : List.of(rings.getFirst(), rings.getLast())) {
            double z = end == rings.getFirst() ? 0 : 1;
            for (int s = 1; s + 2 < SIDES; s += 2) {
                Face face = new Face(new double[][] {end[0], end[s], end[s + 1], end[s + 2]}, new double[] {z, z, z, z}, -1);
                faces.add(front < 2 == (z == 0) ? face : back(face));
            }
        }
        return faces;
    }

    // The other way round, each corner on the side of the bar it was.
    private static Face back(Face f) {
        double[][] c = f.corners;
        double[] a = f.along;
        return new Face(new double[][] {c[3], c[2], c[1], c[0]}, new double[] {a[3], a[2], a[1], a[0]}, f.side);
    }

    private static boolean isStraight(double[] a, double[] b, double[] c) {
        double most = 0;
        for (int n = 0; n < 4; n++) {
            most = Math.max(most, Math.abs(a[n] + c[n] - 2 * b[n]));
        }
        return most < 1e-6;
    }

    // flat at the top, its sides (not its corners) the radius away
    private static double[][] ring(double[] p, int front, double on) {
        double[][] ring = new double[SIDES][];
        double r = p[3] / Math.cos(Math.PI / SIDES);
        for (int s = 0; s < SIDES; s++) {
            double angle = 2 * Math.PI * (s - 0.5) / SIDES, across = r * Math.sin(angle), up = r * Math.cos(angle);
            ring[s] = front < 2 ? new double[] {p[0] + across, p[1] + up, p[2] + on} : new double[] {p[0] + on, p[1] + up, p[2] + across};
        }
        return ring;
    }
}
