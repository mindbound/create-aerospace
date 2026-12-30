package io.github.mindbound.createaerospace.cell;

import com.simibubi.create.api.schematic.nbt.PartialSafeNBT;
import com.simibubi.create.foundation.blockEntity.IMergeableBE;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.client.SubLevelRemesh;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import net.neoforged.neoforge.common.world.AuxiliaryLightManager;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Keeps what is in a cell. The tag says in which turn of the block it was written, so whatever turns the block turns the pieces: once, as they are loaded. */
public final class CellBlockEntity extends BlockEntity implements PartialSafeNBT, IMergeableBE {

    /** Pieces on their way to the model, which leaves the quads made from them here. */
    public static final class Drawn {
        public final Pieces pieces;
        /** Sides on which something stands against the skin, a bit each. */
        public final int posts;
        public volatile @Nullable Object quads;

        public Drawn(Pieces pieces, int posts) {
            this.pieces = pieces;
            this.posts = posts;
        }
    }

    public static final ModelProperty<Drawn> DRAWN = new ModelProperty<>();
    private static final String TAG = "Cell";

    private volatile @Nullable Pieces pieces; // null: none have come yet, or they can't be read
    private @Nullable CompoundTag kept; // a newer Aerospace's
    private boolean cut;

    public CellBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.CELL_ENTITY.get(), pos, state);
    }

    /** Null: it goes by its block's state alone. */
    public @Nullable Pieces pieces() {
        return pieces;
    }

    /** Whether it holds a newer Aerospace's pieces, which stay as they are. */
    public boolean isKept() {
        return kept != null;
    }

    /** Whether a player took its skin out. */
    public boolean isCut() {
        return cut;
    }

    public void setCut(boolean to) {
        cut = to;
        setChanged();
    }

    public boolean holds(List<Pieces.Skin> skins) {
        return pieces instanceof Pieces p && p.isLike(skins);
    }

    public void set(Pieces to) {
        pieces = to;
        kept = null;
        cut &= !to.isEmpty(); // another skin is whole
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            glow();
        }
    }

    /** A cell gives as much light as the brightest material in it. On both sides, and a craft's own light engine has to be told, as with a cockpit plate. */
    private void glow() {
        if (level.getAuxLightManager(worldPosition) instanceof AuxiliaryLightManager lights) {
            int light = pieces == null ? 0 : pieces.light();
            if (light > 0 || lights.getLightAt(worldPosition) > 0) {
                lights.setLightAt(worldPosition, light);
                if (Sable.HELPER.getContaining(level, worldPosition) instanceof SubLevel craft) {
                    craft.getPlot().getLightEngine().checkBlock(worldPosition);
                }
            }
        }
    }

    @Override
    public ModelData getModelData() {
        return pieces == null ? ModelData.EMPTY : ModelData.of(DRAWN, new Drawn(pieces, 0));
    }

    @Override
    public void onLoad() {
        super.onLoad();
        glow();
        if (level != null && level.isClientSide) {
            SubLevelRemesh.onPanelLoaded(level, worldPosition);
        }
    }

    private CompoundTag write() {
        if (kept != null) {
            return kept.copy();
        }
        if (pieces == null) {
            return new CompoundTag();
        }
        CompoundTag t = pieces.save(AeroPanelFrame.axes(getBlockState()));
        if (cut) {
            t.putBoolean("Cut", true);
        }
        return t;
    }

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put(TAG, write());
    }

    /** A schematic printed over it. */
    @Override
    public void accept(BlockEntity other) {
        if (other instanceof CellBlockEntity c && c.pieces != null) {
            cut = c.cut;
            set(c.pieces.turned(AeroPanelFrame.axes(c.getBlockState()), AeroPanelFrame.axes(getBlockState())));
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put(TAG, write());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        CompoundTag t = tag.getCompound(TAG);
        pieces = Pieces.load(t, AeroPanelFrame.axes(getBlockState()));
        kept = pieces == null && !t.isEmpty() ? t.copy() : null;
        cut = t.getBoolean("Cut");
        if (level != null && level.isClientSide) {
            requestModelDataUpdate();
            glow();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
