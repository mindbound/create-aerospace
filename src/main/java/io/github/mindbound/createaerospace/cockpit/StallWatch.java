package io.github.mindbound.createaerospace.cockpit;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.client.Flight;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * How near a craft's wing is to its stall: only the server knows what the air does to it. While an instrument aboard asks, once a tick, those who see the craft are told
 * whenever that changes, and once a second for whoever came near since.
 */
public final class StallWatch {

    public static final String VERSION = "1";
    /** What a hand or a bar would hardly show isn't told. */
    private static final double SHARE = 0.005, SPEED = 0.05;
    /** Ticks: told no more often, and no more seldom. */
    static final int PAUSE = 2;
    public static final int AGAIN = 20;

    private static final Map<ServerSubLevel, StallWatch> ALL = new WeakHashMap<>(); // server thread only

    private long asked = -1, told = Long.MIN_VALUE / 2;
    private WingForces.@Nullable Stall now;
    private float share = Float.NaN, speed = Float.NaN; // as told

    private StallWatch() {}

    /** @param share {@link WingForces.Stall}'s; not a number: there is no reading, the {@code speed} too */
    public record Told(UUID craft, float share, float speed) implements CustomPacketPayload {
        public static final Type<Told> TYPE = new Type<>(CreateAerospace.id("stall"));
        public static final StreamCodec<ByteBuf, Told> STREAM_CODEC = StreamCodec.composite(UUIDUtil.STREAM_CODEC, Told::craft, ByteBufCodecs.FLOAT, Told::share,
                ByteBufCodecs.FLOAT, Told::speed, Told::new);

        @Override
        public Type<Told> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        // a lambda: a method reference would load the client class on a dedicated server
        event.registrar(VERSION).playToClient(Told.TYPE, Told.STREAM_CODEC, (payload, context) -> Flight.told(payload));
    }

    /** For an instrument at {@code pos}, each tick; null: it is on no craft, or that has no reading. */
    static WingForces.@Nullable Stall ask(Level level, BlockPos pos) {
        return Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel craft ? ALL.computeIfAbsent(craft, c -> new StallWatch()).look(craft) : null;
    }

    private WingForces.@Nullable Stall look(ServerSubLevel craft) {
        long tick = craft.getLevel().getGameTime();
        if (tick == asked) {
            return now;
        }
        asked = tick;
        now = WingForces.stallOf(craft);
        float a = now == null ? Float.NaN : (float) now.share(), v = now == null ? Float.NaN : (float) now.speed();
        boolean other = Float.isNaN(a) != Float.isNaN(share) || Math.abs(a - share) > SHARE || Math.abs(v - speed) > SPEED;
        if (tick - told >= (other ? PAUSE : AGAIN)) {
            told = tick;
            share = a;
            speed = v;
            PacketDistributor.sendToPlayersTrackingChunk(craft.getLevel(), new ChunkPos(craft.getPlot().getCenterBlock()), new Told(craft.getUniqueId(), a, v));
        }
        return now;
    }
}
