package io.github.mindbound.createaerospace.airframe.client;

import org.jetbrains.annotations.Nullable;

import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * A flat piece of texture in space, 16 pixels to the block and never stretched: a place in it is {@code o + u * eu + v * ev}, and a polygon in u and v says how much of
 * it is there. What airframes draw is made of these; x, y and z are a body's own (to the right, up from the row's bottom, along the row).
 */
record Sheet(Vector3d o, Vector3d eu, Vector3d ev, List<double[]> polygon) {

    /** One tile of the texture: its corner, and the part of the polygon in it. */
    record Tile(double u, double v, List<double[]> polygon) {}

    static Sheet of(Vector3d o, Vector3d eu, Vector3d ev, List<Vector3d> points) {
        return new Sheet(o, eu, ev, points.stream().map(p -> {
            Vector3d r = new Vector3d(p).sub(o);
            return new double[] {r.dot(eu), r.dot(ev)};
        }).toList());
    }

    Vector3d at(double u, double v) {
        return new Vector3d(eu).mul(u).add(new Vector3d(ev).mul(v)).add(o);
    }

    /** Cut along the texture's own grid, one tile to the block. */
    List<Tile> tiles() {
        double[] low = {Double.MAX_VALUE, Double.MAX_VALUE}, high = {-Double.MAX_VALUE, -Double.MAX_VALUE};
        for (double[] p : polygon) {
            for (int k = 0; k < 2; k++) {
                low[k] = Math.min(low[k], p[k]);
                high[k] = Math.max(high[k], p[k]);
            }
        }
        List<Tile> out = new ArrayList<>();
        for (int i = (int) Math.floor(low[0] + 1e-6); i < high[0] - 1e-6; i++) {
            for (int j = (int) Math.floor(low[1] + 1e-6); j < high[1] - 1e-6; j++) {
                List<double[]> p = cut(cut(cut(cut(polygon, 0, i, 1), 0, i + 1, -1), 1, j, 1), 1, j + 1, -1);
                if (p.size() >= 3) {
                    out.add(new Tile(i, j, p));
                }
            }
        }
        return out;
    }

    /** What of a convex polygon lies over ({@code keep} 1) or under (-1) a value of one of its coordinates. */
    static List<double[]> cut(List<double[]> polygon, int axis, double at, int keep) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < polygon.size(); i++) {
            double[] a = polygon.get(i), b = polygon.get((i + 1) % polygon.size());
            double da = (a[axis] - at) * keep, db = (b[axis] - at) * keep;
            if (da >= -1e-9) {
                out.add(a);
            }
            if (da > 1e-9 && db < -1e-9 || da < -1e-9 && db > 1e-9) {
                double t = da / (da - db);
                out.add(new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t});
            }
        }
        return out;
    }

    /** A strip from the edge a0 a1 at z0 to the edge b0 b1 at z1, which points the same way; the texture's u runs along it. Null: it has no width. */
    static @Nullable Sheet strip(double[] a0, double[] a1, double z0, double[] b0, double[] b1, double z1) {
        Vector3d a = new Vector3d(a0[0], a0[1], z0), b = new Vector3d(a1[0], a1[1], z0), c = new Vector3d(b1[0], b1[1], z1), d = new Vector3d(b0[0], b0[1], z1);
        Vector3d e = new Vector3d(b).sub(a);
        if (e.length() < 1e-6) {
            e = new Vector3d(c).sub(d);
        }
        if (e.length() < 1e-6) {
            return null;
        }
        e.normalize();
        Vector3d from = new Vector3d(a).add(b).mul(0.5), along = new Vector3d(c).add(d).mul(0.5).sub(from);
        along.sub(new Vector3d(e).mul(along.dot(e))).normalize();
        return of(from.sub(new Vector3d(e).mul(0.5)), along, e, List.of(a, b, c, d));
    }

    /** The flat piece of a ring at z between its outer edge a b and its inner one c d, the grain along the edge. Null: the edge is a point. */
    static @Nullable Sheet ring(double[] a, double[] b, double[] c, double[] d, double z) {
        Vector3d p = new Vector3d(a[0], a[1], z), e = new Vector3d(b[0], b[1], z).sub(p);
        if (e.length() < 1e-6) {
            return null;
        }
        Vector3d in = new Vector3d(0, 0, 1).cross(e.normalize());
        if (new Vector3d(c[0], c[1], z).sub(p).dot(in) < 0) {
            in.negate();
        }
        return of(new Vector3d(p).sub(new Vector3d(in).mul(7 / 16.0)), in, e, List.of(p, new Vector3d(b[0], b[1], z), new Vector3d(d[0], d[1], z), new Vector3d(c[0], c[1], z)));
    }

    /** The four sides of a bar {@code thick} blocks thick along the line from p to q, from one share of its length to another; the grain runs along it. */
    static List<Sheet> bar(Vector3d p, Vector3d q, double thick, double from, double to) {
        Vector3d d = new Vector3d(q).sub(p);
        double l = d.length();
        if (l < 0.02) {
            return List.of();
        }
        d.normalize();
        Vector3d x = new Vector3d(d).cross(Math.abs(d.y) > 0.9 ? new Vector3d(1, 0, 0) : new Vector3d(0, 1, 0)).normalize(), y = new Vector3d(x).cross(d).normalize();
        double h = thick / 2;
        List<Sheet> out = new ArrayList<>();
        for (Vector3d[] n : new Vector3d[][] {{x, y}, {y, x}, {new Vector3d(x).negate(), y}, {new Vector3d(y).negate(), x}}) {
            Vector3d o = new Vector3d(p).add(new Vector3d(n[0]).mul(h)).sub(new Vector3d(n[1]).mul(0.5)); // the texture's middle on the bar's
            out.add(new Sheet(o, n[1], d, List.of(new double[] {0.5 - h, from * l}, new double[] {0.5 - h, to * l}, new double[] {0.5 + h, to * l}, new double[] {0.5 + h, from * l})));
        }
        return out;
    }
}
