package io.github.mindbound.createaerospace.wire.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.cockpit.Link;
import io.github.mindbound.createaerospace.wire.FittingItem;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlock;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.SpoolBlockEntity;
import io.github.mindbound.createaerospace.wire.WireKeeper;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.WirePath;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Which wire is under the crosshair with a wrench in hand, also inside a wing: a click hides or shows it, sneaking it takes it off. A bearing is found only
 * while sneaking, as only that does anything to it. What is lit is worked out once a frame, and a click is for what was lit.
 */
public final class WirePicking {

    private WirePicking() {}

    /** How near the line of sight must pass, in blocks and for each block of distance; a bearing's collar is thicker. */
    private static final double NEAR = 0.1, NEAR_FAR = 0.02, NEAR_BEARING = 0.13;
    /** How far behind a wing's skin (or a plate of fittings) a wire is still found, along the line of sight. */
    private static final double INSIDE = 1.5;

    /** @param wire null: the panel's bearing */
    record Lit(WireKeeper keeper, Wires.@Nullable Wire wire) {}

    private static @Nullable Lit lit;
    private static int told; // the tick the hint was last shown in
    private static boolean held; // a click of ours: vanilla repeats it every 4 ticks while the key is down
    private static boolean down; // whether the key has been down since the last tick ended: the next click is such a repeat

    /** Whether a use click is the game's own repeat, with the key still down since the last one. */
    public static boolean isRepeat() {
        return down;
    }

    static @Nullable Lit lit() {
        return lit;
    }

    static boolean hasWrench(@Nullable LocalPlayer player) {
        return player != null && player.getMainHandItem().is(Tags.Items.TOOLS_WRENCH);
    }

    /** The control wire in hand, the main one's first; empty: none. */
    static ItemStack wireInHand(LocalPlayer player) {
        return player.getMainHandItem().is(AerospaceRegistry.CONTROL_WIRE) ? player.getMainHandItem()
                : player.getOffhandItem().is(AerospaceRegistry.CONTROL_WIRE) ? player.getOffhandItem() : ItemStack.EMPTY;
    }

    /** Whether the player holds something that wires are laid or changed with: then all of them show. */
    static boolean looks(@Nullable LocalPlayer player) {
        return player != null && (hasWrench(player) || player.getMainHandItem().is(AerospaceRegistry.SPOOL_ITEM) || player.getMainHandItem().getItem() instanceof FittingItem
                || player.getMainHandItem().is(AerospaceRegistry.WIRE_BEARING) || !wireInHand(player).isEmpty());
    }

    static @Nullable BlockHitResult blockHit() {
        return Minecraft.getInstance().hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    /** Once a frame, before the wires are drawn. */
    static void update(ClientLevel level, float partialTick) {
        down &= Minecraft.getInstance().options.keyUse.isDown(); // up between two ticks: the second click of a quick two is one of its own
        Lit before = lit;
        // where a craft is drawn, not where its tick ends: the view and the distance to what is in front ask Sable for its pose
        LevelPoseProviderExtension poses = (LevelPoseProviderExtension) level;
        poses.sable$pushPoseSupplier(craft -> ((ClientSubLevel) craft).renderPose());
        try {
            lit = pick(level, partialTick);
        } finally {
            poses.sable$popPoseSupplier();
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (lit != null && player != null && (before == null || before.keeper != lit.keeper || !Objects.equals(before.wire, lit.wire) || player.tickCount % 40 == 0 && player.tickCount != told)) {
            told = player.tickCount;
            player.displayClientMessage(name(level, lit), true);
        }
    }

    private static @Nullable Lit pick(ClientLevel level, float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!hasWrench(player) || !player.mayBuild() || AeroPanelKeys.isShaping() || Minecraft.getInstance().screen != null) {
            return null;
        }
        Vec3 eye = Sable.HELPER.getEyePositionInterpolated(player, partialTick), look = player.getViewVector(partialTick);
        BlockHitResult hit = blockHit();
        double front = Double.MAX_VALUE; // what is in front of a wire hides it, but for the wing it runs in
        boolean through = false;
        if (hit != null) {
            BlockEntity at = level.getBlockEntity(hit.getBlockPos());
            if (at instanceof FittingsBlockEntity f && f.partAt(FittingsBlock.tileAt(f.getBlockState(), hit)) != Wires.NONE) {
                return null; // the click is that part's
            } else if (at instanceof SpoolBlockEntity) {
                return null; // or the strands on its drum would keep the wrench off it
            }
            front = Math.sqrt(Sable.HELPER.distanceSquaredWithSubLevels(level, hit.getLocation(), eye));
            through = at instanceof AeroPanelBlockEntity || at instanceof CellBlockEntity || Controls.at(level, hit.getBlockPos()) != null;
        } else if (Minecraft.getInstance().hitResult instanceof HitResult h && h.getType() == HitResult.Type.ENTITY) {
            return null;
        }
        double reach = player.blockInteractionRange() + 1, best = Double.MAX_VALUE;
        Lit found = null;
        for (WireKeeper keeper : Wires.shown(level)) {
            ClientSubLevel craft = Sable.HELPER.getContainingClient(keeper.getBlockPos());
            Pose3dc pose = craft == null ? null : craft.renderPose();
            Vec3 from = pose == null ? eye : pose.transformPositionInverse(eye), way = pose == null ? look : pose.transformNormalInverse(look);
            if (player.isShiftKeyDown() && keeper instanceof AeroPanelBlockEntity panel) {
                Vec3 at = panel.collar().at();
                double score = score(WirePath.pass(from, way, at, at), NEAR_BEARING, reach, front, through);
                if (score < best) { // before the wires that end there
                    best = score;
                    found = new Lit(panel, null);
                }
            }
            for (Wires.Wire wire : keeper.wires()) {
                WirePath path = WirePath.of(level, keeper, wire);
                for (int k = 0; k + 1 < path.places().size(); k++) {
                    Vec3 a = path.places().get(k), b = path.places().get(k + 1), ra = path.red().get(k), rb = path.red().get(k + 1);
                    // by its strands: at a drum they are half a block apart
                    double score = 1 + Math.min(score(WirePath.pass(from, way, a.add(ra), b.add(rb)), NEAR, reach, front, through),
                            score(WirePath.pass(from, way, a.subtract(ra), b.subtract(rb)), NEAR, reach, front, through));
                    if (score < best) {
                        best = score;
                        found = new Lit(keeper, wire);
                    }
                }
            }
        }
        return found;
    }

    // The less the better: in the open before behind something, then the nearer to the middle of the view.
    private static double score(double[] pass, double near, double reach, double front, boolean through) {
        boolean open = pass[1] < front + 0.1;
        return pass[0] > Math.max(near, NEAR_FAR * pass[1]) || pass[1] > reach || !open && !(through && pass[1] < front + INSIDE) ? Double.MAX_VALUE : (open ? 0 : 10) + pass[0] / Math.max(pass[1], 0.1);
    }

    /** Whether the bearing at one of its ends is on no flap: it turns nothing there. */
    static boolean isLoose(ClientLevel level, WireKeeper keeper, Wires.Wire wire) {
        return keeper instanceof AeroPanelBlockEntity panel && (panel.collar().loose() || wire.end().part() == Wires.BEARING && level.getBlockEntity(panel.fromHere(wire.end()).pos()) instanceof AeroPanelBlockEntity far
                && far.hasBearing() && far.collar().loose());
    }

    private static Component name(ClientLevel level, Lit l) {
        String key = "create_aerospace.wire.lit.";
        if (l.wire == null) {
            return Component.translatable(key + (l.keeper instanceof AeroPanelBlockEntity panel && panel.collar().loose() ? "bearing.loose" : "bearing"));
        }
        String state = Wires.isCut(level, l.keeper, l.wire) ? "cut" : isLoose(level, l.keeper, l.wire) ? "loose" : Wires.isCrossed(level, l.keeper, l.wire) ? "crossed" : "plain";
        return Component.translatable(key + Wires.name(l.wire.end()), Component.translatable(key + state), Component.translatable(key + (l.wire.hidden() ? "show" : "hide")));
    }

    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!event.isUseItem() || event.isCanceled() || player == null || AeroPanelKeys.isShaping()) {
            return;
        }
        if (down && event.getHand() == InteractionHand.MAIN_HAND && blockHit() instanceof BlockHitResult hit && FittingsBlock.isSwitched(player.level(), player, hit)) {
            event.setCanceled(true); // or a slow click switches a servo there and back, and one on a button that slips off it, or one that just put the servo there, switches it
            event.setSwingHand(false);
            return;
        }
        ItemStack stack = player.getItemInHand(event.getHand());
        // only where the wire's click does something, or a miss would stop what the main hand does while the key is down
        boolean lays = stack.is(AerospaceRegistry.CONTROL_WIRE) && (player.isShiftKeyDown() ? stack.has(AerospaceRegistry.LAYING)
                : blockHit() instanceof BlockHitResult hit && (Controls.at(player.level(), hit.getBlockPos()) != null
                || player.level().getBlockEntity(hit.getBlockPos()) instanceof WireKeeper || event.getHand() == InteractionHand.MAIN_HAND && Link.takes(player, hit)));
        if (lit != null || held && event.getHand() == InteractionHand.MAIN_HAND) { // held, the off hand is asked only within the click that set it
            if (!held && event.getHand() == InteractionHand.MAIN_HAND) {
                boolean take = player.isShiftKeyDown();
                PacketDistributor.sendToServer(new WireNetwork.Edit(lit.keeper.getBlockPos(), Optional.ofNullable(lit.wire).map(Wires.Wire::end), take ? Wires.Change.TAKE : Wires.Change.HIDE));
                player.swing(InteractionHand.MAIN_HAND);
                held = true;
            }
            event.setCanceled(true);
            event.setSwingHand(false);
        } else if (lays) {
            held = true; // this one goes on, the next only once the key was up
        }
    }

    static void onClientTick(ClientTickEvent.Post event) {
        down = Minecraft.getInstance().options.keyUse.isDown();
        held &= down;
        if (Minecraft.getInstance().level == null) {
            lit = null; // or it would keep the world that was left
        }
    }

    /** The part looked at has the outline, or the tile one would be put on; a lit wire takes it away. */
    static void onHighlight(RenderHighlightEvent.Block event) {
        ClientLevel level = Minecraft.getInstance().level;
        LocalPlayer player = Minecraft.getInstance().player;
        if (lit != null) {
            event.setCanceled(true);
            return;
        }
        BlockHitResult hit = event.getTarget();
        BlockPos pos = hit.getBlockPos();
        if (level == null || player == null || !(level.getBlockEntity(pos) instanceof FittingsBlockEntity f)) {
            return;
        }
        BlockState state = f.getBlockState();
        int tile = FittingsBlock.tileAt(state, hit), part = f.partAt(tile);
        ItemStack stack = player.getMainHandItem();
        if (part == Wires.NONE && !(stack.getItem() instanceof FittingItem)) {
            return;
        }
        AABB box = f.box(part == Wires.NONE ? tile : part);
        Vec3 at = Vec3.atLowerCornerOf(pos).subtract(event.getCamera().getPosition());
        VertexConsumer lines = event.getMultiBufferSource().getBuffer(RenderType.lines());
        LevelRenderer.renderLineBox(event.getPoseStack(), lines, box.move(at), 0, 0, 0, 0.4f);
        event.setCanceled(true);
    }
}
