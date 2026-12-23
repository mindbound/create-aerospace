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
    /** Two columns' points nearer than this (metres) are one point of the surface. */
    private static final double SAME_POINT = 1e-4;
    /** Patches whose normals differ more than this (cosine) are not one surface. */
    private static final double SAME_FACING = 0.999;

    private Strips() {}

    /**
     * What a section's heights must be stretched by, laid straight up and down over the chord seen from above, so that
     * {@link #element} reads them back as designed: it measures them square to a chord tilted by the angle of
     * incidence and a quarter-chord line rising with the dihedral, over the tilted chord's length.
     *
     * @param incidence tangent of the section's angle
     * @param dihedral  tangent of the quarter-chord line's rise outward
     * @param sweep     tangent of the quarter-chord line's sweep back; left out without dihedral, where it would take
     *                  1.5 % of thickness at most (45 degrees, 10 of incidence)
     */
    public static double layStretch(double incidence, double dihedral, double sweep) {
        double chord = 1 + incidence * incidence, rise = dihedral + incidence * sweep;
        return dihedral == 0 ? chord : StrictMath.sqrt(chord * (chord + rise * rise));
    }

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
        List<Piece> pieces = new ArrayList<>();
        for (TreeMap<Integer, WingPatch> column : columns.values()) {
            List<WingPatch> run = new ArrayList<>();
            int last = Integer.MIN_VALUE;
            for (Map.Entry<Integer, WingPatch> e : column.entrySet()) {
                WingPatch p = e.getValue();
                double facing = run.isEmpty() ? 1 : p.normal().dotProduct(run.get(0).normal());
                if (!run.isEmpty() && (e.getKey() != last + 1 || Math.abs(facing) < SAME_FACING)) {
                    cutRun(run, pieces);
                    run = new ArrayList<>();
                    facing = 1;
                }
                run.add(facing < 0 ? p.flipped() : p);
                last = e.getKey();
            }
            if (!run.isEmpty()) {
                cutRun(run, pieces);
            }
        }
        joinColumns(pieces, ns - 2);
        List<Strip> strips = new ArrayList<>();
        for (Piece piece : pieces) {
            Strip s = element(wing, piece);
            if (s != null) {
                strips.add(s);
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

    /** One chordwise run of patches facing one way, its lines joined: {@code from} is its first point's on the lattice. */
    private record Run(List<WingPatch> patches, int from, Vector3D[][] up, Vector3D[][] lo) {

        int column() {
            return patches.get(0).spanIndex();
        }

        Vector3D facing() {
            return patches.get(0).normal();
        }

        // What the patch over the cell behind chordwise point k was made from.
        Object source(int k) {
            return patches.get(k / (patches.get(0).chordPoints() - 1)).source();
        }

        // The mean of the surfaces at chordwise point k of grid line j.
        Vector3D edge(int j, int k) {
            return up[k][j].add(lo[k][j]).scalarMultiply(0.5);
        }
    }

    /** An element before it is a strip: between lines j and j + 1 of its run, chordwise points start..end. */
    private static final class Piece {
        final Run run;
        final int j, start, end;
        final Vector3D[] quarter = new Vector3D[2]; // the quarter-chord points of its two lines
        int bent = -1; // which of its two lines isn't its own section's (joinColumns), if any

        Piece(Run run, int j, int start, int end) {
            this.run = run;
            this.j = j;
            this.start = start;
            this.end = end;
            for (int side = 0; side < 2; side++) {
                Vector3D le = run.edge(j + side, start);
                quarter[side] = le.add(0.25, run.edge(j + side, end).subtract(le));
            }
        }

        // How many cells the lines of two pieces share along the chord, on the lattice.
        int shared(Piece o) {
            return Math.min(run.from + end, o.run.from + o.end) - Math.max(run.from + start, o.run.from + o.start);
        }

        // Whether the two lie on one another there: the middle of what they share is one point.
        boolean meets(Piece o, int side) {
            int k = (Math.max(run.from + start, o.run.from + o.start) + Math.min(run.from + end, o.run.from + o.end)) / 2;
            return run.edge(j + side, k - run.from).distance(o.run.edge(o.j + 1 - side, k - o.run.from)) < SAME_POINT;
        }

        // Whether its line on that side ends in the very point the other's starts from.
        boolean endsOn(Piece o, int side) {
            return run.from + end == o.run.from + o.start && run.edge(j + side, end).distance(o.run.edge(o.j + 1 - side, o.start)) < SAME_POINT;
        }

        // Its line on that side is bent: its other one's section counts there too.
        void straighten(int side) {
            bent = side;
            quarter[side] = level(quarter[side], quarter[1 - side], run.facing());
        }
    }

    // A point moved along the facing to another's height.
    private static Vector3D level(Vector3D point, Vector3D other, Vector3D facing) {
        return point.add(other.subtract(point).dotProduct(facing), facing);
    }

    /**
     * Neighbouring columns share the points of the line between them, and once the wing has incidence or twist such a
     * line can be bent there, no longer the section of the strip beside it.
     *
     * <p>Where one's tail is the other's nose (a flap behind the end of a deeper wing), one of the two has its corner at
     * the other's height, a flap turned up or down to its strip: 5 degrees took a stall from 15 degrees to 0. Such a
     * strip is read from its other line alone.
     *
     * <p>Where the chord steps, the longer strip's nose or tail is the shorter one's too. Its quarter-chord point then lay
     * above or below its neighbour's, and the legs the two trail from there no longer cancelled, as if the wing were
     * slit: 5 degrees took a 4 to 2 block step's span efficiency from 0.99 to 0.85. So it takes its neighbour's height,
     * where the surfaces do meet; two as deep as each other (a swept staircase tilted by hand) meet halfway.
     */
    private static void joinColumns(List<Piece> pieces, int lastLine) {
        TreeMap<Integer, List<Piece>> first = new TreeMap<>(), last = new TreeMap<>();
        for (Piece p : pieces) {
            if (p.j == 0) {
                first.computeIfAbsent(p.run.column(), k -> new ArrayList<>()).add(p);
            }
            if (p.j == lastLine) {
                last.computeIfAbsent(p.run.column(), k -> new ArrayList<>()).add(p);
            }
        }
        last.forEach((column, here) -> {
            List<Piece> next = first.getOrDefault(column + 1, List.of());
            for (Piece a : here) {
                for (Piece b : next) {
                    if ((a.endsOn(b, 1) || b.endsOn(a, 0)) && Math.abs(a.run.facing().dotProduct(b.run.facing())) >= SAME_FACING) {
                        a.straighten(1);
                        b.straighten(0);
                    }
                }
            }
        });
        last.forEach((column, here) -> {
            List<Piece> next = first.getOrDefault(column + 1, List.of());
            for (Piece a : here) {
                Piece b = mostShared(a, next);
                if (b == null || mostShared(b, here) != a || !a.meets(b, 1)
                        || Math.abs(a.run.facing().dotProduct(b.run.facing())) < SAME_FACING) {
                    continue;
                }
                int longer = Integer.compare(a.end - a.start, b.end - b.start);
                Vector3D to = longer > 0 ? b.quarter[0] : longer < 0 ? a.quarter[1] : a.quarter[1].add(b.quarter[0]).scalarMultiply(0.5);
                if (longer >= 0) {
                    joinEnd(pieces, a, 1, to, lastLine + 1);
                }
                if (longer <= 0) {
                    joinEnd(pieces, b, 0, to, lastLine + 1);
                }
            }
        });
    }

    // Takes one end of a piece's quarter-chord line to a height. What its column stands off by, beyond the bend of the
    // line itself, is spread over the whole column: one strip an eighth of a block wide would bank up to 60 degrees.
    private static void joinEnd(List<Piece> pieces, Piece p, int side, Vector3D to, int lines) {
        Vector3D up = p.run.facing();
        if (Math.abs(to.subtract(p.quarter[side]).dotProduct(up)) < SAME_POINT) {
            return;
        }
        List<Piece> column = pieces.stream().filter(q -> q.run == p.run && q.start == p.start && q.end == p.end).toList();
        for (Piece beside : column) {
            if (beside.j == p.j + 1 - 2 * side) { // the line's height were it straight, from the two before it
                double off = to.subtract(beside.quarter[side].scalarMultiply(2).subtract(beside.quarter[1 - side])).dotProduct(up);
                for (Piece q : column) {
                    for (int s = 0; s < 2; s++) {
                        double part = (q.j + s) / (double) lines;
                        q.quarter[s] = q.quarter[s].add(off * (side == 1 ? part : 1 - part), up);
                    }
                }
                break;
            }
        }
        p.quarter[side] = level(p.quarter[side], to, up);
    }

    // Of some pieces the one that shares most of the chord with p; null if none does.
    private static Piece mostShared(Piece p, List<Piece> others) {
        Piece best = null;
        for (Piece o : others) {
            if (p.shared(o) > (best == null ? 0 : p.shared(best))) {
                best = o;
            }
        }
        return best;
    }

    // One chordwise run of patches facing one way: its chordwise lines joined, then cut into strips and elements.
    private static void cutRun(List<WingPatch> run, List<Piece> out) {
        int nc = run.get(0).chordPoints(), ns = run.get(0).spanPoints();
        int points = run.size() * (nc - 1) + 1;
        Vector3D[][] up = new Vector3D[points][ns];
        Vector3D[][] lo = new Vector3D[points][ns];
        Vector3D normal = run.get(0).normal();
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
        Run joined = new Run(run, run.get(0).chordIndex() * (nc - 1), up, lo);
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
                out.add(new Piece(joined, j, start, k));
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

    // The strip a piece makes, or null if it has no chord or width.
    private static Strip element(int wing, Piece piece) {
        Vector3D[][] up = piece.run.up, lo = piece.run.lo;
        Vector3D facing = piece.run.facing(), span = piece.run.patches.get(0).span();
        int j = piece.j, start = piece.start, end = piece.end;
        int n = end - start + 1;
        Vector3D[] mid = new Vector3D[n];
        Vector3D[] thick = new Vector3D[n];
        int ja = piece.bent == 0 ? j + 1 : j, jb = piece.bent == 1 ? j : j + 1; // the lines the section is read from
        for (int k = 0; k < n; k++) {
            Vector3D u = up[start + k][ja].add(up[start + k][jb]).scalarMultiply(0.5);
            Vector3D l = lo[start + k][ja].add(lo[start + k][jb]).scalarMultiply(0.5);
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
        Vector3D qa = piece.quarter[0], qb = piece.quarter[1];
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
        Vector3D leA = piece.run.edge(j, start), leB = piece.run.edge(j + 1, start);
        Vector3D teA = piece.run.edge(j, end), teB = piece.run.edge(j + 1, end);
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
        return new Strip(wing, le, te, qa, qb, cHat, nHat, sHat, chord, area / chord, Section.fromShape(x, z, t),
                piece.run.source(start), piece.run.source(end - 1));
    }
}
