package io.github.mindbound.createaerospace.compat;

import com.george_vi.electroenergetics.client.WireRenderer;

/** Electro Energetics' wires, which are no blocks. Loaded only with that mod. */
public final class EnergeticsWires {

    private EnergeticsWires() {}

    /** One that wasn't drawn is built anew only once an end of it moves. */
    public static void drawAgain() {
        WireRenderer.recreateVisuals();
    }
}
