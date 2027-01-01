package io.github.mindbound.createaerospace.cockpit.client;

import dev.mccastle91.createcontrolling.api.client.ComponentRenderer;
import dev.mccastle91.createcontrolling.api.client.PartRenderContext;
import dev.mccastle91.createcontrolling.client.ComponentPainter;
import io.github.mindbound.createaerospace.cockpit.PanelLight;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.FastColor;

/** A frosted glass with ribs in a dark case, in the pixels of the instruments: 32 x 16 of them, 8 to a unit. */
final class PanelLightRenderer implements ComponentRenderer<PanelLight> {

    private static final float PX = 1 / 8f;
    private static final int CASE = 0xFF2A2A2E, LIT_EDGE = 0xFF817E7E, DARK_EDGE = 0xFF1A1919, SCREW = 0xFF676161, OFF = 0xFF6B675C, ON = 0xFFFFE3A6;

    @Override
    public void render(PanelLight part, PartRenderContext context) {
        ComponentPainter painter = context.painter();
        TextureAtlasSprite plain = context.plain();
        int light = context.light(), on = part.shownStrength(), shine = on > 0 ? ComponentPainter.FULL_BRIGHT : light;
        painter.box(0, 0, 0, 32 * PX, 16 * PX, 4 * PX, plain, CASE, light);
        plate(painter, 0, 0, 32, 1, 4.1f, plain, LIT_EDGE, light);
        plate(painter, 0, 1, 1, 16, 4.1f, plain, LIT_EDGE, light);
        plate(painter, 1, 15, 32, 16, 4.1f, plain, DARK_EDGE, light);
        plate(painter, 31, 1, 32, 15, 4.1f, plain, DARK_EDGE, light);
        for (int x : new int[] {2, 29}) {
            plate(painter, x, 7, x + 1, 9, 4.1f, plain, SCREW, light);
        }
        int glass = FastColor.ARGB32.lerp(on / 15f, OFF, ON);
        painter.box(4 * PX, 3 * PX, 4 * PX, 28 * PX, 13 * PX, 6 * PX, plain, glass, shine);
        for (int x = 6; x < 28; x += 4) {
            plate(painter, x, 3, x + 1, 13, 6.1f, plain, FastColor.ARGB32.lerp(0.25f, glass, CASE), shine);
        }
    }

    private static void plate(ComponentPainter painter, float x0, float y0, float x1, float y1, float z, TextureAtlasSprite plain, int color, int light) {
        painter.plate(x0 * PX, y0 * PX, x1 * PX, y1 * PX, z * PX, plain, color, light);
    }

    @Override
    public int designerColor(PanelLight part) {
        return ON;
    }
}
