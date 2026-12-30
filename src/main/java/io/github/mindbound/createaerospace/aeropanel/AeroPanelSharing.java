package io.github.mindbound.createaerospace.aeropanel;

import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Grid points that neighbouring aero panels share. Panels with the same FACING in the same plane share the points
 * that coincide in world space where nothing has moved: a whole edge with a panel beside it, a corner with a panel
 * diagonally next to it, so up to four panels hold one point. Each holder keeps its own copy of the point's values,
 * in its own grid axes; the invariant is that the copies agree (the same heights, the same in-plane offset in world
 * space) in the design and in the offsets. Panels facing another way don't share points.
 *
 * <p>Because every holder carries the values, a copy of some of the panels (a schematic, a contraption, a Sable
 * craft) keeps them. Panels are found through a {@link BlockGetter}; positions whose chunk isn't loaded are reported
 * rather than loaded.
 */
public final class AeroPanelSharing {

    private AeroPanelSharing() {}

    /** Most panels one group search visits (a wing of a few dozen panels is typical). */
    public static final int GROUP_LIMIT = 4096;

    /** One holder of a grid point: the panel's position, its state and the point's indices in its own grid. */
    public record Holder(BlockPos pos, BlockState state, int i, int j) {
        public AeroPanelFrame.Axes axes() {
            return AeroPanelFrame.axes(state);
        }
    }

    /** The holders of a point, the panel itself first, and whether some neighbouring cell couldn't be looked at. */
    public record Holders(List<Holder> holders, boolean incomplete) {}

    /** A grid point's values in world terms, so they can be written into any holder. */
    public record PointValues(int designUpper, int designLower, int offsetUpper, int offsetLower,
                              Vec3i designEdge, Vec3i offsetEdge) {}

    public static boolean isOnEdge(int i, int j) {
        return i == 0 || j == 0 || i == AeroPanelShape.CELLS || j == AeroPanelShape.CELLS;
    }

    public static boolean isPanel(BlockState state) {
        return state.getBlock() instanceof AeroPanelBlock && state.getValue(AeroPanelBlock.PART) != AeroPanelBlock.Part.SKIN;
    }

    /**
     * Every panel holding point (i, j) of the panel at {@code pos}, itself first. Neighbours are looked for only
     * across the edges the point lies on, and only in loaded chunks when {@code level} is a {@link Level}.
     */
    public static Holders holders(BlockGetter level, BlockPos pos, BlockState state, int i, int j) {
        List<Holder> holders = new ArrayList<>(4);
        holders.add(new Holder(pos, state, i, j));
        if (!isOnEdge(i, j)) {
            return new Holders(holders, false);
        }
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
        int last = AeroPanelShape.CELLS;
        boolean incomplete = false;
        int ua = i == 0 ? -1 : i == last ? 1 : 0;
        int vb = j == 0 ? -1 : j == last ? 1 : 0;
        // edge neighbours first, then the diagonal one, so a point is always taken from the same neighbour first
        int[][] steps = {{ua, 0}, {0, vb}, {ua, vb}};
        for (int k = 0; k < steps.length; k++) {
            int a = steps[k][0];
            int b = steps[k][1];
            if (k < 2 ? a == 0 && b == 0 : a == 0 || b == 0) {
                continue;
            }
            BlockPos q = pos.relative(axes.u(), a).relative(axes.v(), b);
            if (level.isOutsideBuildHeight(q)) {
                continue; // nothing can be there
            }
            if (level instanceof Level world && !world.isLoaded(q)) {
                incomplete |= !isEmptyPlot(world, q);
                continue;
            }
            BlockState other = level.getBlockState(q);
            if (!isPanel(other) || other.getValue(AeroPanelBlock.FACING) != axes.facing()) {
                continue;
            }
            int[] ij = mapPoint(pos, axes, i, j, q, AeroPanelFrame.axes(other));
            if (ij != null) {
                holders.add(new Holder(q, other, ij[0], ij[1]));
            }
        }
        return new Holders(holders, incomplete);
    }

    /**
     * The indices in the panel at {@code q} (axes {@code to}) of the world point where point (i, j) of the panel at
     * {@code pos} lies when nothing has moved, or null if that isn't one of its grid points.
     */
    @Nullable
    public static int[] mapPoint(BlockPos pos, AeroPanelFrame.Axes from, int i, int j, BlockPos q, AeroPanelFrame.Axes to) {
        Vec3 local = AeroPanelFrame.position(from, i, j, 0).add(pos.getX() - q.getX(), pos.getY() - q.getY(), pos.getZ() - q.getZ());
        double[] ijh = AeroPanelFrame.gridCoordinates(to, local);
        long ti = Math.round(ijh[0]);
        long tj = Math.round(ijh[1]);
        if (Math.abs(ijh[0] - ti) > 1e-6 || Math.abs(ijh[1] - tj) > 1e-6 || Math.abs(ijh[2]) > 1e-6
                || ti < 0 || tj < 0 || ti > AeroPanelShape.CELLS || tj > AeroPanelShape.CELLS) {
            return null;
        }
        return new int[] {(int) ti, (int) tj};
    }

    /** Whether a panel's edge may reach into a cell with this in it: nothing solid, or a hook or a servo, which are small and often stand right beside a wing. */
    public static boolean isFree(BlockState state) {
        return state.canBeReplaced() || state.is(AerospaceRegistry.FITTINGS) || state.is(AerospaceRegistry.CELL);
    }

    /**
     * True for a position on a Sable craft's plot whose chunk isn't there because it holds nothing (Sable leaves a
     * plot's empty chunks out): it counts as air, not as unknown.
     */
    public static boolean isEmptyPlot(Level level, BlockPos pos) {
        return Sable.HELPER.getContaining(level, pos) != null;
    }

    /** Whether a cell is loaded, an empty part of a craft's plot, or outside the build height (empty for sure). */
    public static boolean isKnown(Level level, BlockPos pos) {
        return level.isLoaded(pos) || isEmptyPlot(level, pos) || level.isOutsideBuildHeight(pos);
    }

    /** Point (i, j)'s values in a panel's data, its in-plane offsets as world vectors. */
    public static PointValues read(AeroPanelData data, AeroPanelFrame.Axes axes, int i, int j) {
        AeroPanelLayer d = data.design();
        AeroPanelLayer o = data.offset();
        return new PointValues(d.upperRaw(i, j), d.lowerRaw(i, j), o.upperRaw(i, j), o.lowerRaw(i, j),
                edgeVector(axes, d.edgeURaw(i, j), d.edgeVRaw(i, j)), edgeVector(axes, o.edgeURaw(i, j), o.edgeVRaw(i, j)));
    }

    /** A panel's data with point (i, j) set to the given values, mapped into its own axes. */
    public static AeroPanelData write(AeroPanelData data, AeroPanelFrame.Axes axes, int i, int j, PointValues values) {
        AeroPanelLayer.Builder d = data.design().toBuilder().upper(i, j, values.designUpper()).lower(i, j, values.designLower());
        AeroPanelLayer.Builder o = data.offset().toBuilder().upper(i, j, values.offsetUpper()).lower(i, j, values.offsetLower());
        d.edgeU(i, j, dot(values.designEdge(), axes.u())).edgeV(i, j, dot(values.designEdge(), axes.v()));
        o.edgeU(i, j, dot(values.offsetEdge(), axes.u())).edgeV(i, j, dot(values.offsetEdge(), axes.v()));
        return data.withLayers(d.build(), o.build());
    }

    /** The world vector of an in-plane offset given along a panel's u and v. */
    public static Vec3i edgeVector(AeroPanelFrame.Axes axes, int alongU, int alongV) {
        Vec3i u = axes.u().getNormal();
        Vec3i v = axes.v().getNormal();
        return new Vec3i(u.getX() * alongU + v.getX() * alongV, u.getY() * alongU + v.getY() * alongV,
                u.getZ() * alongU + v.getZ() * alongV);
    }

    public static int dot(Vec3i vector, Direction direction) {
        Vec3i n = direction.getNormal();
        return vector.getX() * n.getX() + vector.getY() * n.getY() + vector.getZ() * n.getZ();
    }

    /**
     * The panels connected to the one at {@code pos} through shared points (same FACING, same plane, edge or corner
     * neighbours), itself first, at most {@link #GROUP_LIMIT}. Unloaded cells are skipped.
     */
    public static List<BlockPos> group(BlockGetter level, BlockPos pos, int limit) {
        return groupOf(level, pos, limit).panels();
    }

    /** A group of panels, and whether a cell next to one of them couldn't be looked at (an unloaded chunk). */
    public record Group(List<BlockPos> panels, boolean incomplete) {}

    /** {@link #group}, saying whether it had to skip unloaded cells (then some panel may be missing from it). */
    public static Group groupOf(BlockGetter level, BlockPos pos, int limit) {
        BlockState start = level.getBlockState(pos);
        Set<BlockPos> seen = new LinkedHashSet<>();
        boolean incomplete = false;
        if (!isPanel(start)) {
            return new Group(List.of(), false);
        }
        Direction facing = start.getValue(AeroPanelBlock.FACING);
        AeroPanelFrame.Axes plane = AeroPanelFrame.axes(start);
        Deque<BlockPos> queue = new ArrayDeque<>();
        seen.add(pos.immutable());
        queue.add(pos.immutable());
        while (!queue.isEmpty() && seen.size() < limit) {
            BlockPos at = queue.poll();
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    BlockPos q = at.relative(plane.u(), a).relative(plane.v(), b);
                    if ((a == 0 && b == 0) || seen.contains(q) || level.isOutsideBuildHeight(q)) {
                        continue;
                    }
                    if (level instanceof Level world && !world.isLoaded(q)) {
                        incomplete |= !isEmptyPlot(world, q);
                        continue;
                    }
                    BlockState state = level.getBlockState(q);
                    if (isPanel(state) && state.getValue(AeroPanelBlock.FACING) == facing && seen.size() < limit) {
                        seen.add(q);
                        queue.add(q);
                    }
                }
            }
        }
        return new Group(new ArrayList<>(seen), incomplete);
    }

    /** A shared point whose copies disagree: where, and the two holders compared. */
    public record Mismatch(BlockPos pos, int i, int j, BlockPos otherPos, int otherI, int otherJ) {
        @Override
        public String toString() {
            return pos.toShortString() + " (" + i + ", " + j + ") vs " + otherPos.toShortString() + " (" + otherI + ", " + otherJ + ")";
        }
    }

    /**
     * Every shared point among the given panels whose holders disagree, the invariant's check. {@code dataOf} gives
     * each panel's data (the block entity's, or an edit's working copy).
     */
    public static List<Mismatch> mismatches(BlockGetter level, List<BlockPos> panels, Function<BlockPos, AeroPanelData> dataOf) {
        List<Mismatch> found = new ArrayList<>();
        for (BlockPos pos : panels) {
            BlockState state = level.getBlockState(pos);
            if (!isPanel(state)) {
                continue;
            }
            AeroPanelData data = dataOf.apply(pos);
            if (data == null) {
                continue;
            }
            AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
            for (int j = 0; j < AeroPanelShape.GRID; j++) {
                for (int i = 0; i < AeroPanelShape.GRID; i++) {
                    if (!isOnEdge(i, j)) {
                        continue;
                    }
                    PointValues mine = read(data, axes, i, j);
                    for (Holder other : holders(level, pos, state, i, j).holders()) {
                        if (other.pos().equals(pos)) {
                            continue;
                        }
                        AeroPanelData otherData = dataOf.apply(other.pos());
                        if (otherData != null && !mine.equals(read(otherData, other.axes(), other.i(), other.j()))) {
                            found.add(new Mismatch(pos, i, j, other.pos(), other.i(), other.j()));
                        }
                    }
                }
            }
        }
        return found;
    }

    /** {@link #mismatches} with each panel's block entity data. */
    public static List<Mismatch> mismatches(BlockGetter level, List<BlockPos> panels) {
        return mismatches(level, panels, p -> level.getBlockEntity(p) instanceof AeroPanelBlockEntity be ? be.getData() : null);
    }

    /**
     * A new panel's data. It starts flat; every point it shares with a neighbour takes that neighbour's values (both
     * layers; edge neighbours before diagonal ones); each edge's other points run straight between the edge's two
     * ends, so a shared corner or edge slopes away instead of standing up as a step; and the inner points are blended
     * from the edges (a Coons patch), the design on its middle and thickness so it never turns inside out. A panel
     * with no neighbours stays flat.
     */
    public static AeroPanelData adopt(BlockGetter level, BlockPos pos, BlockState state, Map<BlockPos, AeroPanelData> known) {
        AeroPanelData data = AeroPanelData.DEFAULT;
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
        boolean[] adopted = new boolean[AeroPanelShape.POINTS];
        boolean any = false;
        for (int j = 0; j < AeroPanelShape.GRID; j++) {
            for (int i = 0; i < AeroPanelShape.GRID; i++) {
                if (!isOnEdge(i, j)) {
                    continue;
                }
                for (Holder other : holders(level, pos, state, i, j).holders()) {
                    if (other.pos().equals(pos)) {
                        continue;
                    }
                    AeroPanelData otherData = known.computeIfAbsent(other.pos(),
                            p -> level.getBlockEntity(p) instanceof AeroPanelBlockEntity be && !be.hasKeptData() ? be.getData() : null);
                    if (otherData != null) {
                        data = write(data, axes, i, j, read(otherData, other.axes(), other.i(), other.j()));
                        adopted[AeroPanelShape.index(i, j)] = true;
                        any = true;
                        break;
                    }
                }
            }
        }
        if (!any) {
            return data;
        }
        AeroPanelData filled = data.withLayers(fill(data.design(), adopted, true), fill(data.offset(), adopted, false));
        return keepFreeEdgesIn(level, pos, axes, filled, adopted);
    }

    /**
     * A free edge point (shared with no one) that the fill left reaching out of the cell into a cell that is taken
     * (by anything but air, a fluid or other replaceable blocks) is pulled back to the cell's edge, in the offsets.
     */
    private static AeroPanelData keepFreeEdgesIn(BlockGetter level, BlockPos pos, AeroPanelFrame.Axes axes, AeroPanelData data, boolean[] adopted) {
        AeroPanelShape shape = data.shape();
        AeroPanelLayer.Builder offset = data.offset().toBuilder();
        boolean changed = false;
        int n = AeroPanelShape.CELLS;
        for (int j = 0; j <= n; j++) {
            for (int i = 0; i <= n; i++) {
                if (!isOnEdge(i, j) || adopted[AeroPanelShape.index(i, j)]) {
                    continue;
                }
                for (int axis = 0; axis < 2; axis++) {
                    boolean alongU = axis == 0;
                    int value = alongU ? shape.edgeURaw(i, j) : shape.edgeVRaw(i, j);
                    boolean atStart = alongU ? i == 0 : j == 0;
                    boolean onThisEdge = alongU ? (i == 0 || i == n) : (j == 0 || j == n);
                    boolean out = atStart ? value < 0 : value > 0;
                    if (!onThisEdge || !out) {
                        continue;
                    }
                    Direction direction = alongU ? axes.u() : axes.v();
                    BlockPos beside = pos.relative(atStart ? direction.getOpposite() : direction);
                    boolean free = level.isOutsideBuildHeight(beside) || (level instanceof Level world && !world.isLoaded(beside)
                            ? level instanceof Level w && isEmptyPlot(w, beside) : isFree(level.getBlockState(beside)));
                    if (!free) {
                        if (alongU) {
                            offset.edgeU(i, j, -data.design().edgeURaw(i, j));
                        } else {
                            offset.edgeV(i, j, -data.design().edgeVRaw(i, j));
                        }
                        changed = true;
                    }
                }
            }
        }
        return changed ? data.withOffset(offset.build()) : data;
    }

    /**
     * The layer with its free edge points (not in {@code fixed}) straight between their edge's two ends, heights and
     * in-plane offsets, and its inner points blended from the edges by a discrete Coons patch: on the middle and the
     * thickness (kept at 0 or more) for a design, on each surface for offsets.
     */
    public static AeroPanelLayer fill(AeroPanelLayer layer, boolean[] fixed, boolean design) {
        int n = AeroPanelShape.CELLS;
        AeroPanelLayer.Builder edges = layer.toBuilder();
        for (int side = 0; side < 4; side++) {
            for (int k = 1; k < n; k++) {
                int i = side == 0 ? 0 : side == 1 ? n : k;
                int j = side == 2 ? 0 : side == 3 ? n : k;
                if (fixed[AeroPanelShape.index(i, j)]) {
                    continue;
                }
                int i0 = side < 2 ? i : 0, j0 = side < 2 ? 0 : j;   // the edge's first end
                int i1 = side < 2 ? i : n, j1 = side < 2 ? n : j;   // its last end
                double t = k / (double) n;
                edges.upper(i, j, lerp(layer.upperRaw(i0, j0), layer.upperRaw(i1, j1), t));
                edges.lower(i, j, lerp(layer.lowerRaw(i0, j0), layer.lowerRaw(i1, j1), t));
                if (side < 2) {
                    edges.edgeU(i, j, lerp(layer.edgeURaw(i0, j0), layer.edgeURaw(i1, j1), t));
                } else {
                    edges.edgeV(i, j, lerp(layer.edgeVRaw(i0, j0), layer.edgeVRaw(i1, j1), t));
                }
            }
        }
        AeroPanelLayer framed = edges.build();
        AeroPanelLayer.Builder out = framed.toBuilder();
        for (int j = 1; j < n; j++) {
            for (int i = 1; i < n; i++) {
                if (design) {
                    double middle = coons((a, b) -> (framed.upperRaw(a, b) + framed.lowerRaw(a, b)) / 2.0, i, j);
                    double thickness = Math.max(0, coons((a, b) -> framed.upperRaw(a, b) - framed.lowerRaw(a, b), i, j));
                    out.upper(i, j, (int) Math.round(middle + thickness / 2));
                    out.lower(i, j, (int) Math.round(middle - thickness / 2));
                } else {
                    out.upper(i, j, (int) Math.round(coons(framed::upperRaw, i, j)));
                    out.lower(i, j, (int) Math.round(coons(framed::lowerRaw, i, j)));
                }
            }
        }
        return out.build();
    }

    private static int lerp(int a, int b, double t) {
        return (int) Math.round(a + (b - a) * t);
    }

    private interface Field {
        double at(int i, int j);
    }

    private static double coons(Field f, int i, int j) {
        int n = AeroPanelShape.CELLS;
        double s = i / (double) n;
        double t = j / (double) n;
        return (1 - s) * f.at(0, j) + s * f.at(n, j) + (1 - t) * f.at(i, 0) + t * f.at(i, n)
                - ((1 - s) * (1 - t) * f.at(0, 0) + s * (1 - t) * f.at(n, 0) + (1 - s) * t * f.at(0, n) + s * t * f.at(n, n));
    }
}
