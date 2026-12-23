package io.github.mindbound.createaerospace.wire;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/** What a player does to the wire or bearing lit under the crosshair, which may be inside a wing where no block click reaches it. The client isn't trusted. */
public final class WireNetwork {

    private WireNetwork() {}

    public static final String VERSION = "1";
    /** Beyond the player's own reach, in blocks: what is lit lies beside the line of sight, and a craft moves on meanwhile. */
    static final double SLOP = 3;

    /** @param end the far end of the wire that {@code panel} keeps, as it keeps it; none: the panel's bearing */
    public record Edit(BlockPos panel, Optional<Wires.Spot> end, Wires.Change what) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = new Type<>(CreateAerospace.id("wire_edit"));
        public static final StreamCodec<ByteBuf, Edit> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Edit::panel,
                ByteBufCodecs.optional(Wires.Spot.STREAM_CODEC), Edit::end, Wires.Change.STREAM_CODEC, Edit::what, Edit::new);

        @Override
        public Type<Edit> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(VERSION).playToServer(Edit.TYPE, Edit.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
    }

    /** Null, or why nothing was done. */
    public static @Nullable String handle(ServerPlayer player, Edit edit) {
        ServerLevel level = player.serverLevel();
        if (player.isSpectator() || !player.mayBuild() || !player.isHolding(s -> s.is(Tags.Items.TOOLS_WRENCH))) {
            return "the player can't";
        }
        if (!AeroPanelNetwork.chargeWork(player, 1)) {
            return "rate limit";
        }
        if (!level.isLoaded(edit.panel) || !(level.getBlockEntity(edit.panel) instanceof AeroPanelBlockEntity panel) || !level.mayInteract(player, edit.panel)) {
            return "no panel the player may change";
        }
        Wires.Wire wire = edit.end.isEmpty() ? null : panel.wires().stream().filter(w -> w.end().equals(edit.end.get())).findFirst().orElse(null);
        if (edit.end.isPresent() && wire == null) {
            return "no such wire";
        }
        SubLevel craft = Sable.HELPER.getContaining(level, edit.panel);
        Vec3 eye = craft == null ? player.getEyePosition() : craft.logicalPose().transformPositionInverse(player.getEyePosition());
        if ((wire == null ? eye.distanceTo(panel.collar().at()) : WirePath.of(level, panel, wire).distance(eye)) > player.blockInteractionRange() + SLOP) {
            return "out of reach";
        }
        List<ItemStack> off = Wires.change(panel, edit.end.orElse(null), edit.what);
        if (off == null) {
            return "nothing to do";
        }
        if (!player.hasInfiniteMaterials()) {
            off.forEach(player.getInventory()::placeItemBackInInventory);
        }
        return null;
    }
}
