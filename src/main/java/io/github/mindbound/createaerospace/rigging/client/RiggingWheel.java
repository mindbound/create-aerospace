package io.github.mindbound.createaerospace.rigging.client;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.client.AirframePainting;
import io.github.mindbound.createaerospace.airframe.client.AirframePulling;
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import io.github.mindbound.createaerospace.rigging.WheelLayout;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Button;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Entry;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Function;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Group;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Switch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.List;

/** The Rigging Tool's wheel: open as long as its key is held. The sector pointed at when the key comes up is what the tool does from then on; the game goes on behind it. */
final class RiggingWheel extends Screen {

    private static final int DARK = 0xD0161C26, LIT = 0xE0303B4D, TEXT = 0xFFDEE2E8, QUIET = 0xFFBEC4CE, IDLE = 0xFF7C8594;
    /** Half of what is left free between two sectors. */
    private static final float APART = 1;
    private static final Function[] FUNCTIONS = Function.values();
    private static final WheelLayout LAYOUT = new WheelLayout(Arrays.stream(Group.values()).mapToInt(g -> (int) Arrays.stream(FUNCTIONS).filter(f -> f.group == g).count()).toArray());

    @Nullable
    private final Component aimed;
    /** A frame of the body it was aimed at, for how that is drawn. */
    @Nullable
    private final AirframeBlockEntity body = AirframePulling.aimed() instanceof AirframeBlockEntity f ? f : AirframePainting.frameAt();
    /** In the off hand the tool is for a skin only, whatever is chosen. */
    private final boolean chooses = RiggingTool.isTool(Minecraft.getInstance().player.getMainHandItem());
    private int cx, cy, outer, inner;
    /** Icons and the name in the middle twice as large. */
    private boolean large;
    /** The buttons and switches beside the wheel: their left edge, their top, how wide a switch is, how high each is. Without room for their names they are squares. */
    private int left, top, wide, high;
    private boolean named;
    @Nullable
    private Entry pressed;

    RiggingWheel() {
        super(Component.translatable("item.create_aerospace.rigging_tool"));
        Minecraft mc = Minecraft.getInstance();
        aimed = mc.level != null && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? mc.level.getBlockState(hit.getBlockPos()).getBlock().getName() : null;
    }

    @Override
    protected void init() {
        cx = width / 2;
        cy = height / 2;
        outer = Math.min(173, Math.min(cy - 20, cx - 42)); // room for a line under it, and for the squares beside it
        inner = outer / 2;
        large = outer >= 160;
        high = large ? 27 : Math.min(20, (height - 4) / 9 - 2);
        int names = Arrays.stream(Switch.values()).mapToInt(s -> font.width(s.label())).max().orElse(0) + high + 12, room = cx - outer - 10;
        named = names + 4 <= room;
        wide = named ? names : high;
        left = room - wide;
        top = cy - (named ? 7 * (high + 4) : 9 * (high + 2)) / 2;
    }

    /** Where a button or switch lies: x, y, how wide. The buttons share a row if there is room. */
    private int[] place(Entry e) {
        int k = ((Enum<?>) e).ordinal();
        if (e instanceof Button) {
            return named ? new int[] {left + k * (high + 4), top, high} : new int[] {left, top + k * (high + 2), high};
        }
        return named ? new int[] {left, top + 4 + (k + 1) * (high + 4), wide} : new int[] {left, top + (k + 3) * (high + 2), wide};
    }

    private static List<Entry> beside() {
        return java.util.stream.Stream.<Entry>concat(Arrays.stream(Button.values()), Arrays.stream(Switch.values())).toList();
    }

    @Nullable
    private Entry at(double x, double y) {
        for (Entry e : beside()) {
            int[] p = place(e);
            if (x >= p[0] && x < p[0] + p[2] && y >= p[1] && y < p[1] + high) {
                return e;
            }
        }
        // a flick is enough: past the rim it still counts, but not on the side of the buttons
        double r = Math.hypot(x - cx, y - cy);
        return r < inner - 8 || r > outer && x < left + wide + 5 ? null : FUNCTIONS[LAYOUT.toward(x - cx, y - cy)];
    }

    // ---- input -----------------------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        Entry e = at(x, y);
        if (button != 0 || e == null) {
            return Rigging.WHEEL.matchesMouse(button);
        }
        if (e instanceof Function f) {
            choose(f);
            onClose();
            return true;
        }
        if (isIdle(e)) {
            return true;
        }
        click(1);
        pressed = e;
        if (e == Button.VALUES) {
            if (Rigging.chosen.group == Group.WIRES) { // where there is no undo
                Rigging.chosen = Function.PULL_POINTS;
            }
            minecraft.setScreen(new RiggingValues(body));
        } else if (e instanceof Button) {
            Rigging.undo(e == Button.REDO);
        } else if (e == Switch.THICK) {
            PacketDistributor.sendToServer(new AirframeNetwork.Switch(body.getBlockPos(), true));
        } else if (e instanceof Switch s && !Rigging.ON.remove(s)) {
            Rigging.ON.add(s);
        }
        return true;
    }

    /** It would do nothing: there is no solid skin whose look could be changed, no hoop, a function in the off hand, or an undo, which wires don't have, while one is at them. */
    private boolean isIdle(Entry e) {
        return e == Switch.THICK ? body == null || body.isRemoved() || !body.isWalled() : e == Button.VALUES ? !chooses || body == null || body.isRemoved() || body.hasKeptData() : e instanceof Function ? !chooses : e instanceof Button && chooses && Rigging.chosen.group == Group.WIRES;
    }

    private boolean isOn(Entry e) {
        return e == Switch.THICK ? !isIdle(e) && body.isSolid() : e instanceof Switch s && Rigging.isOn(s);
    }

    /** The key came up. */
    private boolean letGo() {
        Window window = minecraft.getWindow();
        // a window that loses its focus lets go of all keys: that chooses nothing
        if (minecraft.isWindowActive() && at(minecraft.mouseHandler.xpos() * width / window.getScreenWidth(), minecraft.mouseHandler.ypos() * height / window.getScreenHeight()) instanceof Function f) {
            choose(f);
        }
        onClose();
        return true;
    }

    private void choose(Function f) {
        if (isIdle(f)) {
            return;
        }
        if (f != Rigging.chosen) {
            click(1.4F);
        }
        Rigging.chosen = f;
    }

    private void click(float pitch) {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        return Rigging.WHEEL.matches(key, scan) || super.keyPressed(key, scan, modifiers); // Tab would go from button to button
    }

    @Override
    public boolean keyReleased(int key, int scan, int modifiers) {
        return Rigging.WHEEL.matches(key, scan) && letGo();
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        pressed = null;
        return Rigging.WHEEL.matchesMouse(button) && letGo();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- drawing ---------------------------------------------------------------------------------------------------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x50101418);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        Entry under = at(mouseX, mouseY);
        Function shown = chooses && under instanceof Function f ? f : Rigging.shown();
        VertexConsumer out = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        float thin = outer / 173F;
        for (int k = 0; k < FUNCTIONS.length; k++) {
            Function f = FUNCTIONS[k];
            sector(out, pose, inner, outer, LAYOUT.start(k), LAYOUT.end(k), mix(DARK, f.color(), !chooses ? 0 : (f == Rigging.chosen ? 0.4F : 0) + (f == under ? 0.2F : 0)));
        }
        for (Group group : Group.values()) {
            int first = -1, last = 0;
            for (int k = 0; k < FUNCTIONS.length; k++) {
                if (FUNCTIONS[k].group == group) {
                    first = first < 0 ? k : first;
                    last = k;
                }
            }
            sector(out, pose, inner - 7 * thin, inner - 3 * thin, LAYOUT.start(first), LAYOUT.end(last), group.color);
        }
        sector(out, pose, 0, inner - 10 * thin, 0, 360, DARK);
        g.flush(); // sprites are drawn at once, these shapes only when asked for
        for (int k = 0; k < FUNCTIONS.length; k++) {
            sectorLabel(g, FUNCTIONS[k], (LAYOUT.start(k) + LAYOUT.end(k)) / 2);
        }
        middle(g, shown);
        for (Entry e : beside()) {
            int[] p = place(e);
            boolean on = isOn(e), idle = isIdle(e);
            Rigging.box(g, p[0], p[1], p[2], high, on || e == pressed ? mix(DARK, e.color(), 0.4F) : e == under && !idle ? LIT : DARK);
            if (on) {
                g.fill(p[0], p[1] + 1, p[0] + 2, p[1] + high - 1, e.color());
            }
            icon(g, e, p[0] + (high - 16) / 2, p[1] + (high - 16) / 2, 16);
            if (named && e instanceof Switch) {
                g.drawString(font, e.label(), p[0] + high + 2, p[1] + (high - 8) / 2, idle ? IDLE : TEXT);
            }
        }
        Component line = under instanceof Function && !chooses ? Component.translatable(Rigging.KEY + "other_hand") : under == null ? Component.translatable(Rigging.KEY + "hint", Rigging.WHEEL.getTranslatedKeyMessage())
                : under instanceof Function || named && under instanceof Switch ? under.tip() : Component.translatable(Rigging.KEY + "named", under.label(), under.tip());
        List<FormattedCharSequence> lines = font.split(line, width - 16);
        int most = lines.stream().mapToInt(font::width).max().orElse(0), y = Math.min(cy + outer + 6, height - 3 - 9 * lines.size());
        Rigging.box(g, cx - most / 2 - 5, y - 3, most + 10, 9 * lines.size() + 4, DARK); // on a small screen it lies on the hotbar
        for (int i = 0; i < lines.size(); i++) {
            g.drawCenteredString(font, lines.get(i), cx, y + 9 * i, TEXT);
        }
    }

    private void sectorLabel(GuiGraphics g, Function f, double degrees) {
        double a = Math.toRadians(degrees), r = (inner + outer) / 2.0;
        int x = cx + (int) Math.round(r * Math.sin(a)), y = cy - (int) Math.round(r * Math.cos(a)), size = large ? 32 : 16;
        List<FormattedCharSequence> lines = outer < 100 ? List.of() : font.split(f.brief(), Math.max(40, outer / 3)); // clear of the sector's edges; on a tiny wheel the middle alone names it
        int upper = y - (size + 3 + lines.size() * 9) / 2;
        icon(g, f, x - size / 2, upper, size);
        for (int i = 0; i < lines.size(); i++) {
            g.drawCenteredString(font, lines.get(i), x, upper + size + 3 + i * 9, isIdle(f) ? IDLE : f == Rigging.chosen ? 0xFFFFFFFF : TEXT);
        }
    }

    private void icon(GuiGraphics g, Entry e, int x, int y, int size) {
        RenderSystem.enableBlend(); // a sprite leaves it as it is, and what was drawn before has turned it off
        g.setColor(1, 1, 1, isIdle(e) ? 0.35F : 1);
        e.icon(g, x, y, size);
        g.setColor(1, 1, 1, 1);
    }

    /** What the tool does, or would do if the key were let go now, and what it was aimed at. */
    private void middle(GuiGraphics g, Function f) {
        int size = large ? 48 : 16, y = cy - (large ? 58 : 25), most = 2 * (inner - 14);
        int pixels = (int) minecraft.getWindow().getGuiScale(); // of the screen, for one of ours: letters only as large as whole ones of them make
        float k = Math.max(1, (int) (pixels * Math.min(large ? 2 : 1, most / (float) font.width(f.label())))) / (float) pixels;
        f.icon(g, cx - size / 2, y, size);
        y += size + (large ? 6 : 3);
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(k, k, 1);
        g.drawCenteredString(font, f.label(), 0, 0, 0xFFFFFFFF);
        g.pose().popPose();
        y += Math.round(9 * k) + 2;
        g.drawCenteredString(font, f.group.label(), cx, y, f.color());
        if (aimed != null && large) {
            g.drawCenteredString(font, font.substrByWidth(aimed, most - 24).getString(), cx, y + 15, QUIET);
        }
    }

    private static int mix(int from, int to, float share) {
        int color = 0;
        for (int s = 0; s < 24; s += 8) {
            color |= Mth.lerpInt(share, from >> s & 255, to >> s & 255) << s;
        }
        return from & 0xFF000000 | color;
    }

    /** A piece of a ring, or a whole disc, with an edge one pixel of the screen wide in which it fades out. */
    private void sector(VertexConsumer out, Matrix4f pose, float r0, float r1, double from, double to, int color) {
        boolean whole = to - from >= 360;
        int n = Math.max(2, (int) ((to - from) / 3)), clear = color & 0xFFFFFF;
        float fade = (float) (1 / minecraft.getWindow().getGuiScale()), gap = whole ? 0 : APART;
        float[][] in0 = arc(r0, from, to, gap, n), in1 = arc(r1, from, to, gap, n), out0 = arc(Math.max(0, r0 - fade), from, to, gap - fade, n), out1 = arc(r1 + fade, from, to, gap - fade, n);
        for (int i = 0; i < n; i++) {
            quad(out, pose, in0[i], in0[i + 1], in1[i + 1], in1[i], color, color);
            quad(out, pose, in1[i], in1[i + 1], out1[i + 1], out1[i], color, clear);
            if (r0 > 0) {
                quad(out, pose, out0[i], out0[i + 1], in0[i + 1], in0[i], clear, color);
            }
        }
        if (!whole) {
            quad(out, pose, in0[0], in1[0], out1[0], out0[0], color, clear);
            quad(out, pose, in1[n], in0[n], out0[n], out1[n], color, clear);
        }
    }

    /** Points on a circle, clockwise, their ends {@code gap} away from the two rays, so that two neighbors have parallel edges. */
    private float[][] arc(float r, double from, double to, float gap, int n) {
        float[][] points = new float[n + 1][];
        double off = r <= Math.abs(gap) ? 0 : Math.asin(gap / r), a0 = Math.toRadians(from) + off, a1 = Math.toRadians(to) - off;
        for (int i = 0; i <= n; i++) {
            double a = a0 + (a1 - a0) * i / n;
            points[i] = new float[] {(float) (cx + r * Math.sin(a)), (float) (cy - r * Math.cos(a))};
        }
        return points;
    }

    /** Counterclockwise as seen, or it isn't drawn; the first two corners in one color, the others in another one. */
    private static void quad(VertexConsumer out, Matrix4f pose, float[] a, float[] b, float[] c, float[] d, int ab, int cd) {
        out.addVertex(pose, a[0], a[1], 0).setColor(ab);
        out.addVertex(pose, b[0], b[1], 0).setColor(ab);
        out.addVertex(pose, c[0], c[1], 0).setColor(cd);
        out.addVertex(pose, d[0], d[1], 0).setColor(cd);
    }
}
