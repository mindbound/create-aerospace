package io.github.mindbound.createaerospace.wire.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.airframe.HiddenParts;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import io.github.mindbound.createaerospace.cockpit.Link;
import io.github.mindbound.createaerospace.rigging.client.Rigging;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Function;
import io.github.mindbound.createaerospace.wire.FittingItem;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlock;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which wire is under the crosshair while the Rigging Tool is for wires, also inside a wing or a hull, and what a click does to it: hides or shows it, or its whole network, or takes it off.
 * Hooks and servos are hidden and taken off one by one, and bearings taken off, too; other mods' blocks near a body are hidden. What is lit is worked out once a frame, and a click is for what was lit. Here too: which wires and parts
 * are drawn, and in which color.
 */
public final class WirePicking {

    private WirePicking() {}

    /** How near the line of sight must pass, in blocks and for each block of distance; a bearing's collar is thicker. */
    private static final double NEAR = 0.1, NEAR_FAR = 0.02, NEAR_BEARING = 0.13;
    /** For one network after the other, apart from each other and from what is cut or lit, also for who tells red from green badly; the first three for roll, pitch and yaw. */
    private static final int[] COLORS = {0xFF26FFD4, 0xFFCC1FCC, 0xFF267DFF, 0xFFFF8CBA, 0xFF369971, 0xFFCC411F, 0xFF59BDFF};

    /** @param at what keeps the wire, or holds the part; null: another mod's block; @param wire null: a part, {@link Wires#BEARING}, a hook or a servo; @param hidden of another mod's block */
    record Lit(@Nullable BlockEntity at, Wires.@Nullable Wire wire, int part, BlockPos pos, boolean hidden) {
        Lit(BlockEntity at, Wires.@Nullable Wire wire, int part) {
            this(at, wire, part, at.getBlockPos(), false);
        }
    }

    private static @Nullable Lit lit;
    private static int told; // the tick the hint was last shown in
    private static boolean held; // a click of ours: vanilla repeats it every 4 ticks while the key is down
    private static Map<Wires.Kept, Wires.Spot> networks = Map.of(); // as of this tick, while they are shown; by wires without their marks, which change between two ticks
    private static Map<Wires.Spot, Integer> colors = new HashMap<>(); // asked for no network, too, which Map.of() doesn't bear
    private static Set<Wires.Spot> stowed = Set.of(); // the parts all of whose wires are put away with their networks
    private static boolean down; // whether the key has been down since the last tick ended: the next click is such a repeat

    /** Whether a use click is the game's own repeat, with the key still down since the last one. */
    public static boolean isRepeat() {
        return down;
    }

    static @Nullable Lit lit() {
        return lit;
    }

    /** Whether a click is for a wire: it lights up, or the whole of its network. */
    static boolean isLit(WireKeeper keeper, Wires.Wire wire) {
        return lit != null && lit.wire != null && (lit.at == keeper && wire.equals(lit.wire) || Rigging.now() == Function.NETWORK && network(keeper, wire) instanceof Wires.Spot net && net.equals(network((WireKeeper) lit.at, lit.wire)));
    }

    private static Wires.@Nullable Spot network(WireKeeper keeper, Wires.Wire wire) {
        return networks.get(new Wires.Kept(keeper, wire.marked(false, false)));
    }

    /** The color of its network; 0: each strand has its own, which is what counts while one lays wires, as they tell which way a flap turns. */
    static int color(WireKeeper keeper, Wires.Wire wire) {
        return Rigging.isForWires() || !holdsPart(Minecraft.getInstance().player) ? colors.getOrDefault(network(keeper, wire), 0) : 0;
    }

    /** Whether a hook, a servo or a bearing's collar is drawn: hidden ones only while hidden wires are. */
    static boolean isDrawn(BlockPos pos, int part, boolean hidden) {
        return !hidden && !stowed.contains(new Wires.Spot(pos, part)) || looks(Minecraft.getInstance().player);
    }

    /** The control wire in hand, the main one's first; empty: none. */
    static ItemStack wireInHand(LocalPlayer player) {
        return player.getMainHandItem().is(AerospaceRegistry.CONTROL_WIRE) ? player.getMainHandItem()
                : player.getOffhandItem().is(AerospaceRegistry.CONTROL_WIRE) ? player.getOffhandItem() : ItemStack.EMPTY;
    }

    private static boolean holdsPart(@Nullable LocalPlayer player) {
        return player != null && (player.getMainHandItem().is(AerospaceRegistry.SPOOL_ITEM) || player.getMainHandItem().getItem() instanceof FittingItem
                || player.getMainHandItem().is(AerospaceRegistry.WIRE_BEARING) || !wireInHand(player).isEmpty());
    }

    /** Whether all wires and parts show, hidden ones too: the tool is for wires, or a part of a wire drive in hand, or the wheel's switch is on. */
    static boolean looks(@Nullable LocalPlayer player) {
        return Rigging.isForWires() || Rigging.isOn(Rigging.Switch.SHOW_ALL) || holdsPart(player);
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
        if (lit != null && player != null && !Rigging.isQuiet() && (!lit.equals(before) || player.tickCount % 40 == 0 && player.tickCount != told)) {
            told = player.tickCount;
            player.displayClientMessage(name(level, lit), true);
        }
    }

    private static @Nullable Lit pick(ClientLevel level, float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!Rigging.isForWires() || Minecraft.getInstance().screen != null || player == null) {
            return null;
        }
        Function does = Rigging.now();
        if (does == Function.NETWORK && networks.isEmpty()) {
            return null; // just chosen: what belongs together is known a tick later
        }
        BlockHitResult hit = blockHit();
        if ((does == Function.ONE_PART || does == Function.TAKE_OFF) && hit != null && level.getBlockEntity(hit.getBlockPos()) instanceof FittingsBlockEntity f) {
            int part = f.partAt(FittingsBlock.tileAt(f.getBlockState(), hit));
            if (part != Wires.NONE && (does == Function.TAKE_OFF || part <= Wires.SERVO)) {
                return new Lit(f, null, part); // before the wires that run through it
            }
        }
        Vec3 eye = Sable.HELPER.getEyePositionInterpolated(player, partialTick), look = player.getViewVector(partialTick);
        if (does == Function.ONE_PART) {
            if (hit != null && level.getBlockState(hit.getBlockPos()).getBlock() instanceof PanelBlock) {
                return null; // its switches are what one clicks there, and links are often right behind them
            }
            if (hit != null && HiddenParts.marked(level, hit.getBlockPos()) == null && HiddenParts.canHide(level, hit.getBlockPos())) {
                return new Lit(null, null, Wires.NONE, hit.getBlockPos(), false);
            }
            BlockPos hidden = hiddenPart(level, player, eye, look);
            return hidden == null ? null : new Lit(null, null, Wires.NONE, hidden, true);
        }
        HitResult any = Minecraft.getInstance().hitResult;
        double front = any == null || any.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : Math.sqrt(Sable.HELPER.distanceSquaredWithSubLevels(level, any.getLocation(), eye)); // what is in the open comes first
        double reach = player.blockInteractionRange() + 1, best = Double.MAX_VALUE;
        Lit found = null;
        for (WireKeeper keeper : Wires.shown(level)) {
            ClientSubLevel craft = Sable.HELPER.getContainingClient(keeper.getBlockPos());
            Pose3dc pose = craft == null ? null : craft.renderPose();
            Vec3 from = pose == null ? eye : pose.transformPositionInverse(eye), way = pose == null ? look : pose.transformNormalInverse(look);
            if (does == Function.TAKE_OFF && keeper instanceof AeroPanelBlockEntity panel) {
                Vec3 at = panel.collar().at();
                double score = score(WirePath.pass(from, way, at, at), NEAR_BEARING, reach, front);
                if (score < best) { // before the wires that end there
                    best = score;
                    found = new Lit(panel, null, Wires.BEARING);
                }
            }
            for (Wires.Wire wire : keeper.wires()) {
                WirePath path = WirePath.of(level, keeper, wire);
                for (int k = 0; k + 1 < path.places().size(); k++) {
                    Vec3 a = path.places().get(k), b = path.places().get(k + 1), ra = path.red().get(k), rb = path.red().get(k + 1);
                    // by its strands: at a drum they are half a block apart
                    double score = 1 + Math.min(score(WirePath.pass(from, way, a.add(ra), b.add(rb)), NEAR, reach, front),
                            score(WirePath.pass(from, way, a.subtract(ra), b.subtract(rb)), NEAR, reach, front));
                    if (score < best) {
                        best = score;
                        found = new Lit((BlockEntity) keeper, wire, Wires.NONE);
                    }
                }
            }
        }
        return found;
    }

    /** Of the hidden parts that the line of sight goes through, whatever is in front of them, the one it meets nearest to its middle: so each can be picked also where several lie one behind the other. */
    private static @Nullable BlockPos hiddenPart(ClientLevel level, LocalPlayer player, Vec3 eye, Vec3 look) {
        BlockPos found = null;
        double best = Double.MAX_VALUE;
        for (BlockPos pos : HiddenPartsClient.places()) {
            ClientSubLevel craft = Sable.HELPER.getContainingClient(pos);
            Vec3 from = craft == null ? eye : craft.renderPose().transformPositionInverse(eye), way = craft == null ? look : craft.renderPose().transformNormalInverse(look);
            AABB box = box(level, pos, player);
            double[] pass = WirePath.pass(from, way, box.getCenter(), box.getCenter());
            if (pass[0] / Math.max(pass[1], 0.1) < best && box.inflate(NEAR / 2).clip(from, from.add(way.scale(player.blockInteractionRange() + 1))).isPresent()) {
                best = pass[0] / Math.max(pass[1], 0.1);
                found = pos;
            }
        }
        return found;
    }

    /** The box round what the game draws the outline of; a whole block where there is none, or nothing yet. */
    static AABB box(ClientLevel level, BlockPos pos, LocalPlayer player) {
        VoxelShape shape = level.getBlockState(pos).getShape(level, pos, CollisionContext.of(player));
        return (shape.isEmpty() ? Shapes.block() : shape).bounds().move(pos);
    }

    // The less the better: in the open before behind something, then the nearer to the middle of the view.
    private static double score(double[] pass, double near, double reach, double front) {
        return pass[0] > Math.max(near, NEAR_FAR * pass[1]) || pass[1] > reach ? Double.MAX_VALUE : (pass[1] < front + 0.1 ? 0 : 10) + pass[0] / Math.max(pass[1], 0.1);
    }

    /** Whether the bearing at one of its ends is on no flap: it turns nothing there. */
    static boolean isLoose(ClientLevel level, WireKeeper keeper, Wires.Wire wire) {
        return keeper instanceof AeroPanelBlockEntity panel && (panel.collar().loose() || wire.end().part() == Wires.BEARING && level.getBlockEntity(panel.fromHere(wire.end()).pos()) instanceof AeroPanelBlockEntity far
                && far.hasBearing() && far.collar().loose());
    }

    private static Component name(ClientLevel level, Lit l) {
        String key = "create_aerospace.wire.lit.";
        Function does = Rigging.now();
        Component what;
        boolean shown;
        if (l.at == null) {
            what = (HiddenPartsClient.at(l.pos) instanceof Block b ? b : level.getBlockState(l.pos).getBlock()).getName();
            shown = !l.hidden;
        } else if (l.wire == null) {
            Wires.Spot spot = new Wires.Spot(l.at.getBlockPos(), l.part);
            what = l.at instanceof AeroPanelBlockEntity panel ? Component.translatable(key + (panel.collar().loose() ? "bearing.loose" : "bearing"))
                    : FittingsBlockEntity.Device.of(l.part) instanceof FittingsBlockEntity.Device d ? d.item().getHoverName() : new ItemStack(AerospaceRegistry.WIRE_HOOK.get()).getHoverName();
            if (does == Function.ONE_PART && stowed.contains(spot)) {
                return Component.translatable(key + "stowed", what);
            }
            shown = !(l.at instanceof FittingsBlockEntity f && f.isHidden(l.part));
        } else {
            WireKeeper keeper = (WireKeeper) l.at;
            String state = Wires.isCut(level, keeper, l.wire) ? "cut" : isLoose(level, keeper, l.wire) ? "loose" : Wires.isCrossed(level, keeper, l.wire) ? "crossed" : "plain";
            what = Component.translatable(key + Wires.name(l.wire.end()), Component.translatable(key + state));
            shown = l.wire.isShown();
            if (does == Function.NETWORK) {
                List<Wires.Wire> all = Wires.shown(level).stream().flatMap(k -> k.wires().stream().filter(w -> isLit(k, w))).toList();
                shown = all.stream().noneMatch(Wires.Wire::stowed) && all.stream().anyMatch(Wires.Wire::isShown); // what the server goes by
                return Component.translatable(key + (shown ? "network.hide" : "network.show"), what, all.size());
            }
        }
        return Component.translatable(key + "click", what, Component.translatable(key + (does == Function.TAKE_OFF ? "take" : shown ? "hide" : "show")));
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
                BlockPos at = lit.pos;
                Wires.Spot part = new Wires.Spot(at, lit.part);
                if (!down && !(Rigging.now() == Function.ONE_PART && stowed.contains(part))) { // pressed elsewhere and held: nothing is done to what the crosshair comes by
                    PacketDistributor.sendToServer(new WireNetwork.Edit(at, lit.wire != null ? Optional.of(lit.wire.end()) : lit.at == null || lit.part == Wires.BEARING ? Optional.empty() : Optional.of(part), switch (Rigging.now()) {
                        case TAKE_OFF -> Wires.Change.TAKE;
                        case NETWORK -> Wires.Change.NETWORK;
                        case ONE_PART -> Wires.Change.PART;
                        case null, default -> Wires.Change.HIDE;
                    }));
                    player.swing(InteractionHand.MAIN_HAND);
                }
                held = true;
            }
            event.setCanceled(true);
            event.setSwingHand(false);
        } else if (lays) {
            held = true; // this one goes on, the next only once the key was up
        } else if (Rigging.now() == Function.ONE_PART && !down && event.getHand() == InteractionHand.MAIN_HAND && blockHit() instanceof BlockHitResult hit && HiddenParts.isPart(player.level().getBlockState(hit.getBlockPos()))) {
            player.displayClientMessage(Component.translatable("create_aerospace.wire.lit.far", player.level().getBlockState(hit.getBlockPos()).getBlock().getName(), HiddenParts.FAR), true);
        }
    }

    static void onClientTick(ClientTickEvent.Post event) {
        down = Minecraft.getInstance().options.keyUse.isDown();
        held &= down;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) { // or they would keep the world that was left
            lit = null;
            networks = Map.of();
            return;
        }
        List<WireKeeper> keepers = Wires.shown(level);
        networks = new HashMap<>();
        if (looks(Minecraft.getInstance().player)) {
            Wires.networks(level, keepers).forEach((k, net) -> networks.put(new Wires.Kept(k.keeper(), k.wire().marked(false, false)), net));
        }
        colors = colors();
        Map<Wires.Spot, Boolean> away = new HashMap<>();
        for (WireKeeper keeper : keepers) {
            for (Wires.Wire wire : keeper.wires()) {
                Stream.concat(Stream.of(keeper.spot(), keeper.fromHere(wire.end())), wire.hooks().stream().map(keeper::fromHere)).forEach(spot -> away.merge(spot, wire.stowed(), Boolean::logicalAnd));
            }
        }
        stowed = away.entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    // Each craft's for itself, so that up to seven networks of one differ.
    private static Map<Wires.Spot, Integer> colors() {
        Map<Wires.Spot, Integer> colors = new HashMap<>();
        Map<SubLevel, Integer> last = new HashMap<>();
        for (Wires.Spot net : networks.values().stream().distinct().sorted(Wires.FIRST).toList()) {
            SubLevel craft = Sable.HELPER.getContainingClient(net.pos());
            int own = net.part() - Wires.ROLL; // a second stick's goes on with the others
            boolean first = net.isPilots() && colors.entrySet().stream().noneMatch(e -> e.getValue() == COLORS[own] && Sable.HELPER.getContainingClient(e.getKey().pos()) == craft);
            colors.put(net, COLORS[first ? own : 3 + last.merge(craft, 1, Integer::sum) % (COLORS.length - 3)]);
        }
        return colors;
    }

    /** The part looked at has the outline, or the tile one would be put on; a lit wire takes it away. */
    static void onHighlight(RenderHighlightEvent.Block event) {
        ClientLevel level = Minecraft.getInstance().level;
        LocalPlayer player = Minecraft.getInstance().player;
        boolean isPart = lit != null && lit.at instanceof FittingsBlockEntity;
        if (lit != null && !isPart) {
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
        LevelRenderer.renderLineBox(event.getPoseStack(), lines, box.move(at), isPart ? 1 : 0, isPart ? 0.91f : 0, isPart ? 0.38f : 0, isPart ? 1 : 0.4f);
        event.setCanceled(true);
    }
}
