package io.github.mindbound.createaerospace.wire.client;

import com.simibubi.create.content.contraptions.wrench.RadialWrenchMenu;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import dev.mccastle91.createcontrolling.api.client.ConsoleClientApi;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.rigging.client.Rigging;
import io.github.mindbound.createaerospace.wire.ConsoleControls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.PilotPart;
import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;

/** The wire drive's client side: its models, the wires themselves, and what the Rigging Tool does to them. */
public final class WireClient {

    private WireClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(AerospaceRegistry.FITTINGS_ENTITY.get(), context -> new FittingsRenderer()));
        SpoolRenderer.init(modBus);
        modBus.addListener((FMLClientSetupEvent event) -> { // the parts themselves come in common setup
            for (Device d : new Device[] {Device.STICK, Device.PEDALS}) {
                ConsoleClientApi.registerRenderer(PilotPart.kind(d), new PilotPartRenderer());
                ConsoleClientApi.registerTicker(PilotPart.kind(d), (console, part) -> {
                    if (ConsoleControls.on(console) instanceof ConsoleControls c && c.isIt(part)) { // once a tick for each kind, however many there are
                        c.ease(d);
                    }
                });
            }
        });
        modBus.addListener((ModelEvent.RegisterAdditional event) -> FittingsRenderer.MODELS.forEach(event::register));
        // Create's wheel turns a block by its state, and the parts with it off their face, a spool's wires off their ends, and a panel out of its wing
        modBus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(() -> List.of("fittings", "spool", "aero_panel").forEach(b -> RadialWrenchMenu.registerBlacklistedBlock(CreateAerospace.id(b)))));
        NeoForge.EVENT_BUS.addListener(WireRenderer::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, WirePicking::onInteraction); // before the shaping mode's and Create's
        NeoForge.EVENT_BUS.addListener(WirePicking::onClientTick);
        NeoForge.EVENT_BUS.addListener(WirePicking::onHighlight);
        NeoForge.EVENT_BUS.addListener(WireClient::onTooltip);
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(PilotSeat.LOOK));
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.HOTBAR, CreateAerospace.id("controls"), PilotSeat::draw));
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, PilotSeat::onInteraction);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, PilotSeat::onBlow);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, PilotSeat::onMovementInput);
        NeoForge.EVENT_BUS.addListener(PilotSeat::onTurn);
        NeoForge.EVENT_BUS.addListener(PilotSeat::onClientTick);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        String key = stack.getDescriptionId() + ".tip";
        if (key.contains(CreateAerospace.MOD_ID) && I18n.exists(key)) {
            for (String line : I18n.get(key, Rigging.WHEEL.getTranslatedKeyMessage().getString()).split("\n")) {
                event.getToolTip().add(Component.literal(line).withStyle(ChatFormatting.GRAY));
            }
        }
    }
}
