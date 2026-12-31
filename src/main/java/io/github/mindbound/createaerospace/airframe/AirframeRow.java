package io.github.mindbound.createaerospace.airframe;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The row of blocks that holds a body together, and what its frames find along it. Any block may stand in the row; two frames make a bay if they lie on one line
 * with the same up, at most {@link #REACH} apart, and no air is between them. Which way each looks along the row doesn't matter.
 */
public final class AirframeRow {

    private AirframeRow() {}

    public static final int REACH = 8;
    /** Most frames of one body. */
    public static final int MOST = 128;
    /** What a hoop doesn't go round: wings, sails, propellers, wheels, and what is taken off before the flight. */
    public static final TagKey<Block> OUTSIDE = TagKey.create(Registries.BLOCK, CreateAerospace.id("outside_hoops"));
    /** How high over a seat's bottom a hoop leaves room for a player's head, in blocks. */
    private static final double ROOM = 1.75;
    /** The same over a floor's top: the corner of the roof comes down lower at an open side, and one walks out under it. */
    private static final double HEAD = 2;
    /** So wide a layer, on the row's height or right on it, is a floor someone walks on. */
    private static final double FLOOR = 3;
    /** Contents this many cells to a side don't fit into the widest hoop: a hill, a hangar's wall, a wing's spar. They don't count, only what stands on the row there. */
    private static final int TOO_FAR = 3;
    private static final int HIGH = 8;

    /** What is found on one side of a frame; TURNED: a frame with another up, or of a row that crosses this one. */
    public enum Found { FRAME, NONE, GAP, TURNED, UNKNOWN }

    public record Next(Found found, int distance, @Nullable AirframeBlockEntity frame) {
        public boolean isBay() {
            return found == Found.FRAME;
        }
    }

    public static boolean isFrame(BlockState state) {
        return state.is(AerospaceRegistry.AIRFRAME);
    }

    public static boolean isOfRow(BlockState state) {
        return isFrame(state) || state.is(AerospaceRegistry.AIRFRAME_SPACER);
    }

    /** Not to be loaded for this: only a server's level loads what is asked for. */
    private static boolean isUnknown(Level level, BlockPos pos) {
        return level instanceof ServerLevel && !AeroPanelSharing.isKnown(level, pos);
    }

    /** Air, water, grass, snow, a torch, a body's own hull: nothing that holds a row together or fills a body. */
    static boolean isNothing(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return CellBlock.isCell(s) || s.getCollisionShape(level, pos).isEmpty();
    }

    static Direction along(BlockState frame, boolean one) {
        Direction v = AeroPanelFrame.axes(frame).v();
        return one ? v : v.getOpposite();
    }

    /** The next frame on the side a frame's v axis points to, or on the other one. */
    public static Next next(Level level, BlockPos pos, BlockState state, boolean one) {
        return next(level, pos, along(state, one), AeroPanelFrame.axes(state).facing());
    }

    private static Next next(Level level, BlockPos pos, Direction way, @Nullable Direction up) {
        boolean crossed = false;
        for (int n = 1; n <= REACH; n++) {
            BlockPos p = pos.relative(way, n);
            if (isUnknown(level, p)) {
                return new Next(Found.UNKNOWN, n, null);
            }
            if (isNothing(level, p)) {
                return new Next(crossed ? Found.TURNED : Found.GAP, n, null);
            }
            BlockState s = level.getBlockState(p);
            if (isFrame(s) && along(s, true).getAxis() == way.getAxis()) {
                return up != null && AeroPanelFrame.axes(s).facing() != up ? new Next(Found.TURNED, n, null)
                        : level.getBlockEntity(p) instanceof AirframeBlockEntity f ? new Next(Found.FRAME, n, f) : new Next(Found.UNKNOWN, n, null);
            }
            crossed |= isFrame(s); // another row's, crossing this one, is a block like any other
        }
        return new Next(crossed ? Found.TURNED : Found.NONE, REACH + 1, null);
    }

    /**
     * The other half of a bay.
     *
     * @param one      which of its frame's sides that is
     * @param mirrored that frame sees left and right the other way round
     */
    public record Across(AirframeBlockEntity frame, boolean one, boolean mirrored) {}

    /** What lies across a frame's bay; null: no bay is on that side. */
    public static @Nullable Across across(AirframeBlockEntity frame, boolean one) {
        Next n = next(frame.getLevel(), frame.getBlockPos(), frame.getBlockState(), one);
        if (!n.isBay()) {
            return null;
        }
        AeroPanelFrame.Axes here = AeroPanelFrame.axes(frame.getBlockState()), there = AeroPanelFrame.axes(n.frame.getBlockState());
        return new Across(n.frame, one != (here.v() == there.v()), here.u() != there.u());
    }

    /** All frames of the body this one belongs to, in their order along the row. */
    public static List<AirframeBlockEntity> body(AirframeBlockEntity frame) {
        LinkedList<AirframeBlockEntity> body = new LinkedList<>(List.of(frame));
        Direction one = along(frame.getBlockState(), true);
        for (Direction way : List.of(one, one.getOpposite())) {
            for (AirframeBlockEntity f = frame; f != null && body.size() < MOST; ) {
                f = next(f.getLevel(), f.getBlockPos(), f.getBlockState(), along(f.getBlockState(), true) == way) instanceof Next n && n.isBay() ? n.frame() : null;
                if (f != null && way == one) {
                    body.addLast(f);
                } else if (f != null) {
                    body.addFirst(f);
                }
            }
        }
        return new ArrayList<>(body);
    }

    /** A block of a row was shot or drilled away: the bodies that end there now stay open. */
    static void torn(Level level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            Next n = next(level, pos, d, null);
            if (n.isBay()) {
                n.frame.tear(along(n.frame.getBlockState(), true) == d.getOpposite());
            }
        }
    }

    /** The nearest frame whose own row runs through {@code pos}; null: there is none. */
    private static @Nullable AirframeBlockEntity nearest(Level level, BlockPos pos) {
        Next best = null;
        for (Direction d : Direction.values()) {
            Next n = next(level, pos, d, null);
            if (n.isBay() && (best == null || n.distance < best.distance)) {
                best = n;
            }
        }
        return best == null ? null : best.frame;
    }

    /** The frame at {@code pos}, or the nearest one whose row runs through it; null: there is none. */
    public static @Nullable AirframeBlockEntity at(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof AirframeBlockEntity f ? f : nearest(level, pos);
    }

    /** Whether a spacer isn't drawn; the client's own level knows without looking ({@link AirframeBlockEntity#isHidden}). */
    public static boolean isHidden(Level level, BlockPos spacer) {
        return Stream.of(Direction.values()).map(d -> next(level, spacer, d, null)).anyMatch(n -> n.isBay() && n.frame.spacersInSkin().contains(spacer));
    }

    /** The axis of the row at {@code pos}: the nearest frame's in line, else that of the longest line of spacers and frames through it, {@code usual} among equals. */
    static Direction.Axis axis(Level level, BlockPos pos, Direction.Axis usual) {
        if (at(level, pos) instanceof AirframeBlockEntity f) {
            return along(f.getBlockState(), true).getAxis();
        }
        Direction.Axis best = usual;
        int most = line(level, pos, usual);
        for (Direction.Axis a : Direction.Axis.values()) {
            int n = line(level, pos, a);
            if (n > most) {
                most = n;
                best = a;
            }
        }
        return best;
    }

    private static int line(Level level, BlockPos pos, Direction.Axis axis) {
        int sum = 0;
        for (Direction.AxisDirection d : Direction.AxisDirection.values()) {
            Direction way = Direction.get(d, axis);
            for (int n = 1; n <= REACH && level.isLoaded(pos.relative(way, n)) && isOfRow(level.getBlockState(pos.relative(way, n))); n++) {
                sum++;
            }
        }
        return sum;
    }

    // ---- a hoop's first size -----------------------------------------------------------------------------------------

    /** What a player's hand gives a new frame: where the skin runs between the next hoops, or that one's if there is only one; {@code pulled}: only of those that have been. Null: there is none. */
    static @Nullable Outline between(Look here, Next one, Next other, boolean pulled) {
        Outline a = chosen(one, pulled), b = chosen(other, pulled);
        return a != null && b != null ? a.toward(b, here.plane(true) / (here.plane(true) - here.plane(false))) : a != null ? a : b;
    }

    private static @Nullable Outline chosen(Next n, boolean pulled) {
        return n.isBay() && (n.frame.getData().set() || !pulled) ? n.frame.getData().hoop() : null;
    }

    /** What stands in one block's length of a body, in blocks from the row's middle and bottom. */
    private static final class Slice {
        double aside = 0.5, up = 1, onRow = 1;
        boolean tooFar;
        final double[] left = {0.5, 0}, right = {0.5, 0}, top = {1, 1}; // of the layers a floor can be
    }

    /**
     * A hoop made large enough for what stands in the frame's bays and in its own cell: all that hangs together with the row, from its own height up, but for the next
     * frames' cells, which are theirs, unless their hoops were pulled away from here; and where the body ends as far as its own hoop stands. Null: part of that isn't loaded.
     */
    static @Nullable Outline holding(Outline start, AirframeBlockEntity frame, Next one, Next other) {
        Level level = frame.getLevel();
        BlockPos pos = frame.getBlockPos();
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(frame.getBlockState());
        double plane = Look.of(frame).plane();
        int from = other.isBay() ? 1 - other.distance - away(frame, other, false) : Math.min(0, Mth.floor(plane + 0.5)), to = one.isBay() ? one.distance - 1 + away(frame, one, true) : Math.max(0, Mth.ceil(plane - 0.5));
        Slice[] slices = new Slice[to - from + 1];
        Set<BlockPos> seen = new HashSet<>();
        Deque<BlockPos> open = new ArrayDeque<>();
        for (int n = from; n <= to; n++) {
            slices[n - from] = new Slice();
            seen.add(pos.relative(axes.v(), n));
            open.add(pos.relative(axes.v(), n));
        }
        while (!open.isEmpty()) {
            BlockPos p = open.remove();
            if (isUnknown(level, p)) {
                return null;
            }
            BlockState s = level.getBlockState(p);
            if (isNothing(level, p) || s.is(OUTSIDE)) {
                continue;
            }
            BlockPos r = p.subtract(pos);
            add(slices[along(r, axes.v()) - from], s, s.getCollisionShape(level, p).bounds(), along(r, axes.u()), along(r, axes.facing()), axes);
            for (Direction d : Direction.values()) {
                BlockPos q = p.relative(d), t = q.subtract(pos);
                int z = along(t, axes.v()), h = along(t, axes.facing());
                if (z >= from && z <= to && h >= 0 && h < HIGH && Math.abs(along(t, axes.u())) <= TOO_FAR && seen.add(q)) {
                    open.add(q);
                }
            }
        }
        double aside = 0.5, up = 1;
        for (Slice s : slices) {
            aside = Math.max(aside, s.tooFar ? 0.5 : s.aside);
            up = Math.max(up, s.tooFar ? s.onRow : s.up);
        }
        return start.holding(aside, Math.max(up, room(slices)));
    }

    // how many cells more this side's bay has, as the next hoop was pulled away from here, out of its own cell
    private static int away(AirframeBlockEntity frame, Next next, boolean one) {
        double by = Look.far(frame, one) - next.distance;
        return by > 0.5 ? Mth.ceil(by) : 0;
    }

    private static void add(Slice to, BlockState s, AABB box, int x, int y, AeroPanelFrame.Axes axes) {
        double[] across = span(box, axes.u()), high = span(box, axes.facing());
        double left = 0.5 - x - across[0], right = x - 0.5 + across[1], top = y + (s.getBlock() instanceof SeatBlock ? Math.max(high[1], ROOM) : high[1]);
        to.aside = Math.max(to.aside, Math.max(left, right));
        to.up = Math.max(to.up, top);
        to.tooFar |= Math.abs(x) == TOO_FAR;
        if (x == 0) {
            to.onRow = Math.max(to.onRow, top);
        }
        if (y < to.left.length && !(s.getBlock() instanceof PlateBlock)) { // nobody walks on a console's sides
            to.left[y] = Math.max(to.left[y], left);
            to.right[y] = Math.max(to.right[y], right);
            to.top[y] = Math.max(to.top[y], y + high[1]);
        }
    }

    // the height of a head over the floor, if there is one: two blocks long at least, or a pair of wheel mounts would be one
    private static double room(Slice[] slices) {
        for (int y = 0; y < 2; y++) {
            for (int n = 0; n + 1 < slices.length; n++) {
                if (isFloor(slices[n], y) && isFloor(slices[n + 1], y)) {
                    return Math.max(slices[n].top[y], slices[n + 1].top[y]) + HEAD;
                }
            }
        }
        return 0;
    }

    private static boolean isFloor(Slice s, int y) {
        return !s.tooFar && s.left[y] + s.right[y] >= FLOOR - 1e-6;
    }

    private static int along(BlockPos p, Direction d) {
        return p.getX() * d.getStepX() + p.getY() * d.getStepY() + p.getZ() * d.getStepZ();
    }

    // from where to where a box in its cell reaches along a direction
    private static double[] span(AABB box, Direction d) {
        double a = box.min(d.getAxis()), b = box.max(d.getAxis());
        return d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? new double[] {a, b} : new double[] {1 - b, 1 - a};
    }
}
