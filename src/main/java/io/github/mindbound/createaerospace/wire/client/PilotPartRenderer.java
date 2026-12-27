package io.github.mindbound.createaerospace.wire.client;

import dev.mccastle91.createcontrolling.api.client.ComponentRenderer;
import dev.mccastle91.createcontrolling.api.client.PartRenderContext;
import dev.mccastle91.createcontrolling.client.ComponentPainter;
import io.github.mindbound.createaerospace.wire.ConsoleControls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.PilotPart;
import io.github.mindbound.createaerospace.wire.Wires;

/** The stick and the pedals of a console: boxes, as a part's painter draws no models. */
final class PilotPartRenderer implements ComponentRenderer<PilotPart> {

    /** How far the stick leans and the pedals' bar turns, and how high over the console the stick does. */
    private static final float LEAN = 20, BAR = 14, PIVOT = 1.5f;
    private static final int DARK = 0xFF3A3D44, STEEL = 0xFFB4B8C0, BRASS = 0xFFD8A24A, GRIP = 0xFF26272B, BUTTON = 0xFFC0392B;

    @Override
    public void render(PilotPart part, PartRenderContext context) {
        ComponentPainter p = context.painter();
        ConsoleControls controls = ConsoleControls.on(context.console()) instanceof ConsoleControls c && c.isIt(part) ? c : null; // another one stands still
        int light = context.light();
        if (part.device == Device.PEDALS) {
            p.box(4, 0, 0, 6, 3, 1, context.iron(), DARK, light);
            p.push();
            p.translate(5, 1.5f, 0);
            p.rotateZ(-BAR * lean(controls, Wires.YAW, context));
            p.box(-5, -0.5f, 1, 5, 0.5f, 2, context.iron(), STEEL, light);
            for (int side : new int[] {-1, 1}) {
                p.box(4 * side - 1, -0.5f, 2, 4 * side + 1, 0.5f, 5, context.plain(), GRIP, light);
            }
            p.pop();
            return;
        }
        p.box(0, 0, 0, 4, 4, 1, context.iron(), DARK, light);
        p.box(1, 0.5f, 1, 3, 1.5f, 2, context.iron(), BRASS, light); // the wires for pitch hold here, those for roll behind
        p.box(1.5f, 2.5f, 1, 2.5f, 3.5f, 2, context.iron(), BRASS, light);
        p.push();
        p.translate(2, 2, PIVOT);
        p.rotateX(-LEAN * lean(controls, Wires.PITCH, context));
        p.rotateZ(90); // there is no turn about the third axis
        p.rotateX(LEAN * lean(controls, Wires.ROLL, context));
        p.rotateZ(-90);
        p.translate(0, 0, -PIVOT);
        p.box(-0.5f, -0.5f, 1, 0.5f, 0.5f, 5, context.iron(), STEEL, light);
        p.box(-1, -1, 5, 1, 1, 8, context.plain(), GRIP, light);
        p.pop();
    }

    private static float lean(ConsoleControls controls, int part, PartRenderContext context) {
        return controls == null ? 0 : controls.lean(part, context.partialTick());
    }

    @Override
    public int designerColor(PilotPart part) {
        return STEEL;
    }
}
