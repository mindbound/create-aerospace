package io.github.mindbound.createaerospace.wing;

import io.github.mindbound.createaerospace.aero.Airfoil;
import io.github.mindbound.createaerospace.aero.Strips;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * A design laid onto the main wing's panels: the new design layer of each panel (hand-edit offsets stay as they are),
 * worked out point by point over the wing so that every panel sharing a point gets the same value, on the client for a
 * preview and on the server to apply it (the same code on the same kind of snapshot, so the two agree).
 *
 * <p>The wing's frame: chord coordinate x along the flight, downstream, in blocks, with a panel's cell from
 * {@link WingAssembly#front} to front + 1; span coordinate along the layer's span axis (positive), the cell from its
 * coordinate to + 1. The design sits on an anchor the panels give: its centreline in the middle of the main wing's
 * span, its x = 0 at the leading side of the cells nearest the centreline. Lattice positions, which a design never
 * moves (it moves edges within half a block), so applying a design leaves its anchor where it was.
 *
 * <p>Each edge point of a main-wing panel moves along the chord (on the leading and trailing sides of a panel) or the
 * span (on its sides), as its role says: the leading edge of a run of panels along the chord goes to the design's
 * leading edge, the trailing edge to its trailing edge, the edges between evenly between the two as reached; a tip
 * (the outermost column on either side, across every layer) to the design's half span; other sides stay. A point the
 * panels holding it disagree about (a step in a stepped or staircase outline, panels facing up and down meeting) is
 * held where it is, and so is every point of a panel outside the design, or next to a panel the snapshot leaves out.
 * Every value is held to what the edit service allows (half a block either way, reaching out of a cell only into a
 * free one and only so far, the shortest chord and span, no folded cell): a panel whose result would break a rule is
 * held as it is whole, and its neighbours are worked out again.
 *
 * <p>A design with a section lays it onto the heights of every point of the main wing's panels as well (the hand-edit
 * offsets on top), the way {@link Strips} reads them back: each run of panels along the chord in one layer and column
 * (one element: a slot or a hole starts another) gets on each of its spanwise grid lines the whole section the design
 * has there, over the line's own chord as the planform shows it, turned about its quarter chord by the angle there. The
 * quarter chord lies at the block's middle, lifted by the dihedral: on top of steps the player built in blocks, or, in
 * a smooth design, on one line through them ({@link Levels}). A line out of the panels' reach is held as near to it as
 * the section fits, and its panels are marked held. A point two runs share (a step in the planform) takes the run it
 * is nearest the end of (its leading edge first), so every run's nose stays closed. A run whose section fits at no
 * height, or not with its hand edits on top, keeps its heights whole, as does one with a panel outside the design; if
 * that would leave it a step away from a lifted neighbour, the design is refused.
 *
 * <p>A fin is laid the same way, by turning the craft onto its left side ({@link Frame}): the height becomes the place
 * across the span and the distance to the right the height, so the fin lies there as a wing. It has one side only, from
 * its root: the end the design says ({@link WingDesign#side}), for a new one the end nearer what the fin touches.
 */
public final class WingDesignSampler {

    private WingDesignSampler() {}

    private static final int SCALE = AeroPanelShape.SCALE;
    private static final int STEP = SCALE / AeroPanelShape.CELLS; // one grid step, raw
    private static final int N = AeroPanelShape.CELLS;

    /** How a main-wing panel came out: as designed, held short by a limit, held as it was, or outside the design. */
    public enum Mark { INSIDE, HELD, PINNED, OUTSIDE }

    /**
     * Where the design sits: the centreline's span coordinate and the chord coordinate of its x = 0. {@code side} is 0 for a
     * wing, both sides of the centreline; for a fin, whose centreline is its root's end, 1 up from it or -1 down.
     */
    public record Anchor(double centre, int front, Direction span, int side) {
        /** The halves the design is laid on, each a sign along {@code span}. */
        public int[] sides() {
            return side == 0 ? new int[] {-1, 1} : new int[] {side};
        }
    }

    /**
     * @param designs   each changed panel's new design layer, by its index in the snapshot
     * @param marks     each panel's mark (null for panels not in the main wing)
     * @param placeHere cells inside the design (by their position relative to the snapshot's origin, in the main
     *                  wing's most common layer) that hold no panel of it, gaps between its halves left out
     * @param refusal   why the design can't be applied here, or null
     * @param heightsKept the main panels (not outside the design) whose run keeps its heights: the section isn't
     *                  laid on them
     * @param handShaped the main panels the section is laid on that have hand-edited heights, which stay on top
     * @param pointsKept the main panels the section is laid on with some points keeping their heights (beside a run
     *                   that keeps its own)
     * @param levels     how the wing steps from layer to layer, or null with no wing
     */
    public record Result(Map<Integer, AeroPanelLayer> designs, Mark[] marks, @Nullable Anchor anchor, List<BlockPos> placeHere,
                         @Nullable String refusal, int heightsKept, int handShaped, int pointsKept, @Nullable Levels levels) {
        public int count(Mark mark) {
            int n = 0;
            for (Mark m : marks) {
                n += m == mark ? 1 : 0;
            }
            return n;
        }
    }

    /**
     * How the main wing steps from layer to layer: its root's layer, how many layers above it each column's main run
     * lies (the wing itself, not its flaps and slats), and the one dihedral (degrees) whose line misses the columns'
     * middles by the least, NaN if that is more than {@link #MOST_MISS}.
     */
    public record Levels(int root, TreeMap<Integer, Integer> steps, double fit) {
        /** In blocks: a panel reaches a block either way from its middle, less half a thin section. */
        static final double MOST_MISS = 0.85;

        public boolean stepped() {
            return steps.values().stream().anyMatch(v -> v != 0);
        }

        /** The step of the column a point at {@code s} along the span axis lies in, or of the nearest one inboard. */
        public int at(double s, double centre) {
            Map.Entry<Integer, Integer> e = s >= centre ? steps.floorEntry((int) Math.ceil(s) - 1) : steps.ceilingEntry((int) Math.floor(s));
            return e == null ? 0 : e.getValue();
        }
    }

    /**
     * Why the snapshot's main wing can't be changed through it, or null: a craft cut short, or a wing reaching past it
     * (also asked before clearing a surface's hand-shaped heights).
     */
    public static @Nullable String reachRefusal(WingPanels.Snapshot snapshot, WingAssembly.Layout layout) {
        if (layout.reference() < 0) {
            return "there is no such wing here";
        }
        if (snapshot.truncated()) {
            return "the craft has more panels than the diagram reaches";
        }
        return new Frame(snapshot, layout, 0).reachesPast()
                ? "the wing goes on past the diagram's reach, or next to it are panels from a newer Aerospace" : null;
    }

    /**
     * Which way the wing to design grows from its root, by what it touches: 0 both ways (or none), a fin 1 up or -1 down
     * ({@link Anchor#side}).
     */
    public static int rootSide(WingPanels.Snapshot snapshot, WingAssembly.Layout layout) {
        return layout.isUpright(snapshot.panels(), layout.reference()) ? new Frame(snapshot, layout, 0).anchor.side() : 0;
    }

    /** The way a design's heights go up: up, or for a fin the craft's right. */
    public static Vector3D up(Anchor a, Direction wake) {
        return a.side() == 0 ? WingAssembly.UP : WingAssembly.vector(WingAssembly.right(wake));
    }

    /** The design laid onto the snapshot's main wing (layout from {@link WingAssembly#layout} for the same panels). */
    public static Result sample(WingPanels.Snapshot snapshot, WingAssembly.Layout layout, WingDesign design) {
        List<WingPanels.Panel> panels = snapshot.panels();
        Mark[] marks = new Mark[panels.size()];
        String refusal = reachRefusal(snapshot, layout);
        if (layout.reference() < 0) {
            return new Result(Map.of(), marks, null, List.of(), refusal, 0, 0, 0, null);
        }
        Frame f = new Frame(snapshot, layout, design.side());
        Anchor anchor = f.anchor;
        if (refusal == null && design.upright() != f.upright) {
            refusal = design.upright() ? "the design is a fin's, and this is a wing" : "the design is a wing's, and this is a fin";
        }
        if (refusal != null) {
            return new Result(Map.of(), marks, anchor, List.of(), refusal, 0, 0, 0, f.levels);
        }
        Set<Integer> held = new HashSet<>();
        for (int p : f.main) {
            marks[p] = outside(f, design, p) ? Mark.OUTSIDE : Mark.INSIDE;
            if (marks[p] == Mark.OUTSIDE) {
                held.add(p);
            }
        }
        Map<Integer, AeroPanelLayer> designs;
        Map<Long, Point> points;
        boolean[] clamped = new boolean[panels.size()];
        while (true) {
            java.util.Arrays.fill(clamped, false);
            points = f.points(held);
            designs = f.place(points, design, clamped);
            List<Integer> failed = f.verify(designs, points);
            if (failed.isEmpty()) {
                break;
            }
            held.addAll(failed);
        }
        // held short: a limit stopped a point, or a point stays where it is (a step, a seam, a held neighbour)
        for (Point pt : points.values()) {
            if (pt.held) {
                for (Entry en : pt.entries) {
                    clamped[en.panel()] = true;
                }
            }
        }
        Laid laid = design.section() == null ? new Laid(0, 0, 0, 0, false) : f.heights(designs, design, marks, clamped);
        for (int p : f.main) {
            if (marks[p] == Mark.INSIDE && held.contains(p)) {
                marks[p] = Mark.PINNED;
            } else if (marks[p] == Mark.INSIDE && clamped[p]) {
                marks[p] = Mark.HELD;
            }
        }
        if (laid.torn() > 0) {
            return new Result(Map.of(), marks, anchor, List.of(), laid.torn() + (laid.deep()
                    ? " panels have no room for the section, too deep or turned too far: less angle, a thinner section or a shorter chord"
                    : " panels keep their heights and would stand a step off the rest: extend the design over them, or clear their hand heights"),
                    0, 0, 0, f.levels);
        }
        return new Result(designs, marks, anchor, f.placeHere(design), null, laid.kept(), laid.hand(), laid.points(), f.levels);
    }

    /**
     * What the section left: panels keeping their heights, hand-shaped ones, ones with points kept, ones torn off (some
     * {@code deep}: the section fits them at no height).
     */
    private record Laid(int kept, int hand, int points, int torn, boolean deep) {}

    /**
     * The design the main wing has now, from its design layers: a station at every spanwise line of its panels (the
     * block faces, and the centreline where it runs through a block), two close together where the chord steps, flat
     * across a gap at the centre, and none where it would lie on the straight line between its neighbours; the
     * stations' edges the wing's first and last edges across every layer, both halves together. So laying it again
     * changes nothing on a wing the same on both sides whose edges run straight across each block (a design held short
     * inside a block, or a hand-shaped design layer, can bend them; those bends are straightened). More stations than a
     * design holds: one straight segment from the root to the tips. Null with no main wing, or one too large for a design ({@link WingDesign#LIMIT}).
     */
    public static @Nullable WingDesign asBuilt(WingPanels.Snapshot snapshot, WingAssembly.Layout layout) {
        return asBuilt(snapshot, layout, 0);
    }

    /** The same, a fin read from the end {@code side} says (0: the one {@link #rootSide} finds). */
    public static @Nullable WingDesign asBuilt(WingPanels.Snapshot snapshot, WingAssembly.Layout layout, int side) {
        if (layout.reference() < 0) {
            return null;
        }
        Frame f = new Frame(snapshot, layout, side);
        double c = f.anchor.centre();
        // each line, by its eighths out from the centreline: {le, te, y} of the panels inboard of it and outboard
        TreeMap<Long, double[]> inner = new TreeMap<>(), outer = new TreeMap<>();
        for (int p : f.main) {
            AeroPanelShape shape = AeroPanelShape.resolve(snapshot.panels().get(p).data().design(), AeroPanelLayer.ZERO);
            double mid = f.span[p] + 0.5;
            for (int b : new int[] {0, N / 2, N}) {
                double s = f.span[p] + b / (double) N;
                if (b == N / 2 && Math.abs(s - c) > 1e-9) {
                    continue; // a block's middle only where the centreline runs through it
                }
                long y8 = Math.round(Math.abs(s - c) * N);
                boolean inboard = b == N / 2 || Math.abs(mid - c) < Math.abs(s - c);
                double[] e = (inboard ? inner : outer).computeIfAbsent(y8, k -> new double[] {Double.MAX_VALUE, -Double.MAX_VALUE, 0});
                for (int a : new int[] {0, N}) { // the root's line stays the root's, wherever a fin's edge there lies
                    e[2] = y8 == 0 ? 0 : Math.max(e[2], Math.abs(f.spanAt(p, shape, a, b) - c));
                }
                e[0] = Math.min(e[0], f.chordAt(p, shape, 0, b) - f.anchor.front());
                e[1] = Math.max(e[1], f.chordAt(p, shape, N, b) - f.anchor.front());
            }
        }
        TreeSet<Long> lines = new TreeSet<>(inner.keySet());
        lines.addAll(outer.keySet());
        List<WingDesign.Station> st = new ArrayList<>();
        double firstY = 0;
        for (long y8 : lines) {
            double[] in = inner.get(y8), out = outer.get(y8);
            if (st.isEmpty() && y8 > 0) {
                double[] first = out != null ? out : in; // a gap at the centre: flat across it
                firstY = first[2];
                st.add(new WingDesign.Station(0, first[0], first[1]));
            }
            if (in == null || out == null || Math.abs(in[0] - out[0]) <= 1e-9 && Math.abs(in[1] - out[1]) <= 1e-9) {
                double[] e = in == null ? out : in;
                st.add(new WingDesign.Station(e[2], e[0], e[1]));
                continue;
            }
            // a step: on its line each edge is the wider side's, whose panels end there; the narrower one's comes just beside it
            double le = Math.min(in[0], out[0]), te = Math.max(in[1], out[1]);
            if (le < in[0] || te > in[1]) {
                st.add(new WingDesign.Station(in[2] - WingDesign.STEP_GAP, in[0], in[1]));
            }
            st.add(new WingDesign.Station(in[2], le, te));
            if (le < out[0] || te > out[1]) {
                st.add(new WingDesign.Station(in[2] + WingDesign.STEP_GAP, out[0], out[1]));
            }
        }
        // a station on the straight line between its neighbours says nothing (within the rounding of the panels' own
        // values: a design laid onto them was rounded to their step at every point)
        double tolerance = 1.5 / SCALE;
        for (int k = st.size() - 2; k >= 1; k--) {
            WingDesign.Station a = st.get(k - 1), m = st.get(k), b = st.get(k + 1);
            double t = (m.y() - a.y()) / (b.y() - a.y());
            if (Math.abs(a.le() + (b.le() - a.le()) * t - m.le()) < tolerance && Math.abs(a.te() + (b.te() - a.te()) * t - m.te()) < tolerance) {
                st.remove(k);
            }
        }
        if (st.size() > WingDesign.MAX_STATIONS) {
            // one segment, its root drawn back to the centreline from the first line read (a gap at the centre)
            WingDesign.Station root = firstY > 0 && Math.abs(st.get(1).y() - firstY) < 1e-3 ? st.get(1) : st.getFirst();
            WingDesign.Station tip = st.getLast();
            double r = root.y(), k = r / (tip.y() - r);
            st = List.of(new WingDesign.Station(0, root.le() - (tip.le() - root.le()) * k, root.te() - (tip.te() - root.te()) * k), tip);
        }
        if (st.size() < WingDesign.MIN_STATIONS || WingDesign.problem(st) != null) {
            return null;
        }
        return new WingDesign(st).withSide(f.anchor.side());
    }

    /** The snapshot with the result's designs in place (hand edits kept): what the panels would be after applying. */
    public static WingPanels.Snapshot applied(WingPanels.Snapshot snapshot, Result result) {
        List<WingPanels.Panel> out = new ArrayList<>(snapshot.panels());
        result.designs().forEach((p, layer) -> {
            WingPanels.Panel panel = out.get(p);
            out.set(p, new WingPanels.Panel(panel.rel(), panel.axes(), panel.data().withDesign(layer)));
        });
        return new WingPanels.Snapshot(snapshot.origin(), snapshot.craft(), List.copyOf(out), snapshot.keptData(),
                snapshot.truncated(), snapshot.cells(), snapshot.out(), snapshot.held());
    }

    /** A design point (half +-1, y out from the centreline, x behind the anchor) in the snapshot's frame, at height 0. */
    public static Vector3D point(Anchor a, Direction wake, int half, double y, double x) {
        double sign = wake.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
        return along(wake.getAxis(), sign * (a.front() + x)).add(along(a.span().getAxis(), a.centre() + half * y));
    }

    /** {span offset from the centreline, x behind the anchor} of a point in the snapshot's frame. */
    public static double[] coords(Anchor a, Direction wake, Vector3D q) {
        double sign = wake.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
        return new double[] {component(q, a.span().getAxis()) - a.centre(), sign * component(q, wake.getAxis()) - a.front()};
    }

    private static Vector3D along(Direction.Axis axis, double v) {
        return switch (axis) {
            case X -> new Vector3D(v, 0, 0);
            case Y -> new Vector3D(0, v, 0);
            case Z -> new Vector3D(0, 0, v);
        };
    }

    private static double component(Vector3D q, Direction.Axis axis) {
        return switch (axis) {
            case X -> q.getX();
            case Y -> q.getY();
            case Z -> q.getZ();
        };
    }

    // A panel whose cell lies wholly beyond the design and half a block more: it keeps its shape.
    private static boolean outside(Frame f, WingDesign design, int p) {
        double c = f.anchor.centre();
        double near = Math.min(Math.abs(f.span[p] - c), Math.abs(f.span[p] + 1 - c));
        if (f.span[p] < c && f.span[p] + 1 > c) {
            near = 0;
        }
        if (near > design.halfSpan() + 0.5) {
            return true;
        }
        for (double t : new double[] {0, 0.5, 1}) {
            double[] edges = design.at(f.span[p] + t - c);
            double le = f.anchor.front() + edges[0] - 0.5, te = f.anchor.front() + edges[1] + 0.5;
            if (f.front[p] + 1 > le && f.front[p] < te) {
                return false;
            }
        }
        return true;
    }

    // ---- the frame and the points ------------------------------------------------------------------------------------

    private enum Role { LE, TE, INTERNAL, TIP_LOW, TIP_HIGH, FIXED }

    /** One holder's view of a point: the panel, its grid position along the chord (a) and the span (b). */
    private record Entry(int panel, int a, int b) {}

    /** A point of the main wing on the edges of the panels holding it. */
    private static final class Point {
        final List<Entry> entries = new ArrayList<>();
        boolean held;
        Role chord, span;
        int runStart, runLength, runIndex;
        long x = Long.MIN_VALUE, y = Long.MIN_VALUE; // the new world values, raw (chord, span)
    }

    // ---- a craft lying on its left side ------------------------------------------------------------------------------
    // Its height across the span, its distance to the right up; along the flight nothing moves. For two of the four flight
    // directions that is a mirror image: nothing here minds, panels are read by the ways their axes point.

    static BlockPos sideways(BlockPos p, Direction right) {
        int up = flipped(p.get(right.getAxis()), right);
        return right.getAxis() == Direction.Axis.X ? new BlockPos(p.getY(), up, p.getZ()) : new BlockPos(p.getX(), up, p.getY());
    }

    static BlockPos standing(BlockPos q, Direction right) {
        int side = flipped(q.getY(), right);
        return right.getAxis() == Direction.Axis.X ? new BlockPos(side, q.getX(), q.getZ()) : new BlockPos(q.getX(), q.getZ(), side);
    }

    // A cell's coordinate counted the way {@code right} points.
    private static int flipped(int cell, Direction right) {
        return right.getAxisDirection() == Direction.AxisDirection.POSITIVE ? cell : -cell - 1;
    }

    static Direction sideways(Direction d, Direction right) {
        return d.getAxis() == right.getAxis() ? (d == right ? Direction.UP : Direction.DOWN)
                : d.getAxis() == Direction.Axis.Y ? Direction.fromAxisAndDirection(right.getAxis(), d.getAxisDirection()) : d;
    }

    static WingPanels.Snapshot sideways(WingPanels.Snapshot s, Direction right) {
        List<WingPanels.Panel> panels = s.panels().stream().map(p -> new WingPanels.Panel(sideways(p.rel(), right),
                new AeroPanelFrame.Axes(sideways(p.axes().facing(), right), sideways(p.axes().u(), right), sideways(p.axes().v(), right)),
                p.data())).toList();
        Map<BlockPos, WingPanels.Cell> cells = new HashMap<>();
        s.cells().forEach((p, cell) -> cells.put(sideways(p, right), cell));
        return new WingPanels.Snapshot(s.origin(), s.craft(), panels, s.keptData(), s.truncated(), cells);
    }

    /** The snapshot as the wing lies in it; for a fin, the craft on its left side. */
    private static final class Frame {
        final boolean upright;
        final WingPanels.Snapshot snapshot;
        final List<WingPanels.Panel> panels;
        final Direction wake, spanDir;
        final List<Integer> main = new ArrayList<>();
        final int[] front, span, layer;
        final boolean[] chordAlongV, chordForward, spanForward;
        final Map<Long, Integer> cellAt = new HashMap<>(); // (layer, front, span) -> main panel
        final Map<BlockPos, Integer> panelAt = new HashMap<>();
        final Set<Integer> rootColumns = new HashSet<>();
        int sMin = Integer.MAX_VALUE, sMax = Integer.MIN_VALUE;
        final Anchor anchor;
        final List<Run> runs = new ArrayList<>();
        final TreeMap<Integer, Run> mainRuns = new TreeMap<>(); // by column
        final Levels levels;

        /** @param root the end a fin grows from (as {@link Anchor#side}); 0: by what it touches */
        Frame(WingPanels.Snapshot craft, WingAssembly.Layout layout, int root) {
            this.wake = layout.wake();
            this.upright = layout.isUpright(craft.panels(), layout.reference());
            this.snapshot = upright ? sideways(craft, WingAssembly.right(wake)) : craft;
            this.panels = snapshot.panels();
            this.spanDir = WingAssembly.spanDirection(Direction.Axis.Y, wake);
            int n = panels.size();
            front = new int[n];
            span = new int[n];
            layer = new int[n];
            chordAlongV = new boolean[n];
            chordForward = new boolean[n];
            spanForward = new boolean[n];
            for (int p = 0; p < n; p++) {
                WingPanels.Panel panel = panels.get(p);
                panelAt.put(panel.rel(), p);
                if (layout.wing()[p] != layout.reference()) {
                    continue;
                }
                AeroPanelFrame.Axes axes = panel.axes();
                main.add(p);
                front[p] = WingAssembly.front(panel.rel(), wake);
                span[p] = panel.rel().get(spanDir.getAxis());
                layer[p] = panel.rel().getY();
                chordAlongV[p] = axes.v().getAxis() == wake.getAxis();
                chordForward[p] = (chordAlongV[p] ? axes.v() : axes.u()) == wake;
                spanForward[p] = (chordAlongV[p] ? axes.u() : axes.v()) == spanDir;
                cellAt.put(cellKey(layer[p], front[p], span[p]), p);
                sMin = Math.min(sMin, span[p]);
                sMax = Math.max(sMax, span[p]);
            }
            int side = !upright ? 0 : root != 0 ? root : rootEnd(layout);
            double centre = side == 0 ? (sMin + sMax + 1) / 2.0 : side > 0 ? sMin : sMax + 1;
            double nearest = Double.MAX_VALUE;
            for (int p : main) {
                nearest = Math.min(nearest, Math.abs(span[p] + 0.5 - centre));
            }
            int front0 = Integer.MAX_VALUE;
            for (int p : main) {
                if (Math.abs(span[p] + 0.5 - centre) <= nearest + 1e-9) {
                    rootColumns.add(span[p]);
                    front0 = Math.min(front0, front[p]);
                }
            }
            anchor = new Anchor(centre, front0, upright ? Direction.UP : spanDir, side);
            levels = levels();
        }

        // A fin's root is the end nearer what it touches: the blocks against its panels in its plane, else the panels of other
        // surfaces against them on any side. With neither, or halfway (a ventral fin of a parked craft stands on the ground), it is
        // the end toward the craft's other panels; the lower one without any.
        private int rootEnd(WingAssembly.Layout layout) {
            double middle = (sMin + sMax) / 2.0;
            for (boolean blocks : new boolean[] {true, false}) {
                Set<BlockPos> touched = new HashSet<>();
                for (int p : main) {
                    for (Direction d : Direction.values()) {
                        BlockPos c = panels.get(p).rel().relative(d);
                        Integer other = panelAt.get(c);
                        if (blocks ? d.getAxis() != Direction.Axis.Y && snapshot.cell(c) == WingPanels.Cell.BLOCKED
                                : other != null ? layout.wing()[other] != layout.reference() : snapshot.cell(c).isPanel()) {
                            touched.add(c);
                        }
                    }
                }
                double mean = touched.stream().mapToInt(c -> c.get(spanDir.getAxis())).average().orElse(middle);
                if (mean != middle) {
                    return mean > middle ? -1 : 1;
                }
            }
            return java.util.stream.IntStream.range(0, panels.size()).filter(p -> layout.wing()[p] != layout.reference())
                    .map(p -> panels.get(p).rel().get(spanDir.getAxis())).average().orElse(middle) > middle ? -1 : 1;
        }

        /**
         * True if an aero panel the snapshot left out (beyond the diagram's reach on the ground, or holding newer data)
         * could be part of the main wing: in one of its layers or one beside them, across its chord band, anywhere
         * along the span (the layout joins pieces side by side across any gap, and steps up or down). The anchor and
         * span would be wrong, or the edit service couldn't change the points such a panel shares.
         */
        boolean reachesPast() {
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            Set<Integer> layers = new HashSet<>();
            for (int p : main) {
                lo = Math.min(lo, front[p]);
                hi = Math.max(hi, front[p]);
                layers.add(layer[p]);
            }
            for (Map.Entry<BlockPos, WingPanels.Cell> e : snapshot.cells().entrySet()) {
                BlockPos rel = e.getKey();
                if (e.getValue() != (upright ? WingPanels.Cell.FOREIGN_UPRIGHT : WingPanels.Cell.FOREIGN) || panelAt.containsKey(rel)) {
                    continue;
                }
                boolean nearLayer = layers.contains(rel.getY()) || layers.contains(rel.getY() - 1) || layers.contains(rel.getY() + 1);
                int f = WingAssembly.front(rel, wake);
                if (nearLayer && f >= lo - 1 && f <= hi + 1) {
                    return true;
                }
            }
            return false;
        }

        // ---- the panel's own grid against the wing's frame ----

        /** The panel's grid indices (i, j) of the point a along its chord (from the leading side), b along the span. */
        int[] ij(int p, int a, int b) {
            int ca = chordForward[p] ? a : N - a, sb = spanForward[p] ? b : N - b;
            return chordAlongV[p] ? new int[] {sb, ca} : new int[] {ca, sb};
        }

        /** The design layer's offset of point (a, b) along the chord (a = 0 or 8), raw, in the wing's chord direction. */
        int chordOffset(int p, AeroPanelLayer layer, int a, int b) {
            int[] ij = ij(p, a, b);
            int raw = chordAlongV[p] ? layer.edgeVRaw(ij[0], ij[1]) : layer.edgeURaw(ij[0], ij[1]);
            return chordForward[p] ? raw : -raw;
        }

        int spanOffset(int p, AeroPanelLayer layer, int a, int b) {
            int[] ij = ij(p, a, b);
            int raw = chordAlongV[p] ? layer.edgeURaw(ij[0], ij[1]) : layer.edgeVRaw(ij[0], ij[1]);
            return spanForward[p] ? raw : -raw;
        }

        /** The shown chord coordinate (blocks) of the leading (a = 0) or trailing (a = 8) side's point b. */
        double chordAt(int p, AeroPanelShape shape, int a, int b) {
            int[] ij = ij(p, a, b);
            double u = shape.u(ij[0], ij[1]), v = shape.v(ij[0], ij[1]);
            double along = chordAlongV[p] ? v : u;
            return front[p] + (chordForward[p] ? along : 1 - along);
        }

        double spanAt(int p, AeroPanelShape shape, int a, int b) {
            int[] ij = ij(p, a, b);
            double u = shape.u(ij[0], ij[1]), v = shape.v(ij[0], ij[1]);
            double along = chordAlongV[p] ? u : v;
            return span[p] + (spanForward[p] ? along : 1 - along);
        }

        // ---- the points and their roles ----

        Map<Long, Point> points(Set<Integer> held) {
            Map<Long, Point> points = new LinkedHashMap<>();
            for (int p : main) {
                for (int b = 0; b <= N; b++) {
                    for (int a = 0; a <= N; a++) {
                        if (a == 0 || a == N || b == 0 || b == N) {
                            points.computeIfAbsent(pointKey(layer[p], front[p] * N + a, span[p] * N + b), k -> new Point())
                                    .entries.add(new Entry(p, a, b));
                        }
                    }
                }
            }
            // runs along the chord, per layer and column
            Map<Long, TreeMap<Integer, Integer>> columns = new HashMap<>();
            for (int p : main) {
                columns.computeIfAbsent(cellKey(layer[p], 0, span[p]), k -> new TreeMap<>()).put(front[p], p);
            }
            // across every layer at a span (a flap under the trailing edge, a slat over the leading edge)
            Map<Integer, int[]> bands = new HashMap<>();
            for (int p : main) {
                int[] band = bands.computeIfAbsent(span[p], k -> new int[] {Integer.MAX_VALUE, Integer.MIN_VALUE});
                band[0] = Math.min(band[0], front[p]);
                band[1] = Math.max(band[1], front[p]);
            }
            for (Map.Entry<Long, Point> e : points.entrySet()) {
                Point pt = e.getValue();
                Entry first = pt.entries.getFirst();
                int x8 = front[first.panel()] * N + first.a(), s8 = span[first.panel()] * N + first.b();
                pt.held = isHeld(pt, held, x8, s8);
                for (Entry en : pt.entries) {
                    int p = en.panel();
                    if (en.a() == 0 || en.a() == N) {
                        TreeMap<Integer, Integer> column = columns.get(cellKey(layer[p], 0, span[p]));
                        int start = front[p], end = front[p];
                        while (column.containsKey(start - 1)) {
                            start--;
                        }
                        while (column.containsKey(end + 1)) {
                            end++;
                        }
                        int k = front[p] - start + (en.a() == N ? 1 : 0), n = end - start + 1;
                        // a run behind or ahead of another at its span, in its layer or another (a hole, a slot, a
                        // flap below): the edges facing the gap or lying over the other keep their place; only the
                        // first edge across every layer leads and the last trails
                        int[] band = bands.get(span[p]);
                        Role role = k == 0 ? (start == band[0] ? Role.LE : Role.FIXED)
                                : k == n ? (end == band[1] ? Role.TE : Role.FIXED) : Role.INTERNAL;
                        if (pt.chord == null) {
                            pt.chord = role;
                            pt.runStart = start;
                            pt.runLength = n;
                            pt.runIndex = k;
                        } else if (pt.chord != role || role == Role.INTERNAL
                                && (pt.runStart != start || pt.runLength != n || pt.runIndex != k)) {
                            pt.held = true; // a step: its holders disagree
                        }
                    }
                    if (en.b() == 0 || en.b() == N) {
                        Role role = en.b() == N && span[p] == sMax ? Role.TIP_HIGH : en.b() == 0 && span[p] == sMin ? Role.TIP_LOW : Role.FIXED;
                        if (pt.span == null) {
                            pt.span = role;
                        } else if (pt.span != role) {
                            pt.held = true;
                        }
                    }
                }
            }
            return points;
        }

        // Held where it is: a holder is held (outside the design, or failed), the holders face different ways, or a
        // cell it touches holds a panel that isn't one of its holders (a panel the snapshot leaves out, or one lying the
        // same way that doesn't share points with them; a fin standing on a wing shares none, and holds none).
        private boolean isHeld(Point pt, Set<Integer> held, int x8, int s8) {
            Direction facing = null;
            Set<Integer> holders = new HashSet<>();
            for (Entry en : pt.entries) {
                holders.add(en.panel());
                if (held.contains(en.panel())) {
                    return true;
                }
                Direction f = panels.get(en.panel()).axes().facing();
                if (facing != null && f != facing) {
                    return true;
                }
                facing = f;
            }
            int layerY = layer[pt.entries.getFirst().panel()];
            for (int cx : touching(x8)) {
                for (int cs : touching(s8)) {
                    BlockPos rel = rel(layerY, cx, cs);
                    Integer other = panelAt.get(rel);
                    if (other != null ? !holders.contains(other) && panels.get(other).axes().facing().getAxis() == Direction.Axis.Y
                            : snapshot.cell(rel).isPanel()) {
                        return true;
                    }
                }
            }
            return false;
        }

        // ---- placing the points ----

        /** Works out every point's new value and each main panel's new design layer (only the changed ones). */
        Map<Integer, AeroPanelLayer> place(Map<Long, Point> points, WingDesign design, boolean[] clamped) {
            long centre = Math.round(anchor.centre() * SCALE);
            long half = Math.round(design.halfSpan() * SCALE);
            // 1. tips along the span
            for (Map.Entry<Long, Point> e : points.entrySet()) {
                Point pt = e.getValue();
                if (pt.span == null) {
                    continue;
                }
                Entry en = pt.entries.getFirst();
                long nominal = (long) span[en.panel()] * SCALE + (long) en.b() * STEP;
                long current = nominal + spanOffset(en.panel(), panels.get(en.panel()).data().design(), en.a(), en.b());
                if (pt.held || pt.span == Role.FIXED) {
                    pt.y = current;
                } else {
                    // a fin's one end is its root, back on its line should it have been a tip before
                    long target = pt.span == Role.TIP_HIGH ? centre + (anchor.side() < 0 ? 0 : half) : centre - (anchor.side() > 0 ? 0 : half);
                    pt.y = settle(hold(pt, target, nominal, false, clamped), current);
                }
            }
            // 2. leading and trailing edges, at the y the corners now give
            for (Point pt : points.values()) {
                if (pt.chord == Role.LE || pt.chord == Role.TE || pt.chord == Role.FIXED || pt.held && pt.chord != null) {
                    placeChord(pt, design, points, clamped);
                }
            }
            // 3. the edges between, evenly between the leading and trailing edges as reached
            for (Point pt : points.values()) {
                if (pt.chord == Role.INTERNAL && !pt.held) {
                    placeChord(pt, design, points, clamped);
                }
            }
            // 4. the layers
            Map<Integer, AeroPanelLayer> out = new LinkedHashMap<>();
            Map<Integer, AeroPanelLayer.Builder> builders = new LinkedHashMap<>();
            for (Point pt : points.values()) {
                for (Entry en : pt.entries) {
                    int p = en.panel();
                    AeroPanelLayer.Builder b = builders.computeIfAbsent(p, k -> panels.get(k).data().design().toBuilder());
                    int[] ij = ij(p, en.a(), en.b());
                    if (pt.chord != null && pt.chord != Role.FIXED && !pt.held) {
                        long nominal = (long) front[p] * SCALE + (long) en.a() * STEP;
                        int value = (int) ((pt.x - nominal) * (chordForward[p] ? 1 : -1));
                        if (chordAlongV[p]) {
                            b.edgeV(ij[0], ij[1], value);
                        } else {
                            b.edgeU(ij[0], ij[1], value);
                        }
                    }
                    if (pt.span != null && !pt.held && pt.span != Role.FIXED) {
                        long nominal = (long) span[p] * SCALE + (long) en.b() * STEP;
                        int value = (int) ((pt.y - nominal) * (spanForward[p] ? 1 : -1));
                        if (chordAlongV[p]) {
                            b.edgeU(ij[0], ij[1], value);
                        } else {
                            b.edgeV(ij[0], ij[1], value);
                        }
                    }
                }
            }
            builders.forEach((p, b) -> {
                AeroPanelLayer layer = b.build();
                if (!layer.equals(panels.get(p).data().design())) {
                    out.put(p, layer);
                }
            });
            return out;
        }

        private void placeChord(Point pt, WingDesign design, Map<Long, Point> points, boolean[] clamped) {
            Entry en = pt.entries.getFirst();
            int p = en.panel();
            long nominal = (long) front[p] * SCALE + (long) en.a() * STEP;
            long current = nominal + chordOffset(p, panels.get(p).data().design(), en.a(), en.b());
            if (pt.held || pt.chord == Role.FIXED) {
                pt.x = current;
                return;
            }
            // the point's span position: between the new positions of its edge's corners, as the panel's grid places it
            double y0 = corner(points, p, en.a(), 0), y8 = corner(points, p, en.a(), N);
            double y = (y0 + (y8 - y0) * en.b() / (double) N) / SCALE - anchor.centre();
            long target;
            if (pt.chord == Role.INTERNAL) {
                long le = points.get(pointKey(layer[p], pt.runStart * N, span[p] * N + en.b())).x;
                long te = points.get(pointKey(layer[p], (pt.runStart + pt.runLength) * N, span[p] * N + en.b())).x;
                target = le + Math.round((te - le) * (double) pt.runIndex / pt.runLength);
            } else {
                // a corner that only one side of a chord step holds (the other's run lies in another layer) is that side's own
                boolean alone = (en.b() == 0 || en.b() == N) && pt.entries.stream().allMatch(o -> o.b() == en.b());
                double[] edges = alone ? design.at(y, Math.abs(span[p] + 0.5 - anchor.centre()) < Math.abs(y) ? -1 : 1) : design.at(y);
                // a run of n panels can't be narrower than n of the shortest chords: widened about its middle
                double least = pt.runLength * AeroPanelShape.MIN_EXTENT + 1.0 / 1024;
                if (edges[1] - edges[0] < least) {
                    double mid = 0.5 * (edges[0] + edges[1]);
                    edges = new double[] {mid - least / 2, mid + least / 2};
                }
                target = Math.round((anchor.front() + (pt.chord == Role.LE ? edges[0] : edges[1])) * SCALE);
            }
            pt.x = settle(hold(pt, target, nominal, true, clamped), current);
        }

        // A point within one step of where it is stays there: a design read from the panels (as built) and laid again
        // differs from them only by rounding, and mustn't nudge them.
        private static long settle(long value, long current) {
            return Math.abs(value - current) <= 1 ? current : value;
        }

        private double corner(Map<Long, Point> points, int p, int a, int b) {
            return points.get(pointKey(layer[p], front[p] * N + a, span[p] * N + b)).y;
        }

        // The target held to what every holder allows (shown = design + its hand edit): half a block either way, out
        // of its cell only so far, and only into a free cell or a holder's (or no further out than it already is).
        private long hold(Point pt, long target, long nominal, boolean alongChord, boolean[] clamped) {
            long low = Long.MIN_VALUE, high = Long.MAX_VALUE;
            for (Entry en : pt.entries) {
                int p = en.panel();
                AeroPanelData data = panels.get(p).data();
                int pos = alongChord ? en.a() : en.b();
                if (pos != 0 && pos != N) {
                    continue;
                }
                long offset = alongChord ? chordOffset(p, data.offset(), en.a(), en.b()) : spanOffset(p, data.offset(), en.a(), en.b());
                long shownNow = (alongChord ? chordOffset(p, data.design(), en.a(), en.b()) : spanOffset(p, data.design(), en.a(), en.b())) + offset;
                boolean high8 = pos == N; // outward is up the axis on the far side, down it on the near side
                long outwardNow = high8 ? shownNow : -shownNow;
                long maxOut = Math.max(AeroPanelShape.MAX_OUTWARD_RAW, outwardNow);
                if (!free(pt, p, alongChord, high8)) {
                    maxOut = Math.max(0, outwardNow);
                }
                // shown in [-MAX_EDGE, MAX_EDGE], outward at most maxOut; as world offsets of the design part
                long shownLow = high8 ? -AeroPanelShape.MAX_EDGE_RAW : -Math.min(maxOut, AeroPanelShape.MAX_EDGE_RAW);
                long shownHigh = high8 ? Math.min(maxOut, AeroPanelShape.MAX_EDGE_RAW) : AeroPanelShape.MAX_EDGE_RAW;
                low = Math.max(low, shownLow - offset);
                high = Math.min(high, shownHigh - offset);
            }
            long wanted = target - nominal;
            long value = Math.max(low, Math.min(high, wanted));
            if (value != wanted) {
                for (Entry en : pt.entries) {
                    clamped[en.panel()] = true;
                }
            }
            return nominal + value;
        }

        // The cell beyond the point's panel along the axis it moves on, on the side it moves out to: free, or a holder.
        private boolean free(Point pt, int p, boolean alongChord, boolean high) {
            int cx = front[p] + (alongChord ? (high ? 1 : -1) : 0);
            int cs = span[p] + (alongChord ? 0 : (high ? 1 : -1));
            return cellFree(pt, p, cx, cs);
        }

        // As AeroPanelEdits.isFree: a cell holding one of the point's holders, or one the snapshot found free.
        private boolean cellFree(Point pt, int p, int cx, int cs) {
            BlockPos rel = rel(layer[p], cx, cs);
            Integer other = panelAt.get(rel);
            if (other != null) {
                for (Entry en : pt.entries) {
                    if (en.panel() == other) {
                        return true;
                    }
                }
                return false;
            }
            return snapshot.cell(rel) == WingPanels.Cell.FREE;
        }

        // ---- the section ----

        /** A run of main panels along the chord in one layer and column: one element, as Strips cuts it. */
        private record Run(int number, int layer, int span, int first, List<Integer> panels) {
            /** Whether the two runs' panels touch side by side: one surface, though maybe of different depths. */
            boolean beside(Run o) {
                return layer == o.layer && Math.abs(span - o.span) == 1 && first < o.first + o.panels.size() && o.first < first + panels.size();
            }

            /** Side by side or corner to corner: they share a point. */
            boolean touches(Run o) {
                return layer == o.layer && Math.abs(span - o.span) == 1 && first <= o.first + o.panels.size() && o.first <= first + panels.size();
            }

            int end() {
                return first + panels.size();
            }

            /** Whether {@code o} is this surface going on, both its edges within a block. */
            boolean goesOn(Run o) {
                return beside(o) && Math.abs(first - o.first) <= 1 && Math.abs(end() - o.end()) <= 1;
            }

            /**
             * How far {@code o}'s edges and layer are from this one's, as {@link #wayOut} counts it. Across a gap (a nacelle)
             * a swept wing's edges move without it changing, so its depth counts more there.
             */
            int apart(Run o) {
                return 4 * Math.abs(first - o.first) + 2 * Math.abs(end() - o.end()) + (layer == o.layer ? 0 : 4)
                        + (Math.abs(span - o.span) > 1 ? 4 * Math.abs(panels.size() - o.panels.size()) : 0);
            }

            /** How many whole blocks this run's edges, both together, miss the straight line on from {@code q} through {@code p}. */
            int bend(Run p, Run q) {
                int out = Math.abs(span - p.span), in = Math.abs(p.span - q.span);
                return (Math.abs((first - p.first) * in - (p.first - q.first) * out) + Math.abs((end() - p.end()) * in - (p.end() - q.end()) * out)) / in;
            }
        }

        /** A way out along the span from the root, one run in each column, by its last run; the cost is how unlike one wing it is. */
        private record Way(@Nullable Way in, Run run, int cost) {
            Run root() {
                return in == null ? run : in.root();
            }
        }

        /**
         * The longest few of a column's runs, longest first, then the one in front (flaps are built deep, slats rarely). No
         * wing has more in one column, and the work grows with their cube.
         */
        private static List<Run> longest(List<Run> column) {
            return column.stream().sorted(Comparator.<Run>comparingInt(r -> -r.panels().size()).thenComparingInt(Run::first)).limit(8).toList();
        }

        // Of a half's columns (root first), the run in each that is the wing itself, not a flap or slat: the way out from the
        // root's run that is most like one wing. A wing keeps its sweep and taper, where going over to a flap or slat moves
        // or bends the edges, leaves a surface that goes on as it was, or joins one already there; and the wing is mostly
        // the longest run, but not always: a flap may be deeper than the wing over it (a tip tapered to a block). The
        // weights are fitted on some ten thousand made-up wings whose own runs are known: of the ordinary ones under 1 % of the
        // flat and 5 % of the stepped are read wrong (taking the longest runs: 2 and 3 %), and an eighth of those with a deeper
        // flap further out, all of which that got wrong. Ties go by place, never by snapshot order, so two sheets on one craft
        // see the same.
        private static Way wayOut(List<List<Run>> columns, Run root) {
            List<Run> last = longest(columns.getFirst());
            List<Way> ways = List.of(new Way(null, root, 0));
            for (List<Run> column : columns.subList(1, columns.size())) {
                List<Run> in = last, here = longest(column);
                List<Way> next = new ArrayList<>();
                for (Run r : here) {
                    int own = here.getFirst().panels().size() - r.panels().size();
                    Map<Run, Way> best = new LinkedHashMap<>(); // by the run before: the next bend is judged from both
                    for (Way w : ways) {
                        Run p = w.run();
                        int cost = w.cost() + own + p.apart(r);
                        if (w.in() != null) {
                            cost += 2 * r.bend(p, w.in().run());
                        }
                        if (!p.beside(r)) {
                            // a slat tucked under a wing's step carries on nothing: it is shorter than both
                            int least = Math.min(p.panels().size(), r.panels().size());
                            cost += (here.stream().anyMatch(o -> p.goesOn(o) && o.panels().size() >= least) ? 6 : 0) + (in.stream().anyMatch(r::beside) ? 2 : 0);
                        }
                        best.merge(p, new Way(w, r, cost), (a, b) -> b.cost() < a.cost() ? b : a);
                    }
                    next.addAll(best.values());
                }
                ways = next;
                last = here;
            }
            return Collections.min(ways, Comparator.comparingInt(Way::cost));
        }

        // The wing's own runs. At the root it is the longest: of several, the ones whose ways out on both halves are together
        // the most like one wing, so the reading is the same whichever way the craft points.
        // shortcut: a flap deeper than the wing at the root too is taken for the wing, the blocks look the same either way;
        // let the player pick the wing's run if such wings turn up.
        private void findMainRuns(TreeMap<Integer, List<Run>> columns) {
            List<List<List<Run>>> halves = List.of(List.copyOf(columns.tailMap(Collections.max(rootColumns), true).values()),
                    List.copyOf(columns.headMap(Collections.min(rootColumns), true).descendingMap().values()));
            List<List<Way>> ways = halves.stream().map(half -> longest(half.getFirst()).stream()
                    .filter(r -> r.panels().size() == longest(half.getFirst()).getFirst().panels().size()).map(r -> wayOut(half, r)).toList()).toList();
            Way high = null, low = null;
            int least = Integer.MAX_VALUE;
            for (Way a : ways.get(0)) {
                for (Way b : ways.get(1)) {
                    int cost = a.cost() + b.cost() + a.root().apart(b.root());
                    if (cost < least && (rootColumns.size() > 1 || a.root() == b.root())) {
                        high = a;
                        low = b;
                        least = cost;
                    }
                }
            }
            for (Way half : new Way[] {high, low}) {
                for (Way w = half; w != null; w = w.in()) {
                    mainRuns.put(w.run().span(), w.run());
                }
            }
        }

        // The runs, column by column, and which of them are the wing itself.
        private Levels levels() {
            TreeMap<Long, TreeMap<Integer, Integer>> cells = new TreeMap<>();
            for (int p : main) {
                cells.computeIfAbsent(cellKey(layer[p], 0, span[p]), k -> new TreeMap<>()).put(front[p], p);
            }
            TreeMap<Integer, List<Run>> columns = new TreeMap<>();
            for (TreeMap<Integer, Integer> column : cells.values()) {
                List<Integer> run = new ArrayList<>();
                for (Map.Entry<Integer, Integer> e : column.entrySet()) {
                    run.add(e.getValue());
                    if (!column.containsKey(e.getKey() + 1)) {
                        int p = run.getFirst();
                        Run r = new Run(runs.size(), layer[p], span[p], front[p], List.copyOf(run));
                        runs.add(r);
                        columns.computeIfAbsent(r.span(), k -> new ArrayList<>()).add(r);
                        run.clear();
                    }
                }
            }
            findMainRuns(columns);
            int root = rootColumns.stream().mapToInt(c -> mainRuns.get(c).layer()).min().orElseThrow();
            TreeMap<Integer, Integer> steps = new TreeMap<>();
            mainRuns.forEach((column, r) -> steps.put(column, r.layer() - root));
            double low = -1, high = 1; // slopes; the miss has one lowest point between them
            for (int n = 0; n < 80; n++) {
                double third = (high - low) / 3;
                if (miss(steps, low + third) <= miss(steps, high - third)) {
                    high -= third;
                } else {
                    low += third;
                }
            }
            double slope = 0.5 * (low + high);
            return new Levels(root, steps, miss(steps, slope) <= Levels.MOST_MISS ? Math.toDegrees(StrictMath.atan(slope)) : Double.NaN);
        }

        private double miss(TreeMap<Integer, Integer> steps, double slope) {
            double worst = 0;
            for (Map.Entry<Integer, Integer> e : steps.entrySet()) {
                worst = Math.max(worst, Math.abs(slope * Math.abs(e.getKey() + 0.5 - anchor.centre()) - e.getValue()));
            }
            return worst;
        }

        // How far a smooth design's line is above each run's own layer less the root's: a main run's own step, and that of
        // a run beside one in its layer (where steps overlap); a flap's or slat's, its column's.
        private int[] shifts() {
            int[] shift = new int[runs.size()];
            boolean[] own = new boolean[runs.size()];
            Deque<Run> next = new ArrayDeque<>(mainRuns.values());
            for (Run r : runs) {
                shift[r.number()] = levels.steps().get(r.span());
            }
            while (!next.isEmpty()) {
                Run r = next.pop();
                if (!own[r.number()]) {
                    own[r.number()] = true;
                    shift[r.number()] = r.layer() - levels.root();
                    runs.stream().filter(r::beside).forEach(next::add);
                }
            }
            return shift;
        }

        /** One run's heights for a point, in a panel facing up's units, and how near the run's end the point is (1/8192 block). */
        private record Candidate(Run run, long upper, long lower, long near, boolean leading, boolean inside, double chord) {}

        // nearest its run's end first, in blocks: where a chord steps with one edge straight, the shorter run has its whole
        // line (as a part of the chord, the deeper one was nearer all but the edge itself, which left a spike there); at
        // the end, a leading edge; then the shorter chord; then the run's place
        private static final Comparator<Candidate> WINNER = Comparator.comparingLong(Candidate::near)
                .thenComparing(c -> !c.leading()).thenComparingDouble(Candidate::chord)
                .thenComparingInt(c -> c.run().span()).thenComparingInt(c -> c.run().first());

        /** How far apart the heights of a run that keeps its own and its lifted neighbour may lie, in blocks. */
        private static final double TORN = 1.0 / 8;

        /**
         * Lays the design's section onto the heights of the main wing (into {@code designs}, after the planform), and
         * marks in {@code clamped} the panels whose lines are held short of the dihedral.
         */
        Laid heights(Map<Integer, AeroPanelLayer> designs, WingDesign design, Mark[] marks, boolean[] clamped) {
            int[] shift = design.smooth() ? shifts() : new int[runs.size()];
            Run[] runOf = new Run[panels.size()];
            boolean[] runHeld = new boolean[runs.size()], deep = new boolean[runs.size()];
            double[][] bases = new double[runs.size()][N + 1]; // each line's quarter chord, in its run's layer
            Map<Long, List<Candidate>> candidates = new HashMap<>();
            for (Run r : runs) {
                for (int p : r.panels()) {
                    runOf[p] = r;
                    Direction facing = panels.get(p).axes().facing();
                    if (marks[p] == Mark.OUTSIDE || facing.getAxis() != Direction.Axis.Y) {
                        runHeld[r.number()] = true;
                    }
                }
                AeroPanelShape[] shapes = r.panels().stream().map(p -> shown(designs, p)).toArray(AeroPanelShape[]::new);
                int first = r.panels().getFirst(), last = r.panels().size() - 1, lastPanel = r.panels().getLast();
                double[] les = new double[N + 1], chords = new double[N + 1], xq = new double[N + 1], yq = new double[N + 1];
                for (int b = 0; b <= N; b++) {
                    les[b] = chordAt(first, shapes[0], 0, b);
                    chords[b] = chordAt(lastPanel, shapes[last], N, b) - les[b];
                    runHeld[r.number()] |= !(chords[b] > 0);
                    xq[b] = les[b] + 0.25 * chords[b];
                    yq[b] = Math.abs(0.75 * spanAt(first, shapes[0], 0, b) + 0.25 * spanAt(lastPanel, shapes[last], N, b) - anchor.centre());
                }
                boolean heldShort = false;
                for (int b = 0; b <= N && !runHeld[r.number()]; b++) {
                    double le = les[b], c = chords[b];
                    Airfoil airfoil = design.sectionAt(yq[b]);
                    double tau = StrictMath.tan(Math.toRadians(design.angleAt(yq[b])));
                    int in = Math.max(b - 1, 0), out = Math.min(b + 1, N);
                    double across = yq[out] - yq[in], sweep = Math.abs(across) < 1e-9 ? 0 : (xq[out] - xq[in]) / across;
                    // heights stretched so that, read square to the tilted chord and the rising wing, they are the section's
                    double stretch = Strips.layStretch(tau, design.slopeAt(yq[b]), sweep);
                    double[][] xis = new double[last + 1][N + 1];
                    double top = Double.NEGATIVE_INFINITY, bottom = Double.POSITIVE_INFINITY; // from the quarter chord
                    for (int n = 0; n <= last; n++) {
                        for (int a = 0; a <= N; a++) {
                            double xi = xis[n][a] = Math.max(0, Math.min(1, (chordAt(r.panels().get(n), shapes[n], a, b) - le) / c));
                            double h = -c * tau * (xi - 0.25), z = airfoil.camber(xi), t = airfoil.thickness(xi);
                            top = Math.max(top, h + c * stretch * (z + t / 2));
                            bottom = Math.min(bottom, h + c * stretch * (z - t / 2));
                        }
                    }
                    double low = AeroPanelShape.MIN_HEIGHT - bottom, high = AeroPanelShape.MAX_HEIGHT - top;
                    if (low > high) {
                        runHeld[r.number()] = deep[r.number()] = true; // too deep or too steep to fit at any height
                        break;
                    }
                    double line = 0.5 + (design.rise(yq[b]) - shift[r.number()]), base = Math.max(low, Math.min(high, line));
                    bases[r.number()][b] = base;
                    heldShort |= Math.abs(base - line) > 1.0 / SCALE;
                    for (int n = 0; n <= last; n++) {
                        int p = r.panels().get(n);
                        for (int a = n == 0 ? 0 : 1; a <= N; a++) {
                            double xi = xis[n][a];
                            // the chord line through the quarter chord, turned by the angle there
                            double h = base - c * tau * (xi - 0.25);
                            double z = airfoil.camber(xi), t = airfoil.thickness(xi);
                            long up = Math.round((h + c * stretch * (z + t / 2)) * SCALE);
                            long lo = Math.round((h + c * stretch * (z - t / 2)) * SCALE);
                            boolean inside = xi > 0 && xi < 1;
                            if (inside && up - lo < 1) { // never a hole inside the chord: Strips would read a slot
                                up = openUpper(lo);
                                lo = up - 1;
                            }
                            candidates.computeIfAbsent(pointKey(layer[p], front[p] * N + a, span[p] * N + b), k -> new ArrayList<>())
                                    .add(new Candidate(r, up, lo, Math.round(c * Math.min(xi, 1 - xi) * SCALE), n == 0 && a == 0, inside, c));
                        }
                    }
                }
                if (heldShort && !runHeld[r.number()]) {
                    r.panels().forEach(p -> clamped[p] = true);
                }
            }
            // every holder of every point, inner points too
            Map<Long, List<Entry>> at = new HashMap<>();
            for (int p : main) {
                for (int b = 0; b <= N; b++) {
                    for (int a = 0; a <= N; a++) {
                        at.computeIfAbsent(pointKey(layer[p], front[p] * N + a, span[p] * N + b), k -> new ArrayList<>()).add(new Entry(p, a, b));
                    }
                }
            }
            // runs the section would take out of range keep their heights; holding one keeps the points it shares, so
            // the others can only win less: repeat until nothing more is held (all of a round's at once, so the order
            // the points come in doesn't matter)
            Map<Long, Candidate> winners = new HashMap<>();
            while (true) {
                winners.clear();
                Set<Integer> out = new HashSet<>();
                for (Map.Entry<Long, List<Entry>> e : at.entrySet()) {
                    Candidate win = winner(e.getKey(), e.getValue(), candidates, runOf, runHeld);
                    if (win == null) {
                        continue;
                    }
                    for (Entry en : e.getValue()) {
                        if (!inRange(en, win)) {
                            out.add(win.run().number());
                        }
                    }
                    winners.put(e.getKey(), win);
                }
                if (out.isEmpty()) {
                    break;
                }
                out.forEach(r -> runHeld[r] = true);
            }
            Map<Integer, AeroPanelLayer.Builder> builders = new LinkedHashMap<>();
            for (Map.Entry<Long, Candidate> w : winners.entrySet()) {
                Candidate win = w.getValue();
                for (Entry en : at.get(w.getKey())) {
                    int p = en.panel();
                    long[] own = own(p, win.upper(), win.lower());
                    int[] ij = ij(p, en.a(), en.b());
                    builders.computeIfAbsent(p, k -> designs.getOrDefault(k, panels.get(k).data().design()).toBuilder())
                            .upper(ij[0], ij[1], (int) own[0]).lower(ij[0], ij[1], (int) own[1]);
                }
            }
            builders.forEach((p, b) -> {
                AeroPanelLayer built = b.build();
                if (built.equals(panels.get(p).data().design())) {
                    designs.remove(p);
                } else {
                    designs.put(p, built);
                }
            });
            // every point that keeps its heights: those a held run holds
            Set<Integer> partly = new HashSet<>();
            for (Map.Entry<Long, List<Entry>> e : at.entrySet()) {
                if (!winners.containsKey(e.getKey())) {
                    e.getValue().forEach(en -> partly.add(en.panel()));
                }
            }
            int kept = 0, hand = 0, points = 0;
            for (int p : main) {
                if (runOf[p] == null) {
                    continue;
                }
                if (runHeld[runOf[p].number()]) {
                    kept += marks[p] == Mark.OUTSIDE ? 0 : 1;
                    continue;
                }
                hand += panels.get(p).data().offset().hasHeights() ? 1 : 0;
                points += partly.contains(p) ? 1 : 0;
            }
            int torn = 0;
            boolean tooDeep = false;
            for (Run r : runs) {
                // hand edits on top are the player's: torn if the run meets its neighbour neither with them nor without
                if (runHeld[r.number()] && runs.stream().anyMatch(o -> !runHeld[o.number()] && o.touches(r)
                        && Stream.of(true, false).allMatch(edits -> Math.abs(bases[o.number()][o.span() > r.span() ? 0 : N]
                        - chordLine(r, o.span() > r.span() ? N : 0, edits)) > TORN))) {
                    torn += r.panels().size();
                    tooDeep |= deep[r.number()];
                }
            }
            return new Laid(kept, hand, points, torn, tooDeep);
        }

        // The height of a run's chord line now at its quarter chord, on its line b, in its layer; camber doesn't count.
        private double chordLine(Run r, int b, boolean edits) {
            return 0.75 * middle(r.panels().getFirst(), 0, b, edits) + 0.25 * middle(r.panels().getLast(), N, b, edits);
        }

        private double middle(int p, int a, int b, boolean edits) {
            int[] ij = ij(p, a, b);
            AeroPanelData data = panels.get(p).data();
            AeroPanelShape shape = AeroPanelShape.resolve(data.design(), edits ? data.offset() : AeroPanelLayer.ZERO);
            double h = 0.5 * (shape.upper(ij[0], ij[1]) + shape.lower(ij[0], ij[1]));
            return panels.get(p).axes().facing() == Direction.DOWN ? 1 - h : h;
        }

        private AeroPanelShape shown(Map<Integer, AeroPanelLayer> designs, int p) {
            AeroPanelData data = panels.get(p).data();
            return AeroPanelShape.resolve(designs.getOrDefault(p, data.design()), data.offset());
        }

        // The run whose heights a point takes, with the floor applied for the other runs' insides; null if it keeps its
        // own, as a held run holds it.
        private @Nullable Candidate winner(long key, List<Entry> entries, Map<Long, List<Candidate>> candidates,
                                           Run[] runOf, boolean[] runHeld) {
            for (Entry en : entries) {
                if (runOf[en.panel()] == null || runHeld[runOf[en.panel()].number()]) {
                    return null;
                }
            }
            List<Candidate> list = candidates.get(key);
            if (list == null || list.isEmpty()) {
                return null;
            }
            Candidate win = list.stream().min(WINNER).orElseThrow();
            boolean inside = list.stream().anyMatch(Candidate::inside);
            if (inside && win.upper() - win.lower() < 1) {
                long up = openUpper(win.lower());
                win = new Candidate(win.run(), up, up - 1, win.near(), win.leading(), win.inside(), win.chord());
            }
            return win;
        }

        // The upper surface of a closed point opened by one step: up, or at the top of the limits down.
        private static long openUpper(long closed) {
            return Math.min(closed + 1, AeroPanelShape.MAX_RAW);
        }

        // The candidate's heights in panel p's own units (a panel facing down has its heights the other way up).
        private long[] own(int p, long upper, long lower) {
            return panels.get(p).axes().facing() == Direction.DOWN ? new long[] {SCALE - lower, SCALE - upper} : new long[] {upper, lower};
        }

        // Within the limits with the holder's hand edit on top (the sum may cross: the shape takes no thickness there); on
        // its own it is, the line is held there.
        private boolean inRange(Entry en, Candidate win) {
            int p = en.panel();
            long[] own = own(p, win.upper(), win.lower());
            int[] ij = ij(p, en.a(), en.b());
            AeroPanelLayer offset = panels.get(p).data().offset();
            return within(own[0] + offset.upperRaw(ij[0], ij[1])) && within(own[1] + offset.lowerRaw(ij[0], ij[1]));
        }

        private static boolean within(long raw) {
            return raw >= AeroPanelShape.MIN_RAW && raw <= AeroPanelShape.MAX_RAW;
        }

        // ---- checking, as the edit service will ----

        /** The main panels whose new shape folds, narrows, or reaches out where the edit service wouldn't let it. */
        List<Integer> verify(Map<Integer, AeroPanelLayer> designs, Map<Long, Point> points) {
            List<Integer> failed = new ArrayList<>();
            for (Map.Entry<Integer, AeroPanelLayer> e : designs.entrySet()) {
                int p = e.getKey();
                AeroPanelData data = panels.get(p).data();
                AeroPanelShape before = data.shape(), after = AeroPanelShape.resolve(e.getValue(), data.offset());
                if (before.isPlanformValid() && !after.isPlanformValid() || !before.areExtentsHeld() && after.areExtentsHeld()
                        || !reachKept(p, before, after, points)) {
                    failed.add(p);
                }
            }
            return failed;
        }

        // Every edge point of the panel that moved further out of its cell: within the limits, into a free cell (and
        // where the edge passes a corner out across the other axis, or the point next to it on the other edge is, the
        // diagonal cell too), as AeroPanelEdits.holderRange allows.
        private boolean reachKept(int p, AeroPanelShape before, AeroPanelShape after, Map<Long, Point> points) {
            for (int b = 0; b <= N; b++) {
                for (int a = 0; a <= N; a++) {
                    for (boolean alongChord : new boolean[] {true, false}) {
                        int pos = alongChord ? a : b;
                        if (pos != 0 && pos != N) {
                            continue;
                        }
                        boolean high = pos == N;
                        long now = shownWorld(p, after, a, b, alongChord), was = shownWorld(p, before, a, b, alongChord);
                        long out = high ? now : -now, outWas = high ? was : -was;
                        if (Math.abs(now) > AeroPanelShape.MAX_EDGE_RAW && Math.abs(now) > Math.abs(was)) {
                            return false;
                        }
                        if (out <= 0 || out <= outWas) {
                            continue;
                        }
                        if (out > AeroPanelShape.MAX_OUTWARD_RAW) {
                            return false;
                        }
                        Point pt = points.get(pointKey(layer[p], front[p] * N + a, span[p] * N + b));
                        int cx = front[p] + (alongChord ? (high ? 1 : -1) : 0), cs = span[p] + (alongChord ? 0 : (high ? 1 : -1));
                        if (!cellFree(pt, p, cx, cs)) {
                            return false;
                        }
                        for (int end = 0; end < 2; end++) {
                            // the corner at this end of the point's edge, and the point next to it on the other edge
                            int ca = alongChord ? a : end * N, cb = alongChord ? end * N : b;
                            int na = alongChord ? (a == 0 ? 1 : N - 1) : ca, nb = alongChord ? cb : (b == 0 ? 1 : N - 1);
                            boolean otherHigh = end == 1;
                            long corner = shownWorld(p, after, ca, cb, !alongChord), next = shownWorld(p, after, na, nb, !alongChord);
                            boolean otherOut = otherHigh ? corner > 0 || next > 0 : corner < 0 || next < 0;
                            if (otherOut) {
                                int dx = alongChord ? 0 : (otherHigh ? 1 : -1), ds = alongChord ? (otherHigh ? 1 : -1) : 0;
                                if (!cellFree(pt, p, cx + dx, cs + ds)) {
                                    return false;
                                }
                            }
                        }
                    }
                }
            }
            return true;
        }

        // The shown offset of a point across its edge in the wing's axis (chord or span), raw; 0 off that edge.
        private long shownWorld(int p, AeroPanelShape shape, int a, int b, boolean alongChord) {
            int pos = alongChord ? a : b;
            if (pos != 0 && pos != N) {
                return 0;
            }
            int[] ij = ij(p, a, b);
            boolean useV = alongChord == chordAlongV[p];
            int raw = useV ? shape.edgeVRaw(ij[0], ij[1]) : shape.edgeURaw(ij[0], ij[1]);
            boolean forward = alongChord ? chordForward[p] : spanForward[p];
            return forward ? raw : -raw;
        }

        // ---- the ghost ----

        List<BlockPos> placeHere(WingDesign design) {
            int mainLayer = 0, best = -1;
            Map<Integer, Integer> perLayer = new HashMap<>();
            Set<Integer> columns = new HashSet<>();
            for (int p : main) {
                int n = perLayer.merge(layer[p], 1, Integer::sum);
                if (n > best) {
                    best = n;
                    mainLayer = layer[p];
                }
                columns.add(span[p]);
            }
            double c = anchor.centre(), half = design.halfSpan();
            Set<Long> taken = new HashSet<>();
            for (int p : main) {
                taken.add(cellKey(0, front[p], span[p]));
            }
            List<BlockPos> out = new ArrayList<>();
            for (int cs = (int) Math.floor(c - half - 1); cs <= (int) Math.ceil(c + half); cs++) {
                if (cs > sMin && cs < sMax && !columns.contains(cs)) {
                    continue; // a gap between the halves: the fuselage's
                }
                double y = Math.abs(cs + 0.5 - c);
                if (y > half || (cs + 0.5 - c) * anchor.side() < 0) {
                    continue;
                }
                double[] edges = design.at(y);
                for (int cx = (int) Math.floor(anchor.front() + edges[0]); cx < anchor.front() + edges[1]; cx++) {
                    double mid = cx + 0.5 - anchor.front();
                    if (mid < edges[0] || mid > edges[1]) {
                        continue;
                    }
                    if (!taken.contains(cellKey(0, cx, cs))) {
                        BlockPos cell = rel(mainLayer, cx, cs);
                        out.add(upright ? standing(cell, WingAssembly.right(wake)) : cell);
                    }
                }
            }
            return out;
        }

        // ---- keys ----

        BlockPos rel(int y, int cx, int cs) {
            int along = wake.getAxisDirection() == Direction.AxisDirection.POSITIVE ? cx : -cx - 1;
            return wake.getAxis() == Direction.Axis.X ? new BlockPos(along, y, cs) : new BlockPos(cs, y, along);
        }
    }

    private static int[] touching(int coordinate8) {
        int cell = Math.floorDiv(coordinate8, N);
        return Math.floorMod(coordinate8, N) == 0 ? new int[] {cell - 1, cell} : new int[] {cell};
    }

    private static long cellKey(int y, int front, int span) {
        return ((long) (y & 0xfffff) << 44) | ((long) (front & 0x3fffff) << 22) | (span & 0x3fffff);
    }

    private static long pointKey(int y, int x8, int s8) {
        return ((long) (y & 0xfffff) << 44) | ((long) (x8 & 0x3fffff) << 22) | (s8 & 0x3fffff);
    }
}
