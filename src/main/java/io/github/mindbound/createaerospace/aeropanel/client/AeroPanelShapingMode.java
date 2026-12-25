package io.github.mindbound.createaerospace.aeropanel.client;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelGizmo;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.client.AirframePulling;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The wrench's shaping mode for aero panels, on the client. A wrench right-click (not sneaking) on a panel turns it
 * on for the panel's connected group (same FACING, one plane, at most {@link #GROUP_LIMIT} panels); its grid points
 * are drawn ({@link AeroPanelMarkers}) on the surface facing the camera, each shared point once. Holding right-click on
 * the point under the crosshair drags it: the point follows the place on its drag axis nearest the view ray, as a
 * gizmo. The default axis is the panel's normal with the thickness lock on; {@link AeroPanelKeys#ONE_SURFACE} moves only
 * the surface looked at, {@link AeroPanelKeys#IN_PLANE} (held when the drag starts on an edge point) moves it across its
 * edge in the plane, {@link AeroPanelKeys#SNAP} snaps to whole pixels. Updates go to the server at most once a tick,
 * the last one on release; meanwhile the client shows its own prediction, worked out by the same rules
 * ({@link AeroPanelEdits#predict}), until the server's answer is in. Ctrl+Z and Ctrl+Y undo and redo.
 *
 * <p>The mode ends on a right-click on air or another block, any screen opening (Escape), putting the wrench away,
 * going well out of reach, or the panels going. Panels on Sable crafts work the same way: the ray is taken into the
 * craft's plot space with its render pose.
 */
public final class AeroPanelShapingMode {

    private AeroPanelShapingMode() {}

    /** Most panels one shaping mode takes in. */
    public static final int GROUP_LIMIT = 64;
    /** How far beyond reach the player may go before the mode ends. */
    private static final double LEAVE_BEYOND_REACH = 6;
    /** How long a prediction is kept after a stroke if the server's matching answer doesn't come. */
    private static final int SETTLE_TICKS = 40;

    /** A grid point of the group, drawn and picked: the panel holding it (the first in the group) and its indices. */
    public record Marker(BlockPos pos, int i, int j, boolean edgeU, boolean edgeV) {}

    /** One drag of one point. */
    static final class Drag {
        final int stroke;
        final Marker marker;
        final BlockState state;
        final boolean inPlane;
        final AeroPanelEdits.EdgeAxis edgeAxis;
        final AeroPanelEdits.Surface surface;
        final boolean lock;
        final Vec3 origin;
        final Vec3 axis;
        final double start;
        double value;
        /** The value the panel shows after the rules (limits) took the asked one. */
        double shown;
        double sent;
        boolean dirty;

        Drag(int stroke, Marker marker, BlockState state, boolean inPlane, AeroPanelEdits.EdgeAxis edgeAxis,
             AeroPanelEdits.Surface surface, boolean lock, Vec3 origin, Vec3 axis, double start) {
            this.stroke = stroke;
            this.marker = marker;
            this.state = state;
            this.inPlane = inPlane;
            this.edgeAxis = edgeAxis;
            this.surface = surface;
            this.lock = lock;
            this.origin = origin;
            this.axis = axis;
            this.start = start;
            this.value = start;
            this.shown = start;
            this.sent = start;
        }

        AeroPanelNetwork.Op op() {
            AeroPanelNetwork.Op op = inPlane
                    ? AeroPanelNetwork.Op.edge(marker.pos(), marker.i(), marker.j(), edgeAxis, value)
                    : AeroPanelNetwork.Op.height(marker.pos(), marker.i(), marker.j(), surface, lock, value);
            return op.forFrame(state);
        }
    }

    @Nullable
    private static ResourceKey<Level> dimension;
    @Nullable
    private static BlockPos root;
    private static List<BlockPos> group = List.of();
    private static List<Marker> markers = List.of();
    @Nullable
    private static Marker hovered;
    @Nullable
    private static Drag drag;
    private static int nextStroke = 1; // one count for all that is undone, or a stroke of one kind could go on with another's
    private static int ticks, quietUntil; // the hint stays away for a while after an undo: the server's answer stands in its place
    /** Panels showing a prediction, and the tick their prediction is dropped at the latest. */
    private static final Map<BlockPos, Integer> settling = new HashMap<>();

    public static boolean isOn() {
        return root != null;
    }

    public static List<BlockPos> group() {
        return group;
    }

    public static List<Marker> markers() {
        return markers;
    }

    @Nullable
    public static Marker hovered() {
        return hovered;
    }

    @Nullable
    static Drag drag() {
        return drag;
    }

    // ---- turning it on and off ---------------------------------------------------------------------------------

    /** Turns the mode on for the group of the panel at {@code pos} (also used by dev tools). */
    public static void enter(ClientLevel level, BlockPos pos) {
        if (drag != null) {
            finishDrag();
        }
        dimension = level.dimension();
        root = pos.immutable();
        rebuild(level);
        hovered = null;
    }

    public static void leave() {
        if (drag != null) {
            finishDrag();
        }
        root = null;
        dimension = null;
        group = List.of();
        markers = List.of();
        hovered = null;
        Minecraft.getInstance().gui.setOverlayMessage(Component.empty(), false);
    }

    /** The group from the root (or any of its panels left), and its points, each shared point once. */
    private static void rebuild(ClientLevel level) {
        if (root == null) {
            return;
        }
        if (!AeroPanelSharing.isPanel(level.getBlockState(root))) {
            BlockPos next = null;
            for (BlockPos p : group) {
                if (AeroPanelSharing.isPanel(level.getBlockState(p))) {
                    next = p;
                    break;
                }
            }
            if (next == null) {
                leave();
                return;
            }
            root = next;
        }
        group = AeroPanelSharing.group(level, root, GROUP_LIMIT);
        Map<BlockPos, Integer> order = new HashMap<>();
        for (int k = 0; k < group.size(); k++) {
            order.put(group.get(k), k);
        }
        List<Marker> found = new ArrayList<>();
        for (int k = 0; k < group.size(); k++) {
            BlockPos pos = group.get(k);
            BlockState state = level.getBlockState(pos);
            if (state.getValue(AeroPanelBlock.PART) == AeroPanelBlock.Part.OUT) {
                continue; // where it stands nothing is seen of it
            }
            for (int j = 0; j <= AeroPanelShape.CELLS; j++) {
                for (int i = 0; i <= AeroPanelShape.CELLS; i++) {
                    boolean owned = true;
                    if (AeroPanelSharing.isOnEdge(i, j)) {
                        for (AeroPanelSharing.Holder h : AeroPanelSharing.holders(level, pos, state, i, j).holders()) {
                            Integer other = order.get(h.pos());
                            if (other != null && other < k && h.state().getValue(AeroPanelBlock.PART) != AeroPanelBlock.Part.OUT) {
                                owned = false;
                                break;
                            }
                        }
                    }
                    if (owned) {
                        found.add(new Marker(pos, i, j, AeroPanelLayer.edgeUIndex(i, j) >= 0, AeroPanelLayer.edgeVIndex(i, j) >= 0));
                    }
                }
            }
        }
        markers = found;
    }

    // ---- geometry: plot space for crafts ---------------------------------------------------------------------

    /** The craft holding the group, or null on the ground. */
    @Nullable
    static Pose3dc pose() {
        if (root == null) {
            return null;
        }
        ClientSubLevel subLevel = Sable.HELPER.getContainingClient(root);
        return subLevel == null ? null : subLevel.renderPose();
    }

    /** The player's eye and look in the group's level space (a craft's plot space when on one). */
    static Vec3[] ray(LocalPlayer player, float partialTick) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick);
        Pose3dc pose = pose();
        if (pose != null) {
            eye = pose.transformPositionInverse(eye);
            look = pose.transformNormalInverse(look);
        }
        return new Vec3[] {eye, look};
    }

    /** Whether the camera is on the side the panels' tops face, so the upper points are the ones shown. */
    static boolean upperSide(ClientLevel level, Vec3 eye) {
        BlockState state = level.getBlockState(root);
        if (!AeroPanelSharing.isPanel(state)) {
            return true;
        }
        Direction facing = state.getValue(AeroPanelBlock.FACING);
        Vec3 middle = Vec3.atCenterOf(root);
        return eye.subtract(middle).dot(Vec3.atLowerCornerOf(facing.getNormal())) >= 0;
    }

    /** Where a marker lies in level space, on the upper or lower surface as shown now. */
    @Nullable
    static Vec3 position(ClientLevel level, Marker marker, boolean upper) {
        if (!(level.getBlockEntity(marker.pos()) instanceof AeroPanelBlockEntity panel)) {
            return null;
        }
        AeroPanelShape shape = panel.getShape();
        int i = marker.i(), j = marker.j();
        return Vec3.atLowerCornerOf(marker.pos()).add(AeroPanelFrame.position(AeroPanelFrame.axes(panel.getBlockState()),
                shape.u(i, j) * AeroPanelShape.CELLS, shape.v(i, j) * AeroPanelShape.CELLS, upper ? shape.upper(i, j) : shape.lower(i, j)));
    }

    /** The marker under the crosshair now: the visible surface's point nearest the view ray, within reach. */
    @Nullable
    static Marker pick(ClientLevel level, LocalPlayer player, float partialTick) {
        Vec3[] ray = ray(player, partialTick);
        boolean upper = upperSide(level, ray[0]);
        List<Vec3> points = new ArrayList<>(markers.size());
        List<Marker> candidates = new ArrayList<>(markers.size());
        for (Marker m : markers) {
            Vec3 p = position(level, m, upper);
            if (p != null) {
                points.add(p);
                candidates.add(m);
            }
        }
        int k = AeroPanelGizmo.pick(points, ray[0], ray[1], AeroPanelGizmo.PICK_ANGLE, player.blockInteractionRange() + 1);
        return k < 0 ? null : candidates.get(k);
    }

    // ---- input -----------------------------------------------------------------------------------------------

    static boolean holdingWrench(LocalPlayer player) {
        return player.getMainHandItem().is(Tags.Items.TOOLS_WRENCH);
    }

    @Nullable
    private static BlockHitResult blockHit(Minecraft minecraft) {
        return minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null) {
            return;
        }
        if (event.isAttack()) {
            // no breaking the panels being shaped by a stray left click
            BlockHitResult hit = blockHit(minecraft);
            BlockPos master = hit == null ? null : AeroPanelBlock.master(level, hit.getBlockPos());
            if (isOn() && hit != null && group.contains(master == null ? hit.getBlockPos() : master)) {
                event.setCanceled(true);
                event.setSwingHand(false);
            }
            return;
        }
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND) {
            if (isOn() && event.isUseItem()) {
                event.setCanceled(true);
                event.setSwingHand(false);
            }
            return;
        }
        boolean wrench = holdingWrench(player);
        BlockHitResult hit = blockHit(minecraft);
        boolean onPanel = hit != null && AeroPanelSharing.isPanel(level.getBlockState(hit.getBlockPos()));
        if (isOn()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            if (drag != null) {
                return; // vanilla repeats the use key while it's held
            }
            Marker under = pick(level, player, 1);
            if (under != null && wrench) {
                startDrag(level, player, under);
            } else if (onPanel && wrench && !player.isShiftKeyDown()) {
                if (!group.contains(hit.getBlockPos())) {
                    enter(level, hit.getBlockPos());
                }
            } else {
                leave();
                if (wrench && hit != null && !player.isShiftKeyDown() && AirframeRow.isFrame(level.getBlockState(hit.getBlockPos()))) {
                    AirframePulling.enter(level, hit.getBlockPos());
                }
            }
            return;
        }
        if (wrench && hit != null && !player.isShiftKeyDown() && AeroPanelBlock.master(level, hit.getBlockPos()) != null) {
            player.displayClientMessage(Component.literal("Take the craft apart to shape this flap"), true);
        }
        if (wrench && onPanel && !player.isShiftKeyDown()) {
            event.setCanceled(true); // the shaping mode takes the click; Copycats+ would take the material back
            event.setSwingHand(false);
            enter(level, hit.getBlockPos());
        }
    }

    /** A number for the next change that is undone as one. */
    public static int nextStroke() {
        return nextStroke++;
    }

    // ---- dragging --------------------------------------------------------------------------------------------

    private static void startDrag(ClientLevel level, LocalPlayer player, Marker marker) {
        if (!(level.getBlockEntity(marker.pos()) instanceof AeroPanelBlockEntity panel)) {
            return;
        }
        BlockState state = panel.getBlockState();
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
        AeroPanelShape shape = panel.getShape();
        Vec3[] ray = ray(player, 1);
        boolean upper = upperSide(level, ray[0]);
        Vec3 origin = position(level, marker, upper);
        boolean inPlane = (marker.edgeU() || marker.edgeV()) && (AeroPanelKeys.IN_PLANE.isDown() || AeroPanelKeys.held(AeroPanelKeys.IN_PLANE));
        int i = marker.i(), j = marker.j();
        int stroke = nextStroke();
        if (inPlane) {
            // a corner moves along the axis more across the view, for a steadier drag
            boolean alongU = marker.edgeU() && (!marker.edgeV() || Math.abs(dir(axes.u()).dot(ray[1])) <= Math.abs(dir(axes.v()).dot(ray[1])));
            Direction axisDirection = alongU ? axes.u() : axes.v();
            double start = (alongU ? shape.edgeURaw(i, j) : shape.edgeVRaw(i, j)) / (double) AeroPanelShape.SCALE;
            drag = new Drag(stroke, marker, state, true, alongU ? AeroPanelEdits.EdgeAxis.U : AeroPanelEdits.EdgeAxis.V,
                    AeroPanelEdits.Surface.UPPER, false, origin, dir(axisDirection), start);
        } else {
            boolean one = AeroPanelKeys.ONE_SURFACE.isDown() || AeroPanelKeys.held(AeroPanelKeys.ONE_SURFACE);
            AeroPanelEdits.Surface surface = upper ? AeroPanelEdits.Surface.UPPER : AeroPanelEdits.Surface.LOWER;
            double start = upper ? shape.upper(i, j) : shape.lower(i, j);
            drag = new Drag(stroke, marker, state, false, AeroPanelEdits.EdgeAxis.U, surface, !one, origin, dir(axes.facing()), start);
        }
    }

    private static Vec3 dir(Direction d) {
        return Vec3.atLowerCornerOf(d.getNormal());
    }

    /** Follows the view ray: the drag's value from the place on its axis nearest the ray, snapped. */
    private static void followRay(ClientLevel level, LocalPlayer player) {
        Drag d = drag;
        Vec3[] ray = ray(player, 1);
        double s = AeroPanelGizmo.closestOnAxis(d.origin, d.axis, ray[0], ray[1]);
        if (Double.isNaN(s)) {
            return;
        }
        boolean coarse = AeroPanelKeys.SNAP.isDown() || AeroPanelKeys.held(AeroPanelKeys.SNAP);
        double value = AeroPanelGizmo.snap(d.start + s, coarse ? AeroPanelGizmo.COARSE_STEP : AeroPanelGizmo.FINE_STEP);
        if (value != d.value) {
            d.value = value;
            d.dirty = true;
            AeroPanelEdits.Result predicted = AeroPanelEdits.predict(level, List.of(d.op().toEdit()));
            for (AeroPanelEdits.Change change : predicted.changes()) {
                settling.put(change.pos(), Integer.MAX_VALUE);
            }
            if (level.getBlockEntity(d.marker.pos()) instanceof AeroPanelBlockEntity panel) {
                AeroPanelShape shape = panel.getShape();
                int i = d.marker.i(), j = d.marker.j();
                d.shown = d.inPlane ? (d.edgeAxis == AeroPanelEdits.EdgeAxis.U ? shape.edgeURaw(i, j) : shape.edgeVRaw(i, j)) / (double) AeroPanelShape.SCALE
                        : d.surface == AeroPanelEdits.Surface.UPPER ? shape.upper(i, j) : shape.lower(i, j);
            }
        }
    }

    private static void send(Drag d) {
        if (d.value != d.sent || d.dirty) {
            PacketDistributor.sendToServer(new AeroPanelNetwork.Edit(d.stroke, List.of(d.op())));
            d.sent = d.value;
            d.dirty = false;
        }
    }

    private static void finishDrag() {
        Drag d = drag;
        drag = null;
        if (d == null) {
            return;
        }
        send(d);
        for (Map.Entry<BlockPos, Integer> e : settling.entrySet()) {
            if (e.getValue() == Integer.MAX_VALUE) {
                e.setValue(ticks + SETTLE_TICKS);
            }
        }
    }

    /** Drops predictions once the server's data matches them, or after a while (an edit the server held back). */
    private static void settle(@Nullable ClientLevel level) {
        if (settling.isEmpty()) {
            return;
        }
        Set<BlockPos> done = new HashSet<>();
        for (Map.Entry<BlockPos, Integer> e : settling.entrySet()) {
            if (e.getValue() == Integer.MAX_VALUE) {
                continue; // the stroke is still going
            }
            if (level == null || !(level.getBlockEntity(e.getKey()) instanceof AeroPanelBlockEntity panel)) {
                done.add(e.getKey());
            } else if (panel.getData().equals(panel.getShownData()) || ticks >= e.getValue()) {
                panel.clearPrediction();
                done.add(e.getKey());
            }
        }
        done.forEach(settling::remove);
    }

    // ---- every tick ------------------------------------------------------------------------------------------

    static void onClientTick(ClientTickEvent.Post event) {
        ticks++;
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        settle(level);
        if (!isOn()) {
            return;
        }
        LocalPlayer player = minecraft.player;
        if (level == null || player == null || level.dimension() != dimension || minecraft.screen != null
                || !holdingWrench(player)) {
            leave();
            return;
        }
        if (drag == null && ticks % 10 == 0) {
            rebuild(level);
            if (!isOn()) {
                return;
            }
        }
        if (tooFar(player)) {
            leave();
            return;
        }
        if (drag != null) {
            if (minecraft.options.keyUse.isDown()) {
                followRay(level, player);
                send(drag);
            } else {
                finishDrag();
            }
        } else {
            hovered = pick(level, player, 1);
            while (AeroPanelKeys.UNDO.consumeClick()) {
                PacketDistributor.sendToServer(new AeroPanelNetwork.History(false));
                quietUntil = ticks + 40;
            }
            while (AeroPanelKeys.REDO.consumeClick()) {
                PacketDistributor.sendToServer(new AeroPanelNetwork.History(true));
                quietUntil = ticks + 40;
            }
        }
        if (drag != null || ticks >= quietUntil) {
            minecraft.gui.setOverlayMessage(hint(), false);
        }
    }

    private static boolean tooFar(LocalPlayer player) {
        Vec3 eye = ray(player, 1)[0];
        double limit = player.blockInteractionRange() + LEAVE_BEYOND_REACH;
        for (BlockPos p : group) {
            if (Vec3.atCenterOf(p).distanceToSqr(eye) <= limit * limit) {
                return false;
            }
        }
        return true;
    }

    /** The action bar line: the value being dragged, or what the keys do. */
    static Component hint() {
        Drag d = drag;
        if (d != null) {
            String what = d.inPlane ? "Edge " + d.edgeAxis.name().toLowerCase(Locale.ROOT)
                    : d.lock ? "Height (both surfaces)" : d.surface == AeroPanelEdits.Surface.UPPER ? "Upper surface" : "Lower surface";
            String held = Math.abs(d.shown - d.value) > 1.5 / AeroPanelShape.SCALE ? " · held at a limit" : "";
            return Component.literal(String.format(Locale.ROOT, "%s: %+.4f blocks (%+.2f px)%s", what, d.shown, d.shown * 16, held));
        }
        String keys = String.format(Locale.ROOT, "Hold right-click on a point to drag · %s: one surface · %s: in the plane · %s: snap · %s / %s: undo / redo",
                AeroPanelKeys.ONE_SURFACE.getTranslatedKeyMessage().getString(), AeroPanelKeys.IN_PLANE.getTranslatedKeyMessage().getString(),
                AeroPanelKeys.SNAP.getTranslatedKeyMessage().getString(), AeroPanelKeys.UNDO.getTranslatedKeyMessage().getString(),
                AeroPanelKeys.REDO.getTranslatedKeyMessage().getString());
        return Component.literal(keys);
    }

    static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        drag = null;
        root = null;
        dimension = null;
        group = List.of();
        markers = List.of();
        hovered = null;
        settling.clear();
    }
}
