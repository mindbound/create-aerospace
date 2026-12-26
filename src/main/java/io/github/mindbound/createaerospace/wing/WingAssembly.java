package io.github.mindbound.createaerospace.wing;

import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aero.Glide;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Section;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aero.Strips;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.aero.WingPatch;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelPatch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.phys.Vec3;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A craft's panels turned into its lifting system and the figures of its main wing, in the snapshot's frame (the
 * craft's plot axes, 1 block = 1 m, up = +Y as built). Pure: safe on any thread, given a snapshot.
 *
 * <p>Wings: panels facing the same axis at the same coordinate along it form a layer. Within a layer, panels touching
 * in the plane (edges or corners) form pieces, and pieces side by side across the span, their facing ends at the
 * same chordwise places, join, so the two halves of a wing across a fuselage are one wing while a tailplane or canard
 * behind or ahead of it (split by the fuselage too, or behind a swept wing's tips) stays apart. Pieces in
 * neighbouring layers that touch and overlap chordwise (dihedral built in steps) share a wing number but are cut into
 * strips apart. Panels facing along the flight direction lie broadside to it and are left out.
 *
 * <p>A gap of up to {@link #BRIDGE} blocks across the span between two parts of one wing (a fuselage between the
 * halves) is bridged with carry-through strips, blended from the panels on either side, as a fuselage carries most of
 * a wing's lift across (Arets, 2026-12-21); without them each half would shed its own tip vortex at the gap.
 */
public final class WingAssembly {

    private WingAssembly() {}

    /** The most strips a craft may have (about 0.8 s and 25 MB to build at this size). */
    public static final int STRIP_LIMIT = 1024;
    /** Up as built: the plot's +Y. */
    public static final Vector3D UP = Vector3D.PLUS_J;
    /** The widest gap across the span (blocks) bridged with carry-through strips. */
    public static final int BRIDGE = 3;
    /** Intervals of the tabulated polar, the same nodes {@link Glide#solve} samples. */
    static final int POLAR_INTERVALS = 240;

    public enum Status { OK, NO_WING, TOO_LARGE }

    /**
     * What the snapshot gives, the expensive part (build it off the game thread).
     *
     * @param wake            nose to tail, the direction air flows past the craft in its nominal flight
     * @param wing            each panel's wing number, or -1 for a panel left out (broadside to the flight)
     * @param broadside       how many panels were left out as broadside
     * @param reference       the main wing's number (the horizontal wing with the most projected area), or -1
     * @param polar           the craft's lift and drag polar over {@code alphaLow..alphaHigh}, tabulated; null if
     *                        the main wing has no stall to fly up to
     * @param cleanBestAlpha  the angle of the best glide without universal drag (it needs no mass), or NaN
     * @param referenceCentre the main wing's area-weighted quarter-chord centre: a stand-in centre of mass on the
     *                        ground
     * @param bridges         the carry-through surfaces across gaps, with their wing numbers
     * @param surface         the surface the diagram shows (a wing number): the main wing, or another, or a fin;
     *                        -1 when the surface the diagram was set to is gone
     * @param shown           which panels are that surface: of a fin in one plane above and below a fuselage, the part
     *                        shown ({@link Layout#showing})
     * @param fin             whether it is a fin
     * @param surfaceFigures  that surface's own figures in the craft's flow (the main wing's: {@code figures}); a fin's
     *                        are its shown part's, its lift the side force to the right, its angles those of air from the
     *                        left; null when it is gone
     * @param hinges          the craft's flaps, those that can't turn too. The {@code system} has them all at home; the figures and the polar
     *                        have those that turn (on a craft: those that are out) as they stand with no signal
     */
    public record Geometry(Status status, Direction wake, int[] wing, int broadside, int reference, int strips,
                           @Nullable LiftingSystem system, @Nullable WingFigures figures, @Nullable Glide.Polar polar,
                           double alphaLow, double alphaHigh, double cleanBestAlpha, @Nullable Vector3D referenceCentre,
                           List<Bridge> bridges, int surface, boolean[] shown, boolean fin, @Nullable WingFigures surfaceFigures,
                           List<WingHinges.Hinge> hinges) {
        public boolean ok() {
            return status == Status.OK;
        }
    }

    /** A carry-through surface filling one block of a gap, as a patch in the snapshot's frame; {@code shown}: in the surface shown. */
    public record Bridge(WingPatch patch, int wing, boolean shown) {}

    /** The air a craft flies in: density (mass units per m^3), gravity (m/s^2), Sable's universal drag (1/s). */
    public record Air(double density, double gravity, double universalDrag) {}

    /**
     * The figures that depend on the craft's mass and the air: glide with Sable's universal drag ({@code damped})
     * and without it ({@code clean}), and the static margin at {@code stabilityAlpha} (where the craft's lift
     * coefficient is {@code stabilityLift}); at that angle also the shown surface's own rolling moment coefficient per
     * degree of sideslip ({@link WingFigures#rollPerSideslip}; NaN for a fin, whose figures stand on their side) and the whole craft's yawing one
     * ({@link WingFigures#yawPerSideslip}). {@code handsOff}: the glide it settles into by itself, at the angle it trims at,
     * null if it has none. Null and NaN parts couldn't be worked out (no mass, no air, no stall, no
     * surface).
     */
    public record Flight(@Nullable Glide.Result damped, @Nullable Glide.Result clean, @Nullable Glide.Point handsOff, double stabilityAlpha,
                         double stabilityLift, @Nullable WingFigures.Stability stability, double rollPerSideslip, double yawPerSideslip) {}

    // ---- flight direction ------------------------------------------------------------------------------------------

    /**
     * The craft's default wake, from its horizontal panels: the chord runs along the horizontal axis its largest wing
     * reaches less far on (on a tie, the axis most of its grids' u lies on, then the one all votes below agree on more), and
     * downstream is the way most of them point along it, each panel by whichever of its u and v lies along it (a
     * panel's leading edge is at i = 0, so u points downstream). All of it follows the panels through every rotation
     * and mirror, so turns stored relative to this direction stay right when a craft is turned or copied; only a craft
     * whose panels cancel out exactly falls back to X and positive. Null with no horizontal panel.
     */
    public static @Nullable Direction defaultWake(List<WingPanels.Panel> panels) {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int uAlongX = 0, uAlongZ = 0;
        List<WingPanels.Panel> largest = largest(panels);
        for (WingPanels.Panel p : largest) {
            minX = Math.min(minX, p.rel().getX());
            maxX = Math.max(maxX, p.rel().getX());
            minZ = Math.min(minZ, p.rel().getZ());
            maxZ = Math.max(maxZ, p.rel().getZ());
            if (p.axes().u().getAxis() == Direction.Axis.X) {
                uAlongX++;
            } else {
                uAlongZ++;
            }
        }
        if (largest.isEmpty()) {
            return null;
        }
        int ex = maxX - minX, ez = maxZ - minZ;
        int vx = votes(panels, Direction.Axis.X), vz = votes(panels, Direction.Axis.Z);
        Direction.Axis chord = ex < ez ? Direction.Axis.X : ez < ex ? Direction.Axis.Z
                : uAlongZ != uAlongX ? (uAlongZ > uAlongX ? Direction.Axis.Z : Direction.Axis.X)
                : Math.abs(vz) > Math.abs(vx) ? Direction.Axis.Z : Direction.Axis.X;
        int votes = chord == Direction.Axis.X ? vx : vz;
        return Direction.fromAxisAndDirection(chord,
                votes < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
    }

    // The horizontal panels of the largest wing: of the pieces that hang together (a corner or a step up or down is enough)
    // the one with the most panels, and any with three quarters as many: a wing's halves across a fuselage, one of them
    // short of a panel or an aileron. Its tail far behind isn't in it, or a craft longer than it is wide would fly sideways.
    private static List<WingPanels.Panel> largest(List<WingPanels.Panel> panels) {
        Map<BlockPos, WingPanels.Panel> left = new LinkedHashMap<>();
        for (WingPanels.Panel p : panels) {
            if (p.axes().facing().getAxis() == Direction.Axis.Y) {
                left.put(p.rel(), p);
            }
        }
        List<List<WingPanels.Panel>> pieces = new ArrayList<>();
        while (!left.isEmpty()) {
            List<WingPanels.Panel> piece = new ArrayList<>(List.of(left.remove(left.keySet().iterator().next())));
            for (int i = 0; i < piece.size(); i++) {
                BlockPos at = piece.get(i).rel();
                for (BlockPos near : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
                    WingPanels.Panel p = left.remove(near);
                    if (p != null) {
                        piece.add(p);
                    }
                }
            }
            pieces.add(piece);
        }
        int most = pieces.stream().mapToInt(List::size).max().orElse(0);
        return pieces.stream().filter(p -> 4 * p.size() >= 3 * most).flatMap(List::stream).toList();
    }

    // Each horizontal panel's say on the way downstream along a horizontal axis: its u or v, whichever lies along it.
    private static int votes(List<WingPanels.Panel> panels, Direction.Axis axis) {
        int votes = 0;
        for (WingPanels.Panel p : panels) {
            if (p.axes().facing().getAxis() == Direction.Axis.Y) {
                Direction along = p.axes().u().getAxis() == axis ? p.axes().u() : p.axes().v();
                votes += along.getAxisDirection().getStep();
            }
        }
        return votes;
    }

    /** The craft's right, for a flight against {@code wake}. */
    public static Direction right(Direction wake) {
        return wake.getCounterClockWise();
    }

    /** {@code wake} turned by {@code turns} quarter turns, clockwise seen from above. */
    public static Direction turned(Direction wake, int turns) {
        for (int k = 0; k < Math.floorMod(turns, 4); k++) {
            wake = wake.getClockWise();
        }
        return wake;
    }

    // ---- geometry --------------------------------------------------------------------------------------------------

    /**
     * Which wing each panel belongs to and which wing is the main one, without the aerodynamics (cheap: the server
     * works it out to apply a design).
     *
     * @param wing      each panel's wing number, or -1 for a panel left out (broadside to the flight)
     * @param reference the main wing: the horizontal wing with the most panels; on a tie the higher one, then the one
     *                  further forward (never the order the panels were found in, which depends on where the diagram
     *                  hangs, nor their shapes, which a design changes); -1 with no horizontal wing
     */
    public record Layout(Direction wake, int[] wing, int broadside, int reference, List<Cluster> clusters) {
        /** The same layout with another wing standing as the one to design (a tailplane, a canard). */
        public Layout withReference(int wingNumber) {
            return new Layout(wake, wing, broadside, wingNumber, clusters);
        }

        /** Whether that wing is a fin: its panels face across the flight. */
        public boolean isUpright(List<WingPanels.Panel> panels, int wingNumber) {
            for (int i = 0; i < wing.length; i++) {
                if (wing[i] == wingNumber && wingNumber >= 0) {
                    return panels.get(i).axes().facing().getAxis() != Direction.Axis.Y;
                }
            }
            return false;
        }

        /**
         * The same layout with the surface an offset picks ({@link #surfaceWing}) as the one to design. Of a fin only the part
         * with the picked panel: above and below a fuselage in one plane it is one wing to the air, but two to its designer,
         * each growing from its own root; the other part's panels then belong to no wing. A gap parts it where one of the
         * craft's blocks lies in it against a panel. A tailplane passing through doesn't, unless the fin touches no block at
         * all: then the tailplane (or a wing's tip) is what it grows from, up and down.
         */
        public Layout showing(WingPanels.Snapshot snapshot, @Nullable BlockPos surface) {
            List<WingPanels.Panel> panels = snapshot.panels();
            int number = surfaceWing(this, panels, surface);
            if (surface == null || !isUpright(panels, number)) {
                return withReference(number);
            }
            java.util.TreeMap<Integer, List<BlockPos>> rows = new java.util.TreeMap<>();
            for (int i = 0; i < wing.length; i++) {
                if (wing[i] == number) {
                    rows.computeIfAbsent(panels.get(i).rel().getY(), k -> new ArrayList<>()).add(panels.get(i).rel());
                }
            }
            Direction.Axis plane = right(wake).getAxis();
            int[] rowsOf = part(rows, surface.getY(), c -> snapshot.cell(c) == WingPanels.Cell.BLOCKED);
            if (rows.subMap(rowsOf[0], true, rowsOf[1], true).values().stream().flatMap(List::stream).noneMatch(p -> Direction.stream()
                    .anyMatch(d -> d.getAxis() != plane && snapshot.cell(p.relative(d)) == WingPanels.Cell.BLOCKED))) {
                java.util.Set<BlockPos> held = new java.util.HashSet<>();
                panels.forEach(p -> held.add(p.rel()));
                rowsOf = part(rows, surface.getY(), c -> held.contains(c) || snapshot.cell(c) != WingPanels.Cell.FREE);
            }
            int low = rowsOf[0], high = rowsOf[1];
            int[] part = wing.clone();
            for (int i = 0; i < part.length; i++) {
                int y = panels.get(i).rel().getY();
                part[i] = part[i] == number && (y < low || y > high) ? -1 : part[i];
            }
            return new Layout(wake, part, broadside, number, clusters);
        }

        // The lowest and highest row of the fin's part round one row: up to a gap with something in it against a panel.
        private static int[] part(java.util.TreeMap<Integer, List<BlockPos>> rows, int row, java.util.function.Predicate<BlockPos> parts) {
            java.util.function.BiPredicate<Integer, Integer> parted = (below, above) -> above > below + 1
                    && (rows.get(below).stream().anyMatch(p -> parts.test(p.above())) || rows.get(above).stream().anyMatch(p -> parts.test(p.below())));
            int low = row, high = row;
            for (Integer next = rows.lowerKey(low); next != null && !parted.test(next, low); next = rows.lowerKey(low)) {
                low = next;
            }
            for (Integer next = rows.higherKey(high); next != null && !parted.test(high, next); next = rows.higherKey(high)) {
                high = next;
            }
            return new int[] {low, high};
        }
    }

    /**
     * A surface offset that names the main wing itself (a sheet saved before surfaces could be picked): further down
     * than any snapshot reaches, and within what {@link BlockPos#STREAM_CODEC} carries (y 12 bits), so payloads and
     * synced data take it as it is.
     */
    public static final BlockPos MAIN = new BlockPos(0, -2048, 0);
    /** The marker sheets saved before it was {@link #MAIN} (it doesn't survive the stream codec). */
    public static final BlockPos OLD_MAIN = new BlockPos(0, -(1 << 20), 0);

    /**
     * The surface a diagram shows: the wing or fin holding the panel at {@code surface} (relative to the snapshot's
     * origin, the block the diagram hangs on), -1 if none holds one there now (the panel was broken, or stands broadside
     * to the flight); with none given, the wing of the panel the diagram hangs on, or the main wing when that is no
     * horizontal wing's panel (a fuselage block, or a fin: a sheet hung there names it); {@link #MAIN}: the main wing.
     */
    public static int surfaceWing(Layout layout, List<WingPanels.Panel> panels, @Nullable BlockPos surface) {
        if (MAIN.equals(surface)) {
            return layout.reference();
        }
        BlockPos at = surface != null ? surface : BlockPos.ZERO;
        for (int i = 0; i < panels.size(); i++) {
            WingPanels.Panel p = panels.get(i);
            if (p.rel().equals(at) && (surface != null || p.axes().facing().getAxis() == Direction.Axis.Y) && layout.wing()[i] >= 0) {
                return layout.wing()[i];
            }
        }
        return surface == null ? layout.reference() : -1;
    }

    /** Whether two surface offsets pick one surface now (two panels of one tailplane do; a gone one only itself). */
    public static boolean sameSurface(Layout layout, WingPanels.Snapshot snapshot, @Nullable BlockPos a, @Nullable BlockPos b) {
        Layout la = layout.showing(snapshot, a), lb = layout.showing(snapshot, b);
        return la.reference() < 0 ? java.util.Objects.equals(a, b)
                : la.reference() == lb.reference() && java.util.Arrays.equals(la.wing(), lb.wing());
    }

    /** The layout for the flight direction {@code wake} (horizontal). */
    public static Layout layout(List<WingPanels.Panel> panels, Direction wake) {
        if (!wake.getAxis().isHorizontal()) {
            throw new IllegalArgumentException("the flight direction must be horizontal: " + wake);
        }
        int n = panels.size();
        int[] wing = new int[n];
        java.util.Arrays.fill(wing, -1);

        // layers, then pieces within a layer, then clusters (pieces overlapping chordwise)
        Map<Long, List<Integer>> layers = new LinkedHashMap<>();
        int broadside = 0;
        for (int i = 0; i < n; i++) {
            Direction.Axis axis = panels.get(i).axes().facing().getAxis();
            if (axis == wake.getAxis()) {
                broadside++;
                continue;
            }
            layers.computeIfAbsent(layerKey(axis, panels.get(i).rel().get(axis)), k -> new ArrayList<>()).add(i);
        }
        List<Cluster> clusters = new ArrayList<>();
        for (List<Integer> layer : layers.values()) {
            clusters.addAll(clusters(panels, layer, wake));
        }

        // wing numbers: clusters in neighbouring layers that touch and overlap chordwise share one
        int[] parent = new int[clusters.size()];
        for (int k = 0; k < parent.length; k++) {
            parent[k] = k;
        }
        Map<BlockPos, Integer> clusterAt = new HashMap<>();
        for (int k = 0; k < clusters.size(); k++) {
            for (int i : clusters.get(k).panels) {
                clusterAt.put(panels.get(i).rel(), k);
            }
        }
        for (int k = 0; k < clusters.size(); k++) {
            Cluster a = clusters.get(k);
            for (int i : a.panels) {
                BlockPos p = panels.get(i).rel();
                for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                    Integer other = clusterAt.get(q);
                    if (other != null && other != k) {
                        Cluster b = clusters.get(other);
                        if (a.axis == b.axis && Math.abs(a.coordinate - b.coordinate) == 1
                                && a.chordMin <= b.chordMax && b.chordMin <= a.chordMax) {
                            parent[find(parent, k)] = find(parent, other);
                        }
                    }
                }
            }
        }
        Map<Integer, Integer> numbers = new HashMap<>();
        for (int k = 0; k < clusters.size(); k++) {
            int number = numbers.computeIfAbsent(find(parent, k), r -> numbers.size());
            for (int i : clusters.get(k).panels) {
                wing[i] = number;
            }
        }

        Map<Integer, double[]> footprint = new HashMap<>(); // {panels, sum of heights, sum of fronts}
        for (Cluster c : clusters) {
            if (c.axis == Direction.Axis.Y) {
                for (int i : c.panels) {
                    double[] f = footprint.computeIfAbsent(wing[i], k -> new double[3]);
                    f[0]++;
                    f[1] += panels.get(i).rel().getY();
                    f[2] += front(panels.get(i).rel(), wake);
                }
            }
        }
        int reference = footprint.entrySet().stream()
                .max(Comparator.<Map.Entry<Integer, double[]>>comparingDouble(e -> e.getValue()[0])
                        .thenComparingDouble(e -> e.getValue()[1] / e.getValue()[0])
                        .thenComparingDouble(e -> -e.getValue()[2] / e.getValue()[0]))
                .map(Map.Entry::getKey).orElse(-1);
        return new Layout(wake, wing, broadside, reference, List.copyOf(clusters));
    }

    /** The craft's geometry for the flight direction {@code wake} (horizontal), showing the main wing. */
    public static Geometry build(List<WingPanels.Panel> panels, Direction wake) {
        return build(WingPanels.Snapshot.of(panels), wake, null, true);
    }

    /**
     * The craft's geometry for the flight direction {@code wake} (horizontal), showing the surface {@code surface}
     * picks ({@link #surfaceWing}; with {@code onlyMain}, always the main wing).
     */
    public static Geometry build(WingPanels.Snapshot snapshot, Direction wake, @Nullable BlockPos surface, boolean onlyMain) {
        List<WingPanels.Panel> panels = snapshot.panels();
        Layout layout = layout(panels, wake), showing = onlyMain ? layout : layout.showing(snapshot, surface);
        int surfaceWing = showing.reference();
        List<WingHinges.Hinge> hinges = WingHinges.find(snapshot, wake);
        boolean fin = showing.isUpright(panels, surfaceWing);
        boolean[] shown = new boolean[panels.size()];
        int from = Integer.MAX_VALUE, to = Integer.MIN_VALUE; // its rows
        for (int i = 0; i < shown.length; i++) {
            shown[i] = surfaceWing >= 0 && showing.wing()[i] == surfaceWing;
            from = shown[i] ? Math.min(from, panels.get(i).rel().getY()) : from;
            to = shown[i] ? Math.max(to, panels.get(i).rel().getY()) : to;
        }
        int low = from, high = to;
        double[] ends = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}; // a fin's shown part as drawn: an edge may lie off its block's
        int[] wing = layout.wing();
        int broadside = layout.broadside();
        List<Cluster> clusters = layout.clusters();

        // the places each wing's panels hold, in every layer, so a gap one layer covers isn't bridged in another
        Map<Integer, java.util.Set<Long>> held = new HashMap<>();
        for (Cluster c : clusters) {
            Direction.Axis spanAxis = spanAxis(c.axis, wake.getAxis());
            for (int i : c.panels) {
                BlockPos p = panels.get(i).rel();
                held.computeIfAbsent(wing[i], k -> new java.util.HashSet<>()).add(planeKey(chord(p, wake), p.get(spanAxis)));
            }
        }

        // strips, one cut per cluster (a cut across layers could put two patches on one lattice cell), gaps bridged
        List<Strip> strips = new ArrayList<>();
        List<Bridge> bridges = new ArrayList<>();
        Vector3D w = vector(wake);
        for (Cluster c : clusters) {
            Direction span = Direction.fromAxisAndDirection(spanAxis(c.axis, wake.getAxis()), Direction.AxisDirection.POSITIVE);
            List<WingPatch> patches = new ArrayList<>();
            for (int i : c.panels) {
                WingPatch p = patch(panels.get(i), wake, span);
                patches.add(p);
                for (Vector3D[] line : shown[i] ? p.upper() : new Vector3D[0][]) {
                    ends[0] = Math.min(ends[0], line[0].getY());
                    ends[1] = Math.max(ends[1], line[line.length - 1].getY());
                }
            }
            int number = wing[c.panels.get(0)];
            java.util.Set<Long> heldByWing = held.get(number);
            for (WingPatch b : bridges(patches, (chord, spanIndex) -> heldByWing.contains(planeKey(chord, spanIndex)))) {
                patches.add(b);
                bridges.add(new Bridge(b, number, number == surfaceWing && (!fin || b.spanIndex() >= low && b.spanIndex() <= high)));
            }
            for (Strip s : Strips.cut(number, patches)) {
                strips.add(s.first() == null ? s.withSection(s.section().withoutProfileDrag()) : s); // a bridge's; what it runs through has its own drag
            }
            if (strips.size() > STRIP_LIMIT) {
                return new Geometry(Status.TOO_LARGE, wake, wing, broadside, -1, strips.size(), null, null, null,
                        Double.NaN, Double.NaN, Double.NaN, null, List.of(), -1, shown, fin, null, hinges);
            }
        }

        normalForces(strips, clusters, wing, wake);

        int reference = layout.reference();
        double referenceArea = 0;
        for (Strip s : strips) {
            if (s.wing() == reference) {
                referenceArea += s.area() * Math.abs(s.normal().dotProduct(UP));
            }
        }
        if (reference < 0 || referenceArea <= 1e-9) {
            return new Geometry(Status.NO_WING, wake, wing, broadside, -1, strips.size(), null, null, null,
                    Double.NaN, Double.NaN, Double.NaN, null, List.of(), -1, shown, fin, null, hinges);
        }

        LiftingSystem system = LiftingSystem.of(strips, w);
        LiftingSystem standing = WingHinges.turned(system, hinges.stream().filter(k -> k.fault() == null
                && (snapshot.craft() == null || snapshot.out().contains(k.first()))).toList(), WingHinges.Hinge::rest);
        WingFigures figures = new WingFigures(standing, UP, reference);
        Vector3D centre = Vector3D.ZERO;
        double weight = 0;
        for (Strip s : strips) {
            if (s.wing() == reference) {
                double a = s.area() * Math.abs(s.normal().dotProduct(UP));
                centre = centre.add(a, s.quarterChord());
                weight += a;
            }
        }
        centre = centre.scalarMultiply(1 / weight);

        double lo = figures.zeroLiftAngle() + 0.01, hi = figures.stallAngle();
        Glide.Polar polar = null;
        double cleanBest = Double.NaN;
        if (figures.area() > 0 && Double.isFinite(hi) && hi > lo + 1e-3) {
            polar = Glide.tabulate(figures.polar(), lo, hi, POLAR_INTERVALS);
            // the clean best glide's angle doesn't depend on mass, density or gravity
            Glide.Result unit = Glide.solve(polar, lo, hi, new Glide.Conditions(1, figures.area(), 1, 1, 0, 0));
            if (unit.bestGlide() != null) {
                cleanBest = unit.bestGlide().alpha();
            }
        }
        WingFigures surfaceFigures = surfaceWing == reference ? figures : surfaceWing < 0 ? null
                : new WingFigures(standing, fin ? vector(right(wake)) : UP, s -> s.wing() == surfaceWing
                        && (!fin || s.quarterChord().getY() >= ends[0] && s.quarterChord().getY() <= ends[1]), true);
        return new Geometry(Status.OK, wake, wing, broadside, reference, strips.size(), system, figures, polar,
                lo, hi, cleanBest, centre, List.copyOf(bridges), surfaceWing, shown, fin, surfaceFigures, hinges);
    }

    /**
     * Glide and stability for a mass (NaN or 0 for none: glide is then left out) and a centre of mass in the
     * snapshot's frame (null: the main wing's centre stands in, so the neutral point still shows), with the drag of all that isn't wing.
     */
    public static Flight fly(Geometry g, double mass, @Nullable Vector3D centreOfMass, BodyDrag body, Air air) {
        if (!g.ok()) {
            return new Flight(null, null, null, Double.NaN, Double.NaN, null, Double.NaN, Double.NaN);
        }
        WingFigures f = g.figures();
        Glide.Result damped = null, clean = null;
        Glide.Point handsOff = null;
        if (g.polar() != null && mass > 0 && air.density() > 0 && air.gravity() > 0) {
            Glide.Conditions k = new Glide.Conditions(air.density(), f.area(), mass, air.gravity(), air.universalDrag(), body.area());
            damped = Glide.solve(g.polar(), g.alphaLow(), g.alphaHigh(), k);
            clean = Glide.solve(g.polar(), g.alphaLow(), g.alphaHigh(), k.wingsAlone());
            double trim = centreOfMass == null ? Double.NaN : f.trimAngle(g.polar(), g.alphaLow(), g.alphaHigh(), centreOfMass, body);
            handsOff = Double.isNaN(trim) ? null : Glide.at(f.polar(), trim, k);
        }
        // at the clean best glide, but well below the stall (plain panels glide best right at it, where the
        // margin is meaningless)
        double alpha = Double.NaN;
        if (Double.isFinite(g.alphaHigh())) {
            double belowStall = f.zeroLiftAngle() + 0.7 * (g.alphaHigh() - f.zeroLiftAngle());
            alpha = Double.isFinite(g.cleanBestAlpha()) ? Math.min(g.cleanBestAlpha(), belowStall) : belowStall;
        }
        WingFigures.Stability stability = null;
        double lift = Double.NaN, roll = Double.NaN, yaw = Double.NaN;
        if (Double.isFinite(alpha)) {
            Vector3D centre = centreOfMass != null ? centreOfMass : g.referenceCentre();
            stability = f.stability(centre, alpha);
            roll = g.surfaceFigures() != null && !g.fin() ? g.surfaceFigures().rollPerSideslip(centre, alpha) : Double.NaN;
            yaw = f.yawPerSideslip(centre, alpha);
            lift = g.polar() != null ? g.polar().at(alpha)[0] : f.runtimeCoefficients(alpha)[0];
        }
        return new Flight(damped, clean, handsOff, alpha, lift, stability, roll, yaw);
    }

    /** How far the middle of a craft's foremost blocks lies before its centre of mass; {@code box}: of its blocks, {@code origin}: where the snapshot's frame has its zero. */
    public static double ahead(BoundingBox3ic box, BlockPos origin, Direction wake, Vector3D centreOfMass) {
        return switch (wake.getOpposite()) {
            case EAST -> box.maxX() + 0.5 - origin.getX() - centreOfMass.getX();
            case WEST -> centreOfMass.getX() - (box.minX() + 0.5 - origin.getX());
            case SOUTH -> box.maxZ() + 0.5 - origin.getZ() - centreOfMass.getZ();
            case NORTH -> centreOfMass.getZ() - (box.minZ() + 0.5 - origin.getZ());
            default -> 0;
        };
    }

    /** How much faster than it stalls a craft should fly hands off, in a flat glide: where it just begins to have a steady glide, that lies right at the stall. */
    private static final double SAFE = 1.4;
    /** With more static margin than this a craft isn't tail-heavy: its tail is tilted too much. */
    private static final double BALANCED = 0.15;

    /**
     * The least weight that gives a tail-heavy craft without a steady glide a safe one, put {@code ahead} blocks before its centre of mass; NaN if it isn't one, if a servo
     * holds a flap (what that does is no matter of weight), or if its own weight there doesn't (a light body without its engine takes three quarters of that). More weight at the nose never makes the glide slower, so it is found by halving.
     */
    public static double noseBallast(Geometry g, Flight f, double mass, Vector3D centreOfMass, BodyDrag body, double ahead) {
        if (f.damped() == null || f.stability() == null || !(f.stability().staticMargin() < BALANCED)
                || f.handsOff() != null || g.hinges().stream().anyMatch(h -> h.fault() == null && h.held() != 0)) {
            return Double.NaN;
        }
        // told by the lift, not the speed: a craft with much drag dives, and flies slower than a level one at the same angle
        double most = f.damped().maxLift() / (SAFE * SAFE);
        double low = 0, high = mass;
        for (int step = 0; step < 12; step++) {
            double m = step == 0 ? high : (low + high) / 2;
            Vector3D centre = centreOfMass.subtract(ahead * m / (mass + m), vector(g.wake()));
            double trim = g.figures().trimAngle(g.polar(), g.alphaLow(), g.alphaHigh(), centre, body);
            if (!Double.isNaN(trim) && g.polar().at(trim)[0] <= most) {
                high = m;
            } else if (step == 0) {
                return Double.NaN;
            } else {
                low = m;
            }
        }
        return high;
    }

    /** How fast a craft is taken to fly where its glide isn't known, m/s. */
    private static final double USUAL_SPEED = 20;

    /**
     * What a degree more of a flap does, down (a fin's: to the left), of a wing's two halves both down for the nose, the {@code flap} down and
     * its {@code mirrored} one up for the rest.
     *
     * @param nose  how many degrees the nose settles further up; infinite: past the stall; NaN: it doesn't settle, or
     *              the centre of mass isn't known
     * @param roll  degrees a second at {@code speed}, right wing down
     * @param slip  degrees the nose settles to the left of the way
     * @param speed of the glide the craft settles into, or a usual one, m/s
     */
    public record Effect(double nose, double roll, double slip, double speed) {}

    /** Null where the craft's figures have no angle to fly at. */
    public static @Nullable Effect effect(Geometry g, Flight f, @Nullable Vector3D centreOfMass, WingHinges.Hinge flap, WingHinges.@Nullable Hinge mirrored) {
        double alpha = f.handsOff() != null ? f.handsOff().alpha() : f.stabilityAlpha(), speed = f.handsOff() != null ? f.handsOff().speed() : USUAL_SPEED;
        if (!g.ok() || !Double.isFinite(alpha) || flap.fault() != null) {
            return null;
        }
        Vector3D centre = centreOfMass != null ? centreOfMass : g.referenceCentre();
        double degree = Math.toRadians(1);
        List<WingHinges.Hinge> sound = g.hinges().stream().filter(k -> k.fault() == null).toList();
        LiftingSystem still = turned(g, sound, k -> 0);
        java.util.function.IntFunction<WingFigures.Response> response = other -> g.figures()
                .response(still, turned(g, sound, k -> k.equals(flap) ? degree : k.equals(mirrored) ? other * degree : 0), centre, alpha);
        WingFigures.Response same = response.apply(1), opposed = mirrored == null ? same : response.apply(-1);
        double nose = centreOfMass == null ? Double.NaN : same.nose() > g.alphaHigh() - alpha ? Double.POSITIVE_INFINITY : same.nose();
        return new Effect(Math.toDegrees(nose), opposed.roll() * speed / degree, opposed.slip() / degree, speed);
    }

    private static LiftingSystem turned(Geometry g, List<WingHinges.Hinge> sound, java.util.function.ToDoubleFunction<WingHinges.Hinge> further) {
        return WingHinges.turned(g.system(), sound, k -> k.rest() + further.applyAsDouble(k));
    }

    // ---- bridges and post-stall --------------------------------------------------------------------------------

    /**
     * Carry-through patches for one cluster: where whole columns across the span hold no panel, at most
     * {@link #BRIDGE} wide, between two columns that do, each chordwise place held on both sides gets a patch per
     * missing column, blended linearly from the one side's last grid line to the other's first (a notch in one row
     * is no gap: the column holds a panel elsewhere along the chord). A gap the same wing covers in another layer at
     * any of its places along that chord ({@code held}: a centre section raised over the fuselage) isn't bridged.
     */
    static List<WingPatch> bridges(List<WingPatch> patches, java.util.function.BiPredicate<Integer, Integer> held) {
        Map<Integer, Map<Integer, WingPatch>> columns = new java.util.TreeMap<>();
        for (WingPatch p : patches) {
            columns.computeIfAbsent(p.spanIndex(), k -> new HashMap<>()).put(p.chordIndex(), p);
        }
        List<WingPatch> out = new ArrayList<>();
        Integer previous = null;
        for (int s : columns.keySet()) {
            if (previous != null && s - previous - 1 >= 1 && s - previous - 1 <= BRIDGE) {
                Map<Integer, WingPatch> left = columns.get(previous), right = columns.get(s);
                for (Map.Entry<Integer, WingPatch> e : left.entrySet()) {
                    WingPatch r = right.get(e.getKey());
                    boolean covered = false;
                    for (int g = previous + 1; g < s; g++) {
                        covered |= held.test(e.getKey(), g);
                    }
                    if (r != null && !covered) {
                        out.addAll(bridge(e.getValue(), r));
                    }
                }
            }
            previous = s;
        }
        return out;
    }

    private static List<WingPatch> bridge(WingPatch left, WingPatch right) {
        if (right.normal().dotProduct(left.normal()) < 0) {
            right = right.flipped();
        }
        int nc = left.chordPoints(), ns = left.spanPoints();
        int gap = right.spanIndex() - left.spanIndex() - 1;
        List<WingPatch> out = new ArrayList<>();
        for (int k = 0; k < gap; k++) {
            Vector3D[][] up = new Vector3D[nc][ns], lo = new Vector3D[nc][ns];
            for (int b = 0; b < ns; b++) {
                double t = (k + b / (double) (ns - 1)) / gap;
                for (int a = 0; a < nc; a++) {
                    up[a][b] = left.upper()[a][ns - 1].scalarMultiply(1 - t).add(t, right.upper()[a][0]);
                    lo[a][b] = left.lower()[a][ns - 1].scalarMultiply(1 - t).add(t, right.lower()[a][0]);
                }
            }
            out.add(new WingPatch(left.chordIndex(), left.spanIndex() + 1 + k, up, lo, left.normal(), left.span()));
        }
        return out;
    }

    // Strips.cut sets each cut's post-stall normal force from that cut's aspect ratio; a wing in several layers
    // (dihedral in steps) is several cuts, so every strip gets its whole wing's instead: span along the wing's own
    // span axis, whichever way its panels face.
    private static void normalForces(List<Strip> strips, List<Cluster> clusters, int[] wing, Direction wake) {
        Map<Integer, Vector3D> spanOf = new HashMap<>();
        for (Cluster c : clusters) {
            spanOf.put(wing[c.panels.get(0)], vector(Direction.fromAxisAndDirection(spanAxis(c.axis, wake.getAxis()),
                    Direction.AxisDirection.POSITIVE)));
        }
        Map<Integer, double[]> extent = new HashMap<>(); // {area, min, max}
        for (Strip s : strips) {
            Vector3D axis = spanOf.get(s.wing());
            double[] e = extent.computeIfAbsent(s.wing(), k -> new double[] {0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY});
            e[0] += s.area();
            for (Vector3D p : new Vector3D[] {s.boundStart(), s.boundEnd()}) {
                e[1] = Math.min(e[1], p.dotProduct(axis));
                e[2] = Math.max(e[2], p.dotProduct(axis));
            }
        }
        strips.replaceAll(s -> {
            double[] e = extent.get(s.wing());
            double ar = e[0] > 0 ? (e[2] - e[1]) * (e[2] - e[1]) / e[0] : 0;
            return s.withSection(s.section().withNormalForce(Section.normalForceAt90(ar)));
        });
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    /** One layer's panels that make one surface (pieces side by side across the span). */
    static final class Cluster {
        final Direction.Axis axis;
        final int coordinate;
        final List<Integer> panels = new ArrayList<>();
        /** Each spanwise column's chordwise range {min, max}. */
        final Map<Integer, int[]> columns = new HashMap<>();
        int chordMin = Integer.MAX_VALUE, chordMax = Integer.MIN_VALUE, spanMin = Integer.MAX_VALUE, spanMax = Integer.MIN_VALUE;

        Cluster(Direction.Axis axis, int coordinate) {
            this.axis = axis;
            this.coordinate = coordinate;
        }

        void add(int panel, int chord, int span) {
            panels.add(panel);
            chordMin = Math.min(chordMin, chord);
            chordMax = Math.max(chordMax, chord);
            spanMin = Math.min(spanMin, span);
            spanMax = Math.max(spanMax, span);
            int[] r = columns.computeIfAbsent(span, k -> new int[] {chord, chord});
            r[0] = Math.min(r[0], chord);
            r[1] = Math.max(r[1], chord);
        }

        void addAll(Cluster other) {
            panels.addAll(other.panels);
            chordMin = Math.min(chordMin, other.chordMin);
            chordMax = Math.max(chordMax, other.chordMax);
            spanMin = Math.min(spanMin, other.spanMin);
            spanMax = Math.max(spanMax, other.spanMax);
            other.columns.forEach((span, r) -> columns.merge(span, r.clone(), (a, b) -> new int[] {Math.min(a[0], b[0]), Math.max(a[1], b[1])}));
        }

        /** Side by side across the span: apart along it, the columns facing each other at overlapping chordwise places. */
        boolean besides(Cluster other) {
            int[] mine, theirs;
            if (spanMax < other.spanMin) {
                mine = columns.get(spanMax);
                theirs = other.columns.get(other.spanMin);
            } else if (other.spanMax < spanMin) {
                mine = columns.get(spanMin);
                theirs = other.columns.get(other.spanMax);
            } else {
                return false;
            }
            return mine[0] <= theirs[1] && theirs[0] <= mine[1];
        }
    }

    // One layer's pieces (touching in the plane), joined where they lie side by side across the span (wing halves across
    // a fuselage); a tail behind them, split by the fuselage or behind a swept wing's tips, faces nothing of theirs.
    private static List<Cluster> clusters(List<WingPanels.Panel> panels, List<Integer> layer, Direction wake) {
        Direction.Axis axis = panels.get(layer.get(0)).axes().facing().getAxis();
        int coordinate = panels.get(layer.get(0)).rel().get(axis);
        Direction.Axis spanAxis = spanAxis(axis, wake.getAxis());
        Map<Long, Integer> at = new HashMap<>();
        for (int i : layer) {
            BlockPos p = panels.get(i).rel();
            at.put(planeKey(chord(p, wake), p.get(spanAxis)), i);
        }
        List<Cluster> pieces = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int start : layer) {
            if (!seen.add(start)) {
                continue;
            }
            Cluster piece = new Cluster(axis, coordinate);
            ArrayDeque<Integer> queue = new ArrayDeque<>(List.of(start));
            while (!queue.isEmpty()) {
                int i = queue.poll();
                BlockPos p = panels.get(i).rel();
                int c = chord(p, wake), s = p.get(spanAxis);
                piece.add(i, c, s);
                for (int dc = -1; dc <= 1; dc++) {
                    for (int ds = -1; ds <= 1; ds++) {
                        Integer j = at.get(planeKey(c + dc, s + ds));
                        if (j != null && seen.add(j)) {
                            queue.add(j);
                        }
                    }
                }
            }
            pieces.add(piece);
        }
        int[] parent = new int[pieces.size()];
        for (int k = 0; k < parent.length; k++) {
            parent[k] = k;
        }
        for (int a = 0; a < pieces.size(); a++) {
            for (int b = a + 1; b < pieces.size(); b++) {
                if (pieces.get(a).besides(pieces.get(b))) {
                    parent[find(parent, a)] = find(parent, b);
                }
            }
        }
        Map<Integer, Cluster> joined = new LinkedHashMap<>();
        for (int k = 0; k < pieces.size(); k++) {
            Cluster root = joined.get(find(parent, k));
            if (root == null) {
                joined.put(find(parent, k), pieces.get(k));
            } else {
                root.addAll(pieces.get(k));
            }
        }
        return new ArrayList<>(joined.values());
    }

    static WingPatch patch(WingPanels.Panel panel, Direction wake, Direction span) {
        AeroPanelFrame.Axes axes = panel.axes();
        boolean chordAlongV = axes.v().getAxis() == wake.getAxis();
        Direction chordDir = chordAlongV ? axes.v() : axes.u();
        Direction spanDir = chordAlongV ? axes.u() : axes.v();
        BlockPos p = panel.rel();
        Vec3 c = AeroPanelFrame.position(axes, 0, 0, 0);
        Vector3D corner = new Vector3D(p.getX() + c.x, p.getY() + c.y, p.getZ() + c.z);
        return AeroPanelPatch.of(panel.data().shape(), chord(p, wake), p.get(span.getAxis()), corner,
                vector(axes.u()), vector(axes.v()), vector(axes.facing()), chordAlongV, chordDir != wake, spanDir != span).from(p);
    }

    private static int chord(BlockPos p, Direction wake) {
        return p.get(wake.getAxis()) * wake.getAxisDirection().getStep();
    }

    /**
     * Where the cell's leading side lies along the flight, in blocks counted downstream (the cell covers front to
     * front + 1): its coordinate along the wake axis for a wake toward positive, the far side for one toward negative.
     */
    public static int front(BlockPos p, Direction wake) {
        return wake.getAxisDirection() == Direction.AxisDirection.POSITIVE ? p.get(wake.getAxis()) : -p.get(wake.getAxis()) - 1;
    }

    /** The positive direction of the span axis of a layer facing along {@code facing}, for flight along {@code wake}. */
    public static Direction spanDirection(Direction.Axis facing, Direction wake) {
        return Direction.fromAxisAndDirection(spanAxis(facing, wake.getAxis()), Direction.AxisDirection.POSITIVE);
    }

    static Direction.Axis spanAxis(Direction.Axis facing, Direction.Axis chord) {
        for (Direction.Axis a : Direction.Axis.values()) {
            if (a != facing && a != chord) {
                return a;
            }
        }
        throw new IllegalArgumentException("a layer facing along the flight has no span");
    }

    private static long layerKey(Direction.Axis axis, int coordinate) {
        return ((long) axis.ordinal() << 32) | (coordinate & 0xffffffffL);
    }

    private static long planeKey(int chord, int span) {
        return ((long) chord << 32) | (span & 0xffffffffL);
    }

    private static int find(int[] parent, int k) {
        while (parent[k] != k) {
            parent[k] = parent[parent[k]];
            k = parent[k];
        }
        return k;
    }

    public static Vector3D vector(Vec3i p) {
        return new Vector3D(p.getX(), p.getY(), p.getZ());
    }

    public static Vector3D vector(Direction d) {
        return new Vector3D(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    /** The middle of a block's cell. */
    public static Vector3D middle(BlockPos p) {
        return new Vector3D(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
    }
}
