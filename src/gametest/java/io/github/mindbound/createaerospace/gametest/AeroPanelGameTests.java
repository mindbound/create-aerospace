package io.github.mindbound.createaerospace.gametest;

import com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableVec3;
import com.simibubi.create.content.contraptions.StructureTransform;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShapeNbt;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelTestShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * The aero panel's data: saving and loading, schematics and client updates carry the shape, unknown formats survive,
 * and every way of turning a block (Create, vanilla, Sable with Simulated) turns the grid with it, checked against
 * each one's own maths. Rendering is checked by eye in a client.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AeroPanelGameTests {

    private AeroPanelGameTests() {}

    private static final BlockPos PANEL = new BlockPos(0, 3, 0);
    private static final double EPSILON = 1e-6;

    /** Different heights at every point, so a wrong permutation can't pass. */
    private static final AeroPanelShape UNIQUE = AeroPanelShape.of(
            (i, j) -> 0.5 + AeroPanelShape.index(i, j) / 400.0,
            (i, j) -> 0.3 - AeroPanelShape.index(i, j) / 800.0);

    private static AeroPanelBlockEntity placePanel(GameTestHelper helper, Direction facing) {
        helper.setBlock(PANEL, AerospaceRegistry.AERO_PANEL.get().defaultBlockState().setValue(AeroPanelBlock.FACING, facing));
        BlockEntity be = helper.getLevel().getBlockEntity(helper.absolutePos(PANEL));
        if (!(be instanceof AeroPanelBlockEntity panel)) {
            helper.fail("the aero panel has no aero panel block entity but " + be, PANEL);
            throw new IllegalStateException();
        }
        return panel;
    }

    private static HolderLookup.Provider registries(GameTestHelper helper) {
        return helper.getLevel().registryAccess();
    }

    private static AeroPanelBlockEntity load(GameTestHelper helper, BlockState state, CompoundTag tag) {
        BlockEntity loaded = BlockEntity.loadStatic(helper.absolutePos(PANEL), state, tag, registries(helper));
        if (!(loaded instanceof AeroPanelBlockEntity panel)) {
            helper.fail("loading gave " + loaded, PANEL);
            throw new IllegalStateException();
        }
        return panel;
    }

    @GameTest(template = "empty")
    public static void savedPanelKeepsShapeAndMaterial(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.NORTH);
        panel.setMaterial(Blocks.STONE.defaultBlockState());
        panel.setConsumedItem(new ItemStack(Items.STONE));
        panel.setShape(AeroPanelTestShapes.CAMBER_TWIST);

        CompoundTag tag = panel.saveWithFullMetadata(registries(helper));
        CompoundTag data = tag.getCompound(AeroPanelShapeNbt.TAG);
        helper.assertTrue(data.getInt("Version") == 2, "the saved shape should say Version 2: " + data);
        helper.assertTrue(data.getInt("Grid") == 9, "the saved shape should say Grid 9: " + data);
        CompoundTag design = data.getCompound("Design");
        helper.assertTrue(design.getByteArray("Upper").length == 162 && design.getByteArray("Lower").length == 162,
                "the design should hold 81 16-bit heights per surface: " + design.getAllKeys());
        helper.assertTrue(!data.contains("Offset") && !design.contains("EdgeU") && !design.contains("EdgeV"),
                "parts that are all zero (no hand edits, no in-plane offsets) are left out: " + data.getAllKeys());

        AeroPanelBlockEntity loaded = load(helper, panel.getBlockState(), tag);
        helper.assertTrue(loaded.getShape().equals(AeroPanelTestShapes.CAMBER_TWIST), "the shape should survive a reload");
        helper.assertTrue(loaded.getMaterial() == Blocks.STONE.defaultBlockState(),
                "the material should survive a reload, got " + loaded.getMaterial());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void schematicDataKeepsShape(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.UP);
        panel.setShape(AeroPanelTestShapes.WAVE);
        CompoundTag safe = new CompoundTag();
        panel.writeSafe(safe, registries(helper));
        helper.assertTrue(AeroPanelShapeNbt.read(safe).shape().equals(AeroPanelTestShapes.WAVE),
                "writeSafe (schematics) should carry the shape");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void clientUpdateCarriesShape(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.EAST);
        panel.setShape(AeroPanelTestShapes.TALL);
        CompoundTag update = panel.getUpdateTag(registries(helper));
        helper.assertTrue(AeroPanelShapeNbt.read(update).shape().equals(AeroPanelTestShapes.TALL),
                "the client update tag should carry the shape: " + update.getAllKeys());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void missingShapeReadsAsDefault(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.UP);
        panel.setShape(AeroPanelTestShapes.CAMBER_TWIST);
        CompoundTag tag = panel.saveWithFullMetadata(registries(helper));
        tag.remove(AeroPanelShapeNbt.TAG);
        helper.assertTrue(load(helper, panel.getBlockState(), tag).getShape().equals(AeroPanelShape.DEFAULT),
                "a panel saved without shape data should get the default shape");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void newerShapeFormatSurvivesUnchanged(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.UP);
        CompoundTag future = new CompoundTag();
        future.putInt("Version", 99);
        future.putInt("Grid", 17);
        future.putByteArray("Upper", new byte[] {1, 2, 3});
        future.putString("Note", "written by a later Aerospace");
        CompoundTag tag = panel.saveWithFullMetadata(registries(helper));
        tag.put(AeroPanelShapeNbt.TAG, future.copy());

        AeroPanelBlockEntity loaded = load(helper, panel.getBlockState(), tag);
        helper.assertTrue(loaded.getShape().equals(AeroPanelShape.DEFAULT), "an unknown format should render as the default");
        CompoundTag written = loaded.saveWithFullMetadata(registries(helper)).getCompound(AeroPanelShapeNbt.TAG);
        helper.assertTrue(written.equals(future), "an unknown format should be written back unchanged, got " + written);
        helper.succeed();
    }

    /** Every panel frame: 6 facings x 4 rolls x 2 mirror flags (waterlogging aside). */
    private static List<BlockState> frames() {
        List<BlockState> states = new ArrayList<>();
        for (Direction facing : Direction.values()) {
            for (int roll = 0; roll < 4; roll++) {
                for (boolean mirrored : new boolean[] {false, true}) {
                    states.add(AerospaceRegistry.AERO_PANEL.get().defaultBlockState().setValue(AeroPanelBlock.FACING, facing)
                            .setValue(AeroPanelBlock.ROLL, roll).setValue(AeroPanelBlock.MIRRORED, mirrored));
                }
            }
        }
        return states;
    }

    /** Null if every grid point of {@code moved} sits where {@code map} takes the same point of {@code state}. */
    private static String checkFrame(BlockState state, BlockState moved, UnaryOperator<Vec3> map) {
        for (int j = 0; j < AeroPanelShape.GRID; j++) {
            for (int i = 0; i < AeroPanelShape.GRID; i++) {
                for (double h : new double[] {-0.5, 0.3, 1.5}) {
                    Vec3 expected = map.apply(AeroPanelFrame.position(AeroPanelFrame.axes(state), i, j, h));
                    Vec3 actual = AeroPanelFrame.position(AeroPanelFrame.axes(moved), i, j, h);
                    if (actual.distanceTo(expected) > EPSILON) {
                        return "point (" + i + ", " + j + ", " + h + ") is at " + actual + ", should be at " + expected;
                    }
                }
            }
        }
        return null;
    }

    private static String describe(BlockState state) {
        return state.getValue(AeroPanelBlock.FACING) + "/" + state.getValue(AeroPanelBlock.ROLL)
                + (state.getValue(AeroPanelBlock.MIRRORED) ? "/mirrored" : "");
    }

    private static String describe(StructureTransform t) {
        return t.rotationAxis + " " + t.rotation + " " + t.mirror;
    }

    /**
     * Rotating or mirroring a panel the way Create does (schematics, contraptions) turns its block state so that every
     * grid point lands where Create's own vector maths moves it. Then the whole path once: the block entity, loaded
     * with the old data and transformed after the state, keeps its shape, and Copycats+ turns the material.
     */
    @GameTest(template = "empty")
    public static void createTransformsTurnTheGrid(GameTestHelper helper) {
        List<StructureTransform> transforms = List.of(
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.CLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.CLOCKWISE_180, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.COUNTERCLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, null, Rotation.NONE, Mirror.FRONT_BACK),
                new StructureTransform(BlockPos.ZERO, null, Rotation.NONE, Mirror.LEFT_RIGHT),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.CLOCKWISE_90, Mirror.LEFT_RIGHT),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.X, Rotation.CLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.X, Rotation.COUNTERCLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Z, Rotation.CLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Z, Rotation.COUNTERCLOCKWISE_90, Mirror.NONE));
        List<String> failures = new ArrayList<>();
        for (BlockState state : frames()) {
            for (StructureTransform transform : transforms) {
                String failure = checkFrame(state, transform.apply(state), transform::applyWithoutOffset);
                if (failure != null) {
                    failures.add(describe(state) + " " + describe(transform) + ": " + failure);
                }
            }
        }
        helper.assertTrue(failures.isEmpty(), failures.size() + " transforms misplace the grid: " + failures);

        AeroPanelBlockEntity panel = placePanel(helper, Direction.NORTH);
        panel.setMaterial(Blocks.OAK_LOG.defaultBlockState());
        panel.setConsumedItem(new ItemStack(Items.OAK_LOG));
        panel.setShape(UNIQUE);
        CompoundTag tag = panel.saveWithFullMetadata(registries(helper));
        StructureTransform aboutX = transforms.get(6);
        AeroPanelBlockEntity moved = load(helper, aboutX.apply(panel.getBlockState()), tag);
        aboutX.apply(moved);
        helper.assertTrue(moved.getShape().equals(UNIQUE), "the shape data should not change when a panel turns");
        helper.assertTrue(moved.getMaterial().getValue(BlockStateProperties.AXIS) == Direction.Axis.Z,
                "a log material should turn with the panel (Y about X to Z), got " + moved.getMaterial());
        helper.succeed();
    }

    /**
     * Vanilla structure placement (structure blocks, /place template) turns blocks with state.mirror(m).rotate(r):
     * every Rotation and Mirror pair turns the grid's axes the way vanilla turns directions.
     */
    @GameTest(template = "empty")
    public static void vanillaRotationAndMirrorTurnTheGrid(GameTestHelper helper) {
        List<String> failures = new ArrayList<>();
        for (BlockState state : frames()) {
            for (Rotation rotation : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    AeroPanelFrame.Axes before = AeroPanelFrame.axes(state);
                    AeroPanelFrame.Axes after = AeroPanelFrame.axes(state.mirror(mirror).rotate(rotation));
                    UnaryOperator<Direction> turn = d -> rotation.rotate(mirror.mirror(d));
                    if (after.facing() != turn.apply(before.facing()) || after.u() != turn.apply(before.u())
                            || after.v() != turn.apply(before.v())) {
                        failures.add(describe(state) + " " + mirror + " " + rotation + ": " + after);
                    }
                }
            }
        }
        helper.assertTrue(failures.isEmpty(), failures.size() + " rotations or mirrors misplace the grid: " + failures);
        helper.succeed();
    }

    /**
     * Taking a Sable craft apart with a turn (Simulated's physics assembler, merging glue) turns the panel with it:
     * Sable turns the block state with Block.rotate. A stone block east of the panel ends up south of it after a
     * clockwise turn, the panel's axes turn the same way, and its shape data is unchanged.
     */
    @GameTest(template = "empty")
    public static void sableDisassemblyTurnsThePanel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AeroPanelBlockEntity panel = placePanel(helper, Direction.UP);
        panel.setShape(UNIQUE);
        AeroPanelFrame.Axes before = AeroPanelFrame.axes(panel.getBlockState());
        helper.setBlock(PANEL.east(), Blocks.STONE);
        BlockPos at = helper.absolutePos(PANEL);
        BlockPos east = at.east();
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, at, List.of(at, east),
                new BoundingBox3i(at.getX(), at.getY(), at.getZ(), east.getX(), east.getY(), east.getZ()));
        helper.assertTrue(level.getBlockState(at).isAir(), "assembly should move the panel into the craft");
        helper.runAfterDelay(5, () -> {
            BoundingBox3ic plot = craft.getPlot().getBoundingBox();
            BlockPos anchor = new BlockPos(plot.minX(), plot.minY(), plot.minZ());
            SimAssemblyHelper.disassembleSubLevel(level, craft, anchor, at, Rotation.CLOCKWISE_90, false);
            helper.assertTrue(level.getBlockState(at.south()).is(Blocks.STONE),
                    "the stone should end up south of the panel, found " + level.getBlockState(at.south()));
            BlockState state = level.getBlockState(at);
            helper.assertTrue(state.getBlock() instanceof AeroPanelBlock, "the panel should be back, found " + state);
            AeroPanelFrame.Axes after = AeroPanelFrame.axes(state);
            UnaryOperator<Direction> turn = Rotation.CLOCKWISE_90::rotate;
            helper.assertTrue(after.facing() == turn.apply(before.facing()) && after.u() == turn.apply(before.u())
                    && after.v() == turn.apply(before.v()), "the panel's axes should turn with the craft, got " + after);
            helper.assertTrue(level.getBlockEntity(at) instanceof AeroPanelBlockEntity back && back.getShape().equals(UNIQUE),
                    "the shape data should come back unchanged");
        });
        // Sable drops the emptied craft on a later tick; ending sooner leaves it to the shutdown save, which fails.
        helper.runAfterDelay(25, helper::succeed);
    }

    /** On a floor or ceiling the chord (u) runs along the player's look, leading edge (i = 0) ahead. */
    @GameTest(template = "empty")
    public static void floorPanelsFollowTheLook(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack stack = new ItemStack(AerospaceRegistry.AERO_PANEL_ITEM.get());
        for (Direction clicked : new Direction[] {Direction.UP, Direction.DOWN}) {
            for (Direction look : Direction.Plane.HORIZONTAL) {
                player.setYRot(look.toYRot());
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(helper.absolutePos(PANEL)), clicked,
                        helper.absolutePos(PANEL), false);
                BlockState state = AerospaceRegistry.AERO_PANEL.get().getStateForPlacement(
                        new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit));
                AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
                helper.assertTrue(axes.facing() == clicked && axes.u() == look.getOpposite() && !state.getValue(AeroPanelBlock.MIRRORED),
                        "placed on " + clicked + " looking " + look + ": " + axes);
            }
        }
        helper.succeed();
    }

    /** The model's assembly transforms put the UP-facing frame where AeroPanelFrame says each panel frame has it. */
    @GameTest(template = "empty")
    public static void modelFrameMatchesTheTable(GameTestHelper helper) {
        List<String> failures = new ArrayList<>();
        for (BlockState state : frames()) {
            for (int i = 0; i < AeroPanelShape.GRID; i += 4) {
                for (int j = 0; j < AeroPanelShape.GRID; j += 4) {
                    for (double h : new double[] {-0.5, 0.25, 1.5}) {
                        MutableVec3 p = new MutableVec3(i / 8.0, h, j / 8.0);
                        AeroPanelFrame.assembly(state).apply(p);
                        Vec3 expected = AeroPanelFrame.position(AeroPanelFrame.axes(state), i, j, h);
                        if (p.toVec3().distanceTo(expected) > EPSILON) {
                            failures.add(describe(state) + " (" + i + ", " + j + ", " + h + "): model " + p.toVec3() + ", table " + expected);
                        }
                    }
                }
            }
        }
        helper.assertTrue(failures.isEmpty(), "model frame and table disagree: " + failures);
        helper.succeed();
    }

    /**
     * Sky light passes through a panel without losing a level: below it, as bright as beside it. A stone block next
     * to the panel shows when the light engine has caught up (the sky light under it drops).
     */
    @GameTest(template = "empty")
    public static void lightPassesThroughPanels(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.UP);
        BlockState state = panel.getBlockState();
        BlockPos at = helper.absolutePos(PANEL);
        helper.assertTrue(state.getLightBlock(helper.getLevel(), at) == 0, "a panel should not block light");
        helper.assertTrue(state.propagatesSkylightDown(helper.getLevel(), at), "a panel should let sky light down");
        helper.setBlock(PANEL.east(), Blocks.STONE);
        BlockPos below = helper.absolutePos(PANEL.below());
        BlockPos underStone = helper.absolutePos(PANEL.below().east());
        BlockPos beside = helper.absolutePos(PANEL.below().south());
        helper.succeedWhen(() -> {
            int open = helper.getLevel().getBrightness(LightLayer.SKY, beside);
            int shaded = helper.getLevel().getBrightness(LightLayer.SKY, underStone);
            helper.assertTrue(shaded < open, "waiting for the light engine (under the stone " + shaded + ", open " + open + ")");
            int under = helper.getLevel().getBrightness(LightLayer.SKY, below);
            helper.assertTrue(under == open, "sky light under the panel " + under + ", beside it " + open);
        });
    }

    /** Sable takes the panel's mass and volume from Aerospace's physics_block_properties file, for every state but those of a flap that is out. */
    @GameTest(template = "empty")
    public static void sableMassComesFromTheData(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.UP);
        double mass = PhysicsBlockPropertyHelper.getMass(helper.getLevel(), helper.absolutePos(PANEL), panel.getBlockState());
        helper.assertTrue(Math.abs(mass - 0.125) < 1e-9, "an aero panel should weigh 0.125 to Sable, got " + mass);
        List<BlockState> states = AerospaceRegistry.AERO_PANEL.get().getStateDefinition().getPossibleStates();
        helper.assertTrue(states.size() == 288, "a panel should have 288 states (6 facings, 4 rolls, mirrored, waterlogged, 3 parts)");
        for (BlockState state : states) {
            double stateMass = PhysicsBlockPropertyHelper.getMass(helper.getLevel(), helper.absolutePos(PANEL), state);
            double volume = PhysicsBlockPropertyHelper.getVolume(state);
            double due = state.getValue(AeroPanelBlock.PART) == AeroPanelBlock.Part.OUT ? 0 : 0.125; // the flap's own body has it
            helper.assertTrue(Math.abs(stateMass - due) < 1e-9 && Math.abs(volume - 0.125) < 1e-9,
                    "every panel state should have mass " + due + " and volume 0.125, " + state + " has " + stateMass + " and " + volume);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void shapesStayValid(GameTestHelper helper) {
        AeroPanelShape wild = AeroPanelShape.of((i, j) -> i == 0 ? 7.0 : 0.2, (i, j) -> j == 0 ? -7.0 : 0.9);
        for (int j = 0; j < AeroPanelShape.GRID; j++) {
            for (int i = 0; i < AeroPanelShape.GRID; i++) {
                double up = wild.upper(i, j);
                double lo = wild.lower(i, j);
                helper.assertTrue(up <= AeroPanelShape.MAX_HEIGHT && lo >= AeroPanelShape.MIN_HEIGHT && lo <= up,
                        "point (" + i + ", " + j + ") should be clamped, got " + lo + " to " + up);
            }
        }
        helper.assertTrue(AeroPanelShape.DEFAULT.isInsideCell() && !AeroPanelTestShapes.TALL.isInsideCell(),
                "isInsideCell should tell the flat shape from the tall one");
        for (AeroPanelShape shape : AeroPanelTestShapes.BY_NAME.values()) {
            CompoundTag tag = new CompoundTag();
            AeroPanelShapeNbt.write(tag, AeroPanelData.ofDesign(shape), null);
            helper.assertTrue(AeroPanelShapeNbt.read(tag).shape().equals(shape), "every test shape should round-trip");
        }
        helper.succeed();
    }
}
