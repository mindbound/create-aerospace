package io.github.mindbound.createaerospace.cockpit.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.contraptions.wrench.RadialWrenchMenu;
import dev.mccastle91.createcontrolling.api.client.ConsoleClientApi;
import dev.mccastle91.createcontrolling.client.ConsoleItemDecorator;
import dev.mccastle91.createcontrolling.client.PanelBlockEntityRenderer;
import dev.mccastle91.createcontrolling.client.model.ConsoleBakedModel;
import dev.mccastle91.createcontrolling.panel.ConsoleCasing;
import dev.mccastle91.createcontrolling.panel.ConsoleShape;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.util.BlockSpace;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.Readings.Attitude;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.cockpit.Link;
import io.github.mindbound.createaerospace.cockpit.PanelLight;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import io.github.mindbound.createaerospace.cockpit.PlateItem;
import io.github.mindbound.createaerospace.wire.client.WirePicking;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

import org.joml.Matrix3f;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The console's client side: how the instruments are drawn, and in words what the one under the crosshair says. */
public final class CockpitClient {

    private CockpitClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener((FMLClientSetupEvent event) -> { // the parts themselves come in common setup
            InstrumentRenderer renderer = new InstrumentRenderer();
            for (Instrument i : Instrument.values()) {
                ConsoleClientApi.registerRenderer(i.type(), renderer);
            }
            ConsoleClientApi.registerRenderer(PanelLight.kind(), new PanelLightRenderer());
            event.enqueueWork(() -> RadialWrenchMenu.registerBlacklistedBlock(AerospaceRegistry.COCKPIT_PLATE.getId())); // it would turn the first plate alone
        });
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.CROSSHAIR, CreateAerospace.id("instrument"), CockpitClient::draw));
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(AerospaceRegistry.COCKPIT_PLATE_ENTITY.get(), context -> new PanelBlockEntityRenderer<>()));
        modBus.addListener((RegisterItemDecorationsEvent event) -> event.register(AerospaceRegistry.COCKPIT_PLATE_ITEM, ConsoleItemDecorator.INSTANCE));
        modBus.addListener(CockpitClient::onModels);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, CockpitClient::onHighlight); // before Control Panels', which outlines the plate that is hit
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, CockpitClient::onClick); // before Control Panels' levers and knobs
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel().isClientSide()) {
                Flight.forget();
            }
        });
    }

    // Control Panels draws a console with the model of its state, or of its item, wrapped in its own: done there for its own blocks only.
    private static void onModels(ModelEvent.ModifyBakingResult event) {
        PlateBlock plate = AerospaceRegistry.COCKPIT_PLATE.get();
        List<ModelResourceLocation> all = new ArrayList<>(plate.getStateDefinition().getPossibleStates().stream().map(BlockModelShaper::stateToModelLocation).toList());
        all.add(ModelResourceLocation.inventory(AerospaceRegistry.COCKPIT_PLATE_ITEM.getId()));
        all.forEach(at -> event.getModels().computeIfPresent(at, (k, model) -> new ConsoleBakedModel(model, ConsoleCasing.DEFAULT, null, ConsoleShape.FLAT)));
    }

    /** A plate in hand goes on a plate whatever part the crosshair is on, and one with each click: the next would go on the one that was just put. */
    private static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isUseItem() || event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND || mc.player == null || mc.level == null || mc.gameMode == null
                || !(mc.player.getMainHandItem().getItem() instanceof PlateItem) || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !mc.level.getBlockState(hit.getBlockPos()).is(AerospaceRegistry.COCKPIT_PLATE)) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (!WirePicking.isRepeat() && mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit).shouldSwing()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    /** With a plate in hand, where a click puts it: into a block of plates, or on over the rim of one. No outline: nowhere. */
    private static void onHighlight(RenderHighlightEvent.Block event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !(mc.player.getMainHandItem().getItem() instanceof PlateItem)) {
            return;
        }
        BlockPlaceContext click = new BlockPlaceContext(mc.player, InteractionHand.MAIN_HAND, mc.player.getMainHandItem(), event.getTarget());
        PlateBlock.Place place = PlateBlock.at(click);
        boolean plates = mc.level.getBlockState(event.getTarget().getBlockPos()).is(AerospaceRegistry.COCKPIT_PLATE);
        if (!plates && (place == null || !mc.level.getBlockState(place.pos()).is(AerospaceRegistry.COCKPIT_PLATE))) {
            return; // the first plate of a block goes on as any block
        }
        event.setCanceled(true);
        if (place == null || place.covers()) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        Matrix4dc craft = BlockSpace.toWorld(mc.level, place.pos());
        Matrix4f to = new Matrix4f((craft == null ? new Matrix4d() : new Matrix4d(craft)).translateLocal(-camera.x, -camera.y, -camera.z).translate(place.pos().getX(), place.pos().getY(), place.pos().getZ()));
        pose.pushPose();
        pose.last().pose().mul(to);
        pose.last().normal().mul(new Matrix3f(to));
        LevelRenderer.renderLineBox(pose, event.getMultiBufferSource().getBuffer(RenderType.lines()), PlateBlock.alone(place.state()).bounds().inflate(0.002), 1, 0.88F, 0.25F, 1);
        pose.popPose();
    }

    private static void draw(GuiGraphics gui, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !mc.options.getCameraType().isFirstPerson() || mc.player == null || mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !(mc.level.getBlockState(hit.getBlockPos()).getBlock() instanceof PanelBlock)) {
            return;
        }
        PanelBlock.aim(mc.level, hit.getBlockPos(), mc.player, hit, p -> true).filter(a -> a.pick().element() instanceof InstrumentPart).ifPresent(a -> {
            InstrumentPart part = (InstrumentPart) a.pick().element();
            Flight.Shown now = Flight.of(a.console(), part, delta.getGameTimeDeltaPartialTick(false));
            gui.drawCenteredString(mc.font, says(part, now), gui.guiWidth() / 2, gui.guiHeight() / 2 + 12, 0xFFFFFFFF);
            if (now.linked() != null && now.linked().at() != null) { // or a dial moved with its console could read another engine and nobody would notice
                gui.drawCenteredString(mc.font, where(mc.level.getBlockState(now.linked().at()).getBlock().getName(), Link.seen(a.console(), part, now.linked().at())), gui.guiWidth() / 2, gui.guiHeight() / 2 + 23, 0xFFB8B8B8);
            }
        });
    }

    private static Component where(MutableComponent block, Link seen) {
        int[] steps = {seen.ahead(), seen.right(), seen.up()};
        String[][] ways = {{"ahead", "behind"}, {"right", "left"}, {"above", "below"}};
        for (int i = 0; i < 3; i++) {
            if (steps[i] != 0) {
                block.append(", ").append(Component.translatable("create_aerospace.link." + ways[i][steps[i] > 0 ? 0 : 1], Math.abs(steps[i])));
            }
        }
        return block;
    }

    private static Component says(InstrumentPart part, Flight.Shown now) {
        Attitude at = now.attitude();
        return switch (part.instrument) {
            case AIRSPEED -> now.stall() > 0 ? line("airspeed_stall", tenths(now.airspeed()), tenths(now.stall())) : line("airspeed", tenths(now.airspeed()));
            case LIFT_GAUGE -> now.knows(part.instrument) ? line(now.share() >= 1 ? "stalled" : "lift", Math.round(100 * now.share())) : line("no_wing");
            case HEIGHT_OVER_GROUND -> now.knows(part.instrument) ? line("ground", tenths(now.ground())) : line("no_ground");
            case ALTIMETER -> line("altimeter", Mth.floor(now.height()));
            case HEADING -> line("heading", String.format(Locale.ROOT, "%03d", Math.floorMod(Math.round(at.heading()), 360)));
            case VERTICAL_SPEED -> line(Math.abs(now.climb()) < 0.05 ? "level" : now.climb() > 0 ? "climb" : "sink", tenths(Math.abs(now.climb())));
            case ATTITUDE -> line("attitude", line(at.pitch() < 0 ? "nose_down" : "nose_up", Math.round(Math.abs(at.pitch()))), line(at.roll() < 0 ? "bank_left" : "bank_right", Math.round(Math.abs(at.roll()))));
            case TURN_AND_SLIP -> line("turn", line(Math.round(now.turn()) == 0 ? "straight" : now.turn() < 0 ? "turn_left" : "turn_right", Math.round(Math.abs(now.turn()))), line(Math.abs(now.ball()) < 2 ? "ball_middle" : now.ball() < 0 ? "ball_left" : "ball_right"));
            case HOVER -> !now.knows(part.instrument) ? line("on_edge") : now.drift().speed() < 0.05 ? line("standing") : line("drift", tenths(now.drift().speed()),
                    line(now.drift().ahead() < 0 ? "drift_back" : "drift_ahead", tenths(Math.abs(now.drift().ahead()))), line(now.drift().right() < 0 ? "drift_left" : "drift_right", tenths(Math.abs(now.drift().right()))));
            case TILT -> now.linked().why() != null ? line(now.linked().why()) : line("tilt", Math.round(now.linked().value()));
            case ENGINE_GAUGE -> now.linked().why() != null ? line(now.linked().why()) : line(part.redLine() > 0 ? "rpm_red_line" : "rpm", Math.round(now.linked().value()), part.redLine());
        };
    }

    private static Component line(String key, Object... values) {
        return Component.translatable("create_aerospace.instrument.says." + key, values);
    }

    private static String tenths(double value) {
        return String.format(Locale.ROOT, "%.1f", Math.round(value * 10) / 10.0);
    }
}
