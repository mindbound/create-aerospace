package io.github.mindbound.createaerospace.aeropanel;

import io.github.mindbound.createaerospace.CreateAerospace;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The aero panel's client-to-server payloads: shape edits (a stroke id and up to {@link Edit#MAX_OPS} edits) and
 * undo or redo. The client is not trusted: the server checks that the player may build, holds a wrench, reaches every
 * edited panel (Sable makes {@code canInteractWithBlock} work for panels on crafts), that the panel is loaded, still has
 * the frame the client saw and its point exists, that the player may change every panel the edit reaches, and keeps each player to a rate; then {@link AeroPanelEdits} checks and clamps the values. Edits of one
 * stroke become one undo step ({@link AeroPanelHistory}). Handlers run on the server thread (NeoForge's default).
 */
public final class AeroPanelNetwork {

    private AeroPanelNetwork() {}

    public static final String VERSION = "1";
    /** Reach beyond the player's block interaction range, in blocks: a dragged point can sit off its block. */
    public static final double REACH_SLOP = 4.0;
    /** Rate limit: a bucket of edit tokens per player, refilled each server tick. */
    public static final int BUCKET = 160;
    public static final int REFILL_PER_TICK = 4;
    private static final int COST_POINT = 1;
    private static final int COST_CLEAR_PANEL = 4;
    private static final int COST_CLEAR_GROUP = 32;
    private static final int COST_HISTORY = 4;
    /** Most panels one Clear-group edit from a client may clear (the shaping mode's groups are 64). */
    public static final int GROUP_LIMIT = 256;

    /**
     * One edit as sent: what kind, where, which point, which surface or axis, the lock, the value in blocks, and the
     * panel's frame as the client saw it ({@link #frameOf}, -1 for any): an edit aimed at a panel that has turned since
     * (a craft taken apart, a schematic printed over it) would move another point in the world, so it is rejected.
     */
    public record Op(BlockPos pos, byte kind, byte i, byte j, byte surfaceOrAxis, boolean lock, float value, byte frame) {
        public static final byte HEIGHT = 0;
        public static final byte EDGE = 1;
        public static final byte CLEAR_PANEL = 2;
        public static final byte CLEAR_GROUP = 3;
        public static final byte ANY_FRAME = -1;

        public static final StreamCodec<ByteBuf, Op> STREAM_CODEC = StreamCodec.of((buffer, op) -> {
            BlockPos.STREAM_CODEC.encode(buffer, op.pos());
            buffer.writeByte(op.kind());
            buffer.writeByte(op.i());
            buffer.writeByte(op.j());
            buffer.writeByte(op.surfaceOrAxis());
            buffer.writeBoolean(op.lock());
            buffer.writeFloat(op.value());
            buffer.writeByte(op.frame());
        }, buffer -> new Op(BlockPos.STREAM_CODEC.decode(buffer), buffer.readByte(), buffer.readByte(), buffer.readByte(),
                buffer.readByte(), buffer.readBoolean(), buffer.readFloat(), buffer.readByte()));

        public static Op height(BlockPos pos, int i, int j, AeroPanelEdits.Surface surface, boolean lock, double blocks) {
            return new Op(pos, HEIGHT, (byte) i, (byte) j, (byte) surface.ordinal(), lock, (float) blocks, ANY_FRAME);
        }

        public static Op edge(BlockPos pos, int i, int j, AeroPanelEdits.EdgeAxis axis, double blocks) {
            return new Op(pos, EDGE, (byte) i, (byte) j, (byte) axis.ordinal(), false, (float) blocks, ANY_FRAME);
        }

        public static Op clear(BlockPos pos, boolean group) {
            return new Op(pos, group ? CLEAR_GROUP : CLEAR_PANEL, (byte) 0, (byte) 0, (byte) 0, false, 0, ANY_FRAME);
        }

        /** The same edit, valid only while the panel has this block state's frame. */
        public Op forFrame(BlockState state) {
            return new Op(pos, kind, i, j, surfaceOrAxis, lock, value, frameOf(state));
        }

        /** The edit this asks for, or null if it names no valid kind, surface or axis. */
        public AeroPanelEdits.Op toEdit() {
            return switch (kind) {
                case HEIGHT -> surfaceOrAxis == 0 || surfaceOrAxis == 1
                        ? new AeroPanelEdits.SetHeight(pos, i, j, AeroPanelEdits.Surface.values()[surfaceOrAxis], lock, value) : null;
                case EDGE -> surfaceOrAxis == 0 || surfaceOrAxis == 1
                        ? new AeroPanelEdits.SetEdge(pos, i, j, AeroPanelEdits.EdgeAxis.values()[surfaceOrAxis], value) : null;
                case CLEAR_PANEL -> new AeroPanelEdits.ClearPanel(pos);
                case CLEAR_GROUP -> new AeroPanelEdits.ClearGroup(pos, GROUP_LIMIT);
                default -> null;
            };
        }

        int cost() {
            return kind == CLEAR_GROUP ? COST_CLEAR_GROUP : kind == CLEAR_PANEL ? COST_CLEAR_PANEL : COST_POINT;
        }
    }

    /** A panel's frame in one byte: FACING, roll and mirror (0 to 47). */
    public static byte frameOf(BlockState state) {
        return (byte) (state.getValue(AeroPanelBlock.FACING).ordinal() * 8 + state.getValue(AeroPanelBlock.ROLL) * 2
                + (state.getValue(AeroPanelBlock.MIRRORED) ? 1 : 0));
    }

    /** Edits of one stroke (all edits of one drag carry the same id). */
    public record Edit(int stroke, List<Op> ops) implements CustomPacketPayload {
        public static final int MAX_OPS = 64;
        public static final Type<Edit> TYPE = new Type<>(CreateAerospace.id("panel_edit"));
        public static final StreamCodec<ByteBuf, Edit> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Edit::stroke, Op.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_OPS)), Edit::ops, Edit::new);

        @Override
        public Type<Edit> type() {
            return TYPE;
        }
    }

    /** Undo (false) or redo (true) the player's last aero panel edit. */
    public record History(boolean redo) implements CustomPacketPayload {
        public static final Type<History> TYPE = new Type<>(CreateAerospace.id("panel_history"));
        public static final StreamCodec<ByteBuf, History> STREAM_CODEC = ByteBufCodecs.BOOL.map(History::new, History::redo);

        @Override
        public Type<History> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(VERSION)
                .playToServer(Edit.TYPE, Edit.STREAM_CODEC, (payload, context) -> handleEdit(player(context), payload))
                .playToServer(History.TYPE, History.STREAM_CODEC, (payload, context) -> handleHistory(player(context), payload));
    }

    private static ServerPlayer player(IPayloadContext context) {
        return (ServerPlayer) context.player();
    }

    /** What the server made of a payload: applied edits, edits dropped by the checks, or the whole payload dropped. */
    public record Handled(boolean dropped, String reason, int accepted, int rejected, AeroPanelEdits.Result result) {}

    /** Checks and applies an edit payload from a player (also called by tests with mock players). */
    public static Handled handleEdit(ServerPlayer player, Edit payload) {
        String refusal = mayEdit(player);
        if (refusal != null) {
            return new Handled(true, refusal, 0, payload.ops().size(), null);
        }
        int cost = 0;
        for (Op op : payload.ops()) {
            cost += op.cost();
        }
        if (!Limiter.take(player, cost)) {
            return new Handled(true, "rate limit", 0, payload.ops().size(), null);
        }
        ServerLevel level = player.serverLevel();
        List<AeroPanelEdits.Op> edits = new ArrayList<>();
        int rejected = 0;
        for (Op op : payload.ops()) {
            AeroPanelEdits.Op edit = op.toEdit();
            BlockState state = edit == null || !level.isLoaded(op.pos()) ? null : level.getBlockState(op.pos());
            if (state == null || !AeroPanelSharing.isPanel(state) || (op.frame() != Op.ANY_FRAME && op.frame() != frameOf(state))
                    || !player.canInteractWithBlock(op.pos(), REACH_SLOP)) {
                rejected++;
            } else {
                edits.add(edit);
            }
        }
        // every panel an edit changes (the panels sharing a point, a group) must be one the player may change
        AeroPanelEdits.Result result = AeroPanelEdits.apply(level, edits, pos -> level.mayInteract(player, pos));
        AeroPanelHistory.of(player.getUUID()).record(level.dimension(), payload.stroke(), result.changes());
        return new Handled(false, null, edits.size(), rejected + result.refused().size(), result);
    }

    /** Undo or redo for a player, with the outcome on their action bar. */
    public static Handled handleHistory(ServerPlayer player, History payload) {
        String refusal = mayEdit(player);
        if (refusal != null) {
            return new Handled(true, refusal, 0, 1, null);
        }
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        // undo costs by the work it does: a quarter token a panel; a big step runs once, then the bucket refills
        int cost = Math.max(COST_HISTORY, history.nextSize(payload.redo()) / 4);
        if (!Limiter.takeOverdrawing(player, cost)) {
            return new Handled(true, "rate limit", 0, 1, null);
        }
        ServerLevel level = player.serverLevel();
        AeroPanelHistory.Outcome outcome = payload.redo()
                ? history.redo(player.server, level.dimension(), pos -> level.mayInteract(player, pos))
                : history.undo(player.server, level.dimension(), pos -> level.mayInteract(player, pos));
        player.displayClientMessage(Component.literal(outcome.describe(payload.redo())), true);
        return new Handled(false, null, outcome.restored(), outcome.skipped(), null);
    }

    /**
     * Charges work on panels done for the player by other means (the wing diagram's Apply, undo and redo) to the
     * shaping bucket, a quarter token a panel as undo costs; false, charging nothing, if the bucket is empty.
     */
    public static boolean chargeWork(ServerPlayer player, int panels) {
        return Limiter.takeOverdrawing(player, Math.max(COST_HISTORY, panels / 4));
    }

    /** Charges a pull at an airframe's hoop; one comes every tick, so it must cost less than a tick refills. */
    public static boolean chargePull(ServerPlayer player, int frames) {
        return Limiter.takeOverdrawing(player, 1 + frames / 32);
    }

    /** Null if the player may shape panels now, otherwise why not. */
    public static String mayEdit(ServerPlayer player) {
        if (player.isSpectator() || !player.mayBuild()) {
            return "the player can't build";
        }
        if (!player.isHolding(stack -> stack.is(Tags.Items.TOOLS_WRENCH))) {
            return "no wrench in hand";
        }
        return null;
    }

    /** Each player's token bucket, refilled by server ticks. */
    static final class Limiter {
        private static final Map<UUID, long[]> BUCKETS = new ConcurrentHashMap<>(); // {tokens, last tick}

        static boolean take(ServerPlayer player, int cost) {
            long now = player.server.getTickCount();
            long[] bucket = BUCKETS.computeIfAbsent(player.getUUID(), id -> new long[] {BUCKET, now});
            synchronized (bucket) {
                bucket[0] = Math.min(BUCKET, bucket[0] + (now - bucket[1]) * REFILL_PER_TICK);
                bucket[1] = now;
                if (bucket[0] < cost) {
                    return false;
                }
                bucket[0] -= cost;
                return true;
            }
        }

        /** Takes {@code cost} if the bucket isn't empty, even past zero (then it refills from below zero). */
        static boolean takeOverdrawing(ServerPlayer player, int cost) {
            long now = player.server.getTickCount();
            long[] bucket = BUCKETS.computeIfAbsent(player.getUUID(), id -> new long[] {BUCKET, now});
            synchronized (bucket) {
                bucket[0] = Math.min(BUCKET, bucket[0] + (now - bucket[1]) * REFILL_PER_TICK);
                bucket[1] = now;
                if (bucket[0] <= 0) {
                    return false;
                }
                bucket[0] -= cost;
                return true;
            }
        }

        static void forget(UUID player) {
            BUCKETS.remove(player);
        }

        static void forgetAll() {
            BUCKETS.clear();
        }
    }

    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        AeroPanelHistory.forget(event.getEntity().getUUID());
        Limiter.forget(event.getEntity().getUUID());
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        AeroPanelHistory.forgetAll();
        Limiter.forgetAll();
    }
}
