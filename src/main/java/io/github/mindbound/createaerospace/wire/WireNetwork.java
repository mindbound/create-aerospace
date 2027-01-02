package io.github.mindbound.createaerospace.wire;

import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.airframe.HiddenParts;
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.client.PilotSeat;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What a player does to the wire or bearing lit under the crosshair, which may be inside a wing where no block click reaches it, and with a stick and pedals in
 * hand. The client isn't trusted.
 */
public final class WireNetwork {

    private WireNetwork() {}

    public static final String VERSION = "4";
    /** Beyond the player's own reach, in blocks: what is lit lies beside the line of sight, and a craft moves on meanwhile. */
    static final double SLOP = 3;

    /** @param end the far end of the wire that the panel or spool at {@code keeper} keeps, as it keeps it; none: the panel's bearing. If there are hooks and devices at {@code keeper}, one of those; none, with {@link Wires.Change#PART}: the block there, of any mod */
    public record Edit(BlockPos keeper, Optional<Wires.Spot> end, Wires.Change what) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = new Type<>(CreateAerospace.id("wire_edit"));
        public static final StreamCodec<ByteBuf, Edit> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Edit::keeper,
                ByteBufCodecs.optional(Wires.Spot.STREAM_CODEC), Edit::end, Wires.Change.STREAM_CODEC, Edit::what, Edit::new);

        @Override
        public Type<Edit> type() {
            return TYPE;
        }
    }

    /** How far a pilot moves a stick (else pedals), -1 to 1 ({@link Controls#steer}); {@code on} false: lets go of it. */
    public record Steer(BlockPos at, boolean stick, boolean on, float x, float y) implements CustomPacketPayload {
        public static final Type<Steer> TYPE = new Type<>(CreateAerospace.id("steer"));
        public static final StreamCodec<ByteBuf, Steer> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Steer::at, ByteBufCodecs.BOOL, Steer::stick,
                ByteBufCodecs.BOOL, Steer::on, ByteBufCodecs.FLOAT, Steer::x, ByteBufCodecs.FLOAT, Steer::y, Steer::new);

        @Override
        public Type<Steer> type() {
            return TYPE;
        }
    }

    /** Tells a player that a stick (else pedals) is in their hands now, or no more. */
    public record Hold(BlockPos at, boolean stick, boolean yours) implements CustomPacketPayload {
        public static final Type<Hold> TYPE = new Type<>(CreateAerospace.id("hold"));
        public static final StreamCodec<ByteBuf, Hold> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Hold::at, ByteBufCodecs.BOOL, Hold::stick,
                ByteBufCodecs.BOOL, Hold::yours, Hold::new);

        @Override
        public Type<Hold> type() {
            return TYPE;
        }
    }

    /** Tells who has a console's stick and pedals and how far they are moved. Those of a block of fittings come with its data. */
    public record Told(BlockPos at, Optional<UUID> stick, float roll, float pitch, Optional<UUID> pedals, float yaw) implements CustomPacketPayload {
        public static final Type<Told> TYPE = new Type<>(CreateAerospace.id("controls"));
        public static final StreamCodec<ByteBuf, Told> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Told::at, ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Told::stick, ByteBufCodecs.FLOAT, Told::roll,
                ByteBufCodecs.FLOAT, Told::pitch, ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Told::pedals, ByteBufCodecs.FLOAT, Told::yaw, Told::new);

        @Override
        public Type<Told> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(VERSION).playToServer(Edit.TYPE, Edit.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload))
                .playToServer(Steer.TYPE, Steer.STREAM_CODEC, (payload, context) -> steer((ServerPlayer) context.player(), payload))
                // a lambda: a method reference would load the client class on a dedicated server
                .playToClient(Hold.TYPE, Hold.STREAM_CODEC, (payload, context) -> PilotSeat.hold(payload))
                .playToClient(Told.TYPE, Told.STREAM_CODEC, (payload, context) -> {
                    if (context.player().level().getBlockEntity(payload.at) instanceof PanelBlockEntity first) {
                        ConsoleControls.of(first).told(payload);
                    }
                });
    }

    /** False: it isn't this player's. */
    public static boolean steer(ServerPlayer player, Steer steer) {
        ServerLevel level = player.serverLevel();
        Device d = steer.stick ? Device.STICK : Device.PEDALS;
        if (!(Controls.at(level, steer.at) instanceof Controls c) || !player.getUUID().equals(c.pilot(d))) {
            if (steer.on) { // or a client that thinks so would go on
                PacketDistributor.sendToPlayer(player, new Hold(steer.at, steer.stick, false));
            }
            return false;
        }
        if (steer.on) {
            c.steer(d, player, steer.x, steer.y);
        } else {
            c.letGo(d);
        }
        return true;
    }

    /** Null, or why nothing was done. */
    public static @Nullable String handle(ServerPlayer player, Edit edit) {
        ServerLevel level = player.serverLevel();
        if (player.isSpectator() || !player.mayBuild() || !RiggingTool.isHeld(player)) {
            return "the player can't";
        }
        if (!AeroPanelNetwork.chargeWork(player, 1)) {
            return "rate limit";
        }
        if (edit.what == Wires.Change.PART && edit.end.isEmpty()) {
            return !level.isLoaded(edit.keeper) || !level.mayInteract(player, edit.keeper) || !player.canInteractWithBlock(edit.keeper, SLOP) ? "no block the player may change"
                    : HiddenParts.toggle(level, edit.keeper, pos -> level.mayInteract(player, pos)) ? null : "nothing to do";
        }
        if (edit.end.isPresent() && level.isLoaded(edit.keeper) && level.getBlockEntity(edit.keeper) instanceof FittingsBlockEntity f) {
            int part = edit.end.get().part(), tile = f.tileOf(part);
            if (tile < 0 || !level.mayInteract(player, edit.keeper) || !player.canInteractWithBlock(edit.keeper, SLOP)) {
                return "no part the player may change";
            }
            if (edit.what == Wires.Change.TAKE) {
                FittingsBlock.takePart(level, f, tile, player);
                return null;
            }
            return edit.what == Wires.Change.PART && f.toggleHidden(part) ? null : "nothing to do";
        }
        if (!level.isLoaded(edit.keeper) || !(level.getBlockEntity(edit.keeper) instanceof WireKeeper keeper) || !level.mayInteract(player, edit.keeper)) {
            return "no panel or spool the player may change";
        }
        Wires.Wire wire = edit.end.isEmpty() ? null : keeper.wires().stream().filter(w -> w.end().equals(edit.end.get())).findFirst().orElse(null);
        if (edit.end.isPresent() && wire == null) {
            return "no such wire";
        }
        SubLevel craft = Sable.HELPER.getContaining(level, edit.keeper);
        Vec3 eye = craft == null ? player.getEyePosition() : craft.logicalPose().transformPositionInverse(player.getEyePosition());
        if ((wire == null ? eye.distanceTo(Wires.placeOrCell(level, keeper.spot())) : WirePath.of(level, keeper, wire).distance(eye)) > player.blockInteractionRange() + SLOP) {
            return "out of reach";
        }
        List<ItemStack> off = Wires.change(keeper, edit.end.orElse(null), edit.what, pos -> level.mayInteract(player, pos));
        if (off == null) {
            return "nothing to do";
        }
        if (!player.hasInfiniteMaterials()) {
            off.forEach(player.getInventory()::placeItemBackInInventory);
        }
        return null;
    }
}
