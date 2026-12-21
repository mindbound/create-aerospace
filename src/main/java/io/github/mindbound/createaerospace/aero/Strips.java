package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Cuts a wing's patches into spanwise strips, one per pair of neighbouring spanwise grid lines (eight per aero panel).
 * Patches in one span column that touch chordwise make one section; a gap between them, a patch facing another way, or
 * a run of holes (cells with no thickness) along a strip starts another element, as for a slotted flap.
 *
 * <p>A strip's section is taken along the patches' chord direction: the grid line between its leading and trailing
 * edge with the part along the span axis taken out, so edges moved in the plane (a raked or rounded tip, where the grid
 * lines fan out) still give streamwise sections. Its normal is square to that chord and to its bound vortex, so a
 * surface bent by heights (dihedral, a V-tail) turns its strips with it.
 */
public final class Strips {

    /** Thinner than this (metres) counts as no thickness: well below an aero panel's 1/8192-block step. */
    static final double NO_THICKNESS = 1e-6;
    /** Patches whose normals differ more than this (cosine) are not one surface. */
    private static final double SAME_FACING = 0.999;

    private Strips() {}

    /** The strips of one wing, numbered {@code wing}; their sections take the wing's aspect ratio for post-stall. */
    public static List<Strip> cut(int wing, List<WingPatch> patches) {
        Map<Integer, TreeMap<Integer, WingPatch>> columns = new TreeMap<>();
        int nc = -1, ns = -1;
        for (WingPatch p : patches) {
            if (nc < 0) {
                nc = p.chordPoints();
                ns = p.spanPoints();
            } else if (p.chordPoints() != nc || p.spanPoints() != ns) {
                throw new IllegalArgumentException("the patches of one wing must have grids of one size");
            }
            if (columns.computeIfAbsent(p.spanIndex(), k -> new TreeMap<>()).put(p.chordIndex(), p) != null) {
                throw new IllegalArgumentException("two patches at chord " + p.chordIndex() + ", span " + p.spanIndex());
            }
        }
        List<Strip> strips = new ArrayList<>();
        for (TreeMap<Integer, WingPatch> column : columns.values()) {
            List<WingPatch> run = new ArrayList<>();
            int last = Integer.MIN_VALUE;
            for (Map.Entry<Integer, WingPatch> e : column.entrySet()) {
                WingPatch p = e.getValue();
                double facing = run.isEmpty() ? 1 : p.normal().dotProduct(run.get(0).normal());
                if (!run.isEmpty() && (e.getKey() != last + 1 || Math.abs(facing) < SAME_FACING)) {
                    cutRun(wing, run, strips);
                    run = new ArrayList<>();
                    facing = 1;
                }
                run.add(facing < 0 ? p.flipped() : p);
                last = e.getKey();
            }
            if (!run.isEmpty()) {
                cutRun(wing, run, strips);
            }
        }
        double aspectRatio = aspectRatio(strips);
        double normalForce = Section.normalForceAt90(aspectRatio);
        strips.replaceAll(s -> s.withSection(s.section().withNormalForce(normalForce)));
        return strips;
    }

    /**
     * Span squared over area, the span measured along the strips' mean span direction (each strip's taken the same
     * way round: panels facing up and down in one wing have opposite span directions, which would cancel).
     */
    static double aspectRatio(List<Strip> strips) {
        Vector3D dir = Vector3D.ZERO;
        double area = 0;
        for (Strip s : strips) {
            Vector3D d = strips.isEmpty() || s.spanDir().dotProduct(strips.get(0).spanDir()) >= 0 ? s.spanDir() : s.spanDir().negate();
            dir = dir.add(s.area(), d);
            area += s.area();
        }
        if (area <= 0 || dir.getNorm() < 1e-12) {
            return 0;
        }
        dir = dir.normalize();
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (Strip s : strips) {
            for (Vector3D p : new Vector3D[] {s.boundStart(), s.boundEnd()}) {
                double d = p.dotProduct(dir);
                min = Math.min(min, d);
                max = Math.max(max, d);
            }
        }
        return (max - min) * (max - min) / area;
    }

    // One chordwise run of patches facing one way: its chordwise lines joined, then cut into strips and elements.
    private static void cutRun(int wing, List<WingPatch> run, List<Strip> out) {
        int nc = run.get(0).chordPoints(), ns = run.get(0).spanPoints();
        int points = run.size() * (nc - 1) + 1;
        Vector3D[][] up = new Vector3D[points][ns];
        Vector3D[][] lo = new Vector3D[points][ns];
        Vector3D normal = run.get(0).normal();
        Vector3D span = run.get(0).span();
        for (int r = 0; r < run.size(); r++) {
            WingPatch p = run.get(r);
            for (int i = 0; i < nc; i++) {
                int k = r * (nc - 1) + i;
                for (int j = 0; j < ns; j++) {
                    if (i == 0 && r > 0) { // the row the previous patch ends on: the same points, averaged
                        up[k][j] = up[k][j].add(p.upper()[i][j]).scalarMultiply(0.5);
                        lo[k][j] = lo[k][j].add(p.lower()[i][j]).scalarMultiply(0.5);
                    } else {
                        up[k][j] = p.upper()[i][j];
                        lo[k][j] = p.lower()[i][j];
                    }
                }
            }
        }
        for (int j = 0; j + 1 < ns; j++) {
            int k = 0;
            while (k + 1 < points) {
                if (isHole(up, lo, normal, k, j)) {
                    k++;
                    continue;
                }
                int start = k;
                while (k + 1 < points && !isHole(up, lo, normal, k, j)) {
                    k++;
                }
                Strip s = element(wing, up, lo, normal, span, j, start, k);
                if (s != null) {
                    out.add(s);
                }
            }
        }
    }

    // A cell (k..k+1 chordwise, j..j+1 spanwise) whose four corners have no thickness.
    private static boolean isHole(Vector3D[][] up, Vector3D[][] lo, Vector3D normal, int k, int j) {
        for (int dk = 0; dk <= 1; dk++) {
            for (int dj = 0; dj <= 1; dj++) {
                if (up[k + dk][j + dj].subtract(lo[k + dk][j + dj]).dotProduct(normal) > NO_THICKNESS) {
                    return false;
                }
            }
        }
        return true;
    }

    // The strip between lines j and j + 1 over chordwise points start..end, or null if it has no chord or width.
    private static Strip element(int wing, Vector3D[][] up, Vector3D[][] lo, Vector3D facing, Vector3D span, int j,
                                 int start, int end) {
        int n = end - start + 1;
        Vector3D[] mid = new Vector3D[n];
        Vector3D[] thick = new Vector3D[n];
        for (int k = 0; k < n; k++) {
            Vector3D u = up[start + k][j].add(up[start + k][j + 1]).scalarMultiply(0.5);
            Vector3D l = lo[start + k][j].add(lo[start + k][j + 1]).scalarMultiply(0.5);
            mid[k] = u.add(l).scalarMultiply(0.5);
            thick[k] = u.subtract(l);
        }
        Vector3D le = mid[0], te = mid[n - 1];
        Vector3D line = te.subtract(le);
        Vector3D along = line.subtract(line.dotProduct(span), span); // the chord, streamwise
        double chord = along.getNorm();
        if (chord < 1e-6) {
            return null;
        }
        Vector3D cHat = along.scalarMultiply(1 / chord);
        // which way is up comes from the facing; the normal itself is square to the chord and the bound vortex
        Vector3D nFacing = facing.subtract(facing.dotProduct(cHat), cHat);
        if (nFacing.getNorm() < 1e-6) {
            return null; // chord along the surface's normal: no section to speak of
        }
        Vector3D sFacing = nFacing.normalize().crossProduct(cHat);
        Vector3D qa = quarter(up, lo, j, start, end);
        Vector3D qb = quarter(up, lo, j + 1, start, end);
        if (qb.subtract(qa).dotProduct(sFacing) < 0) {
            Vector3D t = qa;
            qa = qb;
            qb = t;
        }
        Vector3D nRaw = cHat.crossProduct(qb.subtract(qa));
        if (nRaw.getNorm() < 1e-9) {
            return null; // bound vortex along the chord: no width
        }
        Vector3D nHat = nRaw.normalize();
        Vector3D sHat = nHat.crossProduct(cHat);
        // the strip's planform: the quadrilateral of its two lines' leading and trailing edges, in its own plane
        Vector3D leA = edge(up, lo, j, start), leB = edge(up, lo, j + 1, start);
        Vector3D teA = edge(up, lo, j, end), teB = edge(up, lo, j + 1, end);
        double area = 0.5 * Math.abs(teB.subtract(leA).crossProduct(teA.subtract(leB)).dotProduct(nHat));
        if (area < 1e-12) {
            return null;
        }
        double[] x = new double[n], z = new double[n], t = new double[n];
        for (int k = 0; k < n; k++) {
            Vector3D d = mid[k].subtract(le);
            x[k] = d.dotProduct(cHat) / chord;
            z[k] = d.dotProduct(nHat) / chord;
            t[k] = Math.max(0, thick[k].dotProduct(nHat)) / chord;
        }
        return new Strip(wing, le, te, qa, qb, cHat, nHat, sHat, chord, area / chord, Section.fromShape(x, z, t));
    }

    // The mean of the surfaces at chordwise point k of grid line j.
    private static Vector3D edge(Vector3D[][] up, Vector3D[][] lo, int j, int k) {
        return up[k][j].add(lo[k][j]).scalarMultiply(0.5);
    }

    // The quarter-chord point of grid line j over chordwise points start..end.
    private static Vector3D quarter(Vector3D[][] up, Vector3D[][] lo, int j, int start, int end) {
        Vector3D le = edge(up, lo, j, start);
        return le.add(0.25, edge(up, lo, j, end).subtract(le));
    }
}
