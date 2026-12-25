package io.github.mindbound.createaerospace.airframe;

import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a player pulls with the wrench, sent to the server, which believes none of it: see {@link AeroPanelNetwork}, whose checks these are. */
public final class AirframeNetwork {

    private AirframeNetwork() {}

    /** Reach beyond the player's own, in blocks: a hoop goes up to 8.5 blocks away from its frame. */
    private static final double REACH = 9;

    /**
     * One number of a part of a frame, pulled to a value.
     *
     * @param frames the first is the one that is pulled; with it go others of the same body, by their hoops only
     * @param turn   how the first stands as the client sees it ({@link AeroPanelNetwork#frameOf}): turned since, its ends are not where they were
     */
    public record Pull(int stroke, List<BlockPos> frames, byte turn, byte part, byte grip, short value) implements CustomPacketPayload {
        public static final Type<Pull> TYPE = new Type<>(CreateAerospace.id("airframe_pull"));
        public static final StreamCodec<ByteBuf, Pull> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Pull::stroke, BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(AirframeRow.MOST)), Pull::frames,
                ByteBufCodecs.BYTE, Pull::turn, ByteBufCodecs.BYTE, Pull::part, ByteBufCodecs.BYTE, Pull::grip, ByteBufCodecs.SHORT, Pull::value, Pull::new);

        @Override
        public Type<Pull> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(AeroPanelNetwork.VERSION).playToServer(Pull.TYPE, Pull.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
    }

    /** How many frames it changed; -1: refused. */
    public static int handle(ServerPlayer player, Pull pull) {
        ServerLevel level = player.serverLevel();
        if (AeroPanelNetwork.mayEdit(player) != null || pull.frames.isEmpty() || pull.part < 0 || pull.part >= AirframeData.Part.values().length || pull.grip < 0
                || pull.grip >= Outline.Grip.values().length || !AeroPanelNetwork.chargePull(player, pull.frames.size())) {
            return -1;
        }
        BlockPos pos = pull.frames.getFirst();
        if (!player.canInteractWithBlock(pos, REACH) || !(level.getBlockEntity(pos) instanceof AirframeBlockEntity first)
                || AeroPanelNetwork.frameOf(first.getBlockState()) != pull.turn) {
            return -1;
        }
        AirframeData.Part part = AirframeData.Part.values()[pull.part];
        Set<BlockPos> asked = new HashSet<>(pull.frames);
        Map<BlockPos, AeroPanelHistory.Hoop> changes = new LinkedHashMap<>();
        for (AirframeBlockEntity f : asked.size() > 1 && part == AirframeData.Part.HOOP ? AirframeRow.body(first) : List.of(first)) {
            AirframeData before = f.getData(), after = f.pulled(before, part, Outline.Grip.values()[pull.grip], pull.value);
            if (asked.contains(f.getBlockPos()) && !after.equals(before) && !f.hasKeptData() && level.mayInteract(player, f.getBlockPos())) {
                f.setData(after);
                changes.put(f.getBlockPos(), new AeroPanelHistory.Hoop(f.getBlockState(), before, after));
            }
        }
        AeroPanelHistory.of(player.getUUID()).recordHoops(level.dimension(), pull.stroke, changes);
        return changes.size();
    }
}
