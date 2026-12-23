package io.github.mindbound.createaerospace.wire;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.api.schematic.nbt.PartialSafeNBT;
import com.simibubi.create.api.schematic.requirement.SpecialBlockEntityItemRequirement;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.AerospaceRegistry;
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
import java.util.List;
import java.util.Locale;

/**
 * What sits on a {@link FittingsBlock}'s face: hooks and at most one servo, on a grid of 4 x 4 tiles (4 x 4 pixels each), counted
 * i + 4 j along the block's own u and v, which its state turns. A servo lies on two tiles, from its first one the way it points; the red
 * one of its long sides is on the right as it points (seen from outside), the blue one on the left. Its pull is -15 to 15: centring, the redstone into the
 * red side less that into the blue side; holding, where that difference has moved it, at a full signal by one a second.
 */
public final class FittingsBlockEntity extends BlockEntity implements PartialSafeNBT, SpecialBlockEntityItemRequirement, IHaveGoggleInformation {

    public static final int SIDE = 4;
    /** How far the parts stand out of the face, in blocks. */
    static final double PLATE = 1 / 16.0, HEIGHT = 3 / 16.0;
    /** How fast the arm follows the pull, a tick: as the flaps turn. */
    private static final float EASE = 2.25f;
    /** Parts of a step of pull, as a holding servo counts them: the strongest signal, times the ticks of a second. */
    private static final int PARTS = 15 * 20, MOST_HELD = 15 * PARTS;

    private int hooks; // a bit for each tile
    private int servo = -1; // its first tile, and its turn times 16
    private int shown; // what comes in as the clients know it: red + 16 * blue + 256 if something comes in where the servo doesn't read it
    private @Nullable Integer held; // the pull of a holding servo, in PARTS; null: it is centring
    private float arm, armBefore; // client: the pull as the arm shows it
    private @Nullable VoxelShape shape;

    public FittingsBlockEntity(BlockPos pos, BlockState state) {
        super(AerospaceRegistry.FITTINGS_ENTITY.get(), pos, state);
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

    /** The servo's first tile; -1: there is none. */
    public int servo() {
        return servo < 0 ? -1 : servo & 15;
    }

    public int servoTurn() {
        return servo < 0 ? 0 : servo >> 4;
    }

    /** What is on a tile, as wires name it ({@link Wires.Spot#part}). */
    public int partAt(int tile) {
        return isHook(tile) ? tile : servo >= 0 && tile >= 0 && (tile == servo() || tile == step(servo(), servoTurn())) ? Wires.SERVO : Wires.NONE;
    }

    public boolean isEmpty() {
        return hooks == 0 && servo < 0;
    }

    /** Whether there is one part and no more. */
    boolean isLast() {
        return Integer.bitCount(hooks) + (servo >= 0 ? 1 : 0) == 1;
    }

    private boolean isFree(int tile) {
        return tile >= 0 && partAt(tile) == Wires.NONE;
    }

    public boolean addHook(int tile) {
        if (!isFree(tile)) {
            return false;
        }
        hooks |= 1 << tile;
        changed(false);
        return true;
    }

    /** Puts a servo with one of its tiles there, pointing that way. False: there is one, or no room. */
    public boolean addServo(int tile, int turn) {
        if (servo >= 0 || !isFree(tile)) {
            return false;
        }
        int first = isFree(step(tile, turn)) ? tile : isFree(step(tile, turn + 2)) ? step(tile, turn + 2) : -1;
        if (first < 0) {
            return false;
        }
        servo = first | turn << 4;
        changed(true);
        return true;
    }

    /** Turns the servo about its first tile to the next way it fits; wires stay on it. */
    public boolean turnServo() {
        for (int k = 1; servo >= 0 && k < 4; k++) {
            int turn = servoTurn() + k & 3, second = step(servo(), turn);
            if (second >= 0 && (isFree(second) || partAt(second) == Wires.SERVO)) {
                servo = servo() | turn << 4;
                changed(true);
                return true;
            }
        }
        return false;
    }

    /** Takes the part a tile belongs to; empty: there is none. */
    public ItemStack take(int tile) {
        int part = partAt(tile);
        if (part == Wires.NONE) {
            return ItemStack.EMPTY;
        }
        boolean isServo = part == Wires.SERVO;
        if (isServo) {
            servo = -1;
            held = null;
        } else {
            hooks &= ~(1 << part);
        }
        changed(isServo);
        return new ItemStack(isServo ? AerospaceRegistry.SERVO.get() : AerospaceRegistry.WIRE_HOOK.get());
    }

    private void changed(boolean redstone) {
        shape = null;
        setChanged();
        if (level != null && !level.isClientSide) {
            Wires.changed();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            if (redstone) { // dust beside it runs to it or no longer does
                getBlockState().updateNeighbourShapes(level, worldPosition, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** All that is on it, one stack of each kind. */
    public List<ItemStack> parts() {
        List<ItemStack> parts = new ArrayList<>();
        if (servo >= 0) {
            parts.add(new ItemStack(AerospaceRegistry.SERVO.get()));
        }
        if (hooks != 0) {
            parts.add(new ItemStack(AerospaceRegistry.WIRE_HOOK.get(), Integer.bitCount(hooks)));
        }
        return parts;
    }

    /** The box of a part that is there, in the block. */
    public AABB box(int part) {
        AeroPanelFrame.Axes axes = axes();
        int first = part == Wires.SERVO ? servo() : part, last = part == Wires.SERVO ? step(first, servoTurn()) : first;
        int i = Math.min(first % SIDE, last % SIDE), j = Math.min(first / SIDE, last / SIDE);
        return new AABB(AeroPanelFrame.position(axes, 2 * i, 2 * j, 0),
                AeroPanelFrame.position(axes, 2 * Math.max(first % SIDE, last % SIDE) + 2, 2 * Math.max(first / SIDE, last / SIDE) + 2, HEIGHT));
    }

    /** Where a part takes hold of a wire, in the block; null: it isn't there. */
    @Nullable Vec3 place(int part) {
        return part == Wires.SERVO ? servo < 0 ? null : top(part) : isHook(part) ? top(part) : null;
    }

    private Vec3 top(int part) {
        Direction up = axes().facing();
        AABB box = box(part);
        return box.getCenter().relative(up, (part == Wires.SERVO ? 2.5 : 2) / 16 - HEIGHT / 2); // round its hub, a hook's neck
    }

    /** What can be clicked: the plate, and the parts on it. */
    VoxelShape shape(VoxelShape plate) {
        if (shape == null) {
            VoxelShape all = plate;
            for (int part = 0; part <= Wires.SERVO; part++) {
                if (place(part) != null) {
                    all = Shapes.or(all, Shapes.create(box(part)));
                }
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

    // ---- the servo -------------------------------------------------------------------------------------------------

    /** The way its red side faces, and with 2 more turns its blue one. */
    public Direction red() {
        return direction(axes(), servoTurn() + 1);
    }

    /** The redstone into one side, 0 to 15: only what comes through that face, so nothing under or beside the servo counts. */
    public int signal(Direction side) {
        BlockPos from = worldPosition.relative(side);
        return level == null || !level.isLoaded(from) ? 0 : Mth.clamp(level.getSignal(from, side), 0, 15);
    }

    /** The pull now (server): a centring servo's as the redstone is, a holding one's where it stands. */
    public double pull() {
        return isHolding() ? held() : servo < 0 ? 0 : signal(red()) - signal(red().getOpposite());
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
        held = holding && servo >= 0 ? 0 : null;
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
        int now = servo < 0 ? 0 : signal(red()) + 16 * signal(red().getOpposite());
        for (Direction d : Direction.values()) {
            now |= servo >= 0 && d.getAxis() != red().getAxis() && d != axes().facing().getOpposite() && signal(d) > 0 ? 256 : 0;
        }
        boolean told = now != shown;
        shown = now;
        if (move() && level != null) {
            level.blockEntityChanged(worldPosition);
            told |= level.getGameTime() % 20 == 0 || Math.abs(held()) == 15; // the clients count on by themselves, but a server that lags counts slower
        }
        if (told && level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    public void clientTick() {
        move();
        armBefore = arm;
        arm += Mth.clamp((isHolding() ? (float) held() : (shown & 15) - (shown >> 4 & 15)) - arm, -EASE, EASE);
    }

    /** The pull as the arm shows it, -1 to 1. */
    public float arm(float partialTick) {
        return Mth.lerp(partialTick, armBefore, arm) / 15;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (servo < 0) {
            return false;
        }
        tooltip.add(Component.literal("    ").append(Component.translatable("create_aerospace.servo.goggles")));
        int red = shown & 15, blue = shown >> 4 & 15;
        tooltip.add(line("create_aerospace.servo.goggles.signals", red, blue));
        double pull = isHolding() ? held() : red - blue;
        String much = isHolding() ? String.format(Locale.ROOT, "%.1f", Math.abs(pull)) : String.valueOf(Math.abs(red - blue));
        tooltip.add(line("create_aerospace.servo.goggles." + (isHolding() ? "holding" : "centering")));
        tooltip.add(line("create_aerospace.servo.goggles." + (pull == 0 ? "rest" : pull > 0 ? "red" : "blue"), much));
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
        tag.putInt("Servo", servo);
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
        int s = tag.contains("Servo") ? tag.getInt("Servo") : -1, second = s < 0 || s > 63 ? -1 : step(s & 15, s >> 4);
        servo = second < 0 || isHook(s & 15) || isHook(second) ? -1 : s;
        held = servo >= 0 && tag.contains("Held", Tag.TAG_ANY_NUMERIC) ? (Integer) Mth.clamp(tag.getInt("Held"), -MOST_HELD, MOST_HELD) : null;
        shown = tag.getInt("Signals") & 511;
        shape = null;
        told();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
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
