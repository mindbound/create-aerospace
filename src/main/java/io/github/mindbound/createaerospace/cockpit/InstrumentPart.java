package io.github.mindbound.createaerospace.cockpit;

import dev.mccastle91.createcontrolling.api.PartOption;
import dev.mccastle91.createcontrolling.api.PartSize;
import dev.mccastle91.createcontrolling.api.PartWorld;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElementType;
import dev.mccastle91.createcontrolling.panel.element.PartSound;
import io.github.mindbound.createaerospace.wing.WingForces;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * One flight instrument on a console. It holds its settings only: what it shows each client works out for itself, but for how near the wing is to its stall
 * ({@link StallWatch}), and a lift gauge's signal. Two of them read a block they are linked to ({@link Link}). The names under which the settings are saved are final; one that isn't there or not known is the usual one.
 */
public final class InstrumentPart extends PanelElement {

    static final float SMALL = 4, LARGE = 6, HEIGHT = 0.5f;

    public enum Face { BLACK, CREAM }

    /** Which way the craft's nose is, seen by someone who reads the console. */
    public enum Nose {
        AHEAD, RIGHT, BEHIND, LEFT;

        /** The nose's side of a console: a cockpit plate says it itself; else read from before a wall, over the low edge of one that lies, with the head back of one overhead; a corner's second face from its own side. */
        public Direction ahead(BlockState console, int side) {
            if (console.hasProperty(PlateBlock.AHEAD)) {
                return Direction.from2DDataValue(console.getValue(PlateBlock.AHEAD).get2DDataValue() + ordinal());
            }
            AttachFace face = console.getValue(FaceAttachedHorizontalDirectionalBlock.FACE);
            Direction facing = console.getValue(HorizontalDirectionalBlock.FACING);
            Direction ahead = face == AttachFace.WALL ? facing.getOpposite() : facing;
            return Direction.from2DDataValue(ahead.get2DDataValue() + ordinal() + (side == 0 ? 0 : face == AttachFace.CEILING ? 1 : 3));
        }
    }

    public final Instrument instrument;
    private boolean large, painted;
    private Face face = Face.BLACK;
    private Nose nose = Nose.AHEAD;
    private int scale;
    private @Nullable Link link;
    private boolean builtUp;
    private int redLine;
    private static final int FASTEST = 256, STEP = 8; // Create's limit
    // a lift gauge's signal (server): on from WARN until the share is under CALM, but no less than LEAST ticks, or a wing that shakes at the edge would rattle whatever hears it
    private static final double WARN = 0.83, CALM = 0.75;
    private static final int LEAST = 10;
    // in the stall it lets go for GAP ticks of every BEAT: a bell strikes only when its signal comes on
    private static final int BEAT = 20, GAP = 4;
    private int warned; // for how many ticks it is on, 0: it isn't
    private boolean gap;

    InstrumentPart(PanelElementType<?> type, Instrument instrument) {
        super(type);
        this.instrument = instrument;
        scale = instrument.usualScale;
    }

    public boolean isLarge() {
        return large;
    }

    /** With luminous paint: its print and hands shine in the dark. */
    public boolean isPainted() {
        return painted;
    }

    public Face face() {
        return face;
    }

    public Nose nose() {
        return nose;
    }

    /** The value at the end of its scale, 0 if it has but one. */
    public int scale() {
        return scale;
    }

    /** The block it reads; null: none yet. */
    public @Nullable Link link() {
        return link;
    }

    void setLink(Link link) {
        this.link = link;
    }

    /** Whether the engine on its bearing was built pointing up, not ahead. */
    public boolean isBuiltUp() {
        return builtUp;
    }

    /** The speed its engine is to stay under, 0: none. */
    public int redLine() {
        return redLine;
    }

    @Override
    public float width() {
        return large ? LARGE : SMALL;
    }

    @Override
    public float depth() {
        return width();
    }

    @Override
    public boolean isTransmitter() {
        return instrument == Instrument.LIFT_GAUGE;
    }

    @Override
    public boolean isReceiver() {
        return false;
    }

    @Override
    public boolean takesClicks() { // or a sender takes them all
        return false;
    }

    @Override
    public int transmittedStrength() {
        return warned > 0 && !gap ? 15 : 0;
    }

    /** True only when its signal goes on or off: each time the whole block is sent to the clients. */
    @Override
    public boolean tickInWorld(PartWorld world) {
        // on a contraption of Create its dial shows nothing, so it says nothing either
        WingForces.Stall stall = world.level().getBlockEntity(world.position()) instanceof PanelBlockEntity ? StallWatch.ask(world.level(), world.position()) : null;
        if (instrument != Instrument.LIFT_GAUGE) {
            return false;
        }
        int was = transmittedStrength();
        double share = stall == null ? 0 : stall.share();
        warned = share >= WARN || warned > 0 && (share >= CALM || warned < LEAST) ? warned + 1 : 0;
        int beat = warned % BEAT;
        gap = beat >= BEAT - GAP && (gap || beat == BEAT - GAP && share >= 1); // settled once for all of it, or a wing that shakes at its stall would rattle
        return was != transmittedStrength();
    }

    // ---- luminous paint, as on a sign: glow ink puts it on, ink takes it off

    @Override
    public boolean hasPersistentState() { // or the paint isn't saved
        return true;
    }

    /** Not a click of the part's own: one that takes clicks takes them all, and what else is in the hand is never used. */
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        ItemStack held = event.getItemStack();
        Level level = event.getLevel();
        if (!held.is(Items.GLOW_INK_SAC) && !held.is(Items.INK_SAC) || player.isShiftKeyDown() || !player.mayBuild()
                || !(level.getBlockState(event.getPos()).getBlock() instanceof PanelBlock)) {
            return;
        }
        PanelBlock.aim(level, event.getPos(), player, event.getHitVec(), p -> true).ifPresent(aimed -> {
            if (aimed.pick().element() instanceof InstrumentPart part && held.is(part.painted ? Items.INK_SAC : Items.GLOW_INK_SAC)) {
                if (!level.isClientSide) {
                    part.painted = !part.painted;
                    part.sound(PartSound.of(part.painted ? SoundEvents.GLOW_INK_SAC_USE : SoundEvents.INK_SAC_USE, 1, 1));
                    held.consume(1, player);
                    aimed.console().elementChanged(part);
                }
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
        });
    }

    // ---- settings

    @Override
    public List<PartOption> options() {
        List<PartOption> all = new ArrayList<>();
        all.add(choice("size", List.of(word("size.small"), word("size.large")), large ? 1 : 0));
        all.add(choice("face", words("face", Face.values()), face.ordinal()));
        if (!instrument.scales.isEmpty()) {
            all.add(choice("scale", instrument.scales.stream().<Component>map(s -> Component.translatable("create_aerospace.instrument.scale." + instrument.id(), s)).toList(),
                    instrument.scales.indexOf(scale)));
        }
        if (instrument.needsNose) {
            all.add(choice("nose", words("nose", Nose.values()), nose.ordinal()));
        }
        if (instrument == Instrument.TILT) {
            all.add(choice("built", List.of(word("built.ahead"), word("built.up")), builtUp ? 1 : 0));
        }
        if (instrument == Instrument.ENGINE_GAUGE) {
            all.add(PartOption.stepper("red_line", redLine == 0 ? word("red_line.none") : Component.translatable("create_aerospace.instrument.red_line", redLine), redLine, 0, FASTEST, STEP));
        }
        return all;
    }

    private static PartOption choice(String key, List<Component> choices, int now) {
        return PartOption.choice(key, word(key), choices, now);
    }

    private static Component word(String key) {
        return Component.translatable("create_aerospace.instrument." + key);
    }

    private static List<Component> words(String key, Enum<?>[] all) {
        return Arrays.stream(all).map(e -> word(key + "." + saved(e))).toList();
    }

    @Override
    public @Nullable PartSize footprintFor(String key, int value) {
        float side = value == 1 ? LARGE : SMALL;
        return key.equals("size") ? new PartSize(side, side) : null;
    }

    @Override
    public boolean setOption(String key, int value) {
        PartOption option = options().stream().filter(o -> o.key().equals(key)).findFirst().orElse(null);
        if (option == null || value < option.min() || value > option.max() || value == option.value()) {
            return false;
        }
        switch (key) {
            case "size" -> large = value == 1;
            case "face" -> face = Face.values()[value];
            case "scale" -> scale = instrument.scales.get(value);
            case "nose" -> nose = Nose.values()[value];
            case "built" -> builtUp = value == 1;
            case "red_line" -> redLine = value;
            default -> throw new IllegalStateException(key);
        }
        return true;
    }

    // ---- saved by name, all of it, so that another usual setting some day changes no console there is

    @Override
    protected void saveOptions(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("Size", large ? "large" : "small");
        tag.putString("Face", saved(face));
        tag.putInt("Glow", painted ? 1 : 0);
        if (scale != 0) {
            tag.putInt("Scale", scale);
        }
        if (instrument.needsNose) {
            tag.putString("Nose", saved(nose));
        }
        if (link != null) {
            tag.putIntArray("Reads", new int[] {link.ahead(), link.right(), link.up()});
        }
        if (instrument == Instrument.TILT) {
            tag.putString("Built", builtUp ? "up" : "ahead");
        }
        if (redLine > 0) {
            tag.putInt("RedLine", redLine);
        }
    }

    @Override
    protected void loadOptions(CompoundTag tag, HolderLookup.Provider registries) {
        large = tag.getString("Size").equals("large");
        face = named(tag.getString("Face"), Face.BLACK);
        painted = tag.getInt("Glow") > 0;
        scale = instrument.scales.contains(tag.getInt("Scale")) ? tag.getInt("Scale") : instrument.usualScale;
        nose = named(tag.getString("Nose"), Nose.AHEAD);
        int[] reads = tag.getIntArray("Reads");
        link = instrument.readsBlock() && reads.length == 3 && new Link(reads[0], reads[1], reads[2]) instanceof Link l && l.isNear() ? l : null;
        builtUp = tag.getString("Built").equals("up");
        redLine = Math.clamp(tag.getInt("RedLine"), 0, FASTEST);
    }

    private static String saved(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static <E extends Enum<E>> E named(String name, E usual) {
        for (E e : usual.getDeclaringClass().getEnumConstants()) {
            if (saved(e).equals(name)) {
                return e;
            }
        }
        return usual;
    }
}
