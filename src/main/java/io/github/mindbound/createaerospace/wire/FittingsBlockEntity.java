package io.github.mindbound.createaerospace.wire;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.api.schematic.nbt.PartialSafeNBT;
import com.simibubi.create.api.schematic.requirement.SpecialBlockEntityItemRequirement;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * What sits on a {@link FittingsBlock}'s face: hooks, and one of each {@link Device}, on a grid of 4 x 4 tiles (4 x 4 pixels each), counted
 * i + 4 j along the block's own u and v, which its state turns. The red side of a device is on the right as it points (seen from outside), the blue one on the
 * left; on a mirrored block the other way round. A servo's pull is -15 to 15: centering, the redstone into the red side less that into the blue side; holding,
 * where that difference has moved it, at a full signal by one a second. A computer's pull comes on top.
 */
public final class FittingsBlockEntity extends BlockEntity implements PartialSafeNBT, SpecialBlockEntityItemRequirement, IHaveGoggleInformation, Controls {

    public static final int SIDE = 4;
    /** How far the parts stand out of the face, in blocks. */
    static final double PLATE = 1 / 16.0, HEIGHT = 3 / 16.0;
    /** How fast the arm follows the pull, a tick: as the flaps turn. */
    private static final float EASE = 2.25f;
    /** Parts of a step of pull, as a holding servo counts them: the strongest signal, times the ticks of a second. */
    private static final int PARTS = 15 * 20, MOST_HELD = 15 * PARTS;
    /** Ticks that a computer's pull lasts without a new one, as a script that stops can't take it back: twice what Gadgets & Gizmos' On Interval waits if left alone. */
    public static final int LASTS = 40;
    /** What less of it than this has changed isn't told to the clients. */
    private static final double SHOWN = 0.15;

    private int hooks, hidden; // a bit for each tile; for each part that is hidden by itself, a hook or the servo
    private final int[] devices = {-1, -1, -1}; // the first tile of each and its turn times 16; -1: there is none
    private int shown; // what comes in as the clients know it: red + 16 * blue + 256 if something comes in where the servo doesn't read it
    private @Nullable Integer held; // the pull of a holding servo, in PARTS; null: it is centring
    private double computed; // a computer's pull, until that tick (server)
    private long until;
    private float computedShown; // as the clients know it
    private float arm, armBefore; // client: the pull as the arm shows it
    private final Grips grips = new Grips();
    private @Nullable VoxelShape shape;

    public FittingsBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.FITTINGS_ENTITY.get(), pos, state);
    }

    /** What a face has one of at most, pointing one of four ways. */
    public enum Device {
        /** On two tiles, from its first one the way it points. */
        SERVO("Servo", Wires.SERVO),
        /** On 2 x 2 tiles, the first the one with the lowest i and j; its rear two carry the wires for roll, the front two those for pitch. */
        STICK("Stick", Wires.ROLL),
        /** On the whole row across the way they point. */
        PEDALS("Pedals", Wires.YAW);

        private final String key;
        /** One of its parts, as wires name them. */
        final int part;

        Device(String key, int part) {
            this.key = key;
            this.part = part;
        }

        /** The tiles it covers from there; none: it would hang over the face's edge. */
        private List<Integer> tiles(int tile, int turn) {
            int i = tile % SIDE, j = tile / SIDE, next = step(tile, turn);
            return switch (this) {
                case SERVO -> next < 0 ? List.of() : List.of(tile, next);
                case STICK -> Math.max(i, j) == SIDE - 1 ? List.of() : List.of(tile, tile + 1, tile + SIDE, tile + SIDE + 1);
                case PEDALS -> IntStream.range(0, SIDE).map(k -> turn % 2 == 0 ? i + SIDE * k : SIDE * j + k).boxed().toList();
            };
        }

        /** Which of the places that cover a clicked tile is tried first, the least: the click's own, the stick's nearest the middle. */
        private int order(int tile, int clicked) {
            return this == STICK ? Math.abs(tile % SIDE - 1) + Math.abs(tile / SIDE - 1) : tile == clicked ? 0 : 1;
        }

        public ItemStack item() {
            return new ItemStack(switch (this) {
                case SERVO -> AerospaceRegistry.SERVO.get();
                case STICK -> AerospaceRegistry.CONTROL_STICK.get();
                case PEDALS -> AerospaceRegistry.RUDDER_PEDALS.get();
            });
        }

        /** The one a part belongs to; null: a hook or nothing. */
        public static @Nullable Device of(int part) {
            return switch (part) {
                case Wires.SERVO -> SERVO;
                case Wires.ROLL, Wires.PITCH -> STICK;
                case Wires.YAW -> PEDALS;
                default -> null;
            };
        }
    }

    // ---- tiles ---------------------------------------------------------------------------------------------------

    /** The tile beside another: turn 0 to 3 is along u, along v, back along u, back along v. -1: off the face. */
    public static int step(int tile, int turn) {
        int i = tile % SIDE + new int[] {1, 0, -1, 0}[turn & 3], j = tile / SIDE + new int[] {0, 1, 0, -1}[turn & 3];
        return i < 0 || j < 0 || i >= SIDE || j >= SIDE ? -1 : i + SIDE * j;
    }

    public static Direction direction(AeroPanelFrame.Axes axes, int turn) {
        Direction d = turn % 2 == 0 ? axes.u() : axes.v();
        return (turn & 3) < 2 ? d : d.getOpposite();
    }

    /** The turn that points this way; -1: none does. */
    public static int turnOf(AeroPanelFrame.Axes axes, Direction way) {
        for (int turn = 0; turn < 4; turn++) {
            if (direction(axes, turn) == way) {
                return turn;
            }
        }
        return -1;
    }

    public AeroPanelFrame.Axes axes() {
        return AeroPanelFrame.axes(getBlockState());
    }

    /** The tile at a place on or in the block. */
    public static int tileAt(AeroPanelFrame.Axes axes, Vec3 inBlock) {
        double[] g = AeroPanelFrame.gridCoordinates(axes, inBlock);
        return Mth.clamp(Mth.floor(g[0] / 2), 0, SIDE - 1) + SIDE * Mth.clamp(Mth.floor(g[1] / 2), 0, SIDE - 1);
    }

    public boolean isHook(int tile) {
        return tile >= 0 && tile < SIDE * SIDE && (hooks >> tile & 1) != 0;
    }

    @Override
    public boolean has(Device d) {
        return devices[d.ordinal()] >= 0;
    }

    /** Its first tile; -1: there is none. */
    public int first(Device d) {
        return has(d) ? devices[d.ordinal()] & 15 : -1;
    }

    /** The way it points. */
    public int turn(Device d) {
        return has(d) ? devices[d.ordinal()] >> 4 : 0;
    }

    private List<Integer> tiles(Device d) {
        return has(d) ? d.tiles(first(d), turn(d)) : List.of();
    }

    // A part's, or a bare tile alone. The stick's front ones have none of its tiles ahead of them.
    private List<Integer> tiles(int part) {
        Device d = Device.of(part);
        return d == null ? List.of(part) : d != Device.STICK ? tiles(d)
                : tiles(d).stream().filter(t -> tiles(d).contains(step(t, turn(d))) == (part == Wires.ROLL)).toList();
    }

    /** What is on a tile, as wires name it ({@link Wires.Spot#part}). */
    public int partAt(int tile) {
        return isHook(tile) ? tile : IntStream.rangeClosed(Wires.SERVO, Wires.YAW).filter(p -> Device.of(p) != null && tiles(p).contains(tile)).findFirst().orElse(Wires.NONE);
    }

    /** Whether a part is there. */
    private boolean hasPart(int part) {
        return Device.of(part) instanceof Device d ? has(d) : isHook(part);
    }

    public boolean isEmpty() {
        return parts().isEmpty();
    }

    /** Whether there is one part and no more. */
    boolean isLast() {
        return parts().stream().mapToInt(ItemStack::getCount).sum() == 1;
    }

    private boolean isFree(int tile) {
        return tile >= 0 && partAt(tile) == Wires.NONE;
    }

    public boolean addHook(int tile) {
        if (!isFree(tile)) {
            return false;
        }
        hooks |= 1 << tile;
        hidden &= ~(1 << tile);
        changed(false);
        return true;
    }

    // Whether nothing else is in its way there.
    private boolean fits(Device d, int tile, int turn) {
        List<Integer> on = d.tiles(tile, turn);
        return !on.isEmpty() && on.stream().allMatch(t -> isFree(t) || tiles(d).contains(t));
    }

    /** Puts one with one of its tiles there, pointing that way. False: there is one, or no room. */
    public boolean add(Device d, int tile, int turn) {
        int first = has(d) ? -1 : IntStream.range(0, SIDE * SIDE).filter(t -> d.tiles(t, turn).contains(tile) && fits(d, t, turn)).boxed()
                .min(Comparator.comparingInt(t -> d.order(t, tile))).orElse(-1);
        return first >= 0 && put(d, first, turn);
    }

    /** Turns it, a servo and pedals about their first tile, to the next way it fits; wires stay on it. */
    public boolean turnOn(Device d) {
        for (int k = 1; has(d) && k < 4; k++) {
            if (fits(d, first(d), turn(d) + k & 3)) {
                return put(d, first(d), turn(d) + k & 3);
            }
        }
        return false;
    }

    private boolean put(Device d, int first, int turn) {
        letGo(d);
        devices[d.ordinal()] = first | turn << 4;
        changed(d == Device.SERVO);
        return true;
    }

    /** A tile of a part; -1: there is no such part. */
    int tileOf(int part) {
        return !hasPart(part) ? -1 : Device.of(part) instanceof Device d ? devices[d.ordinal()] & 15 : part;
    }

    /** Takes the part a tile belongs to; empty: there is none. */
    public ItemStack take(int tile) {
        int part = partAt(tile);
        if (part == Wires.NONE) {
            return ItemStack.EMPTY;
        }
        Device d = Device.of(part);
        if (d != null) {
            letGo(d);
            devices[d.ordinal()] = -1;
            held = d == Device.SERVO ? null : held;
        } else {
            hooks &= ~(1 << part);
        }
        hidden &= ~(1 << part);
        changed(d == Device.SERVO);
        return d == null ? new ItemStack(AerospaceRegistry.WIRE_HOOK.get()) : d.item();
    }

    private void changed(boolean redstone) {
        shape = null;
        setChanged();
        if (level != null && !level.isClientSide) {
            Wires.changed();
            invalidateCapabilities(); // what a computer beside it can call
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            if (redstone) { // dust beside it runs to it or no longer does
                getBlockState().updateNeighbourShapes(level, worldPosition, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** Whether a hook or the servo is hidden by itself. */
    public boolean isHidden(int part) {
        return part >= 0 && part <= Wires.SERVO && (hidden >> part & 1) != 0;
    }

    /** Hides a hook or the servo, or shows it. False: there is none; a stick and pedals are never hidden. */
    boolean toggleHidden(int part) {
        if (part < 0 || part > Wires.SERVO || !hasPart(part)) {
            return false;
        }
        hidden ^= 1 << part;
        changed(false);
        return true;
    }

    /** All that is on it, one stack of each kind. */
    public List<ItemStack> parts() {
        List<ItemStack> parts = new ArrayList<>();
        Arrays.stream(Device.values()).filter(this::has).forEach(d -> parts.add(d.item()));
        if (hooks != 0) {
            parts.add(new ItemStack(AerospaceRegistry.WIRE_HOOK.get(), Integer.bitCount(hooks)));
        }
        return parts;
    }

    /** The box of a part that is there or of a bare tile, in the block. */
    public AABB box(int part) {
        List<Integer> tiles = tiles(part); // in rising order but for a servo's
        int a = tiles.stream().min(Comparator.naturalOrder()).orElseThrow(), b = tiles.stream().max(Comparator.naturalOrder()).orElseThrow();
        return box(2 * (a % SIDE), 2 * (a / SIDE), 2 * (b % SIDE) + 2, 2 * (b / SIDE) + 2, height(part));
    }

    private static double height(int part) {
        return part == Wires.YAW ? 7 / 16.0 : HEIGHT;
    }

    /** The middle of what a device covers, on the face it stands on. */
    public Vec3 foot(Device d) {
        List<Integer> tiles = tiles(d);
        return AeroPanelFrame.position(axes(), 1 + tiles.stream().mapToInt(t -> 2 * (t % SIDE)).average().orElse(0), 1 + tiles.stream().mapToInt(t -> 2 * (t / SIDE)).average().orElse(0), 0);
    }

    // In grid steps (8 to a block) along u and v.
    private AABB box(double i, double j, double toI, double toJ, double height) {
        return new AABB(AeroPanelFrame.position(axes(), i, j, 0), AeroPanelFrame.position(axes(), toI, toJ, height));
    }

    /** Where a part takes hold of a wire, in the block; null: it isn't there. */
    @Override
    public @Nullable Vec3 place(int part) {
        if (!hasPart(part)) {
            return null;
        }
        AABB box = box(part);
        Direction up = axes().facing(); // round a servo's hub, a hook's neck, the stick's drums, the middle of the pedals' bar
        return box.getCenter().relative(up, (part == Wires.SERVO || part == Wires.YAW ? 2.5 : part < Wires.SERVO ? 2 : 1.75) / 16 - height(part) / 2);
    }

    /** What can be clicked: the plate, and the parts on it. */
    VoxelShape shape(VoxelShape plate) {
        if (shape == null) {
            VoxelShape all = plate;
            for (int part = 0; part <= Wires.YAW; part++) {
                if (hasPart(part)) {
                    all = Shapes.or(all, Shapes.create(box(part)));
                }
            }
            if (has(Device.STICK)) { // upright: it leans no further than a pixel or two out of this
                int i = first(Device.STICK) % SIDE, j = first(Device.STICK) / SIDE;
                all = Shapes.or(all, Shapes.create(box(2 * i + 1.25, 2 * j + 1.25, 2 * i + 2.75, 2 * j + 2.75, 14 / 16.0)));
            }
            shape = all;
        }
        return shape;
    }

    @Override
    @SuppressWarnings("deprecation") // vanilla's way to tell a block entity of its block's new state
    public void setBlockState(BlockState state) {
        super.setBlockState(state);
        shape = null; // turned
    }

    /** The way a device points: a stick's and the pedals' is the nose, as the pilot means it. */
    @Override
    public Direction ahead(int part) {
        return direction(axes(), turn(Device.of(part)));
    }

    // ---- in a pilot's hands ----------------------------------------------------------------------------------------

    @Override
    public Grips grips() {
        return grips;
    }

    @Override
    public Direction up() {
        return axes().facing();
    }

    @Override
    public boolean isMirrored(Device d) {
        return getBlockState().getValue(AeroPanelBlock.MIRRORED);
    }

    @Override
    public void tellGrips() {
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    // ---- the servo pulls too ---------------------------------------------------------------------------------------

    @Override
    public double pull(int part) {
        return part == Wires.SERVO ? pull() : Controls.super.pull(part);
    }

    @Override
    public double held(int part) {
        return part == Wires.SERVO ? held() : 0;
    }

    /** Its arm. */
    @Override
    public Vec3 pointer(int part) {
        return part == Wires.SERVO ? Vec3.atLowerCornerOf(ahead(part).getNormal()) : Controls.super.pointer(part);
    }

    // ---- the servo -------------------------------------------------------------------------------------------------

    /** The way its red side faces, and with 2 more turns its blue one. */
    public Direction red() {
        return red(Device.SERVO);
    }

    @Override
    public Direction red(Device d) {
        return direction(axes(), turn(d) + 1);
    }

    /** The redstone into one side, 0 to 15: only what comes through that face, so nothing under or beside the servo counts. */
    public int signal(Direction side) {
        BlockPos from = worldPosition.relative(side);
        return level == null || !level.isLoaded(from) ? 0 : Mth.clamp(level.getSignal(from, side), 0, 15);
    }

    /** The pull now (server): a centring servo's as the redstone is, a holding one's where it stands, and what a computer adds. */
    public double pull() {
        return !has(Device.SERVO) ? 0 : Math.clamp((isHolding() ? held() : signal(red()) - signal(red().getOpposite())) + computed(), -15, 15);
    }

    /** What a computer adds now (server). */
    private double computed() {
        return level != null && level.getGameTime() < until ? computed : 0;
    }

    /** A computer's pull (server), -15 to 15, for the next {@link #LASTS} ticks. Never saved. */
    public void compute(double pull) {
        if (level != null) {
            computed = Double.isFinite(pull) ? Math.clamp(pull, -15, 15) : 0;
            until = level.getGameTime() + LASTS;
        }
    }

    public boolean isHolding() {
        return held != null;
    }

    /** What it pulls with no signal. */
    public double held() {
        return held == null ? 0 : (double) held / PARTS;
    }

    /**
     * Lets a servo hold, from the middle whatever signal is on (or two clicks with a button in would lock it at its stop), or go back to the
     * middle whenever it has no signal.
     */
    public void setHolding(boolean holding) {
        held = holding && has(Device.SERVO) ? 0 : null;
        changed(false);
    }

    // On both sides alike: the clients are told where it stands when a signal changes, and count on from there.
    private boolean move() {
        int before = held == null ? 0 : held;
        if (held != null) {
            held = Mth.clamp(held + (shown & 15) - (shown >> 4 & 15), -MOST_HELD, MOST_HELD);
        }
        return held != null && held != before;
    }

    void serverTick() {
        int now = !has(Device.SERVO) ? 0 : signal(red()) + 16 * signal(red().getOpposite());
        for (Direction d : Direction.values()) {
            now |= has(Device.SERVO) && d.getAxis() != red().getAxis() && d != axes().facing().getOpposite() && signal(d) > 0 ? 256 : 0;
        }
        boolean told = now != shown;
        shown = now;
        if (move() && level != null) {
            level.blockEntityChanged(worldPosition);
            told |= level.getGameTime() % 20 == 0 || Math.abs(held()) == 15; // the clients count on by themselves, but a server that lags counts slower
        }
        double adds = computed();
        if (Math.abs(adds - computedShown) > SHOWN || adds == 0 && computedShown != 0) {
            computedShown = (float) adds;
            told = true;
        }
        if (level != null) {
            checkGrips(level);
        }
        if (told && level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public void clientTick() {
        move();
        armBefore = arm;
        arm += Mth.clamp((float) shownPull() - arm, -EASE, EASE);
        grips.ease(Device.STICK);
        grips.ease(Device.PEDALS);
    }

    /** The pull as a client knows it. */
    private double shownPull() {
        return Math.clamp((isHolding() ? held() : (shown & 15) - (shown >> 4 & 15)) + computedShown, -15, 15);
    }

    /** The pull as the arm shows it, -1 to 1. */
    public float arm(float partialTick) {
        return Mth.lerp(partialTick, armBefore, arm) / 15;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (!has(Device.SERVO)) {
            return false;
        }
        tooltip.add(Component.literal("    ").append(Component.translatable("create_aerospace.servo.goggles")));
        int red = shown & 15, blue = shown >> 4 & 15;
        tooltip.add(line("create_aerospace.servo.goggles.signals", red, blue));
        double pull = shownPull();
        String much = isHolding() || computedShown != 0 ? String.format(Locale.ROOT, "%.1f", Math.abs(pull)) : String.valueOf(Math.abs(red - blue));
        tooltip.add(line("create_aerospace.servo.goggles." + (isHolding() ? "holding" : "centering")));
        tooltip.add(line("create_aerospace.servo.goggles." + (pull == 0 ? "rest" : pull > 0 ? "red" : "blue"), much));
        if (computedShown != 0) {
            tooltip.add(line("create_aerospace.servo.goggles.computer", String.format(Locale.ROOT, "%.1f", Math.abs(computedShown)), Component.translatable("create_aerospace.servo.goggles.computer." + (computedShown > 0 ? "red" : "blue"))));
        }
        if ((shown & 256) != 0) {
            tooltip.add(line("create_aerospace.servo.goggles.elsewhere"));
        }
        if (level != null && Sable.HELPER.getContaining(level, worldPosition) == null) {
            tooltip.add(line("create_aerospace.servo.goggles.ground"));
        }
        return true;
    }

    private static Component line(String key, Object... values) {
        return Component.literal("     ").append(Component.translatable(key, values).withStyle(ChatFormatting.GRAY));
    }

    // ---- saved, sent, printed --------------------------------------------------------------------------------------

    @Override
    public void writeSafe(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("Hooks", hooks);
        tag.putInt("Hidden", hidden);
        Arrays.stream(Device.values()).filter(d -> has(d) || d == Device.SERVO).forEach(d -> tag.putInt(d.key, devices[d.ordinal()]));
        if (held != null) {
            tag.putInt("Held", held);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writeSafe(tag, registries);
        tag.putInt("Signals", shown);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        hooks = tag.getInt("Hooks") & 0xFFFF;
        Arrays.fill(devices, -1);
        for (Device d : Device.values()) { // one after the other: none lies on what is there by then
            int s = tag.contains(d.key) ? tag.getInt(d.key) : -1;
            devices[d.ordinal()] = s >= 0 && s < 64 && fits(d, s & 15, s >> 4) ? s : -1;
        }
        hidden = tag.getInt("Hidden") & (hooks | (has(Device.SERVO) ? 1 << Wires.SERVO : 0));
        held = has(Device.SERVO) && tag.contains("Held", Tag.TAG_ANY_NUMERIC) ? (Integer) Mth.clamp(tag.getInt("Held"), -MOST_HELD, MOST_HELD) : null;
        shown = tag.getInt("Signals") & 511;
        computedShown = tag.getFloat("Computed");
        for (Device d : Device.values()) {
            grips.told(d, has(d) && tag.hasUUID(d.key + "Pilot") ? tag.getUUID(d.key + "Pilot") : null, tag.getFloat(d.key + "X"), tag.getFloat(d.key + "Y"));
        }
        shape = null;
        told();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveCustomOnly(registries);
        grips.held.forEach((d, g) -> { // told, never saved
            tag.putUUID(d.key + "Pilot", g.pilot);
            tag.putFloat(d.key + "X", g.x);
            tag.putFloat(d.key + "Y", g.y);
        });
        tag.putFloat("Computed", computedShown);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public ItemRequirement getRequiredItems(BlockState state) {
        return isEmpty() ? ItemRequirement.NONE : new ItemRequirement(ItemRequirement.ItemUseType.CONSUME, parts());
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        told();
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        told();
    }

    private void told() {
        if (level != null && !level.isClientSide) {
            Wires.changed();
        }
    }
}
