package io.github.mindbound.createaerospace.diagram;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.diagram.client.WingDiagramClient;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.joml.Vector3dc;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The wing diagram's payloads. The screen works out the figures itself from the panels it already has; from the
 * server it needs only the craft's mass and centre of mass (Sable keeps those on the server), and it sends the
 * craft's flight direction back. Every request is checked: a wing diagram, in reach, and for changes a player who may
 * build there.
 */
public final class WingDiagramNetwork {

    private WingDiagramNetwork() {}

    private static final String VERSION = "1";
    /** Reach beyond the player's own, as for panel edits. */
    public static final double REACH_SLOP = 4.0;
    /** At most one craft request per player in this many ticks. */
    static final int REQUEST_TICKS = 5;

    /** The screen asks for the craft under diagram {@code entity}. */
    public record CraftRequest(int entity) implements CustomPacketPayload {
        public static final Type<CraftRequest> TYPE = new Type<>(CreateAerospace.id("diagram_craft_request"));
        public static final StreamCodec<ByteBuf, CraftRequest> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(CraftRequest::new, CraftRequest::entity);

        @Override
        public Type<CraftRequest> type() {
            return TYPE;
        }
    }

    /**
     * The craft under diagram {@code entity}: its id (empty on the ground), its mass (NaN on the ground) and centre of
     * mass in plot coordinates (NaN when Sable has none yet).
     */
    public record CraftInfo(int entity, Optional<UUID> craft, double mass, double comX, double comY, double comZ)
            implements CustomPacketPayload {
        public static final Type<CraftInfo> TYPE = new Type<>(CreateAerospace.id("diagram_craft"));
        public static final StreamCodec<ByteBuf, CraftInfo> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, CraftInfo::entity, ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), CraftInfo::craft,
                ByteBufCodecs.DOUBLE, CraftInfo::mass, ByteBufCodecs.DOUBLE, CraftInfo::comX,
                ByteBufCodecs.DOUBLE, CraftInfo::comY, ByteBufCodecs.DOUBLE, CraftInfo::comZ, CraftInfo::new);

        public boolean onCraft() {
            return Double.isFinite(mass);
        }

        public boolean hasCentreOfMass() {
            return Double.isFinite(comX) && Double.isFinite(comY) && Double.isFinite(comZ);
        }

        @Override
        public Type<CraftInfo> type() {
            return TYPE;
        }
    }

    /** The craft's flight direction, as quarter turns from the panels' own (0 to 3). */
    public record Settings(int entity, int turns) implements CustomPacketPayload {
        public static final Type<Settings> TYPE = new Type<>(CreateAerospace.id("diagram_settings"));
        public static final StreamCodec<ByteBuf, Settings> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Settings::entity, ByteBufCodecs.VAR_INT, Settings::turns, Settings::new);

        @Override
        public Type<Settings> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(VERSION)
                .playToServer(CraftRequest.TYPE, CraftRequest.STREAM_CODEC, (payload, context) -> {
                    CraftInfo reply = handleCraftRequest((ServerPlayer) context.player(), payload);
                    if (reply != null) {
                        PacketDistributor.sendToPlayer((ServerPlayer) context.player(), reply);
                    }
                })
                .playToServer(Settings.TYPE, Settings.STREAM_CODEC, (payload, context) -> handleSettings((ServerPlayer) context.player(), payload))
                // a lambda, so a dedicated server never loads the client class
                .playToClient(CraftInfo.TYPE, CraftInfo.STREAM_CODEC, (payload, context) -> WingDiagramClient.onCraftInfo(payload));
    }

    private static final Map<UUID, Long> LAST_REQUEST = new ConcurrentHashMap<>();

    /** The reply to a craft request, or null if it is refused (also called by tests). */
    public static CraftInfo handleCraftRequest(ServerPlayer player, CraftRequest payload) {
        WingDiagramEntity diagram = diagramInReach(player, payload.entity());
        if (diagram == null) {
            return null;
        }
        long now = player.serverLevel().getGameTime();
        Long last = LAST_REQUEST.get(player.getUUID());
        if (last != null && now - last < REQUEST_TICKS && now >= last) {
            return null;
        }
        LAST_REQUEST.put(player.getUUID(), now);
        SubLevel craft = Sable.HELPER.getContaining(diagram);
        if (!(craft instanceof ServerSubLevel server)) {
            return new CraftInfo(diagram.getId(), Optional.empty(), Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }
        MassData mass = server.getMassTracker();
        Vector3dc com = mass.getCenterOfMass();
        return new CraftInfo(diagram.getId(), Optional.of(server.getUniqueId()), mass.getMass(), com == null ? Double.NaN : com.x(),
                com == null ? Double.NaN : com.y(), com == null ? Double.NaN : com.z());
    }

    /** Null if the settings were applied, otherwise why not (also called by tests). */
    public static String handleSettings(ServerPlayer player, Settings payload) {
        if (player.isSpectator() || !player.mayBuild()) {
            return "the player can't build";
        }
        if (payload.turns() < 0 || payload.turns() > 3) {
            return "turns out of range";
        }
        WingDiagramEntity diagram = diagramInReach(player, payload.entity());
        if (diagram == null) {
            return "no wing diagram in reach";
        }
        if (!player.serverLevel().mayInteract(player, diagram.getPos())) {
            return "the player may not change things here";
        }
        if (diagram.hasKeptData()) {
            return "the diagram was made by a newer Aerospace";
        }
        // one flight direction per craft: every diagram on it takes it (a newer Aerospace's diagram too: its turns are
        // written back as they are now), or none if the player may not change one of them
        List<WingDiagramEntity> peers = diagram.peers();
        for (WingDiagramEntity peer : peers) {
            if (!player.serverLevel().mayInteract(player, peer.getPos())) {
                return "another diagram on this craft is protected";
            }
        }
        for (WingDiagramEntity peer : peers) {
            peer.setTurns(payload.turns());
        }
        diagram.setTurns(payload.turns());
        return null;
    }

    private static WingDiagramEntity diagramInReach(ServerPlayer player, int id) {
        Entity entity = player.serverLevel().getEntity(id);
        if (entity instanceof WingDiagramEntity diagram && !diagram.isRemoved()
                && player.canInteractWithEntity(diagram, REACH_SLOP)) {
            return diagram;
        }
        return null;
    }

    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_REQUEST.remove(event.getEntity().getUUID());
    }
}
