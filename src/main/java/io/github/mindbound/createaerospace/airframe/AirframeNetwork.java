package io.github.mindbound.createaerospace.airframe;

import com.simibubi.create.AllBlocks;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** What a player does to a body with the Rigging Tool, sent to the server, which believes none of it: see {@link AeroPanelNetwork}, whose checks these are. */
public final class AirframeNetwork {

    private AirframeNetwork() {}

    /** Reach beyond the player's own, in blocks: a hoop goes up to 8.5 blocks away from its frame. */
    public static final double REACH = 9;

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

    /** Makes hoops as round as they go, with their ends. @param frames the one that was clicked, then others of its body */
    public record Round(List<BlockPos> frames) implements CustomPacketPayload {
        public static final Type<Round> TYPE = new Type<>(CreateAerospace.id("airframe_round"));
        public static final StreamCodec<ByteBuf, Round> STREAM_CODEC = BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(AirframeRow.MOST)).map(Round::new, Round::frames);

        @Override
        public Type<Round> type() {
            return TYPE;
        }
    }

    /** Makes a hoop as large as what stands in it asks for, see {@link AirframeBlockEntity#fitted}. */
    public record Fit(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Fit> TYPE = new Type<>(CreateAerospace.id("airframe_fit"));
        public static final StreamCodec<ByteBuf, Fit> STREAM_CODEC = BlockPos.STREAM_CODEC.map(Fit::new, Fit::pos);

        @Override
        public Type<Fit> type() {
            return TYPE;
        }
    }

    /**
     * A click on a panel of a skin, see {@link #painted}.
     *
     * @param pos the frame whose half of it was hit, {@code turn} as in {@link Pull}, {@code one} which of its sides, {@code place} the panel shown there
     * @param all   every bay, or every panel of the same material
     * @param opens opens or closes it; else it is made of what the hand without the tool holds
     */
    public record Paint(BlockPos pos, byte turn, boolean one, byte place, boolean all, boolean opens) implements CustomPacketPayload {
        public static final Type<Paint> TYPE = new Type<>(CreateAerospace.id("airframe_paint"));
        public static final StreamCodec<ByteBuf, Paint> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Paint::pos, ByteBufCodecs.BYTE, Paint::turn, ByteBufCodecs.BOOL, Paint::one,
                ByteBufCodecs.BYTE, Paint::place, ByteBufCodecs.BOOL, Paint::all, ByteBufCodecs.BOOL, Paint::opens, Paint::new);

        @Override
        public Type<Paint> type() {
            return TYPE;
        }
    }

    /**
     * Changes a body's whole skin.
     *
     * @param pos  one of its frames
     * @param look how the cells of a solid skin are drawn; else whether it is solid
     */
    public record Switch(BlockPos pos, boolean look) implements CustomPacketPayload {
        public static final Type<Switch> TYPE = new Type<>(CreateAerospace.id("airframe_switch"));
        public static final StreamCodec<ByteBuf, Switch> STREAM_CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Switch::pos, ByteBufCodecs.BOOL, Switch::look, Switch::new);

        @Override
        public Type<Switch> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(AeroPanelNetwork.VERSION);
        registrar.playToServer(Pull.TYPE, Pull.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
        registrar.playToServer(Round.TYPE, Round.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
        registrar.playToServer(Fit.TYPE, Fit.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
        registrar.playToServer(Paint.TYPE, Paint.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
        registrar.playToServer(Switch.TYPE, Switch.STREAM_CODEC, (payload, context) -> handle((ServerPlayer) context.player(), payload));
    }

    /** The block in a player's hand, the one without the tool, if a panel can be made of it: those Create's copycats take. */
    public static @Nullable Block material(Player player) {
        BlockState accepted = AllBlocks.COPYCAT_STEP.get().getAcceptedBlockState(player.level(), player.blockPosition(), RiggingTool.other(player), null);
        return accepted == null ? null : accepted.getBlock();
    }

    /** Whether the hand without the tool holds something a panel can be made of: a block, or a cover for canvas. */
    public static boolean paints(Player player) {
        return RiggingTool.other(player).is(AerospaceRegistry.AIRFRAME_COVER) || material(player) != null;
    }

    /** How many frames it changed; -1: refused. */
    public static int handle(ServerPlayer player, Paint paint) {
        ServerLevel level = player.serverLevel();
        if (AeroPanelNetwork.mayEdit(player) != null || !paint.opens && !paints(player) || paint.place < 0 || paint.place >= Cover.Place.values().length || !AeroPanelNetwork.chargePull(player, paint.all ? AirframeRow.MOST : 1)
                || !player.canInteractWithBlock(paint.pos, REACH) || !(level.getBlockEntity(paint.pos) instanceof AirframeBlockEntity first)
                || AeroPanelNetwork.frameOf(first.getBlockState()) != paint.turn || first.getData().cover() == null) {
            return -1;
        }
        Map<BlockPos, AeroPanelHistory.Hoop> step = new LinkedHashMap<>(); // also what was so already: an undo is to leave it so
        int changed = 0;
        for (Map.Entry<AirframeBlockEntity, AirframeData> e : painted(player, first, paint.one, Cover.Place.values()[paint.place], paint.all, paint.opens).entrySet()) {
            AirframeBlockEntity f = e.getKey();
            AirframeData before = f.getData();
            if (!e.getValue().equals(before) && level.mayInteract(player, f.getBlockPos())) {
                f.setData(e.getValue());
                changed++;
            }
            step.put(f.getBlockPos(), new AeroPanelHistory.Hoop(f.getBlockState(), before, f.getData()));
        }
        if (changed > 0) {
            Block material = paint.opens ? null : material(player);
            SoundType sound = material == null ? SoundType.WOOL : material.defaultBlockState().getSoundType(level, paint.pos, player);
            level.playSound(null, paint.pos, sound.getPlaceSound(), SoundSource.BLOCKS, 1, 0.8F);
            AeroPanelHistory.of(player.getUUID()).recordHoops(level.dimension(), AeroPanelHistory.NO_STROKE, step);
        }
        return changed;
    }

    /** Whether it changed anything. */
    public static boolean handle(ServerPlayer player, Switch asked) {
        ServerLevel level = player.serverLevel();
        if (AeroPanelNetwork.mayEdit(player) != null || !AeroPanelNetwork.chargePull(player, asked.look ? AirframeRow.MOST : 8 * AirframeRow.MOST) || !player.canInteractWithBlock(asked.pos, REACH)
                || !(level.getBlockEntity(asked.pos) instanceof AirframeBlockEntity f) || f.getData().cover() == null || AirframeRow.body(f).stream().anyMatch(g -> !level.mayInteract(player, g.getBlockPos()))) {
            return false;
        }
        Hull.Told told = asked.look ? Hull.look(f, !f.isSolid()) : Hull.turn(level, f, !f.isWalled());
        player.displayClientMessage(told.text(), true);
        return told.done();
    }

    /**
     * What a click on a panel makes of the body's frames, also asked by the client, to show it. One that {@code opens} opens or closes the panel, and with {@code all} the same one in
     * every bay. Else it is made of the block in the hand without the tool, or of canvas for a cover, and closed; with {@code all} every panel of the body that is made of the same as this one.
     */
    public static Map<AirframeBlockEntity, AirframeData> painted(Player player, AirframeBlockEntity first, boolean side, Cover.Place place, boolean all, boolean opens) {
        Map<AirframeBlockEntity, AirframeData> to = new LinkedHashMap<>();
        Cover cover = first.getData().cover();
        if (cover == null) {
            return to;
        }
        Cover.Panel clicked = cover.side(side).at(place);
        Block material = material(player);
        UnaryOperator<Cover.Panel> change = opens ? p -> p.open(!clicked.open()) : p -> new Cover.Panel(material, false);
        AirframeRow.Across across = AirframeRow.across(first, side);
        paint(to, first, side, place, change);
        if (across != null) {
            paint(to, across.frame(), across.one(), across.mirrored() ? place.mirrored() : place, change);
        }
        if (all) {
            for (AirframeBlockEntity f : AirframeRow.body(first)) {
                AirframeData data = to.getOrDefault(f, f.getData());
                if (!opens && data.cover() instanceof Cover c) {
                    to.put(f, data.withCover(c.painted(p -> p.material() == clicked.material() ? p.of(material) : p)));
                }
                for (boolean one : opens && across != null ? new boolean[] {true, false} : new boolean[0]) {
                    if (AirframeRow.across(f, one) != null) {
                        paint(to, f, one, AeroPanelFrame.axes(f.getBlockState()).u() != AeroPanelFrame.axes(first.getBlockState()).u() ? place.mirrored() : place, change);
                    }
                }
            }
        }
        return to;
    }

    // Changes all that shows as one panel of a side, so that a hoop pulled rounder later has no panel of another kind come out of it.
    private static void paint(Map<AirframeBlockEntity, AirframeData> to, AirframeBlockEntity f, boolean one, Cover.Place place, UnaryOperator<Cover.Panel> change) {
        AirframeData data = to.getOrDefault(f, f.getData());
        if (data.cover() instanceof Cover c) {
            Outline far = AirframeRow.across(f, one) instanceof AirframeRow.Across a ? a.frame().getData().hoop() : data.end(one) instanceof AirframeData.End e ? e.outline() : data.hoop();
            to.put(f, data.withCover(c.with(one, c.side(one).with(change, p -> Cover.shown(p, data.hoop(), far) == place))));
        }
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
        Outline.Grip grip = Outline.Grip.values()[pull.grip];
        return change(player, pull.stroke, pull.frames.size() > 1 && part == AirframeData.Part.HOOP && grip != Outline.Grip.LENGTH ? pull.frames : List.of(pos), first, f -> f.pulled(f.getData(), part, grip, pull.value));
    }

    /** How many frames it changed; -1: refused. */
    public static int handle(ServerPlayer player, Round asked) {
        if (AeroPanelNetwork.mayEdit(player) != null || asked.frames.isEmpty() || !AeroPanelNetwork.chargePull(player, asked.frames.size()) || !player.canInteractWithBlock(asked.frames.getFirst(), REACH)
                || !(player.serverLevel().getBlockEntity(asked.frames.getFirst()) instanceof AirframeBlockEntity first)) {
            return -1;
        }
        return change(player, AeroPanelHistory.NO_STROKE, asked.frames, first, f -> f.rounded(f.getData()));
    }

    /** How many frames it changed; -1: refused. */
    public static int handle(ServerPlayer player, Fit asked) {
        if (AeroPanelNetwork.mayEdit(player) != null || !AeroPanelNetwork.chargePull(player, AirframeRow.MOST) || !player.canInteractWithBlock(asked.pos, REACH)
                || !(player.serverLevel().getBlockEntity(asked.pos) instanceof AirframeBlockEntity f)) {
            return -1;
        }
        return change(player, AeroPanelHistory.NO_STROKE, List.of(asked.pos), f, g -> g.fitted(g.getData()));
    }

    // Those asked for that are of the body of the first and that the player may change.
    private static int change(ServerPlayer player, int stroke, List<BlockPos> frames, AirframeBlockEntity first, Function<AirframeBlockEntity, AirframeData> to) {
        ServerLevel level = player.serverLevel();
        Set<BlockPos> asked = new HashSet<>(frames);
        Map<BlockPos, AeroPanelHistory.Hoop> changes = new LinkedHashMap<>();
        for (AirframeBlockEntity f : asked.size() > 1 ? AirframeRow.body(first) : List.of(first)) {
            AirframeData before = f.getData(), after = to.apply(f);
            if (asked.contains(f.getBlockPos()) && !after.equals(before) && !f.hasKeptData() && level.mayInteract(player, f.getBlockPos())) {
                f.setData(after);
                changes.put(f.getBlockPos(), new AeroPanelHistory.Hoop(f.getBlockState(), before, after));
            }
        }
        AeroPanelHistory.of(player.getUUID()).recordHoops(level.dimension(), stroke, changes);
        return changes.size();
    }
}
