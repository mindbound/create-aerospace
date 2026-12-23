package io.github.mindbound.createaerospace.aeropanel;

import com.copycatsplus.copycats.foundation.copycat.CCCopycatBlockEntity;
import com.copycatsplus.copycats.utility.BlockEntityUtils;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.client.SubLevelRemesh;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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
    /** Its part in a flap, in its model data; not there if it has none. */
    public static final ModelProperty<AeroPanelHinge> HINGE_PROPERTY = new ModelProperty<>();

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
    /** Whether a wire bearing sits on it, round the hinge of its flap ({@link #collar}), and the wires that one keeps. Not in the data: an undo would double them. */
    private boolean bearing;
    private List<Wires.Wire> wires = List.of();
    private static volatile int shapes; // another number whenever any panel, on either side, has other data or is another
    @Nullable
    private WingHinges.Collar collar;
    private int collarShapes;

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
        shapes++;
        notifyUpdate();
    }

    public AeroPanelFrame.Axes axes() {
        return AeroPanelFrame.axes(getBlockState());
    }

    // ---- the wire bearing --------------------------------------------------------------------------------------

    public boolean hasBearing() {
        return bearing;
    }

    public void setBearing() {
        bearing = true;
        wiresChanged();
    }

    /** The wires its bearing keeps; their places are steps from here. */
    public List<Wires.Wire> wires() {
        return wires;
    }

    public void setWires(List<Wires.Wire> wires) {
        this.wires = List.copyOf(wires);
        wiresChanged();
    }

    /** @param now null: it is taken off */
    public void replaceWire(Wires.Wire wire, @Nullable Wires.Wire now) {
        List<Wires.Wire> all = new ArrayList<>(wires);
        int k = all.indexOf(wire);
        if (now == null) {
            all.remove(k);
        } else {
            all.set(k, now);
        }
        setWires(all);
    }

    private void wiresChanged() {
        notifyUpdate();
        tellWires();
    }

    private void tellWires() {
        if (level != null && !level.isClientSide) {
            Wires.changed();
        } else if (level != null && bearing) {
            Wires.show(this);
        }
    }

    /** The bearing and the wires it keeps, as items. */
    public List<ItemStack> wireParts() {
        List<ItemStack> parts = new ArrayList<>();
        if (bearing) {
            parts.add(new ItemStack(AerospaceRegistry.WIRE_BEARING.get()));
        }
        if (!wires.isEmpty()) {
            parts.add(new ItemStack(AerospaceRegistry.CONTROL_WIRE.get(), wires.size()));
        }
        return parts;
    }

    public void clearWireParts() {
        bearing = false;
        setWires(List.of());
    }

    /** Where the bearing sits, or would. */
    public WingHinges.Collar collar() {
        int now = shapes;
        if (collar == null || collarShapes != now) {
            collar = WingHinges.collar(level, this);
            collarShapes = now;
        }
        return collar;
    }

    /** A part's place from steps along this panel's axes, and back. */
    public Wires.Spot fromHere(Wires.Spot steps) {
        AeroPanelFrame.Axes axes = axes();
        BlockPos by = steps.pos();
        return new Wires.Spot(worldPosition.relative(axes.u(), by.getX()).relative(axes.v(), by.getY()).relative(axes.facing(), by.getZ()), steps.part());
    }

    public Wires.Spot toHere(Wires.Spot spot) {
        AeroPanelFrame.Axes axes = axes();
        BlockPos by = spot.pos().subtract(worldPosition);
        return new Wires.Spot(new BlockPos(along(by, axes.u()), along(by, axes.v()), along(by, axes.facing())), spot.part());
    }

    private static int along(BlockPos by, Direction way) {
        return by.getX() * way.getStepX() + by.getY() * way.getStepY() + by.getZ() * way.getStepZ();
    }

    private void writeWires(CompoundTag tag) {
        if (bearing) {
            tag.putBoolean("Bearing", true);
        }
        if (!wires.isEmpty()) {
            tag.put("Wires", Wires.write(wires));
        }
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        shapes++;
        if (bearing) {
            tellWires();
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        shapes++;
        if (bearing) {
            tellWires();
        }
    }

    @Override
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        shapes++; // turned, perhaps
    }

    @Override
    public ItemRequirement getRequiredItems(BlockState state) {
        List<ItemStack> parts = wireParts();
        ItemRequirement own = super.getRequiredItems(state);
        return parts.isEmpty() ? own : own.union(new ItemRequirement(ItemRequirement.ItemUseType.CONSUME, parts));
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
        writeWires(tag); // to the client too, whose Create saves schematics
        if (clientPacket && master != null) {
            tag.putLong("Master", master.asLong());
        }
    }

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        AeroPanelShapeNbt.write(tag, data, keptShapeData);
        writeWires(tag);
    }

    @Override
    public void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        AeroPanelShapeNbt.Read read = AeroPanelShapeNbt.read(tag);
        AeroPanelShape previous = getShape();
        AeroPanelHinge hinge = data.hinge();
        data = read.data();
        keptShapeData = read.kept();
        shapes++;
        bearing = tag.getBoolean("Bearing");
        wires = bearing ? Wires.read(tag.getList("Wires", Tag.TAG_COMPOUND)) : List.of();
        if (bearing) {
            tellWires();
        }
        if (clientPacket) {
            serverUpdates++;
            master = tag.contains("Master") ? BlockPos.of(tag.getLong("Master")) : null;
        }
        // the first data from the server redraws too: a panel moved by Sable can be meshed before its data is in,
        // and Copycats+ redraws only for a new material (a blank flat panel has neither)
        if ((!getShape().equals(previous) || !Objects.equals(hinge, data.hinge()) || (clientPacket && serverUpdates == 1)) && level != null && level.isClientSide) {
            BlockEntityUtils.redraw(this); // new model data and a re-mesh
        }
    }

    @Override
    public ModelData getModelData() {
        return super.getModelData().derive().with(SHAPE_PROPERTY, getShape()).with(HINGE_PROPERTY, data.hinge()).build();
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
            shapes++;
            if (level instanceof ServerLevel) { // a schematic printed over it: what its own bearing kept isn't lost
                wireParts().forEach(part -> Block.popResource(level, worldPosition, part));
            }
            bearing = panel.bearing;
            wires = panel.wires;
            tellWires();
        }
        super.accept(other); // material, then an update
    }
}
