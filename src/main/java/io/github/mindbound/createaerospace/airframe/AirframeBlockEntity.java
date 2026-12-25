package io.github.mindbound.createaerospace.airframe;

import com.simibubi.create.api.schematic.nbt.PartialSafeNBT;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.api.schematic.requirement.SpecialBlockEntityItemRequirement;
import com.simibubi.create.foundation.blockEntity.IMergeableBE;
import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.client.SubLevelRemesh;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * A frame's block entity: its {@link AirframeData}. The server lets a hoop nobody has pulled go by what stands around the row, and keeps the state's weight right;
 * the client looks what the frame has to draw up along the row ({@link Look}), as the next frames, their hoops or the light there change.
 */
public final class AirframeBlockEntity extends BlockEntity implements PartialSafeNBT, IMergeableBE, SpecialBlockEntityItemRequirement {

    /** What it draws, in its model data. */
    public static final ModelProperty<Look.Drawn> LOOK = new ModelProperty<>();
    private static final int EVERY = 10, AT_FIRST = 20;

    private AirframeData data = AirframeData.DEFAULT;
    private @Nullable CompoundTag kept; // data of a newer Aerospace
    private long pulled = -EVERY; // server: when it was last changed by hand
    private @Nullable AirframeData predicted; // client: while pulling
    private volatile @Nullable Look drawn; // client
    private int age;
    private static final Set<AirframeBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>()); // a client's

    public AirframeBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.AIRFRAME_ENTITY.get(), pos, state);
    }

    public AirframeData getData() {
        return data;
    }

    /** The data shown: on a client while pulling what the server will make of it, else the data. */
    public AirframeData shown() {
        return predicted != null ? predicted : data;
    }

    /** What a client last made of it; null: nothing yet. */
    public @Nullable Look drawn() {
        return drawn;
    }

    /** Whether it holds data from a newer Aerospace, which it keeps unchanged. */
    public boolean hasKeptData() {
        return kept != null;
    }

    /** Whether a cover is on it, also one of a newer Aerospace. */
    boolean isCovered() {
        return data.cover() != null || kept != null && kept.contains("Cover");
    }

    /** By a player's hand, or an undo. */
    public void setData(AirframeData to) {
        if (level != null) {
            pulled = level.getGameTime();
        }
        change(to);
    }

    private void change(AirframeData to) {
        data = to;
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    // ---- server ------------------------------------------------------------------------------------------------------

    void serverTick() {
        if (Math.floorMod(level.getGameTime() + worldPosition.asLong(), EVERY) == 0) {
            look();
        }
    }

    /** Put there by a player: beside hoops that have been pulled it is one of them, unless its item brought a hoop along; beside others it has their sill. */
    void placed() {
        AirframeRow.Next one = next(true), other = next(false);
        if (!data.set() && kept == null) {
            if (AirframeRow.between(one, other, true) instanceof Outline o && AirframeRow.holding(o, this, one, other) instanceof Outline all) {
                change(data.withHoop(all, true));
            } else if (AirframeRow.between(one, other, false) instanceof Outline o) {
                change(data.withHoop(o.row(), false));
            }
        }
        look();
    }

    private AirframeRow.Next next(boolean one) {
        return AirframeRow.next(level, worldPosition, getBlockState(), one);
    }

    /** Goes by what stands around the row while nobody has pulled it. On a craft, where only its own blocks are, it does so once more and then stays. */
    void look() {
        AirframeRow.Next one = next(true), other = next(false);
        if (kept != null || one.found() == AirframeRow.Found.UNKNOWN || other.found() == AirframeRow.Found.UNKNOWN) {
            return;
        }
        if (!data.set() && AirframeRow.holding(data.hoop().row(), this, one, other) instanceof Outline o) {
            boolean craft = Sable.HELPER.getContaining(level, worldPosition) != null;
            if (craft || !o.equals(data.hoop())) {
                change(data.withHoop(o, craft));
            }
        }
        int weight = AirframeBlock.weight(data, one.distance(), hoop(one), other.distance(), hoop(other));
        if (getBlockState().getValue(AirframeBlock.WEIGHT) != weight && level.getGameTime() - pulled >= EVERY) { // not at every pixel of a pull: Sable weighs the craft anew
            level.setBlock(worldPosition, getBlockState().setValue(AirframeBlock.WEIGHT, weight), WingFlaps.QUIETLY);
        }
    }

    private static @Nullable Outline hoop(AirframeRow.Next n) {
        return n.isBay() ? n.frame().getData().hoop() : null;
    }

    /** Puts a cover on: in a bay it goes on with the skin across it, elsewhere with what this one's other side is made of. */
    void cover() {
        Cover.Skin one = across(true), other = across(false);
        Cover.Skin some = one != null ? one : other != null ? other : Cover.Skin.CANVAS;
        setData(data.withCover(new Cover(one != null ? one : some.closed(), other != null ? other : some.closed())));
    }

    private Cover.@Nullable Skin across(boolean one) {
        return AirframeRow.across(this, one) instanceof AirframeRow.Across a && a.frame().data.cover() instanceof Cover c ? c.side(a.one()).mirrored(a.mirrored()) : null;
    }

    /** The other halves of its bays follow a change of its skin: each panel there that looked as it did here, on frames that are to {@code follow}. Adds those that did to {@code changed}. */
    public void passOn(Cover was, Predicate<BlockPos> follow, Set<BlockPos> changed) {
        for (boolean one : new boolean[] {true, false}) {
            if (AirframeRow.across(this, one) instanceof AirframeRow.Across a && a.frame().data.cover() instanceof Cover c && follow.test(a.frame().getBlockPos())) {
                Cover to = c.with(a.one(), c.side(a.one()).repainted(was.side(one).mirrored(a.mirrored()), data.cover().side(one).mirrored(a.mirrored())));
                if (!to.equals(c)) {
                    a.frame().setData(a.frame().data.withCover(to));
                    changed.add(a.frame().getBlockPos());
                }
            }
        }
    }

    @Override
    public ItemRequirement getRequiredItems(BlockState state) {
        return !isCovered() ? ItemRequirement.NONE : new ItemRequirement(ItemRequirement.ItemUseType.CONSUME, AerospaceRegistry.AIRFRAME_COVER.get());
    }

    /** What a pull makes of {@code from}: an end begins as a cone, or as wide as the hoop round an engine that stands there. */
    public AirframeData pulled(AirframeData from, AirframeData.Part part, Outline.Grip grip, int value) {
        boolean free = part == AirframeData.Part.HOOP || AirframeRow.isNothing(level, worldPosition.relative(AirframeRow.along(getBlockState(), part == AirframeData.Part.ONE)));
        return from.pulled(part, grip, value, free ? from.hoop().half() : from.hoop());
    }

    // ---- client ------------------------------------------------------------------------------------------------------

    void clientTick() {
        // once in any case: a mesh asked for while the section's first one was still being made is never made
        if (++age == AT_FIRST || (age < AT_FIRST || age % EVERY == 0) && !Look.of(this).equals(drawn)) {
            redraw();
        }
    }

    /** Shows what a pull will make of it until {@link #settle}, whatever the server sends meanwhile. */
    public void predict(AirframeData to) {
        predicted = to;
        redrawAll();
    }

    /** Shows the server's data again. */
    public void settle() {
        if (predicted != null) {
            boolean same = predicted.equals(data);
            predicted = null;
            if (!same) {
                redrawAll();
            }
        }
    }

    // the next frames draw their half of a bay to this one's hoop
    private void redrawAll() {
        redraw();
        for (boolean one : new boolean[] {true, false}) {
            AirframeRow.Next n = next(one);
            if (n.isBay()) {
                n.frame().redraw();
            }
        }
    }

    private void redraw() {
        requestModelDataUpdate();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_IMMEDIATE);
    }

    @Override
    public ModelData getModelData() {
        if (level == null) {
            return ModelData.EMPTY;
        }
        drawn = Look.of(this);
        return ModelData.of(LOOK, new Look.Drawn(drawn));
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide) {
            SubLevelRemesh.onPanelLoaded(level, worldPosition);
            LOADED.add(this);
        }
    }

    /** All covered frames in a client's level. */
    public static List<AirframeBlockEntity> covered(Level level) {
        LOADED.removeIf(BlockEntity::isRemoved);
        return LOADED.stream().filter(f -> f.getLevel() == level && f.shown().cover() != null).toList(); // not a schematic's or a contraption's
    }

    // ---- saved, sent, printed ----------------------------------------------------------------------------------------

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        AirframeData.write(tag, data.withHoop(data.hoop(), true), kept); // printed as it was previewed
    }

    /** A schematic printed over it. */
    @Override
    public void accept(BlockEntity other) {
        if (other instanceof AirframeBlockEntity f) {
            change(f.data);
            kept = f.kept;
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        AirframeData.write(tag, data, kept);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        AirframeData.Read read = AirframeData.read(tag);
        AirframeData before = data;
        data = read.data();
        kept = read.kept();
        if (level != null && level.isClientSide && !Objects.equals(before, data) && predicted == null) {
            redrawAll();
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
