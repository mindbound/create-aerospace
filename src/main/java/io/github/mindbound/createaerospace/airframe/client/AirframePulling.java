package io.github.mindbound.createaerospace.airframe.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelGizmo;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelMarkers;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelShapingMode;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.rigging.client.Rigging;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Function;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Switch;
import io.github.mindbound.createaerospace.wire.client.WireRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A body's hoops pulled into shape with the Rigging Tool, the sibling of the panels' {@link AeroPanelShapingMode}: a click on a frame or a skin shows points on every hoop of its body, and
 * the one under the crosshair is pulled along its own line while the key is held. With {@link AeroPanelKeys#ALL_HOOPS} held all hoops of the same size at that point go with
 * it. What a pull will make of the frames is shown at once and told to the server once a tick.
 *
 * <p>The point under the crosshair, and how far a pull has gone, are worked out once a frame, as a flying craft is drawn: by the tick they are a block off at 29 m/s.
 */
public final class AirframePulling {

    private AirframePulling() {}

    /** How far beyond reach of all frames the player may go before it ends: a hoop stands up to 8.5 blocks off its frame. */
    private static final double LEAVE_BEYOND_REACH = 12;
    private static final int SETTLE_TICKS = 40;
    /** Pulled no nearer to the line of sight than this: there a hair's turn of the head is a block. */
    private static final double ALONG = Math.cos(Math.toRadians(15));
    /** A click this many times as far from a handle as one that takes it was meant for it, and doesn't end the mode. */
    private static final double NEAR_MISS = 5;
    private static final float SIZE = 0.05f;
    /** So far beside the hoop a sill is pulled, or its point would often lie on the width's, and the hoop itself along its row. */
    private static final double BESIDE = 0.4;
    private static final List<Outline.Grip> CORNERS = List.of(Outline.Grip.UPPER, Outline.Grip.LOWER);

    /** @param at where it is, {@code way}: along which line it is pulled, both in the level's own space (a craft's plot) */
    private record Handle(BlockPos pos, AirframeData.Part part, Outline.Grip grip, boolean right, Vec3 at, Vec3 way) {
        boolean isSame(@Nullable Handle h) {
            return h != null && pos.equals(h.pos) && part == h.part && grip == h.grip && right == h.right;
        }
    }

    /** One go at a number of a hoop or of an end, by its point or in the Rigging Tool's panel: shown at once, and one step to undo. */
    public static final class Stroke {
        private final int id = AeroPanelShapingMode.nextStroke();
        private final Level level;
        private final AirframeData.Part part;
        private final Outline.Grip grip;
        private final Map<BlockPos, AirframeData> frames = new LinkedHashMap<>(); // as they were, the pulled one first
        private final byte turn;

        /** @param along the frame that is pulled, then those that go with it, see {@link #alike} */
        public Stroke(List<AirframeBlockEntity> along, AirframeData.Part part, Outline.Grip grip) {
            level = along.getFirst().getLevel();
            this.part = part;
            this.grip = grip;
            turn = AeroPanelNetwork.frameOf(along.getFirst().getBlockState());
            along.forEach(g -> frames.put(g.getBlockPos(), g.shown()));
        }

        public void show(int value) {
            frames.forEach((pos, was) -> {
                if (level.getBlockEntity(pos) instanceof AirframeBlockEntity f) {
                    f.predict(f.pulled(was, part, grip, value));
                    settling.put(pos, Integer.MAX_VALUE);
                }
            });
        }

        /** Shows it, and tells the server. */
        public void send(int value) {
            show(value);
            PacketDistributor.sendToServer(new AirframeNetwork.Pull(id, List.copyOf(frames.keySet()), turn, (byte) part.ordinal(), (byte) grip.ordinal(), (short) value));
        }

        /** What the server makes of it is shown as soon as that is known. */
        public void end() {
            frames.keySet().forEach(pos -> settling.computeIfPresent(pos, (p, until) -> Math.min(until, ticks + SETTLE_TICKS)));
            settle(level); // the next stroke begins with what the server has made of a hoop since
        }

        /** What was only shown goes back. */
        public void takeBack() {
            frames.keySet().forEach(pos -> {
                settling.remove(pos);
                if (level.getBlockEntity(pos) instanceof AirframeBlockEntity f) {
                    f.settle();
                }
            });
        }
    }

    /** The frames whose hoops go along with a number of this one's, itself first. */
    public static List<AirframeBlockEntity> alike(AirframeBlockEntity f, AirframeData.Part part, Outline.Grip grip, boolean all) {
        return !all || part != AirframeData.Part.HOOP || grip == Outline.Grip.LENGTH ? List.of(f)
                : Stream.concat(Stream.of(f), AirframeRow.body(f).stream().filter(g -> g != f && !g.hasKeptData() && value(g, part, grip) == value(f, part, grip))).toList();
    }

    /** A number of a hoop or an end as it is shown, in pixels; of an end that isn't there 0. */
    public static int value(AirframeBlockEntity f, AirframeData.Part part, Outline.Grip grip) {
        return part == AirframeData.Part.HOOP && grip == Outline.Grip.LENGTH ? (int) Math.round(16 * Look.of(f).plane()) : f.shown().of(part, grip); // where it stands: it may have been pulled further when there was more room
    }

    private static final class Drag {
        final Stroke stroke;
        final Handle handle;
        final int start;
        double grabbed = Double.NaN; // where along the way the crosshair was at first: a click beside a handle's middle moves nothing
        int asked, value; // by the last frame drawn, and shown and sent by the last tick

        Drag(Handle handle, AirframeBlockEntity f) {
            this.handle = handle;
            stroke = new Stroke(alike(f, handle.part, handle.grip, Rigging.isOn(Switch.ALL_HOOPS, AeroPanelKeys.ALL_HOOPS)), handle.part, handle.grip);
            start = asked = value = AirframePulling.value(f, handle.part, handle.grip);
        }
    }

    private static @Nullable ClientLevel in;
    private static List<BlockPos> body = List.of();
    private static List<Handle> handles = List.of();
    private static @Nullable Drag drag;
    private static @Nullable Handle lit;
    private static boolean held; // since a click this mode took: the game repeats it every 4 ticks while the key is down
    private static int ticks;
    /** Frames that show what a pull will make of them, and the tick that ends at the latest. */
    private static final Map<BlockPos, Integer> settling = new HashMap<>();

    public static boolean isOn() {
        return in != null;
    }

    public static void enter(ClientLevel level, BlockPos pos) {
        in = level;
        body = List.of(pos);
        held = true;
        look();
        if (body.size() == 1 && frame(pos) instanceof AirframeBlockEntity f) {
            boolean turned = Stream.of(true, false).anyMatch(one -> AirframeRow.next(level, pos, f.getBlockState(), one).found() == AirframeRow.Found.TURNED);
            Minecraft.getInstance().gui.getChat().addMessage(Component.translatable("create_aerospace.airframe." + (turned ? "turned" : "alone")));
        }
    }

    private static void leave() {
        finish();
        in = null;
        body = List.of();
        handles = List.of();
        lit = null;
        Minecraft.getInstance().gui.setOverlayMessage(Component.empty(), false);
    }

    private static @Nullable AirframeBlockEntity frame(BlockPos pos) {
        return in != null && in.getBlockEntity(pos) instanceof AirframeBlockEntity f ? f : null;
    }

    /** The body as it is now, and its handles; ends the mode if none of its frames is left. */
    private static void look() {
        AirframeBlockEntity any = body.stream().map(AirframePulling::frame).filter(f -> f != null).findFirst().orElse(null);
        if (any == null) {
            leave();
            return;
        }
        List<BlockPos> all = new ArrayList<>();
        List<Handle> found = new ArrayList<>();
        for (AirframeBlockEntity f : AirframeRow.body(any)) {
            all.add(f.getBlockPos());
            if (f.hasKeptData()) {
                continue;
            }
            Look look = Look.of(f);
            add(found, f, look, AirframeData.Part.HOOP, look.data().hoop(), look.plane());
            if (look.side(true).distance() + look.side(false).distance() > 0) { // on the skin's top line, toward a bay
                double aside = aside(look), top = look.data().hoop().top(), share = aside / (look.plane(aside > 0) - look.plane());
                found.add(new Handle(f.getBlockPos(), AirframeData.Part.HOOP, Outline.Grip.LENGTH, false, at(f.getBlockPos(), look.axes(), 0, (top + (look.side(aside > 0).hoop().top() - top) * share) / 16, look.plane() + aside), turn(look.axes(), 0, 0, 1)));
            }
            for (boolean one : new boolean[] {true, false}) {
                if (look.side(one).distance() > 0) {
                    continue;
                }
                AirframeData.Part part = AirframeData.part(one);
                int sign = one ? 1 : -1;
                AirframeData.End end = look.data().end(one);
                double z = look.plane() + sign * (end == null ? 0 : end.length() / 16.0);
                if (end != null) {
                    add(found, f, look, part, end.outline(), z);
                }
                // a little further out, so that it can be told from the others and is never inside the frame's own block
                double[] p = (end == null ? look.data().hoop() : end.outline()).place(Outline.Grip.LENGTH, false);
                Vec3 v = Vec3.atLowerCornerOf(look.axes().v().getNormal());
                found.add(new Handle(f.getBlockPos(), part, Outline.Grip.LENGTH, false, at(f.getBlockPos(), look.axes(), p[0], p[1], sign * (look.showsCube() ? Math.max(0.5, sign * z) : sign * z) + sign * 0.125), v.scale(sign)));
            }
        }
        body = all;
        handles = found;
    }

    private static void add(List<Handle> to, AirframeBlockEntity f, Look look, AirframeData.Part part, Outline outline, double z) {
        for (Outline.Grip grip : Outline.Grip.values()) {
            if (grip == Outline.Grip.SILL && look.data().cover() == null) {
                continue; // nothing shows it
            }
            for (boolean right : grip == Outline.Grip.LENGTH ? new boolean[0] : grip == Outline.Grip.TOP || grip == Outline.Grip.BOTTOM ? new boolean[] {false} : new boolean[] {false, true}) {
                double[] p = outline.place(grip, right), w = Outline.way(grip, right);
                to.add(new Handle(f.getBlockPos(), part, grip, right, at(f.getBlockPos(), look.axes(), p[0], p[1], grip == Outline.Grip.SILL ? z + aside(look) : z), turn(look.axes(), w[0], w[1], 0)));
            }
        }
    }

    private static double aside(Look look) {
        boolean one = look.side(true).distance() > 0;
        return !one && look.side(false).distance() == 0 ? BESIDE : Math.clamp((look.plane(one) - look.plane()) / 3, -BESIDE, BESIDE); // nearer to this hoop than to the next
    }

    private static Vec3 turn(AeroPanelFrame.Axes axes, double x, double y, double z) {
        return Vec3.atLowerCornerOf(axes.u().getNormal()).scale(x).add(Vec3.atLowerCornerOf(axes.facing().getNormal()).scale(y)).add(Vec3.atLowerCornerOf(axes.v().getNormal()).scale(z));
    }

    /** A place in the body, as in {@link Outline#points}, in the level. */
    private static Vec3 at(BlockPos pos, AeroPanelFrame.Axes axes, double x, double y, double z) {
        return Vec3.atCenterOf(pos).add(turn(axes, x, y - 0.5, z));
    }

    // ---- the crosshair -----------------------------------------------------------------------------------------------

    private static @Nullable Pose3dc pose() {
        ClientSubLevel craft = Sable.HELPER.getContainingClient(body.getFirst());
        return craft == null ? null : craft.renderPose();
    }

    /** Eye and look in the body's own space. */
    private static Vec3[] ray(LocalPlayer player, float partialTick) {
        Vec3 eye = Sable.HELPER.getEyePositionInterpolated(player, partialTick), look = player.getViewVector(partialTick);
        Pose3dc pose = pose();
        return pose == null ? new Vec3[] {eye, look} : new Vec3[] {pose.transformPositionInverse(eye), pose.transformNormalInverse(look)};
    }

    private static @Nullable Handle pick(LocalPlayer player, Vec3[] ray, double wide) {
        int k = AeroPanelGizmo.pick(handles.stream().map(Handle::at).toList(), ray[0], ray[1], AeroPanelGizmo.PICK_ANGLE * wide, player.blockInteractionRange() + 1);
        return k < 0 ? null : handles.get(k);
    }

    private static boolean pulls() {
        return Rigging.now() == Function.PULL_POINTS;
    }

    public static boolean isDragging() {
        return drag != null;
    }

    /** Before the panels' mode, whose panel may be behind a handle. */
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null || event.isCanceled() || AeroPanelShapingMode.isOn()) {
            return;
        }
        BlockPos hit = minecraft.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK ? h.getBlockPos() : null;
        if (event.isAttack()) {
            if (isOn() && hit != null && AirframeRow.isOfRow(level.getBlockState(hit)) && AirframeRow.at(level, hit) instanceof AirframeBlockEntity f && body.contains(f.getBlockPos())) { // no block of the row broken by a stray click
                cancel(event);
            }
        } else if (event.isUseItem() && held && minecraft.options.keyUse.isDown()) {
            cancel(event);
        } else if (event.isUseItem() && isOn()) {
            if (drag == null && event.getHand() == InteractionHand.MAIN_HAND) {
                if (lit != null) {
                    drag = frame(lit.pos) instanceof AirframeBlockEntity f ? new Drag(lit, f) : null;
                } else if (!player.isShiftKeyDown() && AirframePainting.frameAt() instanceof AirframeBlockEntity f) {
                    enter(level, f.getBlockPos());
                } else if (pick(player, ray(player, minecraft.getTimer().getGameTimeDeltaPartialTick(false)), NEAR_MISS) == null) {
                    leave();
                    if (hit != null && AeroPanelSharing.isPanel(level.getBlockState(hit))) {
                        return; // the panels' mode takes it
                    }
                }
            }
            held = true;
            cancel(event); // also a miss: it would turn the engine behind the hoop
        } else if (event.isUseItem() && event.getHand() == InteractionHand.MAIN_HAND && pulls() && !player.isShiftKeyDown() && AirframePainting.frameAt() instanceof AirframeBlockEntity f) {
            enter(level, f.getBlockPos());
            cancel(event);
        }
    }

    private static void cancel(InputEvent.InteractionKeyMappingTriggered event) {
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    // ---- pulling -----------------------------------------------------------------------------------------------------

    private static boolean isAlong(Handle h, Vec3[] ray) {
        return Math.abs(h.way.dot(ray[1])) > ALONG;
    }

    private static void follow(Drag d, Vec3[] ray) {
        double s = AeroPanelGizmo.closestOnAxis(d.handle.at, d.handle.way, ray[0], ray[1]) * Outline.gain(d.handle.grip);
        if (Double.isNaN(s) || isAlong(d.handle, ray)) {
            return;
        }
        boolean coarse = Rigging.isOn(Switch.WHOLE_PIXELS, AeroPanelKeys.SNAP);
        int step = (coarse ? 4 : 1) * (d.handle.grip == Outline.Grip.WIDTH ? 2 : 1); // a side moves by whole pixels
        d.grabbed = Double.isNaN(d.grabbed) ? s : d.grabbed;
        double by = s - d.grabbed;
        d.asked = Math.abs(by) < 0.5 ? d.start : (int) Math.clamp(AeroPanelGizmo.snap(d.start + by, step), -1000, 1000);
    }

    /** Shows and sends what the last frame drawn asked for. */
    private static void send(Drag d) {
        if (d.asked == d.value || frame(d.handle.pos) == null) { // the server judges a pull by the frame in hand
            return;
        }
        d.value = d.asked;
        d.stroke.send(d.value);
    }

    private static void finish() {
        if (drag != null) {
            send(drag);
            drag.stroke.end();
            drag = null;
        }
    }

    /** The frames whose hoops a click on this one makes round: with "all hoops" every one of its body with the same corners. */
    static List<AirframeBlockEntity> rounded(AirframeBlockEntity f) {
        Outline like = f.shown().hoop();
        return !Rigging.isOn(Switch.ALL_HOOPS, AeroPanelKeys.ALL_HOOPS) ? List.of(f)
                : AirframeRow.body(f).stream().filter(g -> !g.hasKeptData() && CORNERS.stream().allMatch(c -> g.shown().hoop().of(c) == like.of(c))).toList();
    }

    /** Makes them as round as they go, with their ends; undone as one. */
    static void round(AirframeBlockEntity clicked) {
        Set<BlockPos> frames = new LinkedHashSet<>(List.of(clicked.getBlockPos())); // first: how far away it is counts for all
        for (AirframeBlockEntity f : rounded(clicked)) {
            f.predict(f.rounded(f.shown()));
            settling.put(f.getBlockPos(), ticks + SETTLE_TICKS);
            frames.add(f.getBlockPos());
        }
        PacketDistributor.sendToServer(new AirframeNetwork.Round(List.copyOf(frames)));
    }

    /** An undo went out: pull and undo handled in one tick, the pulled hoop never comes back from the server. */
    public static void undone() {
        settling.replaceAll((pos, until) -> Math.min(until, ticks + 5));
    }

    // Shows the server's data again once it is what was foreseen, but for what a hoop does by itself, or after a while: then the server held something back.
    private static void settle(@Nullable Level level) {
        settling.entrySet().removeIf(e -> {
            if (e.getValue() == Integer.MAX_VALUE) {
                return false;
            }
            if (level == null || !(level.getBlockEntity(e.getKey()) instanceof AirframeBlockEntity f)) {
                return true;
            }
            boolean done = f.getData().isAsLeft(f.shown()) || ticks >= e.getValue();
            if (done) {
                f.settle();
            }
            return done;
        });
    }

    static void onClientTick(ClientTickEvent.Post event) {
        ticks++;
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        settle(minecraft.level);
        if (!isOn()) {
            return;
        }
        if (player == null || minecraft.level != in || !pulls() || isTooFar(player)) {
            leave();
            return;
        }
        if (drag != null && minecraft.options.keyUse.isDown()) {
            send(drag);
        } else if (drag != null) {
            finish();
        }
        look();
        if (isOn() && (drag != null || !Rigging.isQuiet())) {
            minecraft.gui.setOverlayMessage(hint(), false);
        }
    }

    private static boolean isTooFar(LocalPlayer player) {
        Vec3 eye = ray(player, 1)[0];
        double most = player.blockInteractionRange() + LEAVE_BEYOND_REACH;
        return body.stream().noneMatch(p -> Vec3.atCenterOf(p).closerThan(eye, most));
    }

    private static Component hint() {
        Drag d = drag;
        if (d == null || !(frame(d.handle.pos) instanceof AirframeBlockEntity f)) {
            return Component.translatable("create_aerospace.airframe.hint", AeroPanelKeys.ALL_HOOPS.getTranslatedKeyMessage(), AeroPanelKeys.SNAP.getTranslatedKeyMessage(), AeroPanelKeys.UNDO.getTranslatedKeyMessage());
        }
        if (isAlong(d.handle, ray(Objects.requireNonNull(Minecraft.getInstance().player), 1))) {
            return Component.translatable("create_aerospace.airframe.pull.along");
        }
        Outline.Grip grip = d.handle.grip;
        boolean slides = grip == Outline.Grip.LENGTH && d.handle.part == AirframeData.Part.HOOP;
        int now = value(f, d.handle.part, grip);
        double blocks = grip.told(now) / 16.0;
        Component text = Component.translatable("create_aerospace.airframe.pull." + (slides ? "place" : grip.name().toLowerCase(Locale.ROOT)), String.format(Locale.ROOT, "%.2f", slides ? Math.abs(blocks) : blocks));
        if (d.stroke.frames.size() > 1) {
            text = Component.translatable("create_aerospace.airframe.pull.all", text, d.stroke.frames.size());
        }
        return now == d.value ? text : Component.translatable("create_aerospace.airframe.pull.limit", text);
    }

    // ---- drawn -------------------------------------------------------------------------------------------------------

    static void onRenderLevel(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        held &= minecraft.options.keyUse.isDown(); // each frame, or the second of two quick clicks would be taken for the first
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !isOn() || player == null) {
            return;
        }
        Vec3[] ray = ray(player, event.getPartialTick().getGameTimeDeltaPartialTick(false));
        if (drag != null) {
            follow(drag, ray);
        }
        lit = drag != null ? drag.handle : pick(player, ray, 1);
        Pose3dc pose = pose();
        Vec3 camera = event.getCamera().getPosition();
        Vector3f left = new Vector3f(event.getCamera().getLeftVector()).mul(SIZE), up = new Vector3f(event.getCamera().getUpVector()).mul(SIZE);
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        for (RenderType type : List.of(WireRenderer.BEHIND, RenderType.debugQuads())) { // through what is in front of them, but faintly
            boolean behind = type == WireRenderer.BEHIND;
            VertexConsumer to = buffers.getBuffer(type);
            for (Handle h : handles) {
                Vec3 p = pose == null ? h.at : pose.transformPosition(h.at);
                p = p.add(camera.subtract(p).normalize().scale(0.18)).subtract(camera); // clear of the hoop, also from inside it
                boolean on = h.isSame(lit);
                int color = on ? drag != null ? 0x40FF60 : 0xFFE040 : h.grip == Outline.Grip.LENGTH ? 0xFFA040 : h.grip == Outline.Grip.SILL ? 0xFF70D0 : h.grip == Outline.Grip.UPPER || h.grip == Outline.Grip.LOWER ? 0xFFFFFF : 0x60E0FF;
                AeroPanelMarkers.quad(to, event.getPoseStack().last().pose(), (float) p.x, (float) p.y, (float) p.z, left, up, on ? 1.6f : 1, (behind ? 0x60 : 0xF0) << 24 | color);
            }
            buffers.endBatch(type);
        }
    }

    /** The frame whose point the crosshair is on. */
    public static @Nullable AirframeBlockEntity aimed() {
        return lit == null ? null : frame(lit.pos);
    }

    /** Draws the outline of a hoop or an end, through what is in front of it too. */
    public static void outline(RenderLevelStageEvent event, AirframeBlockEntity f, AirframeData.Part part, int color) {
        Look look = Look.of(f);
        AirframeData.End end = part == AirframeData.Part.HOOP ? null : look.data().end(part == AirframeData.Part.ONE);
        ClientSubLevel craft = Sable.HELPER.getContainingClient(f.getBlockPos());
        Vec3 camera = event.getCamera().getPosition();
        double z = look.plane() + (end == null ? 0 : (part == AirframeData.Part.ONE ? 1 : -1) * end.length() / 16.0);
        List<Vec3> round = (end == null ? look.data().hoop() : end.outline()).points(-0.02).stream().map(p -> at(f.getBlockPos(), look.axes(), p[0], p[1], z))
                .map(p -> (craft == null ? p : craft.renderPose().transformPosition(p)).subtract(camera)).toList();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        for (RenderType type : List.of(WireRenderer.BEHIND, RenderType.debugQuads())) {
            VertexConsumer to = buffers.getBuffer(type);
            for (int k = 0; k < round.size(); k++) {
                Vec3 a = round.get(k), b = round.get((k + 1) % round.size()), way = b.subtract(a).normalize().scale(1 / 64.0), side = way.cross(a.add(b).normalize());
                for (Vec3 p : List.of(a.subtract(way).add(side), a.subtract(way).subtract(side), b.add(way).subtract(side), b.add(way).add(side))) { // a little longer than the edge, or the corners stay open
                    to.addVertex(event.getPoseStack().last().pose(), (float) p.x, (float) p.y, (float) p.z).setColor(type == WireRenderer.BEHIND ? color & 0x80FFFFFF : color);
                }
            }
            buffers.endBatch(type);
        }
    }

    static void forget() {
        drag = null;
        in = null;
        body = List.of();
        handles = List.of();
        lit = null;
        settling.clear();
    }
}
