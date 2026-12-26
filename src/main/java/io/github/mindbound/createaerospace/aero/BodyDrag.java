package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The drag of everything on a craft that isn't wing: density / 2 x {@code area} x speed^2, straight against its way through the air. It acts abreast of the center of mass:
 * how far {@code at}, the middle of all that drags, lies to a side of that, above or below turns the craft, how far ahead or behind doesn't. For the air pushes on front
 * faces along the body, not along its own way, so a body has no weathercock effect from its drag; what it has by its shape isn't in here.
 *
 * @param area m^2, with the drag coefficient in it
 */
public record BodyDrag(double area, Vector3D at) {

    public static final BodyDrag NONE = new BodyDrag(0, Vector3D.ZERO);

    /** What air loses at a flat front and behind a flat rear, together the drag coefficient of a long box. Hoerner has 0.8 to 1 for the two; how it is parted is an estimate. */
    static final double FRONT = 0.7, REAR = 0.2;
    /** A nose's skin that slants to the air's way by less than this doesn't make it break away. */
    private static final double FAIR = Math.pow(Math.sin(Math.toRadians(20)), 2);
    /** From so many degrees on air doesn't follow a skin that closes behind it, first a part of it and then none. */
    private static final double LEAVES = 15, LEFT = 30;
    /** Skin friction: as on one side of a wing, and a quarter more, as slender to stout bodies have 1.1 to 1.4 times that of a flat plate (Goetten 2021). */
    static final double RUB = 1.25 * SectionData.FRICTION / 2;
    /** An opening along a body drags as half of a wall half a block high across it, at each of its two ends half of that: Raymer's open cockpit. */
    static final double EDGE = 0.125;
    /** Rays to a block's width: one for each pixel, through its middle. */
    private static final int RAYS = 16;
    /** Closer than this is touching. */
    private static final double TOUCH = 1e-3;
    /** The share of a cell's face a block has to cover to close it. */
    private static final double MOST = 0.5;

    /**
     * A block's solid part, or one of several.
     *
     * @param free it has no drag here, and hides nothing behind it from the air, but closes what lies inside of it
     */
    public record Box(Vector3D min, Vector3D max, boolean free) {}

    /** A flat side of a hull: its unit normal points out, and {@code off} is how far along that it lies from the origin; {@code blunt}: it has no smooth skin. */
    public record Side(Vector3D normal, double off, boolean blunt) {}

    /**
     * A convex piece of a body, which hides all inside it.
     *
     * @param skin  whether a smooth skin is round it; else it counts as filled with blocks
     * @param wet   the area along which the air rubs
     * @param edges how wide the ends of its openings are, together, seen along the row
     */
    public record Hull(List<Side> sides, Vector3D min, Vector3D max, boolean skin, double wet, double edges) {
        /**
         * The piece between two outlines whose edges, one by one, run the same way.
         *
         * @param along a unit long, from the first to the second, square to both
         * @param open  the edges behind which the skin is open
         */
        public static Hull between(List<Vector3D> from, List<Vector3D> to, Vector3D along, boolean skin, Set<Integer> open, double edges) {
            Vector3D middle = Vector3D.ZERO, min = from.getFirst(), max = min;
            for (List<Vector3D> outline : List.of(from, to)) {
                for (Vector3D p : outline) {
                    middle = middle.add(0.5 / from.size(), p);
                    min = new Vector3D(Math.min(min.getX(), p.getX()), Math.min(min.getY(), p.getY()), Math.min(min.getZ(), p.getZ()));
                    max = new Vector3D(Math.max(max.getX(), p.getX()), Math.max(max.getY(), p.getY()), Math.max(max.getZ(), p.getZ()));
                }
            }
            List<Side> sides = new ArrayList<>(List.of(new Side(along.negate(), -along.dotProduct(from.getFirst()), true), new Side(along, along.dotProduct(to.getFirst()), true)));
            double wet = 0;
            for (int k = 0; k < from.size(); k++) {
                int m = (k + 1) % from.size();
                Vector3D a = from.get(k), square = to.get(m).subtract(a).crossProduct(to.get(k).subtract(from.get(m))).scalarMultiply(0.5);
                double area = square.getNorm();
                if (area > 1e-9) { // the top of a round body has no width
                    Vector3D out = square.scalarMultiply((a.subtract(middle).dotProduct(square) < 0 ? -1 : 1) / area);
                    sides.add(new Side(out, out.dotProduct(a), !skin || open.contains(k)));
                    wet += area;
                }
            }
            return new Hull(sides, min, max, skin, wet, edges);
        }

        boolean holds(Vector3D p) {
            return sides.stream().allMatch(s -> s.normal.dotProduct(p) <= s.off);
        }
    }

    /** How far aside of a center of mass it acts. */
    public Vector3D arm(Vector3D center, Vector3D wake) {
        Vector3D r = at.subtract(center);
        return r.subtract(r.dotProduct(wake), wake);
    }

    /** The drag of a craft's blocks and bodies in air that moves along {@code wake}, a horizontal axis. */
    public static BodyDrag of(List<Box> boxes, List<Hull> hulls, Vector3D wake) {
        return new Rays(wake, boxes, hulls).drag();
    }

    /** A stretch of a ray in something solid, and how much of a blunt face's drag it has where it begins and ends; {@code bare}: hoops without skin. */
    private record Stretch(double from, double to, double front, double rear, boolean bare) {}

    // Rays through the craft along the air's way; places are (along it, across, up).
    private static final class Rays {
        final Vector3D wake, across;
        double area;
        Vector3D at = Vector3D.ZERO;
        // of each cell with a block in it that drags: how much of its faces across, along and square to up it covers, seen along the air's way, from the side and from above
        final Map<List<Integer>, double[]> cells = new HashMap<>();
        final Set<List<Integer>> hidden = new HashSet<>();
        // in each line of cells across and up the first and the last one that closes it
        final Map<List<Integer>, int[]> sideways = new HashMap<>(), upward = new HashMap<>();
        final Map<List<Integer>, List<Box>> blocks = new HashMap<>();
        final Map<List<Integer>, List<Hull>> bodies = new HashMap<>();

        Rays(Vector3D wake, List<Box> boxes, List<Hull> hulls) {
            this.wake = wake;
            across = wake.crossProduct(Vector3D.PLUS_J);
            Map<List<Integer>, double[]> walls = new HashMap<>();
            for (Box b : boxes) {
                Box t = turned(b);
                Vector3D size = t.max.subtract(t.min);
                double[] faces = {size.getY() * size.getZ(), size.getX() * size.getZ(), size.getX() * size.getY()};
                List<Integer> cell = cell(t.min.add(t.max).scalarMultiply(0.5));
                walls.merge(cell, faces, Rays::sum);
                columns(t, blocks, t);
                if (!b.free) {
                    cells.merge(cell, faces, Rays::sum);
                }
            }
            for (Hull h : hulls) {
                Box t = turned(new Box(h.min, h.max, false));
                columns(t, bodies, h);
                List<Integer> a = cell(t.min), b = cell(t.max);
                for (int x = a.get(0); x <= b.get(0); x++) {
                    for (int y = a.get(1); y <= b.get(1); y++) {
                        for (int z = a.get(2); z <= b.get(2); z++) {
                            if (h.holds(back(x + 0.5, y + 0.5, z + 0.5))) {
                                hidden.add(List.of(x, y, z));
                            }
                        }
                    }
                }
                add(h.wet * RUB + (Math.abs(h.sides.getFirst().normal.dotProduct(wake)) > 0.5 ? h.edges * EDGE : 0), h.min.add(h.max).scalarMultiply(0.5));
            }
            hidden.forEach(c -> walls.put(c, new double[] {1, 1, 1}));
            walls.forEach((c, faces) -> {
                if (faces[1] >= MOST) {
                    widen(sideways, List.of(c.get(0), c.get(2)), c.get(1));
                }
                if (faces[2] >= MOST) {
                    widen(upward, List.of(c.get(0), c.get(1)), c.get(2));
                }
            });
        }

        BodyDrag drag() {
            cells.forEach((c, faces) -> { // blocks rub the air where nothing closes them in
                if (!hidden.contains(c)) {
                    add((outside(sideways, c.get(0), c.get(2), c.get(1)) * faces[1] + outside(upward, c.get(0), c.get(1), c.get(2)) * faces[2]) * RUB, back(c.get(0) + 0.5, c.get(1) + 0.5, c.get(2) + 0.5));
                }
            });
            Set<List<Integer>> all = new HashSet<>(blocks.keySet());
            all.addAll(bodies.keySet());
            for (List<Integer> c : all) {
                cast(c.get(0), c.get(1), blocks.getOrDefault(c, List.of()), bodies.getOrDefault(c, List.of()));
            }
            return area > 0 ? new BodyDrag(area, at.scalarMultiply(1 / area)) : NONE;
        }

        void add(double drag, Vector3D where) {
            area += drag;
            at = at.add(drag, where);
        }

        // the rays of one line of cells
        void cast(int y, int z, List<Box> boxes, List<Hull> hulls) {
            boolean plain = hulls.isEmpty() && boxes.stream().allMatch(b -> b.min.getY() <= y && b.max.getY() >= y + 1 && b.min.getZ() <= z && b.max.getZ() >= z + 1);
            int n = plain ? 1 : RAYS;
            Map<List<Object>, Double> known = new HashMap<>(); // most rays of a line ask the same, and a large hull takes long to answer
            for (int i = 0; i < n * n; i++) {
                double aside = y + (i / n + 0.5) / n, up = z + (i % n + 0.5) / n;
                List<Stretch> on = new ArrayList<>();
                List<Box> shut = new ArrayList<>(); // what fills a gap without a drag of its own
                for (Box b : boxes) {
                    if (aside >= b.min.getY() && aside < b.max.getY() && up >= b.min.getZ() && up < b.max.getZ()) { // one of its two edges, where both lie on rays, as a chain's do
                        if (b.free) {
                            shut.add(b);
                        } else {
                            on.add(new Stretch(b.min.getX(), b.max.getX(), 1, 1, false));
                        }
                    }
                }
                for (Hull h : hulls) {
                    Stretch s = through(h, back(0, aside, up));
                    if (s != null) {
                        on.add(s);
                    }
                }
                on.sort(Comparator.comparingDouble(Stretch::from));
                double before = 0;
                for (int first = 0, next; first < on.size(); first = next) { // those that touch are one
                    double to = on.get(first).to;
                    for (next = first + 1; next < on.size() && on.get(next).from <= to + TOUCH; next++) {
                        to = Math.max(to, on.get(next).to);
                    }
                    List<Stretch> piece = on.subList(first, next);
                    double end = to;
                    boolean bare = piece.stream().anyMatch(Stretch::bare); // a skin does no good where the air finds its way in behind it
                    double front = FRONT * (bare ? 1 : piece.stream().filter(s -> s.from <= piece.getFirst().from + TOUCH).mapToDouble(Stretch::front).max().orElse(0));
                    double rear = REAR * (bare ? 1 : piece.stream().filter(s -> s.to >= end - TOUCH).mapToDouble(Stretch::rear).max().orElse(0));
                    if (first > 0) { // it stands behind another one
                        double from = before, until = piece.getFirst().from;
                        front *= known.computeIfAbsent(List.of(from, until, shut), k -> shelter(from, until, y, z, shut));
                    }
                    if (next < on.size()) {
                        double until = on.get(next).from;
                        rear *= known.computeIfAbsent(List.of(end, until, shut), k -> shelter(end, until, y, z, shut));
                    }
                    add((front + rear) / (n * n), back((piece.getFirst().from + to) / 2, aside, up));
                    before = to;
                }
            }
        }

        // how much of its drag the face behind a gap still has, and the one before it, as the plates in a row of IS 875 (part 3, 1987), table 29: a stair's notch gives it none
        double shelter(double from, double to, int y, int z, List<Box> shut) {
            if (to - from < 1 - TOUCH) {
                return 0;
            }
            double open = open(from, to, y, z, shut);
            int x = (int) Math.floor(from - TOUCH);
            return open / (open + Math.min(run(x, y, z, 1), run(x, y, z, 2)));
        }

        // how many cells in a row are filled, through one of them and across (1) or up (2)
        int run(int x, int y, int z, int way) {
            int n = 1;
            for (int d = -1; d <= 1; d += 2) {
                for (int k = d; filled(x, way == 1 ? y + k : y, way == 2 ? z + k : z); k += d) {
                    n++;
                }
            }
            return n;
        }

        boolean filled(int x, int y, int z) {
            List<Integer> c = List.of(x, y, z);
            double[] f = cells.get(c);
            return hidden.contains(c) || f != null && Math.max(f[0], Math.max(f[1], f[2])) >= MOST;
        }

        // how long a line of cells is between two places for the air outside: a cell closed in on some of its four sides counts for less
        double open(double from, double to, int y, int z, List<Box> shut) {
            double sum = 0;
            for (int x = (int) Math.floor(from); x < to; x++) {
                double left = Math.min(to, x + 1) - Math.max(from, x);
                for (Box b : shut) {
                    left -= Math.max(0, Math.min(Math.min(to, x + 1), b.max.getX()) - Math.max(Math.max(from, x), b.min.getX()));
                }
                sum += Math.max(0, left) * (outside(sideways, x, z, y) + outside(upward, x, y, z)) / 4;
            }
            return sum;
        }

        // on how many of its two sides along a line of cells nothing closes a cell in
        static int outside(Map<List<Integer>, int[]> lines, int a, int b, int at) {
            int[] ends = lines.get(List.of(a, b));
            return ends == null ? 2 : (at <= ends[0] ? 1 : 0) + (at >= ends[1] ? 1 : 0);
        }

        private Stretch through(Hull h, Vector3D from) {
            double in = Double.NEGATIVE_INFINITY, out = Double.POSITIVE_INFINITY, front = 0, rear = 0;
            for (Side s : h.sides) {
                double slope = s.normal.dotProduct(wake), left = s.off - s.normal.dotProduct(from);
                if (Math.abs(slope) < 1e-9) {
                    if (left < TOUCH) { // beside it, or on the very side of a hoop an odd number of pixels wide, where the nose before it has nothing
                        return null;
                    }
                    continue;
                }
                // a ray along the edge between two sides has the worse of them, whichever comes first, or a body would drag otherwise than its mirror image
                double at = left / slope;
                if (slope > 0 && at < out + TOUCH) {
                    double share = s.blunt ? 1 : Math.clamp((Math.toDegrees(Math.asin(Math.min(1, slope))) - LEAVES) / (LEFT - LEAVES), 0, 1);
                    rear = at < out - TOUCH ? share : Math.max(rear, share);
                    out = Math.min(out, at);
                } else if (slope < 0 && at > in - TOUCH) {
                    double share = s.blunt ? 1 : Math.max(0, (slope * slope - FAIR) / (1 - FAIR));
                    front = at > in + TOUCH ? share : Math.max(front, share);
                    in = Math.max(in, at);
                }
            }
            return out > in + TOUCH ? new Stretch(in, out, front, rear, !h.skin) : null;
        }

        // ---- places ----

        Box turned(Box b) {
            Vector3D p = turned(b.min), q = turned(b.max);
            return new Box(new Vector3D(Math.min(p.getX(), q.getX()), Math.min(p.getY(), q.getY()), Math.min(p.getZ(), q.getZ())),
                    new Vector3D(Math.max(p.getX(), q.getX()), Math.max(p.getY(), q.getY()), Math.max(p.getZ(), q.getZ())), b.free);
        }

        Vector3D turned(Vector3D p) {
            return new Vector3D(p.dotProduct(wake), p.dotProduct(across), p.getY());
        }

        Vector3D back(double x, double y, double z) {
            return new Vector3D(x, wake, y, across, z, Vector3D.PLUS_J);
        }

        static List<Integer> cell(Vector3D p) {
            return List.of((int) Math.floor(p.getX()), (int) Math.floor(p.getY()), (int) Math.floor(p.getZ()));
        }

        static double[] sum(double[] a, double[] b) {
            return new double[] {Math.min(1, a[0] + b[0]), Math.min(1, a[1] + b[1]), Math.min(1, a[2] + b[2])};
        }

        static <T> void columns(Box b, Map<List<Integer>, List<T>> all, T what) {
            for (int y = (int) Math.floor(b.min.getY() + TOUCH); y < b.max.getY() - TOUCH; y++) {
                for (int z = (int) Math.floor(b.min.getZ() + TOUCH); z < b.max.getZ() - TOUCH; z++) {
                    all.computeIfAbsent(List.of(y, z), k -> new ArrayList<>()).add(what);
                }
            }
        }

        static void widen(Map<List<Integer>, int[]> lines, List<Integer> line, int to) {
            int[] ends = lines.computeIfAbsent(line, k -> new int[] {to, to});
            ends[0] = Math.min(ends[0], to);
            ends[1] = Math.max(ends[1], to);
        }
    }
}
