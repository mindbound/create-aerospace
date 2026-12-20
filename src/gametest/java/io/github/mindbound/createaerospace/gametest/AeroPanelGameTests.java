package io.github.mindbound.createaerospace.gametest;

import com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableVec3;
import com.simibubi.create.content.contraptions.StructureTransform;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * The aero panel's data: saving and loading, schematics and client updates carry the shape, unknown formats survive,
 * and structure transforms (schematic rotation, contraptions) move the grid with the block, checked against Create's
 * own vector maths. Rendering is checked by eye in a client.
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
        helper.assertTrue(data.getInt("Version") == 1, "the saved shape should say Version 1: " + data);
        helper.assertTrue(data.getInt("Grid") == 9, "the saved shape should say Grid 9: " + data);
        helper.assertTrue(data.getByteArray("Upper").length == 162 && data.getByteArray("Lower").length == 162,
                "Upper and Lower should hold 81 16-bit values each");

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

    /**
     * Rotating or mirroring a panel the way Create does (the block state first, then the block entity, loaded with
     * the old data, gets transform) puts every grid point where Create's own vector maths moves it.
     */
    @GameTest(template = "empty")
    public static void transformsMoveTheGridWithTheBlock(GameTestHelper helper) {
        List<StructureTransform> transforms = List.of(
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.CLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.CLOCKWISE_180, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, Rotation.COUNTERCLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, null, Rotation.NONE, Mirror.FRONT_BACK),
                new StructureTransform(BlockPos.ZERO, null, Rotation.NONE, Mirror.LEFT_RIGHT),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.X, Rotation.CLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.X, Rotation.COUNTERCLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Z, Rotation.CLOCKWISE_90, Mirror.NONE),
                new StructureTransform(BlockPos.ZERO, Direction.Axis.Z, Rotation.COUNTERCLOCKWISE_90, Mirror.NONE));
        List<String> failures = new ArrayList<>();
        for (Direction facing : Direction.values()) {
            AeroPanelBlockEntity panel = placePanel(helper, facing);
            panel.setShape(UNIQUE);
            CompoundTag tag = panel.saveWithFullMetadata(registries(helper));
            for (StructureTransform transform : transforms) {
                BlockState moved = transform.apply(panel.getBlockState());
                AeroPanelBlockEntity result = load(helper, moved, tag);
                transform.apply(result);
                String failure = checkGrid(facing, moved.getValue(AeroPanelBlock.FACING), transform, result.getShape());
                if (failure != null) {
                    failures.add(facing + " " + describe(transform) + ": " + failure);
                }
            }
        }
        helper.assertTrue(failures.isEmpty(), failures.size() + " transforms misplace the grid: " + failures);
        helper.succeed();
    }

    private static String checkGrid(Direction oldFacing, Direction newFacing, StructureTransform transform, AeroPanelShape moved) {
        for (int j = 0; j < AeroPanelShape.GRID; j++) {
            for (int i = 0; i < AeroPanelShape.GRID; i++) {
                for (boolean upper : new boolean[] {true, false}) {
                    double h = upper ? UNIQUE.upper(i, j) : UNIQUE.lower(i, j);
                    Vec3 world = transform.applyWithoutOffset(AeroPanelFrame.position(oldFacing, i, j, h));
                    double[] grid = AeroPanelFrame.gridCoordinates(newFacing, world);
                    int ni = (int) Math.round(grid[0]);
                    int nj = (int) Math.round(grid[1]);
                    if (Math.abs(grid[0] - ni) > EPSILON || Math.abs(grid[1] - nj) > EPSILON
                            || ni < 0 || nj < 0 || ni >= AeroPanelShape.GRID || nj >= AeroPanelShape.GRID) {
                        return "point (" + i + ", " + j + ") lands off the grid at " + world;
                    }
                    double nh = upper ? moved.upper(ni, nj) : moved.lower(ni, nj);
                    if (Math.abs(grid[2] - nh) > EPSILON) {
                        return "point (" + i + ", " + j + ") lands on (" + ni + ", " + nj + ") at height " + grid[2]
                                + ", where the moved shape has " + nh;
                    }
                }
            }
        }
        return null;
    }

    private static String describe(StructureTransform t) {
        return t.rotationAxis + " " + t.rotation + " " + t.mirror;
    }

    /** The model's assembly transforms put the UP-facing frame where AeroPanelFrame says each FACING has it. */
    @GameTest(template = "empty")
    public static void modelFrameMatchesTheTable(GameTestHelper helper) {
        List<String> failures = new ArrayList<>();
        for (Direction facing : Direction.values()) {
            for (int i = 0; i < AeroPanelShape.GRID; i += 4) {
                for (int j = 0; j < AeroPanelShape.GRID; j += 4) {
                    for (double h : new double[] {-0.5, 0.25, 1.5}) {
                        MutableVec3 p = new MutableVec3(i / 8.0, h, j / 8.0);
                        AeroPanelFrame.assembly(facing).apply(p);
                        Vec3 expected = AeroPanelFrame.position(facing, i, j, h);
                        if (p.toVec3().distanceTo(expected) > EPSILON) {
                            failures.add(facing + " (" + i + ", " + j + ", " + h + "): model " + p.toVec3() + ", table " + expected);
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

    /** Sable takes the panel's mass and volume from Aerospace's physics_block_properties file, for every state. */
    @GameTest(template = "empty")
    public static void sableMassComesFromTheData(GameTestHelper helper) {
        AeroPanelBlockEntity panel = placePanel(helper, Direction.UP);
        double mass = PhysicsBlockPropertyHelper.getMass(helper.getLevel(), helper.absolutePos(PANEL), panel.getBlockState());
        helper.assertTrue(Math.abs(mass - 0.125) < 1e-9, "an aero panel should weigh 0.125 to Sable, got " + mass);
        BlockState other = panel.getBlockState().setValue(AeroPanelBlock.FACING, Direction.WEST)
                .setValue(BlockStateProperties.WATERLOGGED, true);
        double volume = PhysicsBlockPropertyHelper.getVolume(other);
        helper.assertTrue(Math.abs(volume - 0.125) < 1e-9, "every panel state should have volume 0.125, got " + volume);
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
            AeroPanelShapeNbt.write(tag, shape, null);
            helper.assertTrue(AeroPanelShapeNbt.read(tag).shape().equals(shape), "every test shape should round-trip");
        }
        helper.succeed();
    }
}
