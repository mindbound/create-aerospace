package io.github.mindbound.createaerospace.wire;

import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.UnaryOperator;

/** A spool: turns with the spools it is wired to ({@link SpoolNet}), as if they were on one shaft. */
public final class SpoolBlockEntity extends KineticBlockEntity implements WireKeeper {

    private List<Wires.Wire> wires = List.of();
    private long ticked = -2; // the time of its last tick
    private boolean settled;
    private boolean isAway; // for a moment, to Create

    public SpoolBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.SPOOL_ENTITY.get(), pos, state);
    }

    // ---- the wires it keeps ----------------------------------------------------------------------------------------

    @Override
    public AeroPanelFrame.Axes axes() {
        return AeroPanelFrame.axes(getBlockState());
    }

    @Override
    public Wires.Spot spot() {
        return new Wires.Spot(worldPosition, Wires.SPOOL);
    }

    @Override
    public boolean keeps() {
        return !wires.isEmpty();
    }

    @Override
    public List<Wires.Wire> wires() {
        return wires;
    }

    @Override
    public void setWires(List<Wires.Wire> wires) {
        this.wires = List.copyOf(wires);
        notifyUpdate();
        tellWires();
    }

    /** The wires as items. */
    public List<ItemStack> wireParts() {
        return wires.isEmpty() ? List.of() : List.of(new ItemStack(AerospaceRegistry.CONTROL_WIRE.get(), wires.size()));
    }

    /** Turns the block; the wires go on leading where they did. */
    void turnTo(BlockState state) {
        List<Wires.Wire> there = wires.stream().map(w -> w.with(this::fromHere)).toList();
        switchToBlockState(level, worldPosition, state);
        setWires(there.stream().map(w -> w.with(this::toHere)).toList());
    }

    @Override
    @SuppressWarnings("deprecation") // the game's own way to tell a block entity
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        tellWires(); // turned end for end in place its shaft is the same to Create, and its wires aren't
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        tellWires();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.put("Wires", Wires.write(wires)); // to the client too, whose Create saves schematics
    }

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        super.writeSafe(tag, registries);
        tag.put("Wires", Wires.write(wires));
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        wires = Wires.read(tag.getList("Wires", Tag.TAG_COMPOUND));
        tellWires();
    }

    @Override
    public ItemRequirement getRequiredItems(BlockState state) {
        ItemRequirement own = super.getRequiredItems(state);
        return wires.isEmpty() ? own : own.union(new ItemRequirement(ItemRequirement.ItemUseType.CONSUME, wireParts()));
    }

    // ---- the rotation ----------------------------------------------------------------------------------------------

    @Override
    public void tick() {
        if (!(level instanceof ServerLevel server)) {
            super.tick();
            return;
        }
        SpoolNet.update(server); // before Create's, which spreads the speed anew where that asks for it
        long now = server.getGameTime();
        boolean goesOn = now - ticked <= 1;
        ticked = now;
        if (goesOn != settled) {
            settled = goesOn;
            SpoolNet.add(this, server);
            Wires.changed();
            if (settled) {
                initialize(); // joins its network with what it was saved with, before a wire brings anything new into that
            }
            return;
        }
        if (!settled) {
            return; // Create's only once the wires have been looked at with this one: it may stop it, and what turned with it, over them too, must have ticked by then and be let go
        }
        float was = speed;
        super.tick();
        if (was != 0 && speed == 0) { // Create looks now and then whether what turns this still does, and if not stops it without a word: what it turned would turn on, and turn it again
            letGo(was);
        }
    }

    /**
     * Whether it takes part in {@link SpoolNet}: from the second tick in a row, when all that came with it has ticked too. What it was saved with, or stood still with out of the loaded
     * range or beyond the distance where blocks tick, may be long out of date, and Create would spread that speed over the wires before anyone could look at it; and only blocks that have
     * ticked take their stress along when they leave a network. In the first tick after its chunk went out of that range it still seems to go on, but Create reaches none of its neighbors
     * then: let go there, it would stop without its shaft, and be turned by that once it is back.
     */
    boolean isSettled() {
        return settled && !isRemoved() && level.getGameTime() - ticked <= 1 && level.isLoaded(worldPosition);
    }

    // Only those that take part, as this one does: a speed from before a pause would be taken for an engine's. And only spools: Create asks no more about the places given here, and
    // would take a shaft that stands there now, in line with this one, for one joined to it.
    @Override
    public List<BlockPos> addPropagationLocations(IRotate block, BlockState state, List<BlockPos> neighbours) {
        super.addPropagationLocations(block, state, neighbours);
        if (settled) {
            SpoolNet.links(level, worldPosition).keySet().stream().filter(p -> level.isLoaded(p) && level.getBlockEntity(p) instanceof SpoolBlockEntity s && s.isSettled()).forEach(neighbours::add);
        }
        return neighbours;
    }

    @Override
    public float propagateRotationTo(KineticBlockEntity target, BlockState from, BlockState to, BlockPos diff, boolean connectedViaAxes, boolean connectedViaCogs) {
        boolean touch = connectedViaAxes && isAlongShaft(target.getBlockPos()); // their shafts are one already, whatever a wire says
        return touch || !(target instanceof SpoolBlockEntity) ? 0 : SpoolNet.links(level, worldPosition).getOrDefault(target.getBlockPos(), 0);
    }

    boolean isAlongShaft(BlockPos pos) {
        Direction facing = axes().facing();
        return pos.equals(worldPosition.relative(facing)) || pos.equals(worldPosition.relative(facing.getOpposite()));
    }

    /**
     * Stops, and what turns with it, until something turns it anew: as if it were broken and put back. Create must not see it while the others stop: a ring that still turns on its other side, or an
     * engine in one, would turn it again, and be turned by it from then on. A second one tells them in its place, because Create asks whoever does for its speed.
     *
     * @param was how fast it turned
     */
    void letGo(float was) {
        removeSource();
        SpoolBlockEntity gone = new SpoolBlockEntity(worldPosition, getBlockState());
        gone.setLevel(level);
        gone.speed = was;
        gone.settled = true; // for those wired to it
        isAway = true;
        gone.detachKinetics();
        isAway = false;
        sendData();
    }

    @Override
    public void removeSource() {
        super.removeSource();
        updateSpeed = true; // Create's walk passes by an engine that turns freely beside what it stops: ask it again
    }

    @Override
    public BlockState getBlockState() {
        return isAway ? Blocks.AIR.defaultBlockState() : super.getBlockState();
    }
}
