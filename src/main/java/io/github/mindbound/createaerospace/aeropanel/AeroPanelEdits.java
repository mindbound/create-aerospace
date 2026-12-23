package io.github.mindbound.createaerospace.aeropanel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Server-side edits of aero panel shapes, the one way hand edits are made (the wrench's payloads and the dev
 * commands come here). Each edit changes only the offsets layer of {@link AeroPanelData}, is checked and held to the
 * limits, and is applied to every panel holding the edited point ({@link AeroPanelSharing}): their copies are set to
 * the edited panel's values at that point, and where a holder's shared edge disagreed with the edited panel's (a
 * schematic pasted beside other panels) the whole shared edge is joined to the edited panel's. A batch is worked out
 * on copies; each edit applies to all its holders or to none; then the changed panels are written together, which
 * sends them to clients.
 *
 * <p>Limits: heights within -0.5 to 1.5 with lower at or below upper; an edge point's in-plane offset within +-0.5
 * block, and out of its cell at most {@link AeroPanelShape#MAX_OUTWARD_RAW}; every row's chord and column's span at
 * least 1/16 block; no cell folded over ({@link AeroPanelShape#isPlanformValid}), in every holder; and an edge moves
 * out of its cell only into a cell that is empty (air, a fluid, anything replaceable) or holds a panel sharing that
 * point, which then moves with it. An edge already out in a cell taken since may move back in, never further out.
 */
public final class AeroPanelEdits {

    private AeroPanelEdits() {}

    public enum Surface { UPPER, LOWER }

    /** The in-plane axis an edge point moves along: u for the edges i = 0 and 8, v for j = 0 and 8. */
    public enum EdgeAxis { U, V }

    /** One edit. Positions are in the level's coordinates (a Sable craft's plot for panels on a craft). */
    public sealed interface Op permits SetHeight, SetEdge, ClearPanel, ClearGroup, SetDesign, SetDesigns, ClearHeights, SetHinges {
        BlockPos pos();
    }

    /**
     * Sets the shown height of point (i, j) on one surface to {@code height} blocks. With {@code lock} the other
     * surface moves by the same amount (the thickness lock).
     */
    public record SetHeight(BlockPos pos, int i, int j, Surface surface, boolean lock, double height) implements Op {}

    /** Sets the shown in-plane offset of edge point (i, j) along {@code axis} to {@code offset} blocks. */
    public record SetEdge(BlockPos pos, int i, int j, EdgeAxis axis, double offset) implements Op {}

    /** Clears the panel's hand edits (and so those of the points it shares). */
    public record ClearPanel(BlockPos pos) implements Op {}

    /**
     * Clears the hand edits of every panel connected to this one; refused for a group of more than {@code limit}
     * panels, or one reaching into unloaded chunks.
     */
    public record ClearGroup(BlockPos pos, int limit) implements Op {
        public ClearGroup(BlockPos pos) {
            this(pos, AeroPanelSharing.GROUP_LIMIT);
        }
    }

    /** Sets the panel's design and clears its hand edits (dev tools and tests). */
    public record SetDesign(BlockPos pos, AeroPanelLayer design) implements Op {}

    /**
     * Sets many panels' design layers at once and keeps their hand edits (the wing diagram's Apply; {@code pos} is
     * the diagram's). It only checks, it moves nothing on its own: at every point whose design moves, the panels that
     * held the same design there before must hold the same again (the caller works the layers out for the whole wing),
     * the point stays within the limits on design + hand edit and reaches no further out of its cell into one that
     * isn't free; no panel folds or narrows. Heights the same way: held the same by the panels that held them the
     * same, and within the height limits with the hand edit on top. All or nothing.
     */
    public record SetDesigns(BlockPos pos, java.util.Map<BlockPos, AeroPanelLayer> designs) implements Op {}

    /**
     * Clears the heights shaped by hand (the hand edits' heights; their edges stay) of these panels at once (the wing
     * diagram's; {@code pos} is the diagram's): refused if a panel left out holds one of their points the same now.
     */
    public record ClearHeights(BlockPos pos, List<BlockPos> panels) implements Op {}

    /** Sets what many panels are of a flap, or with null that they are part of none (the wing diagram's; {@code pos} is the diagram's). */
    public record SetHinges(BlockPos pos, Map<BlockPos, @Nullable AeroPanelHinge> hinges) implements Op {}

    /** What happened to one panel: its block state and its data before and after the batch. */
    public record Change(BlockPos pos, BlockState state, AeroPanelData before, AeroPanelData after) {}

    /** The outcome of a batch: what changed, how many edits applied, were held to a limit, or were refused, and why. */
    public record Result(List<Change> changes, int applied, int clamped, List<String> refused) {
        public boolean changedAnything() {
            return !changes.isEmpty();
        }
    }

    /** Applies a batch of edits in order and writes the panels that changed. */
    public static Result apply(Level level, List<? extends Op> ops) {
        return apply(level, ops, pos -> true);
    }

    /**
     * Applies a batch of edits in order and writes the panels that changed. {@code allowed} is asked for every panel
     * an edit would change (the edited one, the ones sharing its points, a group's), and an edit touching one it
     * refuses is refused. On a client level the same edits predict what the server will send back.
     */
    public static Result apply(Level level, List<? extends Op> ops, Predicate<BlockPos> allowed) {
        return run(new Batch(level, allowed, false), ops);
    }

    /**
     * Client only: works out the edits on the panels' shown data and shows the result as a prediction
     * ({@link AeroPanelBlockEntity#setPrediction}) until the server's answer is in. Same rules as on the server.
     */
    public static Result predict(Level level, List<? extends Op> ops) {
        return run(new Batch(level, pos -> true, true), ops);
    }

    private static Result run(Batch batch, List<? extends Op> ops) {
        for (Op op : ops) {
            Map<BlockPos, AeroPanelData> beforeOp = new LinkedHashMap<>(batch.before);
            Map<BlockPos, AeroPanelData> workingOp = new LinkedHashMap<>(batch.working);
            String refusal;
            try {
                refusal = batch.apply(op);
                batch.checkPlanforms(workingOp);
            } catch (Refused e) {
                refusal = e.getMessage();
                batch.before.clear();
                batch.before.putAll(beforeOp);
                batch.working.clear();
                batch.working.putAll(workingOp);
            }
            if (refusal == null) {
                batch.applied++;
            } else if (refusal.isEmpty()) {
                batch.applied++;
                batch.clamped++;
            } else {
                batch.refused.add(refusal);
            }
        }
        List<Change> changes = batch.commit();
        return new Result(changes, batch.applied, batch.clamped, batch.refused);
    }

    private static final class Refused extends RuntimeException {
        Refused(String message) {
            super(message, null, false, false);
        }
    }

    /** Working copies of the panels a batch touches. */
    private static final class Batch {
        final Level level;
        final Predicate<BlockPos> allowed;
        final boolean predict;
        final Map<BlockPos, AeroPanelData> before = new LinkedHashMap<>();
        final Map<BlockPos, AeroPanelData> working = new LinkedHashMap<>();
        final List<String> refused = new ArrayList<>();
        int applied;
        int clamped;

        Batch(Level level, Predicate<BlockPos> allowed, boolean predict) {
            this.level = level;
            this.allowed = allowed;
            this.predict = predict;
        }

        /** The panel's working data; refuses a missing panel, an unloaded one, one holding newer data or not allowed. */
        AeroPanelData data(BlockPos pos) {
            AeroPanelData data = working.get(pos);
            if (data != null) {
                return data;
            }
            if (!level.isLoaded(pos)) {
                throw new Refused("the panel at " + pos.toShortString() + " isn't loaded");
            }
            if (!(level.getBlockEntity(pos) instanceof AeroPanelBlockEntity panel)) {
                throw new Refused("no aero panel at " + pos.toShortString());
            }
            if (panel.hasKeptData()) {
                throw new Refused("the panel at " + pos.toShortString() + " holds shape data from a newer Aerospace");
            }
            if (!allowed.test(pos)) {
                throw new Refused("the panel at " + pos.toShortString() + " may not be changed here");
            }
            BlockPos key = pos.immutable();
            AeroPanelData found = predict ? panel.getShownData() : panel.getData();
            before.put(key, found);
            working.put(key, found);
            return found;
        }

        BlockState state(BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            if (!AeroPanelSharing.isPanel(state)) {
                throw new Refused("no aero panel at " + pos.toShortString());
            }
            return state;
        }

        /** Null when applied as asked, "" when held to a limit, otherwise why it was refused. */
        String apply(Op op) {
            return switch (op) {
                case SetHeight h -> setHeight(h);
                case SetEdge e -> setEdge(e);
                case ClearPanel c -> clearPanel(c.pos());
                case ClearGroup g -> clearGroup(g.pos(), g.limit());
                case SetDesign d -> setDesign(d);
                case SetDesigns d -> setDesigns(d);
                case ClearHeights c -> clearHeights(c);
                case SetHinges h -> setHinges(h);
            };
        }

        /**
         * Refuses the edit if it folded a planform that wasn't folded before it, or left a row's or column's ends
         * closer than the shortest chord (then the panel would draw them away from where its neighbours do).
         */
        void checkPlanforms(Map<BlockPos, AeroPanelData> beforeOp) {
            for (Map.Entry<BlockPos, AeroPanelData> e : working.entrySet()) {
                AeroPanelData was = beforeOp.containsKey(e.getKey()) ? beforeOp.get(e.getKey()) : before.get(e.getKey());
                AeroPanelShape now = e.getValue().shape();
                if (was == null || now == was.shape()) {
                    continue;
                }
                if (!now.isPlanformValid() && was.shape().isPlanformValid()) {
                    throw new Refused("the edit would fold the panel at " + e.getKey().toShortString() + " over");
                }
                if (now.areExtentsHeld() && !was.shape().areExtentsHeld()) {
                    throw new Refused("the edit would make the panel at " + e.getKey().toShortString() + " narrower than 1/16 block");
                }
            }
        }

        List<AeroPanelSharing.Holder> holdersOf(BlockPos pos, int i, int j) {
            checkIndices(i, j);
            AeroPanelSharing.Holders found = AeroPanelSharing.holders(level, pos, state(pos), i, j);
            if (found.incomplete()) {
                throw new Refused("a panel next to " + pos.toShortString() + " isn't loaded");
            }
            for (AeroPanelSharing.Holder holder : found.holders()) {
                data(holder.pos()); // refuses the whole edit if any holder can't be edited
            }
            return found.holders();
        }

        static void checkIndices(int i, int j) {
            if (i < 0 || j < 0 || i > AeroPanelShape.CELLS || j > AeroPanelShape.CELLS) {
                throw new Refused("no grid point (" + i + ", " + j + ")");
            }
        }

        /**
         * Makes every holder's copy of the point equal to the first holder's; with {@code join}, a holder whose
         * shared edge disagrees with the first holder's anywhere first takes the whole shared edge.
         */
        void spread(List<AeroPanelSharing.Holder> holders, boolean join) {
            AeroPanelSharing.Holder first = holders.getFirst();
            for (int k = 1; k < holders.size(); k++) {
                AeroPanelSharing.Holder h = holders.get(k);
                if (join) {
                    joinIfApart(first.pos(), first.state(), h.pos());
                }
                AeroPanelSharing.PointValues values = AeroPanelSharing.read(working.get(first.pos()), first.axes(), first.i(), first.j());
                working.put(h.pos(), AeroPanelSharing.write(working.get(h.pos()), h.axes(), h.i(), h.j(), values));
            }
        }

        /** If the panel at {@code other} disagrees with the one at {@code pos} at any shared point, it takes them all. */
        void joinIfApart(BlockPos pos, BlockState state, BlockPos other) {
            List<int[]> shared = new ArrayList<>(); // {i, j, otherI, otherJ}
            BlockState otherState = state(other);
            boolean apart = false;
            AeroPanelData mine = working.get(pos);
            AeroPanelData theirs = data(other);
            AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
            AeroPanelFrame.Axes otherAxes = AeroPanelFrame.axes(otherState);
            for (int j = 0; j < AeroPanelShape.GRID; j++) {
                for (int i = 0; i < AeroPanelShape.GRID; i++) {
                    if (!AeroPanelSharing.isOnEdge(i, j)) {
                        continue;
                    }
                    int[] ij = AeroPanelSharing.mapPoint(pos, axes, i, j, other, otherAxes);
                    if (ij == null) {
                        continue;
                    }
                    shared.add(new int[] {i, j, ij[0], ij[1]});
                    apart |= !AeroPanelSharing.read(mine, axes, i, j).equals(AeroPanelSharing.read(theirs, otherAxes, ij[0], ij[1]));
                }
            }
            if (apart) {
                for (int[] p : shared) {
                    theirs = AeroPanelSharing.write(theirs, otherAxes, p[2], p[3], AeroPanelSharing.read(mine, axes, p[0], p[1]));
                }
                working.put(other.immutable(), theirs);
                // a joined corner goes on to the corner's other holders, so no new seam opens there
                for (int[] p : shared) {
                    if (AeroPanelLayer.edgeUIndex(p[2], p[3]) >= 0 && AeroPanelLayer.edgeVIndex(p[2], p[3]) >= 0) {
                        spread(holdersOf(other, p[2], p[3]), false);
                    }
                }
            }
        }

        String setHeight(SetHeight op) {
            if (!Double.isFinite(op.height())) {
                return "not a number: " + op.height();
            }
            List<AeroPanelSharing.Holder> holders = holdersOf(op.pos(), op.i(), op.j());
            BlockPos pos = holders.getFirst().pos();
            AeroPanelData data = working.get(pos);
            AeroPanelShape shape = data.shape();
            int i = op.i(), j = op.j();
            int up = shape.upperRaw(i, j);
            int lo = shape.lowerRaw(i, j);
            // held to a few blocks first, so a huge value can't wrap round in the arithmetic below
            long asked = Math.max(AeroPanelShape.MIN_RAW - AeroPanelShape.SCALE,
                    Math.min(AeroPanelShape.MAX_RAW + AeroPanelShape.SCALE, Math.round(op.height() * AeroPanelShape.SCALE)));
            int newUp;
            int newLo;
            boolean held;
            if (op.lock()) {
                long delta = asked - (op.surface() == Surface.UPPER ? up : lo);
                long kept = Math.max(AeroPanelShape.MIN_RAW - lo, Math.min(AeroPanelShape.MAX_RAW - up, delta));
                held = kept != delta;
                newUp = (int) (up + kept);
                newLo = (int) (lo + kept);
            } else if (op.surface() == Surface.UPPER) {
                newUp = (int) Math.max(Math.max(lo, AeroPanelShape.MIN_RAW), Math.min(AeroPanelShape.MAX_RAW, asked));
                newLo = lo;
                held = newUp != asked;
            } else {
                newLo = (int) Math.max(AeroPanelShape.MIN_RAW, Math.min(Math.min(up, AeroPanelShape.MAX_RAW), asked));
                newUp = up;
                held = newLo != asked;
            }
            AeroPanelLayer offset = data.offset().toBuilder()
                    .upper(i, j, newUp - data.design().upperRaw(i, j))
                    .lower(i, j, newLo - data.design().lowerRaw(i, j)).build();
            working.put(pos, data.withOffset(offset));
            spread(holders, true);
            return held ? "" : null;
        }

        String setEdge(SetEdge op) {
            int i = op.i(), j = op.j();
            checkIndices(i, j);
            boolean onEdge = op.axis() == EdgeAxis.U ? AeroPanelLayer.edgeUIndex(i, j) >= 0 : AeroPanelLayer.edgeVIndex(i, j) >= 0;
            if (!onEdge) {
                return "point (" + i + ", " + j + ") isn't on an edge that moves along " + op.axis();
            }
            if (!Double.isFinite(op.offset())) {
                return "not a number: " + op.offset();
            }
            List<AeroPanelSharing.Holder> holders = holdersOf(op.pos(), i, j);
            AeroPanelSharing.Holder target = holders.getFirst();
            Direction axis = op.axis() == EdgeAxis.U ? target.axes().u() : target.axes().v();
            // the allowed range of the target's value, narrowed by every holder's limits
            long low = -AeroPanelShape.MAX_EDGE_RAW;
            long high = AeroPanelShape.MAX_EDGE_RAW;
            for (AeroPanelSharing.Holder h : holders) {
                // the edit's world axis is +-u or +-v of each holder (same FACING, same plane)
                int du = AeroPanelSharing.dot(axis.getNormal(), h.axes().u());
                boolean alongU = du != 0;
                int sign = alongU ? du : AeroPanelSharing.dot(axis.getNormal(), h.axes().v());
                long[] range = holderRange(h, alongU, holders);
                if (sign > 0) {
                    low = Math.max(low, range[0]);
                    high = Math.min(high, range[1]);
                } else {
                    low = Math.max(low, -range[1]);
                    high = Math.min(high, -range[0]);
                }
            }
            long asked = Math.max(-2L * AeroPanelShape.SCALE, Math.min(2L * AeroPanelShape.SCALE, Math.round(op.offset() * AeroPanelShape.SCALE)));
            AeroPanelShape now = working.get(target.pos()).shape();
            long current = op.axis() == EdgeAxis.U ? now.edgeURaw(i, j) : now.edgeVRaw(i, j);
            long value = Math.max(low, Math.min(high, asked));
            Map<BlockPos, AeroPanelData> snapshot = new LinkedHashMap<>(working);
            setEdgeValue(target, op.axis(), value, holders);
            if (!planformsKept(holders, snapshot)) {
                // the furthest value toward the asked one that folds no holder's cells (each cell's turn is
                // linear in the value, so the values that fold nothing form one interval around the current one)
                long good = current;
                long bad = value;
                while (Math.abs(bad - good) > 1) {
                    long middle = good + (bad - good) / 2;
                    restore(snapshot);
                    setEdgeValue(target, op.axis(), middle, holders);
                    if (planformsKept(holders, snapshot)) {
                        good = middle;
                    } else {
                        bad = middle;
                    }
                }
                restore(snapshot);
                setEdgeValue(target, op.axis(), good, holders);
                value = good;
            }
            return value != asked ? "" : null;
        }

        void setEdgeValue(AeroPanelSharing.Holder target, EdgeAxis axis, long value, List<AeroPanelSharing.Holder> holders) {
            AeroPanelData data = working.get(target.pos());
            AeroPanelLayer.Builder offset = data.offset().toBuilder();
            int i = target.i(), j = target.j();
            if (axis == EdgeAxis.U) {
                offset.edgeU(i, j, (int) (value - data.design().edgeURaw(i, j)));
            } else {
                offset.edgeV(i, j, (int) (value - data.design().edgeVRaw(i, j)));
            }
            working.put(target.pos(), data.withOffset(offset.build()));
            spread(holders, true);
        }

        /** True if no holder's planform folded that wasn't folded in {@code snapshot}. */
        boolean planformsKept(List<AeroPanelSharing.Holder> holders, Map<BlockPos, AeroPanelData> snapshot) {
            for (AeroPanelSharing.Holder h : holders) {
                if (!working.get(h.pos()).shape().isPlanformValid() && snapshot.get(h.pos()).shape().isPlanformValid()) {
                    return false;
                }
            }
            return true;
        }

        void restore(Map<BlockPos, AeroPanelData> snapshot) {
            working.clear();
            working.putAll(snapshot);
        }

        /**
         * The range one holder allows for its own shown offset of the point along u ({@code alongU}) or v: the edge
         * limit; out of the cell no further than {@link AeroPanelShape#MAX_OUTWARD_RAW}; the shortest chord or span
         * with the row's or column's other end where it is now; and no outward move into a cell holding something
         * other than an empty or replaceable block or a holder of this point (for a corner already out along its
         * other axis, the diagonal cell too). An offset already beyond a limit may stay where it is or come back.
         */
        long[] holderRange(AeroPanelSharing.Holder h, boolean alongU, List<AeroPanelSharing.Holder> holders) {
            AeroPanelShape shape = working.get(h.pos()).shape();
            int n = AeroPanelShape.CELLS;
            int i = h.i(), j = h.j();
            long current = alongU ? shape.edgeURaw(i, j) : shape.edgeVRaw(i, j);
            long low = -AeroPanelShape.MAX_EDGE_RAW;
            long high = AeroPanelShape.MAX_EDGE_RAW;
            boolean atStart = alongU ? i == 0 : j == 0; // the edge at the start of the axis; outward is negative
            if (atStart) {
                low = Math.max(low, Math.min(-AeroPanelShape.MAX_OUTWARD_RAW, current));
            } else {
                high = Math.min(high, Math.max(AeroPanelShape.MAX_OUTWARD_RAW, current));
            }
            if (alongU) {
                if (atStart) {
                    high = Math.min(high, Math.max(current, AeroPanelShape.SCALE + shape.edgeURaw(n, j) - AeroPanelShape.MIN_EXTENT_RAW));
                } else {
                    low = Math.max(low, Math.min(current, shape.edgeURaw(0, j) - AeroPanelShape.SCALE + AeroPanelShape.MIN_EXTENT_RAW));
                }
            } else {
                if (atStart) {
                    high = Math.min(high, Math.max(current, AeroPanelShape.SCALE + shape.edgeVRaw(i, n) - AeroPanelShape.MIN_EXTENT_RAW));
                } else {
                    low = Math.max(low, Math.min(current, shape.edgeVRaw(i, 0) - AeroPanelShape.SCALE + AeroPanelShape.MIN_EXTENT_RAW));
                }
            }
            AeroPanelFrame.Axes axes = h.axes();
            Direction out = alongU ? (atStart ? axes.u().getOpposite() : axes.u()) : (atStart ? axes.v().getOpposite() : axes.v());
            BlockPos beside = h.pos().relative(out);
            boolean free = isFree(beside, holders);
            // The edge's points run between its two corners, so where a corner is out across the other axis (or the
            // next point on the edge meeting it there is), the edge passes through the diagonal cell at that end.
            for (int end = 0; end < 2 && free; end++) {
                int ci = alongU ? i : end * n;          // the corner at this end of the moving point's edge
                int cj = alongU ? end * n : j;
                int ni = alongU ? (i == 0 ? 1 : n - 1) : ci; // the point next to that corner on the other edge
                int nj = alongU ? cj : (j == 0 ? 1 : n - 1);
                boolean otherAtStart = end == 0;
                int cornerOther = alongU ? shape.edgeVRaw(ci, cj) : shape.edgeURaw(ci, cj);
                int nextOther = alongU ? shape.edgeVRaw(ni, nj) : shape.edgeURaw(ni, nj);
                boolean otherOut = otherAtStart ? cornerOther < 0 || nextOther < 0 : cornerOther > 0 || nextOther > 0;
                if (otherOut) {
                    Direction otherDir = alongU ? (otherAtStart ? axes.v().getOpposite() : axes.v())
                            : (otherAtStart ? axes.u().getOpposite() : axes.u());
                    free = isFree(beside.relative(otherDir), holders);
                }
            }
            if (!free) {
                if (atStart) {
                    low = Math.max(low, Math.min(0, current));
                } else {
                    high = Math.min(high, Math.max(0, current));
                }
            }
            return new long[] {low, high};
        }

        boolean isFree(BlockPos pos, List<AeroPanelSharing.Holder> holders) {
            for (AeroPanelSharing.Holder h : holders) {
                if (h.pos().equals(pos)) {
                    return true;
                }
            }
            if (level.isOutsideBuildHeight(pos)) {
                return true;
            }
            if (!level.isLoaded(pos)) {
                return AeroPanelSharing.isEmptyPlot(level, pos);
            }
            return AeroPanelSharing.isFree(level.getBlockState(pos));
        }

        String clearPanel(BlockPos pos) {
            AeroPanelData data = data(pos);
            if (!data.hasHandEdits()) {
                return null;
            }
            working.put(pos.immutable(), data.withOffset(AeroPanelLayer.ZERO));
            spreadEdges(pos.immutable());
            return null;
        }

        String clearGroup(BlockPos pos, int limit) {
            AeroPanelSharing.Group found = AeroPanelSharing.groupOf(level, pos, limit + 1);
            List<BlockPos> group = found.panels();
            if (group.isEmpty()) {
                return "no aero panel at " + pos.toShortString();
            }
            if (group.size() > limit) {
                return "the panels joined to " + pos.toShortString() + " are more than " + limit;
            }
            if (found.incomplete()) {
                return "some panels joined to " + pos.toShortString() + " aren't loaded";
            }
            for (BlockPos p : group) {
                data(p);
            }
            for (BlockPos p : group) {
                working.put(p, working.get(p).withOffset(AeroPanelLayer.ZERO));
            }
            return null;
        }

        String setDesign(SetDesign op) {
            working.put(op.pos().immutable(), data(op.pos()).withLayers(op.design(), AeroPanelLayer.ZERO));
            spreadEdges(op.pos().immutable());
            return null;
        }

        // Only points whose design moves are checked: a seam is refused only where the holders agreed before and
        // wouldn't now (one already split, say by a printed schematic, stays as it is), and a point's other holders
        // are looked at only when it moves.
        String setDesigns(SetDesigns op) {
            for (Map.Entry<BlockPos, AeroPanelLayer> e : op.designs().entrySet()) {
                working.put(e.getKey().immutable(), data(e.getKey()).withDesign(e.getValue()));
            }
            for (BlockPos pos : op.designs().keySet()) {
                BlockState state = state(pos);
                AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
                AeroPanelData data = working.get(pos.immutable()), dataWas = before.get(pos.immutable());
                AeroPanelShape was = dataWas.shape(), now = data.shape();
                for (int j = 0; j < AeroPanelShape.GRID; j++) {
                    for (int i = 0; i < AeroPanelShape.GRID; i++) {
                        AeroPanelSharing.PointValues mineAll = AeroPanelSharing.read(data, axes, i, j);
                        AeroPanelSharing.PointValues mineAllWas = AeroPanelSharing.read(dataWas, axes, i, j);
                        Vec3i mine = mineAll.designEdge(), mineWas = mineAllWas.designEdge();
                        boolean heights = !sameHeights(mineAll, mineAllWas);
                        if (mine.equals(mineWas) && !heights) {
                            continue;
                        }
                        if (heights) {
                            // the design on its own and with the hand edit on top within the limits on each surface
                            // (crossing is allowed: the shape takes no thickness there)
                            long up = (long) mineAll.designUpper() + mineAll.offsetUpper();
                            long lo = (long) mineAll.designLower() + mineAll.offsetLower();
                            if (!withinHeights(up) || !withinHeights(lo) || !withinHeights(mineAll.designUpper()) || !withinHeights(mineAll.designLower())) {
                                throw new Refused("the design would put a height of " + pos.toShortString() + " out of range");
                            }
                        }
                        if (!AeroPanelSharing.isOnEdge(i, j)) {
                            continue;
                        }
                        List<AeroPanelSharing.Holder> holders = holdersOf(pos, i, j);
                        for (AeroPanelSharing.Holder h : holders) {
                            AeroPanelSharing.PointValues theirs = AeroPanelSharing.read(working.get(h.pos()), h.axes(), h.i(), h.j());
                            AeroPanelSharing.PointValues theirsWas = AeroPanelSharing.read(before.get(h.pos()), h.axes(), h.i(), h.j());
                            // edges and heights each: a seam where the holders agreed before and wouldn't now
                            if (theirsWas.designEdge().equals(mineWas) && !theirs.designEdge().equals(mine)
                                    || sameHeights(theirsWas, mineAllWas) && !sameHeights(theirs, mineAll)) {
                                throw new Refused("the design would open a seam at " + pos.toShortString());
                            }
                        }
                        if (mine.equals(mineWas)) {
                            continue; // heights alone: an edge already out of range isn't this change's
                        }
                        for (boolean alongU : new boolean[] {true, false}) {
                            boolean onEdge = alongU ? AeroPanelLayer.edgeUIndex(i, j) >= 0 : AeroPanelLayer.edgeVIndex(i, j) >= 0;
                            if (!onEdge) {
                                continue;
                            }
                            int design = alongU ? data.design().edgeURaw(i, j) : data.design().edgeVRaw(i, j);
                            int offset = alongU ? data.offset().edgeURaw(i, j) : data.offset().edgeVRaw(i, j);
                            if (Math.abs((long) design + offset) > AeroPanelShape.MAX_EDGE_RAW) {
                                throw new Refused("the design would move an edge of " + pos.toShortString() + " too far");
                            }
                            boolean atStart = alongU ? i == 0 : j == 0;
                            long shown = alongU ? now.edgeURaw(i, j) : now.edgeVRaw(i, j);
                            long shownWas = alongU ? was.edgeURaw(i, j) : was.edgeVRaw(i, j);
                            long out = atStart ? -shown : shown, outWas = atStart ? -shownWas : shownWas;
                            if (out > 0 && out > outWas) {
                                Direction dir = alongU ? (atStart ? axes.u().getOpposite() : axes.u()) : (atStart ? axes.v().getOpposite() : axes.v());
                                if (out > AeroPanelShape.MAX_OUTWARD_RAW || !isFree(pos.relative(dir), holders)) {
                                    throw new Refused("the design would push " + pos.toShortString() + " into a taken cell");
                                }
                            }
                        }
                    }
                }
            }
            return null;
        }

        String setHinges(SetHinges op) {
            op.hinges().forEach((pos, hinge) -> working.put(pos.immutable(), data(pos).withHinge(hinge)));
            return null;
        }

        String clearHeights(ClearHeights op) {
            for (BlockPos pos : op.panels()) {
                AeroPanelData data = data(pos);
                AeroPanelLayer.Builder b = data.offset().toBuilder();
                for (int j = 0; j < AeroPanelShape.GRID; j++) {
                    for (int i = 0; i < AeroPanelShape.GRID; i++) {
                        b.upper(i, j, 0).lower(i, j, 0);
                    }
                }
                working.put(pos.immutable(), data.withOffset(b.build()));
            }
            for (BlockPos pos : op.panels()) {
                AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state(pos));
                for (int j = 0; j < AeroPanelShape.GRID; j++) {
                    for (int i = 0; i < AeroPanelShape.GRID; i++) {
                        AeroPanelSharing.PointValues mine = AeroPanelSharing.read(working.get(pos.immutable()), axes, i, j);
                        AeroPanelSharing.PointValues mineWas = AeroPanelSharing.read(before.get(pos.immutable()), axes, i, j);
                        if (!AeroPanelSharing.isOnEdge(i, j) || sameHandHeights(mine, mineWas)) {
                            continue;
                        }
                        for (AeroPanelSharing.Holder h : holdersOf(pos, i, j)) {
                            AeroPanelSharing.PointValues theirs = AeroPanelSharing.read(working.get(h.pos()), h.axes(), h.i(), h.j());
                            AeroPanelSharing.PointValues theirsWas = AeroPanelSharing.read(before.get(h.pos()), h.axes(), h.i(), h.j());
                            if (sameHandHeights(theirsWas, mineWas) && !sameHandHeights(theirs, mine)) {
                                throw new Refused("clearing would open a seam at " + pos.toShortString());
                            }
                        }
                    }
                }
            }
            return null;
        }

        private static boolean withinHeights(long raw) {
            return raw >= AeroPanelShape.MIN_RAW && raw <= AeroPanelShape.MAX_RAW;
        }

        private static boolean sameHandHeights(AeroPanelSharing.PointValues a, AeroPanelSharing.PointValues b) {
            return a.offsetUpper() == b.offsetUpper() && a.offsetLower() == b.offsetLower();
        }

        private static boolean sameHeights(AeroPanelSharing.PointValues a, AeroPanelSharing.PointValues b) {
            return a.designUpper() == b.designUpper() && a.designLower() == b.designLower();
        }

        /** Gives every point on the panel's edges to the panels sharing it. */
        void spreadEdges(BlockPos pos) {
            for (int j = 0; j < AeroPanelShape.GRID; j++) {
                for (int i = 0; i < AeroPanelShape.GRID; i++) {
                    if (AeroPanelSharing.isOnEdge(i, j)) {
                        spread(holdersOf(pos, i, j), false);
                    }
                }
            }
        }

        List<Change> commit() {
            List<Change> changes = new ArrayList<>();
            for (Map.Entry<BlockPos, AeroPanelData> e : working.entrySet()) {
                AeroPanelData was = before.get(e.getKey());
                if (!e.getValue().equals(was) && level.getBlockEntity(e.getKey()) instanceof AeroPanelBlockEntity panel) {
                    if (predict) {
                        panel.setPrediction(e.getValue());
                    } else {
                        panel.setData(e.getValue());
                    }
                    changes.add(new Change(e.getKey(), panel.getBlockState(), was, e.getValue()));
                }
            }
            return changes;
        }
    }
}
