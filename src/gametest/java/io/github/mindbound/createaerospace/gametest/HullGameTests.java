package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.ContraptionWorld;
import com.simibubi.create.content.contraptions.bearing.BearingContraption;
import com.simibubi.create.content.schematics.packet.SchematicPlacePacket;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeData.End;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Cover.Panel;
import io.github.mindbound.createaerospace.airframe.Cover.Place;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.airframe.Skins;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cell.Pieces;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.SPACER;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.at;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** A hull: the cells a body's skin is laid into, what is in them, and that they close it. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HullGameTests {

    private HullGameTests() {}

    private static final Cover CANVAS = Cover.CANVAS;
    /** So long after the last change by hand a body is laid. */
    private static final int LAID = 2 * LOOKED;

    /** Canvas but for these. */
    static Cover with(Map<Place, Panel> panels) {
        Cover.Skin skin = new Cover.Skin(Stream.of(Place.values()).map(p -> panels.getOrDefault(p, Panel.CANVAS)).toList());
        return new Cover(skin, skin);
    }

    // ---- bodies ------------------------------------------------------------------------------------------------------

    /** A body to be built: its row's length and what its frames have, by their place in it. */
    record Body(String name, int length, Map<Integer, AirframeData> frames) {
        List<AirframeBlockEntity> build(ServerLevel level, BlockPos first, Direction up, Direction along, boolean mirrored) {
            for (int k = 0; k < length; k++) {
                level.setBlock(first.relative(along, k), frames.containsKey(k) ? frame(up, k % 3 == 1 ? along.getOpposite() : along, mirrored != (k % 2 == 1)) : SPACER, 3);
            }
            List<AirframeBlockEntity> all = frames.keySet().stream().sorted().map(k -> at(level, first.relative(along, k))).toList();
            for (int k = 0; k < all.size(); k++) {
                AirframeBlockEntity f = all.get(k);
                boolean turned = AeroPanelFrame.axes(f.getBlockState()).v() != along;
                AirframeData d = frames.get(first.distManhattan(f.getBlockPos()));
                f.setData(turned ? new AirframeData(d.hoop(), d.set(), d.end(false), d.end(true), d.cover(), d.place() == null ? null : -d.place()) : d);
                f.setWalled(true);
            }
            return all;
        }

        List<AirframeBlockEntity> build(ServerLevel level, BlockPos first) {
            return build(level, first, Direction.UP, Direction.EAST, false);
        }
    }

    static AirframeData data(Outline hoop, End one, End other) {
        return data(hoop, one, other, null);
    }

    static AirframeData data(Outline hoop, End one, End other, Integer place) {
        return new AirframeData(hoop, true, one, other, CANVAS, place);
    }

    static Outline round(double wide) {
        int d = (int) Math.round(wide * 16);
        return new Outline(d, d, d / 2, d / 2, 8 - d / 2);
    }

    private static final Outline CABIN = new Outline(56, 56, 14, 10, -4);
    static final List<Body> BODIES = List.of(
            new Body("a cabin", 9, Map.of(0, data(CABIN, null, null), 4, data(CABIN, null, null), 8, data(CABIN, null, null))),
            new Body("a light plane", 8, Map.of(0, data(new Outline(20, 22, 4, 4, -2), null, new End(10, new Outline(12, 12, 3, 3, 3))), 2, data(new Outline(30, 44, 8, 6, -4), null, null),
                    5, data(new Outline(28, 44, 9, 6, -4), null, null), 7, data(new Outline(16, 18, 4, 4, 0), new End(30, new Outline(6, 8, 1, 1, 6)), null))),
            new Body("a round nose", 7, Map.of(0, data(round(4), null, new End(16, round(1))), 1, data(round(5.06), null, null), 3, data(round(5.8), null, null), 6, data(round(6), null, null))),
            new Body("a boom", 8, Map.of(0, data(round(5), null, null), 4, data(round(3.4), null, null), 7, data(round(1.2), null, null))),
            new Body("a thin tube", 5, Map.of(0, data(round(1.5), null, null), 4, data(round(1.2), new End(20, round(0.25)), null))),
            new Body("a fighter", 10, Map.of(0, data(new Outline(30, 34, 8, 6, -8), null, new End(44, round(0.75)), 10), 4, data(new Outline(40, 60, 12, 6, -8), null, null, -24),
                    5, data(new Outline(38, 40, 8, 6, -6), null, null, 4), 9, data(new Outline(26, 28, 6, 6, 0), new End(40, new Outline(6, 14, 2, 2, 8)), null, -8))), // each hoop pulled along the row
            new Body("a cabin the row sticks out of", 9, Map.of(0, data(CABIN, null, null, 16), 8, data(CABIN, null, null, -24))),
            new Body("a pod with one cone", 1, Map.of(0, data(new Outline(24, 24, 6, 6, -4), new End(20, new Outline(12, 12, 3, 3, 2)), null))),
            new Body("two hoops side by side", 2, Map.of(0, data(new Outline(40, 40, 6, 6, -8), null, null, -4), 1, data(new Outline(40, 40, 6, 6, -8), null, null, 4))),
            new Body("a lone hoop", 1, Map.of(0, data(new Outline(40, 40, 6, 6, -4), new End(24, new Outline(30, 30, 6, 6, 0)), new End(14, new Outline(20, 22, 4, 4, 0))))));

    private static final int REACH = 5; // so far a body reaches from its row

    private static Iterable<BlockPos> near(BlockPos first, int length, Direction along) {
        AABB box = AABB.encapsulatingFullBlocks(first, first.relative(along, length - 1)).inflate(REACH);
        return BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX - 1, box.maxY - 1, box.maxZ - 1));
    }

    static Map<BlockPos, CellBlockEntity> cells(ServerLevel level, BlockPos first, int length, Direction along) {
        Map<BlockPos, CellBlockEntity> out = new HashMap<>();
        for (BlockPos p : near(first, length, along)) {
            if (level.getBlockEntity(p) instanceof CellBlockEntity c) {
                out.put(p.immutable(), c);
            }
        }
        return out;
    }

    static void clear(ServerLevel level, BlockPos first, int length, Direction along) {
        near(first, length, along).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
    }

    /** A flat piece in the level: a frame's own, or a cell's. */
    record Flat(Vector3d normal, List<Vector3d> corners, Block material, double area) {
        static Flat of(Sheet s, Vector3d outside, Vec3 origin, Block material) {
            return new Flat(outside, s.polygon().stream().map(p -> s.at(p[0], p[1]).add(origin.x, origin.y, origin.z)).toList(), material, Pieces.middle(s, new Vector3d()));
        }

        /** How far a place is from it. */
        double distance(Vector3d p) {
            double best = Double.MAX_VALUE;
            for (int i = 1; i + 1 < corners.size(); i++) {
                double d = toTriangle(p, corners.getFirst(), corners.get(i), corners.get(i + 1));
                best = d < best ? d : best; // not NaN, of one without any width
            }
            return best;
        }

        static double toTriangle(Vector3d p, Vector3d a, Vector3d b, Vector3d c) {
            Vector3d q = new Vector3d();
            org.joml.Intersectiond.findClosestPointOnTriangle(a, b, c, p, q);
            return q.distance(p);
        }
    }

    /** The closed panels of a frame's skin, as the frame would draw them. */
    private static List<Flat> skin(AirframeBlockEntity f) {
        return skin(Look.of(f), f.getBlockPos());
    }

    static List<Flat> skin(Look look, BlockPos at) {
        Vector3d u = vector(look.axes().u()), up = vector(look.axes().facing()), v = vector(look.axes().v());
        List<Flat> out = new ArrayList<>();
        for (Skins.Piece p : Skins.of(look)) {
            Panel panel = look.data().cover().side(p.one()).at(p.place());
            Vector3d n = new Vector3d(p.sheet().eu()).cross(p.sheet().ev()).mul(Skins.isMirrored(look) ? -1 : 1);
            List<Vector3d> corners = p.sheet().polygon().stream().map(q -> turned(p.sheet().at(q[0], q[1]).sub(0, 0.5, 0), u, up, v).add(vector(Vec3.atCenterOf(at)))).toList();
            double area = Pieces.middle(p.sheet(), new Vector3d());
            if (!panel.open() && area > 1e-6) {
                out.add(new Flat(turned(n, u, up, v), corners, panel.material(), area));
            }
        }
        return out;
    }

    private static Vector3d turned(Vector3d p, Vector3d u, Vector3d up, Vector3d v) {
        return new Vector3d(u).mul(p.x).add(new Vector3d(up).mul(p.y)).add(new Vector3d(v).mul(p.z));
    }

    private static Vector3d vector(Direction d) {
        return new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    private static Vector3d vector(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }

    static List<Flat> flats(CellBlockEntity c, boolean seen) {
        return c.pieces().skins().stream().filter(k -> k.isSkin() && k.seen() == seen && k.kind() != Pieces.Kind.OPEN).map(k -> Flat.of(k.sheet(), k.outside(), Vec3.atLowerCornerOf(c.getBlockPos()), k.material())).toList();
    }

    /** That the cells draw just the skin that the frames have. */
    private static void assertDrawn(GameTestHelper helper, List<AirframeBlockEntity> body, Map<BlockPos, CellBlockEntity> cells, String how) {
        assertDraws(helper, body.stream().flatMap(f -> skin(f).stream()).toList(), cells, how);
    }

    static void assertDraws(GameTestHelper helper, List<Flat> skin, Map<BlockPos, CellBlockEntity> cells, String how) {
        List<Flat> drawn = cells.values().stream().flatMap(c -> flats(c, true).stream()).toList();
        double is = drawn.stream().mapToDouble(Flat::area).sum(), was = skin.stream().mapToDouble(Flat::area).sum();
        assertTrue(helper, Math.abs(is - was) < 1e-3 * was, how + ": the cells draw " + is + " square blocks of " + was);
        for (Flat d : drawn) {
            Vector3d middle = d.corners.stream().reduce(new Vector3d(), (a, b) -> new Vector3d(a).add(b)).div(d.corners.size());
            assertTrue(helper, skin.stream().anyMatch(s -> s.material == d.material && s.normal.dot(d.normal) > 0.9999 && s.distance(middle) < 1e-3 && d.corners.stream().allMatch(p -> s.distance(p) < 1e-3)),
                    how + ": a piece at " + middle + " is of no panel, or faces the wrong way");
        }
    }

    /** That nobody gets in or out: rays from the room meet a cell, near the skin. */
    private static int assertClosed(GameTestHelper helper, List<AirframeBlockEntity> body, Map<BlockPos, CellBlockEntity> cells, BlockPos first, int length, Direction up, Direction along, String how) {
        return assertCloses(helper, body.stream().flatMap(f -> skin(f).stream()).toList(), cells, first, length, up, along, how, 10);
    }

    /** @param most so many of 5000 rays may find a way along an edge */
    static int assertCloses(GameTestHelper helper, List<Flat> skin, Map<BlockPos, CellBlockEntity> cells, BlockPos first, int length, Direction up, Direction along, String how, int most) {
        ServerLevel level = helper.getLevel();
        Random r = new Random(7);
        List<BlockPos> room = new ArrayList<>();
        for (BlockPos p : near(first, length, along)) {
            Vector3d c = vector(Vec3.atCenterOf(p));
            if (level.getBlockState(p).isAir() && skin.stream().allMatch(s -> new Vector3d(c).sub(s.corners.getFirst()).dot(s.normal) < -0.4)) { // the bodies here bulge nowhere inward
                room.add(p.immutable());
            }
        }
        double worst = 0;
        int through = 0;
        for (int n = 0; n < 5000 && !room.isEmpty(); n++) {
            Vec3 from = Vec3.atLowerCornerOf(room.get(r.nextInt(room.size()))).add(0.1 + 0.8 * r.nextDouble(), 0.1 + 0.8 * r.nextDouble(), 0.1 + 0.8 * r.nextDouble());
            Vec3 way = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize();
            ClipContext ray = new ClipContext(from, from.add(way.scale(24)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
            ((ClipContextExtension) ray).sable$setDoNotProject(true); // aboard Sable takes a ray out into the world and back, and loses one in a hundred on the way
            BlockHitResult hit = level.clip(ray);
            if (hit.getType() == HitResult.Type.MISS) {
                if (through++ < 4) {
                    Vector3d f = vector(from), w = vector(way);
                    double t = IntStream.range(0, 24000).mapToDouble(m -> m / 1000.0).filter(m -> skin.stream().anyMatch(s -> new Vector3d(w).mul(m).add(f).sub(s.corners.getFirst()).dot(s.normal) > 0 && s.distance(new Vector3d(w).mul(m).add(f)) < 0.01)).findFirst().orElse(-1);
                    BlockPos out = BlockPos.containing(from.add(way.scale(t)));
                    StringBuilder path = new StringBuilder();
                    BlockPos was = null;
                    for (double m = 0; m < t + 0.5; m += 0.01) {
                        BlockPos q = BlockPos.containing(from.add(way.scale(m)));
                        if (!q.equals(was)) {
                            path.append(' ').append(q.subtract(first).toShortString()).append(level.getBlockEntity(q) instanceof CellBlockEntity c ? "c" + c.pieces().skins().size() + (c.pieces().shape().clip(from, from.add(way.scale(24)), q) == null ? "" : "!") : level.getBlockState(q).isAir() ? "" : "b");
                            was = q;
                        }
                    }
                    CreateAerospace.LOGGER.info("[hull]   out at {} in {}, by{}", t, out.subtract(first).toShortString(), path);
                }
                continue;
            }
            if (!level.getBlockState(hit.getBlockPos()).is(AerospaceRegistry.CELL)) {
                continue; // the row
            }
            Vector3d p = vector(hit.getLocation());
            if (level.getBlockEntity(hit.getBlockPos()) instanceof CellBlockEntity c && c.pieces().skins().stream().anyMatch(k -> k.kind() == Pieces.Kind.FLOOR && Flat.of(k.sheet(), k.outside(), Vec3.atLowerCornerOf(c.getBlockPos()), null).distance(p) < 0.15)) {
                continue; // the floor
            }
            double off = skin.stream().mapToDouble(s -> s.distance(p)).min().orElseThrow();
            if (off > 4) {
                through++; // it met another body
                continue;
            }
            worst = Math.max(worst, off);
            assertTrue(helper, off < 9 / 16.0, how + ": met " + off + " blocks off the skin, at " + p);
        }
        assertTrue(helper, through <= most, how + ": " + through + " of 5000 rays go through");
        CreateAerospace.LOGGER.info("[hull] {}: {} of 5000 rays go through, the worst is {} off", how, through, worst);
        return room.size();
    }

    // ---- laid --------------------------------------------------------------------------------------------------------

    /** A body along every axis, right side up and lying on its side, mirrored and not: its cells draw just its skin, and close it. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHullIsTheSkinAndClosesIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var steps = helper.startSequence();
        for (Direction along : List.of(Direction.EAST, Direction.NORTH, Direction.UP)) {
            for (boolean mirrored : new boolean[] {false, true}) {
                Direction up = along == Direction.UP ? Direction.WEST : mirrored ? Direction.UP : along == Direction.EAST ? Direction.UP : Direction.EAST;
                List<List<AirframeBlockEntity>> built = new ArrayList<>();
                BlockPos[] on = new BlockPos[BODIES.size()];
                steps.thenExecute(() -> {
                    for (int k = 0; k < BODIES.size(); k++) {
                        on[k] = helper.absolutePos(new BlockPos(12, 30 + 24 * k, 12)).relative(along, -4);
                        built.add(BODIES.get(k).build(level, on[k], up, along, mirrored));
                    }
                }).thenIdle(LAID).thenExecute(() -> {
                    for (int k = 0; k < BODIES.size(); k++) {
                        Body b = BODIES.get(k);
                        String how = b.name + " to the " + along + (mirrored ? ", mirrored" : "");
                        Map<BlockPos, CellBlockEntity> cells = cells(level, on[k], b.length, along);
                        assertTrue(helper, !cells.isEmpty(), how + ": no cells");
                        assertDrawn(helper, built.get(k), cells, how);
                        int room = assertClosed(helper, built.get(k), cells, on[k], b.length, up, along, how);
                        CreateAerospace.LOGGER.info("[hull] {}: {} cells, room {}, most pieces {}, unseen {}, boxes {}", how, cells.size(), room, cells.values().stream().mapToInt(c -> c.pieces().skins().size()).max().orElse(0),
                                cells.values().stream().mapToLong(c -> c.pieces().skins().stream().filter(s -> !s.seen()).count()).sum() + " in " + cells.values().stream().filter(c -> c.pieces().skins().stream().noneMatch(Pieces.Skin::seen)).count() + " cells that draw nothing", cells.values().stream().mapToInt(c -> c.pieces().shape().toAabbs().size()).sum());
                        clear(level, on[k], b.length, along);
                    }
                }).thenIdle(2);
            }
        }
        steps.thenSucceed();
    }

    /** What stands in the way stays and the skin there is drawn by a cell beside it; an opened panel has no cell; paint, a pull and a frame taken out change what they change, and with the walls off nothing is left. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHullFollowsItsFrames(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 40, 12));
        Body cabin = BODIES.getFirst();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockPos wing = on.offset(4, 1, 2), grass = on.offset(5, 1, -2);
        level.setBlock(wing, stone, 3);
        level.setBlock(grass, Blocks.WATER.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
        List<AirframeBlockEntity> body = new ArrayList<>(cabin.build(level, on));
        Set<BlockPos> before = new HashSet<>();
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Map<BlockPos, CellBlockEntity> cells = cells(level, on, 9, Direction.EAST);
            assertDrawn(helper, body, cells, "a block in the way");
            assertTrue(helper, level.getBlockState(wing).is(Blocks.STONE) && cells.containsKey(grass), "the wing is overwritten, or water kept a cell away");
            new Clicker(level, on.north(6)).gameMode.destroyBlock(wing);
            AirframeBlockEntity middle = body.get(1);
            middle.setData(middle.getData().withCover(with(Map.of(Place.TOP, new Panel(null, true), Place.LEFT, new Panel(Blocks.GLASS, false)))));
            before.addAll(cells.keySet());
        }).thenIdle(LAID).thenExecute(() -> {
            Map<BlockPos, CellBlockEntity> cells = cells(level, on, 9, Direction.EAST);
            assertDrawn(helper, body, cells, "opened and painted");
            assertTrue(helper, cells.containsKey(wing) && level.getBlockState(on.offset(4, 3, 0)).getValue(CellBlock.DEPTH) == 0 && level.getBlockState(on.offset(4, 3, 0)).getCollisionShape(level, on.offset(4, 3, 0)).isEmpty() && cells.containsKey(on.offset(0, 3, 0)), "opened: the wing's place " + cells.containsKey(wing) + ", over the hole " + level.getBlockState(on.offset(4, 3, 0)));
            assertTrue(helper, cells.values().stream().anyMatch(c -> c.pieces().skins().stream().anyMatch(k -> k.material() == Blocks.GLASS)), "no glass");
            body.get(1).setData(data(new Outline(88, 72, 14, 10, -20), null, null));
        }).thenIdle(LAID).thenExecute(() -> {
            assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "pulled");
            assertClosed(helper, body, cells(level, on, 9, Direction.EAST), on, 9, Direction.UP, Direction.EAST, "pulled");
            level.setBlock(on.east(8), SPACER, 3); // the end frame
            body.removeLast();
        }).thenIdle(LAID).thenExecute(() -> {
            assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "a frame taken out");
            body.getFirst().setData(body.getFirst().getData().withCover(null));
        }).thenIdle(LAID).thenExecute(() -> {
            Map<BlockPos, CellBlockEntity> cells = cells(level, on, 9, Direction.EAST);
            assertTrue(helper, !cells.isEmpty() && cells.keySet().stream().allMatch(p -> p.getX() >= on.getX() + 1), "a cover taken off leaves " + cells.keySet());
            body.forEach(f -> f.setWalled(false));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, cells(level, on, 9, Direction.EAST).isEmpty(), "with the walls off cells are left: " + cells(level, on, 9, Direction.EAST).keySet());
            assertTrue(helper, level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(12)).isEmpty(), "something dropped");
        }).thenSucceed();
    }

    /** No skin is lost where cells are few: a body on the ground, one under a deep wing, and one so flat that its room is the row alone. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void noSkinIsLost(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(6, 200, 12)), under = ground.above(12), flat = ground.above(24);
        BlockPos.betweenClosed(ground.offset(-5, -2, -6), ground.offset(13, -1, 6)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), 2));
        BlockPos.betweenClosed(under.offset(2, 3, -5), under.offset(6, 3, 5)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), 2));
        Outline wide = new Outline(112, 24, 6, 6, -10);
        Body wing = new Body("a flat body", 9, Map.of(0, data(wide, null, null), 4, data(wide, null, null), 8, data(wide, null, null)));
        Map<BlockPos, List<AirframeBlockEntity>> built = Map.of(ground, BODIES.getFirst().build(level, ground), under, BODIES.getFirst().build(level, under), flat, wing.build(level, flat));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> built.forEach((on, body) -> {
            assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "at " + (on.getY() - ground.getY()));
            BlockPos.betweenClosed(on.offset(-6, -2, -6), on.offset(14, 5, 6)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
        })).thenSucceed();
    }

    /** Two bodies whose hulls go through the same cells: each draws its own skin there, and takes only that away. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void twoBodiesShareCells(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos a = helper.absolutePos(new BlockPos(6, 60, 10)), b = a.south(2);
        Body tube = new Body("a tube", 5, Map.of(0, data(round(3), null, null), 4, data(round(3), null, null)));
        List<AirframeBlockEntity> one = tube.build(level, a), other = tube.build(level, b), both = new ArrayList<>(one);
        both.addAll(other);
        Set<BlockPos> alone = new HashSet<>();
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Map<BlockPos, CellBlockEntity> cells = cells(level, a, 5, Direction.EAST);
            assertTrue(helper, cells.values().stream().anyMatch(c -> c.pieces().skins().stream().map(k -> c.getBlockPos().offset(k.owner()).getZ()).distinct().count() == 2), "no cell is shared");
            assertDrawn(helper, both, cells, "two");
            other.forEach(f -> new Clicker(level, a.north(6)).gameMode.destroyBlock(f.getBlockPos()));
        }).thenIdle(LAID).thenExecute(() -> {
            assertDrawn(helper, one, cells(level, a, 5, Direction.EAST), "one gone");
            assertClosed(helper, one, cells(level, a, 5, Direction.EAST), a, 5, Direction.UP, Direction.EAST, "one gone");
        }).thenSucceed();
    }

    // ---- the block ---------------------------------------------------------------------------------------------------

    /** By its state alone a cell is a slab from its inner side out, never a whole cube; both its sides hold what hangs there; light goes through. Without data it is that slab to everybody. */
    @GameTest(template = "empty")
    public static void aCellIsASlabByItsState(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 40, 0));
        BearingContraption moved = new BearingContraption(false, Direction.UP);
        moved.bounds = new AABB(BlockPos.ZERO);
        ContraptionWorld contraption = new ContraptionWorld(level, moved);
        for (BlockState s : AerospaceRegistry.CELL.get().getStateDefinition().getPossibleStates()) {
            Direction out = s.getValue(AeroPanelBlock.FACING);
            int depth = s.getValue(CellBlock.DEPTH);
            VoxelShape v = s.getCollisionShape(level, BlockPos.ZERO);
            if (depth == 0) {
                assertTrue(helper, v.isEmpty() && s.getBlockSupportShape(level, BlockPos.ZERO).isEmpty(), s + " is there");
                continue;
            }
            if (depth == CellBlock.SKIN_ONLY) {
                assertTrue(helper, v.isEmpty() && s.isSolid() && !s.canBeReplaced() && Block.isFaceFull(s.getBlockSupportShape(level, pos), out), s + " weighs, or lets rain through");
                continue;
            }
            boolean positive = out.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            double from = v.min(out.getAxis()), to = v.max(out.getAxis()), thick = to - from;
            assertTrue(helper, Math.abs(thick - Math.min(depth / 8.0, 0.995)) < 1e-6 && (positive ? from == 0 : to == 1) && !Block.isShapeFullBlock(v), s + " is " + v);
            assertTrue(helper, Block.isFaceFull(s.getBlockSupportShape(level, pos), out) && Block.isFaceFull(s.getBlockSupportShape(level, pos), out.getOpposite()), s + " holds nothing");
            assertTrue(helper, s.isSolid() && !s.canOcclude() && !s.canBeReplaced() && s.propagatesSkylightDown(level, pos) && s.getLightBlock(level, pos) == 0, s + " is dark, or air");
            level.setBlock(pos, s, 2);
            assertTrue(helper, Shapes.joinUnoptimized(s.getCollisionShape(level, pos), v, net.minecraft.world.phys.shapes.BooleanOp.NOT_SAME).isEmpty(), s + " without data is " + s.getCollisionShape(level, pos));
            assertTrue(helper, Shapes.joinUnoptimized(s.getCollisionShape(contraption, pos), v, net.minecraft.world.phys.shapes.BooleanOp.NOT_SAME).isEmpty(), s + " on a contraption");
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        helper.succeed();
    }

    private static CompoundTag tag(CellBlockEntity c) {
        return c.saveWithoutMetadata(c.getLevel().registryAccess()).getCompound("Cell");
    }

    static CellBlockEntity load(CellBlockEntity c, CompoundTag cell) {
        CompoundTag t = c.saveWithFullMetadata(c.getLevel().registryAccess());
        t.put("Cell", cell);
        CellBlockEntity out = new CellBlockEntity(c.getBlockPos(), c.getBlockState());
        out.loadWithComponents(t, c.getLevel().registryAccess());
        out.setLevel(c.getLevel());
        return out;
    }

    /** Pieces come back from their save; what is broken, or a newer Aerospace's, is written back as it was, and nothing is thrown whatever a tag holds. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void cellsAreSaved(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 80, 12));
        BODIES.get(1).build(level, on);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Random r = new Random(5);
            int kept = 0, read = 0;
            for (CellBlockEntity c : cells(level, on, 8, Direction.EAST).values()) {
                CompoundTag was = tag(c);
                CellBlockEntity back = load(c, was);
                assertTrue(helper, back.holds(c.pieces().skins()) && tag(back).equals(was), "a cell comes back as " + back.pieces().skins() + ", not " + c.pieces().skins());
                CompoundTag newer = was.copy();
                newer.putInt("Version", 2);
                assertTrue(helper, load(c, newer).isKept() && load(c, newer).pieces() == null && tag(load(c, newer)).equals(newer), "a newer one isn't kept");
                for (int n = 0; n < 40; n++) {
                    CompoundTag odd = was.copy();
                    int[] skins = odd.getIntArray("Skins").clone(), owners = odd.getIntArray("Owners").clone(), turn = odd.getIntArray("Turn").clone();
                    switch (n % 5) {
                        case 0 -> skins[r.nextInt(skins.length)] = r.nextInt();
                        case 1 -> skins[r.nextInt(skins.length)] = Float.floatToRawIntBits(r.nextBoolean() ? Float.NaN : 1e30f);
                        case 2 -> skins = java.util.Arrays.copyOf(skins, r.nextInt(skins.length));
                        case 3 -> turn[r.nextInt(3)] = r.nextInt(9) - 2;
                        default -> owners = java.util.Arrays.copyOf(owners, r.nextInt(owners.length));
                    }
                    odd.putIntArray("Skins", skins);
                    odd.putIntArray("Owners", owners);
                    odd.putIntArray("Turn", turn);
                    CellBlockEntity o = load(c, odd);
                    assertTrue(helper, o.pieces() != null || o.isKept() && tag(o).equals(odd), "a broken one is lost");
                    if (o.pieces() != null) {
                        o.pieces().shape();
                        read++;
                    } else {
                        kept++;
                    }
                }
            }
            assertTrue(helper, kept > read, "of the broken ones " + kept + " were kept, " + read + " read");
        }).thenSucceed();
    }

    /** What a cell is to those who ask about it: to Sable, which has no place for it, to hands with a tool for the row or with a block, to a lever on it, pistons, schematics and a pick; one without a body can be broken away. */
    @GameTest(template = FIELD, timeoutTicks = 100)
    public static void aCellAnswersForItself(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 222, 12)), wall = on.offset(2, 1, 2), alone = on.offset(2, 10, 0);
        BODIES.getFirst().build(level, on);
        BlockState floor = AerospaceRegistry.CELL.get().defaultBlockState().setValue(CellBlock.DEPTH, 3);
        List.of(alone, alone.above(), alone.east()).forEach(p -> level.setBlock(p, floor, 2));
        Vec3 over = new Vec3(0.1, 1, 0);
        assertTrue(helper, CellBlock.side(level, alone, Direction.WEST, over) == Direction.WEST && CellBlock.side(level, alone.east(), Direction.WEST, over) == Direction.UP
                && CellBlock.side(level, alone.above(), Direction.WEST, over.reverse()) == Direction.WEST, "a click at the side of a step goes to the wrong side");
        Clicker player = new Clicker(level, on.offset(2, 10, 3));
        player.gameMode.destroyBlock(alone.east());
        assertTrue(helper, level.isEmptyBlock(alone.east()), "a cell without a body can't be broken");
        BlockState edge = floor.setValue(CellBlock.DEPTH, CellBlock.SKIN_ONLY).setValue(AeroPanelBlock.FACING, Direction.EAST);
        for (Direction d : Direction.values()) {
            assertTrue(helper, edge.isFaceSturdy(level, alone, d) == (d.getAxis() == Direction.Axis.X || d == Direction.UP), "at an edge of the hull things hang on its side " + d + ", far from the skin, or a door has no hold there");
        }
        assertTrue(helper, floor.getPistonPushReaction() == PushReaction.BLOCK, "a piston takes a wall away");
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            BlockState is = level.getBlockState(wall);
            CellBlockEntity c = (CellBlockEntity) level.getBlockEntity(wall);
            boolean[] asked = {false};
            BlockGetter origin = new BlockGetter() {
                @Override
                public BlockEntity getBlockEntity(BlockPos pos) {
                    asked[0] = true;
                    return null;
                }

                @Override
                public BlockState getBlockState(BlockPos pos) {
                    return is;
                }

                @Override
                public FluidState getFluidState(BlockPos pos) {
                    return is.getFluidState();
                }

                @Override
                public int getHeight() {
                    return level.getHeight();
                }

                @Override
                public int getMinBuildHeight() {
                    return level.getMinBuildHeight();
                }
            };
            assertTrue(helper, is.getCollisionShape(origin, BlockPos.ZERO).equals(CellBlock.slab(is)) && !asked[0], "asked about its state alone it looks into the chunk at the world's origin");
            for (ItemStack hand : List.of(AllItems.WRENCH.asStack(), AerospaceRegistry.RIGGING_TOOL.toStack(), new ItemStack(COVER), AerospaceRegistry.AIRFRAME.toStack(), AerospaceRegistry.AIRFRAME_SPACER.toStack(), new ItemStack(Items.STONE), ItemStack.EMPTY)) {
                player.setItemInHand(InteractionHand.MAIN_HAND, hand);
                assertTrue(helper, is.getShape(level, wall, CollisionContext.of(player)).isEmpty() == !(hand.isEmpty() || hand.is(Items.STONE)), "with " + hand + " in hand the crosshair " + (hand.is(Items.STONE) ? "goes through" : "stops at") + " the skin");
            }
            assertTrue(helper, is.getBlock().getCloneItemStack(level, wall, is).is(COVER), "picked it is no cover");
            assertTrue(helper, ItemRequirement.of(is, c).isEmpty() && !ItemRequirement.of(is, c).isInvalid(), "a schematic asks for it, or leaves it out");
            CellBlockEntity print = load(c, tag(c));
            c.setCut(true);
            print.accept(c);
            c.setCut(false);
            assertTrue(helper, print.isCut(), "printed over another a hole is closed");
            CompoundTag newer = tag(c), all = new CompoundTag();
            newer.putInt("Version", 2);
            all.put("Cell", newer);
            c.loadWithComponents(all, level.registryAccess());
            Hull.layAnew(level, on);
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, ((CellBlockEntity) level.getBlockEntity(wall)).isKept(), "a newer Aerospace's cell is overwritten")).thenSucceed();
    }

    // ---- copied and moved --------------------------------------------------------------------------------------------

    /** The seen and unseen pieces of cells, from a place on. */
    static List<Flat> all(Map<BlockPos, CellBlockEntity> cells) {
        return cells.values().stream().flatMap(c -> Stream.concat(flats(c, true).stream(), flats(c, false).stream())).toList();
    }

    static void assertSame(GameTestHelper helper, List<Flat> was, List<Flat> is, java.util.function.Function<Vec3, Vec3> moved, String how) {
        assertTrue(helper, was.size() == is.size(), how + ": " + is.size() + " pieces, not " + was.size());
        Map<Vec3i, List<Flat>> by = new HashMap<>();
        is.forEach(f -> f.corners.stream().map(c -> BlockPos.containing(c.x, c.y, c.z)).distinct().forEach(p -> by.computeIfAbsent(p, q -> new ArrayList<>()).add(f)));
        for (Flat f : was) {
            Vec3 at = moved.apply(new Vec3(f.corners.getFirst().x, f.corners.getFirst().y, f.corners.getFirst().z));
            Vector3d a = vector(at), n = vector(moved.apply(new Vec3(f.normal.x, f.normal.y, f.normal.z)).subtract(moved.apply(Vec3.ZERO)));
            assertTrue(helper, BlockPos.betweenClosedStream(BlockPos.containing(at.subtract(0.01, 0.01, 0.01)), BlockPos.containing(at.add(0.01, 0.01, 0.01))).flatMap(p -> by.getOrDefault(p, List.of()).stream())
                    .anyMatch(g -> g.material == f.material && g.corners.stream().anyMatch(c -> c.distance(a) < 1e-4) && g.normal.dot(n) > 0.9999 && Math.abs(g.area - f.area) < 1e-4), how + ": the piece at " + at + " isn't there, or faces another way than " + n);
        }
    }

    /** By vanilla's structures and by Create's schematics, turned and mirrored every way: the pieces lie as in the original, outside is outside, and the frames change nothing in them. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void copiesOfAHullLookLikeIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3i size = new Vec3i(13, 5, 5);
        BlockPos on = helper.absolutePos(new BlockPos(5, 100, 9)), first = on.offset(2, 1, 2);
        BODIES.get(1).build(level, first);
        Clicker player = new Clicker(level, on.above(5));
        player.setGameMode(GameType.CREATIVE);
        List<Runnable> checks = new ArrayList<>();
        int[] n = {0};
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            List<Flat> was = all(cells(level, first, 8, Direction.EAST));
            StructureTemplate template = new StructureTemplate();
            template.fillFromWorld(level, on, size, false, null);
            for (Rotation rotation : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    for (boolean schematic : new boolean[] {false, true}) {
                        BlockPos anchor = helper.absolutePos(new BlockPos(12, 112 + 7 * n[0]++, 12));
                        if (schematic) {
                            new SchematicPlacePacket(SpoolGameTests.export(level, "hull.nbt", on, size, anchor, rotation, mirror)).handle(player);
                        } else {
                            template.placeInWorld(level, anchor, anchor, new StructurePlaceSettings().setRotation(rotation).setMirror(mirror), level.random, 2);
                        }
                        String how = (schematic ? "schematic " : "structure ") + rotation + " " + mirror;
                        Runnable check = () -> {
                            Map<BlockPos, CellBlockEntity> there = new HashMap<>();
                            BlockPos.betweenClosed(anchor.offset(-13, 0, -13), anchor.offset(13, 4, 13)).forEach(q -> {
                                if (level.getBlockEntity(q) instanceof CellBlockEntity c) {
                                    there.put(q.immutable(), c);
                                }
                            });
                            assertSame(helper, was, all(there), v -> StructureTemplate.transform(v.subtract(Vec3.atLowerCornerOf(on)), mirror, rotation, BlockPos.ZERO).add(Vec3.atLowerCornerOf(anchor)), how);
                        };
                        check.run();
                        checks.add(check);
                        checks.add(() -> BlockPos.betweenClosed(anchor.offset(-13, 0, -13), anchor.offset(13, 4, 13)).forEach(q -> level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE)));
                    }
                }
            }
        }).thenIdle(LAID).thenExecute(() -> checks.forEach(Runnable::run)).thenSucceed();
    }

    /** Aboard the hull is as it was; a panel opened in flight sets and takes no block, and closes again; it lands on another heading as it flew; torches on it stay where they hang. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aCraftTakesItsHullAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 260, 12));
        List<AirframeBlockEntity> body = BODIES.getFirst().build(level, on), aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        List<Flat> was = new ArrayList<>();
        int[] count = {0, 0};
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            BlockPos inside = on.offset(5, 2, 0);
            level.setBlock(inside, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.WEST), 3);
            level.setBlock(on.offset(5, 1, 3), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            level.setBlock(inside.offset(0, 0, 0), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(on.offset(6, 1, 1), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH), 3);
            Map<BlockPos, CellBlockEntity> cells = cells(level, on, 9, Direction.EAST);
            assertTrue(helper, cells.containsKey(on.offset(6, 1, 2)) && cells.containsKey(on.offset(5, 1, 2)), "no wall at the torches");
            was.addAll(all(cells));
            count[0] = cells.size();
            List<BlockPos> all = new ArrayList<>();
            BlockPos.betweenClosed(on.offset(-3, -4, -4), on.offset(12, 5, 4)).forEach(q -> {
                if (!level.getBlockState(q).isAir()) {
                    all.add(q.immutable());
                }
            });
            craft[0] = SubLevelAssemblyHelper.assembleBlocks(level, on, all, BoundingBox3i.from(all));
            BoundingBox3ic b = craft[0].getPlot().getBoundingBox();
            BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).forEach(q -> {
                if (at(level, q) instanceof AirframeBlockEntity f) {
                    aboard.add(f);
                }
            });
            up[0] = aboard.stream().map(AirframeBlockEntity::getBlockPos).min(java.util.Comparator.naturalOrder()).orElseThrow();
        }).thenIdle(LAID).thenExecute(() -> {
            assertSame(helper, was, all(cells(level, up[0], 9, Direction.EAST)), v -> v.subtract(Vec3.atLowerCornerOf(on)).add(Vec3.atLowerCornerOf(up[0])), "aboard");
            assertTrue(helper, cells(level, on, 9, Direction.EAST).isEmpty(), "cells stay on the ground");
            AirframeBlockEntity middle = aboard.stream().filter(f -> f.getBlockPos().equals(up[0].east(4))).findFirst().orElseThrow();
            middle.setData(middle.getData().withCover(with(Map.of(Place.TOP, new Panel(null, true)))));
            count[1] = 1;
        }).thenIdle(LAID).thenExecute(() -> {
            Map<BlockPos, CellBlockEntity> cells = cells(level, up[0], 9, Direction.EAST);
            assertTrue(helper, cells.size() == count[0], "a panel opened in flight leaves " + cells.size() + " cells of " + count[0]);
            BlockState hole = level.getBlockState(up[0].offset(4, 3, 0));
            assertTrue(helper, CellBlock.isCell(hole) && hole.getValue(CellBlock.DEPTH) == 0 && hole.getCollisionShape(level, up[0].offset(4, 3, 0)).isEmpty(), "the opened panel is " + hole);
            AirframeBlockEntity middle = aboard.stream().filter(f -> f.getBlockPos().equals(up[0].east(4))).findFirst().orElseThrow();
            middle.setData(middle.getData().withCover(CANVAS));
        }).thenIdle(LAID).thenExecute(() -> {
            assertSame(helper, was, all(cells(level, up[0], 9, Direction.EAST)), v -> v.subtract(Vec3.atLowerCornerOf(on)).add(Vec3.atLowerCornerOf(up[0])), "closed again");
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], on, Rotation.CLOCKWISE_90, false);
        }).thenIdle(LAID).thenExecute(() -> {
            Direction way = Direction.Plane.HORIZONTAL.stream().filter(d -> at(level, on.relative(d, 8)) != null).findFirst().orElse(null);
            assertTrue(helper, way != null && way.getAxis() == Direction.Axis.Z, "landed to the " + way);
            Rotation turn = way == Direction.SOUTH ? Rotation.CLOCKWISE_90 : Rotation.COUNTERCLOCKWISE_90;
            assertSame(helper, was, all(cells(level, on, 9, way)), v -> StructureTemplate.transform(v.subtract(Vec3.atLowerCornerOf(on)), Mirror.NONE, turn, BlockPos.ZERO).add(Vec3.atLowerCornerOf(on)), "landed");
            assertTrue(helper, level.getBlockState(on.offset(new BlockPos(6, 1, 1).rotate(turn))).is(Blocks.WALL_TORCH) && level.getBlockState(on.offset(new BlockPos(5, 1, 3).rotate(turn))).is(Blocks.WALL_TORCH), "a torch is gone");
            assertTrue(helper, level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(20)).isEmpty(), "something dropped");
        }).thenIdle(25).thenSucceed();
    }

    /** Create's contraptions and Simulated's assembler find all of a hull, from whatever block of it they begin with, and no other body's. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void wholeHullsAreTakenAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 330, 12)), beside = on.offset(1, 0, 4);
        BODIES.getFirst().build(level, on);
        new Body("a tube", 5, Map.of(0, data(round(3), null, null), 4, data(round(3), null, null))).build(level, beside);
        for (int x = 0; x < 9; x++) {
            level.setBlock(on.east(x), x % 4 == 0 ? level.getBlockState(on.east(x)) : Blocks.SLIME_BLOCK.defaultBlockState(), 2);
        }
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Set<BlockPos> hull = new HashSet<>();
            cells(level, on, 9, Direction.EAST).forEach((p, c) -> {
                if (c.pieces().skins().stream().anyMatch(k -> p.offset(k.owner()).getZ() == on.getZ())) {
                    hull.add(p);
                }
            });
            for (BlockPos from : List.of(on, on.east(4), hull.stream().max(java.util.Comparator.naturalOrder()).orElseThrow())) {
                try {
                    BearingContraption create = new BearingContraption(false, Direction.UP);
                    create.anchor = from;
                    create.searchMovedStructure(level, from, null);
                    Set<BlockPos> taken = create.getBlocks().keySet().stream().map(p -> p.offset(from)).filter(p -> CellBlock.isCell(level.getBlockState(p))).collect(java.util.stream.Collectors.toSet());
                    taken.add(from.below()); // where its bearing would stand
                    assertTrue(helper, taken.containsAll(hull) && taken.stream().noneMatch(p -> p.getZ() > beside.getZ()), "Create takes " + taken.size() + " cells of " + hull.size() + " from " + from.subtract(on));
                } catch (com.simibubi.create.content.contraptions.AssemblyException e) {
                    helper.fail("Create: " + e.component.getString());
                }
            }
        }).thenSucceed();
    }

    /** A cabin as a player assembles it, with its door open, takes the door's cells along: closed in flight it is solid. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void aDoorOpenAtTakeoffClosesInFlight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 285, 12)), door = new BlockPos(4, 1, 2);
        AirframeBlockEntity middle = BODIES.getFirst().build(level, on).get(1);
        middle.setData(middle.getData().withCover(with(Stream.of(Place.values()).collect(java.util.stream.Collectors.toMap(p -> p, p -> new Panel(null, true))))));
        for (int x : new int[] {1, 2, 3, 5, 6, 7}) {
            level.setBlock(on.east(x), Blocks.SLIME_BLOCK.defaultBlockState(), 2);
        }
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        BlockPos[] up = {null};
        int[] count = {0};
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            count[0] = cells(level, on, 9, Direction.EAST).size();
            assertTrue(helper, level.getBlockState(on.offset(door)).getValue(CellBlock.DEPTH) == 0, "the door is " + level.getBlockState(on.offset(door)));
            try {
                var craft = SimAssemblyHelper.assembleFromSingleBlock(level, on, on, true, true);
                BoundingBox3ic b = craft.subLevel().getPlot().getBoundingBox();
                BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).forEach(q -> {
                    if (at(level, q) instanceof AirframeBlockEntity f) {
                        aboard.add(f);
                    }
                });
            } catch (com.simibubi.create.content.contraptions.AssemblyException e) {
                helper.fail(e.component.getString());
            }
            up[0] = aboard.stream().map(AirframeBlockEntity::getBlockPos).min(java.util.Comparator.naturalOrder()).orElseThrow();
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, cells(level, up[0], 9, Direction.EAST).size() == count[0] && cells(level, on, 9, Direction.EAST).isEmpty(), "of " + count[0] + " cells " + cells(level, up[0], 9, Direction.EAST).size() + " came along");
            AirframeBlockEntity f = aboard.stream().filter(k -> k.getBlockPos().equals(up[0].east(4))).findFirst().orElseThrow();
            f.setData(f.getData().withCover(CANVAS));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, cells(level, up[0], 9, Direction.EAST).values().stream().allMatch(c -> c.getBlockState().getValue(CellBlock.DEPTH) > 0), "a hole is left");
            assertDrawn(helper, aboard, cells(level, up[0], 9, Direction.EAST), "closed in flight");
            assertClosed(helper, aboard, cells(level, up[0], 9, Direction.EAST), up[0], 9, Direction.UP, Direction.EAST, "closed in flight");
        }).thenSucceed();
    }

    /** What hangs on a hull stays there while a hoop is pulled through many shapes and a frame of it is taken out; a wing's panel goes into the skin, which is laid anew round it; and a body without legs lies on a block line. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void workOnABodyKeepsWhatHangsOnIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 345, 12)), torch = on.offset(6, 1, 1), wing = on.offset(2, 1, 2), belly = on.offset(3, -1, 0);
        List<AirframeBlockEntity> body = new ArrayList<>(BODIES.getFirst().build(level, on));
        Outline[] shapes = {new Outline(76, 56, 14, 10, -4), new Outline(40, 40, 4, 4, 0), new Outline(56, 72, 14, 10, -4)};
        int[] n = {0};
        helper.onEachTick(() -> {
            if (n[0] > 0 && n[0] <= 30) {
                body.get(1).setData(body.get(1).getData().withHoop(n[0] == 30 ? CABIN : shapes[n[0] % 3], true));
                n[0]++;
            }
        });
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(belly).getValue(CellBlock.DEPTH) == 8, "without legs its belly is " + level.getBlockState(belly));
            level.setBlock(torch, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH), 3);
            level.setBlock(on.offset(5, -1, 0), Blocks.OAK_FENCE.defaultBlockState(), 3);
            n[0] = 1;
        }).thenIdle(30 + LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(torch).is(Blocks.WALL_TORCH), "a pull drops the torch");
            assertTrue(helper, level.getBlockState(belly).getValue(CellBlock.DEPTH) == 2, "on a leg its belly is " + level.getBlockState(belly));
            level.setBlock(on.east(4), SPACER, 3);
            body.remove(1);
        }).thenIdle(LAID).thenExecute(() -> {
            assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "a frame taken out");
            assertTrue(helper, level.getBlockState(torch).is(Blocks.WALL_TORCH), "a frame taken out drops the torch");
            Clicker player = new Clicker(level, on.offset(2, 1, 5)).holds(AerospaceRegistry.AERO_PANEL_ITEM.get(), 1);
            player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(wing).add(0, 0, 0.25), Direction.SOUTH, wing, false));
            assertTrue(helper, level.getBlockState(wing).is(AerospaceRegistry.AERO_PANEL), "the panel isn't in the skin but " + level.getBlockState(wing));
        }).thenIdle(LAID).thenExecute(() -> {
            assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "round a wing");
            level.destroyBlock(on.offset(6, 1, -2), false);
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, level.getBlockState(on.offset(6, 1, -2)).isAir(), "a cell taken out by hand is back")).thenSucceed();
    }

    private static Map<BlockPos, BlockState> states(ServerLevel level, BlockPos first, int length) {
        Map<BlockPos, BlockState> out = new HashMap<>();
        cells(level, first, length, Direction.EAST).forEach((p, c) -> out.put(p.subtract(first), c.getBlockState()));
        return out;
    }

    /** A hole that a player has made stays through a takeoff and a landing, and closes only when the hull is turned on again. Of a body with a bare frame each cell is aboard what it was. What stands where a hole or a cell without skin lands stays there. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHoleStaysUntilItIsClosed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 230, 12)), hole = new BlockPos(5, 1, 2), lost = new BlockPos(0, 1, -2);
        new Body("a cabin with a bare frame", 9, Map.of(0, data(CABIN, null, null), 4, data(CABIN, null, null), 8, new AirframeData(CABIN, true, null, null, null, null))).build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        List<Map<BlockPos, BlockState>> was = new ArrayList<>();
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        Runnable open = () -> {
            Map<BlockPos, CellBlockEntity> cells = cells(level, up[0] == null ? on : up[0], 9, Direction.EAST);
            CellBlockEntity c = cells.get((up[0] == null ? on : up[0]).offset(hole));
            assertTrue(helper, c != null && c.getBlockState().getValue(CellBlock.DEPTH) == 0 && c.pieces().shape().isEmpty() && flats(c, true).isEmpty(), "the hole is " + (c == null ? "nothing" : c.getBlockState() + ", its skin " + flats(c, true).size()));
        };
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(on.offset(hole)).getValue(CellBlock.DEPTH) > 0, "no wall to cut");
            Clicker player = new Clicker(level, on.offset(5, 1, 5));
            player.gameMode.destroyBlock(on.offset(hole));
            open.run();
        }).thenIdle(LAID).thenExecute(() -> {
            open.run();
            was.add(states(level, on, 9));
            assertTrue(helper, was.getFirst().get(new BlockPos(2, -1, 0)).getValue(CellBlock.DEPTH) == 8, "its belly is " + was.getFirst().get(new BlockPos(2, -1, 0)));
            List<BlockPos> all = new ArrayList<>();
            BlockPos.betweenClosed(on.offset(-3, -4, -4), on.offset(12, 5, 4)).forEach(q -> {
                if (!level.getBlockState(q).isAir()) {
                    all.add(q.immutable());
                }
            });
            craft[0] = SubLevelAssemblyHelper.assembleBlocks(level, on, all, BoundingBox3i.from(all));
            BoundingBox3ic b = craft[0].getPlot().getBoundingBox();
            BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).forEach(q -> {
                if (at(level, q) instanceof AirframeBlockEntity f) {
                    aboard.add(f);
                }
            });
            up[0] = aboard.stream().map(AirframeBlockEntity::getBlockPos).min(java.util.Comparator.naturalOrder()).orElseThrow();
        }).thenIdle(LAID).thenExecute(() -> {
            open.run();
            assertTrue(helper, states(level, up[0], 9).equals(was.getFirst()), "aboard the cells are others");
            AirframeBlockEntity first = aboard.removeFirst();
            assertTrue(helper, first.getBlockPos().equals(up[0]), "the frames came in another order");
            level.setBlock(up[0], SPACER, 3);
        }).thenIdle(LAID).thenExecute(() -> {
            Map<BlockPos, BlockState> now = states(level, up[0], 9);
            assertTrue(helper, now.keySet().containsAll(was.getFirst().keySet()) && now.get(lost).getValue(CellBlock.DEPTH) == 0, "without its first frame " + now.size() + " cells of " + was.getFirst().size() + ", one " + now.get(lost));
            aboard.clear();
            level.setBlock(on.offset(lost), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(on.offset(hole), Blocks.CHEST.defaultBlockState(), 3);
            ((net.minecraft.world.Container) level.getBlockEntity(on.offset(hole))).setItem(5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 3));
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], on, Rotation.NONE, false);
        }).thenIdle(LAID).thenExecute(() -> {
            up[0] = null;
            assertTrue(helper, at(level, on.east(4)) != null, "it landed elsewhere");
            assertTrue(helper, level.getBlockState(on.offset(lost)).is(Blocks.STONE), "the stone is " + level.getBlockState(on.offset(lost)));
            assertTrue(helper, level.getBlockEntity(on.offset(hole)) instanceof net.minecraft.world.Container c && c.getItem(5).getCount() == 3, "the chest is " + level.getBlockState(on.offset(hole)));
            assertTrue(helper, level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(20)).isEmpty(), "something dropped");
            assertTrue(helper, cells(level, on, 9, Direction.EAST).values().stream().noneMatch(c -> c.pieces().isEmpty()), "cells without skin landed");
            level.removeBlock(on.offset(hole), false);
            Hull.turn(level, at(level, on.east(4)), true);
            assertTrue(helper, level.getBlockState(on.offset(hole)) instanceof BlockState s && CellBlock.isCell(s) && s.getValue(CellBlock.DEPTH) > 0, "turned on again it leaves the hole");
        }).thenIdle(25).thenSucceed();
    }

    /** A block that a player takes out of the row for a moment changes nothing; for good it parts the body in two, both closed, as often as it is done. A block put into a doorway leaves the wall beside it as it was. */
    @GameTest(template = FIELD, timeoutTicks = 700)
    public static void aBlockOfTheRowIsChanged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 215, 12)), torch = on.offset(6, 1, 1), row = on.east(6);
        List<AirframeBlockEntity> body = BODIES.getFirst().build(level, on);
        Clicker player = new Clicker(level, on.offset(6, 1, 5));
        Runnable whole = () -> assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "whole"), parted = () -> {
            assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "parted");
            assertTrue(helper, cells(level, on, 9, Direction.EAST).get(on.offset(6, 1, 2)) == null, "the bay without a row has walls");
        };
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            whole.run();
            level.setBlock(torch, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.NORTH), 3);
            player.gameMode.destroyBlock(row);
        }).thenIdle(40).thenExecute(() -> {
            level.setBlock(row, Blocks.IRON_BLOCK.defaultBlockState(), 3);
        }).thenIdle(LAID).thenExecute(() -> {
            whole.run();
            assertTrue(helper, level.getBlockState(torch).is(Blocks.WALL_TORCH), "the torch dropped");
            level.setBlock(torch, Blocks.AIR.defaultBlockState(), 3);
            player.gameMode.destroyBlock(row);
        }).thenIdle(70 + LAID).thenExecute(parted).thenExecute(() -> level.setBlock(row, SPACER, 3)).thenIdle(LAID).thenExecute(whole).thenExecute(() -> player.gameMode.destroyBlock(row))
                .thenIdle(70 + LAID).thenExecute(parted).thenExecute(() -> {
            level.setBlock(row, SPACER, 3);
            AirframeBlockEntity f = body.get(1);
            f.setData(f.getData().withCover(with(Map.of(Place.LEFT, new Panel(null, true), Place.RIGHT, new Panel(null, true), Place.LOWER_LEFT, new Panel(null, true), Place.LOWER_RIGHT, new Panel(null, true)))));
        }).thenIdle(LAID).thenExecute(() -> {
            Map<BlockPos, BlockState> was = states(level, on, 9);
            List<BlockPos> open = was.keySet().stream().filter(p -> was.get(p).getValue(CellBlock.DEPTH) == 0 && p.getX() == 3).toList();
            assertTrue(helper, open.size() >= 2, "of the doors " + open.size() + " cells are open");
            open.forEach(p -> level.setBlock(on.offset(p), Blocks.STONE.defaultBlockState(), 3));
            helper.runAfterDelay(LAID, () -> states(level, on, 9).forEach((p, s) -> assertTrue(helper, s.getValue(CellBlock.DEPTH) > 0 == was.get(p).getValue(CellBlock.DEPTH) > 0, "with stones in the doors " + p + " is " + s + ", it was " + was.get(p))));
        }).thenIdle(LAID + 5).thenSucceed();
    }

    /** A bearing in the row turns only the frame behind it and that one's cells, not the body before it. */
    @GameTest(template = FIELD)
    public static void aBearingPartsAHull(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 200, 12)), bearing = on.east(6), from = on.east(7);
        BODIES.getFirst().build(level, on);
        level.setBlock(bearing, com.simibubi.create.AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.EAST), 3);
        level.setBlock(from, Blocks.SLIME_BLOCK.defaultBlockState(), 3);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            try {
                BearingContraption create = new BearingContraption(false, Direction.EAST);
                create.assemble(level, bearing);
                Set<BlockPos> taken = create.getBlocks().keySet().stream().map(p -> p.offset(create.anchor)).collect(java.util.stream.Collectors.toSet());
                assertTrue(helper, taken.contains(on.east(8)) && !taken.contains(on.east(4)) && !taken.contains(on) && taken.stream().allMatch(p -> p.getX() >= on.getX() + 5) && taken.size() > 40, "the bearing takes " + taken.size() + " blocks from x " + taken.stream().mapToInt(p -> p.getX() - on.getX()).min().orElse(0));
            } catch (com.simibubi.create.content.contraptions.AssemblyException e) {
                helper.fail("Create: " + e.component.getString());
            }
        }).thenSucceed();
    }

    /** Whether water would come in from outside, as Create: Atmospherics sees a craft: it goes through every block that nothing in a chunk collides with. */
    static boolean isWet(ServerLevel level, BlockPos in, int reach) {
        return !way(level, in, reach).isEmpty();
    }

    /** The way it comes, from inside. */
    static List<BlockPos> way(ServerLevel level, BlockPos in, int reach) {
        Map<BlockPos, BlockPos> seen = new HashMap<>(Map.of(in, in));
        java.util.ArrayDeque<BlockPos> next = new java.util.ArrayDeque<>(Set.of(in));
        while (!next.isEmpty()) {
            BlockPos p = next.poll();
            if (Math.max(Math.abs(p.getY() - in.getY()), Math.max(Math.abs(p.getX() - in.getX()), Math.abs(p.getZ() - in.getZ()))) > reach) {
                return Stream.iterate(p, q -> !q.equals(seen.get(q)), seen::get).toList().reversed();
            }
            for (Direction d : Direction.values()) {
                BlockPos q = p.relative(d);
                if (level.getBlockState(q).getCollisionShape(level.getChunkAt(q), q).isEmpty() && seen.putIfAbsent(q, p) == null) {
                    next.add(q);
                }
            }
        }
        return List.of();
    }

    /** Built with its row right on the ground, a cabin has a floor to stand on in flight too, and a seat can still be put there. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aCabinOnTheGroundTakesItsFloorAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 185, 12));
        BlockPos.betweenClosed(on.offset(-1, -1, -3), on.offset(9, -1, 3)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), 2));
        BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        BlockPos[] up = {null};
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            BlockState seat = level.getBlockState(on.offset(2, 0, 1));
            assertTrue(helper, CellBlock.isCell(seat) && seat.getValue(CellBlock.DEPTH) == 0, "beside the row there is " + seat);
            List<BlockPos> all = new ArrayList<>();
            BlockPos.betweenClosed(on.offset(-3, 0, -4), on.offset(12, 5, 4)).forEach(q -> {
                if (!level.getBlockState(q).isAir()) {
                    all.add(q.immutable());
                }
            });
            BoundingBox3ic b = SubLevelAssemblyHelper.assembleBlocks(level, on, all, BoundingBox3i.from(all)).getPlot().getBoundingBox();
            BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).forEach(q -> {
                if (at(level, q) instanceof AirframeBlockEntity f) {
                    aboard.add(f);
                }
            });
            up[0] = aboard.stream().map(AirframeBlockEntity::getBlockPos).min(java.util.Comparator.naturalOrder()).orElseThrow();
        }).thenIdle(LAID).thenExecute(() -> {
            for (int x = 1; x < 8; x++) {
                for (int z : new int[] {-1, 1}) {
                    BlockPos p = up[0].offset(x, 0, z);
                    AABB feet = new AABB(p.getX() + 0.2, p.getY() - 0.4, p.getZ() + 0.2, p.getX() + 0.8, p.getY() - 0.2, p.getZ() + 0.8);
                    assertTrue(helper, Stream.of(p, p.below()).anyMatch(q -> level.getBlockState(q).getCollisionShape(level, q).toAabbs().stream().anyMatch(a -> a.move(q).intersects(feet))), "no floor at " + x + ", " + z);
                }
            }
            assertTrue(helper, !isWet(level, up[0].offset(4, 1, 0), 9), "the hull has no bottom without the ground it was built on");
            net.neoforged.neoforge.common.util.FakePlayer player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "aerospace-floor"));
            BlockPos seat = up[0].offset(2, 0, 1);
            var hit = new BlockHitResult(Vec3.atCenterOf(seat), Direction.UP, seat, false);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Blocks.OAK_SLAB));
            new ItemStack(Blocks.OAK_SLAB).useOn(new net.minecraft.world.item.context.UseOnContext(level, player, net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Blocks.OAK_SLAB), hit));
            assertTrue(helper, level.getBlockState(seat).is(Blocks.OAK_SLAB), "no seat goes in the floor aboard, there is " + level.getBlockState(seat));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, !isWet(level, up[0].offset(4, 1, 0), 9), "wet with a block in the floor");
            aboard.forEach(f -> f.setData(f.getData().withCover(with(Map.of(Place.BOTTOM, new Panel(null, true))))));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, isWet(level, up[0].offset(4, 1, 0), 9), "dry with its bottom open");
        }).thenSucceed();
    }

    /** The crosshair finds a chest that stands in the hull's place, not the skin behind it, and a body still meets that; without the chest the skin closes there. An open cell isn't solid to the game, and water stops at it. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aChestInTheWall(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 170, 12)), chest = on.offset(4, 0, 2);
        level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 3);
        List<AirframeBlockEntity> body = BODIES.getFirst().build(level, on);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            assertDrawn(helper, body, cells(level, on, 9, Direction.EAST), "round a chest");
            Vec3 eye = Vec3.atCenterOf(on.offset(4, 1, 0)).add(0, 0.3, 0.2);
            int found = 0, all = 0;
            for (double x = 0.2; x < 0.9; x += 0.1) {
                for (double z = 0.2; z < 0.9; z += 0.1) {
                    Vec3 to = Vec3.atLowerCornerOf(chest).add(x, 0.8, z);
                    if (eye.lerp(to, (chest.getZ() + 0.25 - eye.z) / (to.z - eye.z)).y > chest.getY() + 0.9) {
                        continue; // through the wall over the chest
                    }
                    BlockHitResult hit = level.clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
                    all++;
                    found += hit.getBlockPos().equals(chest) ? 1 : 0;
                }
            }
            assertTrue(helper, all > 20 && found > 0.9 * all, "of " + all + " looks at the chest " + found + " find it");
            assertTrue(helper, cells(level, on, 9, Direction.EAST).values().stream().anyMatch(c -> !c.pieces().shape().equals(c.pieces().aimed())), "no body meets the skin behind the chest");
            new Clicker(level, on.offset(6, 1, 5)).gameMode.destroyBlock(chest);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, CellBlock.isCell(level.getBlockState(chest)) && level.getBlockState(chest).getValue(CellBlock.DEPTH) > 0, "without the chest there is " + level.getBlockState(chest));
            BlockState wall = level.getBlockState(chest), open = wall.setValue(CellBlock.DEPTH, 0);
            assertTrue(helper, wall.blocksMotion() && !open.blocksMotion(), "an open cell is solid, or a closed one isn't");
            assertTrue(helper, !((net.minecraft.world.level.block.LiquidBlockContainer) open.getBlock()).canPlaceLiquid(null, level, chest, open, net.minecraft.world.level.material.Fluids.WATER), "water takes an open cell");
            level.setBlock(chest, open, 2);
            assertTrue(helper, !((net.minecraft.world.item.BucketItem) Items.WATER_BUCKET).emptyContents(null, level, chest, null, ItemStack.EMPTY) && level.getBlockState(chest) == open, "a bucket takes an open cell away: " + level.getBlockState(chest));
        }).thenSucceed();
    }

    /** By its state each cell is a slab whose outer side lies where its skin does, away from the body's inside. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void slabsLieUnderTheirSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Runnable> checks = new ArrayList<>();
        for (int n = 0; n < BODIES.size(); n++) {
            Body b = BODIES.get(n);
            BlockPos on = helper.absolutePos(new BlockPos(6, 90 + 15 * n, 12));
            b.build(level, on);
            checks.add(() -> cells(level, on, b.length, Direction.EAST).forEach((p, c) -> {
                Direction out = c.getBlockState().getValue(AeroPanelBlock.FACING);
                int depth = c.getBlockState().getValue(CellBlock.DEPTH);
                if (depth == CellBlock.SKIN_ONLY) {
                    return;
                }
                double[] skin = {Double.MAX_VALUE, -Double.MAX_VALUE};
                c.pieces().skins().forEach(k -> k.sheet().polygon().stream().map(q -> k.sheet().at(q[0], q[1])).forEach(v -> {
                    double at = 0.5 + (v.x - 0.5) * out.getStepX() + (v.y - 0.5) * out.getStepY() + (v.z - 0.5) * out.getStepZ();
                    skin[0] = Math.min(skin[0], at);
                    skin[1] = Math.max(skin[1], at);
                }));
                boolean belly = out == Direction.DOWN && depth == 8;
                assertTrue(helper, depth >= 2 && (belly || depth / 8.0 > skin[0] - 0.07 && (depth == 2 || depth / 8.0 < skin[1] + 0.07)), b.name + ", " + p.subtract(on) + ": " + depth + " eighths to the " + out + ", its skin from " + skin[0] + " to " + skin[1]);
                assertTrue(helper, out.getAxis() == Direction.Axis.X || vector(out).dot(new Vector3d(0, p.getY() - on.getY(), p.getZ() - on.getZ())) >= 0, b.name + ", " + p.subtract(on) + " points inside: " + out);
            }));
        }
        helper.startSequence().thenIdle(LAID).thenExecute(() -> checks.forEach(Runnable::run)).thenSucceed();
    }

    private static final Item COVER = AerospaceRegistry.AIRFRAME_COVER.get();

    /** The Rigging Tool in the off hand, near a body. */
    static Clicker painter(ServerLevel level, BlockPos first) {
        Clicker player = new Clicker(level, first.offset(4, 0, 4));
        player.setItemInHand(InteractionHand.OFF_HAND, AerospaceRegistry.RIGGING_TOOL.toStack());
        return player;
    }

    static String cover(Clicker player, BlockPos on) {
        return player.click(on, Direction.UP, Vec3.atCenterOf(on), false);
    }

    /** The first covers on a body make it solid, at once; a frame that is put into a light one or a solid one gets the skin that is there. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aNewSkinIsSolid(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 315, 12));
        List<AirframeBlockEntity> body = BODIES.getFirst().build(level, on);
        body.forEach(f -> {
            f.setData(f.getData().withCover(null));
            f.setWalled(false);
        });
        Clicker player = painter(level, on);
        String told = cover(player.holds(COVER, 9), on.east(2));
        assertTrue(helper, player.left() == 6 && told.endsWith("cover.done.solid") && body.stream().allMatch(AirframeBlockEntity::isWalled), "covered: " + told + ", " + player.left() + " covers left");
        assertTrue(helper, cells(level, on, 9, Direction.EAST).size() > 100 && !isWet(level, on.offset(2, 1, 0), 9), "it isn't closed at once");
        for (boolean solid : new boolean[] {true, false}) {
            assertTrue(helper, solid || AirframeNetwork.handle(player, new AirframeNetwork.Switch(on, false)), "not turned off");
            level.setBlock(on.east(6), frame(Direction.UP, Direction.EAST, false), 3);
            AirframeBlockEntity put = at(level, on.east(6));
            put.setData(data(CABIN, null, null).withCover(null));
            told = cover(player, on.east(6));
            assertTrue(helper, put.isWalled() == solid && body.stream().allMatch(f -> f.isWalled() == solid) && told.endsWith(solid ? "cover.done.solid" : "cover.done"), "put into a " + (solid ? "solid" : "light") + " one: " + told + ", " + put.isWalled());
            level.setBlock(on.east(6), SPACER, 3);
        }
        assertTrue(helper, player.left() == 4 && cells(level, on, 9, Direction.EAST).isEmpty(), "a light body has cells");
        helper.startSequence().thenIdle(LAID).thenExecute(() -> assertTrue(helper, cells(level, on, 9, Direction.EAST).isEmpty(), "it doesn't stay light")).thenSucceed();
    }

    /** The wheel's two switches of a skin: for whom they do something, what, and what they answer. */
    @GameTest(template = FIELD)
    public static void theToolSwitchesASkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 300, 12));
        List<AirframeBlockEntity> body = BODIES.getFirst().build(level, on);
        body.forEach(f -> f.setWalled(false));
        record Key(boolean look, boolean done, String told, boolean walled, boolean solid) {}
        Clicker player = painter(level, on);
        for (Key k : List.of(new Key(true, false, "hull.light", false, false), new Key(false, true, "hull.on", true, false), new Key(true, true, "hull.solid", true, true), new Key(true, true, "hull.sheets", true, false),
                new Key(false, true, "hull.off", false, false))) {
            player.told = "";
            boolean done = AirframeNetwork.handle(player, new AirframeNetwork.Switch(on.east(4), k.look));
            assertTrue(helper, done == k.done && player.told.equals(k.told) && body.stream().allMatch(f -> f.isWalled() == k.walled && f.isSolid() == k.solid), k + ": " + done + ", " + player.told);
            assertTrue(helper, k.walled == cells(level, on, 9, Direction.EAST).size() > 100 && isWet(level, on.offset(2, 1, 0), 9) != k.walled, k + ": " + cells(level, on, 9, Direction.EAST).size() + " cells");
        }
        AirframeNetwork.Switch key = new AirframeNetwork.Switch(on, false);
        Map<String, Runnable> refused = new LinkedHashMap<>(); // each undone by the next
        refused.put("without the tool", () -> player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY));
        refused.put("with a wrench", () -> player.setItemInHand(InteractionHand.OFF_HAND, AllItems.WRENCH.asStack()));
        refused.put("from afar", () -> {
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.MAIN_HAND, AerospaceRegistry.RIGGING_TOOL.toStack());
            player.moveTo(on.getX() + 40, on.getY(), on.getZ());
        });
        refused.put("in adventure mode", () -> {
            player.moveTo(on.getX() + 4, on.getY(), on.getZ() + 4);
            player.setGameMode(GameType.ADVENTURE);
        });
        refused.put("without a cover", () -> {
            player.setGameMode(GameType.SURVIVAL);
            body.getFirst().setData(body.getFirst().getData().withCover(null));
        });
        refused.forEach((how, make) -> {
            make.run();
            assertTrue(helper, !AirframeNetwork.handle(player, key) && body.stream().noneMatch(AirframeBlockEntity::isWalled), how + " it is switched");
        });
        double size = level.getWorldBorder().getSize();
        level.getWorldBorder().setSize(1);
        boolean outside = AirframeNetwork.handle(player, new AirframeNetwork.Switch(on.east(4), false));
        level.getWorldBorder().setSize(size);
        assertTrue(helper, !outside, "where one may not build it is switched");
        assertTrue(helper, AirframeNetwork.handle(player, new AirframeNetwork.Switch(on.east(4), false)), "at the end it can't be switched");
        helper.succeed();
    }

    /** A click with a cover on a body that has all of its own closes what was shot, drilled or broken, on the ground and in flight, and costs nothing. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void aCoverClosesHoles(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 280, 12)), shot = new BlockPos(2, 1, 2), cut = new BlockPos(6, 1, 2);
        BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] at = {on};
        Clicker player = painter(level, on);
        helper.onEachTick(() -> HullDamageGameTests.holdStill(level, craft, aboard));
        Runnable damage = () -> {
            HullDamageGameTests.shoot(level, at[0].offset(shot));
            Hull.cut(level, at[0].offset(cut));
        }, mend = () -> {
            assertTrue(helper, level.isEmptyBlock(at[0].offset(shot)) && isWet(level, at[0].offset(2, 1, 0), 9), "no hole is left to be closed");
            String told = cover(player.holds(COVER, 3), at[0].east(4));
            assertTrue(helper, player.left() == 3 && told.endsWith("cover.mended"), "mended: " + told + ", " + player.left() + " covers left");
            told = cover(player, at[0].east(4));
            assertTrue(helper, player.left() == 3 && told.endsWith("cover.already"), "with nothing to mend: " + told);
        }, whole = () -> assertTrue(helper, Stream.of(shot, cut).map(at[0]::offset).allMatch(p -> CellBlock.isCell(level.getBlockState(p)) && level.getBlockState(p).getValue(CellBlock.DEPTH) > 0) && !isWet(level, at[0].offset(2, 1, 0), 9), "it isn't closed again");
        helper.startSequence().thenIdle(LAID).thenExecute(damage).thenIdle(LAID).thenExecute(mend).thenIdle(LAID).thenExecute(whole).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard);
            at[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(damage).thenIdle(LAID).thenExecute(mend).thenIdle(LAID).thenExecute(whole).thenSucceed();
    }

    /** A light body aboard is made solid by the key or by its first covers, and light again; landed nothing of the hull is left. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aSkinIsSwitchedInFlight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 240, 12));
        BODIES.getFirst().build(level, on).forEach(f -> f.setWalled(false));
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        Clicker player = painter(level, on);
        helper.onEachTick(() -> HullDamageGameTests.holdStill(level, craft, aboard));
        java.util.function.Consumer<Boolean> closed = is -> {
            List<BlockState> all = cells(level, up[0], 9, Direction.EAST).values().stream().map(CellBlockEntity::getBlockState).toList();
            assertTrue(helper, all.size() > 100 && isWet(level, up[0].offset(2, 1, 0), 9) != is && (is || all.stream().allMatch(s -> s.getValue(CellBlock.DEPTH) == 0)), "aboard it is" + (is ? "n't" : "") + " closed, " + all.size() + " cells");
        };
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
            assertTrue(helper, cells(level, up[0], 9, Direction.EAST).isEmpty() && AirframeNetwork.handle(player, new AirframeNetwork.Switch(up[0], false)), "not switched");
            closed.accept(true);
        }).thenIdle(LAID).thenExecute(() -> {
            closed.accept(true);
            assertTrue(helper, AirframeNetwork.handle(player, new AirframeNetwork.Switch(up[0], false)), "not switched back");
            closed.accept(false);
        }).thenIdle(LAID).thenExecute(() -> {
            closed.accept(false);
            aboard.forEach(f -> f.setData(f.getData().withCover(null)));
            String told = cover(player.holds(COVER, 3), up[0].east(4));
            assertTrue(helper, told.endsWith("cover.done.solid") && player.left() == 0, "covered aboard: " + told);
            closed.accept(true);
            AirframeNetwork.handle(player, new AirframeNetwork.Switch(up[0], false));
        }).thenIdle(LAID).thenExecute(() -> {
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], on, Rotation.NONE, false);
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, at(level, on.east(4)) != null && cells(level, on, 9, Direction.EAST).isEmpty(), "landed it has " + cells(level, on, 9, Direction.EAST).size() + " cells")).thenSucceed();
    }

    /** With a wrench or the Rigging Tool in the main hand the crosshair goes through, a body never. */
    @GameTest(template = FIELD)
    public static void aWrenchReachesTheRow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 300, 12));
        BODIES.getFirst().build(level, on);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Clicker player = new Clicker(level, on.offset(4, 1, 4));
            Vec3 from = Vec3.atCenterOf(on.offset(4, 0, 6)), to = Vec3.atCenterOf(on.offset(4, 0, 0));
            for (ItemStack in : List.of(ItemStack.EMPTY, AllItems.WRENCH.asStack(), AerospaceRegistry.RIGGING_TOOL.toStack())) {
                player.setItemInHand(InteractionHand.MAIN_HAND, in);
                BlockPos seen = level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)).getBlockPos();
                assertTrue(helper, !in.isEmpty() ? seen.equals(on.east(4)) : level.getBlockState(seen).is(AerospaceRegistry.CELL), "looks at " + level.getBlockState(seen));
                assertTrue(helper, level.getBlockState(level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getBlockPos()).is(AerospaceRegistry.CELL), "goes through");
            }
        }).thenSucceed();
    }
}
