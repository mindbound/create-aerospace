package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.behaviour.display.DisplayTarget;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext;
import com.simibubi.create.foundation.utility.BlockHelper;
import dev.mccastle91.createcontrolling.compat.create.ConsoleDisplayTarget;
import dev.mccastle91.createcontrolling.compat.create.contraption.MovingConsole;
import dev.mccastle91.createcontrolling.panel.ConsoleShape;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.element.DisplayBoardElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElements;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.PanelLight;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.PilotPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Cockpit plates: where a click puts one, and that each keeps its side of the block, its design and its way ahead whatever happens to the block. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlateGameTests {

    private static final String EMPTY = "empty", FIELD = "panel_field";
    private static final List<Direction> ALL = List.of(Direction.values()), LEVEL = Direction.Plane.HORIZONTAL.stream().toList();

    private PlateGameTests() {}

    // ---- plates, told by the switch each carries at a place of its own ------------------------------------------------

    /** @param mark where its switch is, -1: it has none */
    private record Plate(int slot, Direction side, Direction ahead, float mark) {
        Plate turned(UnaryOperator<Direction> by) {
            return new Plate(slot, by.apply(side), by.apply(ahead), mark);
        }
    }

    /** By a table of its own, not the block's. */
    static BlockState state(Direction side, Direction ahead) {
        BlockState s = AerospaceRegistry.COCKPIT_PLATE.get().defaultBlockState().setValue(PlateBlock.AHEAD, ahead);
        return side == Direction.DOWN ? s.setValue(PanelBlock.FACE, AttachFace.FLOOR).setValue(PanelBlock.FACING, ahead)
                : side == Direction.UP ? s.setValue(PanelBlock.FACE, AttachFace.CEILING).setValue(PanelBlock.FACING, ahead)
                : s.setValue(PanelBlock.FACE, AttachFace.WALL).setValue(PanelBlock.FACING, side.getOpposite());
    }

    private static boolean is(BlockState got, Direction side, Direction ahead) {
        BlockState want = state(side, ahead);
        return List.of(PanelBlock.FACE, PanelBlock.FACING, PlateBlock.AHEAD).stream().allMatch(p -> got.getValue(p).equals(want.getValue(p)));
    }

    private static Direction side(BlockState s) {
        return switch (s.getValue(PanelBlock.FACE)) {
            case FLOOR -> Direction.DOWN;
            case CEILING -> Direction.UP;
            case WALL -> s.getValue(PanelBlock.FACING).getOpposite();
        };
    }

    private static PlateBlockEntity at(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PlateBlockEntity p ? p : null;
    }

    private static List<Plate> plates(@Nullable PlateBlockEntity block) {
        return block == null ? List.of() : block.consoles().stream().map(c -> new Plate(c.slot(), side(c.getBlockState()), c.getBlockState().getValue(PlateBlock.AHEAD), mark(c)))
                .sorted(Comparator.comparingInt(Plate::slot)).toList();
    }

    private static float mark(PanelBlockEntity c) {
        return c.getLayout().elements().stream().findFirst().map(PanelElement::x).orElse(-1F);
    }

    private static void mark(PanelBlockEntity c, float x) {
        put(c, x, 6);
    }

    private static PanelElement put(PanelBlockEntity c, float x, float y) {
        PanelElement e = PanelElements.TOGGLE_SWITCH.create();
        e.setPos(x, y);
        if (!c.getLayout().addElement(e)) {
            throw new IllegalStateException("no room at " + x + ", " + y);
        }
        c.markLayoutChanged();
        return e;
    }

    /** A block with plates on these sides, in this order, each marked. */
    private static List<Plate> build(ServerLevel level, BlockPos pos, Direction ahead, Direction... sides) {
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(pos, state(sides[0], ahead), 3);
        PlateBlockEntity block = Objects.requireNonNull(at(level, pos));
        mark(block, 3);
        for (int k = 1; k < sides.length; k++) {
            mark(Objects.requireNonNull(block.addPiece(state(sides[k], ahead))), 3 + 2 * k);
        }
        PanelBlock.refreshConnections(level, pos);
        return IntStream.range(0, sides.length).mapToObj(k -> new Plate(k + 1, sides[k], ahead, 3 + 2 * k)).toList();
    }

    private static FakePlayer player(ServerLevel level) {
        FakePlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "pilot"));
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static ItemStack stack(int count) {
        return new ItemStack(AerospaceRegistry.COCKPIT_PLATE_ITEM.get(), count);
    }

    // ---- clicks ------------------------------------------------------------------------------------------------------

    /** A place in a block: so far from its middle toward two sides. */
    private static Vec3 toward(Direction a, double by, Direction b, double more) {
        return new Vec3(0.5, 0.5, 0.5).add(Vec3.atLowerCornerOf(a.getNormal()).scale(by)).add(Vec3.atLowerCornerOf(b.getNormal()).scale(more));
    }

    private static BlockHitResult hit(BlockPos pos, Vec3 in, Direction face) {
        return new BlockHitResult(Vec3.atLowerCornerOf(pos).add(in), face, pos, false);
    }

    private static PlateBlock.Place click(FakePlayer player, ItemStack stack, BlockHitResult hit) {
        return PlateBlock.at(new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit));
    }

    private static List<Direction> beside(Direction side) {
        return ALL.stream().filter(d -> d.getAxis() != side.getAxis()).toList();
    }

    /** From inside a block on the nearest edge, from a solid block beside on that side, over the rim on in the next block, against a back as on any wall. A side that is taken, or a fifth plate: nowhere. */
    @GameTest(template = FIELD)
    public static void aClickSaysWhereAPlateGoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(8, 3, 8));
        FakePlayer player = player(level);
        ItemStack stack = stack(1);
        for (Direction ahead : LEVEL) {
            for (Direction on : ALL) {
                for (Direction edge : beside(on)) {
                    build(level, pos, ahead, on);
                    BlockHitResult inside = hit(pos, toward(on, 0.375, edge, 0.3), on.getOpposite());
                    PlateBlock.Place place = click(player, stack, inside);
                    String what = "on " + on + ", ahead " + ahead + ", at the edge " + edge;
                    assertTrue(helper, place != null && place.pos().equals(pos) && is(place.state(), edge, ahead) && !place.covers(), what + ": " + place);
                    level.setBlock(pos.relative(edge), Blocks.STONE.defaultBlockState(), 3);
                    PlateBlock.Place wall = click(player, stack, hit(pos.relative(edge), toward(edge, -0.5, on, 0.1), edge.getOpposite()));
                    assertTrue(helper, place.equals(wall), what + " from the block beside: " + wall);
                    level.setBlock(pos.relative(edge), Blocks.AIR.defaultBlockState(), 3);

                    BlockHitResult rim = hit(pos, toward(on, 0.45, edge, 0.5), edge);
                    place = click(player, stack, rim);
                    assertTrue(helper, place != null && place.pos().equals(pos.relative(edge)) && is(place.state(), on, ahead), what + ", over the rim: " + place);
                    build(level, pos.relative(edge), ahead, edge);
                    place = click(player, stack, rim);
                    assertTrue(helper, place != null && place.pos().equals(pos.relative(edge)) && is(place.state(), on, ahead), what + ", over the rim into a block with plates: " + place);
                    at(level, pos.relative(edge)).addPiece(state(on, ahead));
                    assertTrue(helper, click(player, stack, rim) == null, what + ", over the rim where one is");
                    level.setBlock(pos.relative(edge), Blocks.AIR.defaultBlockState(), 3);

                    at(level, pos).addPiece(state(edge, ahead));
                    assertTrue(helper, click(player, stack, inside) == null, what + " there is one already");
                    place = click(player, stack, hit(pos, toward(edge, 0.5, on, 0.2), edge));
                    assertTrue(helper, place != null && place.pos().equals(pos.relative(edge)) && side(place.state()) == edge.getOpposite(), what + ", on that one's back: " + place);
                    assertTrue(helper, place.equals(click(player, stack, hit(pos, toward(edge, 0.5, on, 0.45), edge))), what + ", on that one's back where the first one ends: " + click(player, stack, hit(pos, toward(edge, 0.5, on, 0.45), edge)));
                }
            }
        }
        build(level, pos, Direction.NORTH, Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.WEST);
        assertTrue(helper, click(player, stack, hit(pos, toward(Direction.NORTH, 0.375, Direction.UP, 0.3), Direction.SOUTH)) == null, "a fifth plate");
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);

        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        for (Direction look : LEVEL) {
            player.setYRot(look.toYRot());
            assertTrue(helper, is(click(player, stack, hit(pos.below(), toward(Direction.UP, 0.5, look, 0.1), Direction.UP)).state(), Direction.DOWN, look), "the first one on a floor, looking " + look);
            assertTrue(helper, is(click(player, stack, hit(pos.below(), toward(look, -0.5, Direction.UP, 0.1), look.getOpposite())).state(), look, look), "the first one on a wall, looking " + look);
        }
        level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), 3);
        helper.succeed();
    }

    /** Which plate a place in a block belongs to: the one it lies on, or whose part it is on, also where that part is nearer to another plate. */
    @GameTest(template = EMPTY)
    public static void aPlaceBelongsToItsPlate(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 1, 0));
        for (Direction ahead : LEVEL) {
            Direction[] sides = {Direction.DOWN, ahead, ahead.getClockWise(), ahead.getCounterClockWise()};
            build(level, pos, ahead, sides);
            PlateBlockEntity block = at(level, pos);
            for (Direction s : sides) {
                for (Direction t : beside(s)) {
                    for (double far : new double[] {0, 0.2, 0.37, 0.45}) { // the last on its back, where the next one ends
                        PanelBlockEntity got = block.consoleAt(toward(s, far == 0.45 ? 0.5 : 0.375, t, far));
                        assertTrue(helper, side(got.getBlockState()) == s, "ahead " + ahead + ", " + far + " from the middle of the one on " + s + " toward " + t + ": " + got.getBlockState());
                    }
                }
            }
            PanelBlockEntity floor = block.piece(1);
            floor.getLayout().elements().stream().toList().forEach(e -> floor.getLayout().removeElement(e.id()));
            PanelElement lever = PanelElements.T_LEVER.create();
            lever.setPos(10, 6);
            floor.getLayout().addElement(lever);
            floor.markLayoutChanged();
            Vec3 top = PanelFaceGeometry.of(floor.getBlockState(), floor.shape()).point(13.9, 8, lever.reach() - 0.1);
            assertTrue(helper, block.consoleAt(top) == floor, "the top of a lever beside another plate, ahead " + ahead);
            // a stick and pedals, which a crosshair meets above the box they are in for Control Panels
            floor.getLayout().removeElement(lever.id());
            PanelElement stick = PilotPart.kind(FittingsBlockEntity.Device.STICK).create(), pedals = PilotPart.kind(FittingsBlockEntity.Device.PEDALS).create();
            stick.setPos(6, 8);
            pedals.setPos(3, 2);
            floor.getLayout().addElement(stick);
            floor.getLayout().addElement(pedals);
            floor.markLayoutChanged();
            PanelFaceGeometry face = PanelFaceGeometry.of(floor.getBlockState(), floor.shape());
            assertTrue(helper, block.consoleAt(face.point(8, 11, 7)) == floor && block.consoleAt(face.point(8, 10, 8)) == floor, "a stick's grip, ahead " + ahead);
            assertTrue(helper, block.consoleAt(face.point(4, 4.5F, 4.5F)) == floor && block.consoleAt(face.point(12, 4.5F, 4.5F)) == floor, "a pedal, ahead " + ahead);
        }
        helper.succeed();
    }

    /** A plate that would lie over a part of another, or under one with a part of its own there, isn't put. */
    @GameTest(template = EMPTY)
    public static void noPlateGoesOverAPart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 1, 0));
        FakePlayer player = player(level);
        int over = 0, under = 0;
        for (Direction on : ALL) {
            for (Direction edge : beside(on)) {
                for (float[] at : new float[][] {{7, 1.5F}, {7, 11.5F}, {1.5F, 6}, {12.5F, 6}, {2, 2}, {12, 11}}) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(pos, state(on, Direction.EAST), 3);
                    PanelElement part = put(at(level, pos), at[0], at[1]);
                    boolean covers = isNear(at(level, pos), part, edge);
                    PlateBlock.Place place = click(player, stack(1), hit(pos, toward(on, 0.375, edge, 0.3), on.getOpposite()));
                    assertTrue(helper, place != null && place.covers() == covers, "over a part at " + at[0] + ", " + at[1] + " of the one on " + on + " at " + edge + ": " + place);
                    over += covers ? 1 : 0;

                    PlateBlockEntity made = (PlateBlockEntity) Objects.requireNonNull(((PlateBlock) AerospaceRegistry.COCKPIT_PLATE.get()).newBlockEntity(pos, state(edge, Direction.EAST)));
                    made.setLevel(level);
                    part = put(made, at[0], at[1]);
                    ItemStack stack = stack(1);
                    made.writeToItem(stack);
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(pos, state(on, Direction.EAST), 3);
                    place = click(player, stack, hit(pos, toward(on, 0.375, edge, 0.3), on.getOpposite()));
                    under += isNear(made, part, on) ? 1 : 0;
                    assertTrue(helper, place != null && place.covers() == isNear(made, part, on), "with a part of its own at " + at[0] + ", " + at[1] + ", on " + edge + " of the one on " + on + ": " + place);
                }
            }
        }
        assertTrue(helper, over == 24 && under == 24, "too near: " + over + " and " + under + " of the positions, not one at each edge");

        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(pos, state(Direction.DOWN, Direction.NORTH), 3);
        put(at(level, pos), 7, 1.5F);
        ItemStack stack = stack(1);
        player.setPos(Vec3.atCenterOf(pos).add(0, 1, 2));
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        for (Direction edge : LEVEL) { // the part is at one of them
            player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit(pos, toward(Direction.DOWN, 0.375, edge, 0.3), Direction.UP));
            boolean near = isNear(at(level, pos), at(level, pos).getLayout().elements().iterator().next(), edge);
            assertTrue(helper, at(level, pos).has(edge) != near && stack.getCount() == (near ? 1 : 0), "clicked at the edge " + edge + ": " + plates(at(level, pos)) + ", left " + stack.getCount());
            stack.setCount(1);
        }
        helper.succeed();
    }

    // the positions above are half a pixel, the least there is, too near to one side, or just clear of all
    private static boolean isNear(PanelBlockEntity c, PanelElement e, Direction side) {
        PanelFaceGeometry face = PanelFaceGeometry.of(c.getBlockState(), c.shape());
        double nearest = 1;
        for (float[] k : new float[][] {{0, 0}, {1, 0}, {0, 1}, {1, 1}}) {
            Vec3 p = face.point(e.x() + k[0] * e.width(), e.y() + k[1] * e.depth(), 0).subtract(0.5, 0.5, 0.5);
            nearest = Math.min(nearest, 0.5 - p.dot(Vec3.atLowerCornerOf(side.getNormal())));
        }
        return nearest < 1.95 / 16;
    }

    /** One item, its design along, and no switch is worked, whether the click puts a plate or not. Not for who may not build, not where someone stands, not where a claim says no. */
    @GameTest(template = FIELD)
    public static void aPlateInHandIsPut(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(8, 3, 8));
        FakePlayer player = player(level);
        player.setPos(Vec3.atCenterOf(pos).add(0, 1, 2));
        level.setBlock(pos, state(Direction.DOWN, Direction.NORTH), 3);
        PlateBlockEntity block = at(level, pos);
        PanelElement part = put(block, 7, 2.5F);
        PlateBlockEntity made = (PlateBlockEntity) Objects.requireNonNull(AerospaceRegistry.COCKPIT_PLATE.get().newBlockEntity(pos, state(Direction.DOWN, Direction.NORTH)));
        made.setLevel(level);
        mark(made, 9);
        ItemStack stack = stack(3);
        made.writeToItem(stack);
        Vec3 on = PanelFaceGeometry.of(block.getBlockState(), block.shape()).point(8, 4, part.reach());
        BlockHitResult hit = hit(pos, on, Direction.UP);
        Consumer<BlockEvent.EntityPlaceEvent> claim = e -> {
            if (e.getPos().equals(pos)) {
                e.setCanceled(true);
            }
        };
        record Try(String who, boolean puts, Runnable before, Runnable after) {}
        var pig = Objects.requireNonNull(EntityType.PIG.create(level));
        pig.setPos(Vec3.atBottomCenterOf(pos).add(0, 0.2, -0.4));
        for (Try t : List.of(new Try("one who may not build", false, () -> player.getAbilities().mayBuild = false, () -> player.getAbilities().mayBuild = true),
                new Try("someone, a pig in the way", false, () -> level.addFreshEntity(pig), pig::discard),
                new Try("someone on another's claim", false, () -> NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim), () -> NeoForge.EVENT_BUS.unregister(claim)),
                new Try("a player", true, () -> {}, () -> {}),
                new Try("a player again", false, () -> {}, () -> {}))) {
            int plates = block.consoles().size(), held = stack.getCount();
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            t.before.run();
            player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit);
            t.after.run();
            assertTrue(helper, block.consoles().size() - plates == (t.puts ? 1 : 0) && held - stack.getCount() == (t.puts ? 1 : 0), t.who + " put " + (block.consoles().size() - plates) + ", used " + (held - stack.getCount()));
            assertTrue(helper, part.transmittedStrength() == 0 && block.getLayout().elements().size() == 1, t.who + " worked the switch");
        }
        assertTrue(helper, plates(block).get(1).equals(new Plate(2, Direction.NORTH, Direction.NORTH, 9)), "it was put as " + plates(block));
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, stack);
        for (Vec3 in : List.of(toward(Direction.DOWN, 0.375, Direction.EAST, 0.4), toward(Direction.DOWN, 0.45, Direction.EAST, 0.5))) { // nothing is outlined for the other hand
            player.gameMode.useItemOn(player, level, stack, InteractionHand.OFF_HAND, hit(pos, in, in.x == 1 ? Direction.EAST : Direction.UP));
        }
        assertTrue(helper, block.consoles().size() == 2 && level.getBlockState(pos.east()).isAir() && stack.getCount() == 2, "the other hand put one: " + plates(block) + ", beside it " + level.getBlockState(pos.east()));
        player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
        assertTrue(helper, block.getLayout().elements().iterator().next().transmittedStrength() > 0, "an empty hand doesn't work the switch");
        helper.succeed();
    }

    // ---- kept --------------------------------------------------------------------------------------------------------

    private static final List<List<Integer>> SETS = List.of(List.of(0, 1, 2, 3), List.of(1, 0, 3), List.of(3, 5, 1, 4), List.of(4, 2, 0), List.of(5, 2), List.of(2, 4, 1, 3));

    /** Of a pilot who looks ahead: the floor, what is in front, to the right, to the left, behind, overhead. */
    private static Direction[] sides(Direction ahead, List<Integer> which) {
        Direction[] all = {Direction.DOWN, ahead, ahead.getClockWise(), ahead.getCounterClockWise(), ahead.getOpposite(), Direction.UP};
        return which.stream().map(k -> all[k]).toArray(Direction[]::new);
    }

    /** Saved and loaded, sent to the client, turned and mirrored, before loading and in place. */
    @GameTest(template = EMPTY)
    public static void platesKeepTheirSides(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 1, 0));
        for (Direction ahead : LEVEL) {
            for (List<Integer> set : SETS) {
                List<Plate> built = build(level, pos, ahead, sides(ahead, set));
                assertTrue(helper, plates(at(level, pos)).equals(built), "built " + built + ", there " + plates(at(level, pos)));
                CompoundTag saved = at(level, pos).saveWithoutMetadata(level.registryAccess()), sent = at(level, pos).getUpdateTag(level.registryAccess());
                for (Mirror mirror : Mirror.values()) {
                    for (Rotation turn : Rotation.values()) {
                        String what = "ahead " + ahead + ", " + set + ", " + mirror + ", " + turn;
                        List<Plate> want = built.stream().map(p -> p.turned(mirror::mirror).turned(turn::rotate)).toList();
                        BlockState first = level.getBlockState(pos).mirror(mirror).rotate(turn), joined = level.getBlockState(pos).setValue(PanelBlock.CONNECT_N, true);
                        assertTrue(helper, joined.mirror(mirror).rotate(turn).equals(((PlateBlock) first.getBlock()).transform(joined, new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, turn, mirror))), what + ", as Create turns it");
                        for (CompoundTag tag : List.of(saved, sent)) {
                            PlateBlockEntity loaded = new PlateBlockEntity(pos, first);
                            loaded.loadWithComponents(tag, level.registryAccess());
                            assertTrue(helper, plates(loaded).equals(want), what + (tag == saved ? ", loaded: " : ", sent: ") + plates(loaded));
                            loaded.loadWithComponents(tag, level.registryAccess());
                            assertTrue(helper, plates(loaded).equals(want), what + ", loaded twice: " + plates(loaded));
                        }
                        build(level, pos, ahead, sides(ahead, set));
                        level.setBlock(pos, first, 3);
                        assertTrue(helper, plates(at(level, pos)).equals(want), what + ", in place: " + plates(at(level, pos)));
                        build(level, pos, ahead, sides(ahead, set));
                    }
                }
            }
        }
        helper.succeed();
    }

    /** One put into a block that was mirrored goes with the others from then on. */
    @GameTest(template = EMPTY)
    public static void aMirroredBlockTakesMorePlates(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 1, 0));
        build(level, pos, Direction.NORTH, Direction.DOWN, Direction.WEST);
        level.setBlock(pos, level.getBlockState(pos).mirror(Mirror.FRONT_BACK), 3);
        PlateBlock.Place place = click(player(level), stack(1), hit(pos, toward(Direction.DOWN, 0.375, Direction.NORTH, 0.3), Direction.UP));
        mark(Objects.requireNonNull(at(level, pos).addPiece(place.state())), 9);
        List<Plate> all = List.of(new Plate(1, Direction.DOWN, Direction.NORTH, 3), new Plate(2, Direction.EAST, Direction.NORTH, 5), new Plate(3, Direction.NORTH, Direction.NORTH, 9));
        assertTrue(helper, plates(at(level, pos)).equals(all), "there are " + plates(at(level, pos)));
        for (Mirror mirror : Mirror.values()) {
            PlateBlockEntity loaded = new PlateBlockEntity(pos, level.getBlockState(pos).mirror(mirror));
            loaded.loadWithComponents(at(level, pos).saveWithoutMetadata(level.registryAccess()), level.registryAccess());
            assertTrue(helper, plates(loaded).equals(all.stream().map(p -> p.turned(mirror::mirror)).toList()), "mirrored " + mirror + ": " + plates(loaded));
        }
        PanelBlock.takePiece(level, pos, at(level, pos));
        PanelBlock.takePiece(level, pos, at(level, pos));
        assertTrue(helper, plates(at(level, pos)).equals(all.subList(2, 3)) && level.getBlockState(pos).getValue(PanelBlock.MIRRORED), "two taken off: " + plates(at(level, pos)) + ", " + level.getBlockState(pos));
        helper.succeed();
    }

    /** One after another, the first one first or last: the others stay as they are, and what is taken carries its design. Broken, each drops with its own. */
    @GameTest(template = EMPTY)
    public static void platesComeOffOneByOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 1, 0));
        FakePlayer player = player(level);
        for (Direction ahead : LEVEL) {
            for (List<Integer> set : SETS) {
                for (boolean firstFirst : new boolean[] {true, false}) {
                    List<Plate> left = new ArrayList<>(build(level, pos, ahead, sides(ahead, set)));
                    while (!left.isEmpty()) {
                        Plate next = firstFirst ? left.removeFirst() : left.removeLast();
                        // its middle, a pixel out of it so that no other plate is as near
                        BlockHitResult hit = hit(pos, toward(next.side, 0.375, beside(next.side).getFirst(), 0), next.side.getOpposite());
                        ItemStack picked = level.getBlockState(pos).getCloneItemStack(hit, level, pos, player);
                        assertTrue(helper, picked.is(AerospaceRegistry.COCKPIT_PLATE_ITEM) && design(level, picked) == next.mark, "picked " + next + ": " + design(level, picked));
                        ItemStack taken = PanelBlock.takePiece(level, pos, Objects.requireNonNull(PanelBlock.consoleHit(level, pos, hit)));
                        assertTrue(helper, design(level, taken) == next.mark, "took " + design(level, taken) + " for " + next);
                        assertTrue(helper, plates(at(level, pos)).equals(left), "without " + next + " there are " + plates(at(level, pos)) + ", not " + left);
                    }
                    assertTrue(helper, level.getBlockState(pos).isAir(), "with no plate left there is " + level.getBlockState(pos));
                }
                List<Plate> built = build(level, pos, ahead, sides(ahead, set));
                level.destroyBlock(pos, true);
                List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2), e -> e.getItem().is(AerospaceRegistry.COCKPIT_PLATE_ITEM));
                assertTrue(helper, drops.stream().map(e -> design(level, e.getItem())).sorted().toList().equals(built.stream().map(Plate::mark).sorted().toList()), "broken it drops " + drops);
                drops.forEach(ItemEntity::discard);
            }
        }
        helper.succeed();
    }

    private static float design(ServerLevel level, ItemStack stack) {
        CompoundTag tag = PanelBlockEntity.readFromItem(stack);
        PlateBlockEntity made = new PlateBlockEntity(BlockPos.ZERO, state(Direction.DOWN, Direction.NORTH));
        if (tag != null) {
            made.loadDesign(tag, level.registryAccess());
        }
        return mark(made);
    }

    /** Printed from a schematic all plates are there, bare, also where the first one was taken off once and another one put on. */
    @GameTest(template = EMPTY)
    public static void aSchematicKeepsAllPlates(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 1, 0));
        for (List<Integer> set : SETS) {
            for (Rotation turn : Rotation.values()) {
                build(level, pos, Direction.EAST, sides(Direction.EAST, set));
                Direction gone = side(level.getBlockState(pos));
                PanelBlock.takePiece(level, pos, at(level, pos));
                at(level, pos).addPiece(state(gone, Direction.EAST));
                List<Plate> want = plates(at(level, pos)).stream().map(p -> new Plate(p.slot, p.side, p.ahead, -1).turned(turn::rotate)).toList();
                assertTrue(helper, want.size() == set.size(), "there are " + want);
                CompoundTag data = BlockHelper.prepareBlockEntityData(level, level.getBlockState(pos), at(level, pos));
                BlockState first = level.getBlockState(pos).rotate(turn);
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                BlockHelper.placeSchematicBlock(level, first, pos, ItemStack.EMPTY, data);
                assertTrue(helper, plates(at(level, pos)).equals(want), set + " printed as " + plates(at(level, pos)) + ", not " + want);
            }
        }
        helper.succeed();
    }

    /** A blank plate that goes on over a rim is joined with the one it goes on from, also where that isn't the first of its block. */
    @GameTest(template = FIELD)
    public static void platesJoinOverARim(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(8, 3, 8));
        FakePlayer player = player(level);
        for (Direction on : ALL) {
            for (Direction edge : beside(on)) {
                for (boolean first : new boolean[] {true, false}) {
                    level.setBlock(pos.relative(edge), Blocks.AIR.defaultBlockState(), 3);
                    build(level, pos, Direction.NORTH, first ? on : edge.getOpposite(), first ? edge.getOpposite() : on);
                    ItemStack stack = stack(1);
                    player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                    player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit(pos, toward(on, 0.45, edge, 0.5), edge));
                    String what = "on " + on + " over the edge " + edge + (first ? "" : ", not the first");
                    assertTrue(helper, stack.isEmpty() && at(level, pos.relative(edge)) != null && at(level, pos.relative(edge)).sides().equals(List.of(on)), what + ": " + plates(at(level, pos.relative(edge))));
                    assertTrue(helper, joins(level.getBlockState(pos.relative(edge))) == 1 && joins(at(level, pos).piece(first ? 1 : 2).getBlockState()) == 1, what + ": not joined, " + states(level, pos, pos.relative(edge)));
                    joinedAsTheyLie(helper, level, what, pos, pos.relative(edge));

                    build(level, pos.relative(edge), Direction.NORTH, edge);
                    stack.setCount(1);
                    player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, hit(pos, toward(on, 0.45, edge, 0.5), edge));
                    what += ", into a block with a plate";
                    assertTrue(helper, stack.isEmpty() && at(level, pos.relative(edge)).sides().equals(List.of(edge, on)), what + ": " + plates(at(level, pos.relative(edge))));
                    assertTrue(helper, joins(at(level, pos.relative(edge)).piece(2).getBlockState()) == 1 && joins(at(level, pos).piece(first ? 1 : 2).getBlockState()) == 1, what + ": not joined, " + states(level, pos, pos.relative(edge)));
                    joinedAsTheyLie(helper, level, what, pos, pos.relative(edge));
                }
                level.setBlock(pos.relative(edge), Blocks.AIR.defaultBlockState(), 3);
            }
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        helper.succeed();
    }

    private static long joins(BlockState s) {
        return Stream.of(PanelBlock.CONNECT_N, PanelBlock.CONNECT_S, PanelBlock.CONNECT_W, PanelBlock.CONNECT_E).filter(s::getValue).count();
    }

    /** Sneaking with a wrench takes the one that is clicked; a wrench or the designer tilts none. */
    @GameTest(template = EMPTY)
    public static void aWrenchTakesThePlateItHits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(0, 1, 0));
        FakePlayer player = player(level);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItemsWrench());
        for (int k = 0; k < 4; k++) {
            List<Plate> built = new ArrayList<>(build(level, pos, Direction.WEST, sides(Direction.WEST, SETS.getFirst())));
            PlateBlockEntity block = at(level, pos);
            Plate hit = built.remove(k);
            UseOnContext click = new UseOnContext(player, InteractionHand.MAIN_HAND, hit(pos, toward(hit.side, 0.375, beside(hit.side).getFirst(), 0.1), hit.side.getOpposite()));
            PlateBlock plate = AerospaceRegistry.COCKPIT_PLATE.get();
            List<BlockState> was = states(level, pos);
            assertTrue(helper, plate.onWrenched(level.getBlockState(pos), click) == InteractionResult.FAIL && states(level, pos).equals(was), "a wrench on " + hit + " made it " + states(level, pos));
            block.consoles().forEach(c -> c.setShape(new ConsoleShape(30, 2, false)));
            assertTrue(helper, block.consoles().stream().allMatch(c -> c.shape().isFlat()), "tilted: " + block.consoles().stream().map(PanelBlockEntity::shape).toList());
            plate.onSneakWrenched(level.getBlockState(pos), click);
            assertTrue(helper, plates(at(level, pos)).equals(built), "without " + hit + ": " + plates(at(level, pos)));
        }
        helper.succeed();
    }

    private static ItemStack AllItemsWrench() {
        return com.simibubi.create.AllItems.WRENCH.asStack();
    }

    // ---- moved -------------------------------------------------------------------------------------------------------

    /** Assembled into a craft, and taken apart on another heading. */
    @GameTest(template = FIELD)
    public static void aCraftTakesItsPlatesAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(8, 2, 8));
        level.setBlock(on, Blocks.STONE.defaultBlockState(), 3);
        List<Plate> a = build(level, on.above(), Direction.EAST, sides(Direction.EAST, SETS.get(0))), b = build(level, on.above(2), Direction.EAST, sides(Direction.EAST, SETS.get(3)));
        List<BlockPos> all = List.of(on, on.above(), on.above(2));
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, on, all, BoundingBox3i.from(all));
        BoundingBox3ic box = craft.getPlot().getBoundingBox();
        BlockPos stone = BlockPos.betweenClosedStream(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()).filter(q -> level.getBlockState(q).is(Blocks.STONE)).findFirst().orElseThrow().immutable();
        assertTrue(helper, plates(at(level, stone.above())).equals(a) && plates(at(level, stone.above(2))).equals(b), "aboard: " + plates(at(level, stone.above())) + ", " + plates(at(level, stone.above(2))));
        SimAssemblyHelper.disassembleSubLevel(level, craft, stone, on, Rotation.CLOCKWISE_90, false);
        List<Plate> there = plates(at(level, on.above()));
        Rotation turn = Arrays.stream(Rotation.values()).filter(r -> there.equals(a.stream().map(p -> p.turned(r::rotate)).toList())).findFirst().orElse(null);
        assertTrue(helper, turn == Rotation.CLOCKWISE_90 || turn == Rotation.COUNTERCLOCKWISE_90, "landed: " + there);
        assertTrue(helper, plates(at(level, on.above(2))).equals(b.stream().map(p -> p.turned(turn::rotate)).toList()), "landed, the upper block: " + plates(at(level, on.above(2))));
        helper.startSequence().thenIdle(25).thenSucceed(); // Sable drops the emptied craft a few ticks later
    }

    /** On a bearing of Create that puts them down turned, about each axis: each plate goes with its side, all of a block look the same way, joined as they lie; taken up and turned back, they are as before. */
    @GameTest(template = FIELD)
    public static void aBearingTakesItsPlatesAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(12, 40, 12)); // over the field's own roof
        for (Direction axis : List.of(Direction.UP, Direction.SOUTH, Direction.EAST)) {
            for (List<Integer> set : SETS) {
                for (int angle : new int[] {90, 180, 270}) {
                    Direction out = beside(axis).getFirst();
                    BlockPos slime = base.relative(axis), first = slime.relative(out);
                    clear(level, base);
                    level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, axis), 3);
                    level.setBlock(slime, Blocks.SLIME_BLOCK.defaultBlockState(), 3);
                    Direction[] sides = sides(Direction.NORTH, set);
                    List<Plate> a = build(level, first, Direction.NORTH, sides[0], sides[1]), b = build(level, first.relative(out), Direction.NORTH, sides);
                    PanelBlock.refreshConnections(level, first);
                    List<BlockState> was = states(level, first, first.relative(out));
                    turnOn(helper, level, base, angle);
                    Direction to = ALL.stream().filter(d -> d.getAxis() != axis.getAxis() && at(level, slime.relative(d)) != null).findFirst().orElse(null);
                    String what = "about " + axis + " by " + angle + ", " + set;
                    assertTrue(helper, to != null && level.getBlockState(first.relative(out)).isAir() == (to != out), what + ": not taken along");
                    int turns = IntStream.range(1, 4).filter(k -> turn(out, axis.getAxis(), k) == to).findFirst().orElseThrow();
                    UnaryOperator<Direction> by = d -> turn(d, axis.getAxis(), turns);
                    for (int k = 0; k < 2; k++) {
                        List<Plate> want = (k == 0 ? a : b).stream().map(p -> new Plate(p.slot, by.apply(p.side), by.apply(by.apply(p.ahead).getAxis().isVertical() ? by.apply(p.ahead) == Direction.DOWN ? Direction.UP : Direction.DOWN : p.ahead), p.mark)).toList();
                        BlockPos there = slime.relative(to, 1 + k);
                        assertTrue(helper, plates(at(level, there)).equals(want), what + ": " + want + " came down as " + plates(at(level, there)));
                        assertTrue(helper, at(level, there).consoles().stream().allMatch(c -> is(c.getBlockState(), side(c.getBlockState()), c.getBlockState().getValue(PlateBlock.AHEAD))), what + ": one reads the wrong way");
                    }
                    joinedAsTheyLie(helper, level, what, slime.relative(to), slime.relative(to, 2));
                    turnOn(helper, level, base, 360 - angle);
                    assertTrue(helper, at(level, first) != null && at(level, first.relative(out)) != null && plates(at(level, first)).equals(a) && plates(at(level, first.relative(out))).equals(b) && states(level, first, first.relative(out)).equals(was),
                            what + " and back: " + plates(at(level, first)) + ", " + plates(at(level, first.relative(out))) + ", not " + a + ", " + b);
                }
            }
        }
        clear(level, base);
        helper.succeed();
    }

    static void clear(ServerLevel level, BlockPos middle) {
        BlockPos.betweenClosed(middle.offset(-4, -4, -4), middle.offset(4, 4, 4)).forEach(q -> level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
        level.getEntitiesOfClass(ItemEntity.class, new AABB(middle).inflate(6)).forEach(ItemEntity::discard);
    }

    static MechanicalBearingBlockEntity assemble(GameTestHelper helper, ServerLevel level, BlockPos base) {
        MechanicalBearingBlockEntity bearing = (MechanicalBearingBlockEntity) level.getBlockEntity(base);
        bearing.assemble();
        assertTrue(helper, bearing.getMovedContraption() != null, "the bearing takes nothing");
        return bearing;
    }

    private static void turnOn(GameTestHelper helper, ServerLevel level, BlockPos base, int angle) {
        MechanicalBearingBlockEntity bearing = assemble(helper, level, base);
        bearing.getMovedContraption().setAngle(angle);
        bearing.disassemble();
    }

    private static List<BlockState> states(ServerLevel level, BlockPos... all) {
        return Arrays.stream(all).flatMap(p -> at(level, p).consoles().stream()).map(PanelBlockEntity::getBlockState).toList();
    }

    /** That no frame is drawn where two plates meet, or the other way round: looked at anew, nothing changes. */
    private static void joinedAsTheyLie(GameTestHelper helper, ServerLevel level, String what, BlockPos... all) {
        List<BlockState> before = states(level, all);
        PanelBlock.refreshConnections(level, all[0]);
        assertTrue(helper, states(level, all).equals(before), what + ": joined as " + before + ", should be " + states(level, all));
    }

    /** What stands on a plate's back stays when another one is taken off, falls when its own is, and comes along on a bearing; a bearing takes plates that go on into the next block, and none that stand across it or behind. */
    @GameTest(template = FIELD)
    public static void platesHoldWhatHangsOnThem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(12, 60, 12)), pos = base.above(2);
        for (int gone = 0; gone < 4; gone++) {
            clear(level, base);
            build(level, pos, Direction.NORTH, Direction.DOWN, Direction.NORTH, Direction.WEST, Direction.UP);
            level.setBlock(pos.above(), Blocks.RAIL.defaultBlockState(), 3);
            FittingsBlockEntity hook = WireGameTests.fittings(level, pos.west(), Direction.WEST);
            hook.addHook(5);
            PanelBlock.takePiece(level, pos, at(level, pos).consoles().get(gone));
            assertTrue(helper, level.getBlockState(pos.west()).isAir() == (gone == 2), "with plate " + gone + " off, on the west one's back there is " + level.getBlockState(pos.west()));
            assertTrue(helper, level.getBlockState(pos.above()).isAir() == (gone == 3), "with plate " + gone + " off, on the roof there is " + level.getBlockState(pos.above()));
        }
        for (int k = 0; k < 4; k++) {
            clear(level, base);
            level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP), 3);
            BlockPos on = base.above();
            build(level, on, Direction.NORTH, Direction.DOWN, Direction.NORTH, Direction.WEST);
            build(level, on.east(), Direction.NORTH, Direction.DOWN);
            build(level, on.east(2), Direction.NORTH, Direction.NORTH, Direction.DOWN);
            build(level, on.north(), Direction.NORTH, Direction.NORTH);
            build(level, on.south(), Direction.NORTH, Direction.EAST);
            WireGameTests.fittings(level, on.west(), Direction.WEST).addHook(5);
            MechanicalBearingBlockEntity bearing = assemble(helper, level, base);
            assertTrue(helper, level.getBlockState(on).isAir() && level.getBlockState(on.east()).isAir() && level.getBlockState(on.east(2)).isAir() && level.getBlockState(on.west()).isAir(), "left behind: a row of plates or the hook on one");
            assertTrue(helper, at(level, on.north()) != null && at(level, on.south()) != null, "taken along: a plate in the next block that stands across, or behind the one here");
            level.setBlock(on.north(), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(on.south(), Blocks.AIR.defaultBlockState(), 2);
            bearing.getMovedContraption().setAngle(90 * k);
            bearing.disassemble();
            Direction west = LEVEL.stream().filter(d -> level.getBlockEntity(on.relative(d)) instanceof FittingsBlockEntity).findFirst().orElse(null);
            assertTrue(helper, west != null && at(level, on.relative(west.getOpposite(), 2)) != null, "put down after " + 90 * k + " degrees without the hook");
        }
        clear(level, base);
        level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP), 3);
        level.setBlock(base.above(), Blocks.STONE.defaultBlockState(), 3);
        build(level, base.above().east(), Direction.NORTH, Direction.DOWN, Direction.WEST);
        build(level, base.above().west(), Direction.NORTH, Direction.DOWN, Direction.WEST);
        MechanicalBearingBlockEntity stone = assemble(helper, level, base);
        assertTrue(helper, level.getBlockState(base.above().east()).isAir() && at(level, base.above().west()) != null, "with the stone go the plates of which one stands against it, and only those");
        stone.disassemble();
        clear(level, base);
        helper.succeed();
    }

    /** While it rides on a bearing a click finds the block, a switch on a plate that isn't the first works and comes back worked, and a display link's text is still there. */
    @GameTest(template = FIELD)
    public static void platesWorkOnABearing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(12, 80, 12)), on = base.above(), from = base.east(3);
        level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP), 3);
        build(level, on, Direction.NORTH, Direction.DOWN, Direction.EAST);
        PlateBlockEntity block = at(level, on);
        DisplayBoardElement board = PanelElements.DISPLAY_BOARD.create();
        board.setLine(0, 1);
        PanelBlockEntity third = Objects.requireNonNull(block.addPiece(state(Direction.NORTH, Direction.NORTH)));
        assertTrue(helper, third.getLayout().addElement(board), "no room for the board");
        third.markLayoutChanged();
        level.setBlock(from, AllBlocks.DISPLAY_LINK.getDefaultState(), 3);
        DisplayLinkBlockEntity link = (DisplayLinkBlockEntity) level.getBlockEntity(from);
        link.target(on);
        DisplayTarget.get(level, on).acceptText(0, List.of(Component.literal("230 V")), new DisplayLinkContext(level, link));
        assertTrue(helper, third.displayLine(1).getString().equals("230 V"), "the board on the third plate says " + third.displayLine(1).getString());
        UUID id = block.piece(2).getLayout().elements().iterator().next().id();
        MechanicalBearingBlockEntity bearing = assemble(helper, level, base);
        ControlledContraptionEntity moved = bearing.getMovedContraption();
        BlockPos local = moved.getContraption().getBlocks().keySet().iterator().next();
        BlockState first = moved.getContraption().getBlocks().get(local).state();
        assertTrue(helper, first.getShape(moved.getContraption().getContraptionWorld(), BlockPos.ZERO.below()).equals(Shapes.block()), "a click passes the block");
        level.setBlock(local, state(Direction.EAST, Direction.NORTH), 2); // what stands in the world at the place it has within the contraption is no business of its
        assertTrue(helper, first.getCollisionShape(moved.getContraption().getContraptionWorld(), local).bounds().equals(PlateBlock.alone(first).bounds()), "it stands in the way as " + first.getCollisionShape(moved.getContraption().getContraptionWorld(), local).bounds());
        level.setBlock(local, Blocks.AIR.defaultBlockState(), 2);
        FakePlayer player = player(level);
        player.setPos(Vec3.atBottomCenterOf(on.south()));
        MovingConsole.click(player, moved.getId(), local, id, 0, 1, 1, false);
        PanelBlockEntity riding = MovingConsole.at(moved, local).console();
        assertTrue(helper, riding.piece(2).getLayout().elementById(id).orElseThrow().transmittedStrength() > 0, "a click doesn't work the switch");
        assertTrue(helper, riding.piece(3).displayLine(1).getString().equals("230 V"), "the board lost its text");
        moved.setAngle(90);
        bearing.disassemble();
        assertTrue(helper, at(level, on) != null && at(level, on).piece(2).getLayout().elementById(id).orElseThrow().transmittedStrength() > 0, "put down again the switch is off");
        clear(level, base);
        helper.succeed();
    }

    private static Direction turn(Direction d, Direction.Axis axis, int quarters) {
        for (int k = 0; k < quarters; k++) {
            d = d.getAxis() == axis ? d : d.getClockWise(axis);
        }
        return d;
    }

    // ---- in the world ------------------------------------------------------------------------------------------------

    /** Every plate stops who walks into it, the inside is free; water stays out. */
    @GameTest(template = FIELD)
    public static void platesAreSolid(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(8, 3, 8));
        for (Direction ahead : LEVEL) {
            for (List<Integer> set : SETS) {
                List<Direction> has = List.of(sides(ahead, set));
                build(level, pos, ahead, sides(ahead, set));
                for (Direction d : ALL) {
                    AABB there = AABB.ofSize(toward(d, 0.45, d, 0).add(Vec3.atLowerCornerOf(pos)), 0.05, 0.05, 0.05);
                    assertTrue(helper, level.noCollision(there) != has.contains(d), "ahead " + ahead + ", " + set + ", on " + d + " one can" + (has.contains(d) ? "" : "'t") + " pass");
                }
                assertTrue(helper, level.noCollision(new AABB(pos).deflate(0.13)), "the inside is full");
                assertTrue(helper, side(level.getBlockState(pos)) == has.getFirst() && asked(level.getBlockState(pos)).bounds().getCenter().distanceTo(toward(has.getFirst(), 0.4375, has.getFirst(), 0)) < 1e-6,
                        "asked by its state alone the first one lies at " + asked(level.getBlockState(pos)).bounds());
            }
        }
        List<Plate> built = build(level, pos, Direction.NORTH, sides(Direction.NORTH, SETS.getFirst()));
        level.setBlock(pos.above().south(), Blocks.WATER.defaultBlockState(), 3);
        level.setBlock(pos.south(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos.above(), Blocks.WATER.defaultBlockState(), 3);
        level.setBlock(pos.east(), Blocks.WATER.defaultBlockState(), 3);
        helper.startSequence().thenIdle(60).thenExecute(() -> assertTrue(helper, plates(at(level, pos)).equals(built), "in water: " + plates(at(level, pos)))).thenExecute(() ->
                BlockPos.betweenClosed(pos.offset(-8, -3, -8), pos.offset(8, 2, 8)).forEach(q -> {
                    if (level.getBlockState(q).is(Blocks.WATER)) {
                        level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
                    }
                })).thenSucceed();
    }

    private static PanelLight light(PanelBlockEntity c, boolean turned) {
        PanelLight light = PanelLight.kind().create();
        light.setPos(6, 10);
        light.setInverted(turned);
        if (!c.getLayout().addElement(light)) {
            throw new IllegalStateException("no room for the light");
        }
        c.markLayoutChanged();
        return light;
    }

    private static int given(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).getLightEmission(level, pos);
    }

    /** The brightest Panel Light of a block counts, by its signal, until it or its plate is gone; the light around follows, and a craft takes it along. */
    @GameTest(template = FIELD)
    public static void aPanelLightLightsTheCockpit(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(8, 3, 8)), on = pos.east(5);
        build(level, pos, Direction.NORTH, Direction.DOWN, Direction.NORTH, Direction.EAST);
        PlateBlockEntity block = at(level, pos);
        assertTrue(helper, given(level, pos) == 0, "it shines without a light");
        PanelLight one = light(block.piece(2), false), two = light(block.piece(3), true);
        assertTrue(helper, given(level, pos) == 15, "with one that is on by itself it gives " + given(level, pos));
        one.setReceivedStrength(7);
        block.piece(2).elementChanged(one);
        assertTrue(helper, given(level, pos) == 15, "with a weaker one switched on beside it it gives " + given(level, pos));
        block.piece(3).getLayout().removeElement(two.id());
        block.piece(3).markLayoutChanged();
        assertTrue(helper, given(level, pos) == 7, "with the brighter one taken out it gives " + given(level, pos));
        PanelBlock.takePiece(level, pos, block.piece(2));
        assertTrue(helper, given(level, pos) == 0, "with its plate taken off it gives " + given(level, pos));

        light(block, true);
        block.piece(3).markLayoutChanged();
        assertTrue(helper, given(level, pos) == 15, "with a plate without a light changed it gives " + given(level, pos));
        block.onLoad();
        assertTrue(helper, given(level, pos) == 15, "loaded again it gives " + given(level, pos));
        level.setBlock(on, Blocks.STONE.defaultBlockState(), 3);
        build(level, on.above(), Direction.NORTH, Direction.DOWN, Direction.NORTH);
        light(at(level, on.above()), true);
        List<BlockPos> all = List.of(on, on.above());
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, on, all, BoundingBox3i.from(all));
        BoundingBox3ic box = craft.getPlot().getBoundingBox();
        BlockPos aboard = BlockPos.betweenClosedStream(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()).filter(q -> level.getBlockEntity(q) instanceof PlateBlockEntity).findFirst().orElseThrow().immutable();
        assertTrue(helper, level.getBlockState(pos).hasDynamicLightEmission(), "loaded with its chunk it stays dark");
        helper.startSequence().thenWaitUntil(() -> assertTrue(helper, level.getBrightness(LightLayer.BLOCK, pos.above()) == 14, "over it the light is " + level.getBrightness(LightLayer.BLOCK, pos.above()) + ", in it " + level.getBrightness(LightLayer.BLOCK, pos))).thenExecute(() -> {
            assertTrue(helper, given(level, aboard) == 15 && given(level, on.above()) == 0, "aboard a craft it gives " + given(level, aboard) + ", where it was " + given(level, on.above()));
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(pos, state(Direction.DOWN, Direction.NORTH), 3);
            assertTrue(helper, given(level, pos) == 0, "a new one in its place gives " + given(level, pos));
        }).thenWaitUntil(() -> assertTrue(helper, level.getBrightness(LightLayer.BLOCK, aboard.above()) == 14, "over it aboard the craft the light is " + level.getBrightness(LightLayer.BLOCK, aboard.above()))).thenExecute(() -> {
            PanelLight light = (PanelLight) at(level, aboard).getLayout().elements().stream().filter(e -> e instanceof PanelLight).findFirst().orElseThrow();
            light.setReceivedStrength(15);
            at(level, aboard).elementChanged(light);
        }).thenWaitUntil(() -> assertTrue(helper, level.getBrightness(LightLayer.BLOCK, aboard.above()) == 0, "put out by a signal, aboard the craft the light is " + level.getBrightness(LightLayer.BLOCK, aboard.above()))).thenExecute(() -> {
            SimAssemblyHelper.disassembleSubLevel(level, craft, aboard.below(), on, Rotation.NONE, false);
        }).thenIdle(25).thenSucceed(); // Sable drops the emptied craft a few ticks later
    }

    /** As Sable asks: about a state, not about a block that stands somewhere. Looked up, the chunk at the world's origin would be loaded. */
    private static VoxelShape asked(BlockState state) {
        BlockGetter level = new BlockGetter() {
            @Override
            public BlockEntity getBlockEntity(BlockPos pos) {
                throw new IllegalStateException("looked up at " + pos);
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                return Blocks.AIR.defaultBlockState();
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                return Fluids.EMPTY.defaultFluidState();
            }

            @Override
            public int getHeight() {
                return 384;
            }

            @Override
            public int getMinBuildHeight() {
                return -64;
            }
        };
        if (state.isCollisionShapeFullBlock(level, BlockPos.ZERO)) {
            throw new IllegalStateException("a full block");
        }
        return state.getCollisionShape(level, BlockPos.ZERO);
    }

    /** What Control Panels' consoles do by their names, ours do too. */
    @GameTest(template = EMPTY)
    public static void platesAreConsoles(GameTestHelper helper) {
        BlockState plate = state(Direction.DOWN, Direction.NORTH), theirs = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create_controlling:control_panel")).defaultBlockState();
        assertTrue(helper, DisplayTarget.BY_BLOCK.get(plate) instanceof ConsoleDisplayTarget t && t == DisplayTarget.BY_BLOCK.get(theirs), "a display link has nothing to write on");
        assertTrue(helper, MovementBehaviour.REGISTRY.get(plate) != null && MovementBehaviour.REGISTRY.get(plate).getClass() == MovementBehaviour.REGISTRY.get(theirs).getClass(), "on a bearing it isn't drawn as a console");
        assertTrue(helper, MovingInteractionBehaviour.REGISTRY.get(plate) != null && MovingInteractionBehaviour.REGISTRY.get(plate).getClass() == MovingInteractionBehaviour.REGISTRY.get(theirs).getClass(), "on a bearing it takes no clicks");
        assertTrue(helper, ModList.get().isLoaded("drivebysable") == (plate.getBlock().getClass() != PlateBlock.class), "for Drive-By-Sable's cables it is " + plate.getBlock().getClass());
        helper.succeed();
    }

    private static void assertTrue(GameTestHelper helper, boolean ok, String message) {
        helper.assertTrue(ok, message);
    }
}
