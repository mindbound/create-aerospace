package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.schematics.SchematicExport;
import com.simibubi.create.content.schematics.SchematicItem;
import com.simibubi.create.content.schematics.SchematicPrinter;
import com.simibubi.create.foundation.utility.BlockHelper;
import com.simibubi.create.foundation.utility.CreatePaths;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits.EdgeAxis;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits.Surface;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShapeNbt;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelTestShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Shaping aero panels (wings step 3, part 1): the saved format's second version, in-plane edge offsets and the Coons
 * patch, the limits, points shared between neighbouring panels in every frame, placement, undo and redo, and the
 * step's check in data form (a hand-shaped wing through saving, a rotated schematic copy and a Sable craft). Edits
 * go through {@link AeroPanelEdits}, as the wrench's will.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AeroPanelShapingGameTests {

    private AeroPanelShapingGameTests() {}

    /** A 24 x 6 x 24 empty template, room for a few panels and a copy of them. */
    private static final String FIELD = "panel_field";
    private static final BlockPos BASE = new BlockPos(4, 2, 4);
    private static final double EPSILON = 1e-6;
    private static final int CELLS = AeroPanelShape.CELLS;
    private static final double RAW = 1.0 / AeroPanelShape.SCALE;

    /** A design whose edges are moved in the plane too, so the design layer's edge values are shared as well. */
    private static final AeroPanelLayer DESIGN_WITH_EDGES = designWithEdges();

    private static AeroPanelLayer designWithEdges() {
        AeroPanelLayer.Builder b = AeroPanelLayer.heightsOf(AeroPanelTestShapes.CAMBER_TWIST).toBuilder();
        for (int k = 0; k <= AeroPanelShape.CELLS; k++) {
            b.edgeU(0, k, 300 + 40 * k).edgeU(AeroPanelShape.CELLS, k, -200 - 30 * k).edgeV(k, 0, 250).edgeV(k, AeroPanelShape.CELLS, -150 - 20 * k);
        }
        return b.build();
    }

    private static final AeroPanelShape UNIQUE = AeroPanelShape.of(
            (i, j) -> 0.5 + AeroPanelShape.index(i, j) / 400.0,
            (i, j) -> 0.3 - AeroPanelShape.index(i, j) / 800.0);

    // ---- helpers ---------------------------------------------------------------------------------------------

    static BlockState frame(Direction facing, int roll, boolean mirrored) {
        return AerospaceRegistry.AERO_PANEL.get().defaultBlockState().setValue(AeroPanelBlock.FACING, facing)
                .setValue(AeroPanelBlock.ROLL, roll).setValue(AeroPanelBlock.MIRRORED, mirrored);
    }

    /** Frame number k of the eight in a plane: roll k / 2, mirrored when k is odd. */
    static BlockState frame(Direction facing, int k) {
        return frame(facing, k / 2, k % 2 == 1);
    }

    static AeroPanelBlockEntity place(GameTestHelper helper, BlockPos relative, BlockState state) {
        helper.setBlock(relative, state);
        BlockEntity be = helper.getLevel().getBlockEntity(helper.absolutePos(relative));
        if (!(be instanceof AeroPanelBlockEntity panel)) {
            throw new IllegalStateException("no aero panel block entity at " + relative + ": " + be);
        }
        return panel;
    }

    static AeroPanelBlockEntity panelAt(GameTestHelper helper, BlockPos absolute) {
        if (!(helper.getLevel().getBlockEntity(absolute) instanceof AeroPanelBlockEntity panel)) {
            throw new IllegalStateException("no aero panel at " + absolute.toShortString());
        }
        return panel;
    }

    static AeroPanelEdits.Result edit(GameTestHelper helper, AeroPanelEdits.Op... ops) {
        return AeroPanelEdits.apply(helper.getLevel(), List.of(ops));
    }

    static HolderLookup.Provider registries(GameTestHelper helper) {
        return helper.getLevel().registryAccess();
    }

    /** Where grid point (i, j) of a panel lies in the world, on its upper or lower surface. */
    static Vec3 worldPoint(BlockPos absolute, BlockState state, AeroPanelShape shape, int i, int j, boolean upper) {
        Vec3 local = AeroPanelFrame.position(AeroPanelFrame.axes(state), shape.u(i, j) * CELLS, shape.v(i, j) * CELLS,
                upper ? shape.upper(i, j) : shape.lower(i, j));
        return Vec3.atLowerCornerOf(absolute).add(local);
    }

    /**
     * Null if every shared point among the panels has equal copies in all its holders, in the data and as drawn
     * (the same place in the world on both surfaces); otherwise what is wrong.
     */
    static String invariant(ServerLevel level, List<BlockPos> panels, Map<BlockPos, AeroPanelData> dataOf) {
        List<AeroPanelSharing.Mismatch> mismatches = AeroPanelSharing.mismatches(level, panels,
                p -> dataOf != null ? dataOf.get(p) : level.getBlockEntity(p) instanceof AeroPanelBlockEntity be ? be.getData() : null);
        if (!mismatches.isEmpty()) {
            return mismatches.size() + " shared points disagree in the data, first " + mismatches.getFirst();
        }
        for (BlockPos pos : panels) {
            BlockState state = level.getBlockState(pos);
            AeroPanelData data = dataOf != null ? dataOf.get(pos) : ((AeroPanelBlockEntity) level.getBlockEntity(pos)).getData();
            for (int j = 0; j <= CELLS; j++) {
                for (int i = 0; i <= CELLS; i++) {
                    if (!AeroPanelSharing.isOnEdge(i, j)) {
                        continue;
                    }
                    for (AeroPanelSharing.Holder h : AeroPanelSharing.holders(level, pos, state, i, j).holders()) {
                        AeroPanelData other = dataOf != null ? dataOf.get(h.pos())
                                : ((AeroPanelBlockEntity) level.getBlockEntity(h.pos())).getData();
                        for (boolean upper : new boolean[] {true, false}) {
                            Vec3 a = worldPoint(pos, state, data.shape(), i, j, upper);
                            Vec3 b = worldPoint(h.pos(), h.state(), other.shape(), h.i(), h.j(), upper);
                            if (a.distanceTo(b) > EPSILON) {
                                return "point (" + i + ", " + j + ") of " + pos.toShortString() + " is drawn at " + a
                                        + " but at " + b + " by " + h.pos().toShortString() + " (" + h.i() + ", " + h.j() + ")";
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /** How many points two panels share whose copies differ. */
    static int pairDisagreements(AeroPanelBlockEntity a, AeroPanelBlockEntity b) {
        AeroPanelFrame.Axes axesA = AeroPanelFrame.axes(a.getBlockState());
        AeroPanelFrame.Axes axesB = AeroPanelFrame.axes(b.getBlockState());
        int count = 0;
        for (int j = 0; j <= CELLS; j++) {
            for (int i = 0; i <= CELLS; i++) {
                int[] ij = AeroPanelSharing.isOnEdge(i, j) ? AeroPanelSharing.mapPoint(a.getBlockPos(), axesA, i, j, b.getBlockPos(), axesB) : null;
                if (ij != null && !AeroPanelSharing.read(a.getData(), axesA, i, j).equals(AeroPanelSharing.read(b.getData(), axesB, ij[0], ij[1]))) {
                    count++;
                }
            }
        }
        return count;
    }

    static void assertInvariant(GameTestHelper helper, List<BlockPos> panels, String when) {
        String problem = invariant(helper.getLevel(), panels, null);
        helper.assertTrue(problem == null, when + ": " + problem);
    }

    static byte[] bytes(short[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(2 * values.length);
        buffer.asShortBuffer().put(values);
        return buffer.array();
    }

    static short[] randomShorts(Random random, int count, double from, double to) {
        short[] out = new short[count];
        for (int k = 0; k < count; k++) {
            out[k] = (short) Math.round((from + (to - from) * random.nextDouble()) * AeroPanelShape.SCALE);
        }
        return out;
    }

    static AeroPanelData randomData(Random random) {
        AeroPanelLayer design = AeroPanelLayer.fromRaw(randomShorts(random, 81, 0.5, 0.7), randomShorts(random, 81, 0.3, 0.5),
                randomShorts(random, 18, -0.2, 0.2), randomShorts(random, 18, -0.2, 0.2));
        AeroPanelLayer offset = AeroPanelLayer.fromRaw(randomShorts(random, 81, -0.1, 0.1), randomShorts(random, 81, -0.1, 0.1),
                randomShorts(random, 18, -0.1, 0.1), randomShorts(random, 18, -0.1, 0.1));
        return new AeroPanelData(design, offset);
    }

    static AeroPanelBlockEntity load(GameTestHelper helper, BlockPos absolute, BlockState state, CompoundTag tag) {
        BlockEntity loaded = BlockEntity.loadStatic(absolute, state, tag, registries(helper));
        if (!(loaded instanceof AeroPanelBlockEntity panel)) {
            throw new IllegalStateException("loading gave " + loaded);
        }
        return panel;
    }

    // ---- the saved format --------------------------------------------------------------------------------------

    /** The spike's version 1 reads into the design with no hand edits, and is written back as version 2. */
    @GameTest(template = "empty")
    public static void formatVersionOneReadsIntoTheDesign(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, new BlockPos(0, 1, 0), frame(Direction.UP, 0, false));
        CompoundTag tag = panel.saveWithFullMetadata(registries(helper));
        CompoundTag v1 = new CompoundTag();
        v1.putInt("Version", 1);
        v1.putInt("Grid", 9);
        v1.putByteArray("Upper", bytes(UNIQUE.rawUpper()));
        v1.putByteArray("Lower", bytes(UNIQUE.rawLower()));
        tag.put(AeroPanelShapeNbt.TAG, v1);
        AeroPanelBlockEntity loaded = load(helper, panel.getBlockPos(), panel.getBlockState(), tag);
        helper.assertTrue(loaded.getData().design().equals(AeroPanelLayer.heightsOf(UNIQUE)), "version 1 heights should become the design");
        helper.assertTrue(loaded.getData().offset().isZero(), "version 1 should read with no hand edits");
        helper.assertTrue(loaded.getShape().equals(UNIQUE), "the shown shape should be the version 1 shape");
        helper.assertTrue(!loaded.hasKeptData(), "version 1 should be read, not kept raw");
        CompoundTag written = loaded.saveWithFullMetadata(registries(helper)).getCompound(AeroPanelShapeNbt.TAG);
        helper.assertTrue(written.getInt("Version") == 2 && written.contains("Design") && !written.contains("Offset"),
                "a version 1 panel should be saved as version 2, with no offsets to save: " + written.getAllKeys());
        helper.succeed();
    }

    /** Version 2 survives saving, schematic data (writeSafe) and the client update; damaged data is kept raw. */
    @GameTest(template = "empty")
    public static void formatVersionTwoRoundTrips(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, new BlockPos(0, 1, 0), frame(Direction.WEST, 3, true));
        AeroPanelData data = randomData(new Random(7));
        panel.setData(data);
        CompoundTag tag = panel.saveWithFullMetadata(registries(helper));
        helper.assertTrue(load(helper, panel.getBlockPos(), panel.getBlockState(), tag).getData().equals(data),
                "design and offsets should survive a reload");
        CompoundTag safe = new CompoundTag();
        panel.writeSafe(safe, registries(helper));
        helper.assertTrue(AeroPanelShapeNbt.read(safe).data().equals(data), "writeSafe (schematics) should carry design and offsets");
        CompoundTag update = panel.getUpdateTag(registries(helper));
        helper.assertTrue(AeroPanelShapeNbt.read(update).data().equals(data), "the client update should carry design and offsets");

        CompoundTag damaged = tag.copy();
        damaged.getCompound(AeroPanelShapeNbt.TAG).getCompound("Offset").putByteArray("EdgeU", new byte[] {1, 2});
        AeroPanelBlockEntity kept = load(helper, panel.getBlockPos(), panel.getBlockState(), damaged);
        helper.assertTrue(kept.hasKeptData() && kept.getData().equals(AeroPanelData.DEFAULT),
                "version 2 data with a wrong length should show the default and be kept");
        helper.assertTrue(kept.saveWithFullMetadata(registries(helper)).getCompound(AeroPanelShapeNbt.TAG)
                        .equals(damaged.getCompound(AeroPanelShapeNbt.TAG)), "kept data should be written back unchanged");
        helper.succeed();
    }

    // ---- geometry --------------------------------------------------------------------------------------------

    static AeroPanelShape withOffsets(AeroPanelLayer.Builder offset) {
        return AeroPanelShape.resolve(AeroPanelLayer.heightsOf(AeroPanelShape.DEFAULT), offset.build());
    }

    static String checkPositions(AeroPanelShape shape, java.util.function.BiFunction<Integer, Integer, double[]> expected) {
        for (int j = 0; j <= CELLS; j++) {
            for (int i = 0; i <= CELLS; i++) {
                double[] uv = expected.apply(i, j);
                if (Math.abs(shape.u(i, j) - uv[0]) > EPSILON || Math.abs(shape.v(i, j) - uv[1]) > EPSILON) {
                    return "point (" + i + ", " + j + ") at (" + shape.u(i, j) + ", " + shape.v(i, j) + "), expected ("
                            + uv[0] + ", " + uv[1] + ")";
                }
            }
        }
        return null;
    }

    /** Straight edges give every point its own place; moving one edge or one point blends linearly across the panel. */
    @GameTest(template = "empty")
    public static void coonsPatchPlacesThePoints(GameTestHelper helper) {
        String identity = checkPositions(AeroPanelShape.DEFAULT, (i, j) -> new double[] {i / 8.0, j / 8.0});
        helper.assertTrue(identity == null, "straight edges: " + identity);
        helper.assertTrue(AeroPanelShape.DEFAULT.isInsideCell(), "the flat panel lies inside its cell");

        AeroPanelLayer.Builder wholeEdge = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 0; j <= CELLS; j++) {
            wholeEdge.edgeU(CELLS, j, 2048); // the edge i = 8 a quarter block out
        }
        AeroPanelShape stretched = withOffsets(wholeEdge);
        String s1 = checkPositions(stretched, (i, j) -> new double[] {1.25 * i / 8.0, j / 8.0});
        helper.assertTrue(s1 == null, "edge i = 8 moved out 0.25: " + s1);
        helper.assertTrue(!stretched.isInsideCell(), "an edge moved out of the cell is outside it");

        AeroPanelShape onePoint = withOffsets(AeroPanelLayer.ZERO.toBuilder().edgeU(CELLS, 4, 2048));
        String s2 = checkPositions(onePoint, (i, j) -> new double[] {(j == 4 ? 1.25 : 1) * i / 8.0, j / 8.0});
        helper.assertTrue(s2 == null, "point (8, 4) moved out 0.25: " + s2);

        AeroPanelShape corner = withOffsets(AeroPanelLayer.ZERO.toBuilder().edgeV(0, 0, -2048));
        String s3 = checkPositions(corner, (i, j) -> new double[] {i / 8.0, i == 0 ? -0.25 + 1.25 * j / 8.0 : j / 8.0});
        helper.assertTrue(s3 == null, "corner (0, 0) moved 0.25 along -v: " + s3);

        AeroPanelShape inward = withOffsets(AeroPanelLayer.ZERO.toBuilder().edgeV(3, CELLS, -1024));
        helper.assertTrue(inward.isInsideCell(), "an edge moved inward stays inside the cell");

        AeroPanelLayer.Builder squeezed = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 0; j <= CELLS; j++) {
            squeezed.edgeU(0, j, 4096).edgeU(CELLS, j, -4096);
        }
        AeroPanelShape thin = withOffsets(squeezed);
        for (int j = 0; j <= CELLS; j++) {
            double chord = thin.u(CELLS, j) - thin.u(0, j);
            helper.assertTrue(Math.abs(chord - 1 / 16.0) < EPSILON, "a squeezed row keeps a chord of 1/16, row " + j + " has " + chord);
        }
        Random random = new Random(3);
        for (int trial = 0; trial < 200; trial++) {
            AeroPanelShape shape = AeroPanelShape.resolve(AeroPanelLayer.fromRaw(randomShorts(random, 81, 0, 1),
                    randomShorts(random, 81, 0, 1), randomShorts(random, 18, -0.7, 0.7), randomShorts(random, 18, -0.7, 0.7)),
                    AeroPanelLayer.ZERO);
            for (int j = 0; j <= CELLS; j++) {
                for (int i = 1; i <= CELLS; i++) {
                    helper.assertTrue(shape.u(i, j) - shape.u(i - 1, j) >= 1 / 128.0 - EPSILON
                                    && shape.v(j, i) - shape.v(j, i - 1) >= 1 / 128.0 - EPSILON,
                            "rows and columns never fold (trial " + trial + ", " + i + ", " + j + ")");
                }
            }
        }
        helper.succeed();
    }

    // ---- limits ----------------------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void heightsStayWithinTheirLimits(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, new BlockPos(0, 1, 0), frame(Direction.UP, 0, false));
        BlockPos pos = panel.getBlockPos();
        AeroPanelEdits.Result r1 = edit(helper, new AeroPanelEdits.SetHeight(pos, 4, 4, Surface.UPPER, false, 3.0));
        helper.assertTrue(r1.clamped() == 1 && panel.getShape().upper(4, 4) == 1.5, "upper held to 1.5: " + panel.getShape().upper(4, 4));
        edit(helper, new AeroPanelEdits.SetHeight(pos, 4, 4, Surface.LOWER, false, 2.0));
        helper.assertTrue(panel.getShape().lower(4, 4) == 1.5, "lower held to upper (no thickness): " + panel.getShape().lower(4, 4));
        edit(helper, new AeroPanelEdits.SetHeight(pos, 4, 4, Surface.LOWER, false, -3.0));
        helper.assertTrue(panel.getShape().lower(4, 4) == -0.5, "lower held to -0.5: " + panel.getShape().lower(4, 4));
        edit(helper, new AeroPanelEdits.SetHeight(pos, 2, 2, Surface.UPPER, false, 0.6),
                new AeroPanelEdits.SetHeight(pos, 2, 2, Surface.LOWER, false, 0.4));
        AeroPanelEdits.Result locked = edit(helper, new AeroPanelEdits.SetHeight(pos, 2, 2, Surface.UPPER, true, 1.6));
        helper.assertTrue(locked.clamped() == 1 && Math.abs(panel.getShape().upper(2, 2) - 1.5) < EPSILON
                && Math.abs(panel.getShape().lower(2, 2) - 1.3) < 2 * RAW, "thickness lock keeps 0.2 and stops at 1.5: "
                + panel.getShape().upper(2, 2) + " / " + panel.getShape().lower(2, 2));
        edit(helper, new AeroPanelEdits.SetHeight(pos, 2, 2, Surface.LOWER, true, -0.7));
        helper.assertTrue(Math.abs(panel.getShape().lower(2, 2) + 0.5) < EPSILON && Math.abs(panel.getShape().upper(2, 2) + 0.3) < 2 * RAW,
                "thickness lock stops the lower surface at -0.5: " + panel.getShape().lower(2, 2) + " / " + panel.getShape().upper(2, 2));
        edit(helper, new AeroPanelEdits.SetHeight(pos, 6, 6, Surface.UPPER, false, 0.1));
        helper.assertTrue(panel.getShape().upper(6, 6) == panel.getShape().lower(6, 6), "upper stops at lower");
        helper.assertTrue(panel.getData().design().equals(AeroPanelData.DEFAULT.design()), "hand edits change only the offsets");
        AeroPanelEdits.Result nan = edit(helper, new AeroPanelEdits.SetHeight(pos, 1, 1, Surface.UPPER, false, Double.NaN),
                new AeroPanelEdits.SetHeight(pos, 9, 1, Surface.UPPER, false, 0.5));
        helper.assertTrue(nan.refused().size() == 2, "NaN and point (9, 1) are refused: " + nan.refused());
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void edgesStayWithinTheirLimits(GameTestHelper helper) {
        // facing UP, roll 0: u east, v south
        AeroPanelBlockEntity panel = place(helper, BASE, frame(Direction.UP, 0, false));
        BlockPos pos = panel.getBlockPos();
        helper.setBlock(BASE.east(), Blocks.STONE);
        AeroPanelEdits.Result blocked = edit(helper, new AeroPanelEdits.SetEdge(pos, 8, 4, EdgeAxis.U, 0.3));
        helper.assertTrue(blocked.clamped() == 1 && panel.getShape().edgeURaw(8, 4) == 0, "an edge can't move into stone");
        edit(helper, new AeroPanelEdits.SetEdge(pos, 8, 4, EdgeAxis.U, -0.3));
        helper.assertTrue(panel.getShape().edgeURaw(8, 4) == -2458, "inward is fine: " + panel.getShape().edgeURaw(8, 4));
        edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 4, EdgeAxis.U, -0.6));
        helper.assertTrue(panel.getShape().edgeURaw(0, 4) == -AeroPanelShape.MAX_OUTWARD_RAW,
                "out into air up to half a block less 1/32: " + panel.getShape().edgeURaw(0, 4));
        edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 6, EdgeAxis.U, -0.3));
        helper.setBlock(BASE.west(), Blocks.STONE); // a block placed into the cell the edge already reaches
        AeroPanelEdits.Result further = edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 6, EdgeAxis.U, -0.4));
        helper.assertTrue(further.clamped() == 1 && panel.getShape().edgeURaw(0, 6) == -2458, "an edge in a cell taken since stays: "
                + panel.getShape().edgeURaw(0, 6));
        edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 6, EdgeAxis.U, -0.1));
        helper.assertTrue(panel.getShape().edgeURaw(0, 6) == -819, "and may come back in: " + panel.getShape().edgeURaw(0, 6));
        edit(helper, new AeroPanelEdits.ClearPanel(pos)); // row 4's edge far out would fold column 4's cells (cellsNeverFoldOver)
        helper.setBlock(BASE.west(), Blocks.AIR);
        helper.setBlock(BASE.north(), Blocks.WATER);
        edit(helper, new AeroPanelEdits.SetEdge(pos, 4, 0, EdgeAxis.V, -0.25));
        helper.assertTrue(panel.getShape().edgeVRaw(4, 0) == -2048, "out into water is fine: " + panel.getShape().edgeVRaw(4, 0)
                + " (" + helper.getLevel().getBlockState(panel.getBlockPos().north()) + ")");
        edit(helper, new AeroPanelEdits.ClearPanel(pos)); // the column moved north above would fold a squeezed row
        edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 2, EdgeAxis.U, 0.5));
        AeroPanelEdits.Result chord = edit(helper, new AeroPanelEdits.SetEdge(pos, 8, 2, EdgeAxis.U, -0.5));
        helper.assertTrue(chord.clamped() == 1 && panel.getShape().edgeURaw(8, 2) == -3584,
                "a chord stays at least 1/16: " + panel.getShape().edgeURaw(8, 2));
        edit(helper, new AeroPanelEdits.ClearPanel(pos)); // the squeezed row would fold the corner's column
        helper.setBlock(BASE.west().south(), Blocks.STONE);
        edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 8, EdgeAxis.V, 0.25));
        helper.assertTrue(panel.getShape().edgeVRaw(0, 8) == 2048, "the corner moves south into air");
        AeroPanelEdits.Result diagonal = edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 8, EdgeAxis.U, -0.25));
        helper.assertTrue(diagonal.clamped() == 1 && panel.getShape().edgeURaw(0, 8) == 0,
                "a corner already out south can't move west too while stone fills the diagonal cell");
        AeroPanelEdits.Result notEdge = edit(helper, new AeroPanelEdits.SetEdge(pos, 4, 4, EdgeAxis.U, 0.1),
                new AeroPanelEdits.SetEdge(pos, 4, 0, EdgeAxis.U, 0.1));
        helper.assertTrue(notEdge.refused().size() == 2, "inner points and edges along their own direction don't move in-plane");
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void sharedEdgeMovesBothPanels(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelBlockEntity b = place(helper, BASE.east(), frame(Direction.UP, 0, false));
        edit(helper, new AeroPanelEdits.SetEdge(a.getBlockPos(), 8, 4, EdgeAxis.U, 0.25));
        helper.assertTrue(a.getShape().edgeURaw(8, 4) == 2048 && b.getShape().edgeURaw(0, 4) == 2048,
                "A's trailing edge out into B is B's leading edge in: " + b.getShape().edgeURaw(0, 4));
        edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 8, 4, Surface.UPPER, false, 0.8));
        helper.assertTrue(b.getShape().upper(0, 4) == a.getShape().upper(8, 4), "heights are shared too");
        edit(helper, new AeroPanelEdits.SetEdge(a.getBlockPos(), 8, 4, EdgeAxis.U, 0.5));
        helper.assertTrue(a.getShape().edgeURaw(8, 4) == AeroPanelShape.MAX_OUTWARD_RAW, "A's edge reaches out at most 0.5 - 1/32");
        AeroPanelEdits.Result tight = edit(helper, new AeroPanelEdits.SetEdge(b.getBlockPos(), 8, 4, EdgeAxis.U, -0.5));
        helper.assertTrue(tight.clamped() == 1 && b.getShape().edgeURaw(8, 4) == AeroPanelShape.MAX_OUTWARD_RAW - AeroPanelShape.SCALE
                + AeroPanelShape.MIN_EXTENT_RAW, "B keeps a chord of 1/16 too: " + b.getShape().edgeURaw(8, 4));
        assertInvariant(helper, List.of(a.getBlockPos(), b.getBlockPos()), "after the edits");
        helper.succeed();
    }

    // ---- shared points in every frame ------------------------------------------------------------------------

    /** For every FACING, every frame of a panel and every frame of its neighbour: edits keep the shared edge closed. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void sharedPointsFollowEveryFrame(GameTestHelper helper) {
        List<String> failures = new ArrayList<>();
        int cases = 0;
        for (Direction facing : Direction.values()) {
            for (int fa = 0; fa < 8; fa++) {
                for (int fb = 0; fb < 8; fb++) {
                    BlockState sa = frame(facing, fa);
                    AeroPanelFrame.Axes axes = AeroPanelFrame.axes(sa);
                    BlockPos relB = BASE.relative(axes.u());
                    BlockPos relC = BASE.relative(axes.v().getOpposite());
                    AeroPanelBlockEntity a = place(helper, BASE, sa);
                    AeroPanelBlockEntity b = place(helper, relB, frame(facing, fb));
                    AeroPanelBlockEntity c = place(helper, relC, frame(facing, (fb + 3) % 8));
                    BlockPos pa = a.getBlockPos();
                    edit(helper, new AeroPanelEdits.SetDesign(pa, DESIGN_WITH_EDGES));
                    edit(helper, new AeroPanelEdits.SetHeight(pa, 8, 3, Surface.UPPER, false, 0.9),
                            new AeroPanelEdits.SetHeight(pa, 8, 5, Surface.LOWER, true, 0.1),
                            new AeroPanelEdits.SetEdge(pa, 8, 3, EdgeAxis.U, 0.2),
                            new AeroPanelEdits.SetEdge(pa, 8, 6, EdgeAxis.U, -0.15),
                            new AeroPanelEdits.SetEdge(pa, 8, 0, EdgeAxis.V, -0.1),
                            new AeroPanelEdits.SetEdge(pa, 2, 0, EdgeAxis.V, -0.3),
                            new AeroPanelEdits.SetHeight(pa, 0, 0, Surface.UPPER, true, 1.2));
                    String problem = invariant(helper.getLevel(), List.of(pa, b.getBlockPos(), c.getBlockPos()), null);
                    if (problem != null) {
                        failures.add(facing + " A " + fa + " B " + fb + ": " + problem);
                    }
                    if (b.getShape().equals(AeroPanelData.DEFAULT.shape()) || c.getShape().equals(AeroPanelData.DEFAULT.shape())) {
                        failures.add(facing + " A " + fa + " B " + fb + ": a neighbour didn't change");
                    }
                    cases++;
                    helper.setBlock(BASE, Blocks.AIR);
                    helper.setBlock(relB, Blocks.AIR);
                    helper.setBlock(relC, Blocks.AIR);
                }
            }
        }
        helper.assertTrue(failures.isEmpty(), failures.size() + " of " + cases + " frame pairs fail: " + failures.subList(0, Math.min(5, failures.size())));
        helper.succeed();
    }

    /** A corner shared by four panels in random frames: one edit moves all four copies the same way. */
    @GameTest(template = FIELD)
    public static void cornerSharedByFourPanels(GameTestHelper helper) {
        Random random = new Random(11);
        for (int trial = 0; trial < 16; trial++) {
            BlockPos[] rel = {BASE, BASE.east(), BASE.south(), BASE.east().south()};
            List<BlockPos> abs = new ArrayList<>();
            for (BlockPos r : rel) {
                abs.add(place(helper, r, frame(Direction.UP, random.nextInt(8))).getBlockPos());
            }
            AeroPanelBlockEntity a = panelAt(helper, abs.get(0));
            // A's corner toward the other three: the one at +x +z
            int ci = -1, cj = -1;
            for (int j : new int[] {0, CELLS}) {
                for (int i : new int[] {0, CELLS}) {
                    Vec3 p = AeroPanelFrame.position(AeroPanelFrame.axes(a.getBlockState()), i, j, 0);
                    if (p.x > 0.5 && p.z > 0.5) {
                        ci = i;
                        cj = j;
                    }
                }
            }
            helper.assertTrue(AeroPanelSharing.holders(helper.getLevel(), abs.get(0), a.getBlockState(), ci, cj).holders().size() == 4,
                    "the corner should have four holders");
            edit(helper, new AeroPanelEdits.SetHeight(abs.get(0), ci, cj, Surface.UPPER, true, 1.1),
                    new AeroPanelEdits.SetEdge(abs.get(0), ci, cj, EdgeAxis.U, random.nextDouble() - 0.5),
                    new AeroPanelEdits.SetEdge(abs.get(0), ci, cj, EdgeAxis.V, random.nextDouble() - 0.5));
            assertInvariant(helper, abs, "trial " + trial);
            for (BlockPos p : abs) {
                helper.assertTrue(panelAt(helper, p).getData().hasHandEdits(), "every holder of the corner changed, trial " + trial);
                helper.getLevel().setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            }
        }
        helper.succeed();
    }

    /** Random edits over a holed 4 x 3 group in random frames never leave a shared point out of step. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void invariantSurvivesRandomEdits(GameTestHelper helper) {
        Random random = new Random(42);
        List<BlockPos> panels = new ArrayList<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 3; z++) {
                if (x == 1 && z == 1) {
                    continue; // a hole
                }
                panels.add(place(helper, BASE.offset(x, 0, z), frame(Direction.UP, random.nextInt(8))).getBlockPos());
            }
        }
        helper.setBlock(BASE.offset(4, 0, 1), Blocks.STONE);
        place(helper, BASE.offset(0, 0, 3), frame(Direction.SOUTH, 0, false)); // another FACING: shares nothing
        int ops = 0;
        int refused = 0;
        for (int batch = 0; batch < 250; batch++) {
            List<AeroPanelEdits.Op> list = new ArrayList<>();
            for (int k = random.nextInt(4) + 1; k > 0; k--) {
                BlockPos p = panels.get(random.nextInt(panels.size()));
                boolean edge = random.nextDouble() < 0.7;
                int i = edge && random.nextBoolean() ? (random.nextBoolean() ? 0 : CELLS) : random.nextInt(9);
                int j = edge && (i != 0 && i != CELLS) ? (random.nextBoolean() ? 0 : CELLS) : random.nextInt(9);
                double kind = random.nextDouble();
                if (kind < 0.02) {
                    list.add(new AeroPanelEdits.ClearPanel(p));
                } else if (kind < 0.55 || !AeroPanelSharing.isOnEdge(i, j)) {
                    list.add(new AeroPanelEdits.SetHeight(p, i, j, random.nextBoolean() ? Surface.UPPER : Surface.LOWER,
                            random.nextBoolean(), -0.8 + 2.6 * random.nextDouble()));
                } else {
                    EdgeAxis axis = (i == 0 || i == CELLS) && (j != 0 && j != CELLS || random.nextBoolean()) ? EdgeAxis.U : EdgeAxis.V;
                    list.add(new AeroPanelEdits.SetEdge(p, i, j, axis, -0.7 + 1.4 * random.nextDouble()));
                }
            }
            AeroPanelEdits.Result result = edit(helper, list.toArray(AeroPanelEdits.Op[]::new));
            ops += list.size();
            for (String why : result.refused()) {
                // clearing a panel can't zero a neighbour's shared points if that would fold the neighbour
                if (!why.contains("fold")) {
                    refused++;
                }
                CreateAerospace.LOGGER.info("[aero panel random edits] refused: {}", why);
            }
            if (batch % 25 == 24) {
                assertInvariant(helper, panels, "after batch " + batch);
            }
        }
        assertInvariant(helper, panels, "at the end");
        // nothing reaches into the stone east of the panel at (3, 0, 1)
        AeroPanelBlockEntity besideStone = panelAt(helper, helper.absolutePos(BASE.offset(3, 0, 1)));
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(besideStone.getBlockState());
        for (int j = 0; j <= CELLS; j++) {
            for (int i = 0; i <= CELLS; i++) {
                Vec3 p = worldPoint(besideStone.getBlockPos(), besideStone.getBlockState(), besideStone.getShape(), i, j, true);
                helper.assertTrue(p.x <= besideStone.getBlockPos().getX() + 1 + EPSILON,
                        "point (" + i + ", " + j + ") reaches into the stone: " + p + " (axes " + axes + ")");
            }
        }
        CreateAerospace.LOGGER.info("[aero panel random edits] {} edits in 250 batches, {} refused (they all name real points)", ops, refused);
        helper.assertTrue(refused == 0, refused + " random edits were refused for something other than a fold");
        helper.succeed();
    }

    // ---- placement -------------------------------------------------------------------------------------------

    static AeroPanelBlockEntity placeAsPlayer(GameTestHelper helper, BlockPos relative, BlockState state) {
        AeroPanelBlockEntity panel = place(helper, relative, state);
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        state.getBlock().setPlacedBy(helper.getLevel(), panel.getBlockPos(), state, player,
                new ItemStack(AerospaceRegistry.AERO_PANEL_ITEM.get()));
        return panel;
    }

    @GameTest(template = FIELD)
    public static void placedPanelsAdoptSharedPoints(GameTestHelper helper) {
        AeroPanelBlockEntity lone = placeAsPlayer(helper, BASE.offset(10, 0, 10), frame(Direction.UP, 2, true));
        helper.assertTrue(lone.getData().equals(AeroPanelData.DEFAULT), "a panel with no neighbours starts flat");

        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        a.setShape(AeroPanelTestShapes.CAMBER_TWIST);
        BlockPos pa = a.getBlockPos();
        edit(helper, new AeroPanelEdits.SetHeight(pa, 8, 4, Surface.UPPER, true, 0.9),
                new AeroPanelEdits.SetEdge(pa, 8, 2, EdgeAxis.U, 0.3),
                new AeroPanelEdits.SetEdge(pa, 8, 8, EdgeAxis.V, 0.2));
        AeroPanelBlockEntity b = placeAsPlayer(helper, BASE.east(), frame(Direction.UP, 1, true));
        assertInvariant(helper, List.of(pa, b.getBlockPos()), "after placing B");
        helper.assertTrue(b.getData().hasHandEdits() && !b.getData().design().equals(AeroPanelData.DEFAULT.design()),
                "B takes both layers of the shared edge");
        // B's far edge (east) has nothing to adopt: flat, no offsets
        AeroPanelFrame.Axes bAxes = AeroPanelFrame.axes(b.getBlockState());
        for (int j = 0; j <= CELLS; j++) {
            for (int i = 0; i <= CELLS; i++) {
                Vec3 p = AeroPanelFrame.position(bAxes, i, j, 0);
                if (p.x > 1 - EPSILON) {
                    helper.assertTrue(b.getShape().upper(i, j) == 9 / 16.0 && b.getShape().lower(i, j) == 7 / 16.0
                            && b.getShape().edgeURaw(i, j) == 0 && b.getShape().edgeVRaw(i, j) == 0,
                            "B's far edge should be flat, (" + i + ", " + j + ") isn't");
                }
            }
        }
        // C touches A only at a corner and B along an edge
        AeroPanelBlockEntity c = placeAsPlayer(helper, BASE.east().south(), frame(Direction.UP, 3, false));
        assertInvariant(helper, List.of(pa, b.getBlockPos(), c.getBlockPos()), "after placing C");
        helper.succeed();
    }

    // ---- undo and redo ---------------------------------------------------------------------------------------

    @GameTest(template = FIELD)
    public static void undoAndRedo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelBlockEntity b = place(helper, BASE.east(), frame(Direction.UP, 2, false));
        AeroPanelData a0 = a.getData();
        AeroPanelData b0 = b.getData();
        AeroPanelHistory history = AeroPanelHistory.of(UUID.randomUUID());
        BlockPos pa = a.getBlockPos();
        history.record(level.dimension(), 7, edit(helper, new AeroPanelEdits.SetHeight(pa, 8, 4, Surface.UPPER, false, 0.7)).changes());
        history.record(level.dimension(), 7, edit(helper, new AeroPanelEdits.SetHeight(pa, 8, 4, Surface.UPPER, false, 0.8)).changes());
        helper.assertTrue(history.undoSteps() == 1, "one stroke is one step, got " + history.undoSteps());
        AeroPanelData a1 = a.getData();
        AeroPanelData b1 = b.getData();
        AeroPanelHistory.Outcome undone = history.undo(level.getServer());
        helper.assertTrue(undone.restored() == 2 && a.getData().equals(a0) && b.getData().equals(b0), "undo puts both panels back: " + undone);
        AeroPanelHistory.Outcome redone = history.redo(level.getServer());
        helper.assertTrue(redone.restored() == 2 && a.getData().equals(a1) && b.getData().equals(b1), "redo makes the edit again: " + redone);

        history.record(level.dimension(), 8, edit(helper, new AeroPanelEdits.SetHeight(pa, 8, 5, Surface.LOWER, true, 0.2)).changes());
        AeroPanelData a2 = a.getData();
        edit(helper, new AeroPanelEdits.SetHeight(b.getBlockPos(), 4, 4, Surface.UPPER, false, 1.0)); // B changes, not recorded
        AeroPanelHistory.Outcome partial = history.undo(level.getServer());
        helper.assertTrue(partial.restored() == 1 && partial.skipped() == 1 && a.getData().equals(a1),
                "undo leaves a panel changed since as it is and says so: " + partial.describe(false));
        helper.assertTrue(partial.describe(false).contains("changed since"), "the message names the skipped panel");
        helper.assertTrue(!a2.equals(a1), "the stroke changed A");

        for (int k = 0; k < 40; k++) {
            history.record(level.dimension(), AeroPanelHistory.NO_STROKE,
                    edit(helper, new AeroPanelEdits.SetHeight(pa, 4, 4, Surface.UPPER, false, 0.5 + k / 100.0)).changes());
        }
        helper.assertTrue(history.undoSteps() == AeroPanelHistory.STEPS && history.redoSteps() == 0,
                "at most 32 steps, and a new edit clears redo: " + history.undoSteps() + " / " + history.redoSteps());
        helper.succeed();
    }

    // ---- the step's check in data form -----------------------------------------------------------------------

    /** A 3 x 2 wing (chord along x, span along z) in mixed frames, hand-shaped through the edit service. */
    static List<BlockPos> buildWing(GameTestHelper helper, BlockPos origin) {
        Random random = new Random(5);
        List<BlockPos> panels = new ArrayList<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 2; z++) {
                AeroPanelBlockEntity panel = place(helper, origin.offset(x, 0, z), frame(Direction.UP, random.nextInt(8)));
                panel.setShape(AeroPanelTestShapes.CAMBER_TWIST);
                panels.add(panel.getBlockPos());
            }
        }
        // the shared edges first take one panel's values, as placement would have
        for (BlockPos p : panels) {
            edit(helper, new AeroPanelEdits.SetDesign(p, AeroPanelLayer.heightsOf(AeroPanelTestShapes.CAMBER_TWIST)));
        }
        List<AeroPanelEdits.Op> ops = new ArrayList<>();
        for (BlockPos p : panels) {
            for (int k = 0; k < 12; k++) {
                int i = random.nextInt(9);
                int j = random.nextInt(9);
                ops.add(new AeroPanelEdits.SetHeight(p, i, j, random.nextBoolean() ? Surface.UPPER : Surface.LOWER,
                        random.nextBoolean(), 0.2 + 0.6 * random.nextDouble()));
                if (AeroPanelSharing.isOnEdge(i, j)) {
                    EdgeAxis axis = i == 0 || i == CELLS ? EdgeAxis.U : EdgeAxis.V;
                    ops.add(new AeroPanelEdits.SetEdge(p, i, j, axis, -0.4 + 0.8 * random.nextDouble()));
                }
            }
        }
        AeroPanelEdits.Result result = edit(helper, ops.toArray(AeroPanelEdits.Op[]::new));
        helper.assertTrue(result.refused().isEmpty(), "shaping the wing: " + result.refused());
        assertInvariant(helper, panels, "the hand-shaped wing");
        return panels;
    }

    @GameTest(template = FIELD)
    public static void wingSurvivesSaveAndReload(GameTestHelper helper) {
        List<BlockPos> wing = buildWing(helper, BASE);
        Map<BlockPos, AeroPanelData> reloaded = new HashMap<>();
        for (BlockPos p : wing) {
            AeroPanelBlockEntity panel = panelAt(helper, p);
            AeroPanelBlockEntity loaded = load(helper, p, panel.getBlockState(), panel.saveWithFullMetadata(registries(helper)));
            helper.assertTrue(loaded.getData().equals(panel.getData()), "panel " + p.toShortString() + " should reload unchanged");
            reloaded.put(p, loaded.getData());
        }
        String problem = invariant(helper.getLevel(), wing, reloaded);
        helper.assertTrue(problem == null, "the reloaded wing: " + problem);
        helper.succeed();
    }

    /**
     * A copy of the wing through a structure template, placed turned and mirrored: every panel keeps its data, the
     * copy's shared points agree, and every point lies where the template's own transform puts the original's.
     */
    @GameTest(template = FIELD)
    public static void wingSurvivesRotatedSchematicCopy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> wing = buildWing(helper, BASE);
        BlockPos origin = helper.absolutePos(BASE);
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, origin, new Vec3i(3, 1, 2), false, null);
        BlockPos destination = helper.absolutePos(BASE.offset(10, 0, 10));
        for (Rotation rotation : new Rotation[] {Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180}) {
            for (Mirror mirror : new Mirror[] {Mirror.NONE, Mirror.LEFT_RIGHT}) {
                StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rotation).setMirror(mirror);
                template.placeInWorld(level, destination, destination, settings, RandomSource.create(1), 2);
                List<BlockPos> copy = new ArrayList<>();
                for (BlockPos p : wing) {
                    BlockPos to = destination.offset(StructureTemplate.calculateRelativePosition(settings, p.subtract(origin)));
                    AeroPanelBlockEntity original = panelAt(helper, p);
                    AeroPanelBlockEntity copied = panelAt(helper, to);
                    helper.assertTrue(copied.getData().equals(original.getData()), rotation + " " + mirror + ": the data should be copied unchanged");
                    for (int j = 0; j <= CELLS; j++) {
                        for (int i = 0; i <= CELLS; i++) {
                            Vec3 from = worldPoint(p, original.getBlockState(), original.getShape(), i, j, true).subtract(Vec3.atLowerCornerOf(origin));
                            Vec3 expected = StructureTemplate.transform(from, mirror, rotation, BlockPos.ZERO).add(Vec3.atLowerCornerOf(destination));
                            Vec3 actual = worldPoint(to, copied.getBlockState(), copied.getShape(), i, j, true);
                            helper.assertTrue(actual.distanceTo(expected) < EPSILON, rotation + " " + mirror + ": point (" + i + ", " + j
                                    + ") of the copy of " + p.toShortString() + " at " + actual + ", expected " + expected);
                        }
                    }
                    copy.add(to);
                }
                assertInvariant(helper, copy, "the copy turned " + rotation + " " + mirror);
                for (BlockPos p : copy) {
                    level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                }
            }
        }
        helper.succeed();
    }

    /**
     * The wing through Create's own schematic route, as the schematicannon and the creative print take it: saved
     * with Create's export, loaded by its printer turned and mirrored, each block placed with the data Create prepares
     * (writeSafe). Every panel keeps its data, the copy's shared points agree, and every point lies where the
     * schematic's transform puts the original's.
     */
    @GameTest(template = FIELD)
    public static void wingSurvivesCreateSchematicCopy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> wing = buildWing(helper, BASE);
        BlockPos origin = helper.absolutePos(BASE);
        SchematicExport.SchematicExportResult saved = SchematicExport.saveSchematic(
                CreatePaths.UPLOADED_SCHEMATICS_DIR.resolve("create_aerospace_gametest"), "aero_wing.nbt", true, level,
                origin, helper.absolutePos(BASE.offset(2, 0, 1)));
        helper.assertTrue(saved != null, "Create's export should save the wing");
        int trial = 0;
        for (Rotation rotation : new Rotation[] {Rotation.COUNTERCLOCKWISE_90, Rotation.CLOCKWISE_180}) {
            for (Mirror mirror : new Mirror[] {Mirror.FRONT_BACK, Mirror.NONE}) {
                BlockPos anchor = helper.absolutePos(BASE.offset(12, 0, 12));
                ItemStack schematic = SchematicItem.create(level, saved.fileName(), "create_aerospace_gametest");
                schematic.set(AllDataComponents.SCHEMATIC_DEPLOYED, true);
                schematic.set(AllDataComponents.SCHEMATIC_ANCHOR, anchor);
                schematic.set(AllDataComponents.SCHEMATIC_ROTATION, rotation);
                schematic.set(AllDataComponents.SCHEMATIC_MIRROR, mirror);
                SchematicPrinter printer = new SchematicPrinter();
                printer.loadSchematic(schematic, level, true);
                helper.assertTrue(printer.isLoaded() && !printer.isErrored(), "Create's printer should load the schematic");
                while (printer.advanceCurrentPos()) {
                    if (printer.shouldPlaceCurrent(level)) {
                        printer.handleCurrentTarget((pos, state, be) -> {
                            if (!state.isAir()) {
                                // with the item, as the schematicannon places it (the creative print passes none)
                                BlockHelper.placeSchematicBlock(level, state, pos, new ItemStack(AerospaceRegistry.AERO_PANEL_ITEM.get()),
                                        BlockHelper.prepareBlockEntityData(level, state, be));
                            }
                        }, (pos, entity) -> {});
                    }
                }
                List<BlockPos> copy = new ArrayList<>();
                for (BlockPos p : wing) {
                    BlockPos to = anchor.offset(StructureTemplate.transform(p.subtract(origin), mirror, rotation, BlockPos.ZERO));
                    AeroPanelBlockEntity original = panelAt(helper, p);
                    AeroPanelBlockEntity copied = panelAt(helper, to);
                    helper.assertTrue(copied.getData().equals(original.getData()), rotation + " " + mirror + ": the data should be copied unchanged");
                    for (int j = 0; j <= CELLS; j++) {
                        for (int i = 0; i <= CELLS; i++) {
                            Vec3 from = worldPoint(p, original.getBlockState(), original.getShape(), i, j, false).subtract(Vec3.atLowerCornerOf(origin));
                            Vec3 expected = StructureTemplate.transform(from, mirror, rotation, BlockPos.ZERO).add(Vec3.atLowerCornerOf(anchor));
                            Vec3 actual = worldPoint(to, copied.getBlockState(), copied.getShape(), i, j, false);
                            helper.assertTrue(actual.distanceTo(expected) < EPSILON, rotation + " " + mirror + ": point (" + i + ", " + j
                                    + ") of the copy of " + p.toShortString() + " at " + actual + ", expected " + expected);
                        }
                    }
                    copy.add(to);
                }
                assertInvariant(helper, copy, "Create's copy turned " + rotation + " " + mirror);
                for (BlockPos p : copy) {
                    level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                }
                trial++;
            }
        }
        helper.assertTrue(trial == 4, "four copies");
        helper.succeed();
    }

    /** The wing assembled into a Sable craft and taken apart turned: shared points agree throughout, data unchanged. */
    @GameTest(template = FIELD)
    public static void wingSurvivesSableAssemblyAndTurnedDisassembly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> wing = buildWing(helper, BASE);
        List<AeroPanelData> datas = new ArrayList<>();
        for (BlockPos p : wing) {
            datas.add(panelAt(helper, p).getData());
        }
        BlockPos anchor = helper.absolutePos(BASE);
        BlockPos far = helper.absolutePos(BASE.offset(2, 0, 1));
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, anchor, wing,
                new BoundingBox3i(anchor.getX(), anchor.getY(), anchor.getZ(), far.getX(), far.getY(), far.getZ()));
        helper.assertTrue(level.getBlockState(anchor).isAir(), "assembly should move the wing into the craft");
        helper.runAfterDelay(5, () -> {
            BoundingBox3ic plot = craft.getPlot().getBoundingBox();
            List<BlockPos> onCraft = new ArrayList<>();
            for (BlockPos p : BlockPos.betweenClosed(plot.minX(), plot.minY(), plot.minZ(), plot.maxX(), plot.maxY(), plot.maxZ())) {
                if (level.getBlockEntity(p) instanceof AeroPanelBlockEntity) {
                    onCraft.add(p.immutable());
                }
            }
            helper.assertTrue(onCraft.size() == 6, "six panels on the craft, found " + onCraft.size());
            assertInvariant(helper, onCraft, "on the craft");
            helper.assertTrue(sameData(onCraft, datas, helper), "the panels' data on the craft");
            BlockPos plotAnchor = new BlockPos(plot.minX(), plot.minY(), plot.minZ());
            SimAssemblyHelper.disassembleSubLevel(level, craft, plotAnchor, anchor, Rotation.CLOCKWISE_90, false);
            List<BlockPos> back = new ArrayList<>();
            for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-3, 0, -3), anchor.offset(3, 0, 3))) {
                if (level.getBlockEntity(p) instanceof AeroPanelBlockEntity) {
                    back.add(p.immutable());
                }
            }
            helper.assertTrue(back.size() == 6, "six panels back in the world, found " + back.size());
            assertInvariant(helper, back, "taken apart turned 90 degrees");
            helper.assertTrue(sameData(back, datas, helper), "the panels' data after taking the craft apart");
        });
        helper.runAfterDelay(25, helper::succeed); // Sable drops the emptied craft a few ticks later
    }

    static boolean sameData(List<BlockPos> panels, List<AeroPanelData> expected, GameTestHelper helper) {
        List<AeroPanelData> left = new ArrayList<>(expected);
        for (BlockPos p : panels) {
            if (!left.remove(panelAt(helper, p).getData())) {
                return false;
            }
        }
        return left.isEmpty();
    }

    // ---- folds, joins, permissions, saved size ---------------------------------------------------------------

    /** A planform that would fold a cell over is drawn flat; edits stop short of folding one. */
    @GameTest(template = FIELD)
    public static void cellsNeverFoldOver(GameTestHelper helper) {
        AeroPanelShape folded = withOffsets(AeroPanelLayer.ZERO.toBuilder().edgeU(0, 0, 1638).edgeV(0, 0, 1638));
        helper.assertTrue(!folded.isPlanformValid(), "a corner moved 0.2 in along both axes folds its cell");
        String flat = checkPositions(folded, (i, j) -> new double[] {i / 8.0, j / 8.0});
        helper.assertTrue(flat == null, "a folded planform is drawn with every point at its own place: " + flat);

        AeroPanelBlockEntity panel = place(helper, BASE, frame(Direction.UP, 0, false));
        BlockPos pos = panel.getBlockPos();
        edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 0, EdgeAxis.V, 0.2));
        AeroPanelEdits.Result corner = edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 0, EdgeAxis.U, 0.2));
        helper.assertTrue(corner.clamped() == 1 && panel.getShape().isPlanformValid() && panel.getShape().edgeURaw(0, 0) > 0,
                "the corner's second move stops before the cell folds: " + panel.getShape().edgeURaw(0, 0));
        edit(helper, new AeroPanelEdits.ClearPanel(pos));
        edit(helper, new AeroPanelEdits.SetEdge(pos, 0, 1, EdgeAxis.U, 0.5));
        AeroPanelEdits.Result tip = edit(helper, new AeroPanelEdits.SetEdge(pos, 1, 0, EdgeAxis.V, 0.5));
        helper.assertTrue(tip.clamped() == 1 && panel.getShape().isPlanformValid(), "rounding a corner stops before its cell folds: "
                + panel.getShape().edgeVRaw(1, 0));
        helper.succeed();
    }

    /** A neighbour whose shared edge disagrees (pasted next to the wing) takes the whole edge on the first edit. */
    @GameTest(template = FIELD)
    public static void firstEditJoinsADisagreeingEdge(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelBlockEntity b = place(helper, BASE.east(), frame(Direction.UP, 3, true));
        a.setShape(AeroPanelTestShapes.CAMBER_TWIST);
        b.setShape(AeroPanelTestShapes.WAVE);
        List<BlockPos> both = List.of(a.getBlockPos(), b.getBlockPos());
        helper.assertTrue(invariant(helper.getLevel(), both, null) != null, "the two edges start apart");
        edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 8, 4, Surface.UPPER, false, 0.7));
        assertInvariant(helper, both, "after one edit at the joint");
        helper.succeed();
    }

    /** An edit reaching a panel the caller may not change (another's claim, say) is refused whole. */
    @GameTest(template = FIELD)
    public static void editsRespectWhoMayChangeAPanel(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelBlockEntity b = place(helper, BASE.east(), frame(Direction.UP, 0, false));
        BlockPos forbidden = b.getBlockPos();
        AeroPanelEdits.Result shared = AeroPanelEdits.apply(helper.getLevel(),
                List.of(new AeroPanelEdits.SetHeight(a.getBlockPos(), 8, 4, Surface.UPPER, false, 0.9)), p -> !p.equals(forbidden));
        helper.assertTrue(shared.refused().size() == 1 && shared.changes().isEmpty(), "a shared point with B is refused: " + shared);
        AeroPanelEdits.Result inner = AeroPanelEdits.apply(helper.getLevel(),
                List.of(new AeroPanelEdits.SetHeight(a.getBlockPos(), 4, 4, Surface.UPPER, false, 0.9)), p -> !p.equals(forbidden));
        helper.assertTrue(inner.refused().isEmpty() && inner.changes().size() == 1, "A's inner points are fine: " + inner);
        helper.succeed();
    }

    /** Saves leave out what is all zero: no hand edits, no in-plane offsets. */
    @GameTest(template = "empty")
    public static void savesLeaveOutZeroParts(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, new BlockPos(0, 1, 0), frame(Direction.UP, 0, false));
        CompoundTag plain = panel.saveWithFullMetadata(registries(helper)).getCompound(AeroPanelShapeNbt.TAG);
        helper.assertTrue(!plain.contains("Offset") && !plain.getCompound("Design").contains("EdgeU")
                && !plain.getCompound("Design").contains("EdgeV"), "an unedited panel saves only its design heights: " + plain.getAllKeys());
        edit(helper, new AeroPanelEdits.SetHeight(panel.getBlockPos(), 4, 4, Surface.UPPER, false, 0.8));
        CompoundTag heights = panel.saveWithFullMetadata(registries(helper)).getCompound(AeroPanelShapeNbt.TAG);
        helper.assertTrue(heights.contains("Offset") && !heights.getCompound("Offset").contains("EdgeU"),
                "a height edit saves offsets without edge arrays: " + heights.getCompound("Offset").getAllKeys());
        AeroPanelBlockEntity loaded = load(helper, panel.getBlockPos(), panel.getBlockState(), panel.saveWithFullMetadata(registries(helper)));
        helper.assertTrue(loaded.getData().equals(panel.getData()), "and reads back the same");
        helper.succeed();
    }

    /** Placed against a panel's side, a panel continues it in its plane and frame; against its face, it doesn't. */
    @GameTest(template = FIELD)
    public static void placingAgainstAPanelSideContinuesIt(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 3, true));
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        ItemStack stack = new ItemStack(AerospaceRegistry.AERO_PANEL_ITEM.get());
        BlockPos at = a.getBlockPos();
        BlockState side = AerospaceRegistry.AERO_PANEL.get().getStateForPlacement(new net.minecraft.world.item.context.BlockPlaceContext(
                player, net.minecraft.world.InteractionHand.MAIN_HAND, stack,
                new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(at).add(0.5, 0, 0), Direction.EAST, at, false)));
        helper.assertTrue(side.getValue(AeroPanelBlock.FACING) == Direction.UP && side.getValue(AeroPanelBlock.ROLL) == 3
                && side.getValue(AeroPanelBlock.MIRRORED), "against the side: the clicked panel's frame, got " + side);
        BlockState top = AerospaceRegistry.AERO_PANEL.get().getStateForPlacement(new net.minecraft.world.item.context.BlockPlaceContext(
                player, net.minecraft.world.InteractionHand.MAIN_HAND, stack,
                new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(at).add(0, 0.5, 0), Direction.UP, at, false)));
        helper.assertTrue(top.getValue(AeroPanelBlock.FACING) == Direction.UP && !top.getValue(AeroPanelBlock.MIRRORED),
                "against the top face: placed as usual, got " + top);
        helper.succeed();
    }

    /** One shared edge: the new panel slopes away from it, no step; corners only: never turned inside out. */
    @GameTest(template = FIELD)
    public static void adoptionBlendsWithoutStepsOrHoles(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        BlockPos pa = a.getBlockPos();
        for (int j = 0; j <= CELLS; j++) {
            edit(helper, new AeroPanelEdits.SetHeight(pa, 8, j, Surface.UPPER, true, 0.9));
        }
        AeroPanelBlockEntity b = placeAsPlayer(helper, BASE.east(), frame(Direction.UP, 0, false));
        // B's edge i = 0 is A's raised edge; the next column in should lie between it and B's flat far edge
        double near = b.getShape().upper(1, 4);
        helper.assertTrue(near < 0.9 + 1e-3 && near > 9 / 16.0 + 0.01, "B slopes down from the shared edge, no step: " + near);

        AeroPanelBlockEntity c = place(helper, BASE.offset(5, 0, 5), frame(Direction.UP, 0, false));
        AeroPanelBlockEntity d = place(helper, BASE.offset(7, 0, 7), frame(Direction.UP, 0, false));
        edit(helper, new AeroPanelEdits.SetHeight(c.getBlockPos(), 8, 8, Surface.UPPER, true, 1.3),
                new AeroPanelEdits.SetHeight(d.getBlockPos(), 0, 0, Surface.LOWER, true, -0.3));
        AeroPanelBlockEntity middle = placeAsPlayer(helper, BASE.offset(6, 0, 6), frame(Direction.UP, 0, false));
        for (int j = 0; j <= CELLS; j++) {
            for (int i = 0; i <= CELLS; i++) {
                helper.assertTrue(middle.getShape().upper(i, j) - middle.getShape().lower(i, j) > 0.05,
                        "a panel adopting only corners keeps its thickness at (" + i + ", " + j + ")");
            }
        }
        assertInvariant(helper, List.of(c.getBlockPos(), d.getBlockPos(), middle.getBlockPos()), "corner adoption");
        helper.succeed();
    }

    /** Undo after a neighbour joined (placed after the edit) keeps the edge closed; a turned panel is left alone. */
    @GameTest(template = FIELD)
    public static void undoKeepsEdgesClosedAndSkipsTurnedPanels(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelHistory history = AeroPanelHistory.of(UUID.randomUUID());
        history.record(level.dimension(), 3, edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 8, 4, Surface.UPPER, true, 1.0)).changes());
        AeroPanelBlockEntity c = placeAsPlayer(helper, BASE.east(), frame(Direction.UP, 2, false)); // adopts the edited edge
        AeroPanelHistory.Outcome undone = history.undo(level.getServer());
        helper.assertTrue(undone.restored() == 1 && undone.joined() == 1, "undo puts A back and C follows at the edge: " + undone.describe(false));
        assertInvariant(helper, List.of(a.getBlockPos(), c.getBlockPos()), "after undo");

        AeroPanelBlockEntity e = place(helper, BASE.offset(5, 0, 0), frame(Direction.UP, 0, false));
        history.record(level.dimension(), 4, edit(helper, new AeroPanelEdits.SetHeight(e.getBlockPos(), 4, 4, Surface.UPPER, true, 1.0)).changes());
        AeroPanelData edited = e.getData();
        helper.getLevel().setBlock(e.getBlockPos(), e.getBlockState().setValue(AeroPanelBlock.ROLL, 1), 2); // turned in place
        AeroPanelBlockEntity turned = panelAt(helper, e.getBlockPos());
        turned.setData(edited);
        AeroPanelHistory.Outcome skip = history.undo(level.getServer());
        helper.assertTrue(skip.restored() == 0 && skip.skipped() == 1 && turned.getData().equals(edited),
                "a panel turned since is left alone: " + skip.describe(false));
        helper.succeed();
    }

    // ---- from the review: adoption, diagonal cells, joins, limits ----------------------------------------------

    /** Two neighbours reaching into the cell from two sides would fold a panel placed there; the reach is pulled back. */
    @GameTest(template = FIELD)
    public static void adoptionPullsBackReachesThatWouldFold(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE.west(), frame(Direction.UP, 0, false));
        AeroPanelBlockEntity c = place(helper, BASE.north(), frame(Direction.UP, 0, false));
        edit(helper, new AeroPanelEdits.SetEdge(a.getBlockPos(), 8, 1, EdgeAxis.U, 0.47),
                new AeroPanelEdits.SetEdge(c.getBlockPos(), 1, 8, EdgeAxis.V, 0.47));
        helper.assertTrue(a.getShape().edgeURaw(8, 1) > 0 && c.getShape().edgeVRaw(1, 8) > 0, "both reach into the empty cell");
        AeroPanelBlockEntity b = placeAsPlayer(helper, BASE, frame(Direction.UP, 0, false));
        helper.assertTrue(b.getShape().isPlanformValid() && !b.getShape().areExtentsHeld(), "the new panel isn't folded");
        helper.assertTrue(a.getShape().edgeURaw(8, 1) == 0 && c.getShape().edgeVRaw(1, 8) == 0, "the reaches went back to the cell's edges");
        assertInvariant(helper, List.of(a.getBlockPos(), b.getBlockPos(), c.getBlockPos()), "after placing between them");
        helper.succeed();
    }

    /** No point of an edge reaches into a taken diagonal cell when a corner of that edge is out across it. */
    @GameTest(template = FIELD)
    public static void edgesStayOutOfTakenDiagonalCells(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, BASE, frame(Direction.UP, 0, false)); // u east, v south
        helper.setBlock(BASE.east().north(), Blocks.STONE);
        BlockPos pos = panel.getBlockPos();
        edit(helper, new AeroPanelEdits.SetEdge(pos, 8, 0, EdgeAxis.V, -0.5));
        for (int j = 7; j >= 1; j--) {
            edit(helper, new AeroPanelEdits.SetEdge(pos, 8, j, EdgeAxis.U, 0.5));
        }
        for (int j = 0; j <= CELLS; j++) {
            for (int i = 0; i <= CELLS; i++) {
                Vec3 p = worldPoint(pos, panel.getBlockState(), panel.getShape(), i, j, true);
                boolean inStone = p.x > pos.getX() + 1 + EPSILON && p.z < pos.getZ() - EPSILON;
                helper.assertTrue(!inStone, "point (" + i + ", " + j + ") lies in the stone: " + p);
            }
        }
        helper.succeed();
    }

    /** A pasted panel whose edge would end up narrower than 1/16 when joined isn't joined: the edit is refused. */
    @GameTest(template = FIELD)
    public static void joinsNeverNarrowAPanel(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        edit(helper, new AeroPanelEdits.SetEdge(a.getBlockPos(), 8, 4, EdgeAxis.U, 0.47));
        AeroPanelBlockEntity b = place(helper, BASE.east(), frame(Direction.UP, 0, false));
        b.setData(b.getData().withOffset(AeroPanelLayer.ZERO.toBuilder().edgeU(CELLS, 4, -AeroPanelShape.MAX_EDGE_RAW).build()));
        AeroPanelEdits.Result result = edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 8, 2, Surface.UPPER, false, 0.6));
        helper.assertTrue(result.refused().size() == 1 && result.refused().getFirst().contains("narrower"),
                "joining B would draw its edge away from A's: " + result.refused());
        helper.assertTrue(!b.getShape().areExtentsHeld(), "B is left as it was");
        helper.succeed();
    }

    /** A join at a corner of four panels opens no new seam: the corner's other holders take it too. */
    @GameTest(template = FIELD)
    public static void joiningACornerKeepsItsOtherHolders(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelBlockEntity d = place(helper, BASE.south(), frame(Direction.UP, 0, false));
        AeroPanelBlockEntity b = place(helper, BASE.east(), frame(Direction.UP, 0, false));
        AeroPanelBlockEntity e = place(helper, BASE.east().south(), frame(Direction.UP, 0, false));
        edit(helper, new AeroPanelEdits.SetDesign(a.getBlockPos(), AeroPanelLayer.heightsOf(AeroPanelTestShapes.CAMBER_TWIST)));
        // B and E agree with each other but not with A and D, as if pasted
        AeroPanelData pasted = AeroPanelData.ofDesign(AeroPanelTestShapes.WAVE);
        b.setData(pasted);
        e.setData(pasted);
        edit(helper, new AeroPanelEdits.SetHeight(b.getBlockPos(), 4, 8, Surface.UPPER, false, 0.6)); // joins E to B's edge first
        helper.assertTrue(pairDisagreements(b, e) == 0, "B and E agree before the join: " + pairDisagreements(b, e));
        helper.assertTrue(pairDisagreements(a, b) > 0, "A and B don't, yet");
        edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 8, 4, Surface.UPPER, false, 0.7));
        helper.assertTrue(pairDisagreements(b, e) == 0, "B and E still agree after A's edge joined B: " + pairDisagreements(b, e));
        assertInvariant(helper, List.of(a.getBlockPos(), b.getBlockPos()), "A and B joined");
        helper.succeed();
    }

    /** A huge requested height can't wrap round: asked for the bottom, both surfaces go to the bottom. */
    @GameTest(template = "empty")
    public static void hugeValuesStayInRange(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, new BlockPos(0, 1, 0), frame(Direction.UP, 0, false));
        edit(helper, new AeroPanelEdits.SetHeight(panel.getBlockPos(), 4, 4, Surface.UPPER, true, -1e30));
        helper.assertTrue(panel.getShape().lower(4, 4) == AeroPanelShape.MIN_HEIGHT && panel.getShape().upper(4, 4) < 0,
                "asked for the bottom, got " + panel.getShape().lower(4, 4) + " / " + panel.getShape().upper(4, 4));
        edit(helper, new AeroPanelEdits.SetEdge(panel.getBlockPos(), 8, 4, EdgeAxis.U, -1e30));
        helper.assertTrue(panel.getShape().edgeURaw(8, 4) < 0, "a huge edge offset inward goes inward: " + panel.getShape().edgeURaw(8, 4));
        helper.succeed();
    }

    /** A wall panel in the top block layer can still have its top edge edited, be cleared and get a design. */
    @GameTest(template = "empty")
    public static void topLayerPanelsCanBeEdited(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos top = new BlockPos(helper.absolutePos(BlockPos.ZERO).getX(), level.getMaxBuildHeight() - 1, helper.absolutePos(BlockPos.ZERO).getZ());
        level.setBlockAndUpdate(top, frame(Direction.NORTH, 0, false)); // v is up: its j = 8 edge faces the build limit
        AeroPanelBlockEntity panel = panelAt(helper, top);
        AeroPanelEdits.Result result = AeroPanelEdits.apply(level, List.of(new AeroPanelEdits.SetHeight(top, 4, 8, Surface.UPPER, true, 0.8),
                new AeroPanelEdits.SetEdge(top, 4, 8, EdgeAxis.V, 0.2), new AeroPanelEdits.ClearPanel(top),
                new AeroPanelEdits.SetDesign(top, AeroPanelLayer.heightsOf(AeroPanelTestShapes.WAVE))));
        helper.assertTrue(result.refused().isEmpty(), "nothing refused at the build limit: " + result.refused());
        helper.assertTrue(panel.getData().design().equals(AeroPanelLayer.heightsOf(AeroPanelTestShapes.WAVE)), "the design was set");
        level.setBlockAndUpdate(top, Blocks.AIR.defaultBlockState());
        helper.succeed();
    }

    /** Undo for a player leaves panels they may not change, and steps of another dimension, alone. */
    @GameTest(template = FIELD)
    public static void undoRespectsPermissionAndDimension(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelHistory history = AeroPanelHistory.of(UUID.randomUUID());
        history.record(level.dimension(), 1, edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 4, 4, Surface.UPPER, true, 1.0)).changes());
        AeroPanelData edited = a.getData();
        AeroPanelHistory.Outcome elsewhere = history.undo(level.getServer(), net.minecraft.world.level.Level.NETHER, p -> true);
        helper.assertTrue(!elsewhere.hadStep() && a.getData().equals(edited) && history.undoSteps() == 1,
                "a step made in the overworld isn't undone from the Nether");
        AeroPanelHistory.Outcome refused = history.undo(level.getServer(), level.dimension(), p -> !p.equals(a.getBlockPos()));
        helper.assertTrue(refused.restored() == 0 && refused.skipped() == 1 && a.getData().equals(edited),
                "a panel the player may not change is left alone: " + refused.describe(false));
        helper.succeed();
    }

    /** A stroke merges into its step only while nobody else changed its panels in between. */
    @GameTest(template = FIELD)
    public static void strokesDontSwallowOthersEdits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelHistory mine = AeroPanelHistory.of(UUID.randomUUID());
        mine.record(level.dimension(), 9, edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 4, 4, Surface.UPPER, true, 0.7)).changes());
        edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 2, 2, Surface.UPPER, true, 0.9)); // someone else, mid-stroke
        mine.record(level.dimension(), 9, edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 4, 4, Surface.UPPER, true, 0.8)).changes());
        helper.assertTrue(mine.undoSteps() == 2, "the stroke goes on in a new step after another's edit: " + mine.undoSteps());
        mine.undo(level.getServer());
        helper.assertTrue(Math.abs(a.getShape().upper(2, 2) - 0.9) < 1e-3, "undoing my last part keeps the other edit");
        helper.succeed();
    }

    /** A panel placed from an item carrying shape data keeps it, beside an edited neighbour. */
    @GameTest(template = FIELD)
    public static void placedItemsKeepTheirShape(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 8, 4, Surface.UPPER, true, 0.9));
        AeroPanelData carried = AeroPanelData.ofDesign(AeroPanelTestShapes.WAVE);
        ItemStack stack = new ItemStack(AerospaceRegistry.AERO_PANEL_ITEM.get());
        CompoundTag beTag = new CompoundTag();
        AeroPanelShapeNbt.write(beTag, carried, null);
        beTag.putString("id", "create_aerospace:aero_panel");
        stack.set(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA, net.minecraft.world.item.component.CustomData.of(beTag));
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
        BlockPos against = a.getBlockPos();
        net.minecraft.world.InteractionResult placed = ((net.minecraft.world.item.BlockItem) stack.getItem()).place(
                new net.minecraft.world.item.context.BlockPlaceContext(player, net.minecraft.world.InteractionHand.MAIN_HAND, stack,
                        new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(against).add(0.5, 0, 0), Direction.EAST, against, false)));
        helper.assertTrue(placed.consumesAction(), "the item places a panel: " + placed);
        AeroPanelBlockEntity b = panelAt(helper, against.east());
        helper.assertTrue(b.getData().equals(carried), "the item's shape is kept, nothing adopted");
        helper.succeed();
    }

    // ---- timing ----------------------------------------------------------------------------------------------

    /** Times server edits (logged, not judged): a corner shared by four panels and an inner point of one. */
    @GameTest(template = FIELD)
    public static void editTiming(GameTestHelper helper) {
        BlockPos[] rel = {BASE, BASE.east(), BASE.south(), BASE.east().south()};
        for (int k = 0; k < 4; k++) {
            place(helper, rel[k], frame(Direction.UP, 2 * k + (k % 2)));
        }
        AeroPanelBlockEntity a = panelAt(helper, helper.absolutePos(BASE));
        int ci = -1, cj = -1;
        for (int j : new int[] {0, CELLS}) {
            for (int i : new int[] {0, CELLS}) {
                Vec3 p = AeroPanelFrame.position(AeroPanelFrame.axes(a.getBlockState()), i, j, 0);
                if (p.x > 0.5 && p.z > 0.5) {
                    ci = i;
                    cj = j;
                }
            }
        }
        int runs = 2000;
        for (int warm = 0; warm < 500; warm++) {
            edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), ci, cj, Surface.UPPER, true, 0.5 + (warm % 7) / 100.0));
        }
        long t0 = System.nanoTime();
        for (int k = 0; k < runs; k++) {
            edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), ci, cj, Surface.UPPER, true, 0.5 + (k % 7) / 100.0));
        }
        long t1 = System.nanoTime();
        for (int k = 0; k < runs; k++) {
            edit(helper, new AeroPanelEdits.SetEdge(a.getBlockPos(), ci, cj, EdgeAxis.U, (k % 7 - 3) / 20.0));
        }
        long t2 = System.nanoTime();
        for (int k = 0; k < runs; k++) {
            edit(helper, new AeroPanelEdits.SetHeight(a.getBlockPos(), 4, 4, Surface.UPPER, true, 0.5 + (k % 7) / 100.0));
        }
        long t3 = System.nanoTime();
        CreateAerospace.LOGGER.info("[aero panel edit timing] corner height, 4 holders: {} us; corner in-plane, 4 holders: {} us; inner point, 1 panel: {} us (mean of {})",
                String.format("%.1f", (t1 - t0) / 1e3 / runs), String.format("%.1f", (t2 - t1) / 1e3 / runs),
                String.format("%.1f", (t3 - t2) / 1e3 / runs), runs);
        helper.succeed();
    }
}
