package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.bearing.BearingContraption;
import com.simibubi.create.content.contraptions.piston.MechanicalPistonBlock;
import com.simibubi.create.content.kinetics.base.DirectionalAxisKineticBlock;
import com.simibubi.create.foundation.utility.BlockHelper;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cell.Pieces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** What is shot, blown up or drilled out of a hull stays open. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HullDamageGameTests {

    private HullDamageGameTests() {}

    private static final int LAID = 2 * LOOKED;

    private static void log(String message, Object... args) {
        CreateAerospace.LOGGER.info("[hull world] {}", String.format(Locale.ROOT, message, args));
    }

    /** How much skin is seen in a slice across a body, square to its row, in square blocks. */
    private static double across(ServerLevel level, BlockPos first, int from, int to) {
        double sum = 0;
        for (CellBlockEntity c : HullGameTests.cells(level, first, 9, Direction.EAST).values()) {
            int x = c.getBlockPos().getX() - first.getX();
            for (Pieces.Skin k : c.pieces().skins()) {
                sum += x >= from && x <= to && k.isSkin() && k.seen() && k.kind() != Pieces.Kind.OPEN && Math.abs(k.outside().x) > 0.99 ? Pieces.middle(k.sheet(), new Vector3d()) : 0;
            }
        }
        return sum;
    }

    /** All the skin that is seen of a body, by the place that draws it, counted from its first block. */
    private static Map<BlockPos, Double> drawn(ServerLevel level, BlockPos first) {
        Map<BlockPos, Double> out = new TreeMap<>();
        HullGameTests.cells(level, first, 9, Direction.EAST).forEach((p, c) -> out.put(p.subtract(first), c.pieces().skins().stream().filter(k -> k.isSkin() && k.seen() && k.kind() != Pieces.Kind.OPEN).mapToDouble(k -> Pieces.middle(k.sheet(), new Vector3d())).sum()));
        return out;
    }

    private static double sum(Map<BlockPos, Double> drawn) {
        return drawn.values().stream().mapToDouble(d -> d).sum();
    }

    /** As a blast does it, without one. */
    static void shoot(ServerLevel level, BlockPos pos) {
        level.getBlockState(pos).onBlockExploded(level, pos, new Explosion(level, null, 0, 0, 0, 4, false, Explosion.BlockInteraction.DESTROY));
    }

    static void holdStill(ServerLevel level, ServerSubLevel[] craft, List<AirframeBlockEntity> aboard) {
        aboard.removeIf(AirframeBlockEntity::isRemoved);
        aboard.forEach(f -> AirframeGameTests.tick(level, f));
        if (craft[0] != null && !craft[0].isRemoved()) {
            HullWorldGameTests.fly(craft[0], new Vector3d(), new Vector3d());
        }
    }

    /** TNT at the end of a cabin takes its last frame away: the end stays open, on the ground and in flight, also laid anew, loaded and landed turned round. One that a player takes apart closes there. */
    @GameTest(template = FIELD, timeoutTicks = 600, batch = "hull_blast")
    public static void aBlastedEndStaysOpen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(6, 230, 12)), sky = ground.above(40), hand = ground.above(20);
        List.of(ground, sky, hand).forEach(on -> HullGameTests.BODIES.getFirst().build(level, on));
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        helper.onEachTick(() -> holdStill(level, craft, aboard));
        Consumer<String> open = when -> {
            for (BlockPos on : up[0] == null ? List.of(ground) : List.of(ground, up[0])) {
                String where = when + (on == ground ? ", on the ground" : ", aboard");
                log("%s: %d cells, %.2f across at the end", where, HullGameTests.cells(level, on, 9, Direction.EAST).size(), across(level, on, 3, 9));
                assertTrue(helper, across(level, on, 3, 9) == 0, where + " the end is covered: " + across(level, on, 3, 9) + " square blocks");
                assertTrue(helper, HullGameTests.isWet(level, on.offset(2, 1, 0), 9), where + " the end is closed");
                assertTrue(helper, across(level, on, -1, 0) > 11, where + " the other end is open, too");
            }
        };
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> List.of(ground, sky, hand).forEach(on -> assertTrue(helper, !HullGameTests.cells(level, on, 9, Direction.EAST).isEmpty(), "not laid yet"))).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, sky, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(() -> {
            Vec3 w = craft[0].logicalPose().transformPosition(Vec3.atCenterOf(up[0].offset(9, 1, 0))), g = Vec3.atCenterOf(ground.offset(9, 1, 0));
            level.explode(null, w.x, w.y, w.z, 4, Level.ExplosionInteraction.TNT);
            level.explode(null, g.x, g.y, g.z, 4, Level.ExplosionInteraction.TNT);
            new WireGameTests.Clicker(level, hand.offset(8, 1, 5)).gameMode.destroyBlock(hand.east(8));
        }).thenIdle(70 + LAID).thenExecute(() -> { // a block taken out by hand may be put back for so long
            open.accept("blown up");
            assertTrue(helper, level.getBlockState(hand.east(8)).isAir() && across(level, hand, 3, 9) > 11 && !HullGameTests.isWet(level, hand.offset(2, 1, 0), 9), "taken apart by hand the end is open: " + across(level, hand, 3, 9));
            for (BlockPos on : List.of(ground, up[0])) {
                AirframeBlockEntity f = AirframeGameTests.at(level, on.east(4));
                f.loadWithComponents(f.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
                Hull.layAnew(level, on);
            }
        }).thenIdle(LAID).thenExecute(() -> {
            open.accept("laid anew");
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], sky, Rotation.CLOCKWISE_180, false);
        }).thenIdle(LAID).thenExecute(() -> {
            up[0] = null;
            assertTrue(helper, AirframeGameTests.at(level, sky.west(4)) != null, "it landed elsewhere");
            assertTrue(helper, HullGameTests.isWet(level, sky.offset(-2, 1, 0), 9), "landed the end is closed");
        }).thenSucceed();
    }

    /** A block of the row that is drilled away parts a body in two, both open there, also one that leaves the water it stood in; with the row whole again and new covers it is as it was. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aRowThatIsShotThroughLeavesTwoOpenEnds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 255, 12));
        BlockPos wet = on.above(20);
        level.setBlock(wet.offset(6, -1, 0), Blocks.STONE.defaultBlockState(), 3); // the water flows no further down
        HullGameTests.BODIES.getFirst().build(level, wet);
        level.setBlock(wet.east(6), Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), 3);
        List<AirframeBlockEntity> body = HullGameTests.BODIES.getFirst().build(level, on);
        List<Map<BlockPos, Double>> whole = new ArrayList<>();
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> assertTrue(helper, !HullGameTests.cells(level, on, 9, Direction.EAST).isEmpty(), "not laid yet")).thenExecute(() -> {
            whole.add(drawn(level, on));
            shoot(level, on.offset(6, 1, 2));
            BlockHelper.destroyBlock(level, on.east(6), 1); // Create's drill
            BlockHelper.destroyBlock(level, wet.east(6), 1);
            assertTrue(helper, level.getBlockState(wet.east(6)).is(Blocks.WATER), "it leaves " + level.getBlockState(wet.east(6)));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, across(level, wet, 3, 7) == 0 && HullGameTests.isWet(level, wet.offset(2, 1, 0), 9), "in water the ends are closed: " + across(level, wet, 3, 7));
            assertTrue(helper, across(level, on, 3, 9) > 11 && across(level, on, 3, 7) == 0, "there are caps at the break, or none at the end: " + across(level, on, 3, 7) + ", " + across(level, on, 3, 9));
            assertTrue(helper, HullGameTests.isWet(level, on.offset(2, 1, 0), 9), "the first half is closed");
            level.setBlock(on.east(6), AirframeGameTests.SPACER, 3);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(on.offset(6, 1, 2)).isAir() && Math.abs(sum(whole.getFirst()) - sum(drawn(level, on)) - whole.getFirst().get(new BlockPos(6, 1, 2))) < 1e-6, "with its row whole again it is without its hole");
            AirframeBlockEntity f = body.getLast();
            f.setData(f.getData().withCover(null));
            WireGameTests.Clicker player = new WireGameTests.Clicker(level, on.offset(8, 1, 5)).holds(AerospaceRegistry.AIRFRAME_COVER.get(), 1);
            player.click(f.getBlockPos(), Direction.SOUTH, Vec3.atCenterOf(f.getBlockPos()), false);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, body.getLast().getData().cover() != null, "no cover was put on");
            assertTrue(helper, same(whole.getFirst(), drawn(level, on)), "with a new cover it isn't as it was: " + sum(drawn(level, on)) + " square blocks of " + sum(whole.getFirst()));
        }).thenSucceed();
    }

    /** A hoop that was pulled along the row stays where it is as the next frame is shot off, whichever way it was pulled and also where that one had held it back, and so does the skin that is left, with its hole. A new end there closes what lies past the hoop only. */
    @GameTest(template = FIELD, timeoutTicks = 400, batch = "hull_blast")
    public static void aPulledHoopStaysInABlast(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Outline small = new Outline(24, 56, 0, 0, -4), wide = new Outline(72, 56, 6, 6, -4);
        BlockPos hole = new BlockPos(3, 1, 2), late = new BlockPos(5, 1, 2);
        int[] place = {20, -20, 24}, next = {8, 8, 6};
        double[] stands = {1.25, -1.25, 0.875};
        List<BlockPos> first = new ArrayList<>(IntStream.range(0, 6).mapToObj(k -> helper.absolutePos(new BlockPos(6, 60 + 20 * k, 12))).toList()); // the last three are to fly
        List<ServerSubLevel[]> crafts = IntStream.range(0, 3).mapToObj(k -> new ServerSubLevel[] {null}).toList();
        List<List<AirframeBlockEntity>> aboard = IntStream.range(0, 3).mapToObj(k -> (List<AirframeBlockEntity>) new ArrayList<AirframeBlockEntity>()).toList();
        for (int k = 0; k < 6; k++) {
            new HullGameTests.Body("a boom", next[k % 3] + 1, Map.of(0, HullGameTests.data(wide, null, null), 4, HullGameTests.data(wide, null, null, place[k % 3]), next[k % 3], HullGameTests.data(small, null, null))).build(level, first.get(k));
        }
        List<Map<BlockPos, Double>> was = new ArrayList<>();
        helper.onEachTick(() -> IntStream.range(0, 3).forEach(k -> holdStill(level, crafts.get(k), aboard.get(k))));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            for (int k = 3; k < 6; k++) {
                crafts.get(k - 3)[0] = HullWorldGameTests.assemble(level, first.get(k), next[k % 3] + 1, aboard.get(k - 3));
                first.set(k, aboard.get(k - 3).getFirst().getBlockPos());
            }
        }).thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < 6; k++) {
                BlockPos on = first.get(k);
                was.add(drawn(level, on));
                shoot(level, on.offset(hole));
                if (k % 3 == 0) {
                    shoot(level, on.offset(late));
                }
                shoot(level, on.east(next[k % 3] - 1));
            }
        }).thenIdle(2 * LAID).thenExecute(() -> {
            for (int k = 0; k < 6; k++) {
                BlockPos on = first.get(k);
                String how = "pulled to " + place[k % 3] + " beside a frame at " + next[k % 3] + (k < 3 ? " on the ground" : " in flight");
                AirframeBlockEntity f = AirframeGameTests.at(level, on.east(4));
                int east = AeroPanelFrame.axes(f.getBlockState()).v() == Direction.EAST ? 1 : -1;
                assertTrue(helper, Look.of(f).side(east > 0).distance() == 0 && Look.of(f).plane() * east == stands[k % 3], how + ": the hoop stands at " + Look.of(f).plane() * east);
                Map<BlockPos, Double> is = drawn(level, on);
                assertTrue(helper, is.getOrDefault(hole, 0.0) == 0 && was.get(k).get(hole) > 0 && !Look.of(f).torn().isEmpty(), how + ": the hole has closed");
                was.get(k).forEach((p, much) -> assertTrue(helper, p.equals(hole) || p.getX() > 1 || Math.abs(is.getOrDefault(p, 0.0) - much) < 1e-6, how + ": the skin at " + p.toShortString() + " is " + is.get(p) + ", it was " + much));
                AirframeData.End nose = new AirframeData.End(24, small);
                f.setData(new AirframeData(f.getData().hoop(), true, east > 0 ? nose : null, east > 0 ? null : nose, f.getData().cover(), f.getData().place()));
            }
        }).thenIdle(2 * LAID).thenExecute(() -> {
            for (int k = 0; k < 6; k += 3) {
                Map<BlockPos, Double> is = drawn(level, first.get(k));
                assertTrue(helper, was.get(k).get(late) > 0 && is.getOrDefault(late, 0.0) == 0 && is.getOrDefault(hole, 0.0) == 0 && is.getOrDefault(late.east(), 0.0) > 0, "a new end closes holes before the hoop, " + (k < 3 ? "on the ground: " : "in flight: ") + is.get(late) + ", " + is.get(late.east()));
            }
        }).thenSucceed();
    }

    /** Chests and planks built into a wall and blown up with it leave no patches of skin in the hole, nor do planks that are shot out by themselves; those that a player takes out leave the wall closed. */
    @GameTest(template = FIELD, timeoutTicks = 400, batch = "hull_blast")
    public static void whatStoodInTheWallLeavesAHole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(6, 230, 12)), sky = ground.above(40), wall = new BlockPos(6, 1, 2), other = new BlockPos(2, 1, -2), drilled = new BlockPos(7, 1, -2), later = new BlockPos(6, 2, -2);
        List<BlockPos> planks = BlockPos.betweenClosedStream(5, 0, 2, 7, 2, 2).map(BlockPos::immutable).toList(); // the middle one has no cell beside it
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        for (BlockPos on : List.of(ground, sky)) {
            HullGameTests.BODIES.getFirst().build(level, on);
        }
        helper.onEachTick(() -> holdStill(level, craft, aboard));
        BlockPos[] up = {null};
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> List.of(ground, sky).forEach(on -> assertTrue(helper, !HullGameTests.cells(level, on, 9, Direction.EAST).isEmpty(), "not laid yet"))).thenExecute(() -> {
            for (BlockPos on : List.of(ground, sky)) {
                planks.forEach(p -> level.setBlock(on.offset(p), (p.getY() == 0 ? Blocks.CHEST : Blocks.OAK_PLANKS).defaultBlockState(), 3));
                List.of(other, drilled, later).forEach(p -> level.setBlock(on.offset(p), Blocks.OAK_PLANKS.defaultBlockState(), 3));
            }
        }).thenIdle(LAID).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, sky, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(() -> {
            for (BlockPos on : List.of(ground, up[0])) {
                new WireGameTests.Clicker(level, on.offset(2, 1, -5)).gameMode.destroyBlock(on.offset(other));
                shoot(level, on.offset(drilled).west()); // a few drills side by side
                level.destroyBlock(on.offset(drilled), false);
            }
        }).thenIdle(LAID).thenExecute(() -> {
            for (BlockPos on : List.of(ground, up[0])) {
                assertTrue(helper, CellBlock.isCell(level.getBlockState(on.offset(other))), "where a player took planks out there is " + level.getBlockState(on.offset(other)) + (on == ground ? "" : " aboard"));
                assertTrue(helper, level.getBlockState(on.offset(drilled)).isAir(), "where planks went with the cell beside them there is " + level.getBlockState(on.offset(drilled)) + (on == ground ? "" : " aboard"));
                level.destroyBlock(on.offset(later), false); // a shell, and nothing beside it goes
                Vec3 at = Vec3.atCenterOf(on.offset(wall).south()), w = on == ground ? at : craft[0].logicalPose().transformPosition(at);
                level.explode(null, w.x, w.y, w.z, 4, Level.ExplosionInteraction.TNT);
            }
        }).thenIdle(LAID).thenExecute(() -> {
            for (BlockPos on : List.of(ground, up[0])) {
                for (BlockPos p : planks) {
                    assertTrue(helper, level.getBlockState(on.offset(p)).isAir(), "in the hole there is " + level.getBlockState(on.offset(p)) + " at " + p.toShortString() + (on == ground ? "" : " aboard"));
                }
                assertTrue(helper, level.isEmptyBlock(on.offset(later)), "where planks were shot out by themselves there is " + level.getBlockState(on.offset(later)) + (on == ground ? "" : " aboard"));
                assertTrue(helper, HullGameTests.isWet(level, on.offset(4, 1, 0), 9), "the hole is closed");
            }
        }).thenSucceed();
    }

    /** Planks in the middle of others have no cell beside them: a blast that takes only them leaves a hole nonetheless, on the ground and in flight, and a cover closes it, also one that is clicked on right after the blast. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void planksInTheMiddleOfOthersAreShot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(6, 60, 12)), sky = ground.above(30), middle = new BlockPos(6, 1, 2);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        List.of(ground, sky).forEach(on -> {
            HullGameTests.BODIES.getFirst().build(level, on);
            BlockPos.betweenClosed(on.offset(5, 0, 2), on.offset(7, 2, 2)).forEach(p -> level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 3));
        });
        helper.onEachTick(() -> holdStill(level, craft, aboard));
        ToDoubleFunction<BlockPos> there = on -> HullGameTests.cells(level, on, 9, Direction.EAST).values().stream().flatMap(c -> c.pieces().skins().stream().filter(k -> k.isSkin() && k.seen() && c.getBlockPos().offset(k.at()).equals(on.offset(middle))))
                .mapToDouble(k -> Pieces.middle(k.sheet(), new Vector3d())).sum(); // the skin drawn in that place
        Consumer<BlockPos> shoot = on -> {
            Explosion blast = new Explosion(level, null, on.getX() + 6.5, on.getY() + 1.5, on.getZ() + 3.5, 1, false, Explosion.BlockInteraction.DESTROY);
            blast.getToBlow().add(on.offset(middle));
            NeoForge.EVENT_BUS.post(new ExplosionEvent.Detonate(level, blast, new ArrayList<>()));
            level.getBlockState(on.offset(middle)).onBlockExploded(level, on.offset(middle), blast);
        }, mend = on -> HullGameTests.cover(HullGameTests.painter(level, on).holds(AerospaceRegistry.AIRFRAME_COVER.get(), 9), on.east(2));
        Consumer<String> closed = what -> List.of(ground, up[0]).forEach(on -> assertTrue(helper, CellBlock.isCell(level.getBlockState(on.offset(middle))), what + " leaves the hole open" + (on == ground ? "" : " aboard")));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, sky, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(() -> List.of(ground, up[0]).forEach(on -> {
            assertTrue(helper, there.applyAsDouble(on) > 0.9 && Direction.stream().noneMatch(d -> CellBlock.isCell(level.getBlockState(on.offset(middle).relative(d)))), "no planks in the middle of others: " + there.applyAsDouble(on));
            shoot.accept(on);
        })).thenIdle(LAID).thenExecute(() -> List.of(ground, up[0]).forEach(on -> {
            String where = on == ground ? "" : " aboard";
            assertTrue(helper, level.isEmptyBlock(on.offset(middle)) && there.applyAsDouble(on) == 0, "in the hole there is " + level.getBlockState(on.offset(middle)) + where + ", and " + there.applyAsDouble(on) + " square blocks of skin");
            mend.accept(on);
        })).thenIdle(LAID).thenExecute(() -> {
            closed.accept("a cover");
            List.of(ground, up[0]).forEach(on -> level.setBlock(on.offset(middle), Blocks.OAK_PLANKS.defaultBlockState(), 3));
        }).thenIdle(LAID).thenExecute(() -> List.of(ground, up[0]).forEach(shoot.andThen(mend))).thenIdle(LAID).thenExecute(() -> closed.accept("a cover right after the blast")).thenSucceed();
    }

    /** A click with the Rigging Tool in the off hand on a panel of a frame, on the side toward the east or the other. */
    private static void click(ServerLevel level, BlockPos frame, boolean toEast, Cover.Place place) {
        WireGameTests.Clicker player = new WireGameTests.Clicker(level, frame.above());
        player.setItemInHand(InteractionHand.OFF_HAND, AerospaceRegistry.RIGGING_TOOL.toStack());
        AirframeBlockEntity f = AirframeGameTests.at(level, frame);
        AirframeNetwork.handle(player, new AirframeNetwork.Paint(frame, AeroPanelNetwork.frameOf(f.getBlockState()), toEast == isEast(f), (byte) place.ordinal(), false, true));
    }

    private static final BlockPos ROCK = new BlockPos(6, 2, 0);

    private static void setEnd(ServerLevel level, BlockPos frame, AirframeData.End end) {
        AirframeBlockEntity f = AirframeGameTests.at(level, frame);
        f.setData(new AirframeData(f.getData().hoop(), true, isEast(f) ? end : f.getData().one(), isEast(f) ? f.getData().other() : end, f.getData().cover(), null));
    }

    private static boolean isEast(AirframeBlockEntity f) {
        return AeroPanelFrame.axes(f.getBlockState()).v() == Direction.EAST;
    }

    private static void byHand(ServerLevel level, BlockPos pos) {
        new WireGameTests.Clicker(level, pos.south(4)).gameMode.destroyBlock(pos);
    }

    private static void laid(GameTestHelper helper, ServerLevel level, List<BlockPos> bodies) {
        bodies.forEach(on -> assertTrue(helper, !HullGameTests.cells(level, on, 9, Direction.EAST).isEmpty(), "not laid yet"));
    }

    /** Nobody shot anything: a scaffolding that falls, sand that slides away, a torch that drops as the hoops are pulled, planks that Create takes along, the poles of its piston, a toolbox that is picked up and plugs taken out under water leave the hull whole. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void whatGoesByItselfLeavesNoHole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos scaffolding = helper.absolutePos(new BlockPos(6, 40, 12)), sand = scaffolding.above(20), torch = sand.above(20), hatch = torch.above(20), lake = hatch.above(20), poles = lake.above(20), hole = new BlockPos(6, 1, 2), box = new BlockPos(2, 1, 2);
        List<BlockPos> all = List.of(scaffolding, sand, torch, hatch, lake, poles), plugs = List.of(new BlockPos(1, 1, 2), new BlockPos(3, 1, 2), new BlockPos(5, 1, 2), new BlockPos(7, 1, 2));
        level.setBlock(scaffolding.offset(6, -5, 2), Blocks.STONE.defaultBlockState(), 3);
        for (int y = -4; y < 5; y++) {
            level.setBlock(scaffolding.offset(6, y, 2), Blocks.SCAFFOLDING.defaultBlockState().setValue(BlockStateProperties.STABILITY_DISTANCE, 0), 3);
        }
        level.setBlock(sand.offset(6, -2, 2), Blocks.STONE.defaultBlockState(), 3);
        for (int y = -1; y < 3; y++) {
            level.setBlock(sand.offset(6, y, 2), Blocks.SAND.defaultBlockState(), 3);
        }
        all.forEach(on -> HullGameTests.BODIES.getFirst().build(level, on));
        Runnable dig = () -> IntStream.of(-1, 0, 1, 2).mapToObj(y -> sand.offset(6, y, 2)).filter(p -> level.getBlockState(p).is(Blocks.SAND)).findFirst().ifPresent(p -> byHand(level, p)); // what lies on it slides down
        Map<BlockPos, Double> whole = new TreeMap<>();
        BearingContraption[] c = {null};
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, all)).thenExecute(() -> {
            whole.putAll(drawn(level, torch));
            level.setBlock(torch.offset(6, 1, 3), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
            level.setBlock(hatch.offset(hole), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            level.setBlock(hatch.offset(hole).south(), AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.NORTH), 3);
            plugs.forEach(p -> level.setBlock(lake.offset(p), Blocks.OAK_PLANKS.defaultBlockState(), 3));
            for (BlockPos p : List.of(hole, hole.north())) {
                level.setBlock(poles.offset(p), AllBlocks.PISTON_EXTENSION_POLE.getDefaultState().setValue(BlockStateProperties.FACING, Direction.SOUTH), 3);
            }
            level.setBlock(poles.offset(hole).south(), AllBlocks.MECHANICAL_PISTON.getDefaultState().setValue(BlockStateProperties.FACING, Direction.SOUTH).setValue(DirectionalAxisKineticBlock.AXIS_ALONG_FIRST_COORDINATE, true), 3);
            level.setBlock(poles.offset(box), AllBlocks.TOOLBOXES.get(DyeColor.RED).getDefaultState(), 3);
        }).thenIdle(LAID).thenExecute(() -> {
            byHand(level, scaffolding.offset(6, -4, 2));
            dig.run();
            for (int x : new int[] {0, 4, 8}) {
                AirframeBlockEntity f = AirframeGameTests.at(level, torch.east(x));
                f.setData(f.getData().withHoop(new Outline(88, 56, 14, 10, -4), true));
            }
            try {
                c[0] = new BearingContraption(false, Direction.NORTH);
                c[0].assemble(level, hatch.offset(hole).south());
                c[0].removeBlocksFromWorld(level, BlockPos.ZERO);
                c[0].getStorage().initialize();
            } catch (AssemblyException e) {
                helper.fail("Create: " + e.component.getString());
            }
            plugs.forEach(p -> level.setBlock(lake.offset(p).south(), Blocks.WATER.defaultBlockState(), 3));
            plugs.forEach(p -> byHand(level, lake.offset(p)));
            level.setBlock(poles.offset(hole).south().west(), AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST), 3);
            CommonHooks.onLeftClickBlock(new WireGameTests.Clicker(level, poles.offset(box).south(2)), poles.offset(box), Direction.SOUTH, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            level.destroyBlock(poles.offset(box), false); // as a toolbox does itself
        }).thenIdle(2 * LAID).thenExecute(dig).thenIdle(2 * LAID).thenExecute(dig).thenIdle(2 * LAID).thenExecute(dig).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(poles.offset(hole).south()).getValue(MechanicalPistonBlock.STATE) == MechanicalPistonBlock.PistonState.EXTENDED, "the piston hasn't moved");
            for (BlockPos on : List.of(scaffolding, sand, hatch, lake, poles)) {
                assertTrue(helper, Math.abs(sum(whole) - sum(drawn(level, on))) < 1e-6 && !HullGameTests.isWet(level, on.offset(2, 1, 0), 9), List.of("scaffolding", "sand", "torch", "hatch", "lake", "poles").get(all.indexOf(on)) + ": " + sum(drawn(level, on)) + " square blocks of " + sum(whole) + ", with " + level.getBlockState(on.offset(hole)) + " and " + level.getBlockState(on.offset(box)));
            }
            assertTrue(helper, CellBlock.isCell(level.getBlockState(torch.offset(6, 1, 3))) && !HullGameTests.isWet(level, torch.offset(2, 1, 0), 9), "where the torch hung there is " + level.getBlockState(torch.offset(6, 1, 3)));
            c[0].addBlocksToWorld(level, new StructureTransform(c[0].anchor, 0, 0, 0)); // the planks come back in place of the cell
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(hatch.offset(hole)).is(Blocks.OAK_PLANKS), "the hatch isn't back");
            byHand(level, hatch.offset(hole));
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, same(whole, drawn(level, hatch)), "a hatch that came back and was taken out leaves a hole")).thenSucceed();
    }

    /** A row that a player takes apart with water over it, or dust beside it that changes a moment later, or one that a piston pulls a block out of, closes at both ends; a nose that swings out on a bearing leaves a closed body, the second time, too. */
    @GameTest(template = FIELD, timeoutTicks = 600)
    public static void aRowTakenApartCloses(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos wet = helper.absolutePos(new BlockPos(6, 140, 12)), dust = wet.above(20), nose = dust.above(20), piston = nose.above(20), half = piston.above(20), hatch = half.above(20), bed = helper.absolutePos(new BlockPos(6, 40, 12));
        List<BlockPos> all = List.of(wet, dust, nose, piston, half, hatch, bed);
        AirframeData d = HullGameTests.BODIES.getFirst().frames().get(0);
        all.forEach(on -> (on == nose ? new HullGameTests.Body("long", 11, Map.of(0, d, 4, d, 10, d)) : HullGameTests.BODIES.getFirst()).build(level, on));
        level.setBlock(piston.east(6), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        level.setBlock(piston.offset(7, 2, 0), Blocks.REDSTONE_BLOCK.defaultBlockState(), 2 | 16);
        level.setBlock(piston.offset(6, 2, 0), Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.DOWN).setValue(PistonBaseBlock.EXTENDED, true), 2 | 16);
        level.setBlock(piston.offset(6, 1, 0), Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, Direction.DOWN).setValue(PistonHeadBlock.TYPE, PistonType.STICKY), 2 | 16);
        level.setBlock(nose.east(7), AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.EAST), 3);
        level.setBlock(nose.east(8), Blocks.SLIME_BLOCK.defaultBlockState(), 3); // beside no cell that frame 4 has a share in, or the whole body comes along
        BlockState lying = Blocks.RED_BED.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        level.setBlock(bed.east(6), lying.setValue(BlockStateProperties.BED_PART, BedPart.FOOT), 2 | 16);
        level.setBlock(bed.offset(6, 0, 1), lying.setValue(BlockStateProperties.BED_PART, BedPart.HEAD), 2 | 16);
        level.setBlock(hatch.east(6), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        level.setBlock(hatch.offset(6, 1, 0), AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.DOWN), 3);
        BearingContraption[] c = {null};
        BiConsumer<BlockPos, Direction> take = (bearing, way) -> {
            try {
                c[0] = new BearingContraption(false, way);
                c[0].assemble(level, bearing);
                c[0].removeBlocksFromWorld(level, BlockPos.ZERO);
                c[0].getStorage().initialize();
            } catch (AssemblyException e) {
                helper.fail("Create: " + e.component.getString());
            }
        };
        Runnable out = () -> take.accept(nose.east(7), Direction.EAST);
        Consumer<BlockPos> closed = on -> assertTrue(helper, across(level, on, 3, 7) > 11 && !HullGameTests.isWet(level, on.offset(2, 1, 0), 9), List.of("water", "dust", "nose", "piston", "half", "hatch", "bed").get(all.indexOf(on)) + ": " + across(level, on, 3, 7) + " square blocks across");
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, all)).thenExecute(() -> {
            level.setBlock(wet.offset(6, 1, 0), Blocks.WATER.defaultBlockState(), 3);
            List.of(dust, piston).forEach(on -> level.setBlock(on.offset(6, 0, 1), Blocks.REDSTONE_WIRE.defaultBlockState(), 3));
            take.accept(hatch.offset(6, 1, 0), Direction.DOWN); // the planks alone
            out.run();
            List<BlockPos> behind = BlockPos.betweenClosedStream(half.offset(5, -3, -4), half.offset(10, 5, 4)).map(BlockPos::immutable).filter(p -> !level.isEmptyBlock(p)).toList();
            SubLevelAssemblyHelper.assembleBlocks(level, half.east(5), behind, BoundingBox3i.from(behind));
        }).thenIdle(10).thenExecute(() -> {
            byHand(level, wet.east(6));
            byHand(level, dust.east(6));
            byHand(level, bed.offset(6, 0, 1)); // the half beside the row, and the other one goes with it
            byHand(level, piston.offset(7, 2, 0)); // which lets go of the piston
        }).thenIdle(20).thenExecute(() -> List.of(dust, piston).forEach(on -> level.setBlock(on.offset(7, 0, 1), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3))).thenIdle(70 + LAID).thenExecute(() -> {
            all.forEach(closed);
            c[0].addBlocksToWorld(level, new StructureTransform(c[0].anchor, 0, 0, 0));
        }).thenIdle(2 * LAID).thenExecute(out).thenIdle(70 + LAID).thenExecute(() -> closed.accept(nose)).thenSucceed();
    }

    /**
     * An end that was blown off is closed again with the wrench, whole though a chest and the row went with it and a second charge went off there, on the ground and in flight, and stays so after landing.
     * Built on again and then taken apart by hand it closes, too.
     */
    @GameTest(template = FIELD, timeoutTicks = 900, batch = "hull_blast")
    public static void aBlastedEndIsClosedAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(6, 230, 12)), sky = ground.above(40), row = ground.above(20), fresh = sky.above(20);
        List.of(ground, sky, row).forEach(on -> HullGameTests.BODIES.getFirst().build(level, on));
        AirframeData d = HullGameTests.BODIES.getFirst().frames().get(0);
        new HullGameTests.Body("short", 5, Map.of(0, d, 4, d)).build(level, fresh);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null}, rock = {null};
        Vector3d[] held = {null};
        helper.onEachTick(() -> {
            holdStill(level, craft, aboard);
            if (held[0] != null) { // it drifts a little, and off the rock the cell comes
                SubLevelContainer.getContainer(level).physicsSystem().getPipeline().teleport(craft[0], held[0], craft[0].logicalPose().orientation());
            }
        });
        Function<BlockPos, List<String>> bare = on -> BlockPos.betweenClosedStream(on.offset(5, 0, -1), on.offset(5, 2, 1)).filter(p -> !CellBlock.isCell(level.getBlockState(p)) && !level.getBlockState(p).is(AirframeGameTests.SPACER.getBlock())).map(p -> p.subtract(on).toShortString()).toList();
        AirframeData.End tail = new AirframeData.End(40, new Outline(40, 40, 10, 10, 4));
        BiConsumer<BlockPos, String> closed = (on, when) -> {
            List<String> air = bare.apply(on);
            assertTrue(helper, air.isEmpty() && across(level, on, 3, 9) > 9, when + ": no cap at " + air + ", " + across(level, on, 3, 9) + " square blocks across");
        };
        Consumer<Float> blast = power -> List.of(ground, up[0]).forEach(on -> {
            Vec3 at = Vec3.atCenterOf(on.offset(8, 1, 0)), w = on == ground ? at : craft[0].logicalPose().transformPosition(at);
            level.explode(null, w.x, w.y, w.z, power, Level.ExplosionInteraction.TNT);
        });
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, List.of(ground, sky, row))).thenExecute(() -> {
            List.of(ground, sky).forEach(on -> level.setBlock(on.offset(5, 1, 1), Blocks.CHEST.defaultBlockState(), 3));
            craft[0] = HullWorldGameTests.assemble(level, sky, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(() -> {
            blast.accept(4F);
            setEnd(level, row.east(4), tail); // it sleeps while the next frame is there
            shoot(level, row.east(6));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, bare.apply(up[0]).isEmpty(), "torn in flight there are no cells for a cap at " + bare.apply(up[0]));
            blast.accept(2F);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, across(level, ground, 3, 9) == 0 && across(level, up[0], 3, 9) == 0 && across(level, row, 3, 7) == 0, "an end isn't open");
            assertTrue(helper, drawn(level, row).entrySet().stream().noneMatch(e -> e.getKey().getX() == 6 && e.getValue() > 0), "an end from before the next frame came is back");
            List.of(ground, up[0]).forEach(on -> click(level, on.east(4), true, Cover.Place.CAP));
            level.setBlock(row.east(6), AirframeGameTests.SPACER, 3);
        }).thenIdle(LAID).thenExecute(() -> {
            closed.accept(ground, "on the ground");
            closed.accept(up[0], "in flight");
            Vec3 place = craft[0].logicalPose().transformPosition(Vec3.atCenterOf(up[0].offset(ROCK)));
            rock[0] = BlockPos.containing(place);
            level.setBlock(rock[0], Blocks.FLOWER_POT.defaultBlockState(), 3); // a small one: a whole block may touch the hull, and pushes it away
            Vec3 by = Vec3.atCenterOf(rock[0]).subtract(place); // right on the rock: a little off, a new cell's weight moves the next place out of its way
            held[0] = new Vector3d(craft[0].logicalPose().position()).add(by.x, by.y, by.z);
            List.of(up[0], fresh).forEach(on -> setEnd(level, on.east(4), tail));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, CellBlock.isCell(level.getBlockState(fresh.offset(ROCK))) && level.isEmptyBlock(up[0].offset(ROCK)), "an end pulled out against a rock has a cell in it: on the ground " + level.getBlockState(fresh.offset(ROCK)) + ", in flight "
                    + level.getBlockState(up[0].offset(ROCK)) + ", " + craft[0].logicalPose().transformPositionInverse(Vec3.atCenterOf(rock[0])).subtract(Vec3.atCenterOf(up[0].offset(ROCK))) + " from the rock, " + craft[0].logicalPose().orientation());
            String[] told = Stream.of(1, 2).map(n -> HullGameTests.cover(HullGameTests.painter(level, up[0]).holds(AerospaceRegistry.AIRFRAME_COVER.get(), 9), up[0].east(2))).toArray(String[]::new);
            assertTrue(helper, told[1].endsWith("cover.already"), "what the world is in the way of counts as mended: " + List.of(told));
            level.setBlock(rock[0], Blocks.AIR.defaultBlockState(), 3);
            held[0] = null;
            setEnd(level, up[0].east(4), null);
        }).thenIdle(LAID).thenExecute(() -> {
            setEnd(level, up[0].east(4), tail);
        }).thenIdle(2 * LAID).thenExecute(() -> {
            ToDoubleFunction<BlockPos> end = on -> drawn(level, on).entrySet().stream().filter(e -> e.getKey().getX() >= 5).mapToDouble(Map.Entry::getValue).sum();
            assertTrue(helper, end.applyAsDouble(fresh) > 20 && Math.abs(end.applyAsDouble(fresh) - end.applyAsDouble(up[0])) < 0.1, "an end pulled out in flight has " + end.applyAsDouble(up[0]) + " square blocks of " + end.applyAsDouble(fresh));
            setEnd(level, up[0].east(4), null);
        }).thenIdle(2 * LAID).thenExecute(() -> {
            closed.accept(up[0], "in flight, its end taken back");
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], sky, Rotation.NONE, false);
            byHand(level, row.east(6));
        }).thenIdle(70 + LAID).thenExecute(() -> {
            closed.accept(sky, "landed");
            assertTrue(helper, across(level, row, 3, 7) > 11 && !HullGameTests.isWet(level, row.offset(2, 1, 0), 9), "a row shot through, mended and taken apart by hand is open: " + across(level, row, 3, 7));
        }).thenSucceed();
    }

    /** A new cover closes holes in flight as on the ground, also the same one as before; a frame that is swapped knows of the holes round it; one picked up with its data in creative brings none along; a new end pulled out of a torn one has none. */
    @GameTest(template = FIELD, timeoutTicks = 600)
    public static void holesGoWithTheirBody(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(6, 280, 12)), sky = ground.above(20), other = sky.above(20), tail = other.above(20), fresh = tail.above(20), hole = new BlockPos(5, 1, 2);
        List<BlockPos> all = List.of(ground, sky, other, tail);
        all.forEach(on -> HullGameTests.BODIES.getFirst().build(level, on));
        AirframeData d = HullGameTests.BODIES.getFirst().frames().get(0);
        new HullGameTests.Body("short", 5, Map.of(0, d, 4, d)).build(level, fresh);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        helper.onEachTick(() -> holdStill(level, craft, aboard));
        Map<BlockPos, Double> whole = new TreeMap<>();
        ItemStack picked = new ItemStack(AerospaceRegistry.AIRFRAME_ITEM.get());
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, all)).thenExecute(() -> {
            whole.putAll(drawn(level, ground));
            craft[0] = HullWorldGameTests.assemble(level, sky, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(() -> {
            List.of(ground, up[0]).forEach(on -> shoot(level, on.offset(hole)));
            BlockPos.betweenClosed(tail.offset(5, -2, -3), tail.offset(8, 5, 3)).forEach(p -> { // the whole last bay
                if (!level.getBlockState(p).isAir()) {
                    shoot(level, p);
                }
            });
        }).thenIdle(LAID).thenExecute(() -> {
            AirframeBlockEntity f = AirframeGameTests.at(level, ground.east(4)); // the only one with a share in the cell that was shot
            BlockState state = f.getBlockState();
            f.saveToItem(picked, level.registryAccess());
            CompoundTag tag = f.saveWithFullMetadata(level.registryAccess());
            tag.remove("Holes");
            byHand(level, ground.east(4));
            level.setBlock(ground.east(4), state, 3);
            AirframeGameTests.at(level, ground.east(4)).loadWithComponents(tag, level.registryAccess());
            Hull.layAnew(level, ground);
            level.setBlock(other.east(8), AirframeGameTests.SPACER, 3);
            for (BlockPos on : List.of(tail, fresh)) {
                if (on == tail) {
                    click(level, on.east(4), true, Cover.Place.CAP);
                }
                setEnd(level, on.east(4), new AirframeData.End(40, new Outline(40, 40, 10, 10, 4)));
            }
        }).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(ground.offset(hole)).isAir(), "with a frame swapped the hole is closed");
            ToDoubleFunction<BlockPos> end = on -> drawn(level, on).entrySet().stream().filter(e -> e.getKey().getX() >= 5).mapToDouble(Map.Entry::getValue).sum();
            assertTrue(helper, end.applyAsDouble(fresh) > 20 && Math.abs(end.applyAsDouble(fresh) - end.applyAsDouble(tail)) < 1e-6, "a new end has the old one's holes: " + end.applyAsDouble(tail) + " square blocks of " + end.applyAsDouble(fresh));
            WireGameTests.Clicker player = new WireGameTests.Clicker(level, other.offset(8, 1, 5));
            player.setGameMode(GameType.CREATIVE);
            player.setItemInHand(InteractionHand.MAIN_HAND, picked);
            player.click(other.east(8), Direction.SOUTH, Vec3.atCenterOf(other.east(8)), false);
            for (BlockPos on : List.of(ground, up[0])) {
                AirframeBlockEntity f = AirframeGameTests.at(level, on.east(8));
                f.setData(f.getData().withCover(null));
                WireGameTests.Clicker mender = new WireGameTests.Clicker(level, on.offset(8, 1, 5)).holds(AerospaceRegistry.AIRFRAME_COVER.get(), 1);
                mender.click(f.getBlockPos(), Direction.SOUTH, Vec3.atCenterOf(f.getBlockPos()), false);
            }
        }).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, AirframeGameTests.at(level, other.east(8)) != null && Math.abs(sum(whole) - sum(drawn(level, other))) < 1e-6, "a frame picked up brings a hole along");
            for (BlockPos on : List.of(ground, up[0])) {
                assertTrue(helper, same(whole, drawn(level, on)), "with a new cover" + (on == ground ? "" : " in flight") + ": " + sum(drawn(level, on)) + " square blocks of " + sum(whole));
            }
        }).thenSucceed();
    }

    /** The ground blown away under a hull is no hole in it: the floor that stood on it closes, but for the cells that were hit themselves. */
    @GameTest(template = FIELD, timeoutTicks = 400, batch = "hull_blast")
    public static void aCraterUnderAHullIsNoHole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos far = helper.absolutePos(new BlockPos(6, 180, 12)), near = far.above(20);
        List.of(far, near).forEach(on -> {
            BlockPos.betweenClosed(on.offset(-3, -4, -5), on.offset(11, -1, 7)).forEach(p -> level.setBlock(p, Blocks.DIRT.defaultBlockState(), 2));
            HullGameTests.BODIES.getFirst().build(level, on);
        });
        Map<BlockPos, Map<BlockPos, Double>> was = new HashMap<>();
        Map<BlockPos, Double> lost = new HashMap<>();
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, List.of(far, near))).thenExecute(() -> List.of(far, near).forEach(on -> {
            was.put(on, drawn(level, on));
            Vec3 at = Vec3.atCenterOf(on.offset(3, on == far ? -4 : -2, 3));
            level.explode(null, at.x, at.y, at.z, 3, Level.ExplosionInteraction.MOB);
            lost.put(on, was.get(on).entrySet().stream().filter(e -> !CellBlock.isCell(level.getBlockState(on.offset(e.getKey())))).mapToDouble(Map.Entry::getValue).sum());
        })).thenIdle(2 * LAID).thenExecute(() -> List.of(far, near).forEach(on -> {
            log("crater: %.2f square blocks, %.2f hit, %.2f left; ground under it %s", sum(was.get(on)), lost.get(on), sum(drawn(level, on)), level.getBlockState(on.offset(3, -1, 1)));
            double more = sum(was.get(on)) - lost.get(on) - sum(drawn(level, on)); // slivers of the skin's corner that ran through the dirt itself, right beside a hit
            assertTrue(helper, more > -1e-3 && more < (lost.get(on) > 0 ? 0.5 : 1e-3) && (lost.get(on) > 0 || !HullGameTests.isWet(level, on.offset(2, 1, 0), 9)), "a crater: " + sum(drawn(level, on)) + " square blocks of " + sum(was.get(on)) + ", " + lost.get(on) + " hit");
        })).thenSucceed();
    }

    /** A block of the row that a player has just replaced is shot like any other: both ends are open. */
    @GameTest(template = FIELD, timeoutTicks = 400, batch = "hull_blast")
    public static void aRowJustMendedIsShotAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos drill = helper.absolutePos(new BlockPos(6, 40, 12)), charge = drill.above(20);
        List<BlockPos> all = List.of(drill, charge);
        all.forEach(on -> HullGameTests.BODIES.getFirst().build(level, on));
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, all)).thenExecute(() -> all.forEach(on -> {
            byHand(level, on.east(6));
            level.setBlock(on.east(6), AirframeGameTests.SPACER, 3);
        })).thenIdle(LAID).thenExecute(() -> {
            BlockHelper.destroyBlock(level, drill.east(6), 1);
            level.explode(null, charge.getX() + 6.5, charge.getY() + 1.2, charge.getZ() + 0.5, 1, Level.ExplosionInteraction.TNT);
            assertTrue(helper, level.isEmptyBlock(charge.east(6)), "the charge did nothing");
        }).thenIdle(70 + LAID).thenExecute(() -> all.forEach(on -> assertTrue(helper, across(level, on, 3, 7) == 0 && HullGameTests.isWet(level, on.offset(2, 1, 0), 9), (on == drill ? "drilled" : "blown up") + ": " + across(level, on, 3, 7) + " square blocks across"))).thenSucceed();
    }

    /** What is cut loose in flight falls off, and doesn't come back when the rest lands. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void whatFallsOffStaysAway(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 220, 12));
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        helper.onEachTick(() -> holdStill(level, craft, aboard));
        List<BlockPos> island = List.of(new BlockPos(2, 3, 0), new BlockPos(3, 3, 0));
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, List.of(on))).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(() -> BlockPos.betweenClosedStream(1, 2, -2, 4, 3, 2).filter(p -> !island.contains(p) && CellBlock.isCell(level.getBlockState(up[0].offset(p)))).map(BlockPos::immutable).forEach(p -> shoot(level, up[0].offset(p)))).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, island.stream().allMatch(p -> level.isEmptyBlock(up[0].offset(p))), "nothing has fallen off");
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], on, Rotation.NONE, false);
        }).thenIdle(2 * LAID).thenExecute(() -> assertTrue(helper, island.stream().allMatch(p -> level.isEmptyBlock(on.offset(p))), "what fell off is back")).thenSucceed();
    }

    /** Hoops that go by what stands on the row stay as they are when a blast takes some of it, also once the body is a craft; mended, they go by it again. */
    @GameTest(template = FIELD, timeoutTicks = 400, batch = "hull_blast")
    public static void aBlastInTheCargoDoesNotShrinkTheHull(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 200, 12));
        AirframeData free = new AirframeData(AirframeData.DEFAULT.hoop(), false, null, null, Cover.CANVAS, null);
        BlockPos.betweenClosedStream(on.offset(5, 1, 0), on.offset(7, 2, 0)).forEach(p -> level.setBlock(p, Blocks.BARREL.defaultBlockState(), 3));
        new HullGameTests.Body("free", 9, Map.of(0, free, 4, free, 8, free)).build(level, on);
        List<Outline> was = new ArrayList<>();
        Supplier<List<Outline>> now = () -> IntStream.of(0, 4, 8).mapToObj(x -> AirframeGameTests.at(level, on.east(x)).getData().hoop()).toList();
        helper.startSequence().thenIdle(3 * LAID).thenWaitUntil(() -> laid(helper, level, List.of(on))).thenExecute(() -> {
            was.addAll(now.get());
            level.explode(null, on.getX() + 6.5, on.getY() + 3.6, on.getZ() + 0.5, 3, Level.ExplosionInteraction.TNT);
            assertTrue(helper, BlockPos.betweenClosedStream(on.offset(5, 2, 0), on.offset(7, 2, 0)).allMatch(level::isEmptyBlock), "the charge left cargo on top");
        }).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, now.get().equals(was), "the hoops went from " + was + " to " + now.get());
            assertTrue(helper, IntStream.of(0, 4, 8).mapToObj(x -> AirframeGameTests.at(level, on.east(x))).allMatch(f -> f.fitted(f.getData().withHoop(f.getData().hoop(), true)).equals(f.getData())), "asked to fit beside a hole they shrink");
            for (int x : new int[] {0, 4, 8}) {
                AirframeBlockEntity f = AirframeGameTests.at(level, on.east(x));
                f.setData(f.getData().withCover(null));
                new WireGameTests.Clicker(level, on.offset(x, 1, 5)).holds(AerospaceRegistry.AIRFRAME_COVER.get(), 1).click(f.getBlockPos(), Direction.SOUTH, Vec3.atCenterOf(f.getBlockPos()), false);
            }
        }).thenIdle(3 * LAID).thenExecute(() -> assertTrue(helper, now.get().getLast().height() < was.getLast().height() && !HullGameTests.isWet(level, on.offset(4, 1, 0), 9), "mended, the hoops are " + now.get())).thenSucceed();
    }

    /** A new cover while the craft lies on a rock that stands in the hole: no cell in the rock, which would throw the craft; it comes once the rock is gone, also if redstone dust beside planks in the wall has told of that empty place meanwhile. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHoleWithARockInItWaits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 240, 12)), hole = new BlockPos(6, 1, 2);
        HullGameTests.BODIES.getFirst().build(level, on);
        BlockPos.betweenClosed(on.offset(5, 0, 2), on.offset(7, 2, 2)).forEach(p -> {
            if (Math.abs(p.getX() - on.getX() - 6) + Math.abs(p.getY() - on.getY() - 1) == 2) {
                level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
        });
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null}, rock = {null};
        Vector3d[] held = {null};
        helper.onEachTick(() -> {
            holdStill(level, craft, aboard);
            if (held[0] != null) { // or the rock pushes it away
                SubLevelContainer.getContainer(level).physicsSystem().getPipeline().teleport(craft[0], held[0], craft[0].logicalPose().orientation());
            }
        });
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, List.of(on))).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
            shoot(level, up[0].offset(hole));
        }).thenIdle(LAID).thenExecute(() -> {
            rock[0] = BlockPos.containing(craft[0].logicalPose().transformPosition(Vec3.atCenterOf(up[0].offset(hole))));
            held[0] = new Vector3d(craft[0].logicalPose().position());
            level.setBlock(rock[0], Blocks.STONE.defaultBlockState(), 3);
            AirframeBlockEntity f = AirframeGameTests.at(level, up[0].east(8));
            f.setData(f.getData().withCover(null));
            new WireGameTests.Clicker(level, up[0].offset(8, 1, 5)).holds(AerospaceRegistry.AIRFRAME_COVER.get(), 1).click(f.getBlockPos(), Direction.SOUTH, Vec3.atCenterOf(f.getBlockPos()), false);
        }).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, level.isEmptyBlock(up[0].offset(hole)), "there is a cell in the rock");
            assertTrue(helper, Direction.stream().map(up[0].offset(hole)::relative).anyMatch(p -> level.getBlockEntity(p) instanceof CellBlockEntity c && c.pieces().skins().stream().anyMatch(Pieces.Skin::isTaken)), "no cell beside the hole draws the planks' skin");
            level.updateNeighborsAt(up[0].offset(hole), Blocks.REDSTONE_WIRE);
            held[0] = null;
            level.setBlock(rock[0], Blocks.AIR.defaultBlockState(), 3);
        }).thenIdle(2 * LAID).thenExecute(() -> assertTrue(helper, CellBlock.isCell(level.getBlockState(up[0].offset(hole))), "off the rock the hole is still there")).thenSucceed();
    }

    /** Create's own drills: one in front of the wall leaves a hole in it, also where planks stood in it, one over the row two open ends. */
    @GameTest(template = FIELD, timeoutTicks = 900)
    public static void aDrillLeavesItsHole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 200, 12)), wall = on.offset(1, 1, 2), planks = on.offset(3, 1, 2), row = on.east(6);
        HullGameTests.BODIES.getFirst().build(level, on);
        level.setBlock(planks, Blocks.OAK_PLANKS.defaultBlockState(), 3);
        helper.onEachTick(() -> { // or it would drill away a cell that is set there
            if (level.isEmptyBlock(planks)) {
                level.removeBlock(planks.south(2), false);
            }
        });
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, List.of(on))).thenExecute(() -> {
            for (BlockPos p : List.of(wall, planks)) {
                level.setBlock(p.south(), AllBlocks.MECHANICAL_DRILL.getDefaultState().setValue(BlockStateProperties.FACING, Direction.NORTH), 3);
                level.setBlock(p.south(2), AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.NORTH), 3);
            }
            level.setBlock(row.above(), AllBlocks.MECHANICAL_DRILL.getDefaultState().setValue(BlockStateProperties.FACING, Direction.DOWN), 3);
            level.setBlock(row.above(2), AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(BlockStateProperties.FACING, Direction.DOWN), 3);
        }).thenWaitUntil(() -> assertTrue(helper, Stream.of(wall, planks, row).allMatch(level::isEmptyBlock), "still drilling: " + Stream.of(wall, planks, row).map(level::getBlockState).toList())).thenIdle(70 + LAID).thenExecute(() -> {
            assertTrue(helper, level.isEmptyBlock(wall) && level.isEmptyBlock(planks), "in the holes there is " + level.getBlockState(wall) + " and " + level.getBlockState(planks));
            assertTrue(helper, across(level, on, 3, 7) == 0 && HullGameTests.isWet(level, on.offset(2, 1, 0), 9), "the ends are closed: " + across(level, on, 3, 7));
        }).thenSucceed();
    }

    /** A copy of a shot body that is turned or mirrored has its holes in the same places. A floor that stood over the ground and was shot in flight is open also where it lands over air, right under the row, too, and when it takes off from there. A frame that is shot behind planks leaves an open end. */
    @GameTest(template = FIELD, timeoutTicks = 600)
    public static void holesAreWhereTheyWere(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 40, 12)), floor = on.above(20), planks = floor.above(20), from = on.offset(-4, -3, -4);
        BlockPos.betweenClosed(floor.offset(-2, -1, -4), floor.offset(10, -1, 4)).forEach(p -> level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2));
        List.of(on, floor, planks).forEach(b -> HullGameTests.BODIES.getFirst().build(level, b));
        level.setBlock(planks.east(7), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        helper.onEachTick(() -> holdStill(level, craft, aboard));
        List<BlockPos> shot = List.of(new BlockPos(6, 1, 2), new BlockPos(1, 2, -2), new BlockPos(3, 3, 1)), later = List.of(new BlockPos(6, 2, 2)), under = List.of(new BlockPos(6, 0, 1), new BlockPos(6, 0, -1), new BlockPos(1, 0, 1), new BlockPos(3, 0, 1));
        later.forEach(p -> level.setBlock(on.offset(p), Blocks.OAK_PLANKS.defaultBlockState(), 3));
        Map<BlockPos, StructurePlaceSettings> copies = new LinkedHashMap<>();
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> laid(helper, level, List.of(on, floor, planks))).thenExecute(() -> {
            shot.forEach(p -> shoot(level, on.offset(p)));
            shoot(level, planks.east(8));
            craft[0] = HullWorldGameTests.assemble(level, floor, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
            BlockPos.betweenClosed(floor.offset(-2, -1, -4), floor.offset(10, -1, 4)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2));
        }).thenIdle(LAID).thenExecute(() -> {
            under.forEach(p -> {
                assertTrue(helper, CellBlock.isCell(level.getBlockState(up[0].offset(p))), "the floor isn't at " + p);
                shoot(level, up[0].offset(p));
            });
            StructureTemplate t = new StructureTemplate();
            t.fillFromWorld(level, from, new Vec3i(16, 10, 9), false, Blocks.AIR);
            later.forEach(p -> byHand(level, on.offset(p))); // beside a hole, but from a while ago
            for (Mirror m : List.of(Mirror.NONE, Mirror.FRONT_BACK)) {
                for (Rotation r : List.of(Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180)) {
                    StructurePlaceSettings how = new StructurePlaceSettings().setMirror(m).setRotation(r);
                    BlockPos to = helper.absolutePos(new BlockPos(12, 120 + 15 * copies.size(), 12));
                    t.placeInWorld(level, to, to, how, level.random, 2);
                    copies.put(to, how);
                }
            }
        }).thenIdle(LAID).thenExecute(() -> {
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], floor, Rotation.NONE, false);
        }).thenIdle(70 + LAID).thenExecute(() -> {
            assertTrue(helper, Stream.of(-1, 0, 1).allMatch(z -> level.isEmptyBlock(floor.offset(6, -1, z))) && under.stream().allMatch(p -> level.isEmptyBlock(floor.offset(p))), "landed the floor is closed");
            assertTrue(helper, CellBlock.isCell(level.getBlockState(floor.offset(2, -1, 1))), "between two holes beside the row there is a third one");
            assertTrue(helper, HullGameTests.isWet(level, planks.offset(2, 1, 0), 9), "the end behind the planks is closed");
            Set<BlockPos> cells = new HashSet<>(drawn(level, on).keySet());
            assertTrue(helper, cells.containsAll(later), "planks that went a while after the cell beside them left a hole");
            later.forEach(cells::remove);
            copies.forEach((to, how) -> {
                UnaryOperator<BlockPos> at = p -> StructureTemplate.calculateRelativePosition(how, on.offset(p).subtract(from)).offset(to);
                assertTrue(helper, shot.stream().noneMatch(p -> CellBlock.isCell(level.getBlockState(at.apply(p)))) && cells.stream().allMatch(p -> CellBlock.isCell(level.getBlockState(at.apply(p)))), how.getMirror() + " " + how.getRotation() + ": the holes are elsewhere");
            });
            craft[0] = HullWorldGameTests.assemble(level, floor, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(2 * LAID).thenExecute(() -> assertTrue(helper, Stream.of(-1, 0, 1).noneMatch(z -> CellBlock.isCell(level.getBlockState(up[0].offset(6, -1, z)))) && under.stream().noneMatch(p -> CellBlock.isCell(level.getBlockState(up[0].offset(p)))),
                "taken off again the floor is closed: " + Stream.of(-1, 0, 1).map(z -> level.getBlockState(up[0].offset(6, -1, z))).toList())).thenSucceed();
    }

    private static boolean same(Map<BlockPos, Double> a, Map<BlockPos, Double> b) {
        return a.keySet().equals(b.keySet()) && a.keySet().stream().allMatch(p -> Math.abs(a.get(p) - b.get(p)) < 1e-6);
    }

    /** Whatever cell a body loses, no other draws its skin, on the ground and in flight, over ground of every height that is gone since; turned on again it has them all back. */
    @GameTest(template = FIELD, timeoutTicks = 1200, batch = "hull_holes")
    public static void whateverIsShotAwayStaysAway(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(6, 40, 12));
        List<ServerSubLevel> crafts = new ArrayList<>();
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        List<BlockPos> firsts = new ArrayList<>(), grounds = new ArrayList<>();
        List<HullGameTests.Body> bodies = HullGameTests.BODIES;
        for (int n = 0; n < 2 * bodies.size(); n++) {
            BlockPos on = home.above(14 * n);
            boolean stepped = n >= bodies.size();
            for (BlockPos p : BlockPos.betweenClosed(on.offset(-3, -4, -4), on.offset(11, 0, 4))) { // a step of two beside the row
                if (stepped && (p.getY() < on.getY() - 2 || p.getX() < on.getX() + 3 && (p.getY() < on.getY() || p.getZ() != on.getZ()))) {
                    level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2);
                }
            }
            bodies.get(n % bodies.size()).build(level, on);
            grounds.add(on);
        }
        helper.onEachTick(() -> {
            aboard.forEach(f -> AirframeGameTests.tick(level, f));
            crafts.forEach(c -> HullWorldGameTests.fly(c, new Vector3d(), new Vector3d()));
        });
        List<Map<BlockPos, Double>> was = new ArrayList<>();
        List<Set<BlockPos>> shot = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        Runnable shootAll = () -> {
            was.clear();
            shot.clear();
            for (BlockPos on : firsts.isEmpty() ? grounds : firsts) {
                was.add(drawn(level, on));
                Set<BlockPos> some = new HashSet<>();
                int k = was.size();
                for (BlockPos p : was.getLast().keySet()) {
                    if (k++ % 7 == 0) {
                        some.add(p);
                    }
                }
                shot.add(some);
                some.forEach(p -> shoot(level, on.offset(p)));
            }
        };
        Consumer<String> compare = where -> {
            for (int n = 0; n < shot.size(); n++) {
                BlockPos on = (firsts.isEmpty() ? grounds : firsts).get(n);
                Map<BlockPos, Double> now = drawn(level, on), then = was.get(n);
                Set<BlockPos> gone = shot.get(n);
                double left = then.entrySet().stream().filter(e -> !gone.contains(e.getKey())).mapToDouble(Map.Entry::getValue).sum();
                int back = (int) shot.get(n).stream().filter(now::containsKey).count();
                log("%s, %s%s: %d of %d cells shot, %d are back; %.2f square blocks drawn, %.2f to be", where, bodies.get(n % bodies.size()).name(), n < bodies.size() ? "" : " on a step", shot.get(n).size(), then.size(), back, sum(now), left);
                if (back > 0 || Math.abs(sum(now) - left) > 1e-3) {
                    wrong.add(where + ", " + bodies.get(n % bodies.size()).name() + (n < bodies.size() ? "" : " on a step"));
                }
            }
        };
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> grounds.forEach(on -> assertTrue(helper, !HullGameTests.cells(level, on, 9, Direction.EAST).isEmpty(), "not laid yet"))).thenExecute(shootAll).thenIdle(LAID)
                .thenExecute(() -> compare.accept("on the ground")).thenExecute(() -> {
            grounds.forEach(on -> Hull.turn(level, AirframeGameTests.at(level, on), true));
            for (int n = 0; n < grounds.size(); n++) {
                if (!same(was.get(n), drawn(level, grounds.get(n)))) {
                    wrong.add("turned on again, " + bodies.get(n % bodies.size()).name());
                }
            }
            for (BlockPos on : grounds) {
                List<AirframeBlockEntity> own = new ArrayList<>();
                ServerSubLevel craft = HullWorldGameTests.assemble(level, on, 9, own);
                crafts.add(craft);
                aboard.addAll(own);
                firsts.add(own.getFirst().getBlockPos());
            }
            SableConfig.SUB_LEVEL_SPLITTING.set(false); // it takes a craft that lost many blocks at once for parted where it isn't
            grounds.forEach(on -> BlockPos.betweenClosed(on.offset(-3, -4, -4), on.offset(11, 0, 4)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2))); // as good as flown away
        }).thenIdle(LAID).thenExecute(shootAll).thenIdle(LAID).thenExecute(() -> {
            SableConfig.SUB_LEVEL_SPLITTING.set(true);
            compare.accept("in flight");
            assertTrue(helper, wrong.isEmpty(), "not as it should be: " + wrong);
        }).thenSucceed();
    }
}
