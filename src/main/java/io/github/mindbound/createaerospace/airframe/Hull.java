package io.github.mindbound.createaerospace.airframe;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cell.Pieces;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Lays a body's skin into cells ({@link CellBlock}). The room is every whole cell inside the outline, and the row; the hull is every cell that shares a face with the room.
 * So it closes the room whatever its shape. Skin that runs through any other cell, past an edge of the hull or through a block that stands in it, is drawn by the nearest cell;
 * but past an edge it has cells of its own that weigh nothing ({@link CellBlock#SKIN_ONLY}): there rain, mobs aboard and the crosshair meet it, or don't meet it at all.
 */
public final class Hull {

    private Hull() {}

    /**
     * A cell to be.
     *
     * @param out   away from the room
     * @param depth as {@link CellBlock#DEPTH}
     */
    public record Cell(Direction out, int depth, List<Pieces.Skin> skins) {}

    /** So much of a cell may lie outside the outline and it is still room: a pixel. */
    static final double MARGIN = 1 / 16.0;
    /** A cell with less skin than this, in square blocks, isn't worth a block: the next one draws it. */
    private static final double LEAST = 0.05;
    /** Skin so far under the cell that holds it, and small mobs on it would be under the cell too, and fall. */
    private static final double DEEP = 6 / 16.0;
    private static final int ASIDE = 4, LOW = -8, HIGH = 9;

    // ---- worked out --------------------------------------------------------------------------------------------------

    /**
     * What is in a place where a cell is wanted. CUT: a cell that a player took the skin out of; HOLE: nothing, and it is to stay so, with all the skin that would be there; MISSING:
     * nothing, and no cell can be set there; TAKEN: another block; HUNG: one that nobody bumps into, and water goes through.
     */
    public enum Place {
        FREE, CUT, HOLE, MISSING, TAKEN, HUNG;

        /** A hole counts as one, or what is left round it would change with it. */
        boolean isCell() {
            return this == FREE || this == CUT || this == HOLE;
        }

        static Place of(BlockState other, BlockGetter level, BlockPos pos) {
            return other.getCollisionShape(level, pos).isEmpty() ? HUNG : TAKEN;
        }
    }

    /** The cells a body is to have, by their places counted from its first frame. */
    public static Map<BlockPos, Cell> cells(List<Station> body, Function<BlockPos, Place> places) {
        AeroPanelFrame.Axes axes = body.getFirst().look().axes();
        Set<BlockPos> room = new HashSet<>(), solid = new HashSet<>();
        TreeMap<Double, List<double[]>> sections = new TreeMap<>();
        double[] ends = room(body, axes, p -> places.apply(p).isCell(), room, solid, sections);
        Set<BlockPos> hull = new HashSet<>(solid);
        for (BlockPos p : room) {
            for (Direction d : Direction.values()) {
                if (!room.contains(p.relative(d))) {
                    hull.add(p.relative(d));
                }
            }
        }
        List<BlockPos> taken = hull.stream().filter(p -> !places.apply(p).isCell()).toList();
        taken.forEach(hull::remove);

        Map<BlockPos, List<Pieces.Skin>> own = new LinkedHashMap<>(); // by the cell a piece lies in
        for (Station s : body) {
            pieces(s, (at, skin) -> own.computeIfAbsent(at, p -> new ArrayList<>()).add(skin));
        }
        // where the ground has the floor's place, the first one over it that is free holds the floor: in flight the ground is gone, and Sable asks no cells beside those one stands in
        Map<BlockPos, BlockPos> floor = new HashMap<>(); // by the place whose skin it is
        Set<BlockPos> aloft = new HashSet<>(), deep = new HashSet<>(); // those the ground is gone from; and of them those whose skin hangs low
        for (BlockPos p : taken) {
            BlockPos over = p.above();
            while (room.contains(over) && !places.apply(over).isCell() && !isOfRow(over, axes)) { // but not over the row
                over = over.above();
            }
            if (room.contains(over) && places.apply(over).isCell() && area(own.get(p)) + area(own.get(p.above())) > 0) {
                floor.put(p, over);
                if (places.apply(p) != Place.TAKEN && BlockPos.betweenClosedStream(p, over.below()).noneMatch(q -> places.apply(q) == Place.TAKEN)) {
                    aloft.add(over);
                    double low = over.getY() - DEEP;
                    if (BlockPos.betweenClosedStream(p, over.below()).anyMatch(q -> own.getOrDefault(q, List.of()).stream().anyMatch(k -> q.getY() + Pieces.height(k.sheet()) < low))) {
                        deep.add(over);
                    }
                }
            }
        }
        hull.addAll(floor.values());
        Set<BlockPos> all = Set.copyOf(hull);
        hull.removeIf(p -> !floor.containsValue(p) && area(own.get(p)) < LEAST && Direction.stream().map(p::relative).noneMatch(n -> !all.contains(n) && area(own.get(n)) > 0)); // no cover there

        Set<BlockPos> cells = new HashSet<>(hull);
        own.keySet().stream().filter(p -> !room.contains(p) && places.apply(p).isCell() && area(own.get(p)) >= LEAST).forEach(cells::add);

        Map<BlockPos, List<Pieces.Skin>> laid = new TreeMap<>();
        Set<Pieces.Skin> gone = Collections.newSetFromMap(new IdentityHashMap<>()); // met beside a hole that would draw it: it still counts for how the cell stands
        Map<BlockPos, List<Pieces.Skin>> counted = new HashMap<>(); // whether a cell of the hull is open goes by what lies past its edges, too
        own.forEach((at, skins) -> skins.forEach(k -> {
            boolean under = floor.containsKey(at);
            if (places.apply(at) == Place.MISSING && !under && taken.contains(at) && Direction.stream().map(at::relative).anyMatch(n -> room.contains(n) && places.apply(n) == Place.MISSING)) {
                return; // a cell was lost there in flight: one sees into the room. Where one doesn't, the ground or a stand may have been
            }
            if (k.kind() == Pieces.Kind.OPEN && taken.contains(at) && !(under && places.apply(at) == Place.MISSING)) {
                return; // a block in a doorway: the closed cell beside it isn't open for that
            }
            BlockPos near = hull.contains(at) ? at : under && !floor.get(at).equals(at.above()) ? floor.get(at) : nearest(at, k.sheet(), hull, axes);
            if (near != null) {
                counted.computeIfAbsent(near, p -> new ArrayList<>()).add(k);
            }
            BlockPos to = cells.contains(at) ? at : near;
            boolean behind = places.apply(at) == Place.TAKEN || places.apply(at) == Place.HUNG;
            Pieces.Kind kind = k.kind() == Pieces.Kind.OPEN || to != null && places.apply(to) == Place.CUT ? Pieces.Kind.OPEN : behind ? Pieces.Kind.SHOWN : k.kind();
            if (to != null) {
                laid.computeIfAbsent(to, p -> new ArrayList<>()).add(moved(k, at, to, kind));
            }
            if (!at.equals(to) && kind != Pieces.Kind.OPEN) {
                for (BlockPos next : ways(at, cells, room)) {
                    if (!next.equals(to) && places.apply(next) != Place.CUT) {
                        Pieces.Skin met = moved(k, at, next, behind ? Pieces.Kind.FELT : Pieces.Kind.MET);
                        laid.computeIfAbsent(next, p -> new ArrayList<>()).add(met);
                        if (to != null && places.apply(to) == Place.HOLE) {
                            gone.add(met);
                        }
                    }
                }
            }
        }));

        Map<BlockPos, Cell> out = new TreeMap<>();
        int lowest = laid.keySet().stream().mapToInt(BlockPos::getY).min().orElse(0);
        boolean stands = taken.stream().anyMatch(p -> p.getY() <= lowest && places.apply(p) == Place.TAKEN); // on its legs, or on the ground with its row
        laid.forEach((at, skins) -> {
            boolean only = !hull.contains(at);
            Direction side = aloft.contains(at) ? Direction.UP : only ? side(at, own.get(at), cells, axes, ends) : side(at, skins, room, axes, ends);
            int depth = aloft.contains(at) ? Math.min(depth(skins, Direction.DOWN), CellBlock.FLOOR) // without the ground it closes the hull; on it there is room for a seat
                    : floor.containsValue(at) || !only && isOpen(counted.getOrDefault(at, List.of()), side) ? 0 : depth(skins, side);
            skins.removeIf(gone::contains);
            if (depth > 0 && axes.facing() == Direction.UP && places.apply(at.below()) == Place.MISSING && deep.contains(at)
                    && planks(body, axes, sections, at.below()) instanceof Pieces.Skin k) { // where one stood on the ground
                skins.add(moved(k, at.below(), at, Pieces.Kind.FLOOR));
            }
            out.put(at, new Cell(side, depth > 0 && only ? CellBlock.SKIN_ONLY : depth > 0 && (at.getY() == lowest && side == Direction.DOWN && !stands || solid.contains(at)) ? 8 : depth, skins)); // a craft lies on a block line
        });
        for (BlockPos p : aloft) { // the way in through an open side goes on over the floor beside it
            if (out.get(p) instanceof Cell c && Direction.Plane.HORIZONTAL.stream().map(p::relative).anyMatch(n -> !room.contains(n) && out.get(n) instanceof Cell wall && wall.depth == 0)) {
                out.put(p, new Cell(c.out, 0, c.skins));
            }
        }
        join(out, places);
        return out;
    }

    // Tells the solid pieces that are drawn at which of their sides another one goes on. Not where the two lean toward each other outside: there one sees between them from inside.
    private static void join(Map<BlockPos, Cell> cells, Function<BlockPos, Place> places) {
        Map<Set<BlockPos>, List<Sheet>> sides = new HashMap<>(); // all in the first cell's coordinates
        cells.forEach((at, cell) -> cell.skins.stream().filter(k -> isJoined(k) && places.apply(at) != Place.HOLE).map(k -> moved(k.sheet(), BlockPos.ZERO.subtract(at)))
                .forEach(s -> IntStream.range(0, s.polygon().size()).forEach(i -> sides.computeIfAbsent(side(s, i), x -> new ArrayList<>()).add(s))));
        cells.forEach((at, cell) -> cell.skins.replaceAll(k -> {
            if (!isJoined(k)) {
                return k;
            }
            Sheet s = moved(k.sheet(), BlockPos.ZERO.subtract(at));
            Vector3d on = s.at(s.polygon().getFirst()[0], s.polygon().getFirst()[1]);
            int joined = IntStream.range(0, s.polygon().size()).filter(i -> sides.getOrDefault(side(s, i), List.of()).stream().anyMatch(o -> {
                Vector3d middle = new Vector3d();
                Pieces.middle(o, middle);
                return o.polygon() != s.polygon() && middle.sub(on).dot(k.outside()) < 1e-3;
            })).map(i -> 1 << i).sum();
            return new Pieces.Skin(k.sheet(), k.material(), k.owner(), k.kind(), true, joined);
        }));
    }

    private static boolean isJoined(Pieces.Skin k) {
        return k.solid() && k.seen() && k.isSkin() && !Cover.isGlass(k.material());
    }

    // Its two corners, to a thousandth of a block; a little aside, as many lie just between two of those.
    private static Set<BlockPos> side(Sheet s, int i) {
        return Stream.of(i, (i + 1) % s.polygon().size()).map(s.polygon()::get).map(p -> s.at(p[0], p[1]).mul(1000).add(0.137, 0.137, 0.137)).map(p -> BlockPos.containing(p.x, p.y, p.z)).collect(Collectors.toSet());
    }

    /**
     * Once the ground is gone, the floor over it closes the hull only where the ground stepped by no more than a block, and nowhere at a wall. The places where a cell is needed then, counted as the stations':
     * the walls it stood against, and of each column that lies open to the room the lowest such place, until none does.
     */
    public static Set<BlockPos> torn(List<Station> body, Function<BlockPos, Place> places) {
        Set<BlockPos> room = new HashSet<>(), hull = new TreeSet<>(), out = new HashSet<>(), emptied = new HashSet<>(); // floors that lie lower now
        room(body, body.getFirst().look().axes(), p -> places.apply(p).isCell(), room, hull, new TreeMap<>());
        room.forEach(p -> Direction.stream().map(p::relative).filter(n -> !room.contains(n)).forEach(hull::add));
        Predicate<BlockPos> open = p -> !out.contains(p) && (emptied.contains(p) || places.apply(p) == Place.MISSING || places.apply(p) == Place.HUNG);
        Predicate<BlockPos> inside = p -> { // not where the ground was, under a floor
            BlockPos down = p, up = p;
            while (room.contains(down) && open.test(down)) {
                down = down.below();
            }
            while (room.contains(up) && open.test(up)) {
                up = up.above();
            }
            return room.contains(p) && open.test(p) && (room.contains(down) || !open.test(down) || !room.contains(up));
        };
        UnaryOperator<BlockPos> floor = p -> { // the first cell over a place, or where the room ends
            BlockPos over = p.above();
            while (room.contains(over) && !places.apply(over).isCell()) {
                over = over.above();
            }
            return over;
        };
        out.addAll(hull.stream().filter(p -> places.apply(p) == Place.MISSING && !room.contains(floor.apply(p)) && Direction.stream().map(p::relative).anyMatch(n -> room.contains(n) && places.apply(n) == Place.MISSING)).toList());
        for (boolean more = true; more; ) {
            more = false;
            for (BlockPos p : hull) {
                BlockPos torn = open.test(p) && Direction.stream().map(p::relative).anyMatch(inside) ? p : null;
                for (BlockPos q = p.above(); torn == null && open.test(p) && room.contains(q) && open.test(q) && !inside.test(q); q = q.above()) {
                    torn = Direction.Plane.HORIZONTAL.stream().map(q::relative).anyMatch(inside) ? q : null;
                }
                while (torn != null && places.apply(torn) == Place.HUNG && !torn.equals(p)) { // a lever keeps its place
                    torn = torn.below();
                }
                if (torn != null && places.apply(torn) == Place.MISSING && out.add(torn)) {
                    more = true;
                    if (room.contains(floor.apply(torn))) {
                        emptied.add(floor.apply(torn));
                    }
                }
            }
        }
        return out;
    }

    /** Planks over a place, as wide as the body is there; null where the skin itself lies as high: one stands on that. */
    private static @Nullable Pieces.Skin planks(List<Station> body, AeroPanelFrame.Axes axes, TreeMap<Double, List<double[]>> sections, BlockPos p) {
        Vector3d u = vector(axes.u()), up = vector(axes.facing()), v = vector(axes.v());
        Vector3d o = new Vector3d(0.5, 0.5, 0.5).fma(-0.5, u).fma(0.5 - Skins.OFF, up).fma(-0.5, v);
        boolean mirrored = new Vector3d(u).cross(v).dot(up) < 0;
        Sheet planks = Sheet.of(o, mirrored ? v : u, mirrored ? u : v, List.of(new Vector3d(o), new Vector3d(o).add(u), new Vector3d(o).add(u).add(v), new Vector3d(o).add(v)));
        Station near = body.stream().min(Comparator.comparingInt(s -> Math.abs(along(s.at(), axes.v()) - along(p, axes.v())))).orElseThrow();
        BlockPos from = p.subtract(near.at());
        int axis = axes.u().getAxis().ordinal();
        double high = along(from, axes.facing()) + 1 - Skins.OFF, middle = 0.5 - from.get(axes.u().getAxis()), half = Double.MAX_VALUE;
        for (double z : new double[] {along(p, axes.v()) - 0.5, along(p, axes.v()) + 0.5}) {
            half = Math.min(half, half(section(sections, Math.clamp(z, sections.firstKey(), sections.lastKey())), high));
        }
        Sheet right = half > 0 ? planks.part(axis, middle - half, 1) : null, cut = right == null ? null : right.part(axis, middle + half, -1);
        return cut == null ? null : new Pieces.Skin(cut, PLANKS, near.at().subtract(p), Pieces.Kind.FLOOR, false);
    }

    // how far an outline reaches to each side at a height; 0: it isn't as low, or not as high
    private static double half(List<double[]> outline, double y) {
        double out = Double.MAX_VALUE;
        for (int k = 0; k < outline.size(); k++) {
            double[] a = outline.get(k), b = outline.get((k + 1) % outline.size());
            if (a[1] > y != b[1] > y) {
                out = Math.min(out, Math.abs(a[0] + (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1])));
            }
        }
        return out == Double.MAX_VALUE ? 0 : out;
    }

    private static final Block PLANKS = Blocks.SPRUCE_PLANKS;

    private static double area(@Nullable List<Pieces.Skin> skins) {
        return skins == null ? 0 : skins.stream().mapToDouble(k -> Pieces.middle(k.sheet(), new Vector3d())).sum();
    }

    // The cells one comes through to a place past an edge of the hull: its neighbors, and those of the places beside it along the same edge.
    // shortcut: a ray that runs inside such an edge through three places and more still gets out; go on along the edge if that is ever seen
    private static Set<BlockPos> ways(BlockPos at, Set<BlockPos> hull, Set<BlockPos> room) {
        Set<BlockPos> out = new LinkedHashSet<>();
        for (Direction d : Direction.values()) {
            BlockPos next = at.relative(d);
            if (hull.contains(next)) {
                out.add(next);
            } else if (!room.contains(next)) {
                Direction.stream().map(next::relative).filter(hull::contains).forEach(out::add);
            }
        }
        return out;
    }

    /** Every whole cell inside a body, its row too, by their places counted as its stations' are. */
    public static Set<BlockPos> room(List<Station> body) {
        BlockPos first = body.getFirst().at();
        Set<BlockPos> room = new HashSet<>(), out = new HashSet<>();
        room(body.stream().map(s -> new Station(s.at().subtract(first), s.look())).toList(), body.getFirst().look().axes(), p -> false, room, new HashSet<>(), new TreeMap<>());
        room.forEach(p -> out.add(p.offset(first)));
        return out;
    }

    /** Whether a point lies inside a body's outline; both by places counted as its stations' are. */
    public static Predicate<Vector3d> inside(List<Station> body) {
        AeroPanelFrame.Axes axes = body.getFirst().look().axes();
        BlockPos first = body.getFirst().at();
        TreeMap<Double, List<double[]>> sections = new TreeMap<>();
        double[] ends = room(body.stream().map(s -> new Station(s.at().subtract(first), s.look())).toList(), axes, p -> false, new HashSet<>(), new HashSet<>(), sections);
        return p -> {
            Vector3d q = new Vector3d(p).sub(first.getX() + 0.5, first.getY() + 0.5, first.getZ() + 0.5);
            double along = q.dot(vector(axes.v()));
            return along >= ends[0] && along <= ends[1] && isInside(section(sections, along), q.dot(vector(axes.u())), q.dot(vector(axes.facing())) + 0.5);
        };
    }

    /** Fills in the room, the cells that close slices too thin for any, and its outlines by where they are along it. Where the body begins and ends along its row. */
    private static double[] room(List<Station> body, AeroPanelFrame.Axes axes, Predicate<BlockPos> free, Set<BlockPos> room, Set<BlockPos> solid, TreeMap<Double, List<double[]>> sections) {
        int first = Integer.MAX_VALUE, last = Integer.MIN_VALUE;
        for (Station s : body) {
            Look look = s.look();
            int z = along(s.at(), axes.v()), way = look.axes().v() == axes.v() ? 1 : -1;
            first = Math.min(first, z);
            last = Math.max(last, z);
            sections.put(z + way * look.plane(), look.data().hoop().points(0));
            for (boolean one : new boolean[] {true, false}) {
                Look.Side side = look.side(one);
                if (side.distance() == 0 && look.data().end(one) instanceof AirframeData.End e) {
                    sections.put(z + way * (look.plane() + (one ? 1 : -1) * e.length() / 16.0), e.outline().points(0));
                }
            }
        }
        double from = sections.firstKey(), to = sections.lastKey(), in = 0.5 - MARGIN;
        boolean none = IntStream.rangeClosed(first, last).noneMatch(z -> z - in >= from && z + in <= to);
        for (int z = Mth.floor(from + 0.5 + 1e-6); z - 0.5 < to - 1e-6; z++) {
            List<List<double[]>> cuts = new ArrayList<>(sections.subMap(z - in, true, z + in, true).values());
            boolean whole = z - in >= from && z + in <= to, any = false;
            for (double at : new double[] {z - in, z, z + in}) {
                cuts.add(section(sections, Math.clamp(at, from, to)));
            }
            for (int x = -ASIDE; whole && x <= ASIDE; x++) {
                for (int y = LOW; y <= HIGH; y++) {
                    double left = x - in, right = x + in, low = y + 0.5 - in, high = y + 0.5 + in;
                    if (cuts.stream().allMatch(p -> isInside(p, left, low) && isInside(p, right, low) && isInside(p, left, high) && isInside(p, right, high))) {
                        room.add(at(axes, x, y, z));
                        any = true;
                    }
                }
            }
            BlockPos middle = at(axes, 0, 0, z);
            int beyond = Math.max(first - z, z - last);
            if ((whole || none) && beyond <= 0 && !free.test(middle)) { // the row, but not where it stands out of the body's end; a very short body has nothing else
                room.add(middle);
            } else if (!any && beyond > 2) { // a long needle; a short tip is drawn by the cells it grows from: more of them would weigh on the tail
                List<double[]> there = cuts.get(cuts.size() - 2);
                double low = there.stream().mapToDouble(p -> p[1]).min().orElse(0), high = there.stream().mapToDouble(p -> p[1]).max().orElse(0);
                solid.add(at(axes, 0, Mth.floor((low + high) / 2), z));
            }
        }
        return new double[] {from, to};
    }

    private static List<double[]> section(TreeMap<Double, List<double[]>> sections, double z) {
        Map.Entry<Double, List<double[]>> a = sections.floorEntry(z), b = sections.ceilingEntry(z);
        if (a == null || b == null || a.getKey().equals(b.getKey())) {
            return (a == null ? b : a).getValue();
        }
        return Skins.between(a.getValue(), b.getValue(), (z - a.getKey()) / (b.getKey() - a.getKey()));
    }

    private static boolean isInside(List<double[]> outline, double x, double y) {
        for (int k = 0; k < outline.size(); k++) {
            if (isPast(outline.get(k), outline.get((k + 1) % outline.size()), x, y)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a place lies outside of an edge of an outline, which goes round clockwise. */
    static boolean isPast(double[] a, double[] b, double x, double y) {
        return (b[0] - a[0]) * (y - a[1]) - (b[1] - a[1]) * (x - a[0]) > 1e-9;
    }

    /** Takes a part of a panel, open or not: the cell it lies in, and the part in that one's own coordinates. */
    public interface Parts {
        void take(BlockPos at, Skins.Piece panel, Sheet part);
    }

    /** All panels of a frame, cut at the cells' borders. */
    public static void panels(Station s, Parts out) {
        Look look = s.look();
        if (look.data().cover() != null) {
            Vector3d u = vector(look.axes().u()), up = vector(look.axes().facing()), v = vector(look.axes().v());
            for (Skins.Piece p : Skins.of(look)) {
                cut(turned(p.sheet(), s.at(), u, up, v), 0, new int[3], (at, part) -> out.take(at, p, moved(part, at)));
            }
        }
    }

    private static void pieces(Station s, BiConsumer<BlockPos, Pieces.Skin> out) {
        // eu x ev points outside, whichever way the frame sees left and right: Skins keeps the texture from being mirrored
        panels(s, (at, p, part) -> {
            Cover.Panel panel = s.look().data().cover().side(p.one()).at(p.place());
            out.accept(at, new Pieces.Skin(part, panel.material(), s.at().subtract(at), panel.open() ? Pieces.Kind.OPEN : Pieces.Kind.SEEN, s.look().solid()));
        });
    }

    /** From a frame's own axes to the body's. */
    private static Sheet turned(Sheet s, BlockPos at, Vector3d u, Vector3d up, Vector3d v) {
        return new Sheet(turned(new Vector3d(s.o()).sub(0, 0.5, 0), u, up, v).add(0.5, 0.5, 0.5).add(at.getX(), at.getY(), at.getZ()), turned(s.eu(), u, up, v), turned(s.ev(), u, up, v), s.polygon());
    }

    private static Sheet moved(Sheet s, BlockPos to) {
        return new Sheet(new Vector3d(s.o()).sub(to.getX(), to.getY(), to.getZ()), s.eu(), s.ev(), s.polygon());
    }

    // At the borders across z, then x, then y, always in this order: so two neighbors have the very same corners.
    private static void cut(Sheet s, int step, int[] at, BiConsumer<BlockPos, Sheet> out) {
        if (step == 3) {
            if (Pieces.middle(s, new Vector3d()) > 1e-6) {
                out.accept(new BlockPos(at[0], at[1], at[2]), s);
            }
            return;
        }
        int axis = new int[] {2, 0, 1}[step];
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (double[] p : s.polygon()) {
            double c = s.at(p[0], p[1]).get(axis);
            low = Math.min(low, c);
            high = Math.max(high, c);
        }
        for (int n = Mth.floor(low + 1e-7); n < high - 1e-7 || n == Mth.floor(low + 1e-7); n++) {
            Sheet part = n > low ? s.part(axis, n, 1) : s;
            part = part != null && n + 1 < high ? part.part(axis, n + 1, -1) : part;
            if (part != null) {
                at[axis] = n;
                cut(part, step + 1, at, out);
            }
        }
    }

    /**
     * The cell of the hull that a piece reaches over the least, one next to {@code at} if there is any: over a wing, or where the ground keeps the cells away, there is none.
     * Among equals the same one however the body is turned. Null: the hull has no cell in reach.
     */
    private static @Nullable BlockPos nearest(BlockPos at, Sheet s, Set<BlockPos> hull, AeroPanelFrame.Axes axes) {
        BlockPos beside = nearest(at, s, BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1)), hull, axes);
        return beside != null ? beside : nearest(at, s, hull, hull, axes);
    }

    private static @Nullable BlockPos nearest(BlockPos at, Sheet s, Iterable<BlockPos> among, Set<BlockPos> hull, AeroPanelFrame.Axes axes) {
        BlockPos best = null;
        double least = Pieces.BEYOND;
        for (BlockPos p : among) {
            if (hull.contains(p)) {
                double reach = 0;
                for (double[] c : s.polygon()) {
                    Vector3d q = s.at(c[0], c[1]).add(at.getX() - p.getX() - 0.5, at.getY() - p.getY() - 0.5, at.getZ() - p.getZ() - 0.5).absolute();
                    reach = Math.max(reach, q.get(q.maxComponent()) - 0.5);
                }
                BlockPos d = p.subtract(at);
                double rank = Math.max(reach, 0) + 1e-5 * (4 * Math.abs(along(d, axes.v())) + 2 * Math.abs(along(d, axes.u())) + Math.abs(along(d, axes.facing()))) + 1e-7 * (along(d, axes.u()) + along(d, axes.v()));
                if (rank < least) {
                    least = rank;
                    best = p.immutable();
                }
            }
        }
        return best;
    }

    private static Pieces.Skin moved(Pieces.Skin k, BlockPos from, BlockPos to, Pieces.Kind kind) {
        return new Pieces.Skin(moved(k.sheet(), to.subtract(from)), k.material(), k.owner().offset(from.subtract(to)), kind, k.solid());
    }

    /** Away from the room; of several ways the one the skin looks to most. */
    private static Direction side(BlockPos at, List<Pieces.Skin> skins, Set<BlockPos> room, AeroPanelFrame.Axes axes, double[] ends) {
        Vector3d sum = new Vector3d();
        for (Pieces.Skin k : skins) {
            if (k.isSkin()) {
                sum.add(k.outside().mul(Pieces.middle(k.sheet(), new Vector3d())));
            }
        }
        Direction best = null;
        double most = 0;
        for (Direction d : List.of(axes.facing(), axes.facing().getOpposite(), axes.u(), axes.u().getOpposite(), axes.v(), axes.v().getOpposite())) {
            double to = sum.dot(vector(d));
            if (room.contains(at.relative(d.getOpposite())) && (best == null || to > most + 1e-5)) {
                best = d;
                most = to;
            }
        }
        return best != null ? best : along(at, axes.v()) * 2 > ends[0] + ends[1] ? axes.v() : axes.v().getOpposite(); // in a slice too thin for a room
    }

    /** Whether more of the skin is open than closed; in a roof as the rain sees it, from above. */
    private static boolean isOpen(List<Pieces.Skin> skins, Direction side) {
        double open = 0;
        for (Pieces.Skin k : skins) {
            if (k.isSkin() && (k.kind() == Pieces.Kind.OPEN || k.seen())) {
                open += (k.kind() == Pieces.Kind.OPEN ? 1 : -1) * Pieces.middle(k.sheet(), new Vector3d()) * (side == Direction.UP ? Math.abs(k.outside().y) : 1);
            }
        }
        return open > 0;
    }

    private static int depth(List<Pieces.Skin> skins, Direction side) {
        double sum = 0, area = 0;
        for (Pieces.Skin k : skins) {
            if (k.isSkin() && k.kind() != Pieces.Kind.OPEN) {
                Vector3d middle = new Vector3d();
                double a = Pieces.middle(k.sheet(), middle);
                sum += a * (0.5 + middle.sub(0.5, 0.5, 0.5).dot(vector(side)));
                area += a;
            }
        }
        // two steps at least: Simulated takes a craft apart up to 0.2 blocks off the grid, and a thinner cell would replace the block it touches
        return area == 0 || isOpen(skins, side) ? 0 : Math.clamp(Math.round(sum / area * 8), 2, 8);
    }

    private static Vector3d vector(Direction d) {
        return new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    private static Vector3d turned(Vector3d p, Vector3d u, Vector3d up, Vector3d v) {
        return new Vector3d(u).mul(p.x).add(new Vector3d(up).mul(p.y)).add(new Vector3d(v).mul(p.z));
    }

    /** Whether a place counted from a frame is in its row. */
    private static boolean isOfRow(BlockPos p, AeroPanelFrame.Axes axes) {
        return along(p, axes.u()) == 0 && along(p, axes.facing()) == 0;
    }

    static int along(BlockPos p, Direction d) {
        return p.getX() * d.getStepX() + p.getY() * d.getStepY() + p.getZ() * d.getStepZ();
    }

    private static BlockPos at(AeroPanelFrame.Axes axes, int x, int y, int z) {
        return BlockPos.ZERO.relative(axes.u(), x).relative(axes.facing(), y).relative(axes.v(), z);
    }

    // ---- written -----------------------------------------------------------------------------------------------------

    /** Lays the body anew if anything of it has changed since its keeper last did: the one of its two last frames that comes first. */
    static void tick(ServerLevel level, AirframeBlockEntity frame) {
        List<AirframeBlockEntity> body = AirframeRow.body(frame);
        if (frame.laid == null && body.stream().noneMatch(AirframeBlockEntity::isWalled)) {
            return;
        }
        AirframeBlockEntity first = body.getFirst(), last = body.getLast();
        if (frame != (first.getBlockPos().asLong() <= last.getBlockPos().asLong() ? first : last)) {
            return;
        }
        if (frame == last) {
            Collections.reverse(body);
        }
        if (body.stream().filter(AirframeBlockEntity::isWalled).findFirst().orElse(null) instanceof AirframeBlockEntity one) { // a frame put in, or two bodies joined
            for (AirframeBlockEntity f : body) {
                if (!f.isWalled()) {
                    f.setWalled(true);
                    f.renewed = true;
                }
                if (f.isSolid() != one.isSolid()) {
                    f.setSolid(one.isSolid());
                }
            }
        }
        List<Object> now = new ArrayList<>();
        for (AirframeBlockEntity f : body) {
            if (!f.isKnown() || f.isParted()) {
                return;
            }
            f.shut();
            now.addAll(List.of(f.getBlockPos(), f.getData(), f.isWalled(), f.isSolid()));
        }
        SubLevel craft = Sable.HELPER.getContaining(level, frame.getBlockPos());
        if (craft != null && due(body).anyMatch(p -> isClear(level, craft, p))) {
            frame.laid = null;
        }
        if (!now.equals(frame.laid) && body.stream().noneMatch(AirframeBlockEntity::isPulled)) { // else what hangs there would drop at a shape only passed through
            body.forEach(f -> f.laid = null); // those that keep it no longer may do so again
            frame.laid = now;
            lay(level, body);
        }
    }

    /** What a player is told, and whether anything was done. */
    public record Told(boolean done, Component text) {
        private Told(boolean done, String key) {
            this(done, Component.translatable("create_aerospace.hull." + key));
        }
    }

    /** Makes the skin of a frame's body solid and whole, or no more than drawn. In flight the cells that go stay, there for nobody, until the craft is taken apart. */
    public static Told turn(ServerLevel level, AirframeBlockEntity frame, boolean on) {
        List<AirframeBlockEntity> body = AirframeRow.body(frame);
        if (!body.stream().allMatch(AirframeBlockEntity::isKnown)) {
            return new Told(false, "unloaded");
        }
        mend(level, body);
        body.forEach(f -> {
            f.setWalled(on);
            f.renewed = true;
        });
        lay(level, body);
        return new Told(true, on ? "on" : "off");
    }

    /** Has a solid skin drawn as thick pieces, or as sheets on hoops. */
    public static Told look(AirframeBlockEntity frame, boolean solid) {
        if (!frame.isWalled()) {
            return new Told(false, "light");
        }
        AirframeRow.body(frame).forEach(f -> f.setSolid(solid));
        return new Told(true, solid ? "solid" : "sheets");
    }

    /** Closes the holes in a body's skin, those of players' blows too, and in flight whatever else lacks a cell. Whether there were any. */
    static boolean mend(ServerLevel level, List<AirframeBlockEntity> body) {
        BlockPos origin = body.getFirst().getBlockPos();
        Set<BlockPos> holes = body.stream().flatMap(AirframeBlockEntity::holes).collect(Collectors.toSet());
        boolean any = Sable.HELPER.getContaining(level, origin) instanceof SubLevel craft && body.getFirst().isWalled()
                && torn(body.stream().map(f -> new Station(f.getBlockPos().subtract(origin), Look.of(f))).toList(), p -> place(level, origin.offset(p), true, holes)).stream().anyMatch(p -> isClear(level, craft, origin.offset(p)));
        if (any) {
            body.forEach(f -> f.renewed = true);
        }
        for (AirframeBlockEntity f : body) {
            any |= f.freed.addAll(f.forget(p -> true)); // in flight, too
            f.blown.clear(); // no hole of a blast a moment ago
            f.shot.clear();
            for (BlockPos p : laidBy(level, f.getBlockPos())) {
                if (level.getBlockEntity(p) instanceof CellBlockEntity c && c.isCut()) {
                    c.setCut(false);
                    CellBlock.owners(level, p).forEach(o -> layAnew(level, o)); // another body's, too
                    any = true;
                }
            }
        }
        if (any) {
            lay(level, body);
        }
        return any;
    }

    /** Has a frame's body laid again though nothing of it has changed. */
    public static void layAnew(Level level, BlockPos frame) {
        if (level.getBlockEntity(frame) instanceof AirframeBlockEntity f) {
            AirframeRow.body(f).forEach(g -> g.laid = g.laid == null ? null : List.of());
        }
    }

    /** A player's blow: this cell's skin is gone until {@link #mend} closes it. The cell stays, there for nobody, or it would be laid anew at the next landing. */
    public static void cut(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof CellBlockEntity c && c.pieces() instanceof Pieces p) {
            c.setCut(true);
            set(level, pos, c.getBlockState().getValue(AeroPanelBlock.FACING), 0, p.skins().stream().map(k -> new Pieces.Skin(k.sheet(), k.material(), k.owner(), Pieces.Kind.OPEN, k.solid())).toList());
            CellBlock.owners(level, pos).forEach(o -> layAnew(level, o)); // for what lies past an edge there
        }
    }

    private static Place place(ServerLevel level, BlockPos pos, boolean aboard, Set<BlockPos> holes) {
        if (level.getBlockEntity(pos) instanceof CellBlockEntity c) {
            return c.isKept() ? Place.TAKEN : c.isCut() ? Place.CUT : Place.FREE;
        }
        BlockState s = level.getBlockState(pos);
        return !s.canBeReplaced() ? Place.of(s, level, pos) : holes.contains(pos) ? Place.HOLE : aboard ? Place.MISSING : Place.FREE;
    }

    // ---- damage ------------------------------------------------------------------------------------------------------

    private static boolean setting; // on the server's thread: a hull's cells are being set, and what goes meanwhile goes with them
    private static final Map<GlobalPos, Long> TAKEN = new HashMap<>(); // where players broke blocks lately, or moves took them along, and the game time then
    private static final int LATELY = 100; // longer than a body waits for another block
    private static long tidiedAt = -1, blastAt = -1, landing = -1; // game times: when that was last cleared of old ones; when something was last blown up; since when a contraption is put back

    public static void setUp() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (BlockEvent.BreakEvent event) -> {
            if (event.getLevel() instanceof ServerLevel level) {
                taken(level, event.getPos());
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (PlayerInteractEvent.LeftClickBlock event) -> clicked(event));
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (PlayerInteractEvent.RightClickBlock event) -> clicked(event));
        NeoForge.EVENT_BUS.addListener((ExplosionEvent.Detonate event) -> {
            if (event.getLevel() instanceof ServerLevel level) {
                blastAt = level.getGameTime();
                Set<BlockPos> others = event.getAffectedBlocks().stream().filter(p -> !level.isEmptyBlock(p) && !CellBlock.isCell(level.getBlockState(p))).collect(Collectors.toSet());
                // planks in the middle of others have no cell beside them that is hit, too, but one that draws their skin; not one look round them all: a blast has places in crafts' plots, too, millions of blocks away
                Stream<BlockPos> behind = others.stream().map(p -> new ChunkPos(p).getWorldPosition()).distinct().flatMap(p -> around(level, p, p.offset(15, 0, 15)).stream()).distinct()
                        .filter(c -> c.pieces() instanceof Pieces p && p.skins().stream().anyMatch(k -> k.isTaken() && others.contains(c.getBlockPos().offset(k.at())))).map(CellBlockEntity::getBlockPos);
                Stream.concat(event.getAffectedBlocks().stream(), behind).flatMap(p -> CellBlock.owners(level, p).stream()).distinct().toList().forEach(o -> {
                    ((AirframeBlockEntity) level.getBlockEntity(o)).blown.addAll(others);
                    layAnew(level, o); // which forgets those that stood it, or that a wind charge only touched
                });
            }
        });
        NeoForge.EVENT_BUS.addListener((BlockEvent.NeighborNotifyEvent event) -> {
            // a waterlogged block leaves its water; water that flows does so while the level handles its fluids' ticks
            if (event.getLevel() instanceof ServerLevel level && (event.getState().isAir() || event.getState().getBlock() instanceof LiquidBlock && !level.isHandlingTick()) && Direction.stream().anyMatch(d -> AirframeRow.isOfRow(level.getBlockState(event.getPos().relative(d))))) {
                gone(level, event.getPos());
            }
            if (!TAKEN.isEmpty() && event.getLevel() instanceof ServerLevel level && !event.getState().canBeReplaced()) {
                TAKEN.remove(GlobalPos.of(level.dimension(), event.getPos())); // another block stands there now, and may be shot
            }
        });
    }

    /** A toolbox or a backpack that is picked up, and a torch under a bucket's water, go without a word of their own, at once or a tick after the click; what is only clicked at can be shot after that. */
    private static void clicked(PlayerInteractEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getFace() != null) {
            for (BlockPos p : List.of(event.getPos(), event.getPos().relative(event.getFace()))) {
                TAKEN.merge(GlobalPos.of(level.dimension(), p.immutable()), level.getGameTime() - LATELY + 2, Math::max);
            }
        }
    }

    /** A block of a row is gone: unless a player took it out, or a move, the ends there stay open. */
    static void gone(ServerLevel level, BlockPos pos) {
        if (isShot(level, pos)) {
            AirframeRow.torn(level, pos);
        }
    }

    /** Whether a block that is gone was shot or drilled away. If not, that is kept in mind: redstone dust beside a gap tells of it again at each change. */
    public static boolean isShot(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime();
        if (isLately(TAKEN.getOrDefault(GlobalPos.of(level.dimension(), pos), (long) -LATELY), now)) {
            return false;
        }
        if (!setting && (blastAt == now || !level.isHandlingTick() && !isWithAnother(level, pos, now))) { // pistons work and sand falls while the level handles its blocks' ticks, shells and drills don't
            return true;
        }
        taken(level, pos);
        return false;
    }

    /** A block that a player breaks, or a move takes along. */
    public static void taken(ServerLevel level, BlockPos pos) {
        taken(level, pos, level.getGameTime());
    }

    private static void taken(ServerLevel level, BlockPos pos, long then) {
        long now = level.getGameTime();
        if (tidiedAt != now) { // not for each block of a contraption
            tidiedAt = now;
            TAKEN.values().removeIf(t -> !isLately(t, now));
        }
        TAKEN.put(GlobalPos.of(level.dimension(), pos.immutable()), then);
    }

    /** Whether a block close by is taken in this very tick: the other half of a bed or a door goes with it. */
    private static boolean isWithAnother(ServerLevel level, BlockPos pos, long now) {
        return TAKEN.entrySet().stream().anyMatch(e -> e.getValue() == now && e.getKey().dimension() == level.dimension() && e.getKey().pos().closerThan(pos, 8));
    }

    private static boolean isLately(long then, long now) {
        return then <= now && now - then < LATELY;
    }

    /** What a contraption of Create takes the place of as it is put back isn't shot. */
    public static void landing(ServerLevel level, boolean begins) {
        landing = begins ? level.getGameTime() : -1;
    }

    /** A cell was shot or drilled away: its place stays open, also when the body is laid anew, until {@link #mend} or a new cover closes it. Where the skin was open nothing is lost. */
    public static void lost(ServerLevel level, BlockPos pos, int depth) {
        if (setting || !(level.getBlockEntity(pos) instanceof CellBlockEntity c) || !(c.pieces() instanceof Pieces p)) {
            return;
        }
        boolean hole = landing != level.getGameTime() && (c.isCut() || !isOpening(depth, p.skins()) && (depth > 0 || !level.isHandlingTick())); // a piston comes through what stands open, a floor over the ground, too
        for (BlockPos at : CellBlock.owners(level, pos)) {
            AirframeBlockEntity f = (AirframeBlockEntity) level.getBlockEntity(at);
            if (hole) {
                f.addHole(pos);
                f.shot.add(pos.immutable());
            } else {
                f.freed.add(pos.immutable());
            }
            for (boolean one : new boolean[] {true, false}) { // the next ones, too: one that is swapped takes its own along
                AirframeRow.Next n = AirframeRow.next(level, at, f.getBlockState(), one);
                if (hole && n.isBay()) {
                    n.frame().addHole(pos);
                }
            }
            layAnew(level, at);
        }
    }

    /** Whether a cell is part of an open door, of which nobody sees more than its edge. */
    private static boolean isOpening(int depth, List<Pieces.Skin> skins) {
        return depth == 0 && skins.stream().anyMatch(k -> k.kind() == Pieces.Kind.OPEN);
    }

    private static void empty(ServerLevel level, BlockPos pos) {
        taken(level, pos, level.getGameTime() - 1); // it may lie past the end of a row, and nothing is torn there; a tick ago, or whatever is shot beside it now would count as taken, too
        change(level, pos, Blocks.AIR.defaultBlockState());
    }

    private static void change(ServerLevel level, BlockPos pos, BlockState to) {
        boolean was = setting;
        setting = true;
        try {
            level.setBlock(pos, to, Block.UPDATE_ALL); // what hangs on it is told
        } finally {
            setting = was;
        }
    }

    /**
     * A block that stood in an open doorway, the wall or the floor goes: the next laying sets a cell there again, or in flight the way would never close. One that is shot, or goes with the cells beside it, leaves a
     * hole, as they do.
     */
    public static void refill(ServerLevel level, BlockPos frame, BlockPos pos, boolean shot) {
        if (level.getBlockEntity(frame) instanceof AirframeBlockEntity f) {
            (shot || Direction.stream().map(pos::relative).anyMatch(f.shot::contains) ? f.blown : f.freed).add(pos.immutable());
            layAnew(level, frame);
        }
    }

    /** The places that blocks have left since the body was last laid; but not those of the belly with a floor over them: there the hull is closed. */
    private static Set<BlockPos> freed(ServerLevel level, List<AirframeBlockEntity> body) {
        Set<BlockPos> out = new HashSet<>();
        body.forEach(f -> {
            out.addAll(f.freed);
            f.freed.clear();
        });
        Set<BlockPos> room = out.isEmpty() ? Set.of() : room(body.stream().map(f -> new Station(f.getBlockPos(), Look.of(f))).toList());
        out.removeIf(p -> isFloored(level, room, p));
        return out;
    }

    /** Whether a cell in the room over a place holds the floor there. */
    private static boolean isFloored(ServerLevel level, Set<BlockPos> room, BlockPos p) {
        BlockPos over = p.above();
        while (room.contains(over) && !CellBlock.isCell(level.getBlockState(over))) {
            over = over.above();
        }
        return !room.contains(p) && room.contains(over);
    }

    /** The places of other blocks that were blown away since the body was last laid. */
    private static Set<BlockPos> blown(ServerLevel level, List<AirframeBlockEntity> body) {
        Set<BlockPos> all = new HashSet<>();
        body.forEach(f -> {
            all.addAll(f.blown);
            f.blown.clear();
        });
        all.removeIf(p -> !level.getBlockState(p).canBeReplaced());
        return all;
    }

    /** Whether nothing of the world is in a craft's place any more, and no other block of the craft. */
    private static boolean isClear(ServerLevel level, SubLevel craft, BlockPos pos) {
        if (!level.getBlockState(pos).canBeReplaced() && !CellBlock.isCell(level.getBlockState(pos))) {
            return false; // of the middle of a wide door nobody tells when it goes
        }
        AABB place = null;
        for (int k = 0; k < 8; k++) {
            Vec3 corner = craft.logicalPose().transformPosition(Vec3.atCenterOf(pos).add((k & 1) - 0.5, (k >> 1 & 1) - 0.5, (k >> 2) - 0.5));
            place = place == null ? new AABB(corner, corner) : place.minmax(new AABB(corner, corner));
        }
        return BlockPos.betweenClosedStream(place.deflate(0.05)).allMatch(p -> level.getBlockState(p).getCollisionShape(level, p).isEmpty());
    }

    /** The frames nearest to a place, as many as know of a cell's: what is to be done there is kept by them, and one that is swapped takes its own along. */
    private static Stream<AirframeBlockEntity> near(List<AirframeBlockEntity> body, BlockPos p) {
        return body.stream().sorted(Comparator.comparingDouble(f -> f.getBlockPos().distSqr(p))).limit(3);
    }

    /** The places that wait for the world, or a door, to be out of their way. */
    private static Stream<BlockPos> due(List<AirframeBlockEntity> body) {
        return body.stream().flatMap(f -> f.due.stream().map(p -> f.getBlockPos().offset(p))).distinct();
    }

    private static void wait(List<AirframeBlockEntity> body, BlockPos p) {
        near(body, p).forEach(f -> f.due.add(p.subtract(f.getBlockPos())));
    }

    /** The places that the ground had when the craft was put together and that a cell is needed in, as far as it is out of them. */
    private static Set<BlockPos> lifted(ServerLevel level, SubLevel craft, List<AirframeBlockEntity> body, List<Station> stations, Set<BlockPos> holes) {
        BlockPos origin = body.getFirst().getBlockPos();
        if (body.stream().anyMatch(f -> f.grounded)) {
            torn(stations, p -> place(level, origin.offset(p), true, holes)).forEach(p -> wait(body, origin.offset(p)));
        }
        Set<BlockPos> out = due(body).filter(p -> isClear(level, craft, p)).collect(Collectors.toSet());
        body.forEach(f -> {
            f.grounded = false;
            f.due.removeIf(p -> out.contains(f.getBlockPos().offset(p)));
            f.setChanged();
        });
        return out;
    }

    /** On the ground cells are set and removed. On a craft they stay where they are and only what is in them changes: one that has lost all its skin is there for nobody. */
    static void lay(ServerLevel level, List<AirframeBlockEntity> body) {
        body.forEach(AirframeBlockEntity::rememberBays);
        BlockPos origin = body.getFirst().getBlockPos();
        SubLevel craft = Sable.HELPER.getContaining(level, origin);
        boolean aboard = craft != null;
        List<Station> stations = body.stream().map(f -> new Station(f.getBlockPos().subtract(origin), f.isWalled() ? Look.of(f) : bare(Look.of(f)))).toList();
        boolean torn = body.stream().anyMatch(f -> f.torn);
        body.forEach(f -> {
            f.torn = false;
            f.shot.clear();
            f.forget(p -> CellBlock.isCell(level.getBlockState(p))); // a cell was put there since
        });
        Set<BlockPos> blown = blown(level, body), freed = freed(level, body), holes = body.stream().flatMap(AirframeBlockEntity::holes).collect(Collectors.toSet());
        if (aboard) {
            freed.removeIf(p -> {
                if (isClear(level, craft, p)) {
                    return false;
                }
                wait(body, p); // a cell set into a rock would throw the craft: it waits until the craft is off it, or a door has gone from there
                return true;
            });
            freed.addAll(lifted(level, craft, body, stations, holes));
        } else {
            body.forEach(f -> {
                f.grounded = true;
                f.due.clear();
            });
            Set<BlockPos> room = holes.isEmpty() ? Set.of() : room(body.stream().map(f -> new Station(f.getBlockPos(), Look.of(f))).toList());
            AeroPanelFrame.Axes axes = stations.getFirst().look().axes();
            Set<BlockPos> under = new HashSet<>();
            for (BlockPos p : holes) { // a floor that stood over the ground when it was shot: elsewhere its skin lies under it
                BlockPos low = p;
                while (room.contains(low)) {
                    low = low.below();
                }
                if (!low.equals(p)) {
                    under.add(low);
                }
            }
            holes.addAll(under);
            for (BlockPos p : under) { // and with it the strip under the row, where no floor stood
                Direction.Plane.HORIZONTAL.stream().filter(d -> under.contains(p.relative(d, 2)) && isOfRow(p.relative(d).above().subtract(origin), axes)).forEach(d -> holes.add(p.relative(d)));
            }
        }
        Function<BlockPos, Place> places = p -> place(level, origin.offset(p), aboard && !freed.contains(origin.offset(p)), holes);
        if (!blown.isEmpty()) { // where a cell with skin would stand in now there is a hole; what stood in the room or in an open door leaves none
            Map<BlockPos, Cell> whole = cells(stations, p -> blown.contains(origin.offset(p)) ? Place.FREE : places.apply(p));
            Set<BlockPos> room = room(body.stream().map(f -> new Station(f.getBlockPos(), Look.of(f))).toList());
            for (BlockPos p : blown) {
                if (whole.get(p.subtract(origin)) instanceof Cell c && isOpening(c.depth, c.skins)) {
                    freed.add(p);
                } else if (whole.containsKey(p.subtract(origin)) && !isFloored(level, room, p) && holes.add(p)) { // the ground under a floor that has stood it isn't the hull's
                    near(body, p).forEach(f -> f.addHole(p));
                }
            }
        }
        if (aboard && torn) { // an end that is open now has cells that are there for nobody, as an open door has them, or it could never be closed in flight
            cells(stations, p -> places.apply(p) == Place.MISSING ? Place.FREE : places.apply(p)).forEach((p, c) -> {
                if (places.apply(p) == Place.MISSING && isOpening(c.depth, c.skins)) {
                    freed.add(origin.offset(p));
                }
            });
        }
        if (aboard && body.stream().anyMatch(f -> f.renewed)) { // no cells have been there yet, or those that hung loose past an end have come off
            cells(stations, p -> places.apply(p) == Place.MISSING ? Place.FREE : places.apply(p)).keySet().stream().map(origin::offset).filter(p -> body.stream().anyMatch(f -> f.isNew(p))).forEach(p -> {
                if (isClear(level, craft, p)) {
                    freed.add(p);
                } else {
                    wait(body, p);
                }
            });
        }
        body.forEach(AirframeBlockEntity::done);
        Map<BlockPos, Cell> cells = cells(stations, places);
        cells.keySet().removeIf(p -> places.apply(p) == Place.HOLE);
        Set<BlockPos> frames = new HashSet<>();
        body.forEach(f -> frames.add(f.getBlockPos()));
        if (aboard) { // by itself Sable gives a craft new chunks right beside its blocks only
            WingFlaps.makeRoom(level, craft.getPlot(), cells.keySet().stream().map(origin::offset));
        }
        write(level, origin, cells, frames, aboard, around(level, body.getFirst().getBlockPos(), body.getLast().getBlockPos()));
    }

    /**
     * Puts a body's cells into the level. What other bodies have in them stays; cells that nothing is left in go, but aboard, where they are there for nobody then.
     *
     * @param mine   the places of the body's frames
     * @param around all cells that may have some of its skin
     */
    static void write(ServerLevel level, BlockPos origin, Map<BlockPos, Cell> cells, Set<BlockPos> mine, boolean aboard, List<CellBlockEntity> around) {
        Map<BlockPos, List<Pieces.Skin>> others = new HashMap<>(); // of each cell round here that is this body's, or is to be
        for (CellBlockEntity c : around) {
            if (c.pieces() instanceof Pieces p) {
                BlockPos pos = c.getBlockPos();
                List<Pieces.Skin> theirs = p.skins().stream().filter(k -> !mine.contains(pos.offset(k.owner())) && isLaid(level, pos.offset(k.owner()))).toList();
                if (theirs.size() < p.skins().size() || p.isEmpty() || cells.containsKey(pos.subtract(origin))) {
                    others.put(pos, theirs);
                }
            }
        }
        cells.forEach((at, cell) -> {
            BlockPos pos = origin.offset(at);
            List<Pieces.Skin> skins = new ArrayList<>(cell.skins);
            BlockState was = level.getBlockState(pos);
            List<Pieces.Skin> theirs = others.containsKey(pos) ? others.remove(pos) : List.of();
            boolean shared = (cell.depth == 0 || cell.depth == CellBlock.SKIN_ONLY) && CellBlock.isCell(was) && was.getValue(CellBlock.DEPTH) > 0 && depth(theirs, was.getValue(AeroPanelBlock.FACING)) > 0; // another body's hull goes through it
            skins.addAll(theirs);
            skins.sort(Comparator.comparing(k -> pos.offset(k.owner()))); // the same whichever body is laid last
            if (shared && cell.depth == 0 && !(level.getBlockEntity(pos) instanceof CellBlockEntity c && c.holds(skins))) { // else the two lay each other anew for ever
                theirs.forEach(k -> layAnew(level, pos.offset(k.owner()))); // how it stands went by both till now
            }
            set(level, pos, shared ? was.getValue(AeroPanelBlock.FACING) : cell.out, shared ? was.getValue(CellBlock.DEPTH) : cell.depth, skins.size() > Pieces.MOST ? skins.subList(0, Pieces.MOST) : skins);
        });
        others.forEach((pos, theirs) -> {
            if (!theirs.isEmpty()) {
                set(level, pos, level.getBlockState(pos).getValue(AeroPanelBlock.FACING), level.getBlockState(pos).getValue(CellBlock.DEPTH), theirs);
                theirs.forEach(k -> layAnew(level, pos.offset(k.owner())));
            } else if (aboard && level.getBlockState(pos).getValue(AeroPanelBlock.FACING) == Direction.UP && !level.getBlockState(pos.above()).isAir() && !CellBlock.isCell(level.getBlockState(pos.above()))
                    && column(cells, pos.subtract(origin), false) && column(cells, pos.subtract(origin), true)) {
                return; // a floor that lies lower now: what stands on it would drop
            } else if (aboard) {
                set(level, pos, level.getBlockState(pos).getValue(AeroPanelBlock.FACING), 0, List.of());
            } else {
                empty(level, pos);
            }
        });
    }

    /** Whether a hull has a cell in the same column as a place, somewhere over it or under it. */
    private static boolean column(Map<BlockPos, Cell> cells, BlockPos p, boolean over) {
        return cells.keySet().stream().anyMatch(q -> q.getX() == p.getX() && q.getZ() == p.getZ() && (over ? q.getY() > p.getY() : q.getY() < p.getY()));
    }

    private static Look bare(Look l) {
        return new Look(l.axes(), l.data().withCover(null), l.one(), l.other(), l.light(), true, l.solid(), l.torn());
    }

    private static boolean isLaid(ServerLevel level, BlockPos frame) {
        return !level.isLoaded(frame) || level.getBlockEntity(frame) instanceof AirframeBlockEntity f && f.isWalled();
    }

    /** All cells a body can have skin in. */
    public static List<CellBlockEntity> around(Level level, BlockPos a, BlockPos b) {
        return around(level, a, b, HIGH + 1, CellBlockEntity.class);
    }

    /** All block entities of a kind in the loaded chunks round a box. */
    static <T extends BlockEntity> List<T> around(Level level, BlockPos a, BlockPos b, int reach, Class<T> kind) {
        List<T> out = new ArrayList<>();
        for (int x = Math.min(a.getX(), b.getX()) - reach >> 4; x <= Math.max(a.getX(), b.getX()) + reach >> 4; x++) {
            for (int z = Math.min(a.getZ(), b.getZ()) - reach >> 4; z <= Math.max(a.getZ(), b.getZ()) + reach >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) instanceof LevelChunk chunk) {
                    chunk.getBlockEntities().values().forEach(e -> {
                        if (kind.isInstance(e)) {
                            out.add(kind.cast(e));
                        }
                    });
                }
            }
        }
        return out;
    }

    /** The cells that a frame has a part in. */
    public static List<BlockPos> laidBy(ServerLevel level, BlockPos frame) {
        return around(level, frame, frame).stream().filter(c -> c.pieces() instanceof Pieces p && p.skins().stream().anyMatch(k -> c.getBlockPos().offset(k.owner()).equals(frame))).map(CellBlockEntity::getBlockPos).toList();
    }

    private static void set(ServerLevel level, BlockPos pos, Direction out, int depth, List<Pieces.Skin> skins) {
        BlockState was = level.getBlockState(pos), is = CellBlock.isCell(was) && was.getValue(AeroPanelBlock.FACING) == out ? was : AerospaceRegistry.CELL.get().defaultBlockState().setValue(AeroPanelBlock.FACING, out);
        is = is.setValue(CellBlock.DEPTH, depth);
        if (is != was) {
            change(level, pos, is);
        }
        if (level.getBlockEntity(pos) instanceof CellBlockEntity c && !c.holds(skins)) {
            c.set(new Pieces(skins));
        }
    }

    /** Takes the skin that a frame has laid away. Its next ones lay theirs first: only cells that nothing is left in go, and what hangs on the others stays. */
    static void leave(ServerLevel level, BlockPos frame) {
        if (isLaid(level, frame)) {
            return; // another one stands there by now
        }
        boolean aboard = Sable.HELPER.getContaining(level, frame) != null;
        Set<BlockPos> others = new LinkedHashSet<>();
        for (BlockPos at : laidBy(level, frame)) {
            if (level.getBlockEntity(at) instanceof CellBlockEntity c && c.pieces() instanceof Pieces p) {
                p.skins().forEach(k -> others.add(at.offset(k.owner())));
            }
        }
        while (!others.isEmpty()) {
            BlockPos next = others.iterator().next();
            others.remove(next);
            if (level.isLoaded(next) && level.getBlockEntity(next) instanceof AirframeBlockEntity f && f.isWalled()) {
                List<AirframeBlockEntity> body = AirframeRow.body(f);
                body.forEach(g -> others.remove(g.getBlockPos()));
                if (body.stream().allMatch(AirframeBlockEntity::isKnown)) {
                    lay(level, body);
                }
            }
        }
        for (CellBlockEntity c : around(level, frame, frame)) {
            BlockPos pos = c.getBlockPos();
            if (c.pieces() instanceof Pieces pieces) {
                List<Pieces.Skin> rest = pieces.skins().stream().filter(k -> !pos.offset(k.owner()).equals(frame)).toList();
                if (rest.size() < pieces.skins().size()) {
                    if (!rest.isEmpty() || aboard) {
                        set(level, pos, c.getBlockState().getValue(AeroPanelBlock.FACING), rest.isEmpty() ? 0 : c.getBlockState().getValue(CellBlock.DEPTH), rest);
                    } else {
                        empty(level, pos);
                    }
                }
            }
        }
    }
}
