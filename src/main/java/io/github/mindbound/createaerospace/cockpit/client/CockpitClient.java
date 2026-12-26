package io.github.mindbound.createaerospace.cockpit.client;

import dev.mccastle91.createcontrolling.api.client.ConsoleClientApi;
import dev.mccastle91.createcontrolling.panel.ConsolePicker;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.Readings.Attitude;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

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
        });
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.CROSSHAIR, CreateAerospace.id("instrument"), CockpitClient::draw));
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel().isClientSide()) {
                Flight.forget();
            }
        });
    }

    private static void draw(GuiGraphics gui, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !mc.options.getCameraType().isFirstPerson() || mc.player == null || mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !(mc.level.getBlockState(hit.getBlockPos()).getBlock() instanceof PanelBlock)) {
            return;
        }
        PanelBlock.aim(mc.level, hit.getBlockPos(), mc.player, hit, p -> true).filter(a -> a.pick().element() instanceof InstrumentPart).ifPresent(a -> {
            Component says = says(a, delta.getGameTimeDeltaPartialTick(false));
            gui.drawCenteredString(mc.font, says, gui.guiWidth() / 2, gui.guiHeight() / 2 + 12, 0xFFFFFFFF);
        });
    }

    private static Component says(ConsolePicker.Aimed aimed, float partialTick) {
        InstrumentPart part = (InstrumentPart) aimed.pick().element();
        Flight.Shown now = Flight.of(aimed.console(), part, partialTick);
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
        };
    }

    private static Component line(String key, Object... values) {
        return Component.translatable("create_aerospace.instrument.says." + key, values);
    }

    private static String tenths(double value) {
        return String.format(Locale.ROOT, "%.1f", Math.round(value * 10) / 10.0);
    }
}
