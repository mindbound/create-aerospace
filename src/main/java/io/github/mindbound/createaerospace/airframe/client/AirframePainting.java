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
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import io.github.mindbound.createaerospace.rigging.client.Rigging;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Function;
import io.github.mindbound.createaerospace.wire.client.PilotSeat;
import io.github.mindbound.createaerospace.wire.client.WirePicking;
import io.github.mindbound.createaerospace.wire.client.WireRenderer;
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
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * A body's skin under the crosshair, and what a click does to it: with the Rigging Tool in the main hand what its wheel says, with it in the off hand an empty main hand opens and closes the
 * nearest panel, and a block is what it is made of then. Without the tool every click goes through the skin, to what is behind it. What a click will change is worked out once a frame, as a
 * flying craft is drawn, and lit.
 */
public final class AirframePainting {

    private AirframePainting() {}

    /** No skin is further from its frame. */
    private static final double FAR = 12;
    /** A thin tail's skin lies this deep in the blocks of its row, which are not in its way; nor are the steps of a hull's own cells. */
    private static final double IN_ROW = 0.5;
    private static final int YELLOW = 0x50FFE040, RED = 0x50FF4040;

    /** What a click does; the first three to the nearest panel, open or not, the others to a body, and through what is open. */
    private enum Act { OPEN, BAYS, PAINT, SOLID, ROUND }

    /** @param one which of its frame's sides, {@code place} what shows there */
    private record Lit(AirframeBlockEntity frame, boolean one, Cover.Place place) {}

    private static @Nullable Lit lit;
    private static boolean held; // since a click that must not be repeated: the game does so every 4 ticks while the key is down

    /** Whether a panel is under the crosshair of someone whose hands are for the skin. */
    public static boolean isAtPanel() {
        return lit != null && act() != null;
    }

    private static @Nullable Act act() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.screen != null || !player.mayBuild() || AeroPanelKeys.isShaping() || PilotSeat.isFlying()) {
            return null;
        }
        ItemStack main = player.getMainHandItem();
        if (RiggingTool.isTool(main)) {
            return switch (Rigging.now()) {
                case OPEN_CLOSE -> Act.OPEN;
                case EVERY_BAY -> Act.BAYS;
                case PAINT -> Act.PAINT;
                case SOLID_LIGHT -> Act.SOLID;
                case ROUND_HOOP -> Act.ROUND;
                case null, default -> null;
            };
        }
        return !RiggingTool.isTool(player.getOffhandItem()) ? null : main.isEmpty() ? Act.OPEN
                : main.getItem() instanceof BlockItem && !main.has(DataComponents.FOOD) || AirframeNetwork.paints(player) ? Act.PAINT : null; // carrots are to be eaten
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

    /** @param open whether what is open counts, or the view goes on through it */
    private static @Nullable Lit pick(ClientLevel level, LocalPlayer player, float partialTick, boolean open) {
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
                    if (t < most && (open || !panel(new Lit(f, p.one(), p.place())).open())) { // not NaN
                        most = t;
                        found = new Lit(f, p.one(), p.place());
                    }
                }
            }
        }
        return found;
    }

    /** The frame whose skin is under the crosshair, or that of the row's block there: a spacer's too, as under a cover one can't tell them apart. */
    public static @Nullable AirframeBlockEntity frameAt() {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level == null || player == null) {
            return null;
        }
        Lit at = pick(level, player, minecraft.getTimer().getGameTimeDeltaPartialTick(false), false);
        return at != null ? at.frame : hit() instanceof BlockPos p && AirframeRow.isOfRow(level.getBlockState(p)) ? AirframeRow.at(level, p) : null;
    }

    private static Cover.Panel panel(Lit lit) {
        return Objects.requireNonNull(lit.frame.shown().cover()).side(lit.one).at(lit.place);
    }

    /** What the next click does to what is lit; null: it goes on. In the off hand the tool lets a torch through an open panel, and a cover on canvas to the bare frames behind it. */
    private static @Nullable Act click(LocalPlayer player) {
        Act act = act();
        if (act == null || lit == null || act != Act.ROUND && lit.frame.shown().cover() == null) {
            return null;
        }
        return act != Act.PAINT || RiggingTool.isTool(player.getMainHandItem()) || (!AirframeNetwork.paints(player) ? !panel(lit).open()
                : !player.getMainHandItem().is(AerospaceRegistry.AIRFRAME_COVER) || !panel(lit).equals(Cover.Panel.CANVAS)) ? act : null;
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
        ItemStack stack = player.getItemInHand(event.getHand());
        BlockPos hit = hit();
        if (held) {
            cancel(event);
        } else if (mainHand && click(player) instanceof Act act) {
            if (WirePicking.isRepeat()) {
                // pressed elsewhere and held: nothing is done to what the crosshair comes by
            } else if (act == Act.SOLID) {
                PacketDistributor.sendToServer(new AirframeNetwork.Switch(lit.frame.getBlockPos(), false));
                Rigging.quiet();
            } else if (act == Act.ROUND) {
                AirframePulling.round(lit.frame);
            } else if (act != Act.PAINT || AirframeNetwork.paints(player)) {
                PacketDistributor.sendToServer(new AirframeNetwork.Paint(lit.frame.getBlockPos(), AeroPanelNetwork.frameOf(lit.frame.getBlockState()), lit.one, (byte) lit.place.ordinal(), isAll(act, player), act != Act.PAINT));
            }
            player.swing(InteractionHand.MAIN_HAND);
            held = true;
            cancel(event);
        } else if (hit != null && AirframeRow.isOfRow(level.getBlockState(hit)) && (stack.is(AerospaceRegistry.AIRFRAME_COVER) || stack.is(Tags.Items.TOOLS_WRENCH) && player.isShiftKeyDown())) {
            held = true; // this one goes on; the next would take the frame out after its cover
            Rigging.quiet(); // the server says how many frames still need a cover
        } else if (mainHand && !RiggingTool.isHeld(player) && AirframeNetwork.material(player) != null
                && pick(level, player, minecraft.getTimer().getGameTimeDeltaPartialTick(false), true) instanceof Lit l && !panel(l).open() && !l.frame.isWalled()) {
            player.displayClientMessage(Component.translatable("create_aerospace.airframe.paint.how"), true); // the block goes in behind the skin
        }
    }

    private static boolean isAll(Act act, LocalPlayer player) {
        return act == Act.BAYS || player.isShiftKeyDown();
    }

    private static void cancel(InputEvent.InteractionKeyMappingTriggered event) {
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    static void onClientTick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().level == null) {
            lit = null;
        } else if (!Rigging.isQuiet() && click(Minecraft.getInstance().player) instanceof Act act) {
            Minecraft.getInstance().gui.setOverlayMessage(hint(act, lit), false);
        }
    }

    private static Component hint(Act act, Lit lit) {
        LocalPlayer player = Objects.requireNonNull(Minecraft.getInstance().player);
        ItemStack with = RiggingTool.other(player);
        boolean end = AirframeRow.across(lit.frame, lit.one) == null; // an end's panel is in no other bay
        String what = switch (act) {
            case OPEN -> (panel(lit).open() ? "close" : "open") + (end ? ".end" : "");
            case BAYS -> (panel(lit).open() ? "close" : "open") + (end ? ".end" : ".bays");
            case PAINT -> with.isEmpty() ? "empty" : !AirframeNetwork.paints(player) ? "full" : with.is(AerospaceRegistry.AIRFRAME_COVER) ? "canvas" : "with";
            case SOLID -> lit.frame.isWalled() ? "light" : "solid";
            case ROUND -> "round";
        };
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
        Act now = act();
        lit = now == null ? null : pick(level, player, event.getPartialTick().getGameTimeDeltaPartialTick(false), now.ordinal() <= Act.PAINT.ordinal());
        if (lit == null && now == Act.ROUND && frameAt() instanceof AirframeBlockEntity bare) {
            lit = new Lit(bare, true, Cover.Place.values()[0]); // no panel, but the row's own block
        }
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        Matrix4f matrix = event.getPoseStack().last().pose();
        if (click(player) instanceof Act act) {
            VertexConsumer to = buffers.getBuffer(RenderType.debugQuads());
            if (act == Act.SOLID || act == Act.ROUND) {
                for (AirframeBlockEntity f : act == Act.SOLID ? AirframeRow.body(lit.frame) : AirframePulling.rounded(lit.frame)) {
                    if (f.drawn() instanceof Look look && f.shown().cover() != null) {
                        Skins.of(look).stream().filter(p -> !panel(new Lit(f, p.one(), p.place())).open()).forEach(p -> fill(to, matrix, camera, f.getBlockPos(), polygon(look, p), YELLOW));
                    } else {
                        box(to, matrix, camera, f.getBlockPos(), YELLOW);
                    }
                }
            } else {
                boolean useless = act == Act.PAINT && !AirframeNetwork.paints(player);
                AirframeRow.Across across = AirframeRow.across(lit.frame, lit.one);
                Lit half = across == null ? lit : new Lit(across.frame(), across.one(), across.mirrored() ? lit.place.mirrored() : lit.place); // the panel's other one
                AirframeNetwork.painted(player, lit.frame, lit.one, lit.place, isAll(act, player) && !useless, act != Act.PAINT).forEach((f, after) -> {
                    if (f.drawn() instanceof Look look && f.getData().cover() instanceof Cover c) {
                        for (Skins.Piece p : Skins.of(look)) {
                            Lit piece = new Lit(f, p.one(), p.place());
                            if (piece.equals(lit) || piece.equals(half) || !useless && !c.side(p.one()).at(p.place()).equals(after.cover().side(p.one()).at(p.place()))) {
                                fill(to, matrix, camera, f.getBlockPos(), polygon(look, p), useless ? RED : YELLOW);
                            }
                        }
                    }
                });
            }
            buffers.endBatch(RenderType.debugQuads());
        } else if (minecraft.screen == null && !AeroPanelKeys.isShaping() && (Rigging.now() == Function.PULL_POINTS ? frameAt() : player.getMainHandItem().is(Tags.Items.TOOLS_WRENCH) && hit() instanceof BlockPos p && AirframeRow.isOfRow(level.getBlockState(p))
                ? AirframeRow.at(level, p) : null) instanceof AirframeBlockEntity first && first.getData().cover() != null) {
            BlockPos hit = hit() instanceof BlockPos p && AirframeRow.isOfRow(level.getBlockState(p)) ? p : null;
            for (RenderType type : List.of(WireRenderer.BEHIND, RenderType.debugQuads())) { // the row can't be seen: which block the crosshair is on, and where the frames are, also what would come through the skin
                VertexConsumer to = buffers.getBuffer(type);
                if (hit != null && (type == WireRenderer.BEHIND || AirframeBlockEntity.isHidden(hit))) {
                    box(to, matrix, camera, hit, 0x60FFFFFF);
                }
                AirframeRow.body(first).stream().filter(f -> type == WireRenderer.BEHIND || f.drawn() instanceof Look l && !l.showsCube()).forEach(f -> box(to, matrix, camera, f.getBlockPos(), 0x60FFE040));
                buffers.endBatch(type);
            }
        }
    }

    private static List<Vec3> polygon(Look look, Skins.Piece p) {
        return p.sheet().polygon().stream().map(q -> out(look, p.sheet().at(q[0], q[1]))).toList();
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
        if (Minecraft.getInstance().player instanceof LocalPlayer player && click(player) != null) {
            event.setCanceled(true);
        }
    }
}
