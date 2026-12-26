package io.github.mindbound.createaerospace.diagram;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.github.mindbound.createaerospace.diagram.client.WingDiagramClient;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    private static final String VERSION = "8";
    /**
     * At most one Apply per player in this many ticks (it lays the design out before it knows the work); the work
     * itself, and undo, are charged to the shaping bucket ({@link AeroPanelNetwork#chargeWork}).
     */
    static final int APPLY_TICKS = 10;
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
    public record CraftInfo(int entity, Optional<UUID> craft, double mass, double comX, double comY, double comZ, BodyDrag body)
            implements CustomPacketPayload {
        public static final Type<CraftInfo> TYPE = new Type<>(CreateAerospace.id("diagram_craft"));
        public static final StreamCodec<ByteBuf, CraftInfo> STREAM_CODEC = StreamCodec.of((to, i) -> {
            ByteBufCodecs.VAR_INT.encode(to, i.entity);
            ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).encode(to, i.craft);
            for (double d : new double[] {i.mass, i.comX, i.comY, i.comZ, i.body.area(), i.body.at().getX(), i.body.at().getY(), i.body.at().getZ()}) {
                to.writeDouble(d);
            }
        }, in -> new CraftInfo(ByteBufCodecs.VAR_INT.decode(in), ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC).decode(in), in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(),
                new BodyDrag(in.readDouble(), new Vector3D(in.readDouble(), in.readDouble(), in.readDouble()))));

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

    /**
     * The sheet's design (a {@link WingDesign} compound), to keep, and with {@code apply} to lay onto the wing's
     * panels; {@code turns} is the craft's flight turns the screen previewed with, {@code surface} the surface it was
     * made for (as the sheet held it then).
     */
    public record Design(int entity, CompoundTag design, boolean apply, int turns, Optional<BlockPos> surface) implements CustomPacketPayload {
        public static final Type<Design> TYPE = new Type<>(CreateAerospace.id("diagram_design"));
        public static final StreamCodec<ByteBuf, Design> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Design::entity, ByteBufCodecs.COMPOUND_TAG, Design::design,
                ByteBufCodecs.BOOL, Design::apply, ByteBufCodecs.VAR_INT, Design::turns,
                ByteBufCodecs.optional(BlockPos.STREAM_CODEC), Design::surface, Design::new);

        @Override
        public Type<Design> type() {
            return TYPE;
        }
    }

    /** Undo ({@code redo} false) or redo the player's last panel change, from the diagram. */
    public record Undo(int entity, boolean redo) implements CustomPacketPayload {
        public static final Type<Undo> TYPE = new Type<>(CreateAerospace.id("diagram_undo"));
        public static final StreamCodec<ByteBuf, Undo> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Undo::entity, ByteBufCodecs.BOOL, Undo::redo, Undo::new);

        @Override
        public Type<Undo> type() {
            return TYPE;
        }
    }

    /**
     * Clear the heights shaped by hand on the surface diagram {@code entity} shows ({@code surface}, as the sheet held
     * it), for the craft's flight {@code turns}.
     */
    public record ClearHeights(int entity, int turns, Optional<BlockPos> surface) implements CustomPacketPayload {
        public static final Type<ClearHeights> TYPE = new Type<>(CreateAerospace.id("diagram_clear_heights"));
        public static final StreamCodec<ByteBuf, ClearHeights> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ClearHeights::entity, ByteBufCodecs.VAR_INT, ClearHeights::turns,
                ByteBufCodecs.optional(BlockPos.STREAM_CODEC), ClearHeights::surface, ClearHeights::new);

        @Override
        public Type<ClearHeights> type() {
            return TYPE;
        }
    }

    /**
     * Make each of these boxes of panels (one, or a wing's two halves; places from the block the sheet hangs on) a flap that turns so
     * far, or without angles leave no flap in them, for the craft's flight {@code turns} and the {@code surface} shown. All of one
     * {@code stroke} is one step to undo.
     */
    public record Hinges(int entity, int turns, Optional<BlockPos> surface, List<WingHinges.Box> boxes, Optional<WingHinges.Angles> angles, int stroke)
            implements CustomPacketPayload {
        public static final Type<Hinges> TYPE = new Type<>(CreateAerospace.id("diagram_hinges"));
        private static final StreamCodec<ByteBuf, WingHinges.Box> BOX = StreamCodec.composite(
                BlockPos.STREAM_CODEC, WingHinges.Box::from, BlockPos.STREAM_CODEC, WingHinges.Box::to, WingHinges.Box::of);
        private static final StreamCodec<ByteBuf, WingHinges.Angles> ANGLES = StreamCodec.composite(ByteBufCodecs.VAR_INT, WingHinges.Angles::neutral,
                ByteBufCodecs.VAR_INT, WingHinges.Angles::down, ByteBufCodecs.VAR_INT, WingHinges.Angles::up, WingHinges.Angles::new);
        public static final StreamCodec<ByteBuf, Hinges> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Hinges::entity, ByteBufCodecs.VAR_INT, Hinges::turns, ByteBufCodecs.optional(BlockPos.STREAM_CODEC), Hinges::surface,
                BOX.apply(ByteBufCodecs.list(2)), Hinges::boxes, ByteBufCodecs.optional(ANGLES), Hinges::angles, ByteBufCodecs.VAR_INT, Hinges::stroke, Hinges::new);

        @Override
        public Type<Hinges> type() {
            return TYPE;
        }
    }

    /** Show another surface on diagram {@code entity}: a panel of it, relative to the block the sheet hangs on (empty: the default). */
    public record Surface(int entity, Optional<BlockPos> surface) implements CustomPacketPayload {
        public static final Type<Surface> TYPE = new Type<>(CreateAerospace.id("diagram_surface"));
        public static final StreamCodec<ByteBuf, Surface> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Surface::entity, ByteBufCodecs.optional(BlockPos.STREAM_CODEC), Surface::surface, Surface::new);

        @Override
        public Type<Surface> type() {
            return TYPE;
        }
    }

    /** What an Apply or an undo did, for the screen of diagram {@code entity}. */
    public record Outcome(int entity, boolean done, String message) implements CustomPacketPayload {
        public static final Type<Outcome> TYPE = new Type<>(CreateAerospace.id("diagram_outcome"));
        public static final StreamCodec<ByteBuf, Outcome> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Outcome::entity, ByteBufCodecs.BOOL, Outcome::done,
                ByteBufCodecs.stringUtf8(256), Outcome::message, Outcome::new);

        @Override
        public Type<Outcome> type() {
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
                .playToServer(Design.TYPE, Design.STREAM_CODEC, (payload, context) -> reply(context, handleDesign((ServerPlayer) context.player(), payload)))
                .playToServer(Undo.TYPE, Undo.STREAM_CODEC, (payload, context) -> reply(context, handleUndo((ServerPlayer) context.player(), payload)))
                .playToServer(Surface.TYPE, Surface.STREAM_CODEC, (payload, context) -> reply(context, handleSurface((ServerPlayer) context.player(), payload)))
                .playToServer(ClearHeights.TYPE, ClearHeights.STREAM_CODEC, (payload, context) -> reply(context, handleClearHeights((ServerPlayer) context.player(), payload)))
                .playToServer(Hinges.TYPE, Hinges.STREAM_CODEC, (payload, context) -> reply(context, handleHinges((ServerPlayer) context.player(), payload)))
                .playToClient(Outcome.TYPE, Outcome.STREAM_CODEC, (payload, context) -> WingDiagramClient.onOutcome(payload))
                // a lambda, so a dedicated server never loads the client class
                .playToClient(CraftInfo.TYPE, CraftInfo.STREAM_CODEC, (payload, context) -> WingDiagramClient.onCraftInfo(payload));
    }

    private static final Map<UUID, Long> LAST_REQUEST = new ConcurrentHashMap<>(), LAST_APPLY = new ConcurrentHashMap<>(),
            LAST_SURFACE = new ConcurrentHashMap<>(), LAST_CLEAR = new ConcurrentHashMap<>();

    private static void reply(IPayloadContext context, @Nullable Outcome outcome) {
        if (outcome != null) {
            PacketDistributor.sendToPlayer((ServerPlayer) context.player(), outcome);
        }
    }

    // True (and the time noted) if the player's last such request is at least `ticks` old.
    private static boolean take(Map<UUID, Long> last, ServerPlayer player, int ticks) {
        long now = player.serverLevel().getGameTime();
        Long was = last.get(player.getUUID());
        if (was != null && now - was < ticks && now >= was) {
            return false;
        }
        last.put(player.getUUID(), now);
        return true;
    }

    /**
     * Keeps a sheet's design and, asked to, lays it onto the wing (also called by tests). The design is kept even when
     * the Apply is then refused, so the screen never loses it; an empty one saved (not applied) leaves the sheet with
     * none. The reply says what an Apply did; null for a save.
     */
    public static @Nullable Outcome handleDesign(ServerPlayer player, Design payload) {
        String refusal = mayChange(player, payload.entity());
        if (refusal == null && payload.design().isEmpty() && !payload.apply()) {
            // an empty save: no design for the surface shown (a screen undone back to the wing as built)
            WingDiagramEntity diagram = diagramInReach(player, payload.entity());
            if (Objects.equals(payload.surface().orElse(null), diagram.surface())) {
                diagram.setDesign(null);
            }
            return null;
        }
        WingDesign design = refusal == null ? WingDesign.read(payload.design()) : null;
        if (refusal == null && design == null) {
            refusal = "that isn't a wing design";
        }
        if (refusal != null) {
            return payload.apply() ? new Outcome(payload.entity(), false, refusal) : null;
        }
        WingDiagramEntity diagram = diagramInReach(player, payload.entity());
        ServerLevel level = player.serverLevel();
        BlockPos made = payload.surface().orElse(null);
        if (!Objects.equals(made, diagram.surface())) {
            // made for the surface shown before another player switched it: kept for that one, never applied
            Surfaces here = surfaces(level, diagram);
            if (here == null || !here.same(made, diagram.surface())) {
                if (here != null) {
                    diagram.keepDesign(made, design, here::same);
                }
                return payload.apply() ? new Outcome(payload.entity(), false, "the surface shown changed meanwhile") : null;
            }
        }
        diagram.setDesign(design);
        if (!payload.apply()) {
            return null;
        }
        if (!take(LAST_APPLY, player, APPLY_TICKS)) {
            return new Outcome(payload.entity(), false, "too soon after the last one");
        }
        int turns = WingDiagramEntity.craftTurns(level, diagram.getPos());
        if (turns != payload.turns()) {
            return new Outcome(payload.entity(), false, "the flight direction changed meanwhile");
        }
        BlockPos support = diagram.getPos().relative(diagram.getDirection().getOpposite());
        WingPanels.Snapshot snapshot = WingPanels.gather(level, support);
        Direction base = WingAssembly.defaultWake(snapshot.panels());
        if (base == null) {
            return new Outcome(payload.entity(), false, "there is no wing here");
        }
        WingAssembly.Layout layout = WingAssembly.layout(snapshot.panels(), WingAssembly.turned(base, turns)).showing(snapshot, diagram.surface());
        if (layout.reference() < 0) {
            return new Outcome(payload.entity(), false, "the surface this sheet shows is gone: pick one");
        }
        WingDesignSampler.Result result = WingDesignSampler.sample(snapshot, layout, design);
        if (result.refusal() != null) {
            return new Outcome(payload.entity(), false, result.refusal());
        }
        if (result.designs().isEmpty()) {
            return result.heightsKept() > 0
                    ? new Outcome(payload.entity(), false, "the section can't be laid on " + result.heightsKept() + " panels")
                    : new Outcome(payload.entity(), true, "the wing already has this design");
        }
        if (!AeroPanelNetwork.chargeWork(player, result.designs().size())) {
            return new Outcome(payload.entity(), false, "too soon after the last one");
        }
        Map<BlockPos, AeroPanelLayer> designs = new LinkedHashMap<>();
        result.designs().forEach((p, layer) -> designs.put(snapshot.panels().get(p).rel().offset(snapshot.origin()), layer));
        AeroPanelEdits.Result edits = AeroPanelEdits.apply(level, List.of(new AeroPanelEdits.SetDesigns(diagram.getPos(), designs)),
                pos -> level.mayInteract(player, pos));
        if (!edits.refused().isEmpty()) {
            return new Outcome(payload.entity(), false, edits.refused().getFirst());
        }
        AeroPanelHistory.of(player.getUUID()).record(level.dimension(), AeroPanelHistory.NO_STROKE, edits.changes());
        int held = result.count(WingDesignSampler.Mark.HELD) + result.count(WingDesignSampler.Mark.PINNED);
        return new Outcome(payload.entity(), true, "applied to " + edits.changes().size() + " panels"
                + (held > 0 ? ", " + held + " held short" : "")
                + (result.heightsKept() > 0 ? ", section not laid on " + result.heightsKept() : ""));
    }

    /**
     * Clears the heights shaped by hand (the wrench's; the edges stay) on the surface the sheet shows, as one step undo
     * takes back (also called by tests), so a section laid on it isn't shaped twice.
     */
    public static Outcome handleClearHeights(ServerPlayer player, ClearHeights payload) {
        String refusal = mayChange(player, payload.entity());
        if (refusal != null) {
            return new Outcome(payload.entity(), false, refusal);
        }
        WingDiagramEntity diagram = diagramInReach(player, payload.entity());
        if (!take(LAST_CLEAR, player, APPLY_TICKS)) {
            return new Outcome(payload.entity(), false, "too soon after the last one");
        }
        ServerLevel level = player.serverLevel();
        if (WingDiagramEntity.craftTurns(level, diagram.getPos()) != payload.turns()) {
            return new Outcome(payload.entity(), false, "the flight direction changed meanwhile");
        }
        Surfaces here = surfaces(level, diagram);
        if (here == null) {
            return new Outcome(payload.entity(), false, "there is no wing here");
        }
        // made for the surface shown before another player switched it: never cleared on this one
        if (!here.same(payload.surface().orElse(null), diagram.surface())) {
            return new Outcome(payload.entity(), false, "the surface shown changed meanwhile");
        }
        WingAssembly.Layout shown = here.layout().showing(here.snapshot(), diagram.surface());
        if (shown.reference() < 0) {
            return new Outcome(payload.entity(), false, "the surface this sheet shows is gone: pick one");
        }
        String cut = WingDesignSampler.reachRefusal(here.snapshot(), shown);
        if (cut != null) {
            return new Outcome(payload.entity(), false, cut);
        }
        List<BlockPos> panels = new java.util.ArrayList<>();
        for (int i = 0; i < here.snapshot().panels().size(); i++) {
            WingPanels.Panel p = here.snapshot().panels().get(i);
            if (shown.wing()[i] == shown.reference() && p.data().offset().hasHeights()) {
                panels.add(p.rel().offset(here.snapshot().origin()));
            }
        }
        if (panels.isEmpty()) {
            return new Outcome(payload.entity(), true, "no heights here were shaped by hand");
        }
        if (!AeroPanelNetwork.chargeWork(player, panels.size())) {
            return new Outcome(payload.entity(), false, "too soon after the last one");
        }
        AeroPanelEdits.Result edits = AeroPanelEdits.apply(level, List.of(new AeroPanelEdits.ClearHeights(diagram.getPos(), panels)),
                pos -> level.mayInteract(player, pos));
        if (!edits.refused().isEmpty()) {
            return new Outcome(payload.entity(), false, edits.refused().getFirst());
        }
        AeroPanelHistory.of(player.getUUID()).record(level.dimension(), AeroPanelHistory.NO_STROKE, edits.changes());
        return new Outcome(payload.entity(), true, "cleared the hand-shaped heights of " + edits.changes().size() + " panels");
    }

    /** Makes flaps of a surface's panels, or takes them away (also called by tests), as a step undo takes back. */
    public static Outcome handleHinges(ServerPlayer player, Hinges payload) {
        String refusal = mayChange(player, payload.entity());
        if (refusal != null) {
            return new Outcome(payload.entity(), false, refusal);
        }
        WingHinges.Angles angles = payload.angles().orElse(null);
        if (payload.boxes().isEmpty() || payload.boxes().stream().anyMatch(WingHinges.Box::isTooLarge) || angles != null && !angles.isValid()) {
            return new Outcome(payload.entity(), false, "that can't be a flap");
        }
        if (!AeroPanelNetwork.chargeWork(player, 0)) {
            return new Outcome(payload.entity(), false, "too soon after the last one");
        }
        WingDiagramEntity diagram = diagramInReach(player, payload.entity());
        ServerLevel level = player.serverLevel();
        if (WingDiagramEntity.craftTurns(level, diagram.getPos()) != payload.turns()) {
            return new Outcome(payload.entity(), false, "the flight direction changed meanwhile");
        }
        Surfaces here = surfaces(level, diagram);
        if (here == null) {
            return new Outcome(payload.entity(), false, "there is no wing here");
        }
        if (!here.same(payload.surface().orElse(null), diagram.surface())) {
            return new Outcome(payload.entity(), false, "the surface shown changed meanwhile");
        }
        refusal = WingDesignSampler.reachRefusal(here.snapshot(), here.layout().showing(here.snapshot(), diagram.surface()));
        if (refusal != null) { // half a wing's panels can't tell what lies ahead of a flap or behind it
            return new Outcome(payload.entity(), false, refusal);
        }
        WingHinges.Plan plan = WingHinges.plan(here.snapshot().panels(), here.layout().wake(), payload.boxes(), angles);
        if (plan.refusal() != null) {
            return new Outcome(payload.entity(), false, plan.refusal());
        }
        AeroPanelEdits.Result edits = WingHinges.set(level, here.snapshot(), diagram.getPos(), plan, pos -> level.mayInteract(player, pos));
        if (!edits.refused().isEmpty()) {
            return new Outcome(payload.entity(), false, edits.refused().getFirst());
        }
        AeroPanelHistory.of(player.getUUID()).record(level.dimension(), payload.stroke(), edits.changes());
        return new Outcome(payload.entity(), true, "");
    }

    /**
     * Shows another surface on the sheet (also called by tests): a wing's or fin's panel among those the sheet sees, or
     * none for the default. The design shown so far stays with its surface. Null when done, else why not.
     */
    public static @Nullable Outcome handleSurface(ServerPlayer player, Surface payload) {
        String refusal = mayChange(player, payload.entity());
        if (refusal != null) {
            return new Outcome(payload.entity(), false, refusal);
        }
        WingDiagramEntity diagram = diagramInReach(player, payload.entity());
        BlockPos wanted = payload.surface().orElse(null);
        if (Objects.equals(wanted, diagram.surface())) {
            return null;
        }
        if (!take(LAST_SURFACE, player, REQUEST_TICKS)) {
            return new Outcome(payload.entity(), false, "too soon after the last one");
        }
        Surfaces here = surfaces(player.serverLevel(), diagram);
        if (here == null) {
            return new Outcome(payload.entity(), false, "there is no wing here");
        }
        if (wanted != null) {
            int found = -1;
            for (int i = 0; i < here.snapshot().panels().size(); i++) {
                found = here.snapshot().panels().get(i).rel().equals(wanted) ? i : found;
            }
            if (found < 0 || here.layout().wing()[found] < 0) {
                return new Outcome(payload.entity(), false, "that isn't a panel of a wing here");
            }
        }
        // a tailplane's sheet names it (see WingDiagramEntity.showSupport)
        diagram.selectSurface(wanted == null && !here.same(null, WingAssembly.MAIN) ? BlockPos.ZERO : wanted, here::same);
        return null;
    }

    /** The panels a sheet sees and their layout for the craft's flight: what its surface offsets are read against. */
    record Surfaces(WingPanels.Snapshot snapshot, WingAssembly.Layout layout) {
        boolean same(@Nullable BlockPos a, @Nullable BlockPos b) {
            return WingAssembly.sameSurface(layout, snapshot, a, b);
        }

        /** The panels of the surface at an offset, nearest first (none: it is gone). */
        List<BlockPos> panels(@Nullable BlockPos surface) {
            WingAssembly.Layout shown = layout.showing(snapshot, surface);
            return java.util.stream.IntStream.range(0, shown.wing().length).filter(i -> shown.reference() >= 0 && shown.wing()[i] == shown.reference())
                    .mapToObj(i -> snapshot.panels().get(i).rel()).toList();
        }
    }

    static @Nullable Surfaces surfaces(Level level, WingDiagramEntity diagram) {
        return surfaces(level, diagram.getPos().relative(diagram.getDirection().getOpposite()), diagram.getPos());
    }

    /** The same as seen from the block {@code support}, for the flight of the craft with the sheet at {@code sheet}. */
    static @Nullable Surfaces surfaces(Level level, BlockPos support, BlockPos sheet) {
        WingPanels.Snapshot snapshot = WingPanels.gather(level, support);
        Direction base = WingAssembly.defaultWake(snapshot.panels());
        if (base == null) {
            return null;
        }
        return new Surfaces(snapshot, WingAssembly.layout(snapshot.panels(),
                WingAssembly.turned(base, WingDiagramEntity.craftTurns(level, sheet))));
    }

    /** Undoes or redoes the player's last panel change from the diagram (also called by tests). */
    public static Outcome handleUndo(ServerPlayer player, Undo payload) {
        String refusal = mayChange(player, payload.entity());
        if (refusal != null) {
            return new Outcome(payload.entity(), false, refusal);
        }
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        if (!AeroPanelNetwork.chargeWork(player, history.nextSize(payload.redo()))) {
            return new Outcome(payload.entity(), false, "too soon after the last one");
        }
        ServerLevel level = player.serverLevel();
        AeroPanelHistory.Outcome outcome = payload.redo()
                ? history.redo(player.server, level.dimension(), pos -> level.mayInteract(player, pos))
                : history.undo(player.server, level.dimension(), pos -> level.mayInteract(player, pos));
        return new Outcome(payload.entity(), outcome.hadStep(), outcome.describe(payload.redo()));
    }

    // Null if the player may change things through this diagram, otherwise why not.
    private static @Nullable String mayChange(ServerPlayer player, int entity) {
        if (player.isSpectator() || !player.mayBuild()) {
            return "the player can't build";
        }
        WingDiagramEntity diagram = diagramInReach(player, entity);
        if (diagram == null) {
            return "no wing diagram in reach";
        }
        if (!player.serverLevel().mayInteract(player, diagram.getPos())) {
            return "the player may not change things here";
        }
        if (diagram.hasKeptData()) {
            return "the diagram was made by a newer Aerospace";
        }
        return null;
    }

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
            return new CraftInfo(diagram.getId(), Optional.empty(), Double.NaN, Double.NaN, Double.NaN, Double.NaN, BodyDrag.NONE);
        }
        WingFlaps.Whole whole = WingFlaps.whole(server);
        BodyDrag body = WingForces.dragOf(server);
        return whole == null ? new CraftInfo(diagram.getId(), Optional.of(server.getUniqueId()), 0, Double.NaN, Double.NaN, Double.NaN, BodyDrag.NONE)
                : new CraftInfo(diagram.getId(), Optional.of(server.getUniqueId()), whole.mass(), whole.centre().x(), whole.centre().y(), whole.centre().z(),
                        new BodyDrag(body.area(), body.at().add(WingAssembly.vector(server.getPlot().getCenterBlock()))));
    }

    /** Null if the settings were applied, otherwise why not (also called by tests). */
    public static String handleSettings(ServerPlayer player, Settings payload) {
        String refusal = mayChange(player, payload.entity());
        if (refusal != null) {
            return refusal;
        }
        if (payload.turns() < 0 || payload.turns() > 3) {
            return "turns out of range";
        }
        WingDiagramEntity diagram = diagramInReach(player, payload.entity());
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
        LAST_APPLY.remove(event.getEntity().getUUID());
        LAST_CLEAR.remove(event.getEntity().getUUID());
        LAST_SURFACE.remove(event.getEntity().getUUID());
    }
}
