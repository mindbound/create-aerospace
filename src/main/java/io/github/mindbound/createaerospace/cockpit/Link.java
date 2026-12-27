package io.github.mindbound.createaerospace.cockpit;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.speedController.SpeedControllerBlockEntity;
import com.simibubi.create.content.kinetics.transmission.SplitShaftBlockEntity;
import dev.mccastle91.createcontrolling.panel.ConsolePicker;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlock;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlockEntity;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.link_block.SwivelBearingPlateBlock;
import dev.simulated_team.simulated.util.extra_kinetics.ExtraKinetics;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aero.Readings;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart.Nose;
import io.github.mindbound.createaerospace.wire.FittingItem;
import io.github.mindbound.createaerospace.wire.SpoolBlockEntity;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.List;
import java.util.function.Function;

/**
 * The block that a dial reads, as steps from the dial's console along that console's own axes, so it goes with a craft however that is turned. Made with a control wire, which isn't used up: a click on the
 * block leaves a mark on the wire ({@link Wires#READ}), the next one on the dial takes it.
 */
public record Link(int ahead, int right, int up) {

    /** As far as a control wire could be led. */
    private static final int FAR = (Wires.HOOKS + 1) * (Wires.LEG + 2);

    public static Link to(BlockState console, BlockPos from, BlockPos to) {
        BlockPos by = to.subtract(from);
        return new Link(along(by, Nose.AHEAD.ahead(console, 0)), along(by, right(console)), by.getY());
    }

    public BlockPos at(BlockState console, BlockPos from) {
        return from.relative(Nose.AHEAD.ahead(console, 0), ahead).relative(right(console), right).above(up);
    }

    boolean isNear() {
        return Math.abs((long) ahead) <= FAR && Math.abs((long) right) <= FAR && Math.abs((long) up) <= FAR; // long: saved data can hold Integer.MIN_VALUE
    }

    private static int along(BlockPos by, Direction way) {
        return by.getX() * way.getStepX() + by.getZ() * way.getStepZ();
    }

    // In a mirrored copy the block is on the other side. Known limit: consoles of full depth can't say that they are mirrored, and corner ones look another way then.
    private static Direction right(BlockState console) {
        Direction ahead = Nose.AHEAD.ahead(console, 0);
        return console.hasProperty(PanelBlock.MIRRORED) && console.getValue(PanelBlock.MIRRORED) ? ahead.getCounterClockWise() : ahead.getClockWise();
    }

    /** The steps to a place as the one sees them who reads this part: in a mirrored copy and before a corner's second face they aren't those that are kept. */
    public static Link seen(PanelBlockEntity console, InstrumentPart part, BlockPos place) {
        BlockPos by = place.subtract(console.getBlockPos());
        Direction ahead = Nose.AHEAD.ahead(console.getBlockState(), part.side());
        return new Link(along(by, ahead), along(by, ahead.getClockWise()), by.getY());
    }

    // ---- what a dial reads there -----------------------------------------------------------------------------------

    /**
     * @param value turns a minute, or degrees of tilt; not a number: nothing to be read
     * @param why   what to say instead of the value; null: nothing
     * @param at    the block, if there is one
     */
    public record Reading(double value, @Nullable String why, @Nullable BlockPos at) {}

    /** The same on a client and on the server; {@code poses} says where a craft is, as drawn or as the physics have it. */
    public static Reading read(Level level, PanelBlockEntity console, InstrumentPart part, Function<SubLevel, Pose3dc> poses) {
        if (part.link() == null) {
            return new Reading(Double.NaN, "not_linked." + part.instrument.id(), null);
        }
        BlockPos at = part.link().at(console.getBlockState(), console.getBlockPos());
        SubLevel craft = Sable.HELPER.getContaining(level, console.getBlockPos());
        if (!(turning(level, at) instanceof KineticBlockEntity block) || !suits(part.instrument, block)) {
            return new Reading(Double.NaN, "gone", null);
        }
        if (!(part.instrument == Instrument.TILT && block instanceof SwivelBearingBlockEntity bearing)) {
            return new Reading(Math.abs(block.getSpeed()), block.isOverStressed() ? "overstressed" : null, at);
        }
        Direction ahead = part.nose().ahead(console.getBlockState(), part.side()), out = bearing.getBlockState().getValue(SwivelBearingBlock.FACING);
        if (out.getAxis() != ahead.getClockWise().getAxis()) {
            return new Reading(Double.NaN, "not_aside", at);
        }
        // what it holds is a craft of its own; the bearing on a client may still name the last one it held
        BlockPos plate = bearing.getPlatePos();
        BlockState held = bearing.isAssembled() && plate != null && level.isLoaded(plate) ? level.getBlockState(plate) : null;
        SubLevel engine = held != null && held.getBlock() instanceof SwivelBearingPlateBlock && held.getValue(SwivelBearingPlateBlock.FACING).getAxis().isHorizontal() ? Sable.HELPER.getContaining(level, plate) : null;
        if (engine == null) {
            return new Reading(Double.NaN, "holds_nothing", at);
        }
        // its own way that was ahead, or up, when the bearing took hold of it: told by the plate, or a craft that has landed another way round since would count as turned
        Direction side = held.getValue(SwivelBearingPlateBlock.FACING), was = part.isBuiltUp() ? Direction.UP : out == ahead.getClockWise() ? side.getCounterClockWise() : side.getClockWise();
        Vector3d now = poses.apply(engine).transformNormal(new Vector3d(was.getStepX(), was.getStepY(), was.getStepZ()));
        if (craft != null) {
            poses.apply(craft).transformNormalInverse(now);
        }
        return new Reading(Readings.tilt(now.y, now.x * ahead.getStepX() + now.z * ahead.getStepZ()), null, at);
    }

    private static @Nullable KineticBlockEntity turning(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof KineticBlockEntity k ? k : null;
    }

    private static boolean suits(Instrument dial, KineticBlockEntity block) {
        return dial == Instrument.TILT ? block instanceof SwivelBearingBlockEntity : !hasTwoSpeeds(block);
    }

    // A clutch, a speed controller, an Analog Transmission: what they say of themselves is what goes in. A swivel bearing's second part is the cogwheel that tilts it; its shaft goes through.
    private static boolean hasTwoSpeeds(KineticBlockEntity block) {
        return block instanceof SplitShaftBlockEntity || block instanceof SpeedControllerBlockEntity || block instanceof ExtraKinetics && !(block instanceof SwivelBearingBlockEntity);
    }

    // ---- clicks with a control wire ----------------------------------------------------------------------------------

    // The dial under a click, if it is one that reads a block.
    private static @Nullable ConsolePicker.Aimed dial(Player player, BlockHitResult hit) {
        Level level = player.level();
        return level.getBlockState(hit.getBlockPos()).getBlock() instanceof PanelBlock && PanelBlock.aim(level, hit.getBlockPos(), player, hit, p -> true).orElse(null) instanceof ConsolePicker.Aimed aimed
                && aimed.pick().element() instanceof InstrumentPart part && part.instrument.readsBlock() ? aimed : null;
    }

    // A hook, a servo or a spool in the other hand is to go on the block. A spool begins a wire of its own, and a dial takes that for a mark.
    private static boolean canBeMarked(Player player, BlockHitResult hit) {
        return turning(player.level(), hit.getBlockPos()) instanceof KineticBlockEntity k && !(k instanceof SpoolBlockEntity)
                && !(player.getOffhandItem().getItem() instanceof FittingItem) && !player.getOffhandItem().is(AerospaceRegistry.SPOOL_ITEM);
    }

    /** Whether a click with a control wire in the main hand is for a dial. */
    public static boolean takes(Player player, BlockHitResult hit) {
        return player.mayBuild() && !player.isSecondaryUseActive() && (canBeMarked(player, hit) || dial(player, hit) != null);
    }

    /**
     * Before Create's own listeners, whose number boxes some of these blocks have. A click that is for a dial ends here on both sides, also a refused one: passed on it would ask the
     * empty other hand, and with that a swivel bearing lets go of what it holds.
     */
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        ItemStack wire = event.getItemStack();
        if (!wire.is(AerospaceRegistry.CONTROL_WIRE) || event.getHand() != InteractionHand.MAIN_HAND || event.getUseBlock().isFalse() || !takes(player, event.getHitVec())) {
            return;
        }
        if (!event.getLevel().isClientSide) {
            player.displayClientMessage(dial(player, event.getHitVec()) instanceof ConsolePicker.Aimed aimed ? link(wire, player, aimed.console(), (InstrumentPart) aimed.pick().element()) : mark(wire, player, event.getPos()), true);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
    }

    private static Component mark(ItemStack wire, Player player, BlockPos pos) {
        Level level = player.level();
        Wires.Laying begun = wire.get(AerospaceRegistry.LAYING);
        if (begun != null && !begun.isMark()) {
            return says("wire_begun");
        }
        if (hasTwoSpeeds(turning(level, pos))) {
            return says("two_speeds");
        }
        wire.set(AerospaceRegistry.LAYING, new Wires.Laying(level.dimension(), List.of(new Wires.Spot(pos, Wires.READ))));
        level.playSound(null, pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.6f, 1.2f);
        return says("marked");
    }

    private static Component link(ItemStack wire, Player player, PanelBlockEntity console, InstrumentPart part) {
        Level level = player.level();
        Wires.Laying begun = wire.get(AerospaceRegistry.LAYING);
        Wires.Spot spot = begun != null && begun.spots().size() == 1 ? begun.spots().getFirst() : null;
        if (spot == null || spot.part() != Wires.READ && spot.part() != Wires.SPOOL) {
            return says("first." + part.instrument.id());
        }
        KineticBlockEntity block = begun.dimension() == level.dimension() ? turning(level, spot.pos()) : null;
        if (block == null) {
            return says("clicked_is_gone");
        }
        if (Sable.HELPER.getContaining(level, spot.pos()) != Sable.HELPER.getContaining(level, console.getBlockPos())) {
            return says("another_craft");
        }
        if (!suits(part.instrument, block)) {
            return says(part.instrument == Instrument.TILT ? "no_bearing" : "two_speeds");
        }
        if (!level.mayInteract(player, console.getBlockPos())) {
            return Component.translatable("create_aerospace.wire.not_allowed");
        }
        Link link = to(console.getBlockState(), console.getBlockPos(), spot.pos());
        if (!link.isNear()) {
            return says("too_far");
        }
        part.setLink(link);
        console.elementChanged(part);
        wire.remove(AerospaceRegistry.LAYING);
        level.playSound(null, console.getBlockPos(), SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.8f, 1);
        return says("done", block.getBlockState().getBlock().getName());
    }

    private static Component says(String key, Object... values) {
        return Component.translatable("create_aerospace.link." + key, values);
    }
}
