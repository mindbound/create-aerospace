package io.github.mindbound.createaerospace.airframe.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Skins;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.wire.client.PilotSeat;
import io.github.mindbound.createaerospace.wire.client.WireRenderer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * A body's skin under the crosshair. With a wrench in the off hand a click is the nearest panel's, open or not: an empty main hand opens and closes it, a block is what it is
 * made of then. Without one every click goes through the skin, to what is behind it. What a click will change is worked out once a frame, as a flying craft is drawn, and lit.
 */
public final class AirframePainting {

    private AirframePainting() {}

    /** No skin is further from its frame. */
    private static final double FAR = 12;
    /** A thin tail's skin lies this deep in the blocks of its row, which are not in its way; nor are the steps of a hull's own cells. */
    private static final double IN_ROW = 0.5;

    /** @param one which of its frame's sides, {@code place} what shows there */
    private record Lit(AirframeBlockEntity frame, boolean one, Cover.Place place) {}

    private static @Nullable Lit lit;
    private static boolean held; // since a click that must not be repeated: the game does so every 4 ticks while the key is down
    private static int ticks, quietUntil; // as the pulling mode's
    private static final boolean[] DOWN = new boolean[2]; // the keys for solid and for the look, a tick ago

    /** Whether a panel is under the crosshair of someone whose hands are for the skin. */
    public static boolean isAtPanel() {
        return lit != null && isOn();
    }

    /** Whether the hands are for the skin. */
    private static boolean isOn() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        return player != null && minecraft.screen == null && player.mayBuild() && player.getOffhandItem().is(Tags.Items.TOOLS_WRENCH) && !AeroPanelKeys.isShaping() && !PilotSeat.isFlying()
                && (player.getMainHandItem().getItem() instanceof BlockItem && !player.getMainHandItem().has(DataComponents.FOOD) || AirframeNetwork.paints(player)); // carrots are to be eaten
    }

    // ---- the crosshair -----------------------------------------------------------------------------------------------

    private static @Nullable Pose3dc pose(BlockPos pos) {
        ClientSubLevel craft = Sable.HELPER.getContainingClient(pos);
        return craft == null ? null : craft.renderPose();
    }

    private static @Nullable BlockPos hit() {
        return Minecraft.getInstance().hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK ? h.getBlockPos() : null;
    }

    /** How far off the crosshair leaves a block of a row that isn't drawn, and those behind it that aren't either; 0: this one is. */
    private static double behind(ClientLevel level, BlockPos p, Vec3 eye, Vec3 look) {
        Pose3dc pose = pose(p);
        Vec3 from = pose == null ? eye : pose.transformPositionInverse(eye), way = pose == null ? look : pose.transformNormalInverse(look);
        double out = 0;
        for (BlockPos q = p; level.getBlockEntity(q) instanceof AirframeBlockEntity f ? f.drawn() instanceof Look l && !l.showsCube() : AirframeBlockEntity.isHidden(q); q = BlockPos.containing(from.add(way.scale(out + 1e-3)))) {
            double far = new AABB(q).clip(from.add(way.scale(64)), from).map(from::distanceTo).orElse(0.0);
            if (far <= out) {
                break;
            }
            out = far;
        }
        return out;
    }

    private static @Nullable Lit pick(ClientLevel level, LocalPlayer player, float partialTick) {
        Vec3 eye = Sable.HELPER.getEyePositionInterpolated(player, partialTick), look = player.getViewVector(partialTick);
        double most = player.blockInteractionRange();
        if (Minecraft.getInstance().hitResult instanceof HitResult h && h.getType() != HitResult.Type.MISS && !(hit() instanceof BlockPos p && CellBlock.isCell(level.getBlockState(p)))) { // a cell is the skin itself
            LevelPoseProviderExtension poses = (LevelPoseProviderExtension) level; // where a craft is drawn, not where its tick ends
            poses.sable$pushPoseSupplier(craft -> ((ClientSubLevel) craft).renderPose());
            try {
                double far = Math.sqrt(Sable.HELPER.distanceSquaredWithSubLevels(level, h.getLocation(), eye));
                if (hit() instanceof BlockPos p && AirframeRow.isOfRow(level.getBlockState(p))) {
                    far = Math.max(far + IN_ROW, behind(level, p, eye, look));
                }
                most = Math.min(most, far);
            } finally {
                poses.sable$popPoseSupplier();
            }
        }
        Lit found = null;
        for (AirframeBlockEntity f : AirframeBlockEntity.covered(level)) {
            Pose3dc pose = pose(f.getBlockPos());
            Vec3 from = (pose == null ? eye : pose.transformPositionInverse(eye)).subtract(Vec3.atCenterOf(f.getBlockPos())), way = pose == null ? look : pose.transformNormalInverse(look);
            if (f.drawn() instanceof Look at && from.length() < most + FAR) {
                Vector3d e = in(at, from).add(0, 0.5, 0), w = in(at, way);
                for (Skins.Piece p : Skins.of(at)) {
                    double t = p.sheet().meet(e, w);
                    if (t < most) { // not NaN
                        most = t;
                        found = new Lit(f, p.one(), p.place());
                    }
                }
            }
        }
        return found;
    }

    private static Cover.Panel panel(Lit lit) {
        return Objects.requireNonNull(lit.frame.shown().cover()).side(lit.one).at(lit.place);
    }

    /** Whether the next click is the nearest panel's own: a torch goes in through an open one, and a cover on canvas is for the bare frames behind it. */
    private static boolean takesClick(LocalPlayer player) {
        return isAtPanel() && lit.frame.shown().cover() != null
                && (!AirframeNetwork.paints(player) ? !panel(lit).open() : !player.getMainHandItem().is(AerospaceRegistry.AIRFRAME_COVER) || !panel(lit).equals(Cover.Panel.CANVAS));
    }

    /** A direction in the level, or a place from the middle of a frame's cell, in the body's own axes. */
    private static Vector3d in(Look look, Vec3 v) {
        return new Vector3d(along(v, look.axes().u()), along(v, look.axes().facing()), along(v, look.axes().v()));
    }

    private static double along(Vec3 v, Direction d) {
        return v.x * d.getStepX() + v.y * d.getStepY() + v.z * d.getStepZ();
    }

    // ---- clicks ------------------------------------------------------------------------------------------------------

    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (!event.isUseItem() || event.isCanceled() || player == null || level == null || AeroPanelKeys.isShaping()) {
            return;
        }
        boolean mainHand = event.getHand() == InteractionHand.MAIN_HAND;
        ItemStack stack = player.getItemInHand(event.getHand()), off = player.getOffhandItem();
        BlockPos hit = hit();
        BlockState at = hit == null ? null : level.getBlockState(hit);
        if (held) {
            cancel(event);
        } else if (mainHand && takesClick(player)) {
            if (AirframeNetwork.paints(player)) {
                PacketDistributor.sendToServer(new AirframeNetwork.Paint(lit.frame.getBlockPos(), AeroPanelNetwork.frameOf(lit.frame.getBlockState()), lit.one, (byte) lit.place.ordinal(), player.isShiftKeyDown()));
                player.swing(InteractionHand.MAIN_HAND);
            }
            held = true;
            cancel(event);
        } else if (at != null && !mainHand && player.getMainHandItem().isEmpty() && stack.is(Tags.Items.TOOLS_WRENCH) && AirframeRow.isOfRow(at)) {
            cancel(event); // a miss: Create's wrench works from the off hand too, and would take a cover off, or a block out of the row
        } else if (at != null && AirframeRow.isOfRow(at) && (stack.is(AerospaceRegistry.AIRFRAME_COVER) || stack.is(Tags.Items.TOOLS_WRENCH) && player.isShiftKeyDown())) {
            held = true; // this one goes on; the next would take the frame out after its cover
            quietUntil = ticks + 40; // the server says how many frames still need a cover
        } else if (mainHand && !off.is(Tags.Items.TOOLS_WRENCH) && AirframeNetwork.material(player) != null
                && pick(level, player, minecraft.getTimer().getGameTimeDeltaPartialTick(false)) instanceof Lit l && !panel(l).open() && !l.frame.isWalled()) {
            player.displayClientMessage(Component.translatable("create_aerospace.airframe.paint.how"), true); // the block goes in behind the skin
        }
    }

    private static void cancel(InputEvent.InteractionKeyMappingTriggered event) {
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    static void onClientTick(ClientTickEvent.Post event) {
        ticks++;
        if (Minecraft.getInstance().level == null) {
            lit = null;
            return;
        }
        for (boolean redo : AeroPanelKeys.isShaping() ? new boolean[0] : new boolean[] {false, true}) { // also with the panel gone from under the crosshair since the key was pressed
            while ((redo ? AeroPanelKeys.REDO : AeroPanelKeys.UNDO).consumeClick()) {
                PacketDistributor.sendToServer(new AeroPanelNetwork.History(redo));
                quietUntil = ticks + 40;
            }
        }
        for (boolean look : new boolean[] {false, true}) {
            KeyMapping key = look ? AeroPanelKeys.THICK : AeroPanelKeys.SOLID;
            boolean pressed = false, down = AeroPanelKeys.held(key) && (key.getKeyModifier() == KeyModifier.NONE || key.getKeyModifier().isActive(null)); // no click is counted while Shift or Ctrl is down
            while (key.consumeClick()) { // the keyboard repeats a held key: that is no click either
                pressed = true;
            }
            if ((pressed || down) && !DOWN[look ? 1 : 0] && isAtPanel()) {
                PacketDistributor.sendToServer(new AirframeNetwork.Switch(lit.frame.getBlockPos(), look));
                quietUntil = ticks + 40;
            }
            DOWN[look ? 1 : 0] = down;
        }
        if (ticks >= quietUntil && takesClick(Minecraft.getInstance().player)) {
            Minecraft.getInstance().gui.setOverlayMessage(hint(lit), false);
        }
    }

    private static Component hint(Lit lit) {
        LocalPlayer player = Objects.requireNonNull(Minecraft.getInstance().player);
        ItemStack main = player.getMainHandItem();
        String what = !AirframeNetwork.paints(player) ? "full" : main.is(AerospaceRegistry.AIRFRAME_COVER) ? "canvas" : !main.isEmpty() ? "with"
                : (panel(lit).open() ? "close" : "open") + (AirframeRow.across(lit.frame, lit.one) == null ? ".end" : ""); // an end's panel is in no other bay
        return Component.translatable("create_aerospace.airframe.paint." + what, AeroPanelKeys.UNDO.getTranslatedKeyMessage());
    }

    // ---- drawn -------------------------------------------------------------------------------------------------------

    static void onRenderLevel(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        held &= minecraft.options.keyUse.isDown();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || player == null || level == null) {
            return;
        }
        lit = isOn() ? pick(level, player, event.getPartialTick().getGameTimeDeltaPartialTick(false)) : null;
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        Matrix4f matrix = event.getPoseStack().last().pose();
        if (takesClick(player)) {
            VertexConsumer to = buffers.getBuffer(RenderType.debugQuads());
            boolean paints = AirframeNetwork.paints(player);
            AirframeRow.Across across = AirframeRow.across(lit.frame, lit.one);
            Lit half = across == null ? lit : new Lit(across.frame(), across.one(), across.mirrored() ? lit.place.mirrored() : lit.place); // the panel's other one
            AirframeNetwork.painted(player, lit.frame, lit.one, lit.place, player.isShiftKeyDown() && paints).forEach((f, after) -> {
                if (f.drawn() instanceof Look look && f.getData().cover() instanceof Cover c) {
                    for (Skins.Piece p : Skins.of(look)) {
                        Lit piece = new Lit(f, p.one(), p.place());
                        if (piece.equals(lit) || piece.equals(half) || paints && !c.side(p.one()).at(p.place()).equals(after.cover().side(p.one()).at(p.place()))) {
                            fill(to, matrix, camera, f.getBlockPos(), p.sheet().polygon().stream().map(q -> out(look, p.sheet().at(q[0], q[1]))).toList(), paints ? 0x50FFE040 : 0x50FF4040);
                        }
                    }
                }
            });
            buffers.endBatch(RenderType.debugQuads());
        } else if (player.getMainHandItem().is(Tags.Items.TOOLS_WRENCH) && !AeroPanelKeys.isShaping() && hit() instanceof BlockPos hit && AirframeRow.isOfRow(level.getBlockState(hit))
                && AirframeRow.at(level, hit) instanceof AirframeBlockEntity first && first.getData().cover() != null) {
            for (RenderType type : List.of(WireRenderer.BEHIND, RenderType.debugQuads())) { // the row can't be seen: which block the wrench is on, and where the frames are, also what would come through the skin
                VertexConsumer to = buffers.getBuffer(type);
                if (type == WireRenderer.BEHIND || AirframeBlockEntity.isHidden(hit)) {
                    box(to, matrix, camera, hit, 0x60FFFFFF);
                }
                AirframeRow.body(first).stream().filter(f -> type == WireRenderer.BEHIND || f.drawn() instanceof Look l && !l.showsCube()).forEach(f -> box(to, matrix, camera, f.getBlockPos(), 0x60FFE040));
                buffers.endBatch(type);
            }
        }
    }

    /** A place in the body from the middle of its frame's cell, in the level. */
    private static Vec3 out(Look look, Vector3d p) {
        return Vec3.atLowerCornerOf(look.axes().u().getNormal()).scale(p.x).add(Vec3.atLowerCornerOf(look.axes().facing().getNormal()).scale(p.y - 0.5)).add(Vec3.atLowerCornerOf(look.axes().v().getNormal()).scale(p.z));
    }

    private static void box(VertexConsumer to, Matrix4f matrix, Vec3 camera, BlockPos pos, int color) {
        for (Direction d : Direction.values()) {
            Direction a = Direction.from3DDataValue((d.get3DDataValue() + 2) % 6), b = Direction.from3DDataValue((d.get3DDataValue() + 4) % 6);
            Vec3 n = Vec3.atLowerCornerOf(d.getNormal()).scale(0.5), x = Vec3.atLowerCornerOf(a.getNormal()).scale(0.5), y = Vec3.atLowerCornerOf(b.getNormal()).scale(0.5);
            fill(to, matrix, camera, pos, List.of(n.add(x).add(y), n.add(x).subtract(y), n.subtract(x).subtract(y), n.subtract(x).add(y)), color);
        }
    }

    // a polygon round the middle of a cell, a little nearer to the eye than what is drawn there: a hundredth of a block at least, from a seat right under the skin too
    private static void fill(VertexConsumer to, Matrix4f matrix, Vec3 camera, BlockPos pos, List<Vec3> polygon, int color) {
        Pose3dc pose = pose(pos);
        Vec3[] at = polygon.stream().map(p -> p.add(Vec3.atCenterOf(pos))).map(p -> pose == null ? p : pose.transformPosition(p)).map(p -> p.subtract(camera)).toArray(Vec3[]::new);
        Vec3 n = Vec3.ZERO; // from all corners: two of them may be in one place
        for (int i = 0; i < at.length; i++) {
            n = n.add(at[i].cross(at[(i + 1) % at.length]));
        }
        double nearer = 1 - Mth.clamp(0.01 / Math.abs(n.normalize().dot(at[0])), 0.003, 0.5);
        for (int i = 1; i + 1 < at.length; i += 2) {
            for (Vec3 p : Arrays.asList(at[0], at[i], at[i + 1], at[Math.min(i + 2, at.length - 1)])) {
                to.addVertex(matrix, (float) (p.x * nearer), (float) (p.y * nearer), (float) (p.z * nearer)).setColor(color);
            }
        }
    }

    /** The lit panel is all that shows what a click is for. */
    static void onHighlight(RenderHighlightEvent.Block event) {
        if (Minecraft.getInstance().player instanceof LocalPlayer player && takesClick(player)) {
            event.setCanceled(true);
        }
    }
}
