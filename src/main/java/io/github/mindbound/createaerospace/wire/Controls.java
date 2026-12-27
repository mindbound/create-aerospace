package io.github.mindbound.createaerospace.wire;

import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** What a pilot takes in hand at one place, a stick and pedals, and what pulls wires there. Who has them is kept in their owner's {@link Grips}. */
public interface Controls {

    /** The controls at a place; null: there are none, or it isn't loaded. */
    static @Nullable Controls at(Level level, BlockPos pos) {
        return !level.isLoaded(pos) ? null : switch (level.getBlockEntity(pos)) { // asked alone it would load the chunk
            case Controls c -> c;
            case PanelBlockEntity first when ConsoleControls.of(first) instanceof ConsoleControls c && (c.has(Device.STICK) || c.has(Device.PEDALS)) -> c;
            case null, default -> null;
        };
    }

    // ---- their owner's ---------------------------------------------------------------------------------------------

    @Nullable Level getLevel();

    BlockPos getBlockPos();

    Grips grips();

    boolean has(Device d);

    /** The way the face they stand on looks. */
    Direction up();

    boolean isMirrored(Device d);

    /** The way a device points: a stick's and the pedals' is the nose, as the pilot means it. */
    Direction ahead(int part);

    /** Its red side: on the right as it points, seen from outside, on what is mirrored on the left. */
    Direction red(Device d);

    /** Where a part takes hold of a wire, in the block; null: it isn't there. */
    @Nullable Vec3 place(int part);

    /** Tells the clients who has what, and how far it is moved. */
    void tellGrips();

    // ---- in a pilot's hands ----------------------------------------------------------------------------------------

    /** Who has it; null: nobody. */
    default @Nullable UUID pilot(Device d) {
        return grips().held.get(d) instanceof Grip g ? g.pilot : null;
    }

    // Another one's, but for one who hasn't been heard from.
    private boolean isTaken(Device d, Player player) {
        return grips().held.get(d) instanceof Grip g && !g.pilot.equals(player.getUUID()) && player.level().getGameTime() - g.heard <= Grips.SILENCE;
    }

    /** Puts a stick or pedals that are there into a player's hands. False: another one has them. */
    default boolean take(Device d, Player player) {
        if (!has(d) || isTaken(d, player)) {
            return false;
        }
        if (!player.getUUID().equals(pilot(d))) {
            letGo(d);
        }
        Grip g = grips().held.computeIfAbsent(d, k -> new Grip(player.getUUID()));
        g.player = player;
        g.heard = player.level().getGameTime();
        g.here = player.level().isClientSide;
        tellGrips();
        tellPilot(d, g, true);
        return true;
    }

    /** A click on it: with it the player takes the nearest free other one, pedals with a stick and a stick with pedals. Null, or why not. */
    default @Nullable String takeControls(Device d, Player player) {
        if (up() != Direction.UP) { // landed upside down
            return "fittings.floor";
        }
        if (!take(d, player)) {
            return "controls.others";
        }
        Device other = d == Device.STICK ? Device.PEDALS : Device.STICK;
        int far = Grips.BESIDE;
        BlockPos here = getBlockPos();
        BlockPos.betweenClosedStream(here.offset(-far, -far, -far), here.offset(far, far, far))
                .map(p -> at(player.level(), p)).filter(c -> c != null && c.has(other) && c.up() == Direction.UP && !c.isTaken(other, player))
                .min(Comparator.comparingDouble(c -> c.getBlockPos().distSqr(here))).ifPresent(c -> c.take(other, player));
        return null;
    }

    /** Moves it, for who has it only. Whether it was somewhere else before. */
    default boolean steer(Device d, Player player, float x, float y) {
        if (!player.getUUID().equals(pilot(d)) || !Float.isFinite(x) || !Float.isFinite(y)) {
            return false;
        }
        Grip g = grips().held.get(d);
        float wasX = g.x, wasY = g.y;
        g.x = Mth.clamp(x, -1, 1);
        g.y = Mth.clamp(y, -1, 1);
        g.heard = player.level().getGameTime();
        if (g.x == wasX && g.y == wasY) {
            return false;
        }
        tellGrips();
        return true;
    }

    /** Lets go of it: back to the middle. */
    default void letGo(Device d) {
        Grip g = grips().held.remove(d);
        if (g != null) {
            tellGrips();
            tellPilot(d, g, false);
        }
    }

    private void tellPilot(Device d, Grip g, boolean yours) {
        if (g.player instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new WireNetwork.Hold(getBlockPos(), d == Device.STICK, yours));
        }
    }

    /** Once a tick, on the server. */
    default void checkGrips(Level level) {
        if (!grips().held.isEmpty()) {
            Map.copyOf(grips().held).forEach((d, g) -> checkGrip(d, g, level));
        }
    }

    // A pilot who is dead, gone or too far off has let go. One who is only silent (a client that hangs) has let it go back to the middle, and goes on when heard again.
    private void checkGrip(Device d, Grip g, Level level) {
        if (!(g.player instanceof Player p) || p.level() != level || !p.isAlive() || p.isSpectator() || !isInReach(p)) {
            letGo(d);
        } else if (level.getGameTime() - g.heard > Grips.SILENCE && (g.x != 0 || g.y != 0)) {
            g.x = g.y = 0;
            tellGrips();
        }
    }

    // A little farther than where a click reaches.
    private boolean isInReach(Player player) {
        double reach = player.blockInteractionRange() + WireNetwork.SLOP;
        return Sable.HELPER.distanceSquaredWithSubLevels(player.level(), player.getEyePosition(), Vec3.atCenterOf(getBlockPos())) <= reach * reach;
    }

    // ---- on the wires ----------------------------------------------------------------------------------------------

    /** How hard a source pulls on the red strands now (server), -15 to 15. */
    default double pull(int part) {
        // the red side is the pilot's left on what is mirrored: there the wires turn the flaps the mirrored way
        return 15 * (part != Wires.PITCH && isMirrored(Device.of(part)) ? -moved(part) : moved(part));
    }

    /** How far the stick is moved to the pilot's right (roll) or back (pitch), or the right pedal ahead (yaw), -1 to 1 (server). */
    default float moved(int part) {
        Grip g = grips().held.get(Device.of(part));
        return g == null ? 0 : part == Wires.PITCH ? g.y : g.x;
    }

    /** What it pulls with no signal and no pilot. */
    default double held(int part) {
        return 0;
    }

    /** What of a source moves with its pull: the stick, the end of the pedals' bar on the red side. */
    default Vec3 pointer(int part) {
        return Vec3.atLowerCornerOf((part == Wires.YAW ? red(Device.PEDALS) : up()).getNormal());
    }

    /** Where that goes with a pull on the red strands: to the red side; the stick for pitch back; the bar's end ahead. */
    default Vec3 swing(int part) {
        return Vec3.atLowerCornerOf((part == Wires.PITCH ? ahead(part).getOpposite() : part == Wires.YAW ? ahead(part) : red(Device.of(part))).getNormal());
    }

    /** How far the stick leans to the pilot's right (roll) or back (pitch) or the right pedal is ahead (yaw), as drawn, -1 to 1. */
    default float lean(int part, float partialTick) {
        int k = part - Wires.ROLL;
        return Mth.lerp(partialTick, grips().leanBefore[k], grips().lean[k]);
    }

    /** Whoever has the stick or the pedals, and how far they are moved, -1 to 1. */
    final class Grip {
        final UUID pilot;
        @Nullable Player player; // server: the same
        float x, y; // the stick to the pilot's right and back; the right pedal
        long heard; // server: when the pilot's client last told
        boolean here; // client: moved from here, so what comes back late isn't shown

        Grip(UUID pilot) {
            this.pilot = pilot;
        }
    }

    /** Who has what at one place. Never saved. */
    final class Grips {
        /** How fast the stick and the pedals follow as drawn, of their way, a tick. */
        private static final float LEAN = 0.34f;
        /** How long a pilot's client may be silent, in ticks. */
        private static final int SILENCE = 40;
        /** How far from a stick its pedals may be, in blocks. */
        private static final int BESIDE = 3;

        final Map<Device, Grip> held = new EnumMap<>(Device.class);
        private final float[] lean = new float[3], leanBefore = new float[3]; // client: roll, pitch and yaw as drawn

        /** Client: what the server says of one. {@code pilot} null: nobody has it. */
        void told(Device d, @Nullable UUID pilot, float x, float y) {
            Grip was = held.remove(d);
            if (pilot != null) {
                Grip g = new Grip(pilot);
                g.here = was != null && was.here && was.pilot.equals(pilot);
                g.x = g.here ? was.x : x;
                g.y = g.here ? was.y : y;
                held.put(d, g);
            }
        }

        /** Client: once a tick. */
        void ease(Device d) {
            Grip g = held.get(d);
            for (int k = d == Device.PEDALS ? 2 : 0; k < (d == Device.PEDALS ? 3 : 2); k++) {
                leanBefore[k] = lean[k];
                lean[k] += Mth.clamp((g == null ? 0 : k == 1 ? g.y : g.x) - lean[k], -LEAN, LEAN);
            }
        }
    }
}
