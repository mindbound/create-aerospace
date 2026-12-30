package io.github.mindbound.createaerospace.airframe;

import org.jetbrains.annotations.Nullable;

import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * A flat piece of texture in space, 16 pixels to the block and never stretched: a place in it is {@code o + u * eu + v * ev}, and a polygon in u and v says how much of
 * it is there. What airframes draw is made of these; x, y and z are a body's own (to the right, up from the row's bottom, along the row).
 */
public record Sheet(Vector3d o, Vector3d eu, Vector3d ev, List<double[]> polygon) {

    /** One tile of the texture: where the whole texture would begin, and the part of the polygon in it. */
    public record Tile(double u, double v, List<double[]> polygon) {}

    public static Sheet of(Vector3d o, Vector3d eu, Vector3d ev, List<Vector3d> points) {
        return new Sheet(o, eu, ev, points.stream().map(p -> {
            Vector3d r = new Vector3d(p).sub(o);
            return new double[] {r.dot(eu), r.dot(ev)};
        }).toList());
    }

    public Vector3d at(double u, double v) {
        return new Vector3d(eu).mul(u).add(new Vector3d(ev).mul(v)).add(o);
    }

    /** Its corners, counterclockwise seen from outside. */
    public List<Vector3d> corners() {
        double area = 0;
        for (int k = 0; k < polygon.size(); k++) {
            double[] a = polygon.get(k), b = polygon.get((k + 1) % polygon.size());
            area += a[0] * b[1] - b[0] * a[1];
        }
        List<Vector3d> out = polygon.stream().map(p -> at(p[0], p[1])).toList();
        return area < 0 ? out.reversed() : out;
    }

    /** From its texture's start to its end along the row, for one that begins with a strip's edge. */
    double length() {
        return polygon.stream().mapToDouble(p -> p[0]).max().orElse(0);
    }

    /** Another polygon in its plane, on the same texture. */
    Sheet with(List<Vector3d> points) {
        return of(o, eu, ev, points);
    }

    /** The part of it between two places along its texture's u, which keep their texture. */
    Sheet cutAlong(double from, double to) {
        return new Sheet(o, eu, ev, cut(cut(polygon, 0, from, 1), 0, to, -1));
    }

    /** How far along a ray it is met, from either side; NaN: the ray passes it. */
    public double meet(Vector3d eye, Vector3d way) {
        return meet(eye, way, 0);
    }

    /** {@code beside}: so far past its edges it is still met. */
    public double meet(Vector3d eye, Vector3d way, double beside) {
        Vector3d n = new Vector3d(eu).cross(ev);
        double t = new Vector3d(o).sub(eye).dot(n) / way.dot(n);
        if (!(t >= 0) || t > 1e6) {
            return Double.NaN;
        }
        Vector3d p = new Vector3d(way).mul(t).add(eye).sub(o);
        double u = p.dot(eu), v = p.dot(ev);
        int left = 0, right = 0, low = 0, high = 0, near = 0, far = 0;
        for (int i = 0; i < polygon.size(); i++) {
            double[] a = polygon.get(i), b = polygon.get((i + 1) % polygon.size());
            double side = (b[0] - a[0]) * (v - a[1]) - (b[1] - a[1]) * (u - a[0]), over = beside * Math.hypot(b[0] - a[0], b[1] - a[1]);
            left += side > over ? 1 : 0;
            right += side < -over ? 1 : 0;
            low |= u >= a[0] - beside ? 1 : 0;
            high |= u <= a[0] + beside ? 1 : 0;
            near |= v >= a[1] - beside ? 1 : 0;
            far |= v <= a[1] + beside ? 1 : 0;
        }
        // past the point of a sliver both its long edges are near
        return (left == 0 || right == 0) && (beside == 0 || (low & high & near & far) == 1) ? t : Double.NaN;
    }

    /** Cut along the texture's own grid, one tile to the block; {@code edge}: so much of the texture is left out all round, and the tiles are smaller by it. */
    public List<Tile> tiles(double edge) {
        double size = 1 - 2 * edge;
        double[] low = {Double.MAX_VALUE, Double.MAX_VALUE}, high = {-Double.MAX_VALUE, -Double.MAX_VALUE};
        for (double[] p : polygon) {
            for (int k = 0; k < 2; k++) {
                low[k] = Math.min(low[k], p[k]);
                high[k] = Math.max(high[k], p[k]);
            }
        }
        List<Tile> out = new ArrayList<>();
        for (int i = (int) Math.floor((low[0] - edge) / size + 1e-6); i < (high[0] - edge) / size - 1e-6; i++) {
            for (int j = (int) Math.floor((low[1] - edge) / size + 1e-6); j < (high[1] - edge) / size - 1e-6; j++) {
                double u = i * size, v = j * size;
                List<double[]> p = cut(cut(cut(cut(polygon, 0, u + edge, 1), 0, u + 1 - edge, -1), 1, v + edge, 1), 1, v + 1 - edge, -1);
                if (p.size() >= 3) {
                    out.add(new Tile(u, v, p));
                }
            }
        }
        return out;
    }

    /** What of it lies over ({@code keep} 1) or under (-1) a value of x, y or z: axis 0, 1 or 2. Null: nothing. */
    public @Nullable Sheet part(int axis, double at, int keep) {
        double from = o.get(axis), u = eu.get(axis), v = ev.get(axis);
        List<double[]> p = cut(polygon, q -> (from + q[0] * u + q[1] * v - at) * keep);
        return p.size() < 3 ? null : new Sheet(o, eu, ev, p);
    }

    /** What of a convex polygon lies over ({@code keep} 1) or under (-1) a value of one of its coordinates. */
    static List<double[]> cut(List<double[]> polygon, int axis, double at, int keep) {
        return cut(polygon, p -> (p[axis] - at) * keep);
    }

    private static List<double[]> cut(List<double[]> polygon, ToDoubleFunction<double[]> over) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < polygon.size(); i++) {
            double[] a = polygon.get(i), b = polygon.get((i + 1) % polygon.size());
            double da = over.applyAsDouble(a), db = over.applyAsDouble(b);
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
    public static @Nullable Sheet strip(double[] a0, double[] a1, double z0, double[] b0, double[] b1, double z1) {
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
    public static @Nullable Sheet ring(double[] a, double[] b, double[] c, double[] d, double z) {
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

    /** The four sides and two ends of a bar {@code thick} blocks thick along the line from p to q, cut off square to the row at two places along it; the grain runs along it. */
    public static List<Sheet> bar(Vector3d p, Vector3d q, double thick, double fromZ, double toZ) {
        Vector3d d = new Vector3d(q).sub(p);
        if (Math.abs(d.z) < 0.01 || Math.abs(toZ - fromZ) < 0.01) {
            return List.of();
        }
        d.normalize();
        Vector3d x = new Vector3d(d).cross(Math.abs(d.y) > 0.9 ? new Vector3d(1, 0, 0) : new Vector3d(0, 1, 0)).normalize(), y = new Vector3d(x).cross(d).normalize();
        double h = thick / 2;
        List<Sheet> out = new ArrayList<>();
        List<Vector3d> first = new ArrayList<>(), last = new ArrayList<>();
        for (Vector3d[] n : new Vector3d[][] {{x, y}, {y, new Vector3d(x).negate()}, {new Vector3d(x).negate(), new Vector3d(y).negate()}, {new Vector3d(y).negate(), x}}) {
            Vector3d side = new Vector3d(p).add(new Vector3d(n[0]).mul(h)), a = new Vector3d(n[1]).mul(-h).add(side), b = new Vector3d(n[1]).mul(h).add(side);
            first.add(cross(a, d, fromZ));
            last.add(cross(a, d, toZ));
            out.add(of(side.sub(new Vector3d(n[1]).mul(0.5)), n[1], d, List.of(first.getLast(), last.getLast(), cross(b, d, toZ), cross(b, d, fromZ)))); // the texture's middle on the bar's
        }
        for (List<Vector3d> end : List.of(first, last)) {
            out.add(of(cross(p, d, end.getFirst().z).sub(0.5, 0.5, 0), new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), end));
        }
        return out;
    }

    private static Vector3d cross(Vector3d p, Vector3d d, double z) {
        return new Vector3d(d).mul((z - p.z) / d.z).add(p);
    }
}
