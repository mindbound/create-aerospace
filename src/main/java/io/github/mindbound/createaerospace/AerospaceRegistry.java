package io.github.mindbound.createaerospace;

import guideme.Guides;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeBlock;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeCoverItem;
import io.github.mindbound.createaerospace.airframe.AirframeItem;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cockpit.Blueprints;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.cockpit.PlateItem;
import io.github.mindbound.createaerospace.compat.CablePlateBlock;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramItem;
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import io.github.mindbound.createaerospace.wire.ControlWireItem;
import io.github.mindbound.createaerospace.wire.FittingItem;
import io.github.mindbound.createaerospace.wire.FittingsBlock;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.SpoolBlock;
import io.github.mindbound.createaerospace.wire.SpoolBlockEntity;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Aerospace's blocks, items, block entity types, entity types and creative tab. */
public final class AerospaceRegistry {

    private AerospaceRegistry() {}

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreateAerospace.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreateAerospace.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CreateAerospace.MOD_ID);
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, CreateAerospace.MOD_ID);

    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CreateAerospace.MOD_ID);
    public static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, CreateAerospace.MOD_ID);

    public static final DeferredBlock<AeroPanelBlock> AERO_PANEL =
            BLOCKS.register("aero_panel", () -> new AeroPanelBlock(AeroPanelBlock.defaultProperties()));
    public static final DeferredItem<BlockItem> AERO_PANEL_ITEM = ITEMS.registerSimpleBlockItem(AERO_PANEL);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AeroPanelBlockEntity>> AERO_PANEL_ENTITY =
            BLOCK_ENTITIES.register("aero_panel",
                    () -> BlockEntityType.Builder.of(AeroPanelBlockEntity::new, AERO_PANEL.get()).build(null));

    public static final DeferredBlock<FittingsBlock> FITTINGS = BLOCKS.register("fittings", () -> new FittingsBlock(FittingsBlock.defaultProperties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FittingsBlockEntity>> FITTINGS_ENTITY =
            BLOCK_ENTITIES.register("fittings", () -> BlockEntityType.Builder.of(FittingsBlockEntity::new, FITTINGS.get()).build(null));
    public static final DeferredItem<FittingItem> SERVO = ITEMS.register("servo", () -> new FittingItem(FITTINGS.get(), FittingsBlockEntity.Device.SERVO, new Item.Properties()));
    public static final DeferredItem<FittingItem> WIRE_HOOK = ITEMS.register("wire_hook", () -> new FittingItem(FITTINGS.get(), null, new Item.Properties()));
    public static final DeferredItem<FittingItem> CONTROL_STICK =
            ITEMS.register("control_stick", () -> new FittingItem(FITTINGS.get(), FittingsBlockEntity.Device.STICK, new Item.Properties()));
    public static final DeferredItem<FittingItem> RUDDER_PEDALS =
            ITEMS.register("rudder_pedals", () -> new FittingItem(FITTINGS.get(), FittingsBlockEntity.Device.PEDALS, new Item.Properties()));
    public static final DeferredBlock<SpoolBlock> SPOOL = BLOCKS.register("spool", () -> new SpoolBlock(SpoolBlock.defaultProperties()));
    public static final DeferredItem<BlockItem> SPOOL_ITEM = ITEMS.registerSimpleBlockItem(SPOOL);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SpoolBlockEntity>> SPOOL_ENTITY =
            BLOCK_ENTITIES.register("spool", () -> BlockEntityType.Builder.of(SpoolBlockEntity::new, SPOOL.get()).build(null));
    public static final DeferredItem<Item> WIRE_BEARING = ITEMS.registerSimpleItem("wire_bearing");
    public static final DeferredItem<ControlWireItem> CONTROL_WIRE = ITEMS.register("control_wire", () -> new ControlWireItem(new Item.Properties()));
    /** On a control wire in hand; not saved. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Wires.Laying>> LAYING =
            COMPONENTS.registerComponentType("laying", b -> b.networkSynchronized(Wires.Laying.STREAM_CODEC));

    public static final DeferredBlock<Block> AIRFRAME_SPACER = BLOCKS.register("airframe_spacer", () -> new Block(AirframeBlock.defaultProperties()));
    public static final DeferredItem<AirframeItem> AIRFRAME_SPACER_ITEM = ITEMS.register("airframe_spacer", () -> new AirframeItem(AIRFRAME_SPACER.get(), new Item.Properties()));
    public static final DeferredBlock<AirframeBlock> AIRFRAME = BLOCKS.register("airframe", () -> new AirframeBlock(AirframeBlock.defaultProperties()));
    public static final DeferredItem<AirframeItem> AIRFRAME_ITEM = ITEMS.register("airframe", () -> new AirframeItem(AIRFRAME.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AirframeBlockEntity>> AIRFRAME_ENTITY =
            BLOCK_ENTITIES.register("airframe", () -> BlockEntityType.Builder.of(AirframeBlockEntity::new, AIRFRAME.get()).build(null));

    public static final DeferredItem<AirframeCoverItem> AIRFRAME_COVER = ITEMS.register("airframe_cover", () -> new AirframeCoverItem(new Item.Properties()));

    /** Airframes with covers lay cells and take them away: there is no item. */
    public static final DeferredBlock<CellBlock> CELL = BLOCKS.register("cell", () -> new CellBlock(CellBlock.defaultProperties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CellBlockEntity>> CELL_ENTITY =
            BLOCK_ENTITIES.register("cell", () -> BlockEntityType.Builder.of(CellBlockEntity::new, CELL.get()).build(null));

    public static final DeferredBlock<PlateBlock> COCKPIT_PLATE = BLOCKS.register("cockpit_plate",
            () -> ModList.get().isLoaded("drivebysable") ? CablePlateBlock.make() : new PlateBlock(PlateBlock.defaultProperties()));
    public static final DeferredItem<PlateItem> COCKPIT_PLATE_ITEM = ITEMS.register("cockpit_plate", () -> new PlateItem(COCKPIT_PLATE.get(), new Item.Properties()));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PlateBlockEntity>> COCKPIT_PLATE_ENTITY =
            BLOCK_ENTITIES.register("cockpit_plate", () -> BlockEntityType.Builder.of(PlateBlockEntity::new, COCKPIT_PLATE.get()).build(null));

    public static final DeferredItem<WingDiagramItem> WING_DIAGRAM =
            ITEMS.register("wing_diagram", () -> new WingDiagramItem(new Item.Properties()));
    /** What it does is chosen on its wheel, on the client. */
    public static final DeferredItem<Item> RIGGING_TOOL = ITEMS.registerItem("rigging_tool", RiggingTool::new, new Item.Properties().stacksTo(1));
    // hangs like a painting: no velocity updates, eye height 0 (a ceiling sheet would light itself from inside the block)
    public static final DeferredHolder<EntityType<?>, EntityType<WingDiagramEntity>> WING_DIAGRAM_ENTITY =
            ENTITY_TYPES.register("wing_diagram", () -> EntityType.Builder.<WingDiagramEntity>of(WingDiagramEntity::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F).eyeHeight(0.0F).clientTrackingRange(10).updateInterval(Integer.MAX_VALUE).fireImmune()
                    .build("wing_diagram"));

    /** The manual: GuideME's book, its pages in assets/create_aerospace/guides. */
    public static final ResourceLocation MANUAL = ResourceLocation.fromNamespaceAndPath(CreateAerospace.MOD_ID, "manual");
    /** The manual, every item of ours in the order they are registered, then the consoles drawn beforehand; beside Create Simulated's tab. */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.create_aerospace"))
            .icon(() -> WING_DIAGRAM.toStack())
            .withTabsBefore(ResourceLocation.fromNamespaceAndPath("simulated", "main_tab"))
            .displayItems((parameters, out) -> {
                out.accept(Guides.createGuideItem(MANUAL));
                ITEMS.getEntries().forEach(i -> out.accept(i.get()));
                Blueprints.all(parameters.holders()).forEach(out::accept);
            })
            .build());

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITY_TYPES.register(modBus);
        COMPONENTS.register(modBus);
        TABS.register(modBus);
    }
}
