package io.github.mindbound.createaerospace.wing;

import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Section;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aero.WingPatch;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHinge;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHingeBar;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * The flaps among a craft's panels: which panels say they are one ({@link AeroPanelHinge}), whether they can turn, and about what
 * line. The server's keeper ({@link WingFlaps}) and the wing design diagram both read them here. Places are those of the panels given.
 */
public final class WingHinges {

    private WingHinges() {}

    public static final int CELL_LIMIT = 64;
    /** The flaps of a craft beyond these stay home: every two of them take a joint. */
    public static final int FLAP_LIMIT = 16; // shortcut: only a drawn frame is refused over it (not an undo, a schematic); the last in place stay home then. Check there too if it comes up
    /** The share of its chord an all-moving surface turns about: where the air pushes, so it takes little to hold. */
    private static final double BALANCE = 0.25;

    private static final String MISSING = "a panel of it is missing";

    /** A box of blocks, both corners in it. */
    public record Box(BlockPos from, BlockPos to) {
        public static Box of(BlockPos a, BlockPos b) {
            return new Box(BlockPos.min(a, b), BlockPos.max(a, b));
        }

        public boolean holds(@Nullable Object at) {
            return at instanceof BlockPos p && p.getX() >= from.getX() && p.getX() <= to.getX() && p.getY() >= from.getY()
                    && p.getY() <= to.getY() && p.getZ() >= from.getZ() && p.getZ() <= to.getZ();
        }

        public boolean meets(Box o) {
            return from.getX() <= o.to.getX() && to.getX() >= o.from.getX() && from.getY() <= o.to.getY() && to.getY() >= o.from.getY()
                    && from.getZ() <= o.to.getZ() && to.getZ() >= o.from.getZ();
        }

        /** How many blocks along an axis. */
        public long size(Direction.Axis axis) {
            return (long) to.get(axis) - from.get(axis) + 1;
        }

        /** Each side first: the corners may come from anywhere. */
        public boolean isTooLarge() {
            return size(Direction.Axis.X) > CELL_LIMIT || size(Direction.Axis.Y) > CELL_LIMIT || size(Direction.Axis.Z) > CELL_LIMIT
                    || size(Direction.Axis.X) * size(Direction.Axis.Y) * size(Direction.Axis.Z) > CELL_LIMIT;
        }

        public List<BlockPos> cells() {
            return BlockPos.betweenClosedStream(from, to).map(BlockPos::immutable).toList();
        }
    }

    /** How a flap stands and how far it goes, tenths of a degree, down positive (a fin's: to the left) but {@code up}, which is so far up. */
    public record Angles(int neutral, int down, int up) {
        /** What a new flap starts with. */
        public static final Angles USUAL = new Angles(0, 200, 200);

        public boolean isValid() {
            return down <= AeroPanelHinge.MOST && up <= AeroPanelHinge.MOST && neutral <= down && neutral >= -up && down >= -AeroPanelHinge.MOST && up >= -AeroPanelHinge.MOST;
        }
    }

    /**
     * A flap as its panels say it is.
     *
     * @param first      its first panel, which keeps what it has
     * @param flow       the way the air goes along it
     * @param allMoving  it turns as a whole, about a quarter of its chord; else about its front edge
     * @param awayIsDown whether away from the panels' FACING is down (a fin's: to the left)
     * @param point      on the hinge line; null when a panel is missing
     * @param axis       along it, unit: about it, down is positive
     * @param fault      why it can't turn, null: it can
     * @param held       what its servos pull with no signal ({@link WingPanels.Snapshot#held}), as {@link #angle} takes it
     */
    public record Hinge(BlockPos first, Box box, Direction facing, Direction flow, boolean allMoving, boolean awayIsDown, Angles angles,
                        @Nullable Vector3D point, @Nullable Vector3D axis, @Nullable String fault, double held) {
        public boolean holds(@Nullable Object at) {
            return box.holds(at);
        }

        private Hinge at(@Nullable String fault) {
            return new Hinge(first, box, facing, flow, allMoving, awayIsDown, angles, point, axis, fault, held);
        }

        private Hinge with(double held) {
            return new Hinge(first, box, facing, flow, allMoving, awayIsDown, angles, point, axis, fault, held);
        }

        /** How far it is turned with no signal, radians, down positive. */
        public double rest() {
            return angle(held);
        }

        /** How far a pull turns it (-15 to 15, away from the panels' FACING positive), radians, down positive. */
        double angle(double away) {
            double pull = awayIsDown ? away : -away;
            int to = pull > 0 ? angles.down() : -angles.up();
            return radians(angles.neutral() + Math.abs(pull) * (to - angles.neutral()) / 15);
        }

        private static double radians(double tenths) {
            return Math.toRadians(tenths / 10);
        }
    }

    private static Map<BlockPos, WingPanels.Panel> byPlace(List<WingPanels.Panel> panels) {
        Map<BlockPos, WingPanels.Panel> at = new HashMap<>();
        panels.forEach(p -> at.put(p.rel(), p));
        return at;
    }

    /** Where a panel says its flap's first one is; null: it is part of none. */
    private static @Nullable BlockPos first(@Nullable WingPanels.Panel p) {
        return p == null || p.data().hinge() == null ? null : p.data().hinge().first(p.rel(), p.axes());
    }

    // ---- what is there -----------------------------------------------------------------------------------------------

    /** The flaps as their servos hold them. */
    public static List<Hinge> find(WingPanels.Snapshot snapshot, @Nullable Direction wake) {
        return find(snapshot.panels(), wake).stream().map(h -> h.with(snapshot.held().getOrDefault(h.first, 0.0))).toList();
    }

    /** The craft's flaps, those that can't turn too, in the order of their places; {@code wake}: the way it flies, null while it has no wing. */
    public static List<Hinge> find(List<WingPanels.Panel> panels, @Nullable Direction wake) {
        Map<BlockPos, List<WingPanels.Panel>> flaps = new TreeMap<>(); // by the places of their first panels
        for (WingPanels.Panel p : panels) {
            if (first(p) instanceof BlockPos f) {
                flaps.computeIfAbsent(f, k -> new ArrayList<>()).add(p);
            }
        }
        if (flaps.isEmpty()) {
            return List.of();
        }
        Map<BlockPos, WingPanels.Panel> at = byPlace(panels);
        List<Hinge> found = new ArrayList<>();
        int sound = 0;
        for (Map.Entry<BlockPos, List<WingPanels.Panel>> e : flaps.entrySet()) {
            WingPanels.Panel p = at.get(e.getKey());
            Hinge h = p != null && p.data().hinge() != null && p.data().hinge().isFirst() ? read(at, p, wake) : rest(e.getKey(), e.getValue());
            if (h.fault == null && ++sound > FLAP_LIMIT) {
                h = h.at("a craft has at most " + FLAP_LIMIT + " flaps");
            }
            found.add(h);
        }
        return found;
    }

    // What is left of a flap whose first panel is gone, and with it all it knew: there to be seen and taken away.
    private static Hinge rest(BlockPos first, List<WingPanels.Panel> left) {
        WingPanels.Panel p = left.getFirst();
        Box box = new Box(p.rel(), p.rel());
        for (WingPanels.Panel o : left) {
            box = new Box(BlockPos.min(box.from, o.rel()), BlockPos.max(box.to, o.rel()));
        }
        return new Hinge(first, box, p.axes().facing(), p.data().hinge().ahead(p.axes()).getOpposite(), false, false, Angles.USUAL, null, null, MISSING, 0);
    }

    private static Box box(BlockPos first, AeroPanelFrame.Axes axes, AeroPanelHinge.Flap f) {
        return Box.of(first.relative(axes.u(), f.uLow()).relative(axes.v(), f.vLow()), first.relative(axes.u(), f.uHigh()).relative(axes.v(), f.vHigh()));
    }

    private static Hinge read(Map<BlockPos, WingPanels.Panel> at, WingPanels.Panel first, @Nullable Direction wake) {
        AeroPanelFrame.Axes axes = first.axes();
        AeroPanelHinge.Flap f = first.data().hinge().flap();
        Box box = box(first.rel(), axes, f);
        Direction facing = axes.facing(), flow = first.data().hinge().ahead(axes).getOpposite();
        boolean level = flow.getAxis() != Direction.Axis.Y;
        boolean awayIsDown = facing == (facing.getAxis() == Direction.Axis.Y || !level ? Direction.UP : WingAssembly.right(flow));
        Angles angles = awayIsDown ? new Angles(f.neutral(), f.away(), f.toward()) : new Angles(-f.neutral(), f.toward(), f.away());
        String fault = box.isTooLarge() ? "a flap has at most " + CELL_LIMIT + " panels" : null;
        if (fault == null && box.cells().stream().anyMatch(c -> !first.rel().equals(first(at.get(c))) || at.get(c).axes().facing() != facing)) {
            fault = MISSING;
        }
        Vector3D[] line = {null, null};
        if (fault == null && level) {
            line = line(at, box, facing, flow, f.allMoving());
        }
        Direction.Axis plane = facing.getAxis();
        if (fault == null) {
            fault = wake == null ? "the craft has no wing yet" : flow != wake ? "the craft flies another way than it faces"
                    : row(box, flow, false).stream().anyMatch(c -> isPanel(at, c.relative(flow), plane)) ? "the wing goes on behind it"
                    : f.allMoving() && !isAlone(at, box, plane, flow) ? "a wing stands right in front of it" : null;
        }
        return new Hinge(first.rel(), box, facing, flow, f.allMoving(), awayIsDown, angles, line[0], line[1], fault, 0);
    }

    /** The front or the back row of a box. */
    private static List<BlockPos> row(Box box, Direction flow, boolean front) {
        BlockPos corner = front == (flow.getAxisDirection() == Direction.AxisDirection.POSITIVE) ? box.from : box.to;
        return box.cells().stream().filter(c -> c.get(flow.getAxis()) == corner.get(flow.getAxis())).toList();
    }

    private static boolean isPanel(Map<BlockPos, WingPanels.Panel> at, BlockPos pos, Direction.Axis facing) {
        return at.get(pos) instanceof WingPanels.Panel p && p.axes().facing().getAxis() == facing;
    }

    // Nothing of a wing ahead of it, in its plane or the ones beside it (a slotted flap lies a layer lower).
    private static boolean isAlone(Map<BlockPos, WingPanels.Panel> at, Box box, Direction.Axis facing, Direction flow) {
        for (BlockPos c : row(box, flow, true)) {
            for (int layer = -1; layer <= 1; layer++) {
                if (isPanel(at, c.relative(flow, -1).relative(facing, layer), facing)) {
                    return false;
                }
            }
        }
        return true;
    }

    // A point on the hinge line and its direction, from the panels as they are shaped: the front edge of the front row, or a quarter of the chord behind it.
    private static Vector3D[] line(Map<BlockPos, WingPanels.Panel> at, Box box, Direction facing, Direction flow, boolean allMoving) {
        Direction span = WingAssembly.spanDirection(facing.getAxis(), flow);
        List<BlockPos> front = row(box, flow, true), back = row(box, flow, false); // each from its low end along the span
        Vector3D[] ends = new Vector3D[2];
        for (int k = 0; k < 2; k++) {
            WingPatch nose = WingAssembly.patch(at.get(k == 0 ? front.getFirst() : front.getLast()), flow, span);
            WingPatch tail = WingAssembly.patch(at.get(k == 0 ? back.getFirst() : back.getLast()), flow, span);
            Vector3D le = middle(nose, 0, k), te = middle(tail, tail.chordPoints() - 1, k);
            ends[k] = allMoving ? le.add(BALANCE, te.subtract(le)) : le;
        }
        Vector3D axis = ends[1].subtract(ends[0]).normalize();
        Direction down = facing.getAxis() == Direction.Axis.Y ? Direction.DOWN : WingAssembly.right(flow).getOpposite(); // a fin's: to the left
        if (axis.crossProduct(WingAssembly.vector(flow)).dotProduct(WingAssembly.vector(down)) < 0) {
            axis = axis.negate();
        }
        return new Vector3D[] {ends[0].add(ends[1]).scalarMultiply(0.5), axis};
    }

    // The middle of the thickness at a chordwise point of a patch's low or high end along the span.
    private static Vector3D middle(WingPatch p, int i, int end) {
        int j = end * (p.spanPoints() - 1);
        return p.upper()[i][j].add(p.lower()[i][j]).scalarMultiply(0.5);
    }

    /** The wing with its flaps turned so far each (radians, down positive), built with them at home. */
    public static LiftingSystem turned(LiftingSystem wing, List<Hinge> hinges, ToDoubleFunction<Hinge> angle) {
        List<Hinge> out = hinges.stream().filter(h -> angle.applyAsDouble(h) != 0).toList();
        if (out.isEmpty()) {
            return wing;
        }
        Section[] sections = new Section[wing.size()];
        for (int i = 0; i < sections.length; i++) {
            Strip s = wing.strip(i);
            for (Hinge h : out) {
                if (h.holds(s.last())) {
                    double along = h.axis.dotProduct(s.spanDir()), behind = 1;
                    if (!h.holds(s.first())) { // from where the hinge line passes the strip
                        Vector3D at = h.point.add(s.leadingEdge().subtract(h.point).dotProduct(s.spanDir()) / along, h.axis);
                        behind = 1 - at.subtract(s.leadingEdge()).dotProduct(s.chordDir()) / s.chord();
                    }
                    sections[i] = s.section().flapped(behind, angle.applyAsDouble(h) * along);
                }
            }
        }
        return wing.with(sections);
    }

    /** Whether something hangs on a flap's panels, which would fall when they go out: a sheet, a painting. */
    public static boolean isHungOn(Level level, BlockPos origin, Hinge h) {
        Direction f = h.facing;
        BlockPos from = h.box.from.offset(origin), to = h.box.to.offset(origin);
        return !level.getEntitiesOfClass(HangingEntity.class, new AABB(from.getX(), from.getY(), from.getZ(), to.getX() + 1, to.getY() + 1, to.getZ() + 1)
                .inflate(Math.abs(f.getStepX()) * 0.4 - 0.1, Math.abs(f.getStepY()) * 0.4 - 0.1, Math.abs(f.getStepZ()) * 0.4 - 0.1)).isEmpty();
    }

    /** The same box on the other half of the wing with these panels. */
    public static Box mirrored(Box box, Collection<BlockPos> wing, Direction wake) {
        Direction.Axis span = WingAssembly.right(wake).getAxis();
        int sum = wing.stream().mapToInt(p -> p.get(span)).min().orElse(0) + wing.stream().mapToInt(p -> p.get(span)).max().orElse(0);
        return new Box(box.from.relative(span, sum - box.to.get(span) - box.from.get(span)), box.to.relative(span, sum - box.from.get(span) - box.to.get(span)));
    }

    // ---- setting them -----------------------------------------------------------------------------------------------

    /**
     * What to set to make each box one flap, or with no angles to leave none in it; whatever flap has a panel in a box goes.
     *
     * @param hinges by panel; null: part of none
     */
    public record Plan(@Nullable String refusal, Map<BlockPos, @Nullable AeroPanelHinge> hinges) {
        static Plan refused(String why) {
            return new Plan(why, Map.of());
        }
    }

    public static Plan plan(List<WingPanels.Panel> panels, @Nullable Direction wake, List<Box> boxes, @Nullable Angles angles) {
        if (boxes.stream().anyMatch(Box::isTooLarge)) {
            return Plan.refused("a flap has at most " + CELL_LIMIT + " panels");
        }
        if (boxes.size() == 2 && boxes.get(0).meets(boxes.get(1))) {
            return Plan.refused("the two flaps would share a panel");
        }
        if (wake == null) {
            return Plan.refused("the craft has no wing yet");
        }
        Map<BlockPos, WingPanels.Panel> at = byPlace(panels);
        Map<BlockPos, @Nullable AeroPanelHinge> set = new LinkedHashMap<>();
        List<BlockPos> made = new ArrayList<>();
        List<Hinge> old = find(panels, wake);
        for (Box box : boxes) {
            Set<BlockPos> gone = new LinkedHashSet<>(); // by their first panels
            for (BlockPos c : box.cells()) {
                if (first(at.get(c)) instanceof BlockPos f) {
                    if (old.stream().anyMatch(h -> h.first.equals(f) && h.holds(c))) {
                        gone.add(f);
                    } else {
                        set.putIfAbsent(c, null); // a mark outside its flap says nothing of it
                    }
                }
            }
            for (WingPanels.Panel p : panels) {
                if (first(p) instanceof BlockPos f && gone.contains(f)) {
                    set.putIfAbsent(p.rel(), null);
                }
            }
            if (angles == null) {
                continue;
            }
            WingPanels.Panel corner = at.get(box.from);
            Direction facing = corner == null ? null : corner.axes().facing();
            if (corner == null || box.size(facing.getAxis()) != 1 || box.cells().stream().anyMatch(c -> at.get(c) == null || at.get(c).axes().facing() != facing)) {
                return Plan.refused("every block of a flap must be a panel in one plane, facing the same way");
            }
            if (facing.getAxis() == wake.getAxis()) {
                return Plan.refused("these panels face along the flight");
            }
            List<BlockPos> staying = gone.stream().filter(box::holds).toList();
            BlockPos first = staying.isEmpty() ? box.from : staying.getFirst();
            for (WingPanels.Panel p : panels) {
                if (first.equals(first(p))) {
                    set.putIfAbsent(p.rel(), null); // the rest of one whose first panel was replaced
                }
            }
            boolean allMoving = isAlone(at, box, facing.getAxis(), wake);
            List<BlockPos> front = row(box, wake, true);
            for (BlockPos c : box.cells()) {
                AeroPanelFrame.Axes axes = at.get(c).axes();
                BlockPos to = first.subtract(c);
                AeroPanelHinge.Flap flap = null;
                if (c.equals(first)) {
                    int[] u = ends(box, c, axes.u()), v = ends(box, c, axes.v());
                    boolean awayIsDown = facing == (facing.getAxis() == Direction.Axis.Y ? Direction.UP : WingAssembly.right(wake));
                    flap = new AeroPanelHinge.Flap(u[0], u[1], v[0], v[1], allMoving, awayIsDown ? angles.neutral() : -angles.neutral(),
                            awayIsDown ? angles.down() : angles.up(), awayIsDown ? angles.up() : angles.down());
                }
                set.put(c, new AeroPanelHinge(along(to, axes.u()), along(to, axes.v()), AeroPanelHinge.frontOf(axes, wake.getOpposite()),
                        !allMoving && front.contains(c), flap));
            }
            made.add(first);
        }
        // read back as everyone will. One too many can put another flap over the limit, as they count in the order of their places
        List<BlockPos> sound = old.stream().filter(h -> h.fault == null).map(Hinge::first).toList();
        List<WingPanels.Panel> then = panels.stream().map(p -> set.containsKey(p.rel()) ? new WingPanels.Panel(p.rel(), p.axes(), p.data().withHinge(set.get(p.rel()))) : p).toList();
        for (Hinge h : made.isEmpty() ? List.<Hinge>of() : find(then, wake)) {
            if (h.fault != null && (made.contains(h.first) || sound.contains(h.first))) {
                return Plan.refused(h.fault);
            }
        }
        return new Plan(null, set);
    }

    private static int along(BlockPos by, Direction way) {
        return by.getX() * way.getStepX() + by.getY() * way.getStepY() + by.getZ() * way.getStepZ();
    }

    // How far a box reaches from one of its blocks along a direction, back (not above 0) and on.
    private static int[] ends(Box box, BlockPos c, Direction way) {
        int a = along(box.from.subtract(c), way), b = along(box.to.subtract(c), way);
        return new int[] {Math.min(a, b), Math.max(a, b)};
    }

    /** Carries out a plan for the panels of {@code snapshot}, all or nothing. */
    public static AeroPanelEdits.Result set(Level level, WingPanels.Snapshot snapshot, BlockPos by, Plan plan, Predicate<BlockPos> allowed) {
        Map<BlockPos, @Nullable AeroPanelHinge> hinges = new LinkedHashMap<>();
        plan.hinges.forEach((p, h) -> hinges.put(p.offset(snapshot.origin()), h));
        return AeroPanelEdits.apply(level, List.of(new AeroPanelEdits.SetHinges(by, hinges)), allowed);
    }

    // ---- one flap, where it stands ----------------------------------------------------------------------------------

    /** The first panel of the flap a panel at {@code pos} is part of, on a craft or on the ground; null: of none. */
    private static @Nullable AeroPanelBlockEntity firstPanel(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof AeroPanelBlockEntity panel && panel.getData().hinge() instanceof AeroPanelHinge hinge) {
            BlockPos first = hinge.first(pos, AeroPanelFrame.axes(panel.getBlockState()));
            return level.isLoaded(first) && Sable.HELPER.getContaining(level, first) == Sable.HELPER.getContaining(level, pos)
                    && level.getBlockEntity(first) instanceof AeroPanelBlockEntity f && f.getData().hinge() != null && f.getData().hinge().isFirst() ? f : null;
        }
        return null;
    }

    /**
     * The flap with the panel at {@code pos}, places as in the level: on the server and the client, on a craft or before it is one. Which way the
     * craft flies isn't asked, so it says why it can't turn whether it can or not. Null: the panel is part of none.
     */
    public static @Nullable Hinge at(Level level, BlockPos pos) {
        AeroPanelBlockEntity first = firstPanel(level, pos);
        Box box = first == null ? null : box(first.getBlockPos(), first.axes(), first.getData().hinge().flap());
        if (box == null || !box.holds(pos) || box.isTooLarge()) {
            return null;
        }
        Map<BlockPos, WingPanels.Panel> at = new HashMap<>();
        for (BlockPos c : box.cells()) {
            if (level.isLoaded(c) && level.getBlockEntity(c) instanceof AeroPanelBlockEntity p) {
                at.put(c, new WingPanels.Panel(c, p.axes(), p.getData()));
            }
        }
        return read(at, at.get(first.getBlockPos()), null);
    }

    /**
     * Where a wire bearing goes round a hinge.
     *
     * @param axis  along the hinge, unit
     * @param half  half the wing's thickness there
     * @param flow  the way the air goes along the flap
     * @param loose there is no hinge: the panel is part of no flap, or of one that isn't whole
     */
    public record Collar(Vec3 at, Vec3 axis, double half, Direction flow, boolean loose) {}

    /** The collar of a bearing on this panel: round its flap's hinge, in the middle of the panel's column along the span. */
    public static Collar collar(Level level, AeroPanelBlockEntity panel) {
        Hinge h = at(level, panel.getBlockPos());
        if (h == null || h.point == null) {
            return new Collar(place(panel, new double[] {0.5, middle(panel, 4, 4), 0.5}), Vec3.atLowerCornerOf(panel.axes().v().getNormal()),
                    half(panel, 4, 4), panel.axes().u(), true);
        }
        Direction.Axis span = WingAssembly.spanAxis(h.facing.getAxis(), h.flow.getAxis());
        List<BlockPos> column = h.box.cells().stream().filter(c -> c.get(span) == panel.getBlockPos().get(span)).toList();
        if (!h.allMoving) {
            for (BlockPos c : column) {
                if (!h.box.holds(c.relative(h.flow, -1)) && level.getBlockEntity(c) instanceof AeroPanelBlockEntity p) {
                    int front = AeroPanelHinge.frontOf(p.axes(), h.flow.getOpposite());
                    double[] on = AeroPanelHingeBar.point(p.getShape(), front, 4);
                    return new Collar(place(p, on), place(p, AeroPanelHingeBar.point(p.getShape(), front, 5)).subtract(place(p, AeroPanelHingeBar.point(p.getShape(), front, 3))).normalize(),
                            on[3] - AeroPanelHingeBar.PROUD, h.flow, false);
                }
            }
        }
        Vec3 point = new Vec3(h.point.getX(), h.point.getY(), h.point.getZ()), axis = new Vec3(h.axis.getX(), h.axis.getY(), h.axis.getZ());
        Vec3 at = point.add(axis.scale((panel.getBlockPos().get(span) + 0.5 - point.get(span)) / axis.get(span)));
        double half = AeroPanelHingeBar.LEAST;
        for (BlockPos c : column) {
            double[] g = level.getBlockEntity(c) instanceof AeroPanelBlockEntity p ? AeroPanelFrame.gridCoordinates(p.axes(), at.subtract(Vec3.atLowerCornerOf(c))) : null;
            if (g != null && g[0] >= 0 && g[0] <= AeroPanelShape.CELLS && g[1] >= 0 && g[1] <= AeroPanelShape.CELLS) {
                half = half((AeroPanelBlockEntity) level.getBlockEntity(c), (int) Math.round(g[0]), (int) Math.round(g[1]));
            }
        }
        return new Collar(at, axis, half, h.flow, false);
    }

    private static Vec3 place(AeroPanelBlockEntity p, double[] on) { // u, height, v
        return AeroPanelFrame.position(p.axes(), on[0] * AeroPanelShape.CELLS, on[2] * AeroPanelShape.CELLS, on[1]).add(Vec3.atLowerCornerOf(p.getBlockPos()));
    }

    private static double middle(AeroPanelBlockEntity p, int i, int j) {
        return 0.5 * (p.getShape().upper(i, j) + p.getShape().lower(i, j));
    }

    private static double half(AeroPanelBlockEntity p, int i, int j) {
        return 0.5 * (p.getShape().upper(i, j) - p.getShape().lower(i, j));
    }
}
