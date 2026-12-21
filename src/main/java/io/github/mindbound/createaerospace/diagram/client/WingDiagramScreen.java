package io.github.mindbound.createaerospace.diagram.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.aero.Glide;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.github.mindbound.createaerospace.wing.WingSolver;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The wing design diagram's screen: the craft's lifting surfaces seen from above, flight direction up the page, and
 * the main wing's figures beside them. Everything is worked out here from the panels the client already has (on the
 * wing solver's thread); only the craft's mass and centre of mass come from the server. Part 1 has one tab; the
 * design tabs come later into the left pane, beside the same figures.
 */
public class WingDiagramScreen extends Screen {

    static final int WIDTH = 316, HEIGHT = 214;
    private static final int VIEW_X = 6, VIEW_Y = 22, VIEW_W = 168, VIEW_H = 164;
    private static final int FIG_X = 180, FIG_Y = 24, FIG_W = 130, ROW = 8;
    private static final float TEXT = 0.75F;

    private static final int PAPER = 0xFFEDE5CF, PAPER_LIGHT = 0xFFF6F1E3, EDGE = 0xFF8A7B5A, INK = 0xFF3A3630,
            INK_SOFT = 0xFF7A715E, GRID = 0x332F6FA8, BLUE = 0xFF2F4F7F, BLUE_FILL = 0xB06085B6, GREY = 0xFF6E6656,
            GREY_FILL = 0x80A8A08A, DIM = 0xFFB4AA90, RED = 0xFFB23A34, RED_FILL = 0xC0C04A40, GREEN = 0xFF3D7A3A,
            BRIDGE_FILL = 0x606085B6, GREY_BRIDGE_FILL = 0x40A8A08A;

    private final WingDiagramEntity diagram;
    private final WingSolver.Slot<Built> solver = new WingSolver.Slot<>();
    private @Nullable WingPanels.Snapshot submitted;
    private int submittedTurns = -1;
    private @Nullable WingDiagramNetwork.CraftInfo craft;
    private @Nullable WingAssembly.Flight flight;
    private long flightGeneration = -1;
    private @Nullable WingDiagramNetwork.CraftInfo flightCraft;
    private WingAssembly.Air air = new WingAssembly.Air(0, 0, 0);
    private int ticks;
    private int x0, y0;
    private final List<Row> rows = new ArrayList<>();
    /** Warnings about what the figures leave out, shown at the foot of the top view. */
    private final List<Row> notes = new ArrayList<>();

    /** A snapshot, the geometry built from it (null with no horizontal panel) and what the top view draws. */
    record Built(WingPanels.Snapshot snapshot, @Nullable WingAssembly.Geometry geometry, Drawing drawing) {}

    /** Shapes in the top view's plane: x to the craft's right, y forward, metres from the snapshot's origin. */
    record Drawing(List<float[]> fills, List<Integer> fillColours, List<float[]> lines, List<Integer> lineColours,
                   Vector3D right, Vector3D forward, float minX, float maxX, float minY, float maxY) {}

    private record Row(String label, String value, int colour, @Nullable Component tooltip, boolean heading) {}

    public WingDiagramScreen(WingDiagramEntity diagram) {
        super(Component.translatable("create_aerospace.wing_diagram.title"));
        this.diagram = diagram;
    }

    /** The block the sheet hangs on, the snapshot's origin (it moves when the wing is assembled into a craft). */
    private BlockPos origin() {
        return diagram.getPos().relative(diagram.getDirection().getOpposite());
    }

    /** The craft's flight turns: its lowest-id diagram's, as every diagram on it should hold. */
    private int turns() {
        return WingDiagramEntity.craftTurns(diagram.level(), diagram.getPos());
    }

    @Override
    protected void init() {
        x0 = (width - WIDTH) / 2;
        y0 = (height - HEIGHT) / 2;
        addRenderableWidget(Button.builder(Component.translatable("create_aerospace.wing_diagram.flight"), b -> turnFlight())
                .bounds(x0 + VIEW_X, y0 + HEIGHT - 24, 96, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("create_aerospace.wing_diagram.flight.tip")))
                .build());
        refresh();
        requestCraft();
    }

    @Override
    public boolean isPauseScreen() {
        return false; // a paused game would stop the craft and its mass replies
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (minecraft != null && minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.player == null || diagram.isRemoved()
                || !minecraft.player.canInteractWithEntity(diagram, WingDiagramNetwork.REACH_SLOP)) {
            onClose();
            return;
        }
        ticks++;
        if (ticks % 10 == 0) {
            refresh();
        }
        if (ticks % 20 == 0) {
            requestCraft();
        }
        updateFlight();
    }

    // ---- data ------------------------------------------------------------------------------------------------------

    private void refresh() {
        WingPanels.Snapshot snapshot = WingPanels.gather(diagram.level(), origin());
        int turns = turns();
        if (snapshot.equals(submitted) && turns == submittedTurns) {
            return;
        }
        submitted = snapshot;
        submittedTurns = turns;
        Direction base = WingAssembly.defaultWake(snapshot.panels());
        Direction wake = base == null ? null : WingAssembly.turned(base, turns);
        solver.submit(() -> {
            WingAssembly.Geometry geometry = wake == null ? null : WingAssembly.build(snapshot.panels(), wake);
            return new Built(snapshot, geometry, draw(snapshot, geometry, wake == null ? Direction.SOUTH : wake));
        });
        updateAir();
    }

    private void requestCraft() {
        PacketDistributor.sendToServer(new WingDiagramNetwork.CraftRequest(diagram.getId()));
    }

    void onCraftInfo(WingDiagramNetwork.CraftInfo info) {
        if (info.entity() == diagram.getId()) {
            craft = info;
            updateAir();
        }
    }

    // Air at the craft's centre of mass (or the diagram on the ground), from world heights: a plot's own Y is
    // meaningless for pressure.
    private void updateAir() {
        var level = diagram.level();
        Vector3d where = new Vector3d(diagram.getX(), diagram.getY(), diagram.getZ());
        SubLevel sub = Sable.HELPER.getContaining(diagram);
        if (sub != null) {
            if (craft != null && craft.hasCentreOfMass() && craft.craft().equals(java.util.Optional.of(sub.getUniqueId()))) {
                where.set(craft.comX(), craft.comY(), craft.comZ());
            }
            sub.logicalPose().transformPosition(where);
        }
        double pressure = DimensionPhysicsData.getAirPressure(level, where);
        double gravity = DimensionPhysicsData.getGravity(level).length();
        double drag = DimensionPhysicsData.of(level).universalDrag()
                .or(() -> DimensionPhysicsData.getDefault(level).universalDrag()).map(Float::doubleValue).orElse(0.0);
        air = new WingAssembly.Air(Glide.DENSITY_PER_PRESSURE * pressure, gravity, drag);
    }

    private void updateFlight() {
        WingSolver.Result<Built> result = solver.latest();
        if (result == null || result.value() == null || result.value().geometry() == null) {
            flight = null;
            return;
        }
        if (result.generation() == flightGeneration && craft == flightCraft) {
            return;
        }
        flightGeneration = result.generation();
        flightCraft = craft;
        Built built = result.value();
        double mass = onThisCraft(built) ? craft.mass() : Double.NaN;
        Vector3D com = null;
        if (sameCraft(built)) {
            BlockPos o = built.snapshot().origin();
            com = new Vector3D(craft.comX() - o.getX(), craft.comY() - o.getY(), craft.comZ() - o.getZ());
        }
        flight = WingAssembly.fly(built.geometry(), mass, com, air);
    }

    private void turnFlight() {
        if (!diagram.hasKeptData()) {
            PacketDistributor.sendToServer(new WingDiagramNetwork.Settings(diagram.getId(), (turns() + 1) % 4));
        }
    }

    // The server's craft reply and the panels the figures came from belong together: right after the wing is
    // assembled, taken apart or split off, one may still be from the ground or another craft.
    private boolean sameCraft(Built built) {
        return onThisCraft(built) && craft.hasCentreOfMass();
    }

    private boolean onThisCraft(Built built) {
        return craft != null && craft.onCraft() && built.snapshot().onCraft()
                && craft.craft().equals(java.util.Optional.ofNullable(built.snapshot().craft()));
    }

    // ---- the top view's shapes (on the solver's thread) ------------------------------------------------------------

    static Drawing draw(WingPanels.Snapshot snapshot, @Nullable WingAssembly.Geometry geometry, Direction wake) {
        Vector3D up = WingAssembly.UP;
        Vector3D forward = WingAssembly.vector(wake).negate();
        Vector3D right = forward.crossProduct(up);
        List<float[]> fills = new ArrayList<>(), lines = new ArrayList<>();
        List<Integer> fillColours = new ArrayList<>(), lineColours = new ArrayList<>();
        float[] box = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        List<WingPanels.Panel> panels = snapshot.panels();
        int n = AeroPanelShape.GRID;
        for (int k = 0; k < panels.size(); k++) {
            WingPanels.Panel panel = panels.get(k);
            int wing = geometry == null ? -1 : geometry.wing()[k];
            boolean reference = geometry != null && wing == geometry.reference();
            boolean flat = panel.axes().facing().getAxis() == Direction.Axis.Y;
            AeroPanelShape shape = panel.data().shape();
            float[][] px = new float[n][n], py = new float[n][n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    Vec3 p = AeroPanelFrame.position(panel.axes(), shape.u(i, j) * AeroPanelShape.CELLS,
                            shape.v(i, j) * AeroPanelShape.CELLS, 0.5 * (shape.upper(i, j) + shape.lower(i, j)));
                    Vector3D q = new Vector3D(panel.rel().getX() + p.x, panel.rel().getY() + p.y, panel.rel().getZ() + p.z);
                    px[i][j] = (float) q.dotProduct(right);
                    py[i][j] = (float) q.dotProduct(forward);
                    box[0] = Math.min(box[0], px[i][j]);
                    box[1] = Math.max(box[1], px[i][j]);
                    box[2] = Math.min(box[2], py[i][j]);
                    box[3] = Math.max(box[3], py[i][j]);
                }
            }
            if (flat) {
                int fill = reference ? BLUE_FILL : wing >= 0 ? GREY_FILL : 0;
                if (fill != 0) {
                    for (int i = 0; i < n - 1; i++) {
                        for (int j = 0; j < n - 1; j++) {
                            if (!shape.isCellEmpty(i, j)) {
                                fills.add(new float[] {px[i][j], py[i][j], px[i + 1][j], py[i + 1][j],
                                        px[i + 1][j + 1], py[i + 1][j + 1], px[i][j + 1], py[i][j + 1]});
                                fillColours.add(fill);
                            }
                        }
                    }
                }
            }
            int line = reference ? BLUE : wing >= 0 ? GREY : DIM;
            for (int s = 0; s < n - 1; s++) {
                outline(lines, lineColours, line, px[s][0], py[s][0], px[s + 1][0], py[s + 1][0]);
                outline(lines, lineColours, line, px[s][n - 1], py[s][n - 1], px[s + 1][n - 1], py[s + 1][n - 1]);
                outline(lines, lineColours, line, px[0][s], py[0][s], px[0][s + 1], py[0][s + 1]);
                outline(lines, lineColours, line, px[n - 1][s], py[n - 1][s], px[n - 1][s + 1], py[n - 1][s + 1]);
            }
        }
        // the carry-through surfaces across gaps, paler than the panels
        if (geometry != null && geometry.ok()) {
            for (WingAssembly.Bridge bridge : geometry.bridges()) {
                int fill = bridge.wing() == geometry.reference() ? BRIDGE_FILL : GREY_BRIDGE_FILL;
                Vector3D[][] hi = bridge.patch().upper(), lo = bridge.patch().lower();
                for (int a = 0; a + 1 < hi.length; a++) {
                    for (int b = 0; b + 1 < hi[0].length; b++) {
                        float[] q = new float[8];
                        int[][] corners = {{a, b}, {a + 1, b}, {a + 1, b + 1}, {a, b + 1}};
                        for (int k = 0; k < 4; k++) {
                            Vector3D m = hi[corners[k][0]][corners[k][1]].add(lo[corners[k][0]][corners[k][1]]).scalarMultiply(0.5);
                            q[2 * k] = (float) m.dotProduct(right);
                            q[2 * k + 1] = (float) m.dotProduct(forward);
                        }
                        fills.add(q);
                        fillColours.add(fill);
                    }
                }
            }
        }
        // where the stall starts
        if (geometry != null && geometry.ok() && geometry.figures().stallStrip() >= 0) {
            Strip s = geometry.system().strip(geometry.figures().stallStrip());
            Vector3D half = s.spanDir().scalarMultiply(0.5 * s.width());
            Vector3D[] c = {s.leadingEdge().subtract(half), s.leadingEdge().add(half), s.trailingEdge().add(half),
                    s.trailingEdge().subtract(half)};
            float[] quad = new float[8];
            for (int k = 0; k < 4; k++) {
                quad[2 * k] = (float) c[k].dotProduct(right);
                quad[2 * k + 1] = (float) c[k].dotProduct(forward);
            }
            fills.add(quad);
            fillColours.add(RED_FILL);
        }
        if (box[0] > box[1]) {
            box = new float[] {-1, 1, -1, 1};
        }
        return new Drawing(fills, fillColours, lines, lineColours, right, forward, box[0], box[1], box[2], box[3]);
    }

    private static void outline(List<float[]> lines, List<Integer> colours, int colour, float x1, float y1, float x2, float y2) {
        lines.add(new float[] {x1, y1, x2, y2});
        colours.add(colour);
    }

    // ---- drawing ---------------------------------------------------------------------------------------------------

    // Screen.render draws the background and then the widgets; the sheet and the view are part of the background,
    // the figures and their tooltips go over everything.
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        rows.clear();
        notes.clear();
        WingSolver.Result<Built> result = solver.latest();
        figures(result == null ? null : result.value(), result);
        Component tooltip = drawRows(g, mouseX, mouseY);
        Component noteTip = drawNotes(g, mouseX, mouseY);
        tooltip = noteTip != null ? noteTip : tooltip;
        if (tooltip != null) {
            g.renderTooltip(font, font.split(tooltip, 180), mouseX, mouseY);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(x0 - 1, y0 - 1, x0 + WIDTH + 1, y0 + HEIGHT + 1, EDGE);
        g.fill(x0, y0, x0 + WIDTH, y0 + HEIGHT, PAPER);
        // the tab row: one tab now, the design tabs later
        g.fill(x0 + VIEW_X, y0 + 4, x0 + VIEW_X + 40, y0 + VIEW_Y, PAPER_LIGHT);
        g.fill(x0 + VIEW_X, y0 + 4, x0 + VIEW_X + 40, y0 + 5, EDGE);
        g.fill(x0 + VIEW_X, y0 + 4, x0 + VIEW_X + 1, y0 + VIEW_Y, EDGE);
        g.fill(x0 + VIEW_X + 39, y0 + 4, x0 + VIEW_X + 40, y0 + VIEW_Y, EDGE);
        g.drawString(font, Component.translatable("create_aerospace.wing_diagram.tab.wing"), x0 + VIEW_X + 8, y0 + 9, INK, false);
        Component where = craftName();
        g.drawString(font, where, x0 + WIDTH - 6 - font.width(where), y0 + 9, INK_SOFT, false);

        int vx = x0 + VIEW_X, vy = y0 + VIEW_Y;
        g.fill(vx - 1, vy - 1, vx + VIEW_W + 1, vy + VIEW_H + 1, EDGE);
        g.fill(vx, vy, vx + VIEW_W, vy + VIEW_H, PAPER_LIGHT);
        WingSolver.Result<Built> result = solver.latest();
        Built built = result == null ? null : result.value();
        if (built != null) {
            g.enableScissor(vx, vy, vx + VIEW_W, vy + VIEW_H);
            drawView(g, built, vx, vy);
            g.disableScissor();
        }
    }

    private Component craftName() {
        SubLevel sub = Sable.HELPER.getContaining(diagram);
        if (sub == null) {
            return Component.translatable("create_aerospace.wing_diagram.ground");
        }
        String name = sub.getName();
        return name == null || name.isBlank() ? Component.translatable("create_aerospace.wing_diagram.craft") : Component.literal(name);
    }

    private void drawView(GuiGraphics g, Built built, int vx, int vy) {
        Drawing d = built.drawing();
        float margin = 10;
        float spanX = Math.max(d.maxX() - d.minX(), 1), spanY = Math.max(d.maxY() - d.minY(), 1);
        float scale = Math.min(Math.min((VIEW_W - 2 * margin) / spanX, (VIEW_H - 2 * margin - 10) / spanY), 32);
        float cx = vx + VIEW_W / 2F - (d.minX() + d.maxX()) / 2 * scale;
        float cy = vy + VIEW_H / 2F + 4 + (d.minY() + d.maxY()) / 2 * scale;
        Matrix4f pose = g.pose().last().pose();
        VertexConsumer out = g.bufferSource().getBuffer(RenderType.gui());
        // block grid (every block when it is at least 6 pixels, else every 4)
        int step = scale >= 6 ? 1 : 4;
        for (int bx = (int) Math.floor((vx - cx) / scale / step) * step; bx * scale + cx <= vx + VIEW_W; bx += step) {
            rect(out, pose, cx + bx * scale, vy, cx + bx * scale + 1, vy + VIEW_H, GRID);
        }
        for (int by = (int) Math.floor((cy - vy - VIEW_H) / scale / step) * step; cy - by * scale >= vy; by += step) {
            rect(out, pose, vx, cy - by * scale, vx + VIEW_W, cy - by * scale + 1, GRID);
        }
        for (int k = 0; k < d.fills().size(); k++) {
            float[] q = d.fills().get(k);
            float[] s = new float[8];
            for (int c = 0; c < 4; c++) {
                s[2 * c] = cx + q[2 * c] * scale;
                s[2 * c + 1] = cy - q[2 * c + 1] * scale;
            }
            quad(out, pose, s, d.fillColours().get(k));
        }
        for (int k = 0; k < d.lines().size(); k++) {
            float[] l = d.lines().get(k);
            line(out, pose, cx + l[0] * scale, cy - l[1] * scale, cx + l[2] * scale, cy - l[3] * scale, 1, d.lineColours().get(k));
        }
        WingAssembly.Flight f = flight;
        WingAssembly.Geometry geometry = built.geometry();
        if (f != null && f.stability() != null && geometry != null && geometry.figures() != null
                && Double.isFinite(f.stability().staticMargin())) {
            // the neutral point as a line across the main wing: the centre of mass must stay ahead of it
            Vector3D np = f.stability().neutralPoint();
            float y = cy - (float) np.dotProduct(d.forward()) * scale;
            float half = (float) (geometry.figures().span() / 2) * scale + 6;
            float x = cx + (float) np.dotProduct(d.right()) * scale;
            for (int k = 0; k * 6 < 2 * half; k++) {
                float t = x - half + 6 * k;
                rect(out, pose, t, y, Math.min(t + 3, x + half), y + 1, GREEN);
            }
        }
        if (sameCraft(built)) {
            BlockPos o = built.snapshot().origin();
            Vector3D com = new Vector3D(craft.comX() - o.getX(), craft.comY() - o.getY(), craft.comZ() - o.getZ());
            float x = cx + (float) com.dotProduct(d.right()) * scale, y = cy - (float) com.dotProduct(d.forward()) * scale;
            rect(out, pose, x - 3, y - 0.5F, x + 3, y + 0.5F, RED);
            rect(out, pose, x - 0.5F, y - 3, x + 0.5F, y + 3, RED);
        }
        // the flight arrow
        int ax = vx + 10, ay = vy + 8;
        rect(out, pose, ax - 0.5F, ay + 2, ax + 0.5F, ay + 14, INK);
        quad(out, pose, new float[] {ax, ay, ax - 3, ay + 5, ax + 3, ay + 5, ax, ay}, INK);
        g.flush();
        g.drawString(font, Component.translatable("create_aerospace.wing_diagram.flight_arrow"), ax + 6, ay + 3, INK_SOFT, false);
        if (solver.busy()) {
            Component busy = Component.translatable("create_aerospace.wing_diagram.status.computing");
            g.drawString(font, busy, vx + VIEW_W - 4 - font.width(busy), vy + VIEW_H - 12, INK_SOFT, false);
        }
    }

    private static void rect(VertexConsumer out, Matrix4f pose, float x1, float y1, float x2, float y2, int colour) {
        quad(out, pose, new float[] {x1, y1, x1, y2, x2, y2, x2, y1}, colour);
    }

    private static void line(VertexConsumer out, Matrix4f pose, float x1, float y1, float x2, float y2, float width, int colour) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-4F) {
            return;
        }
        float nx = -dy / len * width / 2, ny = dx / len * width / 2;
        quad(out, pose, new float[] {x1 + nx, y1 + ny, x1 - nx, y1 - ny, x2 - nx, y2 - ny, x2 + nx, y2 + ny}, colour);
    }

    // Four corners in either winding: GUI quads are culled, so they go out counter-clockwise as seen on the screen.
    private static void quad(VertexConsumer out, Matrix4f pose, float[] s, int colour) {
        double area = 0;
        for (int k = 0; k < 4; k++) {
            int m = (k + 1) % 4;
            area += s[2 * k] * s[2 * m + 1] - s[2 * m] * s[2 * k + 1];
        }
        for (int k = 0; k < 4; k++) {
            int c = area > 0 ? 3 - k : k;
            out.addVertex(pose, s[2 * c], s[2 * c + 1], 0).setColor(colour);
        }
    }

    // ---- the figures -----------------------------------------------------------------------------------------------

    private void figures(@Nullable Built built, @Nullable WingSolver.Result<Built> result) {
        if (diagram.hasKeptData()) {
            notes.add(new Row(Component.translatable("create_aerospace.wing_diagram.status.kept").getString(), "", RED, null, false));
        }
        if (result == null || solver.busy() && built == null) {
            status("computing");
            return;
        }
        if (result.error() != null) {
            rows.add(new Row(Component.translatable("create_aerospace.wing_diagram.status.error",
                    String.valueOf(result.error().getMessage())).getString(), "", RED, null, false));
            return;
        }
        WingAssembly.Geometry geometry = built.geometry();
        if (geometry == null || geometry.status() == WingAssembly.Status.NO_WING) {
            status("no_wing");
            return;
        }
        if (geometry.status() == WingAssembly.Status.TOO_LARGE) {
            rows.add(new Row(Component.translatable("create_aerospace.wing_diagram.status.too_large", geometry.strips(),
                    WingAssembly.STRIP_LIMIT).getString(), "", RED, null, false));
            return;
        }
        WingFigures f = geometry.figures();
        heading("wing");
        row("area", fmt("%.1f m\u00b2", f.area()));
        row("span", fmt("%.1f m", f.span()));
        row("aspect", fmt("%.1f", f.aspectRatio()));
        row("chord", fmt("%.2f m", f.meanAerodynamicChord()));
        heading("lift");
        row("lift_slope", fmt("%.3f /\u00b0", f.liftSlope() * Math.PI / 180));
        row("zero_lift", fmt("%.1f\u00b0", Math.toDegrees(f.zeroLiftAngle())));
        WingAssembly.Flight fl = flight;
        double clMax = fl != null && fl.damped() != null ? fl.damped().maxLift() : f.maxLift();
        row("max_lift", Double.isFinite(clMax) ? fmt("%.2f", clMax) : dash());
        row("stall", Double.isFinite(f.stallAngle()) ? fmt("%.1f\u00b0", Math.toDegrees(f.stallAngle())) : dash());
        row("stall_start", stallStart(f.stallStation()));
        double e = f.spanEfficiency();
        row("efficiency", !Double.isFinite(e) ? dash() : e >= 0.995 ? "\u2248 1.00" : fmt("%.2f", e));
        heading("glide");
        boolean onCraft = onThisCraft(built);
        if (!onCraft) {
            rows.add(new Row(Component.translatable("create_aerospace.wing_diagram.glide.needs_craft").getString(), "",
                    INK_SOFT, Component.translatable("create_aerospace.wing_diagram.glide.needs_craft.tip"), false));
        } else if (air.density() <= 0) {
            rows.add(new Row(Component.translatable("create_aerospace.wing_diagram.glide.no_air").getString(), "", INK_SOFT, null, false));
        } else if (fl != null && fl.damped() != null) {
            Glide.Result damped = fl.damped(), clean = fl.clean();
            row("stall_speed", Double.isFinite(damped.stallSpeed()) ? fmt("%.1f m/s", damped.stallSpeed()) : dash());
            boolean atStall = damped.bestGlide() != null
                    && damped.bestGlide().alpha() >= geometry.alphaHigh() - (geometry.alphaHigh() - geometry.alphaLow()) / 240;
            row("best_glide", glide(damped.bestGlide()) + (atStall ? " *" : ""));
            row("wing_alone", clean == null ? dash() : glide(clean.bestGlide()));
            row("min_sink", damped.minSink() == null ? dash() : fmt("%.1f m/s", damped.minSink().sinkRate()));
        } else {
            row("stall_speed", dash());
        }
        heading("balance");
        if (fl != null && fl.stability() != null && Double.isFinite(fl.stability().staticMargin())) {
            if (sameCraft(built)) {
                double sm = fl.stability().staticMargin();
                rows.add(new Row(label("margin"), fmt("%+.0f %% MAC", 100 * sm), sm > 0 ? INK : RED,
                        Component.translatable("create_aerospace.wing_diagram.row.margin.tip", fmt("%.2f", fl.stabilityLift())), false));
            } else {
                // how far behind the main wing's centre the neutral point lies (it is on the line through it)
                double aft = fl.stability().neutralPoint().subtract(geometry.referenceCentre())
                        .dotProduct(WingAssembly.vector(geometry.wake()));
                rows.add(new Row(label("neutral"), fmt("%.2f m aft", aft), INK,
                        Component.translatable("create_aerospace.wing_diagram.row.neutral.tip"), false));
            }
        } else {
            row("margin", dash());
        }
        if (onCraft) {
            rows.add(new Row(label("mass"), fmt("%.1f kpg", craft.mass()), INK,
                    Component.translatable("create_aerospace.wing_diagram.row.mass.tip", fmt("%.3f", air.density()),
                            fmt("%.2f", air.density() / Glide.DENSITY_PER_PRESSURE), fmt("%.1f", air.gravity()),
                            fmt("%.2f", air.universalDrag())), false));
        }
        if (geometry.broadside() > 0) {
            note("broadside", geometry.broadside());
        }
        if (built.snapshot().keptData() > 0) {
            note("kept_panels", built.snapshot().keptData());
        }
        if (built.snapshot().truncated()) {
            note("truncated", WingPanels.PANEL_LIMIT);
        }
    }

    private static String glide(@Nullable Glide.Point p) {
        return p == null ? "\u2014" : fmt("%.1f:1 @ %.1f m/s", p.ratio(), p.speed());
    }

    private static String stallStart(double station) {
        if (!Double.isFinite(station)) {
            return dash();
        }
        String where = station < 0.3 ? "root" : station < 0.7 ? "mid" : "tip";
        return Component.translatable("create_aerospace.wing_diagram.value." + where).getString() + fmt(" (%.0f %%)", 100 * station);
    }

    private void heading(String key) {
        rows.add(new Row(Component.translatable("create_aerospace.wing_diagram.section." + key).getString(), "", BLUE, null, true));
    }

    private void row(String key, String value) {
        rows.add(new Row(label(key), value, INK, Component.translatable("create_aerospace.wing_diagram.row." + key + ".tip"), false));
    }

    private void status(String key) {
        note(Component.translatable("create_aerospace.wing_diagram.status." + key));
    }

    private void note(Component text) {
        rows.add(new Row(text.getString(), "", INK_SOFT, null, false));
    }

    private void note(String key, Object count) {
        notes.add(new Row(Component.translatable("create_aerospace.wing_diagram.status." + key, count).getString(), "", INK_SOFT,
                Component.translatable("create_aerospace.wing_diagram.status." + key + ".tip"), false));
    }

    private static String label(String key) {
        return Component.translatable("create_aerospace.wing_diagram.row." + key).getString();
    }

    private static String dash() {
        return "\u2014";
    }

    private static String fmt(String format, Object... args) {
        for (int k = 0; k < args.length; k++) {
            if (args[k] instanceof Double d) {
                args[k] = d + 0.0; // no "-0.0"
            }
        }
        return String.format(Locale.ROOT, format, args);
    }

    private @Nullable Component drawRows(GuiGraphics g, int mouseX, int mouseY) {
        float x = x0 + FIG_X, y = y0 + FIG_Y;
        int width = Math.round(FIG_W / TEXT);
        Component tooltip = null;
        g.enableScissor(x0 + FIG_X - 2, y0 + FIG_Y - 2, x0 + FIG_X + FIG_W + 2, y0 + HEIGHT - 3);
        g.pose().pushPose();
        g.pose().scale(TEXT, TEXT, 1);
        boolean first = true;
        for (Row row : rows) {
            if (row.heading() && !first) {
                y += 3;
            }
            first = false;
            int sx = Math.round(x / TEXT), sy = Math.round(y / TEXT);
            if (row.value().isEmpty() && !row.heading()) {
                // a note, wrapped over the pane's width
                var lines = font.split(Component.literal(row.label()), width);
                float height = lines.size() * 10 * TEXT;
                if (row.tooltip() != null && mouseX >= x && mouseX < x + FIG_W && mouseY >= y && mouseY < y + height) {
                    tooltip = row.tooltip();
                }
                for (var line : lines) {
                    g.drawString(font, line, sx, sy, row.colour(), false);
                    sy += 10;
                }
                y += height;
                continue;
            }
            if (row.heading()) {
                g.drawString(font, row.label(), sx, sy, row.colour(), false);
                g.fill(sx, sy + 9, sx + width, sy + 10, EDGE);
            } else {
                g.drawString(font, row.label(), sx, sy, INK_SOFT, false);
                g.drawString(font, row.value(), sx + width - font.width(row.value()), sy, row.colour(), false);
            }
            if (row.tooltip() != null && mouseX >= x && mouseX < x + FIG_W && mouseY >= y && mouseY < y + ROW) {
                tooltip = row.tooltip();
            }
            y += row.heading() ? ROW + 2 : ROW;
        }
        g.pose().popPose();
        g.disableScissor();
        return tooltip;
    }

    // The notes at the foot of the top view, newest line lowest, each on a strip of paper over the grid.
    private @Nullable Component drawNotes(GuiGraphics g, int mouseX, int mouseY) {
        Component tooltip = null;
        float line = 10 * TEXT;
        int x = x0 + VIEW_X + 3;
        float y = y0 + VIEW_Y + VIEW_H - 3 - notes.size() * line - (solver.busy() ? line : 0);
        for (Row note : notes) {
            int w = Math.round(font.width(note.label()) * TEXT) + 2;
            g.fill(x - 1, Math.round(y) - 1, x + w, Math.round(y + line) - 1, 0xD0F6F1E3);
            g.pose().pushPose();
            g.pose().scale(TEXT, TEXT, 1);
            g.drawString(font, note.label(), Math.round(x / TEXT), Math.round(y / TEXT), note.colour(), false);
            g.pose().popPose();
            if (note.tooltip() != null && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + line) {
                tooltip = note.tooltip();
            }
            y += line;
        }
        return tooltip;
    }
}
