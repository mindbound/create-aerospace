package io.github.mindbound.createaerospace.wire;

import dev.mccastle91.createcontrolling.api.ConsoleApi;
import dev.mccastle91.createcontrolling.api.PartOption;
import dev.mccastle91.createcontrolling.item.PanelBlueprintItem;
import dev.mccastle91.createcontrolling.panel.ConsolePicker;
import dev.mccastle91.createcontrolling.panel.FrequencyPair;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElementType;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.PlateItem;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Arrays;
import java.util.List;

/**
 * A control stick or rudder pedals as a part of a console. It holds its settings only, as the parts are made anew whenever their console is sent to the clients: who
 * has it in hand and how far it is moved is kept with the block ({@link ConsoleControls}).
 */
public final class PilotPart extends PanelElement {

    /** Its links as they are saved; the window shows two at a time. */
    private static final List<String> STICK = List.of("Left", "Right", "Back", "Forward"), PEDALS = List.of("Left", "Right");

    private static final float FOOT = 2;

    private static PanelElementType<PilotPart> stick, pedals;

    public final Device device;
    private final FrequencyPair[] links;
    private boolean showsPitch;

    private PilotPart(PanelElementType<?> type, Device device) {
        super(type);
        this.device = device;
        links = new FrequencyPair[names().size()];
        Arrays.fill(links, FrequencyPair.EMPTY);
    }

    public static PanelElementType<PilotPart> kind(Device device) {
        return device == Device.STICK ? stick : pedals;
    }

    /** In common setup's queue, as the instruments. */
    public static void register() {
        stick = ConsoleApi.registerComponent(CreateAerospace.MOD_ID + ":control_stick", type -> new PilotPart(type, Device.STICK), 4, 4, 8);
        pedals = ConsoleApi.registerComponent(CreateAerospace.MOD_ID + ":rudder_pedals", type -> new PilotPart(type, Device.PEDALS), 10, 3, 5);
        ConsoleApi.setCost(stick, CreateAerospace.MOD_ID + ":control_stick", 1);
        ConsoleApi.setCost(pedals, CreateAerospace.MOD_ID + ":rudder_pedals", 1);
        ConsoleApi.addLayoutListener(ConsoleControls::laidOut);
    }

    private List<String> names() {
        return device == Device.STICK ? STICK : PEDALS;
    }

    // ---- clicks ----------------------------------------------------------------------------------------------------

    /** By a name computers would find a value that is always 0: see {@link #isTransmitter}. What is steered they get from the plate. */
    @Override
    public boolean nameable() {
        return false;
    }

    @Override
    public boolean takesClicks() { // or one goes through it to a lever behind
        return true;
    }

    /** No more than there is of it, or it would keep the clicks off whatever is behind it. The stick's foot is in two halves, as they are lit one by one and a wire holds on either. */
    @Override
    public float[][] pickBoxes() {
        return device == Device.STICK ? new float[][] {{0, 2, 0, 4, 4, FOOT}, {0, 0, 0, 4, 2, FOOT}, {1, 1, 0, 3, 3, height()}}
                : new float[][] {{0, 0.5f, 0, 10, 2.5f, FOOT}, {0, 0.5f, 0, 2, 2.5f, height()}, {8, 0.5f, 0, 10, 2.5f, height()}};
    }

    /** The part of it that a wire's click on one of these means; the stick itself is none. */
    private int partAt(int zone) {
        return device == Device.PEDALS ? Wires.YAW : zone == 0 ? Wires.ROLL : zone == 1 ? Wires.PITCH : Wires.NONE;
    }

    /** How high the box is that the block shows a crosshair here: up to the whole height it would stop every look past the stick, also at the block behind. */
    @Override
    public float reach() {
        return FOOT;
    }

    /** What stands out of that box, in a flat console's block: added where the block is ours. On Control Panels' own a click on it counts only if the look goes on into the block. */
    public static VoxelShape above(PanelBlockEntity console) {
        VoxelShape all = Shapes.empty();
        for (PanelElement e : console.getLayout().elements()) {
            if (e instanceof PilotPart part) {
                PanelFaceGeometry face = PanelFaceGeometry.of(console.getBlockState(), console.shape(), part.side());
                for (float[] b : part.pickBoxes()) {
                    if (b[5] > FOOT) {
                        all = Shapes.or(all, Shapes.create(new AABB(face.point(part.x() + b[0], part.y() + b[1], b[2]), face.point(part.x() + b[3], part.y() + b[4], b[5])).intersect(new AABB(0, 0, 0, 1, 1, 1))));
                    }
                }
            }
        }
        return all;
    }

    /**
     * A click on one takes the controls, or lays a control wire. Here and not in the part's own {@code click}, which isn't told where it is, what is in which hand, nor asked whether the
     * click has done something.
     */
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        Level level = event.getLevel();
        ItemStack held = event.getItemStack();
        boolean wire = held.getItem() instanceof ControlWireItem;
        if (player.isSecondaryUseActive() || player.isSpectator() || player.isFakePlayer() || event.getUseBlock().isFalse() || held.getItem() instanceof PlateItem || held.getItem() instanceof PanelBlueprintItem || !wire && FittingsBlock.isForWires(held)
                || !(level.getBlockState(event.getPos()).getBlock() instanceof PanelBlock)
                || !(PanelBlock.aim(level, event.getPos(), player, event.getHitVec(), PanelElement::takesClicks).orElse(null) instanceof ConsolePicker.Aimed aimed)
                || !(aimed.pick().element() instanceof PilotPart part) || !(ConsoleControls.on(aimed.console()) instanceof ConsoleControls controls)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.PASS);
        if (!wire && FittingsBlock.isForWires(player.getOffhandItem()) && !FittingsBlock.isForTurning(player.getOffhandItem())) { // a wrench there would tilt the console
            return; // that hand is asked next
        }
        int at = part.partAt(aimed.pick().zone());
        String why = controls.whyNot(part);
        if (why == null && wire && at == Wires.NONE) {
            why = "controls.panel_foot";
        }
        if (why == null && wire) {
            event.setCancellationResult(Wires.click(held, level, player, event.getHand(), new Wires.Spot(event.getPos(), at)).result());
            return;
        }
        if (!level.isClientSide && (why != null || (why = controls.takeControls(part.device, player)) != null)) {
            player.displayClientMessage(Component.translatable("create_aerospace." + why), true);
        }
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
    }

    // ---- links: the window has room for two of the stick's four -----------------------------------------------------

    /** Left, right, back, forward. */
    FrequencyPair link(int k) {
        return links[k];
    }

    private int shown(int k) {
        return showsPitch ? 2 + k : k;
    }

    @Override
    public boolean isTransmitter() {
        return true;
    }

    @Override
    public boolean isReceiver() {
        return false;
    }

    @Override
    public FrequencyPair frequency() {
        return links[shown(0)];
    }

    @Override
    public void setFrequency(FrequencyPair frequency) {
        links[shown(0)] = frequency;
    }

    @Override
    public int inputCount() {
        return 1;
    }

    @Override
    public FrequencyPair inputFrequency(int index) {
        return links[shown(1)];
    }

    @Override
    public void setInputFrequency(int index, FrequencyPair frequency) {
        links[shown(1)] = frequency;
    }

    /** Else Control Panels would listen on it. What it sends itself is 0: the block sends ({@link ConsoleControls}). */
    @Override
    public boolean extraLinkSends(int index) {
        return true;
    }

    @Override
    public String linkName(int pair) {
        return "create_aerospace.controls.link." + names().get(shown(pair)).toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public List<PartOption> options() {
        return device != Device.STICK ? List.of() : List.of(PartOption.choice("shows", Component.translatable("create_aerospace.controls.shows"),
                List.of(Component.translatable("create_aerospace.controls.shows.roll"), Component.translatable("create_aerospace.controls.shows.pitch")), showsPitch ? 1 : 0));
    }

    @Override
    public boolean setOption(String key, int value) {
        boolean other = device == Device.STICK && key.equals("shows") && value == (showsPitch ? 0 : 1);
        showsPitch ^= other;
        return other;
    }

    @Override
    protected void saveOptions(CompoundTag tag, HolderLookup.Provider registries) {
        for (int k = 0; k < links.length; k++) {
            if (!links[k].isEmpty()) {
                tag.put(names().get(k), links[k].save(registries));
            }
        }
        if (showsPitch) {
            tag.putBoolean("ShowsPitch", true);
        }
    }

    @Override
    protected void loadOptions(CompoundTag tag, HolderLookup.Provider registries) {
        setName(""); // one from before it had none
        for (int k = 0; k < links.length; k++) {
            links[k] = tag.contains(names().get(k)) ? FrequencyPair.load(tag.getCompound(names().get(k)), registries) : FrequencyPair.EMPTY;
        }
        showsPitch = device == Device.STICK && tag.getBoolean("ShowsPitch");
    }
}
