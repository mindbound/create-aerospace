package io.github.mindbound.createaerospace.rigging.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeData.Part;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Outline.Grip;
import io.github.mindbound.createaerospace.airframe.client.AirframePulling;
import io.github.mindbound.createaerospace.rigging.Numbers;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Button;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Entry;
import io.github.mindbound.createaerospace.rigging.client.Rigging.Switch;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The numbers of one hoop, or of the end of its body, at the side of the screen, to type or to scroll over; the game goes on behind it. They are changed as by a point that is pulled
 * ({@link AirframePulling.Stroke}). A number being typed is only shown: the server hears of it with Enter or a move to something else, or a hull would be laid in each shape on the way there.
 */
final class RiggingValues extends Screen {

    private static final int WIDE = 190, HEAD = 21, TILES = 24, FOOT = 23, BLUE = Rigging.Group.SHAPE.color, DIM = 0xFF5A6678, SILL = 0xFFFF70D0, TEXT = 0xFFDEE2E8, IDLE = 0xFF7C8594;
    /** Ticks without another notch after which scrolling again is a step of its own to undo. */
    private static final int PAUSE = 20;

    /** What the panel shows: a frame's hoop, or the end of the body past it. */
    private record Page(BlockPos pos, Part part) {}

    /** A row of the panel. */
    private record Value(Grip grip, EditBox box) {}

    /** A number on its way: {@code to} as the frame keeps it, null: nothing is typed yet that is one. */
    private static final class Go {
        final Value of;
        final boolean typed;
        final AirframePulling.Stroke stroke;
        @Nullable Integer to, told;
        int idle;

        Go(Value of, boolean typed, AirframePulling.Stroke stroke) {
            this.of = of;
            this.typed = typed;
            this.stroke = stroke;
        }
    }

    private enum Tile implements Entry {
        BEFORE, AFTER, FIT;

        @Override
        public int color() {
            return BLUE;
        }
    }

    /** Which way along the row is to the right, as the player saw it at first. */
    private final Direction right;
    private final List<Value> values = new ArrayList<>();
    private final List<TileButton> tiles = new ArrayList<>();
    private Page page;
    private AirframeBlockEntity frame;
    private int x0, y0, high, drawing, row, inset;
    private @Nullable Go go;
    /** The number changed last, and the frames that went along: with all alike they go on together, whoever they meet. */
    private @Nullable Value last;
    private List<AirframeBlockEntity> along = List.of();
    private boolean isFilling;
    private @Nullable Value under;
    /** What is left of a scroll wheel that turns by less than a notch at a time. */
    private double scrolled;
    /** Ticks since this was opened, or since its window came to the front. */
    private int settled;
    /** Whether the wheel's key came up since the wheel gave way to this: until then it goes on repeating. */
    private boolean isKeyUp;

    RiggingValues(AirframeBlockEntity of) {
        super(Component.translatable(Rigging.KEY + "values"));
        frame = of;
        page = new Page(of.getBlockPos(), Part.HOOP);
        Direction v = AeroPanelFrame.axes(of.getBlockState()).v();
        Vec3 way = Vec3.atLowerCornerOf(v.getNormal());
        ClientSubLevel craft = Sable.HELPER.getContainingClient(of.getBlockPos());
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        // looking along the row, farther is right; of an upright one up is
        boolean isRight = (craft == null ? way : craft.renderPose().transformNormal(way)).dot(new Vec3(camera.getLookVector()).scale(0.2).subtract(new Vec3(camera.getLeftVector())).add(0, 0.21, 0)) >= 0;
        right = isRight ? v : v.getOpposite();
    }

    // ---- the body ----------------------------------------------------------------------------------------------------

    private boolean isToRight(AirframeBlockEntity f) {
        return AeroPanelFrame.axes(f.getBlockState()).v() == right;
    }

    /** The body's frames from left to right. */
    private List<AirframeBlockEntity> body() {
        List<AirframeBlockEntity> all = AirframeRow.body(frame);
        if (!isToRight(frame)) {
            Collections.reverse(all);
        }
        return all;
    }

    /** The page beside this one; null: there is none, or it is out of reach. */
    private @Nullable Page beside(boolean after) {
        List<AirframeBlockEntity> all = body();
        boolean isRightEnd = page.part == AirframeData.part(isToRight(frame));
        int k = all.indexOf(frame) + (page.part == Part.HOOP ? after ? 1 : -1 : after == isRightEnd ? all.size() : 0);
        while (k >= 0 && k < all.size() && all.get(k).hasKeptData()) {
            k += after ? 1 : -1;
        }
        if (k >= 0 && k < all.size()) {
            return minecraft.player.canInteractWithBlock(all.get(k).getBlockPos(), AirframeNetwork.REACH) ? new Page(all.get(k).getBlockPos(), Part.HOOP) : null;
        }
        boolean one = isToRight(frame) == after;
        return page.part == Part.HOOP && Look.of(frame).side(one).distance() == 0 ? new Page(page.pos, AirframeData.part(one)) : null;
    }

    private void turn(boolean after) {
        finish();
        if (beside(after) instanceof Page p && minecraft.level.getBlockEntity(p.pos) instanceof AirframeBlockEntity f) {
            last = null;
            page = p;
            frame = f;
            refresh();
        }
    }

    /** Whether the page has such a number. */
    private boolean has(Grip grip) {
        boolean hoop = page.part == Part.HOOP;
        if (grip == Grip.LENGTH) {
            Look look = Look.of(frame);
            return !hoop || look.side(true).distance() + look.side(false).distance() > 0;
        }
        return (hoop || frame.shown().outline(page.part) != null) && (grip != Grip.SILL || frame.shown().cover() != null);
    }

    /** A number as it is told, to the right in the row; the same turns it back. */
    private int sided(Grip grip, int n) {
        return grip == Grip.LENGTH && page.part == Part.HOOP && !isToRight(frame) ? -n : n;
    }

    private int told(Grip grip) {
        return sided(grip, grip.told(AirframePulling.value(frame, page.part, grip)));
    }

    private int meant(Grip grip, int told) {
        return grip.meant(sided(grip, told));
    }

    // ---- changes -----------------------------------------------------------------------------------------------------

    /** The frames that a change of this number takes along, this one first. */
    private List<AirframeBlockEntity> along(Value v) {
        return v == last && along.stream().noneMatch(AirframeBlockEntity::isRemoved) ? along : AirframePulling.alike(frame, page.part, v.grip, Rigging.isOn(Switch.ALL_HOOPS));
    }

    private Go go(Value v, boolean typed) {
        if (go == null || go.of != v || go.typed != typed) {
            finish();
            along = along(v);
            last = v;
            go = new Go(v, typed, new AirframePulling.Stroke(along, page.part, v.grip));
        }
        return go;
    }

    private boolean isTyping(Value v) {
        return go != null && go.typed && go.of == v;
    }

    private void typed(Value v, String text) {
        Go g = go(v, true);
        Integer n = Numbers.pixels(text);
        g.to = n == null ? null : meant(v.grip, v.grip == Grip.WIDTH ? 2 * Math.round(n / 2F) : n); // a side moves by whole pixels
        if (g.to != null) {
            g.stroke.show(g.to);
        }
    }

    /** The number on its way is the one that was meant. */
    private void finish() {
        Go g = go;
        go = null;
        if (g != null && g.to == null) {
            g.stroke.takeBack();
        } else if (g != null) {
            if (!g.to.equals(g.told)) {
                g.stroke.send(g.to);
            }
            g.stroke.end();
        }
    }

    /** Whether there was a number half typed, which is forgotten. */
    private boolean takeBack() {
        if (go == null || !go.typed) {
            return false;
        }
        go.to = null;
        finish();
        return true;
    }

    private void undo(boolean redo) {
        if (!takeBack()) {
            finish();
            last = null;
            Rigging.undo(redo);
        }
        refresh();
    }

    private void press(Entry e) {
        if (e instanceof Button) {
            undo(e == Button.REDO);
            return;
        }
        finish();
        last = null;
        if (e == Tile.FIT) {
            PacketDistributor.sendToServer(new AirframeNetwork.Fit(page.pos));
            AirframePulling.undone(); // what was foreseen gives way
        } else if (e == Switch.ALL_HOOPS && !Rigging.ON.remove(Switch.ALL_HOOPS)) {
            Rigging.ON.add(Switch.ALL_HOOPS);
        } else if (e instanceof Tile) {
            turn(e == Tile.AFTER);
        }
    }

    /** Has the boxes and buttons show what is. */
    private void refresh() {
        isFilling = true;
        for (Value v : values) {
            v.box.setMessage(label(v.grip));
            v.box.active = has(v.grip);
            String text = v.box.active ? Numbers.text(told(v.grip)) : "";
            if (!isTyping(v) && !text.equals(v.box.getValue())) {
                v.box.setValue(text);
                if (v.box.isFocused()) {
                    markAll(v.box);
                }
            }
        }
        isFilling = false;
        tiles.forEach(t -> t.active = t.entry instanceof Tile tile ? tile == Tile.FIT ? page.part == Part.HOOP : beside(tile == Tile.AFTER) != null : true);
    }

    /** So that typing replaces it. */
    private static void markAll(EditBox box) {
        box.moveCursorToEnd(false);
        box.setHighlightPos(0);
    }

    @Override
    public void tick() {
        if (!Rigging.isReady() || !(minecraft.level.getBlockEntity(page.pos) instanceof AirframeBlockEntity f) || f.hasKeptData() || !minecraft.player.canInteractWithBlock(page.pos, AirframeNetwork.REACH)
                || page.part != Part.HOOP && Look.of(f).side(page.part == Part.ONE).distance() > 0) {
            onClose();
            return;
        }
        frame = f;
        settled = minecraft.isWindowActive() ? settled + 1 : 0;
        if (go != null && !go.typed) {
            if (!go.to.equals(go.told)) {
                go.told = go.to;
                go.stroke.send(go.to);
                go.idle = 0;
            } else if (++go.idle > PAUSE) {
                finish();
            }
        }
        refresh();
    }

    /** However it closes: a number half typed isn't meant. */
    @Override
    public void removed() {
        takeBack();
        finish();
    }

    @Override
    public void resize(Minecraft minecraft, int width, int height) {
        takeBack(); // every field is made anew
        super.resize(minecraft, width, height);
        last = null;
    }

    // ---- input -------------------------------------------------------------------------------------------------------

    @Override
    protected void init() {
        row = Mth.clamp((height - 130) / 7, 15, 21);
        inset = (row - 10) / 2;
        int rest = HEAD + 7 * row + TILES + FOOT;
        drawing = Mth.clamp(height - 8 - rest, 20, 110);
        high = rest + drawing;
        x0 = width - WIDE - 8;
        y0 = (height - high) / 2;
        values.clear();
        tiles.clear();
        for (Grip grip : Grip.values()) {
            EditBox box = addRenderableWidget(new EditBox(font, x0 + WIDE - 57, y0 + HEAD + drawing + grip.ordinal() * row + inset, 46, 10, label(grip)));
            Value v = new Value(grip, box);
            box.setBordered(false);
            box.setMaxLength(6);
            box.setFilter(Numbers::isBegun);
            box.setResponder(text -> {
                if (!isFilling && (isTyping(v) || !text.equals(Numbers.text(told(grip))))) { // a cursor that only moves is told of, too
                    typed(v, text);
                }
            });
            values.add(v);
        }
        int y = y0 + high - FOOT - TILES + 2;
        tile(Tile.BEFORE, x0 + 2, y0 + 1, 18, () -> false);
        tile(Tile.AFTER, x0 + WIDE - 20, y0 + 1, 18, () -> false);
        tile(Button.UNDO, x0 + 8, y, 20, () -> false);
        tile(Button.REDO, x0 + 30, y, 20, () -> false);
        tile(Switch.ALL_HOOPS, x0 + WIDE - 50, y, 20, () -> Rigging.isOn(Switch.ALL_HOOPS));
        tile(Tile.FIT, x0 + WIDE - 28, y, 20, () -> page.part == Part.HOOP && !frame.shown().set());
        refresh();
    }

    private void tile(Entry entry, int x, int y, int size, BooleanSupplier isOn) {
        tiles.add(addRenderableWidget(new TileButton(entry, x, y, size, isOn)));
    }

    private Component label(Grip grip) {
        return Component.translatable(Rigging.KEY + "value." + name(grip));
    }

    private String name(Grip grip) {
        return grip == Grip.LENGTH && page.part == Part.HOOP ? "place" : grip.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** The row under the mouse, if the page has its number. */
    private @Nullable Value at(double x, double y) {
        return values.stream().filter(v -> v.box.active && x >= x0 && x < x0 + WIDE && y >= v.box.getY() - inset && y < v.box.getY() - inset + row).findFirst().orElse(null);
    }

    @Override
    public void setFocused(@Nullable GuiEventListener to) {
        if (to != getFocused()) {
            finish();
            super.setFocused(to);
            refresh();
            if (to instanceof EditBox box) {
                markAll(box);
            }
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        boolean isBeside = x < x0 || x >= x0 + WIDE || y < y0 || y >= y0 + high;
        if (button != 0 || isBeside && settled < 5) {
            return true; // to look round, or the second half of a double click, or the one that brought the window back
        }
        if (super.mouseClicked(x, y, button)) {
            return true;
        }
        setFocused(at(x, y) instanceof Value v ? v.box : null);
        if (isBeside) {
            onClose();
        }
        return true;
    }

    /** The right button turns the view, as the mouse does without a screen: what the panel hides can be looked at. */
    @Override
    public boolean mouseDragged(double x, double y, int button, double byX, double byY) {
        if (button != 1) {
            return super.mouseDragged(x, y, button, byX, byY);
        }
        double k = minecraft.getWindow().getGuiScale() * 8 * Math.pow(minecraft.options.sensitivity().get() * 0.6 + 0.2, 3);
        minecraft.player.turn(byX * k, byY * k * (minecraft.options.invertYMouse().get() ? -1 : 1));
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (!(at(x, y) instanceof Value v)) {
            return false;
        }
        double by = scrollY != 0 ? scrollY : scrollX; // some systems scroll sideways with Shift down
        scrolled = scrolled * by < 0 ? by : scrolled + by;
        int notches = (int) scrolled;
        scrolled -= notches;
        if (notches != 0) {
            Go g = go(v, false);
            g.to = meant(v.grip, Numbers.scrolled(told(v.grip), notches, hasShiftDown() || Rigging.isOn(Switch.WHOLE_PIXELS) ? 4 : v.grip == Grip.WIDTH ? 2 : 1)); // a side moves by whole pixels
            g.stroke.show(g.to);
            refresh();
        }
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return super.charTyped(c == ',' ? '.' : c, modifiers); // the number pad's, on many keyboards
    }

    @Override
    public boolean keyReleased(int key, int scan, int modifiers) {
        isKeyUp |= Rigging.WHEEL.matches(key, scan);
        return super.keyReleased(key, scan, modifiers);
    }

    private static boolean isPressed(KeyMapping m, int key, int scan) {
        return m.matches(key, scan) && m.getKeyModifier().isActive(null);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (!isKeyUp && Rigging.WHEEL.matches(key, scan)) {
            return true;
        }
        if (isPressed(AeroPanelKeys.UNDO, key, scan) || isPressed(AeroPanelKeys.REDO, key, scan)) {
            undo(isPressed(AeroPanelKeys.REDO, key, scan));
            return true;
        }
        if (getFocused() instanceof EditBox box && (key == 257 || key == 335)) { // Enter; the next number can be typed at once
            finish();
            refresh();
            markAll(box);
            return true;
        }
        if (super.keyPressed(key, scan, modifiers)) {
            return true;
        }
        if (minecraft.options.keyInventory.matches(key, scan)) {
            finish();
            onClose();
            return true;
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- drawing -----------------------------------------------------------------------------------------------------

    /** Draws the page's outline where it stands, and those that will go along with the number under the mouse or the one being changed. */
    void mark(RenderLevelStageEvent event) {
        Value v = go != null ? go.of : under != null ? under : values.stream().filter(o -> o.box.isFocused()).findFirst().orElse(null);
        for (AirframeBlockEntity f : v == null ? List.of(frame) : along(v)) {
            if (!f.isRemoved()) {
                AirframePulling.outline(event, f, page.part, f == frame ? BLUE : 0xFFBCD9FF);
            }
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Rigging.box(g, x0, y0, WIDE, high, 0xE8161C26);
        g.fill(x0, y0 + 19, x0 + WIDE, y0 + 21, BLUE);
        under = at(mouseX, mouseY);
        for (Value v : values) {
            int x = v.box.getX() - 5, y = v.box.getY() - inset;
            Rigging.box(g, x, y, 54, row - 2, !v.box.active ? 0xFF2C3442 : v.box.isFocused() ? BLUE : v == under ? 0xFF7C899E : 0xFF465062);
            g.fill(x + 1, y + 1, x + 53, y + row - 3, 0xFF242C39);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        List<AirframeBlockEntity> all = body();
        int number = all.indexOf(frame) + 1;
        g.drawCenteredString(font, page.part == Part.HOOP ? Component.translatable(Rigging.KEY + "hoop", number, all.size()) : Component.translatable(Rigging.KEY + "end", number), x0 + WIDE / 2, y0 + 6, 0xFFFFFFFF);
        section(g);
        for (Value v : values) {
            g.drawString(font, label(v.grip), x0 + 9, v.box.getY(), v.box.active ? TEXT : IDLE);
        }
        Component line = tiles.stream().filter(t -> t.isMouseOver(mouseX, mouseY)).findFirst().map(t -> (Component) Component.translatable(Rigging.KEY + "named", t.entry.label(), t.entry.tip()))
                .orElse(under != null ? Component.translatable(Rigging.KEY + "value." + name(under.grip) + ".tip") : Component.translatable(Rigging.KEY + "values.hint"));
        List<FormattedCharSequence> lines = font.split(line, WIDE - 12);
        for (int k = 0; k < Math.min(2, lines.size()); k++) {
            g.drawCenteredString(font, lines.get(k), x0 + WIDE / 2, y0 + high - FOOT + 2 + 9 * k, 0xFFAAB0BA);
        }
    }

    /** The hoop from the front, with its row's block in it and its sill; of an end the hoop it begins at, too. */
    private void section(GuiGraphics g) {
        Outline hoop = frame.shown().hoop(), end = page.part == Part.HOOP ? null : frame.shown().outline(page.part), of = end == null ? hoop : end;
        int low = Math.min(Math.min(hoop.bottom(), of.bottom()), 0), top = Math.max(Math.max(hoop.top(), of.top()), 16);
        double k = Math.min((drawing - 12) / (double) (top - low), (WIDE - 30) / (double) Math.max(Math.max(hoop.width(), of.width()), 16)) * 16, midX = x0 + WIDE / 2.0, base = y0 + HEAD + drawing / 2.0 + (low + top) / 32.0 * k;
        int half = (int) Math.round(k / 2), foot = (int) Math.round(base);
        g.fill((int) midX - half, foot - 2 * half, (int) midX + half, foot, 0xFF3C4554);
        VertexConsumer out = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        if (page.part != Part.HOOP) {
            outline(out, pose, hoop, midX, base, k, DIM);
        }
        if (page.part == Part.HOOP || end != null) {
            outline(out, pose, of, midX, base, k, BLUE);
        }
        g.flush();
        if (has(Grip.SILL)) {
            int y = (int) Math.round(base - of.of(Grip.SILL) / 16.0 * k), x = (int) Math.round(of.width() / 32.0 * k);
            g.fill((int) midX - x - 4, y, (int) midX - x + 4, y + 1, SILL);
            g.fill((int) midX + x - 4, y, (int) midX + x + 4, y + 1, SILL);
        }
    }

    private static void outline(VertexConsumer out, Matrix4f pose, Outline of, double midX, double base, double k, int color) {
        List<double[]> p = of.points(0);
        for (int i = 0; i < p.size(); i++) {
            double[] a = p.get(i), b = p.get((i + 1) % p.size());
            double ax = midX + a[0] * k, ay = base - a[1] * k, bx = midX + b[0] * k, by = base - b[1] * k, l = Math.hypot(bx - ax, by - ay);
            if (l < 1e-3) {
                continue;
            }
            double ux = (bx - ax) / l, uy = (by - ay) / l; // a little longer than the edge, or the corners stay open
            for (double[] q : new double[][] {{ax - ux, ay - uy, -1}, {ax - ux, ay - uy, 1}, {bx + ux, by + uy, 1}, {bx + ux, by + uy, -1}}) {
                out.addVertex(pose, (float) (q[0] - uy * q[2]), (float) (q[1] + ux * q[2]), 0).setColor(color);
            }
        }
    }

    /** A button of the panel, with the icon of what it does. */
    private final class TileButton extends AbstractButton {
        final Entry entry;
        private final BooleanSupplier isOn;

        TileButton(Entry entry, int x, int y, int size, BooleanSupplier isOn) {
            super(x, y, size, size, entry.label());
            this.entry = entry;
            this.isOn = isOn;
        }

        @Override
        public void onPress() {
            press(entry);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Rigging.box(g, getX(), getY(), width, height, isOn.getAsBoolean() ? 0xFF2F4F7A : active && isHoveredOrFocused() ? 0xFF303B4D : 0xFF242C39);
            RenderSystem.enableBlend(); // what was drawn before has turned it off
            g.setColor(1, 1, 1, active ? 1 : 0.35F);
            entry.icon(g, getX() + (width - 16) / 2, getY() + (height - 16) / 2, 16);
            g.setColor(1, 1, 1, 1);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }
}
