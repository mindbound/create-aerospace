package io.github.mindbound.createaerospace.cell.client;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import com.simibubi.create.content.contraptions.wrench.RadialWrenchMenu;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cell.CellBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Direction;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;


/** The hull cells' client side. */
public final class CellClient {

    private static @Nullable HitResult met, moved; // what the main hand's click was on, and what became of it

    private CellClient() {}

    public static void init(IEventBus modBus) {
        modBus.addListener((ModelEvent.ModifyBakingResult event) -> {
            TextureAtlasSprite wood = event.getTextureGetter().apply(new Material(InventoryMenu.BLOCK_ATLAS, ResourceLocation.withDefaultNamespace("block/stripped_spruce_log")));
            TextureAtlasSprite canvas = event.getTextureGetter().apply(new Material(InventoryMenu.BLOCK_ATLAS, CreateAerospace.id("block/airframe_canvas")));
            BakedModel one = null; // the same for all states: what is drawn is along the level's axes
            for (BlockState state : AerospaceRegistry.CELL.get().getStateDefinition().getPossibleStates()) {
                ModelResourceLocation at = BlockModelShaper.stateToModelLocation(state);
                if (one == null) {
                    one = new CellModel(event.getModels().get(at), wood, canvas);
                }
                event.getModels().put(at, one);
            }
        });
        modBus.addListener((RegisterColorHandlersEvent.Block event) -> event.register((state, level, pos, index) -> CellModel.color(event.getBlockColors(), level, pos, index), AerospaceRegistry.CELL.get()));
        // the outline of what is met would be a cage of a hundred lines and more
        NeoForge.EVENT_BUS.addListener((RenderHighlightEvent.Block event) -> {
            if (Minecraft.getInstance().level instanceof ClientLevel level && CellBlock.isCell(level.getBlockState(event.getTarget().getBlockPos()))) {
                event.setCanceled(true);
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CellClient::onClick);
        // Create's wheel would turn a cell out of its hull
        modBus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(() -> RadialWrenchMenu.registerBlacklistedBlock(AerospaceRegistry.CELL.getId())));
    }

    /**
     * The server refuses a click over a block away from the middle of the block it is on, and pieces reach further: such a click goes to the nearest place it takes; and to the side
     * that it is for, see {@link CellBlock#side}.
     */
    private static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getHand() == InteractionHand.OFF_HAND && moved != null && mc.hitResult == moved) {
            mc.hitResult = met; // the main hand did nothing with it, and the other may hold a block for the hole
        }
        moved = null;
        if (event.isUseItem() && mc.level != null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && mc.level.getBlockState(hit.getBlockPos()) instanceof BlockState state && CellBlock.isCell(state)) {
            Vec3 middle = Vec3.atCenterOf(hit.getBlockPos()), to = hit.getLocation().subtract(middle), near = new Vec3(Math.clamp(to.x, -1, 1), Math.clamp(to.y, -1, 1), Math.clamp(to.z, -1, 1));
            ClientSubLevel craft = Sable.HELPER.getContainingClient(hit.getBlockPos());
            Vec3 eye = mc.player.getEyePosition(), from = (craft == null ? eye : craft.renderPose().transformPositionInverse(eye)).subtract(hit.getLocation());
            Direction side = CellBlock.side(mc.level, hit.getBlockPos(), hit.getDirection(), from);
            if (!near.equals(to) || side != hit.getDirection()) {
                met = hit;
                mc.hitResult = moved = new BlockHitResult(middle.add(near), side, hit.getBlockPos(), hit.isInside());
            }
        }
    }
}
