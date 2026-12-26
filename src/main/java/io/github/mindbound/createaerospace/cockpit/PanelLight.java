package io.github.mindbound.createaerospace.cockpit;

import dev.mccastle91.createcontrolling.api.ConsoleApi;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.element.PanelElementType;
import dev.mccastle91.createcontrolling.panel.element.ReceiverElement;
import io.github.mindbound.createaerospace.CreateAerospace;

/** A lamp for the whole cockpit: a block of plates gives as much light as the brightest one on it. On Control Panels' own consoles it only shines itself, as their lamps do. */
public final class PanelLight extends ReceiverElement {

    static final float WIDTH = 4, DEPTH = 2, HEIGHT = 0.75f;
    private static PanelElementType<PanelLight> kind;

    private PanelLight(PanelElementType<?> type) {
        super(type);
    }

    public static PanelElementType<PanelLight> kind() {
        return kind;
    }

    /** In common setup's queue, as {@link Instrument#register}. */
    public static void register() {
        kind = ConsoleApi.registerComponent(CreateAerospace.MOD_ID + ":panel_light", PanelLight::new, WIDTH, DEPTH, HEIGHT);
        ConsoleApi.setCost(kind, "minecraft:redstone_lamp", 1);
        ConsoleApi.addSignalListener((console, part, strength) -> {
            if (part instanceof PanelLight) {
                shine(console);
            }
        });
        ConsoleApi.addLayoutListener(PanelLight::shine); // one was put on or taken off
    }

    private static void shine(PanelBlockEntity console) {
        if (console instanceof PlateBlockEntity plate) {
            plate.shine();
        }
    }

    /** Turned round it is on until a signal comes, so also without any. */
    @Override
    public boolean invertible() {
        return true;
    }
}
