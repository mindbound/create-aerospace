package io.github.mindbound.createaerospace.cockpit;

import dev.mccastle91.createcontrolling.item.PanelBlueprintItem;
import dev.mccastle91.createcontrolling.panel.PanelLayout;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElementType;
import dev.mccastle91.createcontrolling.panel.element.PanelElements;
import dev.mccastle91.createcontrolling.registry.CCContent;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.PilotPart;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Consoles drawn beforehand, on Control Panels' own blueprints: each fills one plate, or one of that mod's whole, straight consoles. The places are chosen from the seat right behind the block: pedals hide what
 * is below 10 in front, a dial on a side can't be read, and a plate at a side covers the outer 2 units.
 */
public final class Blueprints {

    private Blueprints() {}

    /** The same ones each time: a creative tab made anew has to know those that were taken from it before. */
    public static List<ItemStack> all(HolderLookup.Provider registries) {
        return List.of(
                stack("six", registries, small(Instrument.AIRSPEED, 2, 1), small(Instrument.ATTITUDE, 6, 1), small(Instrument.ALTIMETER, 10, 1),
                        small(Instrument.TURN_AND_SLIP, 2, 5), small(Instrument.HEADING, 6, 5), small(Instrument.VERTICAL_SPEED, 10, 5)),
                stack("large_horizon", registries, small(Instrument.AIRSPEED, 1, 1), large(Instrument.ATTITUDE, 5, 1), small(Instrument.ALTIMETER, 11, 1),
                        small(Instrument.TURN_AND_SLIP, 1, 5), large(Instrument.HEADING, 5, 7), small(Instrument.VERTICAL_SPEED, 11, 5)),
                stack("hover", registries, large(Instrument.HOVER, 2, 1), large(Instrument.ENGINE_GAUGE, 8, 1), small(Instrument.HEIGHT_OVER_GROUND, 4, 7), small(Instrument.VERTICAL_SPEED, 8, 7)),
                stack("controls", registries, part(PilotPart.kind(Device.PEDALS), 3, 2.5F), part(PilotPart.kind(Device.STICK), 6, 8)),
                // alike from both ends, so it goes on the left and on the right; low, or the lever stands before a dial
                stack("engine", registries, stops(PanelElements.TOGGLE_SWITCH, 7, 5), stops(PanelElements.T_LEVER, 6, 9)));
    }

    private static PanelElement part(PanelElementType<?> type, float x, float y) {
        PanelElement part = type.create();
        part.setPos(x, y);
        return part;
    }

    private static PanelElement small(Instrument instrument, float x, float y) {
        return part(instrument.type(), x, y);
    }

    private static PanelElement large(Instrument instrument, float x, float y) {
        PanelElement dial = small(instrument, x, y);
        ((InstrumentPart) dial).setOption("size", 1);
        return dial;
    }

    /** Down, as a new one is, it sends all it has: that opens a clutch and stops an Analog Transmission. */
    private static PanelElement stops(PanelElementType<?> type, float x, float y) {
        PanelElement part = part(type, x, y);
        part.setInverted(true);
        return part;
    }

    private static ItemStack stack(String name, HolderLookup.Provider registries, PanelElement... parts) {
        PanelLayout layout = new PanelLayout();
        for (PanelElement part : parts) {
            CompoundTag tag = part.save(registries);
            tag.putUUID("Id", UUID.nameUUIDFromBytes((name + layout.elementCount()).getBytes(StandardCharsets.UTF_8)));
            part.load(tag, registries);
            layout.addElement(part);
        }
        ItemStack stack = new ItemStack(CCContent.PANEL_BLUEPRINT.get());
        PanelBlueprintItem.setDesign(stack, layout, registries);
        stack.set(DataComponents.ITEM_NAME, Component.translatable("item." + CreateAerospace.MOD_ID + ".blueprint." + name));
        return stack;
    }
}
