package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.schematics.packet.SchematicPlacePacket;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.content.blocks.rope.RopeStrandHolderBehavior;
import dev.simulated_team.simulated.content.blocks.spring.SpringBlockEntity;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.airframe.AirframeBlock;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.HiddenParts;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import io.github.mindbound.createaerospace.rigging.Partners;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.EAST;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.SPACER;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.STONE;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.at;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.row;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** Blocks of any mod that the Rigging Tool hides at a body: which ones, by whom, and that whoever keeps them in mind forgets them in time. What is drawn is the client's and isn't tested here. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HiddenPartsGameTests {

    private HiddenPartsGameTests() {}

    private static final BlockState LEVER = Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR), LINK = AllBlocks.REDSTONE_LINK.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP);

    private static Clicker player(ServerLevel level, BlockPos at) {
        return new Clicker(level, at).holds(AerospaceRegistry.RIGGING_TOOL.get(), 1);
    }

    private static boolean click(Clicker player, BlockPos pos) {
        return WireNetwork.handle(player, new WireNetwork.Edit(pos, Optional.empty(), Wires.Change.PART)) == null;
    }

    private static void hide(GameTestHelper helper, BlockPos... all) {
        for (BlockPos pos : all) {
            assertTrue(helper, click(player(helper.getLevel(), pos.above()), pos) && isHidden(helper, pos), "a click doesn't hide " + helper.getLevel().getBlockState(pos));
        }
    }

    private static boolean isHidden(GameTestHelper helper, BlockPos pos) {
        return HiddenParts.isHidden(helper.getLevel(), pos);
    }

    /** Blocks with and without a block entity near a body, by who may build there, with the tool; not what has a way of its own to be drawn, nor what no frame is near. They go on working. */
    @GameTest(template = FIELD)
    public static void otherBlocksAreHidden(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 3, 4));
        row(level, on, 3, 1);
        BlockPos lever = on.offset(1, 1, 2), link = on.offset(1, 1, 3), chest = on.offset(-7, 0, 0), beyond = on.offset(10, 0, 0);
        List.of(lever, link).forEach(p -> level.setBlock(p.below(), STONE, 3));
        level.setBlock(lever, LEVER, 3);
        level.setBlock(link, LINK, 3);
        List.of(chest, beyond).forEach(p -> level.setBlock(p, Blocks.CHEST.defaultBlockState(), 3));
        hide(helper, lever, link, chest);
        assertTrue(helper, !click(player(level, beyond.above()), beyond) && !isHidden(helper, beyond), "hidden though no frame is near to keep it in mind");
        level.setBlock(lever, LEVER.cycle(BlockStateProperties.POWERED), 3);
        assertTrue(helper, isHidden(helper, lever), "pulled, a hidden lever shows");
        assertTrue(helper, click(player(level, lever.above()), lever) && !isHidden(helper, lever) && isHidden(helper, link), "a second click doesn't show just that one again");

        List<BlockState> ours = List.of(AerospaceRegistry.AERO_PANEL.get().defaultBlockState(), AerospaceRegistry.CELL.get().defaultBlockState(), AerospaceRegistry.FITTINGS.get().defaultBlockState(), SPACER, EAST,
                AerospaceRegistry.COCKPIT_PLATE.get().defaultBlockState(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_controlling:control_panel")).defaultBlockState(), Blocks.WATER.defaultBlockState(), Blocks.AIR.defaultBlockState());
        BlockPos other = on.offset(1, 4, 0);
        for (BlockState state : ours) {
            level.setBlock(other, state, 2 | Block.UPDATE_KNOWN_SHAPE);
            assertTrue(helper, !click(player(level, other.above()), other) && !isHidden(helper, other), "hidden: " + state);
        }
        level.setBlock(other, AerospaceRegistry.SPOOL.get().defaultBlockState(), 3);
        hide(helper, other);

        level.setBlock(other, STONE, 3);
        Clicker player = player(level, other.above());
        player.moveTo(other.getX() + 20, other.getY(), other.getZ());
        boolean far = click(player, other);
        Clicker wrench = player(level, other.above()), adventurer = player(level, other.above()), outside = player(level, other.above());
        wrench.setItemInHand(InteractionHand.MAIN_HAND, AllBlocks.COGWHEEL.asStack());
        adventurer.setGameMode(GameType.ADVENTURE);
        boolean beyondTheBorder = WireGameTests.within(level, Vec3.atCenterOf(other).add(500, 0, 500), 12, () -> click(outside, other));
        assertTrue(helper, !far && !click(wrench, other) && !click(adventurer, other) && !beyondTheBorder && !isHidden(helper, other), "hidden by who mustn't");
        for (Wires.Change what : List.of(Wires.Change.HIDE, Wires.Change.NETWORK, Wires.Change.TAKE)) {
            assertTrue(helper, WireNetwork.handle(player(level, other.above()), new WireNetwork.Edit(other, Optional.empty(), what)) != null && !isHidden(helper, other) && level.getBlockState(other).is(Blocks.STONE), what + " is done to a stone");
        }
        helper.succeed();
    }

    /** Broken, blown up, or a whole frame with it: the next block of its kind there is seen. Only with no frame left near does it show by itself. */
    @GameTest(template = FIELD, batch = "hull_blast")
    public static void whatIsGoneIsForgotten(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 3, 4)), row = helper.absolutePos(new BlockPos(4, 3, 14));
        row(level, on, 9, 0, 4, 8);
        row(level, row, 5, 0, 4);
        BlockPos broken = on.offset(0, 1, 0), swapped = on.offset(1, 1, 0), blown = on.offset(8, 1, 0), kept = row.offset(0, 1, 0), alone = row.offset(4, 2, 0), piston = on.offset(4, 1, 0), shaft = on.offset(2, 1, 0);
        Stream.of(broken, swapped, blown, kept, alone).forEach(p -> level.setBlock(p, STONE, 3));
        level.setBlock(piston, Blocks.PISTON.defaultBlockState(), 3);
        level.setBlock(shaft, AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.X), 3);
        hide(helper, broken, swapped, blown, kept, alone, piston, shaft);
        player(level, shaft.above(3)).holds(AllItems.WRENCH.get(), 1).click(shaft, Direction.UP, Vec3.atCenterOf(shaft).add(0, 0.1, 0), false);
        assertTrue(helper, level.getBlockState(shaft).getValue(BlockStateProperties.AXIS) == Direction.Axis.Z && isHidden(helper, shaft), "turned with a wrench a hidden part shows");
        level.setBlock(piston, Blocks.MOVING_PISTON.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
        level.setBlock(row, level.getBlockState(row).cycle(AirframeBlock.WEIGHT), 3);
        assertTrue(helper, at(level, row).hiddenPlaces().containsKey(kept) && at(level, row.east(4)).hiddenPlaces().keySet().equals(Set.of(alone)), "a frame that gets heavier hands its parts on");
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            level.destroyBlock(broken, false);
            level.setBlock(swapped, Blocks.OAK_PLANKS.defaultBlockState(), 3);
            assertTrue(helper, !isHidden(helper, swapped), "another block in the place of a hidden one is hidden");
            // in one tick, and the frame that kept it first, as a blast may have it
            level.setBlock(on.offset(8, 0, 0), Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(blown, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(row, SPACER, 3); // as a click with one swaps them
            assertTrue(helper, isHidden(helper, kept), "swapped for a spacer a frame hands nothing on");
        }).thenIdle(LOOKED).thenExecute(() -> {
            level.setBlock(piston, Blocks.PISTON.defaultBlockState(), 3);
            assertTrue(helper, isHidden(helper, piston), "drawn in a hidden piston shows");
            Stream.of(broken, swapped, blown).forEach(p -> level.setBlock(p, STONE, 3));
            Stream.of(broken, swapped, blown).forEach(p -> assertTrue(helper, !isHidden(helper, p), "a new stone at " + p.subtract(on) + " is hidden"));
            assertTrue(helper, isHidden(helper, kept) && isHidden(helper, alone), "what nobody touched shows");
            level.setBlock(row.east(4), Blocks.AIR.defaultBlockState(), 3);
            assertTrue(helper, !isHidden(helper, kept) && !isHidden(helper, alone), "hidden with no frame left");
            // a real blast, as the game has it
            hide(helper, blown);
            Vec3 at = Vec3.atCenterOf(on.offset(9, 1, 0));
            level.explode(null, at.x, at.y, at.z, 2, Level.ExplosionInteraction.TNT);
        }).thenIdle(LOOKED).thenExecute(() -> {
            level.setBlock(blown, STONE, 3);
            assertTrue(helper, !isHidden(helper, blown), "blown up with its surroundings, a new stone there is hidden");
        }).thenSucceed();
    }

    private static final Vec3i SIZE = new Vec3i(5, 3, 3);
    private static final List<BlockPos> PARTS = List.of(new BlockPos(0, 2, 2), new BlockPos(3, 1, 0), new BlockPos(4, 1, 1));

    private static void build(GameTestHelper helper, BlockPos on) {
        ServerLevel level = helper.getLevel();
        row(level, on.south(), 5, 0, 4);
        level.setBlock(on.offset(0, 1, 2), STONE, 3);
        level.setBlock(on.offset(3, 0, 0), STONE, 3);
        level.setBlock(on.offset(PARTS.get(0)), LEVER, 3);
        level.setBlock(on.offset(PARTS.get(1)), LINK, 3);
        level.setBlock(on.offset(PARTS.get(2)), STONE, 3);
        hide(helper, PARTS.stream().map(on::offset).toArray(BlockPos[]::new));
    }

    /** By vanilla's structures and by Create's schematics, turned and mirrored every way; and printed bit by bit, the part long after its frame. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void hiddenPartsAreCopied(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(2, 1, 2)), late = helper.absolutePos(new BlockPos(18, 2, 2)), never = late.south(17), hand = helper.absolutePos(new BlockPos(4, 2, 16));
        build(helper, on);
        Clicker player = new Clicker(level, on.above(5));
        player.setGameMode(GameType.CREATIVE);
        List<Runnable> checks = new ArrayList<>();
        CompoundTag printed = new CompoundTag(), saved = at(level, on.offset(4, 0, 1)).saveWithFullMetadata(level.registryAccess());
        at(level, on.offset(4, 0, 1)).writeSafe(printed, level.registryAccess());
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            StructureTemplate template = new StructureTemplate();
            template.fillFromWorld(level, on, SIZE, false, null);
            int n = 0;
            for (Rotation rotation : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    for (boolean schematic : new boolean[] {false, true}) {
                        BlockPos anchor = helper.absolutePos(new BlockPos(12, 10 + 12 * n++, 12)); // apart from each other's frames
                        if (schematic) {
                            new SchematicPlacePacket(SpoolGameTests.export(level, "hidden_parts.nbt", on, SIZE, anchor, rotation, mirror)).handle(player);
                        } else {
                            template.placeInWorld(level, anchor, anchor, new StructurePlaceSettings().setRotation(rotation).setMirror(mirror), level.random, 2);
                        }
                        String how = (schematic ? "by a schematic " : "by a structure ") + rotation + " " + mirror;
                        checks.add(() -> {
                            PARTS.forEach(p -> assertTrue(helper, isHidden(helper, anchor.offset(StructureTemplate.transform(p, mirror, rotation, BlockPos.ZERO))), "copied " + how + " " + p + " shows"));
                            BlockPos.betweenClosed(anchor.offset(-5, 0, -5), anchor.offset(5, 2, 5)).forEach(q -> level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
                        });
                    }
                }
            }
            List.of(late, hand).forEach(there -> row(level, there, 1, 0).getFirst().loadWithComponents(printed, level.registryAccess()));
            row(level, never, 5, 0, 4).getFirst().loadWithComponents(printed, level.registryAccess());
            level.setBlock(never, SPACER, 3); // the other one goes on waiting
            row(level, late.south(8), 1, 0).getFirst().loadWithComponents(saved, level.registryAccess());
        }).thenIdle(3 * LOOKED).thenExecute(() -> {
            checks.forEach(Runnable::run);
            CompoundTag again = at(level, late).saveWithFullMetadata(level.registryAccess());
            at(level, late).loadWithComponents(again, level.registryAccess()); // the world is left meanwhile
            List.of(late, late.south(8)).forEach(there -> level.setBlock(there.above(), STONE, 3));
            assertTrue(helper, isHidden(helper, late.above()), "printed after its frame a part shows");
            assertTrue(helper, HiddenParts.marked(level, never.above()) != null && click(player(level, never.above(3)), never.above()) && HiddenParts.marked(level, never.above()) == null, "what was never printed can't be taken back");
            player(level, hand.above(3)).holds(Items.STONE, 1).click(hand, Direction.UP, Vec3.atCenterOf(hand).add(0, 0.5, 0), true);
            assertTrue(helper, level.getBlockState(hand.above()).is(Blocks.STONE) && !isHidden(helper, hand.above()), "put there by hand a part is hidden");
            level.setBlock(never.above(), STONE, 3);
            hide(helper, never.above());
            level.setBlock(never.above(), Blocks.AIR.defaultBlockState(), 3);
            assertTrue(helper, !isHidden(helper, late.south(8).above()), "a frame that is moved without its part waits for one");
        }).thenIdle(LOOKED).thenExecute(() -> {
            level.setBlock(late.above(), Blocks.AIR.defaultBlockState(), 3);
        }).thenIdle(LOOKED).thenExecute(() -> {
            List.of(late, never).forEach(there -> level.setBlock(there.above(), STONE, 3));
            assertTrue(helper, !isHidden(helper, late.above()), "a printed part is waited for again once it was there");
            assertTrue(helper, !isHidden(helper, never.above()), "what was waited for once is waited for for good");
            // printed over a frame that has others
            level.setBlock(late.above(2), STONE, 3);
            hide(helper, late.above(2));
            at(level, late).accept(at(level, on.offset(4, 0, 1)));
            assertTrue(helper, isHidden(helper, late.above()) && !isHidden(helper, late.above(2)) && at(level, late).hiddenPlaces().size() == at(level, on.offset(4, 0, 1)).hiddenPlaces().size(), "printed over, a frame has other parts than the one it is a copy of");
            at(level, late).accept(at(level, hand));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, at(level, hand).hiddenPlaces().size() > 0 && at(level, late).hiddenPlaces().size() == at(level, hand).hiddenPlaces().size(), "printed over, a frame doesn't wait for what is still to come");
        }).thenSucceed();
    }

    /** Assembled, landed on another heading, and put down a quarter turn on by a bearing. */
    @GameTest(template = FIELD)
    public static void hiddenPartsComeAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(8, 2, 8)), base = helper.absolutePos(new BlockPos(12, 24, 4)), row = base.south();
        build(helper, on);
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.SOUTH), 3);
        for (int k = 0; k <= 4; k++) {
            level.setBlock(row.east(k), k == 2 ? EAST : Blocks.SLIME_BLOCK.defaultBlockState(), 3);
        }
        level.setBlock(row.offset(3, 1, 0), STONE, 3);
        hide(helper, row.east(4), row.offset(3, 1, 0));
        MechanicalBearingBlockEntity bearing = (MechanicalBearingBlockEntity) level.getBlockEntity(base);
        bearing.assemble();
        bearing.getMovedContraption().setAngle(90);
        bearing.disassemble();
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            long stones = BlockPos.betweenClosedStream(row.offset(-9, -9, 0), row.offset(9, 9, 0)).filter(q -> isHidden(helper, q)).count();
            assertTrue(helper, stones == 2, "put down by a bearing " + stones + " of 2 are hidden");
            List<BlockPos> all = BlockPos.betweenClosedStream(on, on.offset(4, 2, 2)).filter(q -> !level.getBlockState(q).isAir()).map(BlockPos::immutable).toList();
            craft[0] = SubLevelAssemblyHelper.assembleBlocks(level, all.getFirst(), all, BoundingBox3i.from(all));
            var b = craft[0].getPlot().getBoundingBox();
            BlockPos.betweenClosedStream(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).map(q -> at(level, q)).filter(f -> f != null).forEach(aboard::add);
            up[0] = aboard.getFirst().getBlockPos().north();
            PARTS.forEach(p -> assertTrue(helper, isHidden(helper, up[0].offset(p)) && !isHidden(helper, on.offset(p)), "assembled " + p + " shows"));
            // what stood beside it and stayed behind, where the craft has no chunk
            AirframeBlockEntity f = aboard.getFirst();
            BlockPos nowhere = Stream.of(-8, 8).flatMap(x -> Stream.of(-8, 8).map(z -> f.getBlockPos().offset(x, 8, z))).filter(q -> !level.isLoaded(q)).findFirst().orElseThrow();
            AeroPanelFrame.Axes a = AeroPanelFrame.axes(f.getBlockState());
            int[] step = Stream.of(a.u(), a.facing(), a.v()).mapToInt(d -> Vec3.atLowerCornerOf(nowhere.subtract(f.getBlockPos())).dot(Vec3.atLowerCornerOf(d.getNormal())) > 0 ? 8 : -8).toArray();
            link(level, f.getBlockPos(), t -> t.getCompound("Parts").putLongArray("minecraft:gravel", new long[] {new BlockPos(step[0], step[1], step[2]).asLong()}));
            assertTrue(helper, HiddenParts.marked(level, nowhere) == Blocks.GRAVEL, "nothing is hidden at " + nowhere);
            level.setBlock(on.offset(PARTS.getLast()), STONE, 3);
            assertTrue(helper, !isHidden(helper, on.offset(PARTS.getLast())), "where a craft stood a new stone is hidden");
            level.setBlock(on.offset(PARTS.getLast()), Blocks.AIR.defaultBlockState(), 3);
        }).thenIdle(LOOKED).thenExecute(() -> {
            PARTS.forEach(p -> assertTrue(helper, isHidden(helper, up[0].offset(p)), "aboard " + p + " shows after a while"));
            assertTrue(helper, aboard.stream().noneMatch(f -> f.hiddenPlaces().containsValue(Blocks.GRAVEL)), "what no craft took along is waited for");
            // a line to the ground: this end is hidden, and nothing on the other craft or under it
            BlockPos here = BlockPos.betweenClosedStream(row.offset(-9, -9, 0), row.offset(9, 9, 0)).filter(q -> at(level, q) != null).findFirst().orElseThrow().offset(0, 0, 2), there = up[0].offset(2, 1, 1);
            List.of(here, there).forEach(q -> level.setBlock(q, SimBlocks.SPRING.getDefaultState(), 2 | Block.UPDATE_KNOWN_SHAPE));
            ((SpringBlockEntity) level.getBlockEntity(here)).setPartnerPos(there, craft[0].getUniqueId());
            assertTrue(helper, Partners.of(level, here).contains(there) && HiddenParts.canHide(level, there), "no spring from the ground to the craft");
            hide(helper, here);
            assertTrue(helper, !isHidden(helper, there), "a part of another craft is hidden by a click on this one");
            List.of(here, there).forEach(q -> level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], on, Rotation.CLOCKWISE_90, false);
        }).thenIdle(LOOKED).thenExecute(() -> {
            Rotation turn = Stream.of(Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90).filter(r -> at(level, on.offset(new BlockPos(4, 0, 1).rotate(r))) != null).findFirst().orElseThrow();
            PARTS.forEach(p -> assertTrue(helper, isHidden(helper, on.offset(p.rotate(turn))), "landed " + p + " shows"));
        }).thenIdle(25).thenSucceed(); // Sable drops the emptied craft a few ticks later
    }

    /** Both halves of a door and a bed, a whole tank, a whole belt. */
    @GameTest(template = FIELD)
    public static void whatBelongsTogetherIsHiddenTogether(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(8, 2, 8));
        row(level, on, 5, 0, 4);
        BlockPos door = on.offset(0, 0, 2), bed = on.offset(2, 0, 2), tank = on.offset(0, 0, -3), belt = on.offset(0, 0, 5);
        BlockPos.betweenClosed(on.offset(-1, -1, -4), on.offset(8, -1, 6)).forEach(p -> level.setBlock(p, STONE, 3));
        level.setBlock(door, Blocks.OAK_DOOR.defaultBlockState(), 2);
        level.setBlock(door.above(), Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), 2);
        level.setBlock(bed, Blocks.RED_BED.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 2);
        level.setBlock(bed.east(), Blocks.RED_BED.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST).setValue(BlockStateProperties.BED_PART, BedPart.HEAD), 2);
        List<BlockPos> tanks = BlockPos.betweenClosedStream(tank, tank.offset(1, 1, 1)).map(BlockPos::immutable).toList(), belts = Stream.of(0, 1, 2, 3).map(belt::east).toList();
        tanks.forEach(p -> level.setBlock(p, AllBlocks.FLUID_TANK.getDefaultState(), 3));
        level.setBlock(tank.west(), AllBlocks.FLUID_TANK.getDefaultState(), 3); // beside it, but one of its own
        Stream.of(belt, belt.east(3)).forEach(p -> level.setBlock(p, AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z), 3));
        BeltConnectorItem.createBelts(level, belt, belt.east(3));
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, tanks.stream().allMatch(p -> level.getBlockEntity(p) instanceof FluidTankBlockEntity t && t.getController().equals(tank)) && belts.stream().allMatch(p -> AllBlocks.BELT.has(level.getBlockState(p))), "no tank or belt");
            for (List<BlockPos> one : List.of(List.of(door, door.above()), List.of(bed, bed.east()), tanks, belts)) {
                hide(helper, one.getLast());
                assertTrue(helper, one.stream().allMatch(p -> isHidden(helper, p)), "only a part is hidden of " + level.getBlockState(one.getFirst()));
                assertTrue(helper, click(player(level, one.getFirst().above(2)), one.getFirst()) && one.stream().noneMatch(p -> isHidden(helper, p)), "only a part is shown again of " + level.getBlockState(one.getFirst()));
            }
            assertTrue(helper, HiddenParts.toggle(level, door, p -> false) && isHidden(helper, door) && !isHidden(helper, door.above()), "a part is hidden where the player may change nothing");
            assertTrue(helper, WireGameTests.within(level, Vec3.atLowerCornerOf(bed).add(-5, 0, 0), 12, () -> click(player(level, bed.above()), bed)) && isHidden(helper, bed) && !isHidden(helper, bed.east()), "a part is hidden past the world's border");
            click(player(level, bed.above()), bed);
            // as a door stands there anew
            hide(helper, bed);
            hide(helper, door.above());
            Stream.of(door, door.above()).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
            player(level, door.above(3)).holds(Items.OAK_DOOR, 1).click(door.below(), Direction.UP, Vec3.atCenterOf(door).subtract(0, 0.5, 0), true);
            assertTrue(helper, level.getBlockState(door.above()).is(Blocks.OAK_DOOR) && !isHidden(helper, door) && !isHidden(helper, door.above()), "put there by hand, a half of the door is hidden");
            // halves of their own
            level.setBlock(door.above(), STONE, 2 | Block.UPDATE_KNOWN_SHAPE);
            level.setBlock(bed.east(), Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
            hide(helper, door);
            assertTrue(helper, !isHidden(helper, door.above()), "a stone is hidden with the half of a door");
            assertTrue(helper, click(player(level, bed.above()), bed) && click(player(level, bed.above()), bed) && HiddenParts.marked(level, bed.east()) == null, "nothing is hidden beside the half of a bed");
            hide(helper, tank);
            assertTrue(helper, !isHidden(helper, tank.west()), "a tank beside another is hidden with it");
        }).thenSucceed();
    }

    /** Ropes and springs go with both their ends, and so do other mods' hoses, with the clamps on the way: whichever of them is clicked. The mods among them that are there. */
    @GameTest(template = FIELD)
    public static void aHoseGoesWithItsEnds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(8, 2, 8));
        row(level, on, 5, 0, 4);
        BlockPos.betweenClosed(on.offset(-1, -1, 1), on.offset(8, -1, 8)).forEach(p -> level.setBlock(p, STONE, 3));
        List<List<BlockPos>> lines = new ArrayList<>();
        for (String id : List.of("simulated:rope_connector", "simulated:spring", "vsfluidlink:hose_connector", "roboleg:fluid_hose")) {
            Block block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElse(null);
            if (block == null) {
                continue;
            }
            BlockPos a = on.offset(0, 0, 2 + lines.size()), b = a.east(3), clamp = a.east();
            BlockState up = block.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP);
            List.of(a, b).forEach(p -> level.setBlock(p, up, 3));
            lines.add(List.of(a, b));
            switch (id) {
                case "simulated:rope_connector" -> assertTrue(helper, rope(level, a).createRope(rope(level, b), false), "no rope");
                case "simulated:spring" -> {
                    ((SpringBlockEntity) level.getBlockEntity(a)).setPartnerPos(b, null);
                    ((SpringBlockEntity) level.getBlockEntity(b)).setPartnerPos(a, null);
                }
                case "vsfluidlink:hose_connector" -> {
                    link(level, a, t -> t.put("TargetPos", place(b)));
                    link(level, b, t -> t.put("TargetPos", place(a)));
                }
                default -> {
                    level.setBlock(clamp, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("roboleg:fluid_hose_clamp")).defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP), 3);
                    lines.set(lines.size() - 1, List.of(a, clamp, b));
                    UUID one = new UUID(1, 1), between = new UUID(2, 2), other = new UUID(3, 3);
                    link(level, a, t -> end(t, "FluidHoseId", one, "FluidHose", between, 0, true));
                    link(level, clamp, t -> end(end(t, "ClampId", between, "Clamp0", one, 0, false), "ClampId", between, "Clamp1", other, 0, true));
                    link(level, b, t -> end(t, "FluidHoseId", other, "FluidHose", between, 1, false));
                }
            }
        }
        CreateAerospace.LOGGER.info("[lines] {}", lines.size());
        helper.startSequence().thenIdle(2).thenExecute(() -> {
            for (List<BlockPos> line : lines) {
                for (BlockPos end : line) {
                    hide(helper, end);
                    assertTrue(helper, line.stream().allMatch(p -> isHidden(helper, p)) && lines.stream().filter(l -> l != line).flatMap(List::stream).noneMatch(p -> isHidden(helper, p)), "not just one line is hidden by " + level.getBlockState(end));
                    assertTrue(helper, click(player(level, end.above()), end) && line.stream().noneMatch(p -> isHidden(helper, p)), "a part stays hidden of " + level.getBlockState(end));
                }
            }
            lines.forEach(l -> l.forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 3)));
        }).thenSucceed();
    }

    private static RopeStrandHolderBehavior rope(ServerLevel level, BlockPos pos) {
        return BlockEntityBehaviour.get(level, pos, RopeStrandHolderBehavior.TYPE);
    }

    private static void link(ServerLevel level, BlockPos pos, Consumer<CompoundTag> change) {
        CompoundTag tag = level.getBlockEntity(pos).saveWithFullMetadata(level.registryAccess());
        change.accept(tag);
        level.getBlockEntity(pos).loadWithComponents(tag, level.registryAccess());
    }

    private static CompoundTag end(CompoundTag tag, String id, UUID own, String port, UUID next, int nextPort, boolean owns) {
        tag.putUUID(id, own);
        tag.putUUID(port + "Partner", next);
        tag.putInt(port + "PartnerPort", nextPort);
        tag.putBoolean(port + "Owns", owns);
        tag.putFloat(port + "Length", 3);
        return tag;
    }

    private static CompoundTag place(BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", pos.getX());
        tag.putInt("y", pos.getY());
        tag.putInt("z", pos.getZ());
        return tag;
    }

    /** A schematic may say anything: what no click would have hidden isn't taken, and a frame keeps so many and no more. */
    @GameTest(template = FIELD)
    public static void aFrameKeepsWhatItCould(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(10, 20, 10));
        AirframeBlockEntity f = row(level, on, 1, 0).getFirst();
        CompoundTag tag = f.saveWithFullMetadata(level.registryAccess()), parts = new CompoundTag();
        parts.putLongArray("minecraft:stone", Stream.of(new BlockPos(0, 2, 0), new BlockPos(0, 9, 0), new BlockPos(-9, 0, 0)).mapToLong(BlockPos::asLong).toArray());
        parts.putLongArray("create_aerospace:airframe_spacer", new long[] {new BlockPos(1, 0, 0).asLong()});
        parts.putLongArray("gone:thing", new long[] {new BlockPos(1, 0, 0).asLong()});
        parts.putLongArray("Not an id", new long[] {new BlockPos(1, 0, 0).asLong()});
        tag.put("Parts", parts);
        tag.putLongArray("AwaitedParts", new long[] {new BlockPos(0, 3, 0).asLong()});
        f.loadWithComponents(tag, level.registryAccess());
        assertTrue(helper, f.hiddenPlaces().size() == 1 && f.saveWithoutMetadata(level.registryAccess()).getCompound("Parts").getAllKeys().equals(Set.of("minecraft:stone")), "it keeps " + f.hiddenPlaces());
        assertTrue(helper, f.saveWithoutMetadata(level.registryAccess()).getLongArray("AwaitedParts").length == 0, "it waits for what it doesn't hide");
        CompoundTag picked = f.saveWithoutMetadata(level.registryAccess());
        f.removeComponentsFromTag(picked);
        assertTrue(helper, !picked.contains("Parts") && !picked.contains("AwaitedParts"), "picked up with its data it takes along what was hidden round it");
        parts.putLongArray("minecraft:stone", BlockPos.betweenClosedStream(-4, 1, -4, 4, 8, 4).mapToLong(BlockPos::asLong).toArray());
        f.loadWithComponents(tag, level.registryAccess());
        assertTrue(helper, f.hiddenPlaces().size() == HiddenParts.MANY, "it keeps " + f.hiddenPlaces().size());
        BlockPos more = on.offset(0, -2, 0), known = f.hiddenPlaces().keySet().iterator().next();
        level.setBlock(more, STONE, 3);
        level.setBlock(known, STONE, 3);
        assertTrue(helper, !click(player(level, more.above()), more) && !isHidden(helper, more), "it keeps one more");
        assertTrue(helper, isHidden(helper, known) && click(player(level, known.above()), known) && !isHidden(helper, known), "full, it doesn't let go of one");
        hide(helper, more);
        helper.succeed();
    }
}
