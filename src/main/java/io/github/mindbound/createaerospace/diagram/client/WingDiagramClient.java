package io.github.mindbound.createaerospace.diagram.client;

import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** The wing diagram's client side: its renderer, opening its screen, and the server's replies. */
public final class WingDiagramClient {

    private WingDiagramClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(WingDiagramClient::registerRenderers);
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(AerospaceRegistry.WING_DIAGRAM_ENTITY.get(), WingDiagramRenderer::new);
    }

    public static void open(WingDiagramEntity diagram) {
        Minecraft.getInstance().setScreen(new WingDiagramScreen(diagram));
    }

    public static void onOutcome(WingDiagramNetwork.Outcome outcome) {
        if (Minecraft.getInstance().screen instanceof WingDiagramScreen screen) {
            screen.onOutcome(outcome);
        }
    }

    public static void onCraftInfo(WingDiagramNetwork.CraftInfo info) {
        if (Minecraft.getInstance().screen instanceof WingDiagramScreen screen) {
            screen.onCraftInfo(info);
        }
    }
}
