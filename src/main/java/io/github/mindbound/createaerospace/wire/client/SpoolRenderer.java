package io.github.mindbound.createaerospace.wire.client;

import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import com.simibubi.create.content.kinetics.base.SingleAxisRotatingVisual;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.wire.SpoolBlockEntity;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Draws a spool where Flywheel doesn't; its model stands along y. */
final class SpoolRenderer extends KineticBlockEntityRenderer<SpoolBlockEntity> {

    private static final PartialModel MODEL = PartialModel.of(CreateAerospace.id("block/spool"));

    private SpoolRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    /** Called as the mod is made: Flywheel takes no more partial models once the game's are loaded. */
    static void init(IEventBus modBus) {
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerBlockEntityRenderer(AerospaceRegistry.SPOOL_ENTITY.get(), SpoolRenderer::new));
        modBus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(() -> SimpleBlockEntityVisualizer.builder(AerospaceRegistry.SPOOL_ENTITY.get())
                .factory(SingleAxisRotatingVisual.of(MODEL)).skipVanillaRender(spool -> true).apply()));
    }

    @Override
    protected SuperByteBuffer getRotatedModel(SpoolBlockEntity spool, BlockState state) {
        return CachedBuffers.partialFacingVertical(MODEL, state, Direction.get(Direction.AxisDirection.POSITIVE, getRotationAxisOf(spool)));
    }
}
