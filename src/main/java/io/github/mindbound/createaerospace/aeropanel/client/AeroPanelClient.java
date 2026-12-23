package io.github.mindbound.createaerospace.aeropanel.client;

import com.copycatsplus.copycats.foundation.copycat.ICopycatBlock;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Map;

/** The aero panel's client side: its model in place of the placeholder, tints, the wrench's shaping mode and the dev tools. */
public final class AeroPanelClient {

    private AeroPanelClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(AeroPanelClient::swapModels);
        modBus.addListener(AeroPanelClient::registerBlockColors);
        NeoForge.EVENT_BUS.addListener(SubLevelRemesh::onClientTick);
        NeoForge.EVENT_BUS.addListener(AeroPanelDevTools::registerCommand);
        NeoForge.EVENT_BUS.addListener(AeroPanelDevTools::onClientTick);
        modBus.addListener(AeroPanelKeys::register);
        NeoForge.EVENT_BUS.addListener(AeroPanelShapingMode::onInteraction);
        NeoForge.EVENT_BUS.addListener(AeroPanelShapingMode::onClientTick);
        NeoForge.EVENT_BUS.addListener(AeroPanelShapingMode::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(AeroPanelMarkers::onRenderLevel);
    }

    // Every state's model (the blockstate file points them all at air, as Copycats+ does) becomes an AeroPanelModel.
    private static void swapModels(ModelEvent.ModifyBakingResult event) {
        Map<ModelResourceLocation, BakedModel> models = event.getModels();
        TextureAtlasSprite hinge = event.getTextureGetter().apply(new Material(InventoryMenu.BLOCK_ATLAS, CreateAerospace.id("block/hinge")));
        for (BlockState state : AerospaceRegistry.AERO_PANEL.get().getStateDefinition().getPossibleStates()) {
            ModelResourceLocation location = BlockModelShaper.stateToModelLocation(AerospaceRegistry.AERO_PANEL.getId(), state);
            BakedModel original = models.get(location);
            if (original != null) {
                models.put(location, new AeroPanelModel(original, hinge));
            }
        }
    }

    private static void registerBlockColors(RegisterColorHandlersEvent.Block event) {
        event.register(ICopycatBlock.wrappedColor(), AerospaceRegistry.AERO_PANEL.get());
    }
}
