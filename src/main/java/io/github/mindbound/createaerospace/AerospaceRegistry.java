package io.github.mindbound.createaerospace;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Aerospace's blocks, items, block entity types and entity types. */
public final class AerospaceRegistry {

    private AerospaceRegistry() {}

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateAerospace.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreateAerospace.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateAerospace.MOD_ID);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, CreateAerospace.MOD_ID);

    public static final DeferredBlock<AeroPanelBlock> AERO_PANEL =
            BLOCKS.register("aero_panel", () -> new AeroPanelBlock(AeroPanelBlock.defaultProperties()));
    public static final DeferredItem<BlockItem> AERO_PANEL_ITEM = ITEMS.registerSimpleBlockItem(AERO_PANEL);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AeroPanelBlockEntity>> AERO_PANEL_ENTITY =
            BLOCK_ENTITIES.register("aero_panel",
                    () -> BlockEntityType.Builder.of(AeroPanelBlockEntity::new, AERO_PANEL.get()).build(null));

    public static final DeferredItem<WingDiagramItem> WING_DIAGRAM =
            ITEMS.register("wing_diagram", () -> new WingDiagramItem(new Item.Properties()));
    // hangs like a painting: no velocity updates, eye height 0 (a ceiling sheet would light itself from inside the block)
    public static final DeferredHolder<EntityType<?>, EntityType<WingDiagramEntity>> WING_DIAGRAM_ENTITY =
            ENTITY_TYPES.register("wing_diagram", () -> EntityType.Builder.<WingDiagramEntity>of(WingDiagramEntity::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F).eyeHeight(0.0F).clientTrackingRange(10).updateInterval(Integer.MAX_VALUE).fireImmune()
                    .build("wing_diagram"));

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITY_TYPES.register(modBus);
        modBus.addListener(AerospaceRegistry::addToCreativeTabs);
    }

    // Aerospace has no creative tab of its own yet.
    private static void addToCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            event.accept(AERO_PANEL_ITEM);
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(WING_DIAGRAM);
        }
    }
}
