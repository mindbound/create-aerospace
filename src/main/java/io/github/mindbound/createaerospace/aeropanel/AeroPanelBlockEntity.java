package io.github.mindbound.createaerospace.aeropanel;

import com.copycatsplus.copycats.foundation.copycat.CCCopycatBlockEntity;
import com.copycatsplus.copycats.utility.BlockEntityUtils;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.client.SubLevelRemesh;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

import javax.annotation.Nullable;

/**
 * An aero panel's block entity: the copied material (Copycats+) and the panel's shape data ({@link AeroPanelData}:
 * the design and the hand-edit offsets). The data goes into saves, client updates and schematics ({@link #writeSafe});
 * the resolved {@link AeroPanelShape} goes into the model data for rendering. Both are kept in the panel's own grid
 * axes, which the block state turns, so rotating a panel never touches them (Copycats+ still turns the material).
 * Edits that keep neighbouring panels' shared points together go through {@link AeroPanelEdits}.
 */
public class AeroPanelBlockEntity extends CCCopycatBlockEntity {

    /** The panel's shape, in its model data. */
    public static final ModelProperty<AeroPanelShape> SHAPE_PROPERTY = new ModelProperty<>();

    private AeroPanelData data = AeroPanelData.DEFAULT;
    /** Shape data in a format this version can't read, kept to be written back unchanged. */
    @Nullable
    private CompoundTag keptShapeData;
    private int serverUpdates;
    /** Client only: the shape shaping predicts, shown until the server's answer is in. */
    @Nullable
    private AeroPanelData predicted;
    /** The panel this one is a flap's copy of; never saved, so a copy that was moved or loaded belongs to no flap. */
    @Nullable
    private BlockPos master;

    public AeroPanelBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.AERO_PANEL_ENTITY.get(), pos, state);
    }

    /** What the panel shows: the design plus the hand edits (on a client while shaping, the predicted ones). */
    public AeroPanelShape getShape() {
        return getShownData().shape();
    }

    /** The data shown: on a client while shaping, the prediction of what the server will send; otherwise the data. */
    public AeroPanelData getShownData() {
        return predicted != null ? predicted : data;
    }

    /** Client only: shows a predicted shape until {@link #clearPrediction}, whatever the server sends meanwhile. */
    public void setPrediction(AeroPanelData prediction) {
        AeroPanelShape shown = getShape();
        predicted = prediction;
        if (!prediction.shape().equals(shown)) {
            BlockEntityUtils.redraw(this);
        }
    }

    /** Client only: shows the server's data again. */
    public void clearPrediction() {
        if (predicted != null) {
            AeroPanelShape shown = getShape();
            predicted = null;
            if (!data.shape().equals(shown)) {
                BlockEntityUtils.redraw(this);
            }
        }
    }

    public boolean hasPrediction() {
        return predicted != null;
    }

    public AeroPanelData getData() {
        return data;
    }

    /** True while the panel holds shape data from a newer Aerospace, which it keeps unchanged and won't edit. */
    public boolean hasKeptData() {
        return keptShapeData != null;
    }

    /**
     * Sets this panel's data alone and sends it to clients. Points it shares with neighbouring panels are left out
     * of step unless the caller sets theirs too; {@link AeroPanelEdits} does.
     */
    public void setData(AeroPanelData data) {
        this.data = data;
        this.keptShapeData = null;
        notifyUpdate();
    }

    /** The panel this one is a flap's copy of, or null. */
    @Nullable
    public BlockPos master() {
        return master;
    }

    /** Whether it still looks as the panel it is a copy of. */
    public boolean isCopyOf(AeroPanelBlockEntity panel) {
        return panel.worldPosition.equals(master) && getMaterial() == panel.getMaterial() && data == panel.data;
    }

    /** Makes it a flap's copy of a panel: its looks, without the item its material came from. */
    public void copy(AeroPanelBlockEntity panel) {
        master = panel.worldPosition;
        setMaterialInternal(panel.getMaterial());
        setData(panel.data);
    }

    /** How many shape updates the client has had from the server (shaping drops its prediction once one arrives). */
    public int serverUpdates() {
        return serverUpdates;
    }

    /** A fixed shape as the design, with the hand edits cleared (dev tools and tests). */
    public void setShape(AeroPanelShape shape) {
        setData(AeroPanelData.ofDesign(shape));
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        AeroPanelShapeNbt.write(tag, data, keptShapeData);
        if (clientPacket && master != null) {
            tag.putLong("Master", master.asLong());
        }
    }

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        AeroPanelShapeNbt.write(tag, data, keptShapeData);
    }

    @Override
    public void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        AeroPanelShapeNbt.Read read = AeroPanelShapeNbt.read(tag);
        AeroPanelShape previous = getShape();
        data = read.data();
        keptShapeData = read.kept();
        if (clientPacket) {
            serverUpdates++;
            master = tag.contains("Master") ? BlockPos.of(tag.getLong("Master")) : null;
        }
        // the first data from the server redraws too: a panel moved by Sable can be meshed before its data is in,
        // and Copycats+ redraws only for a new material (a blank flat panel has neither)
        if ((!getShape().equals(previous) || (clientPacket && serverUpdates == 1)) && level != null && level.isClientSide) {
            BlockEntityUtils.redraw(this); // new model data and a re-mesh
        }
    }

    @Override
    public ModelData getModelData() {
        return super.getModelData().derive().with(SHAPE_PROPERTY, getShape()).build();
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
            data = panel.data;
            keptShapeData = panel.keptShapeData == null ? null : panel.keptShapeData.copy();
        }
        super.accept(other); // material, then an update
    }
}
