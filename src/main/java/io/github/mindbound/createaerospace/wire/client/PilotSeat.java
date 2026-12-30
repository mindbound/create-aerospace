package io.github.mindbound.createaerospace.wire.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.mccastle91.createcontrolling.client.AnalogDragScreen;
import dev.mccastle91.createcontrolling.client.HeldDrag;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.mixinhelpers.camera.camera_rotation.EntitySubLevelRotationHelper;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.PilotHands;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.Map;

/**
 * The player as a pilot: with a stick in hand the mouse moves it instead of the view, with pedals the keys for left and right push them. What is in hand
 * the server says ({@link WireNetwork.Hold}).
 */
public final class PilotSeat {

    private PilotSeat() {}

    /** How far the mouse has to go for the whole way of the stick: as far as for so many degrees of view. */
    private static final double FULL = 30;
    /** The sensitivity at which vanilla turns the view by nothing. */
    private static final double NO_TURN = -1 / 3.0;

    /** Held: the mouse looks around, clicks do what they always do, and the stick stays. */
    static final KeyMapping LOOK = new KeyMapping("key.create_aerospace.look_around", new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return isFlying();
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    }, KeyModifier.NONE, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_SHIFT, AeroPanelKeys.CATEGORY);

    private static final Map<Device, BlockPos> HELD = new EnumMap<>(Device.class);
    private static @Nullable ClientLevel level; // where they are
    private static final PilotHands HANDS = new PilotHands();
    private static boolean toTell; // what the pilot can do, once all that was taken is known
    private static boolean swings, looked; // the view, to straight ahead; whether it was free a moment ago
    private static int still; // ticks since the mouse was last asked
    private static int ticks; // to tell the server where each is at least twice a second, whatever the other one does
    private static boolean useDown, attackDown; // whether a key has been down since the last tick ended: a click then is a repeat
    private static boolean useOver, sneakOver; // it let go, or was held for something else: nothing to anyone until it was up

    public static boolean isFlying() {
        return !HELD.isEmpty();
    }

    // The key as it is: a mapping whose context is off isn't told when its key comes up, and stays down after a screen was closed with it.
    private static boolean looks() {
        return HeldDrag.active() || AeroPanelKeys.held(LOOK) || LOOK.getKey().getType() != InputConstants.Type.KEYSYM && LOOK.isDown();
    }

    // ---- taking and letting go ------------------------------------------------------------------------------------

    public static void hold(WireNetwork.Hold what) {
        LocalPlayer player = Minecraft.getInstance().player;
        Device d = what.stick() ? Device.STICK : Device.PEDALS;
        if (!what.yours()) {
            if (what.at().equals(HELD.get(d))) {
                drop(d, false);
            }
            return;
        }
        if (player == null || what.at().equals(HELD.get(d)) && level == player.clientLevel) {
            return;
        }
        if (level != player.clientLevel) {
            HELD.clear();
            level = player.clientLevel;
        }
        toTell |= !isFlying() || HELD.containsKey(d);
        if (!isFlying()) {
            LOOK.setDown(false); // a mouse button's, for the same reason
        }
        drop(d, true); // another one of its kind
        HELD.put(d, what.at());
        if (d == Device.STICK) {
            HANDS.center();
            swings = true;
            still = 0;
        } else {
            HANDS.rest();
        }
        if (Controls.at(level, what.at()) instanceof Controls c) {
            c.take(d, player);
        }
    }

    private static void drop(Device d, boolean tell) {
        BlockPos at = HELD.remove(d);
        if (at == null) {
            return;
        }
        if (tell) {
            PacketDistributor.sendToServer(new WireNetwork.Steer(at, d == Device.STICK, false, 0, 0));
        }
        if (level != null && Controls.at(level, at) instanceof Controls c) {
            c.letGo(d);
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (!isFlying() && player != null && !toTell) {
            player.displayClientMessage(Component.translatable("create_aerospace.controls.let_go"), true);
        }
    }

    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        useDown = mc.options.keyUse.isDown();
        attackDown = mc.options.keyAttack.isDown();
        useOver &= useDown;
        if (!isFlying()) {
            level = null; // or a world that was left stays in memory
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        LocalPlayer player = mc.player;
        if (player == null || mc.level != level) { // the server knows
            HELD.clear();
            level = null;
            return;
        }
        for (Device d : Device.values()) { // taken off its block
            if (HELD.get(d) instanceof BlockPos at && !(Controls.at(level, at) instanceof Controls c && c.has(d))) {
                drop(d, true);
            }
        }
        if (toTell && isFlying()) {
            boolean stick = HELD.containsKey(Device.STICK);
            player.displayClientMessage(Component.translatable("create_aerospace.controls." + (stick ? "stick" : "pedals"), LOOK.getTranslatedKeyMessage(),
                    mc.options.keyAttack.getTranslatedKeyMessage(), mc.options.keyUse.getTranslatedKeyMessage(), mc.options.keyLeft.getTranslatedKeyMessage(), mc.options.keyRight.getTranslatedKeyMessage()), true);
        }
        toTell = false;
        if (mc.screen instanceof AnalogDragScreen) { // a lever's, in a window of its own
            still = 0;
        } else if (mc.screen != null || ++still > 10) { // the hands are elsewhere: a screen, another window, another mod's controls that took the mouse
            HANDS.center();
        }
        boolean due = ++ticks % 10 == 0;
        for (Map.Entry<Device, BlockPos> e : HELD.entrySet()) {
            boolean stick = e.getKey() == Device.STICK;
            float right = stick ? HANDS.roll() : HANDS.yaw(), back = stick ? HANDS.pitch() : 0;
            if (Controls.at(level, e.getValue()) instanceof Controls c && !player.getUUID().equals(c.pilot(e.getKey()))) {
                c.take(e.getKey(), player); // its block was sent anew
            }
            if (Controls.at(level, e.getValue()) instanceof Controls c && (c.steer(e.getKey(), player, right, back) || due)) {
                PacketDistributor.sendToServer(new WireNetwork.Steer(e.getValue(), stick, true, right, back));
            }
        }
    }

    // ---- the mouse, the keys and the clicks ------------------------------------------------------------------------

    /** Once a frame while the mouse is the game's, before vanilla turns the view by it. */
    static void onTurn(CalculatePlayerTurnEvent event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        useDown &= mc.options.keyUse.isDown(); // up between two ticks: the second click of a quick two is one of its own
        attackDown &= mc.options.keyAttack.isDown();
        if (player == null || !(HELD.get(Device.STICK) instanceof BlockPos at)) {
            return;
        }
        still = 0;
        boolean looks = looks(), back = !looks && looked && mc.options.getCameraType().isFirstPerson();
        swings = !looks && swings || back;
        looked = looks;
        if (looks) {
            return;
        }
        double s = event.getMouseSensitivity() * 0.6 + 0.2, way = s * s * s * 8 * 0.15 / FULL; // as vanilla's MouseHandler and Entity turn the view
        HANDS.move(mc.mouseHandler.getXVelocity() * way, mc.mouseHandler.getYVelocity() * way); // toward the pilot is back, whatever Invert Mouse says
        event.setMouseSensitivity(NO_TURN);
        event.setCinematicCameraEnabled(false);
        if (swings && level != null && Controls.at(level, at) instanceof Controls c && c.has(Device.STICK)) {
            swings = swing(player, c, back, 1 - Math.exp(-0.5 * mc.getTimer().getRealtimeDeltaTicks()));
        }
    }

    // Turns the view a part of the way to where the stick points, as far up or down from it as the pilot left it ({@code back}: just now). False: it is there.
    private static boolean swing(LocalPlayer player, Controls c, boolean back, double part) {
        ClientSubLevel craft = Sable.HELPER.getContainingClient(c.getBlockPos());
        Vec3 ahead = Vec3.atLowerCornerOf(c.ahead(Wires.ROLL).getNormal());
        if (craft != null) {
            ahead = craft.renderPose().transformNormal(ahead);
        }
        // seated on a craft the view's angles are the craft's, for one who stands the world's: Sable turns the view by this
        Quaterniond turned = EntitySubLevelRotationHelper.getEntityOrientation(player, l -> ((ClientSubLevel) l).renderPose(), 1, EntitySubLevelRotationHelper.Type.CAMERA);
        if (turned != null) {
            ahead = JOMLConversion.toMojang(turned.transformInverse(JOMLConversion.toJOML(ahead)));
        }
        double yaw = Mth.wrapDegrees(Math.toDegrees(Mth.atan2(-ahead.x, ahead.z)) - player.getYRot()), level = Math.toDegrees(-Math.asin(Mth.clamp(ahead.y, -1, 1))), now = player.getXRot() - level;
        if (back) {
            HANDS.looked(now, yaw);
        }
        double pitch = Mth.clamp(level + HANDS.tilt(), -90, 90) - player.getXRot(); // no view goes beyond
        boolean there = Math.abs(yaw) + Math.abs(pitch) < 0.5;
        player.turn(yaw * (there ? 1 : part) / 0.15, pitch * (there ? 1 : part) / 0.15);
        return !there;
    }

    /** Before anyone else reads the keys. */
    static void onMovementInput(MovementInputUpdateEvent event) {
        Input input = event.getInput();
        sneakOver = input.shiftKeyDown && (sneakOver || isFlying());
        if (sneakOver) { // or it would throw the pilot off the seat
            input.shiftKeyDown = false;
        }
        if (HELD.containsKey(Device.PEDALS)) {
            HANDS.push(input.left, input.right);
            input.left = input.right = false;
            input.leftImpulse = 0;
        }
    }

    /** Before anyone else takes the click. */
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        boolean use = event.isUseItem(), stick = HELD.containsKey(Device.STICK);
        if (use ? useOver : event.isAttack() && stick && !looks()) {
            if (!use) {
                if (!attackDown) {
                    HANDS.center();
                }
                event.getKeyMapping().setDown(false); // a gun in hand asks the key, not this event
            }
        } else if (use && isFlying() && !looks()) {
            if (!useDown) {
                for (Device d : Device.values()) {
                    drop(d, true);
                }
                useOver = true;
            }
        } else {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    /** When nobody else wanted the click: a blow at a console, which in creative takes the whole block out of a craft in flight. */
    static void onBlow(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isAttack() && isFlying() && level != null && Minecraft.getInstance().hitResult instanceof BlockHitResult hit && (level.getBlockState(hit.getBlockPos()).getBlock() instanceof PanelBlock || CellBlock.isCell(level.getBlockState(hit.getBlockPos())))) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    // ---- what is shown ---------------------------------------------------------------------------------------------

    /** Beside the hotbar: where the stick is in its square, and the pedals under it. An axis in the middle has its line lit. */
    static void draw(GuiGraphics gui, DeltaTracker delta) {
        if (!isFlying() || Minecraft.getInstance().options.hideGui) {
            return;
        }
        int half = 14, cx = gui.guiWidth() / 2 + 122 + half, cy = gui.guiHeight() - 12 - half, quiet = 0x80FFFFFF, lit = 0xFF7CDB8A; // clear of a left-handed player's offhand slot
        if (HELD.containsKey(Device.STICK)) {
            gui.fill(cx - half, cy - half, cx + half + 1, cy + half + 1, 0x80000000);
            gui.fill(cx, cy - half, cx + 1, cy + half + 1, HANDS.roll() == 0 ? lit : quiet);
            gui.fill(cx - half, cy, cx + half + 1, cy + 1, HANDS.pitch() == 0 ? lit : quiet);
            int px = cx + (int) Math.round(HANDS.x() * (half - 1)), py = cy + (int) Math.round(HANDS.y() * (half - 1));
            gui.fill(px - 1, py - 1, px + 2, py + 2, 0xFFFFFFFF);
        }
        if (HELD.containsKey(Device.PEDALS)) {
            int top = cy + half + 3, p = cx + Math.round(HANDS.yaw() * (half - 1));
            gui.fill(cx - half, top, cx + half + 1, top + 5, 0x80000000);
            gui.fill(cx, top, cx + 1, top + 5, HANDS.yaw() == 0 ? lit : quiet);
            gui.fill(p - 1, top + 1, p + 2, top + 4, 0xFFFFFFFF);
        }
    }
}
