package io.github.mindbound.createaerospace;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Aerospace's blocks, items and block entity types. */
public final class AerospaceRegistry {

    private AerospaceRegistry() {}

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateAerospace.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreateAerospace.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateAerospace.MOD_ID);

    public static final DeferredBlock<AeroPanelBlock> AERO_PANEL =
            BLOCKS.register("aero_panel", () -> new AeroPanelBlock(AeroPanelBlock.defaultProperties()));
    public static final DeferredItem<BlockItem> AERO_PANEL_ITEM = ITEMS.registerSimpleBlockItem(AERO_PANEL);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AeroPanelBlockEntity>> AERO_PANEL_ENTITY =
            BLOCK_ENTITIES.register("aero_panel",
                    () -> BlockEntityType.Builder.of(AeroPanelBlockEntity::new, AERO_PANEL.get()).build(null));

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        modBus.addListener(AerospaceRegistry::addToCreativeTabs);
    }

    // Aerospace has no creative tab of its own yet.
    private static void addToCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            event.accept(AERO_PANEL_ITEM);
        }
    }
}
