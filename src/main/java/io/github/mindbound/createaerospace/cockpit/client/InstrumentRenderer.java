package io.github.mindbound.createaerospace.cockpit.client;

import dev.mccastle91.createcontrolling.api.client.ComponentRenderer;
import dev.mccastle91.createcontrolling.api.client.PartRenderContext;
import dev.mccastle91.createcontrolling.client.ComponentPainter;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.Readings.Attitude;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart.Face;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Draws the flight instruments. What stays is painted: a face for each, and over it the front of the case with a round hole ({@code textures/block/instrument}). What
 * moves is drawn here, in the same pixels: 8 to a unit, 32 to a small dial and 48 to a large one. All measures below are in these pixels, from the top left corner.
 */
final class InstrumentRenderer implements ComponentRenderer<InstrumentPart> {

    private static final float PX = 1 / 8f;
    /** Heights: of the face, of what is printed on it, of the hands, and of the case's front. */
    private static final float FACE = 2, PRINT = 2.4f, HAND = 2.8f, HUB = 3.6f, FRONT = 4;

    private static final int WHITE = 0xFFFFFFFF, SKY = 0xFF4A86C5, GROUND = 0xFF7A4E2A, LINE = 0xFFF2F0E6, AMBER = 0xFFF2A33A, RED = 0xFFC8281E, GREEN = 0xFF4A9C3E;

    /** The colors of what moves, one set for each face. */
    private record Look(int side, int ink, int soft, int hand, int hub, int window, int digits) {}

    private static final Look BLACK = new Look(0xFF2A2C31, 0xFFF2F0E6, 0xFF85888F, AMBER, 0xFF4A4D55, 0xFF050506, 0xFFF2F0E6),
            CREAM = new Look(0xFF4C4A47, 0xFF26211C, 0xFF948A74, 0xFFB3261E, 0xFF5A3A22, 0xFF26211C, 0xFFF2F0E6);

    @Override
    public void render(InstrumentPart part, PartRenderContext context) {
        new Pen(part, context).draw(Flight.of(context.console(), part, context.partialTick()));
    }

    @Override
    public int designerColor(InstrumentPart part) {
        return part.face() == Face.BLACK ? 0xFF17181B : 0xFFE9DFC8;
    }

    private static final class Pen {

        private final InstrumentPart part;
        private final ComponentPainter painter;
        private final TextureAtlasSprite plain, print = sprite("print");
        private final Look look;
        private final boolean large;
        private final int size, middle, hole; // the case's side, half of it, and how far from the middle one sees in
        private final int light, shine; // of the case, and of face and hands

        Pen(InstrumentPart part, PartRenderContext context) {
            this.part = part;
            painter = context.painter();
            plain = context.plain();
            look = part.face() == Face.BLACK ? BLACK : CREAM;
            large = part.isLarge();
            size = large ? 48 : 32;
            middle = size / 2;
            hole = large ? 21 : 14;
            light = context.light();
            shine = part.isPainted() ? ComponentPainter.FULL_BRIGHT : light;
        }

        void draw(Flight.Shown now) {
            Instrument is = part.instrument;
            for (int i = 0; i < 4; i++) {
                painter.push();
                painter.translate(middle * PX, middle * PX, 0);
                painter.rotateZ(90 * i);
                painter.translate(-middle * PX, -middle * PX, 0);
                painter.rotateX(90); // up the side
                painter.plate(0, 0, size * PX, FRONT * PX, 0, plain, look.side, light);
                painter.plate(0, 0, size * PX, FRONT * PX, (0.4f - size) * PX, plain, look.side, light); // the one across, from inside, clear of the side of a part that touches
                painter.pop();
            }
            if (is == Instrument.ATTITUDE) {
                ball(now.attitude());
            } else {
                whole(sprite(is.picture(part.scale(), large, part.face())), FACE, shine);
                if (is == Instrument.ENGINE_GAUGE) { // set by the player, there without an engine too
                    double red = Instrument.redLine(part.redLine(), part.scale());
                    arc(red, is.angle(part.scale(), part.scale()), RED);
                    bar(red);
                }
                if (is == Instrument.HEADING && now.known()) {
                    card(now.attitude().heading());
                } else if (now.knows(is)) {
                    hands(is, now);
                }
            }
            if (!now.knows(is)) {
                flag();
            }
            painter.cutout(true);
            whole(sprite("case" + Instrument.kind(large, part.face())), FRONT, light);
            painter.cutout(false);
        }

        private void hands(Instrument is, Flight.Shown now) {
            switch (is) {
                case AIRSPEED -> {
                    double[] at = Instrument.stall(now.stall(), part.scale());
                    arc(at[1], is.angle(part.scale(), part.scale()), GREEN);
                    bar(at[0]);
                    hand(is.angle(now.airspeed(), part.scale()), hole - 2);
                }
                case LIFT_GAUGE -> hand(is.angle(now.share(), 0), hole - 2);
                case HEIGHT_OVER_GROUND -> hand(is.angle(now.ground(), 0), hole - 2);
                case VERTICAL_SPEED -> hand(is.angle(now.climb(), part.scale()), hole - 2);
                case ALTIMETER -> {
                    turned(is.angle(now.height(), 0), () -> box(-1, 2 - hole, 1, large ? -11 : -8, HAND, HAND + 0.6f, look.hand));
                    window(String.valueOf(Mth.floor(now.height())));
                }
                case TILT -> hand(is.angle(now.linked().value(), 0), hole - 2);
                case ENGINE_GAUGE -> hand(is.angle(now.linked().value(), part.scale()), hole - 2);
                case HOVER -> {
                    double way = Math.atan2(now.drift().right(), now.drift().ahead());
                    float out = (float) Instrument.hover(now.drift().speed(), large);
                    turned(Math.toDegrees(way), () -> box(large ? -1 : -0.5f, -out, large ? 1 : 0.5f, 0, PRINT, HAND, look.hand));
                    dot(round(out, way), HAND, HAND + 0.6f, look.hand);
                }
                case ATTITUDE, HEADING -> {} // drawn whole
                case TURN_AND_SLIP -> {
                    // the ball in its tube, bent as it is painted
                    double half = (large ? 17 : 11) - (large ? 3.5 : 2.5), bend = large ? 30 : 20, x = half * Mth.clamp(now.ball() / 10, -1, 1);
                    dot(new float[] {middle + (float) x, middle + (float) ((large ? 12.5 : 8.5) - (bend - Math.sqrt(bend * bend - x * x)))}, PRINT, HAND, LINE);
                    hand(is.angle(now.turn(), part.scale()), hole - (large ? 6 : 5));
                }
            }
        }

        private void hand(double angle, int length) {
            int hub = large ? 2 : 1;
            turned(angle, () -> box(-1, -length, 1, 2 * hub, HAND, HAND + 0.6f, look.hand));
            box(middle - hub, middle - hub, middle + hub, middle + hub, HAND, HUB, look.hub);
        }

        private void dot(float[] at, float z0, float z1, int color) {
            if (large) {
                box(at[0] - 2.5f, at[1] - 1.5f, at[0] + 2.5f, at[1] + 1.5f, z0, z1, color);
                box(at[0] - 1.5f, at[1] - 2.5f, at[0] + 1.5f, at[1] + 2.5f, z0, z1, color);
            } else {
                box(at[0] - 1.5f, at[1] - 1.5f, at[0] + 1.5f, at[1] + 1.5f, z0, z1, color);
            }
        }

        /** Over a part of a round scale. */
        private void arc(double from, double to, int color) {
            int steps = (int) Math.ceil((to - from) / 9); // none for what isn't a number
            float in = hole - (large ? 2 : 1), out = hole + 0.5f;
            for (int i = 0; i < steps; i++) {
                double a = Math.toRadians(from + (to - from) * i / steps), b = Math.toRadians(from + (to - from) * (i + 1) / steps);
                polygon(List.of(round(in, a), round(out, a), round(out, b), round(in, b)), PRINT, color);
            }
        }

        /** Across a round scale: where a wing stalls, or an engine's red line. */
        private void bar(double at) {
            if (!Double.isNaN(at)) {
                turned(at, () -> box(large ? -1.5f : -1, -hole, large ? 1.5f : 1, (large ? 6 : 4) - hole, PRINT, PRINT + 0.2f, RED));
            }
        }

        private float[] round(float r, double angle) {
            return new float[] {middle + r * (float) Math.sin(angle), middle - r * (float) Math.cos(angle)};
        }

        /** The compass card, turned against the craft's heading under a fixed mark. */
        private void card(double heading) {
            for (int i = 0; i < 36; i += large ? 1 : 3) {
                double a = 10 * i - heading;
                if (i % 9 == 0) {
                    int side = large ? 6 : 5, letter = i / 9;
                    turned(a, () -> glyph(letter, large ? 2 : 3, -side / 2f, 2 - hole, side, side, letter == 0 ? look.hand : look.ink, PRINT));
                } else {
                    boolean major = i % 3 == 0;
                    turned(a, () -> plate(major ? -1 : -0.5f, 1 - hole, major ? 1 : 0.5f, (large ? major ? 5 : 3 : 3) - hole, PRINT, major ? look.ink : look.soft));
                }
            }
            for (int i = 0; i < (large ? 3 : 2); i++) { // the mark
                float w = (large ? 3 : 2) - i;
                box(middle - w, middle - hole - 1 + i, middle + w, middle - hole + i, HAND, HAND + 0.6f, look.hand);
            }
            if (large) {
                window(String.format(Locale.ROOT, "%03d", Math.floorMod(Math.round(heading), 360)));
            } else { // the craft, from above
                box(middle - 1, middle - 4, middle + 1, middle + 4, PRINT, HAND, look.hand);
                box(middle - 5, middle - 2, middle + 5, middle, PRINT, HAND, look.hand);
                box(middle - 2, middle + 3, middle + 2, middle + 4, PRINT, HAND, look.hand);
            }
        }

        /** Sky and ground behind a small airplane that stays; the bank's marks turn with them under a mark on the case. */
        private void ball(Attitude at) {
            double roll = Math.toRadians(at.roll());
            float right = (float) Math.sin(roll), down = (float) Math.cos(roll); // what is down in the world, on the dial
            float degree = hole / 30f, edge = hole + 1.5f, horizon = Mth.clamp((float) at.pitch() * degree, -hole * 0.82f, hole * 0.82f);
            List<float[]> all = List.of(new float[] {0, 0}, new float[] {size, 0}, new float[] {size, size}, new float[] {0, size});
            float at0 = middle * right + middle * down + horizon;
            polygon(clipped(all, right, down, at0), FACE, SKY);
            polygon(clipped(all, -right, -down, -at0), FACE, GROUND);
            turned(-at.roll(), () -> {
                float half = (float) Math.sqrt(edge * edge - horizon * horizon) - 0.5f;
                plate(-half, horizon - 0.5f, half, horizon + 0.5f, PRINT, LINE);
                for (int v = -80; v <= 80; v += 10) {
                    float y = (float) (at.pitch() - v) * degree;
                    if (v != 0 && Math.abs(y) < hole * 0.72f) {
                        float w = (large ? 3 : 2) + Math.abs(v) / (large ? 10f : 20f); // longer the steeper, or 30 and 60 degrees look alike
                        plate(-w, y - 0.5f, w, y + 0.5f, PRINT, LINE);
                    }
                }
            });
            for (int v : large ? new int[] {-60, -45, -30, -20, -10, 0, 10, 20, 30, 45, 60} : new int[] {-60, -30, 0, 30, 60}) {
                boolean major = v % 30 == 0;
                turned(v - at.roll(), () -> plate(major ? -1 : -0.5f, -hole - 1, major ? 1 : 0.5f, (large ? major ? 4 : 2 : 3) - hole, PRINT, LINE));
            }
            for (int i = 0; i < (large ? 3 : 2); i++) { // the mark
                box(middle - 1 - i, middle - hole + (large ? 5 : 3) + i, middle + 1 + i, middle - hole + (large ? 6 : 4) + i, HAND, HAND + 0.6f, AMBER);
            }
            int wing = large ? 13 : 9, gap = large ? 5 : 4;
            box(middle - wing, middle - 1, middle - gap, middle + 1, HAND, HAND + 0.6f, AMBER);
            box(middle + gap, middle - 1, middle + wing, middle + 1, HAND, HAND + 0.6f, AMBER);
            box(middle - 1, middle - 1, middle + 1, middle + 1, HAND, HAND + 0.6f, AMBER);
        }

        private void window(String text) {
            boolean high = large && text.length() < 4;
            int w = text.length() * (high ? 5 : 4) - 1, h = high ? 7 : 5, x = middle - (w + 1) / 2, y = middle - (h + 1) / 2;
            box(x - 3, y - 3, x + w + 3, y + h + 3, PRINT, HAND, look.soft);
            plate(x - 2, y - 2, x + w + 2, y + h + 2, HAND + 0.1f, look.window);
            write(text, high, x, y, HUB, look.digits); // over the hand, which reaches into five places
        }

        /** Where an instrument has nothing to go by it says so. */
        private void flag() {
            box(middle - 8, middle - 4, middle + 7, middle + 3, HAND, HUB, RED);
            write("OFF", false, middle - 6, middle - 3, HUB + 0.1f, WHITE);
        }

        // ---- pixels to the painter's units

        private void write(String text, boolean high, float x, float y, float z, int color) {
            for (int i = 0; i < text.length(); i++) {
                glyph("0123456789-OF".indexOf(text.charAt(i)), high ? 0 : 1, x + i * (high ? 5 : 4), y, high ? 4 : 3, high ? 7 : 5, color, z);
            }
        }

        /** One of the sheet's white signs, a cell of 8 x 8 each. */
        private void glyph(int column, int row, float x, float y, int w, int h, int color, float z) {
            float u = 8 * column / 128f * 16, v = 8 * row / 32f * 16;
            painter.cutout(true);
            painter.textured(x * PX, y * PX, (x + w) * PX, (y + h) * PX, z * PX, print, u, v, u + w / 128f * 16, v + h / 32f * 16, color, shine);
            painter.cutout(false);
        }

        private void whole(TextureAtlasSprite sprite, float z, int light) {
            painter.textured(0, 0, size * PX, size * PX, z * PX, sprite, 0, 0, 16, 16, WHITE, light);
        }

        private void box(float x0, float y0, float x1, float y1, float z0, float z1, int color) {
            painter.box(x0 * PX, y0 * PX, z0 * PX, x1 * PX, y1 * PX, z1 * PX, plain, color, shine);
        }

        private void plate(float x0, float y0, float x1, float y1, float z, int color) {
            painter.plate(x0 * PX, y0 * PX, x1 * PX, y1 * PX, z * PX, plain, color, shine);
        }

        private void polygon(List<float[]> points, float z, int color) {
            painter.polygon(points.stream().map(p -> new float[] {p[0] * PX, p[1] * PX}).toArray(float[][]::new), z * PX, plain, color, shine);
        }

        /** What {@code draw} draws about the point (0, 0), turned clockwise and put in the middle of the dial. */
        private void turned(double degrees, Runnable draw) {
            painter.push();
            painter.translate(middle * PX, middle * PX, 0);
            painter.rotateZ((float) degrees);
            draw.run();
            painter.pop();
        }
    }

    /** The part of a convex outline where x nx + y ny is at most d. */
    private static List<float[]> clipped(List<float[]> outline, float nx, float ny, float d) {
        List<float[]> in = new ArrayList<>();
        for (int i = 0; i < outline.size(); i++) {
            float[] a = outline.get(i), b = outline.get((i + 1) % outline.size());
            float da = a[0] * nx + a[1] * ny - d, db = b[0] * nx + b[1] * ny - d;
            if (da <= 0) {
                in.add(a);
            }
            if (da < 0 && db > 0 || da > 0 && db < 0) {
                float t = da / (da - db);
                in.add(new float[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t});
            }
        }
        return in;
    }

    private static TextureAtlasSprite sprite(String name) {
        return ComponentPainter.sprite(CreateAerospace.id("block/instrument/" + name));
    }
}
