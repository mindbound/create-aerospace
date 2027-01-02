package io.github.mindbound.createaerospace.airframe.client;

import com.simibubi.create.content.contraptions.wrench.RadialWrenchMenu;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.List;

/** The airframe's client side. */
public final class AirframeClient {

    private AirframeClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener((ModelEvent.ModifyBakingResult event) -> {
            TextureAtlasSprite wood = event.getTextureGetter().apply(new Material(InventoryMenu.BLOCK_ATLAS, ResourceLocation.withDefaultNamespace("block/stripped_spruce_log")));
            TextureAtlasSprite canvas = event.getTextureGetter().apply(new Material(InventoryMenu.BLOCK_ATLAS, CreateAerospace.id("block/airframe_canvas")));
            for (BlockState state : AerospaceRegistry.AIRFRAME.get().getStateDefinition().getPossibleStates()) {
                event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state), (location, model) -> new AirframeModel(model, wood, canvas));
            }
            event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(AerospaceRegistry.AIRFRAME_SPACER.get().defaultBlockState()), (location, model) -> new SpacerModel(model));
        });
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
            if (event.getLevel().isClientSide() && event.getChunk() instanceof LevelChunk chunk) {
                List.copyOf(chunk.getBlockEntities().values()).forEach(be -> {
                    if (be instanceof AirframeBlockEntity f) {
                        f.loaded();
                    }
                });
            }
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel().isClientSide()) {
                AirframeBlockEntity.forgetHidden();
                HiddenPartsClient.forgetAll();
            }
        });
        modBus.addListener((RegisterColorHandlersEvent.Block event) -> event.register((state, level, pos, index) -> AirframeModel.color(event.getBlockColors(), level, pos, index), AerospaceRegistry.AIRFRAME.get()));
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, AirframePulling::onInteraction);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, AirframePainting::onInteraction);
        NeoForge.EVENT_BUS.addListener(AirframePainting::onClientTick);
        NeoForge.EVENT_BUS.addListener(AirframePainting::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(AirframePainting::onHighlight);
        NeoForge.EVENT_BUS.addListener(AirframePulling::onClientTick);
        NeoForge.EVENT_BUS.addListener(AirframePulling::onRenderLevel);
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> HiddenPartsClient.onClientTick());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> AirframePulling.forget());
        // Create's wheel would turn a frame out of its row
        modBus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(() -> RadialWrenchMenu.registerBlacklistedBlock(AerospaceRegistry.AIRFRAME.getId())));
    }
}
