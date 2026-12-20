package io.github.mindbound.createaerospace.aeropanel;

import com.copycatsplus.copycats.foundation.copycat.CCCopycatBlockEntity;
import com.copycatsplus.copycats.utility.BlockEntityUtils;
import com.simibubi.create.content.contraptions.StructureTransform;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.client.SubLevelRemesh;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

import javax.annotation.Nullable;

/**
 * An aero panel's block entity: the copied material (Copycats+) and the panel's {@link AeroPanelShape}. The shape
 * goes into saves, client updates and schematics ({@link #writeSafe}), and into the model data for rendering.
 */
public class AeroPanelBlockEntity extends CCCopycatBlockEntity {

    /** The panel's shape, in its model data. */
    public static final ModelProperty<AeroPanelShape> SHAPE_PROPERTY = new ModelProperty<>();

    private AeroPanelShape shape = AeroPanelShape.DEFAULT;
    /** Shape data in a format this version can't read, kept to be written back unchanged. */
    @Nullable
    private CompoundTag keptShapeData;

    public AeroPanelBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.AERO_PANEL_ENTITY.get(), pos, state);
    }

    public AeroPanelShape getShape() {
        return shape;
    }

    public void setShape(AeroPanelShape shape) {
        this.shape = shape;
        this.keptShapeData = null;
        notifyUpdate();
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        AeroPanelShapeNbt.write(tag, shape, keptShapeData);
    }

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        AeroPanelShapeNbt.write(tag, shape, keptShapeData);
    }

    @Override
    public void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        AeroPanelShapeNbt.Read read = AeroPanelShapeNbt.read(tag);
        AeroPanelShape previous = shape;
        shape = read.shape();
        keptShapeData = read.kept();
        if (!shape.equals(previous) && level != null && level.isClientSide) {
            BlockEntityUtils.redraw(this); // new model data and a re-mesh
        }
    }

    @Override
    public ModelData getModelData() {
        return super.getModelData().derive().with(SHAPE_PROPERTY, shape).build();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide) {
            SubLevelRemesh.onPanelLoaded(level, worldPosition);
        }
    }

    @Override
    public void accept(BlockEntity other) {
        if (other instanceof AeroPanelBlockEntity panel) {
            shape = panel.shape;
            keptShapeData = panel.keptShapeData == null ? null : panel.keptShapeData.copy();
        }
        super.accept(other); // material, then an update
    }

    /** Called after the block state was transformed, so FACING is already the new one. */
    @Override
    public void transform(BlockEntity blockEntity, StructureTransform transform) {
        BlockState state = getBlockState();
        // shortcut: data in a newer format is kept but not rotated or mirrored with the block, so a newer Aerospace
        // reads it in its old orientation; record the transform for it once a Version 2 exists.
        if (keptShapeData == null && state.hasProperty(AeroPanelBlock.FACING)) {
            Direction oldFacing = AeroPanelFrame.unmap(transform, state.getValue(AeroPanelBlock.FACING));
            shape = AeroPanelFrame.transform(shape, oldFacing, transform);
        }
        super.transform(blockEntity, transform); // material, then an update
    }
}
