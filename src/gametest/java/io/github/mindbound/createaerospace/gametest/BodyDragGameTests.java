package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aero.Glide;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeData.End;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Cover.Panel;
import io.github.mindbound.createaerospace.airframe.Cover.Place;
import io.github.mindbound.createaerospace.airframe.Cover.Skin;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.airframe.Skins;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork.CraftInfo;
import io.github.mindbound.createaerospace.gametest.WingForcesGameTests.Sky;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.SPACER;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.STONE;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.BATCH;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.panel;

/** The drag of all of a craft that isn't wing: which blocks and which bodies have it, worked out anew when they change, and flown as the sheet says. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BodyDragGameTests {

    private BodyDragGameTests() {}

    /** Square, two blocks wide, a quarter of one under its row; and the tip of a nose. */
    private static final Outline HOOP = new Outline(32, 32, 0, 0, -4), TIP = new Outline(4, 4, 0, 0, 10);
    private static final End NOSE = new End(48, TIP);

    /** A row of blocks somewhere on a craft, its frames that far along it. */
    private record Row(BlockPos first, Direction up, Direction along, int length, Map<Integer, AirframeData> frames) {
        Row with(Map<Integer, AirframeData> frames) {
            return new Row(first, up, along, length, frames);
        }

        BlockPos at(int k) {
            return first.relative(along, k);
        }

        BlockState state(int k) {
            return frames.containsKey(k) ? frame(up, along, false) : SPACER;
        }
    }

    private static final Row FUSELAGE = new Row(HOME.offset(-8, -1, 6), Direction.UP, Direction.EAST, 18, Map.of());

    private static AirframeData data(@Nullable End one, @Nullable End other, @Nullable Cover cover) {
        return new AirframeData(HOOP, true, one, other, cover, null);
    }

    /** Four frames, a nose and a tail; {@code covers} from the nose on. */
    private static Map<Integer, AirframeData> four(@Nullable End nose, @Nullable End tail, Cover... covers) {
        Map<Integer, AirframeData> out = new TreeMap<>();
        for (int k = 0; k < 4; k++) {
            out.put(new int[] {0, 6, 11, 17}[k], data(k == 3 ? tail : null, k == 0 ? nose : null, covers.length == 1 ? covers[0] : covers[k]));
        }
        return out;
    }

    /** A cover with these panels open, on the side its v axis points to and on the other. */
    private static Cover open(Set<Place> one, Set<Place> other) {
        return new Cover(open(one), open(other));
    }

    private static Skin open(Set<Place> places) {
        return new Skin(Arrays.stream(Place.values()).map(p -> new Panel(null, places.contains(p))).toList());
    }

    /** A small flat wing over a row, and what stands beside it. */
    private static ServerSubLevel craft(Sky sky, Row row, Map<BlockPos, BlockState> more) {
        Map<BlockPos, BlockState> all = new java.util.LinkedHashMap<>();
        box(0, 1, 0, 0, 0, 12).forEach(p -> all.put(p, panel(Direction.UP)));
        for (int k = 0; k < row.length; k++) {
            all.put(row.at(k), row.state(k));
        }
        all.putAll(more);
        all.forEach((p, s) -> sky.level.setBlock(p, s, 2 | Block.UPDATE_KNOWN_SHAPE));
        row.frames.forEach((k, d) -> ((AirframeBlockEntity) sky.level.getBlockEntity(row.at(k))).setData(d));
        List<BlockPos> at = List.copyOf(all.keySet());
        return sky.ready(SubLevelAssemblyHelper.assembleBlocks(sky.level, at.getFirst(), at, BoundingBox3i.from(at)));
    }

    /** Where a place it was built at is now. */
    private static BlockPos aboard(Sky sky, ServerSubLevel c, BlockPos built) {
        return built.subtract(HOME).offset(sky.panels(c).getFirst().rel()).offset(sky.origin(c));
    }

    private static BodyDrag set(Sky sky, ServerSubLevel c, Row row) {
        row.frames.forEach((k, d) -> ((AirframeBlockEntity) sky.level.getBlockEntity(aboard(sky, c, row.at(k)))).setData(d));
        return WingForces.dragOf(sky.ready(c));
    }

    private static BodyDrag put(Sky sky, ServerSubLevel c, BlockPos built, BlockState state) {
        sky.level.setBlock(aboard(sky, c, built), state, 2 | Block.UPDATE_KNOWN_SHAPE);
        return WingForces.dragOf(sky.ready(c));
    }

    // Where the corners of a square outline stand in the level, so far along its row from the middle of its first cell.
    private static List<Vector3D> corners(Row row, double along, Outline o) {
        Vector3D v = WingAssembly.vector(row.along), up = WingAssembly.vector(row.up), u = up.crossProduct(v), middle = WingAssembly.vector(row.first).add(new Vector3D(0.5, 0.5, 0.5));
        List<Vector3D> out = new ArrayList<>();
        for (double[] p : new double[][] {{-1, o.bottom()}, {1, o.bottom()}, {1, o.top()}, {-1, o.top()}}) {
            out.add(new Vector3D(1, middle, along, v, p[0] * o.width() / 32, u, p[1] / 16 - 0.5, up));
        }
        return out;
    }

    // The same of any outline, all of its points.
    private static List<Vector3D> ring(Row row, double along, Outline o) {
        Vector3D v = WingAssembly.vector(row.along), up = WingAssembly.vector(row.up), u = up.crossProduct(v), middle = WingAssembly.vector(row.first).add(new Vector3D(0.5, 0.5, 0.5));
        return o.points(0).stream().map(p -> new Vector3D(1, middle, along, v, p[0], u, p[1] - 0.5, up)).toList();
    }

    private static BodyDrag.Hull hull(Row row, double from, Outline a, double to, Outline b, boolean skin, double edges, Integer... open) {
        return BodyDrag.Hull.between(corners(row, from, a), corners(row, to, b), WingAssembly.vector(row.along), skin, Set.of(open), edges);
    }

    private static void same(Sky sky, String what, List<BodyDrag.Box> boxes, List<BodyDrag.Hull> hulls, ServerSubLevel c, BodyDrag got) {
        BodyDrag want = BodyDrag.of(boxes, hulls, WingAssembly.vector(sky.wake(c)));
        CreateAerospace.LOGGER.info("[body drag] {}: {}", what, got);
        sky.check(Math.abs(got.area() - want.area()) < 1e-6, "%s: %.5f m2, not %.5f", what, got.area(), want.area());
        Vector3D at = got.at().add(WingAssembly.vector(HOME.subtract(sky.panels(c).getFirst().rel())));
        sky.check(at.distance(want.at()) < 1e-6, "%s: it acts at %s, not %s", what, at, want.at());
    }

    /** The bodies that hoops draw, and no other: its skin's halves, its ends, its openings, whichever way a frame looks. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void bodiesDragAsTheyAreDrawn(GameTestHelper helper) {
        WingForcesGameTests.fly(helper, sky -> {
            Cover none = null, closed = Cover.CANVAS;
            Row row = FUSELAGE.with(four(NOSE, NOSE, closed));
            ServerSubLevel c = craft(sky, row, Map.of());
            List<BodyDrag.Hull> skin = List.of(hull(row, -3.5, TIP, -0.5, HOOP, true, 0), hull(row, -0.5, HOOP, 17.5, HOOP, true, 0), hull(row, 17.5, HOOP, 20.5, TIP, true, 0));
            BodyDrag covered = WingForces.dragOf(c);
            same(sky, "covered", List.of(), skin, c, covered);
            sky.check(covered.area() < 0.9, "covered it has %.2f m2", covered.area());
            AirframeBlockEntity frame = (AirframeBlockEntity) sky.level.getBlockEntity(aboard(sky, c, row.at(0)));
            sky.check(Hull.turn(sky.level, frame, true).done() && sky.level.getBlockState(aboard(sky, c, row.at(3).below())).getBlock() instanceof CellBlock, "the skin isn't solid");
            same(sky, "with a solid skin", List.of(), skin, c, WingForces.dragOf(sky.ready(c)));

            // frames and spacers that aren't drawn, as they would come through a slim skin
            Outline slim = new Outline(10, 10, 0, 0, 3);
            Row boom = new Row(HOME.offset(0, -1, 6), Direction.UP, Direction.EAST, 4, Map.of(0, new AirframeData(slim, true, null, null, closed, null), 3, new AirframeData(slim, true, null, null, closed, null)));
            ServerSubLevel thin = craft(sky, boom, Map.of());
            same(sky, "slim", List.of(), List.of(hull(boom, -0.5, slim, 3.5, slim, true, 0)), thin, WingForces.dragOf(thin));

            List<BodyDrag.Hull> hoops = List.of(hull(row, -3.5, TIP, -0.5, HOOP, false, 0), hull(row, -0.5, HOOP, 17.5, HOOP, false, 0), hull(row, 17.5, HOOP, 20.5, TIP, false, 0));
            BodyDrag bare = set(sky, c, row.with(four(NOSE, NOSE, none)));
            same(sky, "bare", List.of(), hoops, c, bare);
            sky.check(bare.area() > 3.6 + covered.area() / 2, "bare hoops have %.2f m2", bare.area());
            for (int k = 0; k < 4; k++) {
                Cover[] covers = {closed, closed, closed, closed};
                covers[k] = none;
                same(sky, "all covered but frame " + k, List.of(), hoops, c, set(sky, c, row.with(four(NOSE, NOSE, covers))));
            }

            // the top of one bay open, by both its frames; then through the tail as well; its side cut short by the end of the body
            Set<Place> top = Set.of(Place.TOP), no = Set.of();
            List<BodyDrag.Hull> cut = new ArrayList<>(skin);
            cut.set(1, hull(row, -0.5, HOOP, 17.5, HOOP, true, 2 * 2));
            BodyDrag opened = set(sky, c, row.with(four(NOSE, NOSE, closed, open(top, no), open(no, top), closed)));
            sky.near("a bay without its top", covered.area() + 2 * 2 * 0.125, opened.area(), 1e-6);
            sky.near("the same as a hull", BodyDrag.of(List.of(), cut, Vector3D.PLUS_I).area(), opened.area(), 1e-6);
            // an open slope drags as if it were blunt, 0.2 of what it leaves behind
            BodyDrag through = set(sky, c, row.with(four(NOSE, NOSE, closed, open(top, no), open(top, top), open(top, top))));
            double slope = Math.toDegrees(Math.atan((TIP.top() - HOOP.top()) / -48.0)), fade = Math.clamp((slope - 15) / 15, 0, 1);
            sky.check(through.area() > opened.area() + 0.1 && through.area() < opened.area() + 0.2 * 4 * (1 - fade), "open through the tail %.3f, a bay %.3f", through.area(), opened.area());
            Set<Place> most = Set.of(Place.TOP, Place.LEFT, Place.LEFT_LOW, Place.RIGHT, Place.RIGHT_LOW);
            List<BodyDrag.Hull> floor = List.of(hull(row, -3.5, TIP, -0.5, HOOP, true, 6, 1, 2, 3), hull(row, -0.5, HOOP, 17.5, HOOP, true, 0, 1, 2, 3), hull(row, 17.5, HOOP, 20.5, TIP, true, 6, 1, 2, 3));
            BodyDrag rest = set(sky, c, row.with(four(NOSE, NOSE, open(most, most))));
            same(sky, "with only a floor left", List.of(), floor, c, rest);
            sky.check(rest.area() > 3 && rest.area() < bare.area() + 1.5, "with only a floor left %.3f, bare %.3f", rest.area(), bare.area());
            // the top of the tail only, not of the bay before it
            same(sky, "the tail without its top", List.of(), List.of(skin.get(0), skin.get(1), hull(row, 17.5, HOOP, 20.5, TIP, true, 2 * 2, 2)), c, set(sky, c, row.with(four(NOSE, NOSE, closed, closed, closed, open(top, no)))));
            // where the body ends without a tail, what the cover holds beyond it is no opening
            List<BodyDrag.Hull> blunt = List.of(skin.get(0), hull(row, -0.5, HOOP, 17.5, HOOP, true, 2 * 2));
            BodyDrag last = set(sky, c, row.with(four(NOSE, null, closed, closed, open(top, no), open(top, top))));
            sky.near("the last bay without its top", BodyDrag.of(List.of(), blunt, Vector3D.PLUS_I).area(), last.area(), 1e-6);
            // a lower corner too small for a panel of its own on one hoop, but not on the next: open on both
            Outline sharp = new Outline(32, 32, 0, 4, -4), round = new Outline(32, 32, 0, 12, -4);
            Map<Integer, AirframeData> corner = new TreeMap<>(four(NOSE, NOSE, closed));
            corner.put(6, new AirframeData(sharp, true, null, null, open(Set.of(Place.LOWER_LEFT), no), null));
            corner.put(11, new AirframeData(round, true, null, null, open(no, Set.of(Place.LOWER_LEFT)), null));
            List<Vector3D> first = ring(row, -0.5, HOOP), second = ring(row, 6, sharp), third = ring(row, 11, round), fourth = ring(row, 17.5, HOOP);
            double ends = 0;
            for (int k : new int[] {10, 11}) {
                ends += second.get(k).distance(second.get(k + 1)) + third.get(k).distance(third.get(k + 1));
            }
            Vector3D along = WingAssembly.vector(row.along);
            List<BodyDrag.Hull> cornered = List.of(skin.get(0), BodyDrag.Hull.between(first, second, along, true, Set.of(), 0), BodyDrag.Hull.between(second, third, along, true, Set.of(10, 11), ends),
                    BodyDrag.Hull.between(third, fourth, along, true, Set.of(), 0), skin.get(2));
            sky.near("a corner that opens out", BodyDrag.of(List.of(), cornered, Vector3D.PLUS_I).area(), set(sky, c, row.with(corner)).area(), 1e-6);
            // what sleeps behind a bay counts for nothing
            AirframeData sleeps = data(new End(40, TIP), new End(16, TIP), closed);
            same(sky, "ends that sleep", List.of(), skin, c, set(sky, c, row.with(Map.of(0, data(NOSE, NOSE, closed), 6, sleeps, 11, sleeps, 17, data(NOSE, NOSE, closed)))));

            // one frame looks the other way along the row, and one is mirrored
            for (BlockState turned : List.of(frame(Direction.UP, Direction.WEST, false), frame(Direction.UP, Direction.EAST, true), frame(Direction.UP, Direction.WEST, true))) {
                put(sky, c, row.at(0), turned);
                put(sky, c, row.at(11), turned);
                same(sky, "with frames turned " + turned, List.of(), skin, c, set(sky, c, row.with(Map.of(0, data(NOSE, NOSE, closed), 6, data(null, null, closed), 11, data(null, null, closed), 17, data(NOSE, null, closed)))));
            }
        });
    }

    /** Bodies whose rows lie across the flight or stand up, and a hoop by itself. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void bodiesLieAnyWay(GameTestHelper helper) {
        WingForcesGameTests.fly(helper, sky -> {
            Outline low = new Outline(24, 28, 0, 0, -4), half = new Outline(28, 30, 0, 0, -4);
            Map<Integer, AirframeData> two = Map.of(0, new AirframeData(HOOP, true, null, null, Cover.CANVAS, null), 5, new AirframeData(low, true, null, null, Cover.CANVAS, null));
            for (Row row : List.of(new Row(HOME.offset(1, -1, 2), Direction.UP, Direction.SOUTH, 6, two), new Row(HOME.offset(2, -4, 6), Direction.WEST, Direction.UP, 6, two),
                    new Row(HOME.offset(1, -1, 6), Direction.DOWN, Direction.EAST, 6, two))) {
                ServerSubLevel c = craft(sky, row, Map.of());
                same(sky, row.along + " with its top " + row.up, List.of(), List.of(hull(row, -0.5, HOOP, 2.5, half, true, 0), hull(row, 2.5, half, 5.5, low, true, 0)), c, WingForces.dragOf(c));
                sky.drop(c);
            }
            Row lone = new Row(HOME.offset(1, -1, 6), Direction.UP, Direction.EAST, 1, Map.of(0, data(null, null, Cover.CANVAS)));
            ServerSubLevel c = craft(sky, lone, Map.of());
            BodyDrag disc = WingForces.dragOf(c);
            sky.check(disc.area() > 3.6 && disc.area() < 3.7, "a covered hoop is a disc: %.3f m2", disc.area());
            same(sky, "a covered hoop by itself", List.of(), List.of(hull(lone, -Skins.HOOP / 2, HOOP, Skins.HOOP / 2, HOOP, true, 0)), c, disc);
            BodyDrag hoop = set(sky, c, lone.with(Map.of(0, data(null, null, null))));
            sky.check(hoop.area() > 0.1 && hoop.area() < 1, "a bare one is its block: %.3f m2", hoop.area());
        });
    }

    private static BodyDrag.Box part(BlockPos p, double x0, double y0, double z0, double x1, double y1, double z1, boolean free) {
        Vector3D o = WingAssembly.vector(p);
        return new BodyDrag.Box(o.add(new Vector3D(x0, y0, z0)), o.add(new Vector3D(x1, y1, z1)), free);
    }

    /** Blocks drag by their shapes, each change is seen; panels, propellers, wool and sails have no drag here. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void blocksDragByTheirShape(GameTestHelper helper) {
        WingForcesGameTests.fly(helper, sky -> {
            Row none = new Row(HOME, Direction.UP, Direction.EAST, 0, Map.of());
            Map<BlockPos, BlockState> stones = new TreeMap<>();
            box(-4, 5, -1, -1, 6, 6).forEach(p -> stones.put(p, STONE));
            ServerSubLevel c = craft(sky, none, stones);
            List<BodyDrag.Box> beam = new ArrayList<>(stones.keySet().stream().map(p -> part(p, 0, 0, 0, 1, 1, 1, false)).toList());
            // the panels lie on it and close it from above
            box(0, 1, 0, 0, 0, 12).forEach(p -> beam.add(part(p, 0, 7 / 16.0, 0, 1, 9 / 16.0, 1, true)));
            same(sky, "a beam", beam, List.of(), c, WingForces.dragOf(c));

            BlockPos side = HOME.offset(4, -1, 7);
            Map<BlockState, BodyDrag.Box> shapes = Map.of(
                    STONE, part(side, 0, 0, 0, 1, 1, 1, false),
                    Blocks.END_STONE.defaultBlockState(), part(side, 0, 0, 0, 1, 1, 1, false),
                    Blocks.STONE_SLAB.defaultBlockState(), part(side, 0, 0, 0, 1, 0.5, 1, false),
                    Blocks.OAK_FENCE.defaultBlockState(), part(side, 0.375, 0, 0.375, 0.625, 1, 0.625, false),
                    Blocks.WHITE_WOOL.defaultBlockState(), part(side, 0, 0, 0, 1, 1, 1, true),
                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse("aeronautics:white_envelope")).defaultBlockState(), part(side, 0, 0, 0, 1, 1, 1, true));
            shapes.forEach((state, box) -> {
                sky.check(!state.isAir(), "no such block");
                List<BodyDrag.Box> with = new ArrayList<>(beam);
                with.add(box);
                same(sky, state.toString(), with, List.of(), c, put(sky, c, side, state));
            });
            BodyDrag alone = put(sky, c, side, Blocks.AIR.defaultBlockState());
            same(sky, "the beam again", beam, List.of(), c, alone);
            for (BlockState state : List.of(AllBlocks.SAIL.getDefaultState().setValue(BlockStateProperties.FACING, Direction.WEST), AllBlocks.DYED_SAILS.get(DyeColor.RED).getDefaultState().setValue(BlockStateProperties.FACING, Direction.WEST),
                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse("aeronautics:wooden_propeller")).defaultBlockState(), panel(Direction.EAST))) {
                BodyDrag with = put(sky, c, side, state);
                sky.check(with.area() <= alone.area() + 1e-9 && with.area() > alone.area() - 0.02, "%s: %.4f m2, %.4f without", state, with.area(), alone.area());
            }
            put(sky, c, side, Blocks.AIR.defaultBlockState());

            // one of the same weight and middle in place of another: only the inertia tells, by its last digits
            for (int x = -4; x <= 5; x += 3) {
                BlockPos at = HOME.offset(x, -1, 7);
                for (int k = 0; k < 4; k++) {
                    List<BodyDrag.Box> with = new ArrayList<>(beam);
                    with.add(k % 2 == 0 ? part(at, 0.375, 0, 0.375, 0.625, 1, 0.625, false) : part(at, 0, 0, 0, 1, 1, 1, true));
                    same(sky, "a fence and wool in turn, " + k, with, List.of(), c, put(sky, c, at, (k % 2 == 0 ? Blocks.OAK_FENCE : Blocks.WHITE_WOOL).defaultBlockState()));
                }
                put(sky, c, at, Blocks.AIR.defaultBlockState());
            }

            // a stone out of the middle of the beam, which wool under it keeps in one piece, and back
            BlockPos middle = HOME.offset(-2, -1, 6);
            for (int k = -1; k <= 1; k++) {
                BlockPos under = middle.offset(k, -1, 0);
                put(sky, c, under, Blocks.WHITE_WOOL.defaultBlockState());
                beam.add(part(under, 0, 0, 0, 1, 1, 1, true));
            }
            List<BodyDrag.Box> gap = new ArrayList<>(beam);
            gap.removeIf(b -> !b.free() && b.min().equals(WingAssembly.vector(middle)));
            same(sky, "with a gap", gap, List.of(), c, put(sky, c, middle, Blocks.AIR.defaultBlockState()));

            // a block of another weight and the same shape is no new body
            BodyDrag filled = put(sky, c, middle, STONE);
            same(sky, "filled again", beam, List.of(), c, filled);
            double heavy = c.getSelfMassTracker().getMass();
            sky.check(put(sky, c, middle, Blocks.OAK_PLANKS.defaultBlockState()) == filled, "worked out anew for another weight");
            sky.check(c.getSelfMassTracker().getMass() < heavy, "planks weigh as much as stone");
            // one that changes all the time is looked at every second only
            sky.level.setBlock(aboard(sky, c, middle), STONE, 2 | Block.UPDATE_KNOWN_SHAPE);
            sky.container.tick();
            sky.check((int) WingForcesGameTests.inside(c, "wait") > 30, "the next look is due in %s steps", WingForcesGameTests.inside(c, "wait"));

            // its flight turned by a sheet, the same blocks lie across the wind
            sky.ready(c);
            sky.turn(c, sky.hang(c, 1), 1, sky.wake(c).getClockWise());
            BodyDrag across = WingForces.dragOf(sky.ready(c));
            same(sky, "flown sideways", beam, List.of(), c, across);
            sky.check(across.area() > 3 * filled.area(), "sideways %.2f m2, along %.2f", across.area(), filled.area());
        });
    }

    /** A console of thin plates drags by each of them, also by one that is put on in flight: the block weighs no more for it. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void platesDragOneByOne(GameTestHelper helper) {
        WingForcesGameTests.fly(helper, sky -> {
            BlockPos beside = HOME.offset(4, -1, 7);
            Map<BlockPos, BlockState> stones = new TreeMap<>();
            box(-4, 5, -1, -1, 6, 6).forEach(p -> stones.put(p, STONE));
            ServerSubLevel c = craft(sky, new Row(HOME, Direction.UP, Direction.EAST, 0, Map.of()), stones);
            List<BodyDrag.Box> all = new ArrayList<>(stones.keySet().stream().map(p -> part(p, 0, 0, 0, 1, 1, 1, false)).toList());
            box(0, 1, 0, 0, 0, 12).forEach(p -> all.add(part(p, 0, 7 / 16.0, 0, 1, 9 / 16.0, 1, true)));
            same(sky, "a plate on the floor", with(all, beside, FLAT), List.of(), c, put(sky, c, beside, PlateGameTests.state(Direction.DOWN, Direction.WEST)));
            PlateBlockEntity plates = (PlateBlockEntity) sky.level.getBlockEntity(aboard(sky, c, beside));
            double area = WingForces.dragOf(c).area(), heavy = c.getSelfMassTracker().getMass();
            VoxelShape across = Shapes.box(0, 0, 0, 0.125, 1, 1), along = Shapes.box(0, 0, 0.875, 1, 1, 1);
            plates.addPiece(PlateGameTests.state(Direction.WEST, Direction.WEST));
            same(sky, "one more, across the wind", with(all, beside, FLAT, across), List.of(), c, WingForces.dragOf(sky.ready(c)));
            sky.check(WingForces.dragOf(c).area() > area + 0.5 && c.getSelfMassTracker().getMass() == heavy, "with a plate across the wind %.2f m2, without %.2f", WingForces.dragOf(c).area(), area);
            plates.addPiece(PlateGameTests.state(Direction.SOUTH, Direction.WEST));
            same(sky, "one more, along it", with(all, beside, FLAT, across, along), List.of(), c, WingForces.dragOf(sky.ready(c)));
            PanelBlock.takePiece(sky.level, plates.getBlockPos(), plates.piece(2));
            same(sky, "the one across taken off", with(all, beside, FLAT, along), List.of(), c, WingForces.dragOf(sky.ready(c)));
        });
    }

    private static final VoxelShape FLAT = Shapes.box(0, 0, 0, 1, 0.125, 1);

    private static List<BodyDrag.Box> with(List<BodyDrag.Box> all, BlockPos at, VoxelShape... plates) {
        List<BodyDrag.Box> out = new ArrayList<>(all);
        Arrays.stream(plates).reduce(Shapes.empty(), Shapes::or).toAabbs().forEach(b -> out.add(part(at, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, false)));
        return out;
    }

    /** It flies on with its body as its sheet says: covered better than bare, and a leg that hangs down turns its nose down. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 600)
    public static void coversPayInTheAir(GameTestHelper helper) {
        WingForcesGameTests.fly(helper, sky -> {
            Map<Integer, AirframeData> covered = four(NOSE, NOSE, Cover.CANVAS), bare = four(NOSE, NOSE, (Cover) null);
            Glide.Point[] got = new Glide.Point[3];
            double[] heavy = new double[3];
            for (int k = 0; k < 3; k++) {
                List<BlockPos> flat = box(0, 1, 0, 0, 0, 12), fin = box(9, 9, 1, 2, 6, 6), stones = box(-8, 9, -1, -1, 6, 6);
                flat.addAll(box(9, 9, 0, 0, 4, 8));
                if (k == 2) {
                    stones.addAll(box(-1, 0, -4, -2, 6, 6));
                }
                Map<BlockPos, BlockState> all = new java.util.LinkedHashMap<>();
                flat.forEach(p -> all.put(p, panel(Direction.UP)));
                fin.forEach(p -> all.put(p, panel(Direction.SOUTH)));
                stones.forEach(p -> all.put(p, STONE));
                Row row = FUSELAGE.with(k == 1 ? bare : covered);
                row.frames.keySet().forEach(f -> all.put(row.at(f), row.state(f)));
                ServerSubLevel c = sky.shaped(craft(sky, new Row(row.first, row.up, row.along, 0, Map.of()), all));
                set(sky, c, row);
                heavy[k] = c.getMassTracker().getMass();
                got[k] = sky.glides(c);
                CreateAerospace.LOGGER.info("[body drag] {}: {} kpg, {}, {}", new String[] {"covered", "bare", "with a leg"}[k], heavy[k], WingForces.dragOf(c), got[k]);
                sky.drop(c);
            }
            sky.check(Math.abs(heavy[0] - heavy[1]) < 2 && got[1].ratio() < 0.75 * got[0].ratio(), "covered %.2f to 1, bare %.2f", got[0].ratio(), got[1].ratio());
            sky.check(got[2].alpha() < got[0].alpha() - 0.002, "with a leg it trims at %.4f, without at %.4f", got[2].alpha(), got[0].alpha());
        });
    }

    /** A breeze on a large hull is no more to a plane that stands on its wheels than one on its wing: they have no hold of their own. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aBreezeOnTheBodyDoesntRollAPlaneAway(GameTestHelper helper) {
        WingForcesGameTests.fly(helper, sky -> {
            sky.floor(true);
            Row row = FUSELAGE.with(Map.of(9, new AirframeData(new Outline(112, 112, 0, 0, -4), true, null, null, Cover.CANVAS, null)));
            ServerSubLevel c = craft(sky, row, Map.of());
            sky.check(WingForces.dragOf(c).area() > 40, "a disc of 49 m2 has %.1f", WingForces.dragOf(c).area());
            WingForcesGameTests.wheels(sky, c, sky.panels(c).getFirst().rel());
            for (int i = 0; i < 300; i++) {
                sky.container.tick();
            }
            WingForcesGameTests.blow(sky, p -> new Vector3d(4, 0, 0));
            Vector3d at = new Vector3d(c.logicalPose().position());
            for (int i = 0; i < 300; i++) {
                sky.container.tick();
            }
            double rolled = c.logicalPose().position().distance(at);
            sky.check(rolled < 0.1, "a breeze rolls it %.2f blocks in 15 s", rolled);
        });
    }

    /** The sheet asks for it: its area and its place come over the wire, on a craft and on the ground. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void theSheetIsToldTheDrag(GameTestHelper helper) {
        WingForcesGameTests.fly(helper, sky -> {
            Map<BlockPos, BlockState> stones = new TreeMap<>();
            box(-4, 5, -1, -1, 6, 6).forEach(p -> stones.put(p, STONE));
            stones.put(HOME.offset(-4, -2, 6), STONE);
            ServerSubLevel c = craft(sky, new Row(HOME, Direction.UP, Direction.EAST, 0, Map.of()), stones);
            WingDiagramEntity sheet = sky.hang(c, 0);
            FakePlayer player = FakePlayerFactory.get(sky.level, new GameProfile(UUID.randomUUID(), "reader"));
            player.setPos(c.logicalPose().transformPosition(Vec3.atCenterOf(sheet.getPos())));
            CraftInfo info = WingDiagramNetwork.handleCraftRequest(player, new WingDiagramNetwork.CraftRequest(sheet.getId()));
            BodyDrag drag = WingForces.dragOf(c);
            sky.check(info != null && drag.area() > 1.9 && info.body().area() == drag.area(), "told %s, it has %s", info, drag);
            Vec3 at = new Vec3(info.body().at().getX(), info.body().at().getY(), info.body().at().getZ());
            sky.check(new AABB(aboard(sky, c, HOME.offset(-4, -2, 6))).minmax(new AABB(aboard(sky, c, HOME.offset(5, -1, 6)))).contains(at), "it is said to act at %s", at);
            ByteBuf wire = Unpooled.buffer();
            CraftInfo.STREAM_CODEC.encode(wire, info);
            sky.check(CraftInfo.STREAM_CODEC.decode(wire).equals(info) && !wire.isReadable(), "it doesn't come through the wire");
            // what the sheet makes of it: the wing alone glides as well as without a body
            WingAssembly.Geometry g = WingAssembly.build(sky.snapshot(c), sky.wake(c), null, true);
            WingAssembly.Air air = new WingAssembly.Air(0.2, 11, 0.09);
            WingAssembly.Flight with = WingAssembly.fly(g, 40, g.referenceCentre(), drag, air), without = WingAssembly.fly(g, 40, g.referenceCentre(), BodyDrag.NONE, air);
            sky.check(with.damped().bestGlide().ratio() < 0.9 * without.damped().bestGlide().ratio(), "best glide %.2f, %.2f without the body", with.damped().bestGlide().ratio(), without.damped().bestGlide().ratio());
            sky.check(with.clean().equals(without.clean()), "the wing alone glides %.2f, %.2f without the body", with.clean().bestGlide().ratio(), without.clean().bestGlide().ratio());
        });
    }
}
