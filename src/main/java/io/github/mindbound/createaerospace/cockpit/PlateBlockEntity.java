package io.github.mindbound.createaerospace.cockpit;

import com.simibubi.create.api.contraption.transformable.TransformableBlockEntity;
import com.simibubi.create.content.contraptions.StructureTransform;
import dev.mccastle91.createcontrolling.panel.ConsoleShape;
import dev.mccastle91.createcontrolling.panel.ConsoleShapes;
import dev.mccastle91.createcontrolling.panel.CreatePanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.util.McCompat;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.wire.PilotPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.world.AuxiliaryLightManager;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One plate of a {@link PlateBlock}, and if it is the first one, the others with it. Always flat. */
public final class PlateBlockEntity extends CreatePanelBlockEntity implements TransformableBlockEntity {

    /** The other plates by their slots, as they stood when saved: a block turned about a level axis has to start from there. */
    private Map<Integer, BlockState> asSaved = Map.of();
    private volatile @Nullable Seen seen;

    /** What a crosshair meets, and Control Panels' own part of it that it was made from. */
    private record Seen(VoxelShape without, VoxelShape all) {}

    @SuppressWarnings("this-escape") // a console on a floor starts tilted
    public PlateBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.COCKPIT_PLATE_ENTITY.get(), pos, state);
        setShape(ConsoleShape.FLAT);
    }

    /** Whatever the designer or anyone else asks for. */
    @Override
    public boolean setShape(ConsoleShape shape) {
        return super.setShape(ConsoleShape.FLAT);
    }

    // ---- the plates of the block -------------------------------------------------------------------------------------

    /** The sides that have a plate, the first plate's first. */
    public List<Direction> sides() {
        return consoles().stream().map(c -> PlateBlock.side(c.getBlockState())).toList();
    }

    public boolean has(Direction side) {
        return sides().contains(side);
    }

    /** Also when the first plate was taken off and the next one is the first now: then nothing was turned, as ahead is where it was, and the others stay. */
    @Override
    public void setBlockState(BlockState state) {
        BlockState before = getBlockState();
        Map<PanelBlockEntity, BlockState> others = new HashMap<>();
        if (!isExtra() && before.getValue(PlateBlock.AHEAD) == state.getValue(PlateBlock.AHEAD) && before.getValue(PanelBlock.MIRRORED) == state.getValue(PanelBlock.MIRRORED)) {
            consoles().stream().filter(PanelBlockEntity::isExtra).forEach(c -> others.put(c, c.getBlockState()));
        }
        super.setBlockState(state);
        others.forEach(PanelBlockEntity::setBlockState);
    }

    /** What hangs on a plate's back has to hear that it is gone, though the block is still there. */
    @Override
    public void removePiece(PanelBlockEntity plate) {
        super.removePiece(plate);
        if (level != null && !level.isClientSide) {
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            getBlockState().updateNeighbourShapes(level, worldPosition, Block.UPDATE_ALL);
            shine();
        }
    }

    /**
     * The block gives as much light as the brightest Panel Light on its plates, whichever of them is asked. On both sides: the game itself tells the clients of it with a whole
     * chunk only, and Sable with none of a craft's. Not while it rides on a contraption: its place is one within that.
     */
    void shine() {
        if (level != null && level.getBlockEntity(worldPosition) instanceof PlateBlockEntity block && block.consoles().contains(this) && level.getAuxLightManager(worldPosition) instanceof AuxiliaryLightManager lights) {
            lights.setLightAt(worldPosition, block.consoles().stream().flatMap(c -> c.getLayout().elements().stream()).mapToInt(e -> e instanceof PanelLight light ? light.shownStrength() : 0).max().orElse(0));
            if (Sable.HELPER.getContaining(level, worldPosition) instanceof SubLevel craft) {
                craft.getPlot().getLightEngine().checkBlock(worldPosition); // the line above asks the world's own, which knows nothing of a craft
            }
        }
    }

    /** With what a stick has over its foot. */
    @Override
    public VoxelShape selectionShape() {
        VoxelShape without = super.selectionShape();
        Seen s = seen;
        if (s == null || s.without != without) {
            seen = s = new Seen(without, Shapes.or(without, PilotPart.above(this)));
        }
        return s.all;
    }

    /** The plate at a place in the block: whose body or part is there, else the one whose side is nearest. */
    @Override
    public PanelBlockEntity consoleAt(Vec3 inBlock) {
        List<PanelBlockEntity> all = consoles();
        return all.size() == 1 ? this : all.stream().min(Comparator.<PanelBlockEntity>comparingInt(c ->
                holds(ConsoleShapes.selection(c.getBlockState(), c.shape(), c.getLayout()), inBlock) || holds(PilotPart.above(c), inBlock) ? 0 : 1).thenComparingDouble(c -> depth(c, inBlock))).orElseThrow();
    }

    private static boolean holds(VoxelShape shape, Vec3 inBlock) {
        return shape.toAabbs().stream().anyMatch(b -> b.inflate(0.001).contains(inBlock));
    }

    private static double depth(PanelBlockEntity plate, Vec3 inBlock) {
        return PlateBlock.depth(inBlock, PlateBlock.side(plate.getBlockState()));
    }

    /** The side of the block at the edge, nearest to a place on it, of the plate there. */
    Direction edgeAt(Vec3 inBlock) {
        Direction side = PlateBlock.side(consoleAt(inBlock).getBlockState());
        return Arrays.stream(Direction.values()).filter(d -> d.getAxis() != side.getAxis()).min(Comparator.comparingDouble(d -> PlateBlock.depth(inBlock, d))).orElseThrow();
    }

    /** The plate whose rim is at a place on one of the block's sides; null: it is a plate's back. */
    @Nullable BlockState rimAt(Vec3 inBlock, Direction outer) {
        return has(outer) ? null : consoles().stream().min(Comparator.comparingDouble(c -> depth(c, inBlock))).orElseThrow().getBlockState();
    }

    /** Whether one more plate, with what its item carries, would lie over a part of those that are here, or one of these over a part of its. */
    boolean covers(BlockState more, ItemStack stack) {
        Direction side = PlateBlock.side(more);
        if (consoles().stream().anyMatch(c -> isUnder(side, c))) {
            return true;
        }
        CompoundTag design = McCompat.blockEntityData(stack);
        if (design == null || level == null) {
            return false;
        }
        PlateBlockEntity made = new PlateBlockEntity(worldPosition, more);
        made.loadDesign(design, level.registryAccess());
        return sides().stream().anyMatch(s -> isUnder(s, made));
    }

    private static boolean isUnder(Direction side, PanelBlockEntity console) {
        PanelFaceGeometry face = PanelFaceGeometry.of(console.getBlockState(), console.shape());
        for (PanelElement e : console.getLayout().elements()) {
            for (int corner = 0; corner < 4; corner++) {
                if (PlateBlock.depth(face.point(e.x() + (corner & 1) * e.width(), e.y() + (corner >> 1) * e.depth(), 0), side) < PlateBlock.THICK - 1.0E-4) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- saved and turned --------------------------------------------------------------------------------------------

    /** For schematics, with the slot the first plate has: it takes the first one's place without a new number, and one put on afterwards gets that number. */
    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        tag.putInt("Slot", slot());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        asSaved = new HashMap<>();
        for (Tag piece : tag.getList("Pieces", Tag.TAG_COMPOUND)) {
            asSaved.put(((CompoundTag) piece).getInt("Slot"), NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), ((CompoundTag) piece).getCompound("State")));
        }
        if (level != null && level.isClientSide) {
            shine();
        }
    }

    /** Loading turned the others as the first one's FACING turned, which is right about the upright axis only. */
    @Override
    public void transform(BlockEntity self, StructureTransform transform) {
        if (transform.rotationAxis != null && transform.rotationAxis.isHorizontal()) {
            for (PanelBlockEntity plate : consoles()) {
                if (plate.isExtra() && asSaved.get(plate.slot()) instanceof BlockState was && was.getBlock() instanceof PlateBlock block) {
                    pieceStateChanged(plate, block.transform(was, transform));
                }
            }
            if (level != null && !level.isClientSide) {
                PanelBlock.refreshConnections(level, worldPosition); // joined while they still lay on the wrong sides
            }
        }
    }
}
