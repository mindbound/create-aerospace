package io.github.mindbound.createaerospace.airframe;

import com.simibubi.create.api.schematic.nbt.PartialSafeNBT;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.api.schematic.requirement.SpecialBlockEntityItemRequirement;
import com.simibubi.create.foundation.blockEntity.IMergeableBE;
import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.client.SubLevelRemesh;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * A frame's block entity: its {@link AirframeData}. The server lets a hoop nobody has pulled go by what stands around the row, and keeps the state's weight right;
 * the client looks what the frame has to draw up along the row ({@link Look}), as the next frames, their hoops or the light there change.
 */
public final class AirframeBlockEntity extends BlockEntity implements PartialSafeNBT, IMergeableBE, SpecialBlockEntityItemRequirement {

    /** What it draws, in its model data. */
    public static final ModelProperty<Look.Drawn> LOOK = new ModelProperty<>();
    private static final int EVERY = 10, AT_FIRST = 20, PARTED = 60;
    private static final String WALLED = "Walled", SOLID = "Solid", GROUNDED = "Grounded", DUE = "Due", HOLES = "Holes", BAYS = "Bays", RENEWED = "Renewed";

    private AirframeData data = AirframeData.DEFAULT;
    private @Nullable CompoundTag kept; // data of a newer Aerospace
    private long pulled = -EVERY; // server: when it was last changed by hand
    private @Nullable AirframeData predicted; // client: while pulling
    private volatile @Nullable Look drawn; // client
    private int age;
    private boolean walled, solid;
    private int[] bays = {-1, -1}; // server, saved: how far off the next frame on each side was when the hull was last laid, 0: there was none; -1: it never was
    private long parted; // server: since when a block is missing there, 0: none is
    final Set<BlockPos> freed = new HashSet<>(); // server: places beside its skin that a block has left in flight since the hull was last laid
    final Set<BlockPos> blown = new HashSet<>(); // server: places of other blocks that were blown away since
    final Set<BlockPos> shot = new HashSet<>(); // server: places of cells that were shot, drilled or blown away since
    boolean torn; // server: an end of the body was since
    boolean renewed; // server, saved: since then it got a cover, another hoop, an end or a bay, or lost one, had an open cap closed, or its skin was made solid
    boolean grounded; // server, saved: its hull was last laid in the world, where the ground may have the place of cells
    final Set<BlockPos> due = new HashSet<>(); // server, saved: steps to such places, that get a cell as soon as the ground is out of the way
    final Set<BlockPos> holes = new HashSet<>(); // server, saved: steps along its own axes, right, up and along the row, to places whose cell was shot or drilled away
    @Nullable Object laid; // server: what the hull was laid from; null: not since it was loaded or moved
    final HiddenParts parts = new HiddenParts(this); // saved
    private static final Set<AirframeBlockEntity> LOADED = Collections.newSetFromMap(new WeakHashMap<>()); // a client's
    private static final Set<AirframeBlockEntity> HIDING = ConcurrentHashMap.newKeySet(); // a client's: those with spacers that aren't drawn; asked while meshes are made, on other threads
    private volatile Set<BlockPos> hidden = Set.of(); // client: those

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

    /** Whether its skin is laid in cells of a hull ({@link Hull}), solid and one block each. */
    public boolean isWalled() {
        return walled;
    }

    public void setWalled(boolean to) {
        walled = to;
        change(data);
    }

    /** How the cells of its skin are drawn: as thick pieces, with neither hoops nor bars, in place of thin sheets on them. */
    public boolean isSolid() {
        return solid;
    }

    void setSolid(boolean to) {
        solid = to;
        change(data);
    }

    /** By a player's hand, or an undo. */
    public void setData(AirframeData to) {
        if (level != null) {
            pulled = level.getGameTime();
            for (boolean one : new boolean[] {true, false}) {
                boolean fresh = (one ? data.one() : data.other()) == null && (one ? to.one() : to.other()) != null;
                if (fresh) { // never hit
                    AirframeRow.body(this).forEach(f -> f.forget(p -> isPast(p, one)));
                }
                renewed |= isOpen(data.cover(), one) && !isOpen(to.cover(), one);
            }
            renewed |= !to.hoop().equals(data.hoop()) || !Objects.equals(to.one(), data.one()) || !Objects.equals(to.other(), data.other()) || !Objects.equals(to.place(), data.place());
        }
        change(to);
    }

    private static boolean isOpen(@Nullable Cover c, boolean one) {
        return c != null && c.side(one).at(Cover.Place.CAP).open();
    }

    /** Whether the middle of a place lies past this frame's hoop on one of its sides. */
    private boolean isPast(BlockPos p, boolean one) {
        int way = one ? 1 : -1;
        return way * step(p).getZ() > way * Look.of(this).plane();
    }

    /** Whether a place is no further than the next hoops, if there are any. */
    private boolean isBeside(BlockPos p) {
        int z = step(p).getZ();
        double far = z == 0 ? 0 : Look.far(this, z > 0);
        return far == 0 || Math.abs(z) < far + 0.5 + Hull.MARGIN + 1e-6;
    }

    /** Whether this frame may have skin in a place that it hadn't when the hull was last laid. */
    boolean isNew(BlockPos p) {
        return renewed && isBeside(p);
    }

    boolean isPulled() {
        return level != null && level.getGameTime() - pulled < EVERY;
    }

    void rememberBays() {
        int[] is = Stream.of(true, false).map(this::next).mapToInt(n -> n.isBay() ? n.distance() : 0).toArray();
        renewed |= bays[0] >= 0 && !Arrays.equals(is, bays);
        if (!Arrays.equals(is, bays)) {
            bays = is;
            setChanged();
        }
        parted = 0;
    }

    /** Its hull has been laid with all that was new. */
    void done() {
        if (renewed) {
            renewed = false;
            setChanged();
        }
    }

    private boolean hadBay(boolean one) {
        return bays[one ? 0 : 1] > 0;
    }

    /** Whether a block was taken out of the row beside it just now: someone may be about to put another there, and the hull waits with all that hangs on it. */
    boolean isParted() {
        if (!(hadBay(true) && next(true).found() == AirframeRow.Found.GAP) && !(hadBay(false) && next(false).found() == AirframeRow.Found.GAP)) {
            parted = 0;
            return false;
        }
        parted = parted == 0 ? level.getGameTime() : parted;
        return level.getGameTime() - parted < PARTED;
    }

    /** What joined it to the next frame on a side was shot away: the body ends here now, and stays open. By a player's hand, or with what was taken along by a move, it would close. */
    void tear(boolean one) {
        if (!walled || !hadBay(one) || next(one).isBay() || kept != null) {
            return;
        }
        AirframeData still = data.place() == null ? data : data.withPlace((int) Math.round(16 * Look.plane(data, bays[0], bays[1]))); // with more room now it stays where it stood
        bays[one ? 0 : 1] = 0;
        torn = true;
        change(still.withEnds(one ? null : data.one(), one ? data.other() : null).withCover(data.cover() instanceof Cover c ? capped(c, one, true) : null));
    }

    private static Cover capped(Cover c, boolean one, boolean open) {
        return c.with(one, c.side(one).with(p -> p.open(open), p -> p == Cover.Place.CAP));
    }

    /** With a bay there again an end that was shot off is forgotten: taken apart by hand it is to close. Nobody sees a cap in a bay. */
    void shut() {
        for (boolean one : new boolean[] {true, false}) {
            if (kept == null && data.cover() instanceof Cover c && isOpen(c, one) && next(one).isBay()) {
                change(data.withCover(capped(c, one, false)));
            }
        }
    }

    /** The place that a step along its own axes leads to, and the other way round. */
    BlockPos place(BlockPos step) {
        AeroPanelFrame.Axes a = AeroPanelFrame.axes(getBlockState());
        return worldPosition.relative(a.u(), step.getX()).relative(a.facing(), step.getY()).relative(a.v(), step.getZ());
    }

    BlockPos step(BlockPos place) {
        AeroPanelFrame.Axes a = AeroPanelFrame.axes(getBlockState());
        BlockPos p = place.subtract(worldPosition);
        return new BlockPos(Hull.along(p, a.u()), Hull.along(p, a.facing()), Hull.along(p, a.v()));
    }

    /** The places whose cell was shot or drilled away. */
    Stream<BlockPos> holes() {
        return holes.stream().map(this::place);
    }

    void addHole(BlockPos pos) {
        if (holes.add(step(pos))) {
            change(data); // the row is drawn beside a hole
        }
    }

    /** Forgets some of the holes, and tells which. */
    Set<BlockPos> forget(Predicate<BlockPos> which) {
        Set<BlockPos> out = holes().filter(which).collect(Collectors.toSet());
        if (!out.isEmpty()) {
            holes.removeIf(h -> out.contains(place(h)));
            change(data);
        }
        return out;
    }

    /** Whether the places beside it in its row are loaded. */
    boolean isKnown() {
        return next(true).found() != AirframeRow.Found.UNKNOWN && next(false).found() != AirframeRow.Found.UNKNOWN;
    }

    private void change(AirframeData to) {
        data = to;
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    void partsChanged() {
        change(data);
    }

    // ---- server ------------------------------------------------------------------------------------------------------

    void serverTick() {
        if (Math.floorMod(level.getGameTime() + worldPosition.asLong(), EVERY) == 0) {
            look();
            parts.look(level);
            if (level instanceof ServerLevel server && !(next(true).isBay() && next(false).isBay())) {
                Hull.tick(server, this);
            }
        }
    }

    /** Put there by a player: beside hoops that have been pulled it is one of them, unless its item brought a hoop along; beside others it has their sill. */
    void placed() {
        AirframeRow.Next one = next(true), other = next(false);
        if (!data.set() && kept == null) {
            Look here = Look.of(this);
            if (AirframeRow.between(here, one, other, true) instanceof Outline o && AirframeRow.holding(o, this, one, other) instanceof Outline all) {
                change(data.withHoop(all, true));
            } else if (AirframeRow.between(here, one, other, false) instanceof Outline o) {
                change(data.withHoop(o.row(), false));
            }
        }
        solid = one.isBay() && one.frame().solid || other.isBay() && other.frame().solid; // whichever of the body's frames is asked first for the look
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
        if (!data.set() && fitted(data) instanceof AirframeData to && !to.equals(data)) {
            renewed |= to.set() && !to.hoop().equals(data.hoop()); // smaller than on the ground, where a wall touched the row
            change(to);
        }
        int weight = AirframeBlock.weight(walled ? data.withCover(null) : data, one.distance(), hoop(one), other.distance(), hoop(other));
        if (getBlockState().getValue(AirframeBlock.WEIGHT) != weight && !isPulled()) { // not at every pixel of a pull: Sable weighs the craft anew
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
        List<AirframeBlockEntity> body = AirframeRow.body(this);
        if (body.stream().noneMatch(AirframeBlockEntity::isCovered) || body.stream().anyMatch(AirframeBlockEntity::isWalled)) { // a new skin is solid; one that goes on is as it was
            body.forEach(f -> f.setWalled(true));
        }
        renewed = true;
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

    /** What a pull makes of {@code from}: a hoop slides as far as there is room now, an end begins as a cone, or as wide as the hoop round an engine that stands there. */
    public AirframeData pulled(AirframeData from, AirframeData.Part part, Outline.Grip grip, int value) {
        if (part == AirframeData.Part.HOOP && grip == Outline.Grip.LENGTH) {
            return from.withPlace(Look.of(this).placed(value));
        }
        boolean free = part == AirframeData.Part.HOOP || AirframeRow.isNothing(level, worldPosition.relative(AirframeRow.along(getBlockState(), part == AirframeData.Part.ONE)));
        return from.pulled(part, grip, value, free ? from.hoop().half() : from.hoop());
    }

    /** As if nobody had pulled its hoop: round what stands there, and on the ground it goes on following that. What a blast took from inside doesn't make it smaller. The same object: part of it isn't loaded. */
    public AirframeData fitted(AirframeData from) {
        return isKnown() && AirframeRow.holding(from.hoop().row(), this, next(true), next(false)) instanceof Outline o
                ? from.withHoop(holes.isEmpty() ? o : from.hoop(), Sable.HELPER.getContaining(level, worldPosition) != null) : from;
    }

    /** With all corners of its hoop and of its ends as round as they go. */
    public AirframeData rounded(AirframeData from) {
        for (AirframeData.Part part : AirframeData.Part.values()) {
            if (part == AirframeData.Part.HOOP || from.end(part == AirframeData.Part.ONE) != null) {
                from = pulled(pulled(from, part, Outline.Grip.UPPER, Outline.MOST), part, Outline.Grip.LOWER, Outline.MOST);
            }
        }
        return from;
    }

    /** The spacers beside it in its row that aren't drawn, as its own block isn't, where they would come through the skin. */
    public Set<BlockPos> spacersInSkin() {
        Look here = Look.of(this);
        Set<BlockPos> out = new HashSet<>();
        for (boolean one : new boolean[] {true, false}) {
            AirframeRow.Next n = next(one);
            Look there = n.isBay() ? Look.of(n.frame()) : null;
            for (int k = 1; k < n.distance(); k++) {
                BlockPos p = worldPosition.relative(AirframeRow.along(getBlockState(), one), k);
                if (level.getBlockState(p).is(AerospaceRegistry.AIRFRAME_SPACER) && !Look.showsSpacer(here, step(p).getZ(), there, there == null ? 0 : n.frame().step(p).getZ())) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    // ---- client ------------------------------------------------------------------------------------------------------

    /** Whether a spacer in the client's level isn't drawn. */
    public static boolean isHidden(BlockPos spacer) {
        return HIDING.stream().anyMatch(f -> f.hidden.contains(spacer));
    }

    /** The client's level is gone. */
    public static void forgetHidden() {
        HIDING.clear();
    }

    /** The places of the other mods' parts it keeps hidden, and which block is hidden there. */
    public Map<BlockPos, Block> hiddenPlaces() {
        return parts.places();
    }

    /** Has those spacers drawn anew that are hidden now and weren't, or the other way round; {@code all}: each that is hidden. */
    private void hide(Set<BlockPos> to, boolean all) {
        Set<BlockPos> was = hidden, both = new HashSet<>(was);
        both.addAll(to);
        hidden = to;
        if (to.isEmpty()) {
            HIDING.remove(this);
        } else {
            HIDING.add(this);
        }
        both.stream().filter(p -> all || was.contains(p) != to.contains(p)).forEach(p -> level.sendBlockUpdated(p, level.getBlockState(p), level.getBlockState(p), Block.UPDATE_IMMEDIATE));
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        HIDING.remove(this);
        hidden = Set.of();
        if (level != null && level.isClientSide) {
            HiddenPartsClient.forget(this);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (!hidden.isEmpty()) {
            hide(Set.of(), false);
        }
        if (level != null && level.isClientSide) {
            HiddenPartsClient.gone(this);
        }
    }

    /** Has the spacers in its skin hidden before anything is drawn: its chunk is there. */
    public void loaded() {
        hide(spacersInSkin(), false);
        HiddenPartsClient.tell(this, false);
    }

    void clientTick() {
        if (level.getBlockEntity(worldPosition) != this) { // a client forgets chunks without a word, and goes on ticking what was in them
            hide(Set.of(), false);
            HiddenPartsClient.gone(this);
            return;
        }
        // once in any case: a mesh asked for while the section's first one was still being made is never made
        if (++age == AT_FIRST || (age < AT_FIRST || age % EVERY == 0) && !Look.of(this).equals(drawn)) {
            redraw();
        }
        if (age <= AT_FIRST || age % EVERY == 0) {
            hide(spacersInSkin(), age == AT_FIRST);
            HiddenPartsClient.tell(this, age == AT_FIRST);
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
        if (SubLevelRemesh.isDrawn(level)) { // not a schematic's, which has places of its own
            hide(spacersInSkin(), false);
        }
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
        tag.putBoolean(WALLED, walled);
        tag.putBoolean(SOLID, solid);
        parts.write(tag, true);
    }

    /** A schematic printed over it. */
    @Override
    public void accept(BlockEntity other) {
        if (other instanceof AirframeBlockEntity f) {
            change(f.data);
            kept = f.kept;
            walled = f.walled;
            solid = f.solid;
            parts.copy(f.parts);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        AirframeData.write(tag, data, kept);
        tag.putBoolean(WALLED, walled);
        tag.putBoolean(SOLID, solid);
        tag.putBoolean(GROUNDED, grounded);
        tag.putLongArray(DUE, due.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putLongArray(HOLES, holes.stream().mapToLong(BlockPos::asLong).toArray());
        tag.putIntArray(BAYS, bays.clone());
        tag.putBoolean(RENEWED, renewed);
        parts.write(tag, false);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        AirframeData.Read read = AirframeData.read(tag);
        AirframeData before = data;
        boolean was = walled, looked = solid;
        data = read.data();
        kept = read.kept();
        walled = tag.getBoolean(WALLED);
        solid = tag.getBoolean(SOLID);
        grounded = tag.getBoolean(GROUNDED);
        due.clear();
        LongStream.of(tag.getLongArray(DUE)).mapToObj(BlockPos::of).forEach(due::add);
        holes.clear();
        LongStream.of(tag.getLongArray(HOLES)).mapToObj(BlockPos::of).forEach(holes::add);
        bays = tag.getIntArray(BAYS) instanceof int[] b && b.length == 2 ? b.clone() : new int[] {-1, -1}; // it was one number once
        renewed = tag.getBoolean(RENEWED);
        parts.read(tag);
        if (level != null && level.isClientSide) {
            HiddenPartsClient.tell(this, false);
        }
        if (level != null && level.isClientSide && (!Objects.equals(before, data) || was != walled || looked != solid) && predicted == null) {
            redrawAll();
        }
    }

    /** A frame picked up with its data brings its hoop and cover along, not what is so of the place where it stood. */
    @Override
    @SuppressWarnings("deprecation")
    public void removeComponentsFromTag(CompoundTag tag) {
        super.removeComponentsFromTag(tag);
        List.of(GROUNDED, DUE, HOLES, BAYS, RENEWED, HiddenParts.PARTS, HiddenParts.AWAITED).forEach(tag::remove);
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
