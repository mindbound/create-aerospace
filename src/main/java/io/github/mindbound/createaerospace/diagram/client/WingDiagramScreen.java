package io.github.mindbound.createaerospace.diagram.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aero.Airfoil;
import io.github.mindbound.createaerospace.aero.Glide;
import io.github.mindbound.createaerospace.aero.Section;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHinge;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelShapingMode;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.github.mindbound.createaerospace.wing.WingSolver;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The wing design diagram's screen: the craft's lifting surfaces seen from above, flight direction up the page (or from
 * its left side, nose to the left, for its fins), and the figures of the main wing, or the surface picked, beside them. Everything is worked out here from the panels the client already has (on the
 * wing solver's thread); only the craft's mass and centre of mass come from the server.
 *
 * <p>Five tabs: Wing (the wing as built and its figures), Planform (the sheet's design: an outline with handles on
 * its stations, presets, segments, and Apply, which lays it onto the main wing's panels; the view and figures show
 * the panels as Apply would leave them), Span (the wing from behind: dihedral, the section's angle along the span and
 * how near each strip is to its stall), Chord (the section at the station picked on the Span tab: its outline with
 * handles on it, the nose, its angle) and NACA (a library of sections to start from), and Flaps, which makes panels of the
 * wing as it is into flaps and says what they do. The design is edited here, saved to the sheet at once and
 * then at most once a second, and applied by the server through the same sampler.
 */
public class WingDiagramScreen extends Screen {

    static final int WIDTH = 316, HEIGHT = 222;
    private static final int VIEW_X = 6, VIEW_Y = 22, VIEW_W = 168, VIEW_H = 172;
    private static final int FIG_X = 180, FIG_Y = 24, FIG_W = 130, ROW = 8;
    /** Each tab's width, in {@link Tab} order, 2 pixels apart. */
    private static final int[] TAB_W = {34, 52, 32, 36, 32, 36};
    /** The chord view, in the view's pixels: the chord CHORD_LEN long from CHORD_X, on line CHORD_Y; drawn above CHORD_FOOT. */
    private static final int CHORD_X = 8, CHORD_Y = 60, CHORD_LEN = 144, CHORD_FOOT = 122;
    /** Where the incidence handle sits along the chord, past the trailing edge. */
    private static final double INCIDENCE_AT = 1 + 8.0 / CHORD_LEN;
    /** The section drawn and dragged from while a design has none. */
    private static final Airfoil PROPOSAL = Airfoil.naca("0012");
    /** The NACA tab's rows and columns, in the view's pixels. */
    private static final int LIB_ROW = 11, LIB_COL = 82, LIB_W = 78;
    /** The Span view, in the view's pixels: its middle, the front view's and the angles' middle lines, the lift's zero line. */
    private static final int SPAN_X = VIEW_W / 2, FRONT_Y = 37, ANGLE_Y = 83, LIFT_Y = 129;
    /** Half the front view's height, half the angle band's, the lift band's. */
    private static final int FRONT_HALF = 25, ANGLE_HALF = 12, LIFT_H = 24;
    private static final float TEXT = 0.75F;
    /** Handles are picked within PICK pixels; a drag starts once the mouse has moved DRAG_START. */
    private static final double PICK = 4, DRAG_START = 2;
    private static final int UNDO_LIMIT = 64, SAVE_TICKS = 20, ADOPT_TICKS = 40, OUTCOME_TICKS = 160, PICK_TICKS = 6;
    /** Room kept free at the foot of the view for the notes, in pixels: on the Planform tab, and on the Wing tab of a craft. */
    private static final int PLANFORM_NOTES = 18, FLIGHT_NOTES = 32;
    private static final String KEY = "create_aerospace.wing_diagram.";

    private static final int PAPER = 0xFFEDE5CF, PAPER_LIGHT = 0xFFF6F1E3, PAPER_DARK = 0xFFE2D8BE, EDGE = 0xFF8A7B5A,
            INK = 0xFF3A3630, INK_SOFT = 0xFF7A715E, GRID = 0x332F6FA8, BLUE = 0xFF2F4F7F, BLUE_FILL = 0xB06085B6,
            GREY = 0xFF6E6656, GREY_FILL = 0x80A8A08A, DIM = 0xFFB4AA90, RED = 0xFFB23A34, RED_FILL = 0xC0C04A40,
            GREEN = 0xFF3D7A3A, BRIDGE_FILL = 0x606085B6, GREY_BRIDGE_FILL = 0x40A8A08A, DESIGN_LINE = 0xFF1F3550,
            SELECT_FILL = 0x402F6FA8, HELD_FILL = 0x50D9A33A, HELD_EDGE = 0xFFC98A1E, OUT_FILL = 0x50B23A34,
            OUT_EDGE = 0xFFB23A34, PLACE = 0xFF2F6FA8;

    enum Tab { WING, PLANFORM, SPAN, CHORD, NACA, FLAPS }

    /** Which of a flap's angles the Flaps tab's buttons change. */
    enum Setting { DOWN, UP, NEUTRAL }

    /** The preset button's choices: the design's presets and the wing as it is built now. */
    enum Choice { RECTANGULAR, TAPERED, DELTA, ELLIPTIC, AS_BUILT }

    private final WingDiagramEntity diagram;
    private final WingSolver.Slot<Built> solver = new WingSolver.Slot<>();
    private final WingSolver.Slot<Preview> previewSolver = new WingSolver.Slot<>();
    private @Nullable WingPanels.Snapshot submitted;
    private int submittedTurns = -1;
    private @Nullable WingDiagramNetwork.CraftInfo craft;
    private final Flyer flyer = new Flyer(), previewFlyer = new Flyer();
    private WingAssembly.Air air = new WingAssembly.Air(0, 0, 0);
    /** Where the craft's centre of mass was over the last second, a place a tick: how it flies now. */
    private final Deque<Vector3d> track = new ArrayDeque<>();
    private int ticks;
    private int x0, y0;
    private final List<Row> rows = new ArrayList<>();
    /** Warnings and readouts, shown at the foot of the top view. */
    private final List<Row> notes = new ArrayList<>();

    private Tab tab = Tab.WING;
    /** The design being edited (the sheet's, or the wing as built until the player changes it). */
    private @Nullable WingDesign design;
    /** True while the design is the wing as built, shown on a sheet with none: Apply waits for a change. */
    private boolean untouched;
    /** The surface the screen shows and designs, as the sheet holds it (see {@link WingDiagramEntity#surface}). */
    private @Nullable BlockPos shownSurface;
    /** Earlier designs: undo and redo bring back whether one was the wing as built, untouched, too. */
    private record Step(WingDesign design, boolean untouched) {}

    private final Deque<Step> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private boolean unsent;
    private int sentTick = -ADOPT_TICKS;
    private int selected;
    private @Nullable Drag drag;
    /** The last frame's view, for picking (frozen while dragging). */
    private @Nullable View view;
    private @Nullable WingPanels.Snapshot previewSnapshot;
    private int previewTurns = -1;
    private @Nullable WingDesign previewDesign;
    private @Nullable WingDiagramNetwork.Outcome outcome;
    private int outcomeTick;
    /** When an undo or redo was last sent: until its panels are here nobody knows what angle a flap's next step starts from. */
    private int undoneTick = -ADOPT_TICKS;
    private Choice choice = Choice.RECTANGULAR;
    private @Nullable Button flightButton, sideButton, splitButton, mergeButton, applyButton, undoButton;
    private @Nullable CycleButton<Choice> presetButton;
    private @Nullable CycleButton<Boolean> noseButton;
    private @Nullable Button incidenceDown, incidenceUp, clearButton;
    private @Nullable ChordDrag chordDrag;
    /** The station picked on the Span tab: the Chord and NACA tabs work on its section. */
    private int spanStation;
    private @Nullable SpanDrag spanDrag;
    /** The last frame's Span view, for picking (frozen while dragging). */
    private @Nullable SpanAxis spanAxis;
    private @Nullable CycleButton<Boolean> stepsButton;
    private @Nullable Button dihedralDown, dihedralUp;
    /** The design a preset was made from and what it made: the next preset clicked starts from the same one. */
    private @Nullable WingDesign presetFrom, presetMade;
    /** The NACA tab's row under the mouse: an entry, or {@link #hoverKeep} for the row that keeps the heights. */
    private Airfoil.@Nullable Entry hovered;
    private boolean hoverKeep;
    /** Tooltips of what the chord and NACA views draw, found while drawing them. */
    private @Nullable Component viewTip;
    // the last section estimate, as figures are drawn every frame
    private @Nullable Airfoil estimated;
    private int estimatedPoints;
    private @Nullable Section estimate;
    private String applyTip = "";
    /** The Wing tab's view: from the side, not from above. */
    private boolean beside;
    /** The view turns to the surface shown (a fin from the side) once its figures are in. */
    private boolean turnView = true;
    /** The surface shown is a fin: the buttons' words as last set. */
    private boolean finWords;
    /** The surface shown on the panels as submitted: a fin (TRUE), a wing or tail, or null when it is gone. */
    private @Nullable Boolean upright;
    /** When a click last picked a surface: another waits for the sheet's answer. */
    private int pickedTick = -PICK_TICKS;
    private @Nullable Button rootButton;
    /** The craft's flaps and the panels of the surface shown, as submitted; places from the block the sheet hangs on. */
    private List<WingHinges.Hinge> hinges = List.of();
    private java.util.Set<BlockPos> shownPanels = java.util.Set.of();
    /** The flap the Flaps tab's buttons work on. */
    private WingHinges.@Nullable Box picked;
    private Setting setting = Setting.DOWN;
    private @Nullable Frame frame;
    /** What was last sent of flaps, until the panels show it. */
    private @Nullable Sent sent;
    /** The change now being made step by step (a flap and which of its angles), and its number for the undo. */
    private @Nullable Object stroke;
    private int strokeNumber;
    /** Since when the picked flap could be out but isn't; -1: it is, or can't. */
    private int homeSince = -1;
    private @Nullable CycleButton<Setting> settingButton;
    private @Nullable Button stopDown, stopUp, removeButton;
    /** The panels an Apply was sent for: Apply waits for the panels it leaves (or for a refusal) before it is offered again. */
    private @Nullable WingPanels.Snapshot appliedOn;
    /** The designs applied here: laid, one reads as the fin as built, but it is the player's (an older one too, once undone to). */
    private final java.util.Set<WingDesign> applied = new java.util.HashSet<>();

    /**
     * A snapshot, the geometry built from it (null with no horizontal panel) and what the views draw; {@code root}: the end
     * a fin shown grows from by what it touches ({@link WingDesignSampler#rootSide}), 0 for a wing.
     */
    record Built(WingPanels.Snapshot snapshot, @Nullable WingAssembly.Geometry geometry, Drawing above, Drawing beside,
                 @Nullable BlockPos surface, int root) {
        static Built of(WingPanels.Snapshot snapshot, @Nullable WingAssembly.Geometry geometry, @Nullable Direction wake, @Nullable BlockPos surface) {
            Direction w = wake == null ? Direction.SOUTH : wake;
            int root = wake == null ? 0 : WingDesignSampler.rootSide(snapshot, surfaceLayout(snapshot, wake, surface));
            return new Built(snapshot, geometry, draw(snapshot, geometry, w, false), draw(snapshot, geometry, w, true), surface, root);
        }

        boolean isFin() {
            return root != 0;
        }

        Drawing drawing(boolean fromSide) {
            return fromSide ? beside : above;
        }
    }

    /**
     * Shapes in a view's plane, metres from the snapshot's origin along its axes: from above x to the craft's right and y
     * forward, from its left side x backward and y up.
     */
    record Drawing(List<float[]> fills, List<Integer> fillColours, List<float[]> lines, List<Integer> lineColours,
                   Vector3D x, Vector3D y, float minX, float maxX, float minY, float maxY) {}

    /** A design laid onto a snapshot: the sampler's result and the panels as Apply would leave them. */
    record Preview(WingPanels.Snapshot snapshot, int turns, WingDesign design, @Nullable Direction wake,
                   WingDesignSampler.@Nullable Result result, @Nullable Built after, @Nullable BlockPos surface, int handHeights,
                   WingAssembly.@Nullable Layout layout) {}

    /** A view's transform ({@link Drawing}'s axes); with the surface's anchor and the wake, it maps design points too. */
    record View(float scale, float cx, float cy, Vector3D x, Vector3D y,
                WingDesignSampler.@Nullable Anchor anchor, @Nullable Direction wake) {
        float[] screen(Vector3D q) {
            return new float[] {cx + (float) q.dotProduct(x) * scale, cy - (float) q.dotProduct(y) * scale};
        }

        Vector3D plane(double mx, double my) {
            return x.scalarMultiply((mx - cx) / scale).add(y.scalarMultiply((cy - my) / scale));
        }

        boolean maps() {
            return anchor != null && wake != null;
        }

        float[] design(int half, double y, double x) {
            return screen(WingDesignSampler.point(anchor, wake, half, y, x));
        }

        /** {span offset from the centreline (signed), x behind the anchor} under the mouse. */
        double[] designAt(double mx, double my) {
            return WingDesignSampler.coords(anchor, wake, plane(mx, my));
        }
    }

    /** A handle: a station's leading or trailing edge on one half (+1 or -1 along the span axis). */
    record Handle(int station, boolean leading, int half) {}

    private record Near(Handle handle, float x, float y, double distance) {}

    private static final class Drag {
        final double mx, my;
        final View view;
        final List<Near> candidates;
        @Nullable Handle handle;
        boolean free, pushed;
        /** The design as this drag last left it: anything else changing it ends the drag. */
        @Nullable WingDesign last;
        WingDesign.@Nullable Station origin;
        double[] start = new double[2];

        Drag(double mx, double my, View view, List<Near> candidates) {
            this.mx = mx;
            this.my = my;
            this.view = view;
            this.candidates = candidates;
        }
    }

    private record Row(String label, String value, int colour, @Nullable Component tooltip, boolean heading) {}

    /** What a chord view handle moves: a station's upper or lower surface or camber point, the nose, the tail, the incidence. */
    private enum Kind { UPPER, LOWER, CAMBER, NOSE, TAIL, INCIDENCE }

    private record ChordHandle(Kind kind, int station, float x, float y) {}

    private static final class ChordDrag {
        final Kind kind;
        final int station;
        /** The design's station the section belongs to. */
        final int at;
        final double mx, my, scale;
        /** True once the mouse has moved {@link #DRAG_START} from the press: a click alone changes nothing. */
        boolean started;
        final Airfoil origin;
        final double incidence;
        final boolean symmetric;
        boolean pushed;
        @Nullable WingDesign last;

        ChordDrag(ChordHandle h, int at, double mx, double my, double scale, Airfoil origin, double incidence, boolean symmetric) {
            this.kind = h.kind();
            this.station = h.station();
            this.at = at;
            this.mx = mx;
            this.my = my;
            this.scale = scale;
            this.origin = origin;
            this.incidence = incidence;
            this.symmetric = symmetric;
        }
    }

    /** A Span view handle: a station's height in the front view, or its section's angle below, on one half. */
    private record SpanHandle(boolean angle, int station, float x, float y) {}

    /**
     * The Span view's transform, the wing seen from behind, a fin lying on its left side with its root at the left:
     * {@code scale} pixels a block both ways, {@code centre} the root's place in the view, {@code sign} +1 when the span
     * axis runs to the view's right; heights are blocks above the middle of the root's layer (a fin's: to its right).
     */
    private record SpanAxis(float scale, int centre, int sign, double middle, double angleScale, WingDesignSampler.Anchor anchor,
                            Direction wake, WingDesignSampler.Levels levels) {
        /** How far across the wing's own span axis, from its centreline. */
        double across(Vector3D q) {
            return WingDesignSampler.coords(anchor, wake, q)[0];
        }

        double height(Vector3D q) {
            return q.dotProduct(WingDesignSampler.up(anchor, wake)) - levels.root() - 0.5;
        }

        /** The height the design draws the wing at, {@code y} out on one half. */
        double line(WingDesign d, int half, double y) {
            return d.rise(y) + (d.smooth() ? 0 : levels.at(anchor.centre() + half * y, anchor.centre()));
        }
    }

    private static final class SpanDrag {
        final SpanHandle handle;
        final SpanAxis axis;
        final double my;
        /** The design at the press, with the section a design without one starts from. */
        final WingDesign origin;
        final boolean alone;
        boolean started, pushed;
        @Nullable WingDesign last;

        SpanDrag(SpanHandle handle, SpanAxis axis, double my, WingDesign origin, boolean alone) {
            this.handle = handle;
            this.axis = axis;
            this.my = my;
            this.origin = origin;
            this.alone = alone;
        }
    }

    /** A frame drawn over panels on the Flaps tab, from the one pressed on ({@code from}: none of the surface shown), in its plane. */
    private static final class Frame {
        final double mx, my;
        final View view;
        final @Nullable BlockPos from;
        /** For this side alone, not the other half of the wing too. */
        final boolean alone;
        boolean started;
        WingHinges.@Nullable Box box;
        List<WingHinges.Box> boxes = List.of();
        @Nullable String refusal;

        Frame(double mx, double my, View view, @Nullable BlockPos from, boolean alone) {
            this.mx = mx;
            this.my = my;
            this.view = view;
            this.from = from;
            this.alone = alone;
        }
    }

    private record Sent(List<WingHinges.Box> boxes, WingHinges.Angles angles, int tick) {}

    public WingDiagramScreen(WingDiagramEntity diagram) {
        super(Component.translatable(KEY + "title"));
        this.diagram = diagram;
        this.design = diagram.design();
        this.shownSurface = diagram.surface();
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
        int bx = x0 + VIEW_X, by = y0 + HEIGHT - 24;
        flightButton = addRenderableWidget(Button.builder(Component.translatable(KEY + "flight"), b -> turnFlight())
                .bounds(bx, by, 96, 18).tooltip(Tooltip.create(Component.translatable(KEY + "flight.tip"))).build());
        sideButton = addRenderableWidget(Button.builder(Component.empty(), b -> beside = !beside)
                .bounds(bx + 98, by, 70, 18).tooltip(Tooltip.create(Component.translatable(KEY + "side.tip"))).build());
        presetButton = addRenderableWidget(CycleButton.<Choice>builder(c -> Component.translatable(KEY + "preset." + c.name().toLowerCase(Locale.ROOT)))
                .withValues(Choice.values()).withInitialValue(choice).displayOnlyValue()
                .withTooltip(c -> Tooltip.create(words("preset.tip")))
                .create(bx, by, 56, 18, Component.translatable(KEY + "preset"), (b, c) -> {
                    choice = c;
                    preset(c);
                }));
        splitButton = addRenderableWidget(Button.builder(Component.literal("+"), b -> split())
                .bounds(bx + 58, by, 14, 18).tooltip(Tooltip.create(Component.translatable(KEY + "split.tip"))).build());
        mergeButton = addRenderableWidget(Button.builder(Component.literal("\u2212"), b -> merge())
                .bounds(bx + 74, by, 14, 18).tooltip(Tooltip.create(Component.translatable(KEY + "merge.tip"))).build());
        applyButton = addRenderableWidget(Button.builder(Component.translatable(KEY + "apply"), b -> apply())
                .bounds(bx + 90, by, 40, 18).build());
        undoButton = addRenderableWidget(Button.builder(Component.translatable(KEY + "undo"), b -> undoPanels(false))
                .bounds(bx + 132, by, 36, 18).tooltip(Tooltip.create(Component.translatable(KEY + "undo.tip"))).build());
        rootButton = addRenderableWidget(Button.builder(Component.empty(), b -> turnRoot())
                .bounds(bx + VIEW_W - 66, y0 + VIEW_Y + 13, 64, 12).tooltip(Tooltip.create(Component.translatable(KEY + "root.tip"))).build());
        noseButton = addRenderableWidget(CycleButton.<Boolean>builder(round -> Component.translatable(KEY + (round ? "nose.round" : "nose.sharp")))
                .withValues(List.of(true, false)).withInitialValue(true).displayOnlyValue()
                .withTooltip(round -> Tooltip.create(Component.translatable(KEY + "nose.tip")))
                .create(bx, by, 56, 18, Component.translatable(KEY + "nose"), (b, round) -> setNose(round)));
        incidenceDown = addRenderableWidget(Button.builder(Component.literal("\u2212"), b -> incidence(-1))
                .bounds(bx + 58, by, 14, 18).tooltip(Tooltip.create(words("incidence.tip"))).build());
        incidenceUp = addRenderableWidget(Button.builder(Component.literal("+"), b -> incidence(1))
                .bounds(bx + 74, by, 14, 18).tooltip(Tooltip.create(words("incidence.tip"))).build());
        clearButton = addRenderableWidget(Button.builder(Component.translatable(KEY + "clear"), b -> clearHeights())
                .bounds(bx, by, 88, 18).tooltip(Tooltip.create(Component.translatable(KEY + "clear.tip"))).build());
        stepsButton = addRenderableWidget(CycleButton.<Boolean>builder(smooth -> Component.translatable(KEY + (smooth ? "steps.smooth" : "steps.stepped")))
                .withValues(List.of(false, true)).withInitialValue(false).displayOnlyValue()
                .withTooltip(smooth -> Tooltip.create(words("steps.tip")))
                .create(bx, by, 56, 18, Component.translatable(KEY + "steps"), (b, smooth) -> setSmooth(smooth)));
        dihedralDown = addRenderableWidget(Button.builder(Component.literal("\u2212"), b -> dihedral(-1))
                .bounds(bx + 58, by, 14, 18).tooltip(Tooltip.create(words("dihedral.tip"))).build());
        dihedralUp = addRenderableWidget(Button.builder(Component.literal("+"), b -> dihedral(1))
                .bounds(bx + 74, by, 14, 18).tooltip(Tooltip.create(words("dihedral.tip"))).build());
        settingButton = addRenderableWidget(CycleButton.<Setting>builder(s -> words("flap." + s.name().toLowerCase(Locale.ROOT)))
                .withValues(Setting.values()).withInitialValue(setting).displayOnlyValue()
                .withTooltip(s -> Tooltip.create(words("flap.setting.tip")))
                .create(bx, by, 56, 18, Component.translatable(KEY + "flap.setting"), (b, s) -> setting = s));
        stopDown = addRenderableWidget(Button.builder(Component.literal("\u2212"), b -> turnStop(-1))
                .bounds(bx + 58, by, 14, 18).tooltip(Tooltip.create(words("flap.step.tip"))).build());
        stopUp = addRenderableWidget(Button.builder(Component.literal("+"), b -> turnStop(1))
                .bounds(bx + 74, by, 14, 18).tooltip(Tooltip.create(words("flap.step.tip"))).build());
        removeButton = addRenderableWidget(Button.builder(Component.translatable(KEY + "flap.remove"), b -> removeFlap())
                .bounds(bx + 90, by, 40, 18).tooltip(Tooltip.create(Component.translatable(KEY + "flap.remove.tip"))).build());
        applyTip = "";
        refresh();
        updateButtons();
        requestCraft();
    }

    @Override
    public void removed() {
        if (unsent && editable()) {
            send(false); // the last change, if the screen closes before its save went out
        }
        super.removed();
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
        if (key == GLFW.GLFW_KEY_TAB && hasControlDown()) {
            switchTab(Tab.values()[(tab.ordinal() + 1) % Tab.values().length]);
            return true;
        }
        if (dragging()) {
            // nothing changes the design under a drag (a focused button's Space, a shortcut); Escape still closes
            return key == GLFW.GLFW_KEY_ESCAPE && super.keyPressed(key, scan, modifiers);
        }
        if (tab != Tab.WING && hasControlDown()) {
            if (key == GLFW.GLFW_KEY_Z && !hasShiftDown()) {
                if (tab == Tab.FLAPS) {
                    undoPanels(false);
                } else {
                    undoDesign();
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_Y || key == GLFW.GLFW_KEY_Z) {
                if (tab == Tab.FLAPS) {
                    undoPanels(true);
                } else {
                    redoDesign();
                }
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void tick() {
        // closes a block short of the server's reach, so the last change, sent as the screen closes, still lands
        if (minecraft == null || minecraft.player == null || diagram.isRemoved()
                || !minecraft.player.canInteractWithEntity(diagram, WingDiagramNetwork.REACH_SLOP - 1)) {
            onClose();
            return;
        }
        ticks++;
        SubLevel sub = Sable.HELPER.getContaining(diagram);
        if (sub != null) {
            track.addLast(new Vector3d(sub.logicalPose().position()));
            if (track.size() > 21) {
                track.removeFirst();
            }
        }
        if (ticks % 10 == 0 || tab == Tab.FLAPS && ticks == outcomeTick + 2) { // the changed panels come just after the outcome
            refresh();
        }
        if (ticks % 20 == 0) {
            requestCraft();
        }
        if (!java.util.Objects.equals(diagram.surface(), shownSurface)) {
            if (unsent && editable()) {
                send(false); // made for the surface shown until now: the server keeps it for that one
            }
            showSurface(diagram.surface());
        }
        // save a change at once, then at most once a second (and what is left when the screen closes); take the
        // sheet's design (another player's) when nothing here is waiting to go out, the old one kept for Ctrl+Z
        if (unsent && !dragging() && ticks - sentTick >= SAVE_TICKS && editable()) {
            send(false);
        }
        if (!unsent && !dragging() && ticks - sentTick >= ADOPT_TICKS) {
            WingDesign synced = diagram.design();
            if (synced != null && !synced.equals(design) && fits(synced)) {
                if (design != null) {
                    push(undo, new Step(design, untouched));
                }
                redo.clear();
                show(synced);
                untouched = false;
                submitPreview();
            }
        }
        WingSolver.Result<Built> result = solver.latest();
        flyer.update(result, result == null ? null : result.value());
        Built built = shownBuilt();
        if (built != null && turnView) {
            turnView = false;
            beside = built.isFin();
        }
        if (built != null && finWords != built.isFin()) {
            finWords = built.isFin();
            endDrag();
            rebuildWidgets();
        }
        Preview p = shownPreview();
        WingSolver.Result<Preview> pr = previewSolver.latest();
        previewFlyer.update(pr, p == null ? null : p.after());
        WingHinges.Hinge flap = pickedHinge();
        boolean home = flap != null && flap.fault() == null && submitted != null && submitted.onCraft() && !submitted.out().contains(flap.first());
        homeSince = !home ? -1 : homeSince < 0 ? ticks : homeSince;
        updateButtons();
    }

    // ---- data ------------------------------------------------------------------------------------------------------

    // The sheet shows another surface: its own design (or none yet), nothing of the last one's editing left.
    private void showSurface(@Nullable BlockPos surface) {
        shownSurface = surface;
        design = diagram.design();
        undo.clear();
        redo.clear();
        unsent = false;
        untouched = false;
        selected = 0;
        spanStation = 0;
        endDrag();
        appliedOn = null;
        applied.clear();
        pick(null);
        submitted = null;
        previewSnapshot = null;
        turnView = true;
        refresh();
    }

    private void refresh() {
        WingPanels.Snapshot snapshot = WingPanels.gather(diagram.level(), origin());
        int turns = turns();
        if (!snapshot.equals(submitted) || turns != submittedTurns) {
            if (!snapshot.isSameWing(submitted) || turns != submittedTurns) {
                appliedOn = null; // the panels changed: an Apply sent before has landed (or something else moved them)
            }
            submitted = snapshot;
            submittedTurns = turns;
            Direction wake = wake(snapshot, turns);
            BlockPos surface = shownSurface;
            WingAssembly.Layout layout = wake == null ? null : surfaceLayout(snapshot, wake, surface);
            upright = layout == null || layout.reference() < 0 ? null : layout.isUpright(snapshot.panels(), layout.reference());
            shownPanels = upright == null ? java.util.Set.of() : java.util.stream.IntStream.range(0, snapshot.panels().size())
                    .filter(i -> layout.wing()[i] == layout.reference()).mapToObj(i -> snapshot.panels().get(i).rel()).collect(java.util.stream.Collectors.toSet());
            hinges = WingHinges.find(snapshot, wake);
            if (sent != null && sent.boxes().stream().allMatch(b -> hinges.stream().anyMatch(h -> h.box().equals(b) && h.angles().equals(sent.angles())))) {
                sent = null;
            }
            solver.submit(() -> {
                WingAssembly.Geometry geometry = wake == null ? null : WingAssembly.build(snapshot, wake, surface, false);
                return Built.of(snapshot, geometry, wake, surface);
            });
            updateAir();
        }
        if (design != null && !fits(design)) {
            endDrag();
            undo.clear();
            redo.clear();
            design = null;
            unsent = false;
        }
        if (designing() && design == null) {
            design = asBuilt(0);
            untouched = design != null;
        }
        submitPreview();
    }

    private static @Nullable Direction wake(WingPanels.Snapshot snapshot, int turns) {
        Direction base = WingAssembly.defaultWake(snapshot.panels());
        return base == null ? null : WingAssembly.turned(base, turns);
    }

    /** The surface shown as it is built now, as a design (null with none); a fin's from the end {@code side} says (0: by what it touches). */
    private @Nullable WingDesign asBuilt(int side) {
        Direction wake = submitted == null ? null : wake(submitted, submittedTurns);
        return wake == null ? null : WingDesignSampler.asBuilt(submitted, surfaceLayout(submitted, wake, shownSurface), side);
    }

    // A wing's design on a fin, or a fin's on a wing (the panel picked was replaced by one standing the other way), can't
    // be laid: the screen starts from the surface as built, and the sheet's design stays there until something is changed.
    private boolean fits(WingDesign d) {
        return upright == null || upright == d.upright();
    }

    // The layout with the shown surface standing as the wing to design.
    static WingAssembly.Layout surfaceLayout(WingPanels.Snapshot snapshot, Direction wake, @Nullable BlockPos surface) {
        return WingAssembly.layout(snapshot.panels(), wake).showing(snapshot, surface);
    }

    private void submitPreview() {
        if (submitted == null || design == null) {
            return;
        }
        if (submitted.equals(previewSnapshot) && submittedTurns == previewTurns && design.equals(previewDesign)) {
            return;
        }
        WingPanels.Snapshot snapshot = previewSnapshot = submitted;
        int turns = previewTurns = submittedTurns;
        WingDesign d = previewDesign = design;
        Direction wake = wake(snapshot, turns);
        BlockPos surface = shownSurface;
        previewSolver.submit(() -> preview(snapshot, turns, d, wake, surface));
    }

    static Preview preview(WingPanels.Snapshot snapshot, int turns, WingDesign design, @Nullable Direction wake, @Nullable BlockPos surface) {
        if (wake == null) {
            return new Preview(snapshot, turns, design, null, null, null, surface, 0, null);
        }
        WingAssembly.Layout layout = surfaceLayout(snapshot, wake, surface);
        WingDesignSampler.Result r = WingDesignSampler.sample(snapshot, layout, design);
        WingPanels.Snapshot after = WingDesignSampler.applied(snapshot, r);
        WingAssembly.Geometry g = WingAssembly.build(after, wake, surface, false);
        int hand = 0;
        for (int i = 0; i < snapshot.panels().size(); i++) {
            hand += layout.reference() >= 0 && layout.wing()[i] == layout.reference() && snapshot.panels().get(i).data().offset().hasHeights() ? 1 : 0;
        }
        return new Preview(snapshot, turns, design, wake, r, Built.of(after, g, wake, surface), surface, hand, layout);
    }

    /** The latest figures, if they are the surface's shown now. */
    private @Nullable Built shownBuilt() {
        WingSolver.Result<Built> r = solver.latest();
        Built b = r == null ? null : r.value();
        return b != null && java.util.Objects.equals(b.surface(), shownSurface) ? b : null;
    }

    /** Whether the tab open works on the design, not on the wing as it is. */
    private boolean designing() {
        return tab != Tab.WING && tab != Tab.FLAPS;
    }

    /** Whether the view looks from the side: as chosen on the Wing tab, at a fin's planform. */
    private boolean fromSide() {
        return tab == Tab.WING ? beside : finWords;
    }

    // The words for a key; a fin's own where it has some.
    private Component words(String key, Object... args) {
        return Component.translatable(KEY + key + (finWords && net.minecraft.locale.Language.getInstance().has(KEY + key + ".fin") ? ".fin" : ""), args);
    }

    /** The latest preview, if it belongs to the panels and flight the main view shows; while a servo moves its flaps may be one look behind. */
    private @Nullable Preview shownPreview() {
        WingSolver.Result<Built> b = solver.latest();
        WingSolver.Result<Preview> r = previewSolver.latest();
        if (b == null || b.value() == null || r == null || r.value() == null) {
            return null;
        }
        Preview p = r.value();
        Built built = b.value();
        return p.snapshot().isSameWing(built.snapshot()) && built.geometry() != null && p.wake() == built.geometry().wake()
                && java.util.Objects.equals(p.surface(), shownSurface) && java.util.Objects.equals(built.surface(), shownSurface)
                ? p : null;
    }

    /** The preview of exactly the design being edited, on the panels as they are now (what Apply would do). */
    private @Nullable Preview currentPreview() {
        WingSolver.Result<Preview> r = previewSolver.latest();
        Preview p = r == null ? null : r.value();
        return p != null && design != null && p.design().equals(design) && p.snapshot().isSameWing(submitted)
                && p.turns() == submittedTurns && p.turns() == turns() && java.util.Objects.equals(p.surface(), shownSurface) ? p : null;
    }

    private void requestCraft() {
        PacketDistributor.sendToServer(new WingDiagramNetwork.CraftRequest(diagram.getId()));
    }

    void onOutcome(WingDiagramNetwork.Outcome o) {
        if (o.entity() == diagram.getId()) {
            outcome = o;
            outcomeTick = ticks;
            if (!o.message().isEmpty()) { // an undo's answer, a step of a flap has none; the look at the panels comes in two ticks
                undoneTick = Math.min(undoneTick, ticks + 2 - ADOPT_TICKS);
            }
            if (!o.done()) {
                appliedOn = null;
                sent = null;
            }
        }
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
            if (craft != null && craft.hasCentreOfMass() && craft.craft().equals(Optional.of(sub.getUniqueId()))) {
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

    /** The flight figures (mass and air) of one solver's geometry, redone when it or the craft's reply changes. */
    private final class Flyer {
        private long generation = -1;
        private @Nullable WingDiagramNetwork.CraftInfo seen;
        private WingAssembly.@Nullable Air through;
        private @Nullable WingAssembly.Flight flight;
        private @Nullable Vector3D centre;
        private double ballast = Double.NaN; // what is missing at the nose for a steady glide
        // the last flap's effect, as notes are written every frame
        private @Nullable List<Object> of;
        private WingAssembly.@Nullable Effect effect;

        void update(@Nullable WingSolver.Result<?> result, @Nullable Built built) {
            if (result == null || built == null || built.geometry() == null) {
                flight = null;
                generation = -1;
                return;
            }
            if (result.generation() == generation && java.util.Objects.equals(craft, seen) && air.equals(through)) {
                return;
            }
            generation = result.generation();
            seen = craft;
            through = air;
            double mass = onThisCraft(built) ? craft.mass() : Double.NaN;
            Vector3D com = null;
            BodyDrag body = BodyDrag.NONE;
            if (sameCraft(built)) {
                BlockPos o = built.snapshot().origin();
                body = new BodyDrag(craft.body().area(), craft.body().at().subtract(WingAssembly.vector(o)));
                com = new Vector3D(craft.comX() - o.getX(), craft.comY() - o.getY(), craft.comZ() - o.getZ());
            }
            flight = WingAssembly.fly(built.geometry(), mass, com, body, air);
            SubLevel holder = Sable.HELPER.getContaining(diagram.level(), diagram.getPos());
            ballast = com == null || holder == null ? Double.NaN : WingAssembly.noseBallast(built.geometry(), flight, mass, com, body, WingAssembly.ahead(holder.getPlot().getBoundingBox(), built.snapshot().origin(), built.geometry().wake(), com));
            centre = com;
            of = null;
        }

        /** What a degree of a flap does ({@code twin}: with its like on the other half), null where that isn't known (yet). */
        WingAssembly.@Nullable Effect effect(@Nullable Built built, WingHinges.Box flap, WingHinges.@Nullable Box twin) {
            WingAssembly.Geometry g = built == null ? null : built.geometry();
            if (g == null || flight == null) {
                return null;
            }
            List<Object> now = java.util.Arrays.asList(g, flight, flap, twin);
            if (!now.equals(of)) {
                of = now;
                WingHinges.Hinge h = hingeWith(g.hinges(), flap);
                effect = h == null ? null : WingAssembly.effect(g, flight, centre, h, twin == null ? null : hingeWith(g.hinges(), twin));
            }
            return effect;
        }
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
                && craft.craft().equals(Optional.ofNullable(built.snapshot().craft()));
    }

    // ---- editing the design ----------------------------------------------------------------------------------------

    private boolean editable() {
        return design != null && mayEdit();
    }

    private boolean mayEdit() {
        return !diagram.hasKeptData() && minecraft != null && minecraft.player != null
                && !minecraft.player.isSpectator() && minecraft.player.mayBuild();
    }

    private boolean dragging() {
        return drag != null || chordDrag != null || spanDrag != null || frame != null;
    }

    private void endDrag() {
        drag = null;
        chordDrag = null;
        spanDrag = null;
        frame = null;
    }

    // Another design on the screen: the selected segment and station stay where they were as nearly as they can.
    private void show(WingDesign next) {
        spanStation = design == null ? 0 : next.stationNear(design, spanStation);
        selected = Math.clamp(selected, 0, next.stations().size() - 2);
        design = next;
    }

    // A drag's next design: its first change makes an undo step ({@code pushed} from then on), the rest replace it.
    private boolean dragTo(@Nullable WingDesign next, boolean pushed) {
        if (next == null || next.equals(design)) {
            return pushed;
        }
        if (pushed) {
            show(next);
            dirty();
        } else {
            change(next);
        }
        return true;
    }

    /** A new edit: the old design goes on the undo stack. */
    private void change(@Nullable WingDesign next) {
        if (next == null || next.equals(design)) {
            return;
        }
        if (design != null) {
            push(undo, new Step(design, untouched));
        }
        redo.clear();
        show(next);
        untouched = false;
        dirty();
    }

    private void dirty() {
        unsent = true;
        submitPreview();
    }

    private static void push(Deque<Step> stack, Step d) {
        stack.push(d);
        while (stack.size() > UNDO_LIMIT) {
            stack.removeLast();
        }
    }

    private void undoDesign() {
        if (editable() && !undo.isEmpty()) {
            push(redo, new Step(design, untouched));
            restored(undo.pop());
        }
    }

    private void redoDesign() {
        if (editable() && !redo.isEmpty()) {
            push(undo, new Step(design, untouched));
            restored(redo.pop());
        }
    }

    // Back to an earlier design. The wing as built on a sheet that had none is untouched again (Apply off): the sheet
    // drops what this screen saved meanwhile (an empty save), so it isn't taken back from the sheet either.
    private void restored(Step step) {
        show(step.design());
        untouched = step.untouched();
        if (untouched) {
            unsent = false;
            PacketDistributor.sendToServer(new WingDiagramNetwork.Design(diagram.getId(), new CompoundTag(), false, turns(),
                    Optional.ofNullable(shownSurface)));
            sentTick = ticks;
            submitPreview();
        } else {
            dirty();
        }
    }

    private void preset(Choice c) {
        if (diagram.hasKeptData() || minecraft == null || minecraft.player == null || !minecraft.player.mayBuild()) {
            return;
        }
        WingDesign base = design == null ? asBuilt(0) : design == presetMade ? presetFrom : design;
        if (base == null) {
            return;
        }
        WingDesign built = c == Choice.AS_BUILT ? asBuilt(base.side()) : null;
        change(c != Choice.AS_BUILT ? base.preset(WingDesign.Preset.valueOf(c.name())) : built == null ? null : base.respanned(built.stations()));
        presetFrom = base;
        presetMade = design;
    }

    // A fin's design laid from its other end: the fin as built is read from there (untouched, though the panels may have
    // changed since, or as built again); another design keeps its values, one applied here too, though it reads as built now.
    // shortcut: the screen opened anew can't tell an applied one, and reads it from there; undo the panels first.
    private void turnRoot() {
        if (editable() && design.upright()) {
            change(untouched || !applied.contains(design) && design.equals(asBuilt(design.side())) ? asBuilt(-design.side()) : design.withSide(-design.side()));
        }
    }

    private void split() {
        if (editable()) {
            change(design.split(selected));
        }
    }

    private void merge() {
        if (editable()) {
            change(design.merge(selected));
        }
    }

    private void apply() {
        Preview p = currentPreview();
        if (editable() && p != null) {
            PacketDistributor.sendToServer(new WingDiagramNetwork.Design(diagram.getId(), design.write(), true, p.turns(),
                    Optional.ofNullable(shownSurface)));
            unsent = false;
            sentTick = ticks;
            appliedOn = p.snapshot();
            applied.add(design);
        }
    }

    private void send(boolean apply) {
        PacketDistributor.sendToServer(new WingDiagramNetwork.Design(diagram.getId(), design.write(), apply, turns(),
                Optional.ofNullable(shownSurface)));
        unsent = false;
        sentTick = ticks;
    }

    private void undoPanels(boolean redo) {
        if (!diagram.hasKeptData()) {
            PacketDistributor.sendToServer(new WingDiagramNetwork.Undo(diagram.getId(), redo));
            appliedOn = null; // the panels may be back as they were before the next look at them
            sent = null;
            undoneTick = ticks;
        }
    }

    private void setNose(boolean round) {
        if (editable() && design.section() != null) {
            Airfoil a = shownSection();
            change(design.withStationSection(editStation(), round ? a.withRoundNose() : a.withNose(0)));
        }
    }

    private void incidence(int direction) {
        if (editable() && design.section() != null) {
            change(turned(direction * (hasShiftDown() ? 0.1 : 0.5)));
        }
    }

    // The section shown on the Chord tab turned by some degrees, at its station alone.
    private WingDesign turned(double degrees) {
        return design.withAngle(editStation(), shownIncidence() + degrees, true);
    }

    // The design's dihedral, twist and station sections are laid with a section: one without starts from the proposal.
    private static WingDesign sectioned(WingDesign d) {
        return d.section() == null ? d.withSection(PROPOSAL, 0) : d;
    }

    // A design given dihedral on a wing without steps is smooth, so steps built for it later are joined.
    private static WingDesign joined(WingDesign d, WingDesignSampler.@Nullable Levels levels) {
        return levels == null || levels.stepped() ? d : d.withSmooth(true);
    }

    private WingDesignSampler.@Nullable Levels levels() {
        Preview p = shownPreview();
        return p == null || p.result() == null ? null : p.result().levels();
    }

    // Dihedral a step up or down: the picked station's segment and the ones in line with it, every segment's at the root.
    private void dihedral(int direction) {
        if (!editable()) {
            return;
        }
        WingDesign next = joined(sectioned(design), levels());
        double by = direction * (hasShiftDown() ? 0.1 : 0.5);
        change(spanStation > 0 ? next.withDihedral(spanStation, next.dihedralAt(spanStation) + by, false)
                : next.withDihedralChanged(by));
    }

    // Steps joined on one line, or kept. Joining a wing with no dihedral takes the one that fits its steps best, and
    // parting it again gives that back.
    private void setSmooth(boolean smooth) {
        WingDesignSampler.Levels levels = levels();
        if (!editable() || levels == null) {
            return;
        }
        WingDesign next = sectioned(design).withSmooth(smooth);
        int tip = next.stations().size() - 1;
        double from = smooth ? 0 : levels.fit(), to = smooth ? levels.fit() : 0;
        if (Double.isFinite(levels.fit()) && next.stations().stream().skip(1).allMatch(s -> Math.abs(s.dihedral() - from) < 1e-3)) {
            next = next.withDihedral(tip, to, false);
        }
        change(next);
    }

    private void clearHeights() {
        Preview p = currentPreview();
        if (editable() && p != null) {
            PacketDistributor.sendToServer(new WingDiagramNetwork.ClearHeights(diagram.getId(), p.turns(), Optional.ofNullable(shownSurface)));
            appliedOn = p.snapshot(); // Apply and Clear wait for the panels it leaves
        }
    }

    private void switchTab(Tab to) {
        if (tab != to) {
            tab = to;
            endDrag();
            if (minecraft != null) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
            }
            refresh();
            updateButtons();
        }
    }

    private void updateButtons() {
        if (flightButton == null) {
            return;
        }
        boolean plan = tab == Tab.PLANFORM, kept = diagram.hasKeptData();
        flightButton.visible = sideButton.visible = tab == Tab.WING;
        sideButton.setMessage(Component.translatable(KEY + (beside ? "side.above" : "side.beside")));
        flightButton.active = !kept;
        for (AbstractWidget b : new AbstractWidget[] {presetButton, splitButton, mergeButton}) {
            b.visible = plan;
        }
        applyButton.visible = designing();
        undoButton.visible = tab != Tab.WING;
        settingButton.visible = stopDown.visible = stopUp.visible = removeButton.visible = tab == Tab.FLAPS;
        WingHinges.Hinge flap = pickedHinge();
        settingButton.active = removeButton.active = flap != null && mayEdit();
        stopDown.active = settingButton.active && !stepped(flap, -1, 1).equals(settings(flap));
        stopUp.active = settingButton.active && !stepped(flap, 1, 1).equals(settings(flap));
        rootButton.visible = plan && design != null && design.upright();
        rootButton.active = editable();
        rootButton.setMessage(Component.translatable(KEY + (design != null && design.side() < 0 ? "root.upper" : "root.lower")));
        noseButton.visible = incidenceDown.visible = incidenceUp.visible = tab == Tab.CHORD;
        clearButton.visible = tab == Tab.NACA;
        stepsButton.visible = dihedralDown.visible = dihedralUp.visible = tab == Tab.SPAN;
        WingDesignSampler.Levels levels = levels();
        stepsButton.active = editable() && levels != null && levels.stepped();
        if (stepsButton.getValue() != (design != null && design.smooth())) {
            stepsButton.setValue(design != null && design.smooth());
        }
        dihedralDown.active = dihedralUp.active = editable();
        Airfoil section = design == null || design.section() == null ? null : shownSection();
        noseButton.active = editable() && section != null;
        if (noseButton.getValue() != (section == null || section.nose() > 0)) {
            noseButton.setValue(section == null || section.nose() > 0);
        }
        incidenceDown.active = noseButton.active && !turned(-0.1).equals(design);
        incidenceUp.active = noseButton.active && !turned(0.1).equals(design);
        presetButton.active = !kept && submitted != null;
        splitButton.active = editable() && design.stations().size() < WingDesign.MAX_STATIONS;
        mergeButton.active = editable() && design.stations().size() > WingDesign.MIN_STATIONS;
        undoButton.active = !kept;
        Preview p = currentPreview();
        WingDesignSampler.Result r = p == null ? null : p.result();
        String tip;
        if (kept) {
            tip = Component.translatable(KEY + "status.kept").getString();
        } else if (p == null) {
            tip = Component.translatable(KEY + "status.computing").getString();
        } else if (r == null) {
            tip = Component.translatable(KEY + "status.no_wing").getString();
        } else if (r.refusal() != null) {
            tip = Component.translatable(KEY + "apply.refused", r.refusal()).getString();
        } else if (r.designs().isEmpty()) {
            tip = r.heightsKept() > 0 ? Component.translatable(KEY + "apply.kept", r.heightsKept()).getString()
                    : Component.translatable(KEY + "apply.nothing").getString();
        } else if (untouched) {
            tip = Component.translatable(KEY + "apply.untouched").getString();
        } else {
            tip = Component.translatable(KEY + "apply.tip", r.designs().size()).getString();
        }
        applyButton.active = editable() && r != null && r.refusal() == null && !r.designs().isEmpty()
                && !untouched && !p.snapshot().isSameWing(appliedOn);
        clearButton.active = editable() && r != null && r.refusal() == null && p.handHeights() > 0 && !p.snapshot().isSameWing(appliedOn);
        if (!tip.equals(applyTip)) {
            applyTip = tip;
            applyButton.setTooltip(Tooltip.create(Component.literal(tip)));
        }
    }

    // ---- the mouse -------------------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) {
            setFocused(null); // so Enter or Space doesn't press the button again
            return true;
        }
        if (button != 0) {
            return false;
        }
        int tx = x0 + VIEW_X, ty = y0 + 4;
        if (my >= ty && my < y0 + VIEW_Y) {
            for (Tab t : Tab.values()) {
                if (mx >= tx && mx < tx + TAB_W[t.ordinal()]) {
                    switchTab(t);
                    return true;
                }
                tx += TAB_W[t.ordinal()] + 2;
            }
        }
        View v = view;
        boolean inView = mx >= x0 + VIEW_X && mx < x0 + VIEW_X + VIEW_W && my >= y0 + VIEW_Y && my < y0 + VIEW_Y + VIEW_H;
        if (tab == Tab.CHORD && editable() && inView) {
            double scale = chordScale();
            ChordHandle h = chordHandleAt(mx, my, scale);
            if (h != null) {
                spanStation = editStation(); // a first section is the root's, and so are the edits after it
                chordDrag = new ChordDrag(h, editStation(), mx, my, scale, shownSection(), shownIncidence(), hasShiftDown());
            }
            return true;
        }
        if (tab == Tab.SPAN && editable() && inView && spanAxis != null) {
            SpanHandle h = spanHandleAt(spanAxis, mx, my);
            if (h != null) {
                spanDrag = new SpanDrag(h, spanAxis, my, sectioned(design), hasShiftDown());
                spanStation = h.station();
            } else {
                double y = Math.abs(mx - spanX(spanAxis, 0)) / spanAxis.scale();
                List<WingDesign.Station> st = design.stations();
                for (int k = 0; k < st.size(); k++) {
                    spanStation = Math.abs(st.get(k).y() - y) < Math.abs(st.get(spanStation).y() - y) ? k : spanStation;
                }
            }
            return true;
        }
        if (tab == Tab.NACA && inView) {
            for (int n = -1; n < Airfoil.LIBRARY.size() && editable(); n++) {
                int[] r = libraryRow(n);
                if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + LIB_ROW) {
                    spanStation = editStation();
                    change(design.withStationSection(spanStation, n < 0 ? null : Airfoil.LIBRARY.get(n).airfoil()));
                }
            }
            return true;
        }
        if (tab == Tab.WING && v != null && inView) {
            pickSurface(v, mx, my);
            return true;
        }
        if (tab == Tab.FLAPS && v != null && inView) {
            frame = new Frame(mx, my, v, panelAt(v, mx, my), hasShiftDown());
            return true;
        }
        if (tab == Tab.PLANFORM && editable() && v != null && v.maps() && inView) {
            List<Near> near = handlesNear(v, mx, my);
            if (!near.isEmpty()) {
                drag = new Drag(mx, my, v, near);
                return true;
            }
            int k = segmentAt(v, mx, my);
            if (k >= 0) {
                selected = k;
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (chordDrag != null && button == 0) {
            dragChord(chordDrag, mx, my);
            return true;
        }
        if (spanDrag != null && button == 0) {
            dragSpan(spanDrag, my);
            return true;
        }
        if (frame != null && button == 0) {
            dragFrame(frame, mx, my);
            return true;
        }
        Drag d = drag;
        if (d == null || button != 0) {
            return super.mouseDragged(mx, my, button, dx, dy);
        }
        if (!editable() || d.last != null && d.last != design) {
            drag = null;
            return true;
        }
        if (d.handle == null) {
            if (Math.hypot(mx - d.mx, my - d.my) < DRAG_START) {
                return true;
            }
            d.start = d.view.designAt(d.mx, d.my);
            d.handle = pick(d, d.view.designAt(mx, my));
            if (d.handle.station() >= design.stations().size()) {
                drag = null;
                return true;
            }
            d.free = hasShiftDown() && d.handle.station() > 0;
            d.origin = design.stations().get(d.handle.station());
            d.last = design;
            selected = Math.max(d.handle.station() - 1, 0);
        }
        Handle h = d.handle;
        WingDesign.Station o = d.origin;
        double[] now = d.view.designAt(mx, my);
        boolean whole = AeroPanelKeys.held(AeroPanelKeys.SNAP);
        double move = now[1] - d.start[1];
        double le = o.le(), te = o.te(), y = o.y();
        if (h.leading()) {
            le = Math.min(snap(o.le() + move, whole), o.te());
        } else {
            te = Math.max(snap(o.te() + move, whole), o.le());
        }
        List<WingDesign.Station> st = design.stations();
        int k = h.station();
        if (d.free) {
            double out = o.y() + h.half() * (now[0] - d.start[0]);
            double centre = d.view.anchor().centre();
            out = whole ? h.half() * (Math.round(centre + h.half() * out) - centre) : snap(out, false);
            double lo = st.get(k - 1).y() + WingDesign.STEP_GAP, hi = k + 1 < st.size() ? st.get(k + 1).y() - WingDesign.STEP_GAP : WingDesign.LIMIT;
            y = Math.clamp(out, lo, Math.max(lo, hi));
        }
        d.pushed = dragTo(design.withEdges(k, y, le, te), d.pushed);
        d.last = design;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragging() && button == 0) {
            Frame f = frame;
            endDrag();
            if (f != null) {
                leaveFrame(f);
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    // ---- the span view -----------------------------------------------------------------------------------------------

    // Where the Span view stands: the whole wing across it, at one scale both ways, so an angle drawn is the angle laid.
    private @Nullable SpanAxis spanAxis(Preview p) {
        WingDesignSampler.Levels levels = p.result().levels();
        WingDesignSampler.Anchor anchor = p.result().anchor();
        if (levels == null || anchor == null || levels.steps().isEmpty()) {
            return null;
        }
        Vector3D across = WingDesignSampler.point(anchor, p.wake(), 1, 1, 0).subtract(WingDesignSampler.point(anchor, p.wake(), 1, 0, 0));
        int side = anchor.side(), sign = side != 0 ? side : across.dotProduct(WingAssembly.vector(WingAssembly.right(p.wake()))) < 0 ? -1 : 1;
        int centre = side != 0 ? 8 : SPAN_X;
        SpanAxis flat = new SpanAxis(1, centre, sign, 0, 1, anchor, p.wake(), levels);
        double reach = Math.max(design.halfSpan(), Math.max(levels.steps().lastKey() + 1 - anchor.centre(), anchor.centre() - levels.steps().firstKey()));
        double low = java.util.Collections.min(levels.steps().values()) - 0.5, high = java.util.Collections.max(levels.steps().values()) + 0.5, angle = 4;
        for (WingDesign.Station s : design.stations()) {
            for (int half : anchor.sides()) {
                low = Math.min(low, flat.line(design, half, s.y()));
                high = Math.max(high, flat.line(design, half, s.y()));
            }
            angle = Math.max(angle, Math.abs(design.angleAt(s.y())));
        }
        float scale = (float) Math.min(Math.min((side != 0 ? VIEW_W - centre - 8 : SPAN_X - 6) / reach, 24), 2 * FRONT_HALF / (high - low));
        return new SpanAxis(scale, centre, sign, 0.5 * (low + high), ANGLE_HALF / (angle + 1), anchor, p.wake(), levels);
    }

    private float spanX(SpanAxis a, double across) {
        return x0 + VIEW_X + a.centre() + (float) (a.sign() * across * a.scale());
    }

    private float frontY(SpanAxis a, double height) {
        return y0 + VIEW_Y + FRONT_Y - (float) ((height - a.middle()) * a.scale());
    }

    private float angleY(SpanAxis a, double degrees) {
        return y0 + VIEW_Y + ANGLE_Y - (float) (Math.clamp(degrees * a.angleScale(), -ANGLE_HALF, ANGLE_HALF));
    }

    private List<SpanHandle> spanHandles(SpanAxis a) {
        List<SpanHandle> out = new ArrayList<>();
        for (int k = design.stations().size() - 1; k >= 0; k--) {
            double y = design.stations().get(k).y();
            for (int half : halves(a.anchor(), k)) {
                out.add(new SpanHandle(true, k, spanX(a, half * y), angleY(a, design.angleAt(y))));
                if (k > 0) {
                    out.add(new SpanHandle(false, k, spanX(a, half * y), frontY(a, a.line(design, half, y))));
                }
            }
        }
        return out;
    }

    // The halves a station has handles on: both, the root one.
    private static int[] halves(WingDesignSampler.Anchor anchor, int station) {
        int[] sides = anchor.sides();
        return station == 0 ? new int[] {sides[sides.length - 1]} : sides;
    }

    // The nearest handle within PICK pixels, the outermost of those as near within 2 (they come outermost first).
    private @Nullable SpanHandle spanHandleAt(SpanAxis a, double mx, double my) {
        List<SpanHandle> near = spanHandles(a).stream().filter(h -> Math.hypot(h.x() - mx, h.y() - my) <= PICK).toList();
        double nearest = near.stream().mapToDouble(h -> Math.hypot(h.x() - mx, h.y() - my)).min().orElse(0);
        return near.stream().filter(h -> Math.hypot(h.x() - mx, h.y() - my) <= nearest + 2).findFirst().orElse(null);
    }

    // Each drag starts from the design at the press; only the way up and down counts.
    private void dragSpan(SpanDrag d, double my) {
        if (!editable() || d.last != null && d.last != design) {
            spanDrag = null;
            return;
        }
        if (!d.started && Math.abs(my - d.my) < DRAG_START) {
            return;
        }
        d.started = true;
        double up = d.my - my, y = d.origin.stations().get(d.handle.station()).y();
        double degrees = d.handle.angle() ? d.origin.angleAt(y) + up / d.axis.angleScale()
                : d.origin.dihedralTo(d.handle.station(), d.origin.rise(y) + up / d.axis.scale(), d.alone);
        degrees = AeroPanelKeys.held(AeroPanelKeys.SNAP) ? Math.round(degrees * 2) / 2.0 : degrees;
        d.pushed = dragTo(d.handle.angle() ? d.origin.withAngle(d.handle.station(), degrees, d.alone)
                : joined(d.origin, d.axis.levels()).withDihedral(d.handle.station(), degrees, d.alone), d.pushed);
        d.last = design;
    }

    // ---- the chord view ----------------------------------------------------------------------------------------------

    /** The design's station whose section the Chord and NACA tabs work on: the Span tab's, the root without a section. */
    private int editStation() {
        return design == null || design.section() == null ? 0 : spanStation;
    }

    /** The section shown on the Chord tab: the design's at that station, or the proposal while it has none. */
    private Airfoil shownSection() {
        return design != null && design.section() != null ? design.sectionAt(design.stations().get(editStation()).y()) : PROPOSAL;
    }

    private double shownIncidence() {
        return design == null ? 0 : design.angleAt(design.stations().get(editStation()).y());
    }

    /** The chord view's pixels per unit of height over chord: twice the chord's while everything fits (frozen in a drag). */
    private double chordScale() {
        if (chordDrag != null) {
            return chordDrag.scale;
        }
        Airfoil a = shownSection();
        double tan = Math.tan(Math.toRadians(shownIncidence())), most = Math.abs((INCIDENCE_AT - 0.25) * tan);
        most = Math.max(most, Math.abs(0.29 * tan));
        for (int i = 0; i <= 40; i++) {
            double x = i / 40.0;
            most = Math.max(most, Math.max(Math.abs(a.upper(x)), Math.abs(a.lower(x))));
        }
        return CHORD_LEN * (most > 0.19 ? 1 : 2);
    }

    private float chordX(double xi) {
        return x0 + VIEW_X + CHORD_X + (float) (CHORD_LEN * xi);
    }

    private float chordY(double eta, double scale) {
        return y0 + VIEW_Y + CHORD_Y - (float) (scale * eta);
    }

    private List<ChordHandle> chordHandles(Airfoil a, double incidence, double scale) {
        List<ChordHandle> out = new ArrayList<>();
        for (int k = 0; k < Airfoil.STATIONS; k++) {
            double x = Airfoil.station(k), z = a.camberAt(k), t = a.thicknessAt(k);
            out.add(new ChordHandle(Kind.CAMBER, k, chordX(x), chordY(z, scale)));
            out.add(new ChordHandle(Kind.UPPER, k, chordX(x), chordY(z + t / 2, scale)));
            out.add(new ChordHandle(Kind.LOWER, k, chordX(x), chordY(z - t / 2, scale)));
        }
        // the radius stood up from the nose point: it follows the drag one to one, and stays clear of U0
        out.add(new ChordHandle(Kind.NOSE, 0, chordX(0), chordY(a.camber(0) + a.nose(), scale)));
        out.add(new ChordHandle(Kind.TAIL, 0, chordX(1), chordY(a.tail() / 2, scale)));
        double tan = Math.tan(Math.toRadians(incidence));
        out.add(new ChordHandle(Kind.INCIDENCE, 0, chordX(INCIDENCE_AT), chordY((INCIDENCE_AT - 0.25) * tan, scale)));
        return out;
    }

    // The nearest handle within PICK pixels; within a pixel of another the nose, then a camber point (which keeps the
    // thickness, where a pair is at its thinnest), comes first.
    private @Nullable ChordHandle chordHandleAt(double mx, double my, double scale) {
        ChordHandle best = null;
        double bestDistance = Double.MAX_VALUE;
        for (ChordHandle h : chordHandles(shownSection(), shownIncidence(), scale)) {
            double d = Math.hypot(h.x() - mx, h.y() - my);
            if (d > PICK) {
                continue;
            }
            int rank = priority(h.kind()), bestRank = best == null ? 0 : priority(best.kind());
            boolean better = best == null || (Math.abs(d - bestDistance) <= 1 && rank != bestRank ? rank > bestRank : d < bestDistance);
            if (better) {
                best = h;
                bestDistance = d;
            }
        }
        return best;
    }

    private static int priority(Kind kind) {
        return kind == Kind.NOSE ? 2 : kind == Kind.CAMBER ? 1 : 0;
    }

    // Each drag starts from the section at the press: the mouse's height from the press, in chord units, is the move.
    private void dragChord(ChordDrag d, double mx, double my) {
        if (!editable() || d.last != null && d.last != design) {
            chordDrag = null;
            return;
        }
        if (!d.started && Math.hypot(mx - d.mx, my - d.my) < DRAG_START) {
            return;
        }
        d.started = true;
        double delta = (d.my - my) / d.scale;
        boolean snap = AeroPanelKeys.held(AeroPanelKeys.SNAP);
        WingDesign next, base = design.section() == null ? design.withSection(d.origin, 0) : design;
        if (d.kind == Kind.INCIDENCE) {
            double arm = INCIDENCE_AT - 0.25;
            double degrees = Math.toDegrees(Math.atan((arm * Math.tan(Math.toRadians(d.incidence)) + delta) / arm));
            next = base.withAngle(d.at, snap ? Math.round(degrees * 2) / 2.0 : degrees, true);
        } else {
            Airfoil.Handle h = Airfoil.Handle.valueOf(d.kind.name());
            next = base.withStationSection(d.at, d.origin.moved(h, d.station, delta, d.symmetric, snap));
        }
        d.pushed = dragTo(next, d.pushed);
        d.last = design;
    }

    /** The NACA tab's rows: the row keeping the heights first, then the library's, in two columns. */
    private int[] libraryRow(int n) {
        int vx = x0 + VIEW_X, vy = y0 + VIEW_Y;
        if (n < 0) {
            return new int[] {vx + 4, vy + 4, VIEW_W - 8};
        }
        int column = n < 6 || n == 15 ? 0 : 1, row = n == 15 ? 6 : column == 0 ? n : n - 6;
        return new int[] {vx + 4 + column * LIB_COL, vy + 4 + LIB_ROW + 3 + row * LIB_ROW, LIB_W};
    }

    private static Component libraryName(Airfoil.Entry e) {
        return e.id().startsWith("reflex") ? Component.translatable(KEY + "naca." + e.id()) : Component.literal("NACA " + e.id());
    }

    /** The mean chord (a station's own past the root) in whole blocks, 1 to 8: the grid a section is estimated on (8 points a block). */
    private int chordBlocks() {
        int k = editStation();
        return design == null ? 1 : Math.clamp(Math.round(k > 0 ? design.stations().get(k).chord() : design.meanChord()), 1, 8);
    }

    private Section estimate(Airfoil a, int points) {
        if (!a.equals(estimated) || points != estimatedPoints) {
            estimated = a;
            estimatedPoints = points;
            estimate = a.section(points);
        }
        return estimate;
    }

    // A click on the Wing tab's view: the surface under it becomes the one shown (on every viewer's screen: the sheet
    // holds it); where several lie behind one another, the one behind the surface shown, the nearest one first. From the
    // side a surface seen edge on counts only where no fin is: picking it turns the view, and the next click with it.
    private void pickSurface(View v, double mx, double my) {
        Built built = shownBuilt();
        WingAssembly.Geometry g = built == null ? null : built.geometry();
        if (g == null || !g.ok() || diagram.hasKeptData() || ticks - pickedTick < PICK_TICKS) {
            return;
        }
        Vector3D q = v.plane(mx, my);
        Vector3D toViewer = v.x().crossProduct(v.y());
        WingPanels.Snapshot snapshot = built.snapshot();
        List<WingPanels.Panel> panels = snapshot.panels();
        List<Integer> under = java.util.stream.IntStream.range(0, panels.size())
                .filter(i -> g.wing()[i] >= 0 && isUnder(panels.get(i).rel(), q, toViewer)).boxed()
                .sorted(Comparator.comparingDouble(i -> -WingAssembly.middle(panels.get(i).rel()).dotProduct(toViewer))).toList();
        java.util.function.Predicate<Integer> upright = i -> panels.get(i).axes().facing().getAxis() != Direction.Axis.Y;
        if (fromSide() && under.stream().anyMatch(upright)) {
            under = under.stream().filter(upright).toList();
        }
        WingAssembly.Layout layout = new WingAssembly.Layout(g.wake(), g.wing(), g.broadside(), g.reference(), List.of());
        List<BlockPos> picks = new ArrayList<>(); // a panel of each surface there
        for (int i : under) {
            BlockPos p = panels.get(i).rel();
            if (picks.stream().noneMatch(o -> WingAssembly.sameSurface(layout, snapshot, o, p))) {
                picks.add(p);
            }
        }
        int now = 0;
        while (now < picks.size() && !WingAssembly.sameSurface(layout, snapshot, picks.get(now), built.surface())) {
            now++;
        }
        int next = now == picks.size() ? 0 : (now + 1) % picks.size();
        if (picks.isEmpty() || next == now) {
            return;
        }
        BlockPos pick = picks.get(next);
        if (unsent && editable()) {
            send(false); // the shown surface's last change goes out before the sheet switches
        }
        pickedTick = ticks;
        PacketDistributor.sendToServer(new WingDiagramNetwork.Surface(diagram.getId(),
                WingAssembly.sameSurface(layout, snapshot, pick, null) ? Optional.empty() : Optional.of(pick)));
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1));
        }
    }

    // ---- the flaps -------------------------------------------------------------------------------------------------

    private static WingHinges.@Nullable Hinge hingeWith(List<WingHinges.Hinge> hinges, WingHinges.@Nullable Box box) {
        return hinges.stream().filter(h -> h.box().equals(box)).findFirst().orElse(null);
    }

    private WingHinges.@Nullable Hinge pickedHinge() {
        return hingeWith(hinges, picked);
    }

    private WingHinges.@Nullable Hinge hingeAt(@Nullable BlockPos rel) {
        return hinges.stream().filter(h -> h.holds(rel)).findFirst().orElse(null);
    }

    private void pick(WingHinges.@Nullable Box box) {
        picked = box;
        homeSince = -1;
    }

    /** The other half's flap that goes with this one: its mirror image, set as it is; null for a fin's. */
    private WingHinges.@Nullable Hinge twin(WingHinges.Hinge h) {
        WingHinges.Box there = mirrored(h.box());
        return hinges.stream().filter(o -> o != h && o.box().equals(there) && settings(o).equals(settings(h))).findFirst().orElse(null);
    }

    private WingHinges.@Nullable Box mirrored(WingHinges.Box box) {
        Direction wake = submitted == null ? null : wake(submitted, submittedTurns);
        return wake == null || upright == null || upright ? null : WingHinges.mirrored(box, shownPanels, wake);
    }

    private WingHinges.Angles settings(WingHinges.Hinge h) {
        return sent != null && ticks - sent.tick() < ADOPT_TICKS && sent.boxes().contains(h.box()) ? sent.angles() : h.angles();
    }

    // The nearest panel of the surface shown under the mouse.
    private @Nullable BlockPos panelAt(View v, double mx, double my) {
        Vector3D q = v.plane(mx, my), toViewer = v.x().crossProduct(v.y());
        return shownPanels.stream().filter(p -> isUnder(p, q, toViewer))
                .max(Comparator.comparingDouble(p -> WingAssembly.middle(p).dotProduct(toViewer))).orElse(null);
    }

    private void dragFrame(Frame f, double mx, double my) {
        if (f.from == null || !mayEdit() || !f.started && Math.hypot(mx - f.mx, my - f.my) < (hingeAt(f.from) == null ? 1 : 2) * DRAG_START) {
            return;
        }
        Vector3D by = f.view.plane(mx, my).subtract(WingAssembly.middle(f.from));
        WingHinges.Box box = WingHinges.Box.of(f.from, f.from.offset(whole(f.view.x(), by)).offset(whole(f.view.y(), by)));
        if (!f.started && hingeAt(f.from) != null && box.equals(WingHinges.Box.of(f.from, f.from))) {
            return; // a click on a flap that slipped, not a cut
        }
        f.started = true;
        if (!box.equals(f.box)) {
            f.box = box;
            judge(f);
        }
    }

    // How many whole blocks a way goes along one of a view's axes.
    private static BlockPos whole(Vector3D axis, Vector3D by) {
        Vector3D v = axis.scalarMultiply(Math.round(by.dotProduct(axis)));
        return BlockPos.containing(v.getX() + 0.5, v.getY() + 0.5, v.getZ() + 0.5);
    }

    // What a frame would make: a flap on both halves of the wing where the other can take it too, else here alone.
    private void judge(Frame f) {
        WingHinges.Hinge begun = hingeAt(f.from);
        WingHinges.Box there = f.alone ? null : mirrored(f.box);
        f.boxes = List.of(f.box);
        f.refusal = refusal(f.boxes, begun);
        if (f.refusal == null && there != null && refusal(List.of(f.box, there), begun) == null) {
            f.boxes = List.of(f.box, there);
        }
    }

    private @Nullable String refusal(List<WingHinges.Box> boxes, WingHinges.@Nullable Hinge begun) {
        WingHinges.Hinge twin = begun == null ? null : twin(begun);
        if (submitted == null) {
            return "there is no wing here";
        }
        if (hinges.stream().anyMatch(h -> h != begun && (h != twin || boxes.size() == 1) && boxes.stream().anyMatch(b -> b.meets(h.box())))) {
            return "another flap has a panel there";
        }
        return WingHinges.plan(submitted.panels(), wake(submitted, submittedTurns), boxes, WingHinges.Angles.USUAL).refusal();
    }

    // The mouse let go: a frame makes a flap, which goes on with what the one it began on had; a click picks one, or another surface.
    private void leaveFrame(Frame f) {
        WingHinges.Hinge begun = hingeAt(f.from);
        if (!f.started) {
            if (f.from == null) {
                pickSurface(f.view, f.mx, f.my);
            } else {
                pick(begun == null || begun.box().equals(picked) ? null : begun.box());
            }
            return;
        }
        judge(f); // the panels may have changed under it
        if (f.refusal != null) {
            outcome = new WingDiagramNetwork.Outcome(diagram.getId(), false, f.refusal);
            outcomeTick = ticks;
            return;
        }
        pick(f.box);
        sendFlaps(f.boxes, begun == null ? WingHinges.Angles.USUAL : settings(begun), null);
    }

    // With the flap's like on the other half, unless Ctrl is held.
    private List<WingHinges.Box> withTwin(WingHinges.Hinge h) {
        WingHinges.Hinge twin = hasControlDown() ? null : twin(h);
        return twin == null ? List.of(h.box()) : List.of(h.box(), twin.box());
    }

    // The flap's angles with the one set moved to the next whole step of {@code step} tenths of a degree, as far as they go.
    private WingHinges.Angles stepped(WingHinges.Hinge h, int way, int step) {
        WingHinges.Angles a = settings(h);
        int was = switch (setting) {
            case DOWN -> a.down();
            case UP -> a.up();
            case NEUTRAL -> a.neutral();
        };
        int to = way * (Math.floorDiv(way * was, step) + 1) * step, most = AeroPanelHinge.MOST;
        return switch (setting) {
            case DOWN -> new WingHinges.Angles(a.neutral(), Math.clamp(to, a.neutral(), most), a.up());
            case UP -> new WingHinges.Angles(a.neutral(), a.down(), Math.clamp(to, -a.neutral(), most));
            case NEUTRAL -> new WingHinges.Angles(Math.clamp(to, -a.up(), a.down()), a.down(), a.up());
        };
    }

    private void turnStop(int way) {
        WingHinges.Hinge h = pickedHinge();
        if (h != null && mayEdit() && ticks - undoneTick >= ADOPT_TICKS) {
            WingHinges.Angles to = stepped(h, way, hasShiftDown() ? 1 : 10);
            if (!to.equals(settings(h))) {
                List<WingHinges.Box> boxes = withTwin(h);
                sendFlaps(boxes, to, List.of(boxes, setting));
            }
        }
    }

    private void removeFlap() {
        WingHinges.Hinge h = pickedHinge();
        if (h != null && mayEdit()) {
            sendFlaps(withTwin(h), null, null);
            pick(null);
        }
    }

    // {@code step}: what this goes on changing, so all of it is undone at once; null: a change of its own.
    private void sendFlaps(List<WingHinges.Box> boxes, WingHinges.@Nullable Angles angles, @Nullable Object step) {
        if (step == null || !step.equals(stroke)) {
            strokeNumber = AeroPanelShapingMode.nextStroke();
        }
        stroke = step;
        sent = angles == null ? null : new Sent(boxes, angles, ticks);
        PacketDistributor.sendToServer(new WingDiagramNetwork.Hinges(diagram.getId(), submittedTurns, Optional.ofNullable(shownSurface), boxes, Optional.ofNullable(angles), strokeNumber));
    }

    private void drawFlaps(VertexConsumer out, Matrix4f pose, View v) {
        Vector3D depth = v.x().crossProduct(v.y());
        WingHinges.Hinge now = pickedHinge(), twin = now == null ? null : twin(now);
        for (WingHinges.Hinge h : hinges) {
            if (Math.abs(WingAssembly.vector(h.facing()).dotProduct(depth)) < 0.5) {
                continue; // seen edge on
            }
            boolean here = h.box().cells().stream().anyMatch(shownPanels::contains);
            float[] s = square(v, h.box());
            if (h == now || h == twin) {
                quad(out, pose, s, h == now ? SELECT_FILL : SELECT_FILL >>> 25 << 24 | SELECT_FILL & 0xFFFFFF);
            }
            int colour = h.fault() != null ? RED : here ? DESIGN_LINE : GREY;
            frame(out, pose, inset(s, 1), colour, h == now);
            if (h.point() != null) {
                Vector3D half = h.axis().scalarMultiply(0.5 * h.box().size(WingAssembly.right(h.flow()).getAxis() == h.facing().getAxis() ? Direction.Axis.Y : WingAssembly.right(h.flow()).getAxis()));
                float[] a = v.screen(h.point().subtract(half)), b = v.screen(h.point().add(half));
                line(out, pose, a[0], a[1], b[0], b[1], 2, h.fault() != null ? RED : here ? INK : GREY);
            }
        }
        Frame f = frame;
        List<WingHinges.Box> coming = f != null && f.started ? f.boxes : sent == null || ticks - sent.tick() >= ADOPT_TICKS ? List.of()
                : sent.boxes().stream().filter(b -> hingeWith(hinges, b) == null).toList();
        boolean bad = f != null && f.started && f.refusal != null;
        for (WingHinges.Box b : coming) {
            float[] s = square(v, b);
            quad(out, pose, s, bad ? OUT_FILL : SELECT_FILL);
            for (int k = 0; k < 4; k++) {
                int m = (k + 1) % 4;
                dashed(out, pose, s[2 * k], s[2 * k + 1], s[2 * m], s[2 * m + 1], bad ? OUT_EDGE : PLACE);
            }
        }
    }

    private static void frame(VertexConsumer out, Matrix4f pose, float[] s, int colour, boolean thick) {
        for (int k = 0; k < 4; k++) {
            int m = (k + 1) % 4;
            line(out, pose, s[2 * k], s[2 * k + 1], s[2 * m], s[2 * m + 1], thick ? 2 : 1, colour);
        }
    }

    // A box as the view sees it, as four screen corners.
    private static float[] square(View v, WingHinges.Box b) {
        float[] p = cell(v, b.from()), q = cell(v, b.to());
        float x1 = Math.min(p[0], q[0]), x2 = Math.max(p[4], q[4]), y1 = Math.max(p[1], q[1]), y2 = Math.min(p[5], q[5]);
        return new float[] {x1, y1, x2, y1, x2, y2, x1, y2};
    }

    private static String degrees(int tenths) {
        return tenths % 10 == 0 ? Integer.toString(tenths / 10) : fmt("%.1f", tenths / 10.0);
    }

    private static String perDegree(double v, String unit) {
        return Double.isNaN(v) ? dash() : fmt("%+.1f", v) + unit;
    }

    private String held(WingHinges.Hinge h) {
        return h.held() == 0 ? "" : angle("flap.angle.held.", (int) Math.round(Math.toDegrees(h.rest()) * 10));
    }

    private String angle(String key, int tenths) {
        return words(key + (tenths == 0 ? "level" : tenths > 0 ? "down" : "up"), degrees(Math.abs(tenths))).getString();
    }

    private void flapNotes(@Nullable Built built) {
        if (frame != null && frame.started) {
            WingHinges.Box b = frame.box;
            String size = b == null ? "" : sizeOf(b, upright != null && upright);
            notes.add(new Row(frame.refusal != null ? Character.toUpperCase(frame.refusal.charAt(0)) + frame.refusal.substring(1) + "."
                    : Component.translatable(KEY + (frame.boxes.size() == 2 ? "flap.pair" : "flap.one"), size).getString(), "", frame.refusal != null ? RED : INK, null, false));
            return;
        }
        WingHinges.Hinge h = pickedHinge();
        if (h == null) {
            notes.add(new Row(Component.translatable(KEY + (hinges.isEmpty() ? "flap.none" : "flap.hint")).getString(), "", INK_SOFT,
                    Component.translatable(KEY + "flap.hint.tip"), false));
            return;
        }
        WingHinges.Hinge twin = twin(h);
        WingHinges.Angles a = settings(h);
        String size = Component.translatable(KEY + (twin != null ? "flap.pair" : "flap.one"), sizeOf(h.box(), h.facing().getAxis() != Direction.Axis.Y)).getString();
        String neutral = angle("flap.angle.", a.neutral()), held = held(h);
        if (twin != null && !held.equals(held(twin))) { // ailerons that one servo holds, one up and one down, or only one of them on a wire
            held = Component.translatable(KEY + "flap.this_one", held.isEmpty() ? Component.translatable(KEY + "flap.angle.held.not") : held).getString();
        }
        notes.add(new Row(words("flap.readout", size, degrees(a.down()), degrees(a.up()), held.isEmpty() ? neutral : neutral + ", " + held).getString(), "", INK, words("flap.readout.tip"), false));
        if (h.fault() != null) {
            notes.add(new Row(Component.translatable(KEY + "flap.stays", h.fault()).getString(), "", RED, null, false));
            return;
        }
        WingHinges.Hinge other = twin != null && twin.fault() == null ? twin : null;
        boolean isRight = other != null && WingAssembly.vector(WingAssembly.right(h.flow())).dotProduct(h.point().subtract(other.point())) > 0; // the left one goes first
        WingAssembly.Effect e = flyer.effect(built, isRight ? other.box() : h.box(), other == null ? null : isRight ? h.box() : other.box());
        if (e != null) {
            boolean fin = h.facing().getAxis() != Direction.Axis.Y;
            String nose = Double.isInfinite(e.nose()) ? Component.translatable(KEY + "flap.stall").getString() : perDegree(e.nose(), "\u00b0"), roll = perDegree(e.roll(), "\u00b0/s");
            notes.add(new Row(Component.translatable(KEY + (fin ? "flap.effect.fin" : other != null ? "flap.effect.pair" : "flap.effect.one"), fin ? perDegree(e.slip(), "\u00b0") : nose, roll).getString(),
                    "", INK, Component.translatable(KEY + (fin ? "flap.effect.fin.tip" : other != null ? "flap.effect.pair.tip" : "flap.effect.one.tip"), fmt("%.0f", e.speed()), perDegree(e.slip(), "\u00b0")), false));
        }
        long without = Stream.of(h, twin == null ? h : twin).distinct().filter(f -> f.box().cells().stream()
                .noneMatch(c -> diagram.level().getBlockEntity(c.offset(origin())) instanceof AeroPanelBlockEntity p && p.hasBearing())).count();
        if (without > 0) {
            notes.add(new Row(Component.translatable(KEY + (twin != null && without == 1 ? "flap.no_bearing.one" : "flap.no_bearing")).getString(), "", INK_SOFT, Component.translatable(KEY + "flap.no_bearing.tip"), false));
        }
        if (submitted != null && !submitted.onCraft()) {
            notes.add(new Row(Component.translatable(KEY + "flap.ground").getString(), "", INK_SOFT, Component.translatable(KEY + "flap.ground.tip"), false));
        } else if (homeSince >= 0 && ticks - homeSince > 30) { // the server tries once a second
            boolean hung = WingHinges.isHungOn(diagram.level(), origin(), h);
            notes.add(new Row(Component.translatable(KEY + (hung ? "flap.hung" : "flap.heavy")).getString(), "", RED, Component.translatable(KEY + (hung ? "flap.hung.tip" : "flap.heavy.tip")), false));
        }
    }

    // Along the span and along the chord, in blocks.
    private String sizeOf(WingHinges.Box b, boolean fin) {
        Direction wake = submitted == null ? null : wake(submitted, submittedTurns);
        return wake == null ? "" : b.size(fin ? Direction.Axis.Y : WingAssembly.right(wake).getAxis()) + " \u00d7 " + b.size(wake.getAxis());
    }

    // Whether a block's cell lies under a view's point, whatever its depth.
    private static boolean isUnder(BlockPos rel, Vector3D q, Vector3D depth) {
        Vector3D d = q.subtract(WingAssembly.middle(rel));
        return d.subtract(d.dotProduct(depth), depth).getNormInf() <= 0.5;
    }

    // Design values snap to 1/8 block, or with the snap key to whole blocks of the lattice (the anchor's x = 0 is a
    // block face, so whole x values are faces too).
    private static double snap(double v, boolean whole) {
        return whole ? Math.round(v) : Math.round(v * 8) / 8.0;
    }

    private List<Near> handlesNear(View v, double mx, double my) {
        List<Near> out = new ArrayList<>();
        List<WingDesign.Station> st = design.stations();
        for (int k = 0; k < st.size(); k++) {
            for (int half : halves(v.anchor(), k)) {
                for (boolean leading : new boolean[] {true, false}) {
                    WingDesign.Station s = st.get(k);
                    float[] p = v.design(half, s.y(), leading ? s.le() : s.te());
                    double dist = Math.hypot(p[0] - mx, p[1] - my);
                    if (dist <= PICK) {
                        out.add(new Near(new Handle(k, leading, half), p[0], p[1], dist));
                    }
                }
            }
        }
        out.sort(Comparator.comparingDouble(Near::distance));
        return out;
    }

    // Handles on one spot (a pointed tip, two close stations) are told apart by the way the drag starts: along the
    // chord forward takes a leading edge, back a trailing one; along the span, outward takes the outer station.
    private static Handle pick(Drag d, double[] now) {
        Near best = d.candidates.getFirst();
        double chord = now[1] - d.start[1], outward = Math.abs(now[0]) - Math.abs(d.start[0]);
        boolean along = Math.abs(chord) >= Math.abs(outward);
        Near pick = best;
        double score = Double.NEGATIVE_INFINITY;
        for (Near n : d.candidates) {
            if (Math.hypot(n.x() - best.x(), n.y() - best.y()) > 2) {
                continue;
            }
            double s = along ? (n.handle().leading() == chord < 0 ? 1 : 0) : (outward >= 0 ? n.handle().station() : -n.handle().station());
            if (s > score) {
                score = s;
                pick = n;
            }
        }
        return pick.handle();
    }

    private int segmentAt(View v, double mx, double my) {
        double[] c = v.designAt(mx, my);
        int side = v.anchor().side();
        double y = side == 0 ? Math.abs(c[0]) : side * c[0], x = c[1], tol = 2 / v.scale();
        List<WingDesign.Station> st = design.stations();
        for (int k = 0; k + 1 < st.size(); k++) {
            if (y >= st.get(k).y() - tol && y <= st.get(k + 1).y() + tol) {
                double[] e = design.at(Math.clamp(y, st.get(k).y(), st.get(k + 1).y()));
                if (x >= e[0] - tol && x <= e[1] + tol) {
                    return k;
                }
            }
        }
        return -1;
    }

    // ---- the views' shapes (on the solver's thread) ---------------------------------------------------------------

    static Drawing draw(WingPanels.Snapshot snapshot, @Nullable WingAssembly.Geometry geometry, Direction wake, boolean fromSide) {
        Vector3D back = WingAssembly.vector(wake), right = WingAssembly.vector(WingAssembly.right(wake));
        Vector3D x = fromSide ? back : right, y = fromSide ? WingAssembly.UP : back.negate();
        Direction.Axis depth = fromSide ? WingAssembly.right(wake).getAxis() : Direction.Axis.Y;
        List<float[]> fills = new ArrayList<>(), lines = new ArrayList<>();
        List<Integer> fillColours = new ArrayList<>(), lineColours = new ArrayList<>();
        float[] box = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        List<WingPanels.Panel> panels = snapshot.panels();
        int n = AeroPanelShape.GRID;
        // the surface shown last, over a twin fin in front of it
        int[] order = java.util.stream.IntStream.range(0, panels.size()).boxed()
                .sorted(Comparator.comparing(k -> geometry != null && geometry.shown()[k])).mapToInt(k -> k).toArray();
        for (int k : order) {
            WingPanels.Panel panel = panels.get(k);
            int wing = geometry == null ? -1 : geometry.wing()[k];
            boolean reference = geometry != null && geometry.shown()[k];
            boolean flat = panel.axes().facing().getAxis() == depth;
            AeroPanelShape shape = panel.data().shape();
            float[][] px = new float[n][n], py = new float[n][n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    Vec3 p = AeroPanelFrame.position(panel.axes(), shape.u(i, j) * AeroPanelShape.CELLS,
                            shape.v(i, j) * AeroPanelShape.CELLS, 0.5 * (shape.upper(i, j) + shape.lower(i, j)));
                    Vector3D q = new Vector3D(panel.rel().getX() + p.x, panel.rel().getY() + p.y, panel.rel().getZ() + p.z);
                    px[i][j] = (float) q.dotProduct(x);
                    py[i][j] = (float) q.dotProduct(y);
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
                int fill = bridge.shown() ? BRIDGE_FILL : GREY_BRIDGE_FILL;
                Vector3D[][] hi = bridge.patch().upper(), lo = bridge.patch().lower();
                for (int a = 0; a + 1 < hi.length; a++) {
                    for (int b = 0; b + 1 < hi[0].length; b++) {
                        float[] q = new float[8];
                        int[][] corners = {{a, b}, {a + 1, b}, {a + 1, b + 1}, {a, b + 1}};
                        for (int k = 0; k < 4; k++) {
                            Vector3D m = hi[corners[k][0]][corners[k][1]].add(lo[corners[k][0]][corners[k][1]]).scalarMultiply(0.5);
                            q[2 * k] = (float) m.dotProduct(x);
                            q[2 * k + 1] = (float) m.dotProduct(y);
                        }
                        fills.add(q);
                        fillColours.add(fill);
                    }
                }
            }
        }
        // where the stall starts
        if (geometry != null && geometry.ok() && geometry.surfaceFigures() != null && geometry.surfaceFigures().stallStrip() >= 0) {
            Strip s = geometry.system().strip(geometry.surfaceFigures().stallStrip());
            Vector3D half = s.spanDir().scalarMultiply(0.5 * s.width());
            Vector3D[] c = {s.leadingEdge().subtract(half), s.leadingEdge().add(half), s.trailingEdge().add(half),
                    s.trailingEdge().subtract(half)};
            float[] quad = new float[8];
            for (int k = 0; k < 4; k++) {
                quad[2 * k] = (float) c[k].dotProduct(x);
                quad[2 * k + 1] = (float) c[k].dotProduct(y);
            }
            fills.add(quad);
            fillColours.add(RED_FILL);
        }
        if (box[0] > box[1]) {
            box = new float[] {-1, 1, -1, 1};
        }
        return new Drawing(fills, fillColours, lines, lineColours, x, y, box[0], box[1], box[2], box[3]);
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
        Built built = result == null ? null : result.value();
        figures(built, result, flyer.flight);
        Preview p = shownPreview();
        if (designing() && p != null && p.after() != null) {
            // the design's figures, values that differ from the wing's now in blue, the wing's now in the tooltip
            List<Row> now = new ArrayList<>(rows);
            rows.clear();
            notes.clear();
            figures(p.after(), previewSolver.latest(), previewFlyer.flight);
            for (int k = 0; k < rows.size(); k++) {
                Row row = rows.get(k);
                Row was = now.stream().filter(r -> r.label().equals(row.label()) && !r.heading()).findFirst().orElse(null);
                if (!row.heading() && !row.value().isEmpty() && was != null && !was.value().equals(row.value())) {
                    Component nowText = Component.translatable(KEY + "now", was.value());
                    Component tip = row.tooltip() == null ? nowText : row.tooltip().copy().append("\n").append(nowText);
                    rows.set(k, new Row(row.label(), row.value(), BLUE, tip, false));
                }
            }
        }
        if (tab == Tab.PLANFORM) {
            planformNotes(p);
        } else if (tab == Tab.SPAN) {
            spanNotes(p);
        } else if (tab == Tab.FLAPS) {
            flapNotes(built);
        } else if (tab != Tab.WING) {
            chordNotes(p);
        } else {
            flightNotes(built, flyer.flight);
        }
        if (tab == Tab.WING && built != null && built.geometry() != null && built.geometry().ok()
                && java.util.Arrays.stream(built.geometry().wing()).filter(w -> w >= 0).distinct().count() > 1) {
            notes.add(new Row(Component.translatable(KEY + "pick_surface").getString(), "", INK_SOFT, null, false));
        }
        if (outcome != null && ticks - outcomeTick < OUTCOME_TICKS) {
            String m = outcome.message();
            m = m.isEmpty() ? m : Character.toUpperCase(m.charAt(0)) + m.substring(1) + ".";
            notes.add(new Row(m, "", outcome.done() ? GREEN : RED, null, false));
        }
        Component tooltip = drawRows(g, mouseX, mouseY);
        Component noteTip = drawNotes(g, mouseX, mouseY);
        tooltip = noteTip != null ? noteTip : viewTip != null ? viewTip : tooltip;
        if (tooltip != null) {
            g.renderTooltip(font, font.split(tooltip, 180), mouseX, mouseY);
        }
    }

    // The glide the craft settles into by itself, and how it flies now, through the air: from its places, as Sable's own velocity reads a
    // little too much sink. Flying straight in a steady wind and hands off the two agree.
    private void flightNotes(@Nullable Built built, @Nullable WingAssembly.Flight fl) {
        if (built == null || fl == null || fl.damped() == null || !onThisCraft(built)) {
            return;
        }
        Glide.Point p = fl.handsOff();
        Component tip = Component.translatable(KEY + "hands_off.tip");
        notes.add(new Row((p == null ? Component.translatable(KEY + "hands_off.none")
                : Component.translatable(KEY + "hands_off", fmt("%.1f", p.speed()), fmt("%.1f", p.sinkRate()))).getString(), "", INK, tip, false));
        if (Double.isFinite(flyer.ballast)) {
            notes.add(new Row(Component.translatable(KEY + "ballast", fmt("%.1f", Math.ceil(flyer.ballast * 10) / 10)).getString(), "", INK, Component.translatable(KEY + "ballast.tip"), false));
        }
        Vector3d flown = track.size() < 21 ? new Vector3d() : new Vector3d(track.getLast()).sub(track.getFirst());
        boolean parked = flown.length() < 0.1;
        flown.sub(WingForces.wind(diagram.level(), new Vector3d(diagram.getX(), diagram.getY(), diagram.getZ())));
        if (!parked && flown.length() > 1) {
            notes.add(new Row(Component.translatable(KEY + "flying", fmt("%.1f", flown.length()), fmt("%.1f", -flown.y)).getString(), "", INK, tip, false));
        }
    }

    // Why there is no design to show (the surface gone, a wing too large for one); false if there is one.
    private boolean noDesignNotes() {
        if (design != null) {
            return false;
        }
        WingSolver.Result<Built> b = solver.latest();
        WingAssembly.Geometry g = b == null || b.value() == null ? null : b.value().geometry();
        if (g != null && g.ok() && g.surface() < 0) {
            notes.add(new Row(Component.translatable(KEY + "status." + goneKey(b.value())).getString(), "", RED, null, false));
        } else if (g != null && g.reference() >= 0) {
            notes.add(new Row(Component.translatable(KEY + "status.too_wide", (int) WingDesign.LIMIT).getString(), "", RED, null, false));
        }
        return true;
    }

    // Why the surface picked isn't shown: its panel is still there, but faces along the flight, or it is gone.
    private static String goneKey(Built built) {
        return built.snapshot().panels().stream().anyMatch(p -> p.rel().equals(built.surface())) ? "surface_across" : "surface_gone";
    }

    // What the sampler says about laying the design: refused, or the panels held, outside, to fill.
    private void markNotes(@Nullable Preview p) {
        WingDesignSampler.Result r = p == null ? null : p.result();
        if (r != null && r.refusal() != null) {
            notes.add(new Row(Component.translatable(KEY + "apply.refused", r.refusal()).getString(), "", RED, null, false));
        } else if (r != null) {
            List<String> parts = new ArrayList<>();
            int held = r.count(WingDesignSampler.Mark.HELD) + r.count(WingDesignSampler.Mark.PINNED);
            if (held > 0) {
                parts.add(Component.translatable(KEY + "marks.held", held).getString());
            }
            if (r.count(WingDesignSampler.Mark.OUTSIDE) > 0) {
                parts.add(Component.translatable(KEY + "marks.outside", r.count(WingDesignSampler.Mark.OUTSIDE)).getString());
            }
            if (!r.placeHere().isEmpty()) {
                parts.add(Component.translatable(KEY + "marks.place", r.placeHere().size()).getString());
            }
            if (!parts.isEmpty()) {
                notes.add(new Row(String.join(", ", parts), "", INK_SOFT, Component.translatable(KEY + "marks.tip"), false));
            }
        }
    }

    // What laying a section leaves: the panels keeping their heights, whole or in part, and the hand-shaped ones.
    private void heightNotes(@Nullable Preview p) {
        WingDesignSampler.Result r = p == null ? null : p.result();
        List<String> parts = new ArrayList<>();
        if (r != null && r.refusal() == null && r.heightsKept() > 0) {
            parts.add(Component.translatable(KEY + "marks.heights_kept", r.heightsKept()).getString());
        }
        if (r != null && r.refusal() == null && r.pointsKept() > 0) {
            parts.add(Component.translatable(KEY + "marks.points_kept", r.pointsKept()).getString());
        }
        if (p != null && p.handHeights() > 0) {
            parts.add(Component.translatable(KEY + "marks.hand", p.handHeights()).getString());
        }
        if (!parts.isEmpty()) {
            notes.add(new Row(String.join(", ", parts), "", INK_SOFT, Component.translatable(KEY + "marks.section_tip"), false));
        }
    }

    // A station by its number and place, and whose section it has.
    private Component stationName(int k) {
        WingDesign.Station s = design.stations().get(k);
        return k == 0 ? Component.translatable(KEY + "station.root") : Component.translatable(KEY + (s.section() == null ? "station.blended" : "station.own"),
                k, design.stations().size() - 1, fmt("%.2f", s.y()));
    }

    private static String sectionName(Airfoil a) {
        Airfoil.Entry e = Airfoil.entryOf(a);
        return (e == null ? Component.translatable(KEY + "chord.custom") : libraryName(e)).getString();
    }

    private void spanNotes(@Nullable Preview p) {
        if (noDesignNotes()) {
            return;
        }
        markNotes(p);
        heightNotes(p);
        if (design.section() == null) {
            notes.add(new Row(words("span.none").getString(), "", INK_SOFT, null, false));
            return;
        }
        WingDesignSampler.Levels levels = levels();
        if (design.smooth() && levels != null && Double.isNaN(levels.fit()) && design.stations().stream().allMatch(s -> s.dihedral() == 0)) {
            notes.add(new Row(words("span.no_fit").getString(), "", INK_SOFT, null, false));
        }
        WingDesign.Station s = design.stations().get(spanStation);
        String angle = fmt("%+.1f", design.angleAt(s.y())), name = sectionName(design.sectionAt(s.y()));
        // the values first: where notes are cut the station's name goes
        notes.add(new Row((spanStation == 0 ? words("span.readout.root", angle, name)
                : words("span.readout", fmt("%+.1f", design.dihedralAt(spanStation)), angle, name, stationName(spanStation))).getString(), "", INK,
                words("span.readout.tip", AeroPanelKeys.SNAP.getTranslatedKeyMessage()), false));
    }

    private void chordNotes(@Nullable Preview p) {
        if (noDesignNotes()) {
            return;
        }
        markNotes(p);
        heightNotes(p);
        if (editStation() > 0) {
            notes.add(new Row(stationName(editStation()).getString(), "", INK, Component.translatable(KEY + "station.tip"), false));
        }
        Airfoil a = design.section() == null ? null : shownSection();
        if (tab == Tab.NACA) {
            notes.add(new Row(Component.translatable(KEY + "naca.hint").getString(), "", INK_SOFT, null, false));
        } else if (a == null) {
            notes.add(new Row(Component.translatable(KEY + "chord.none").getString(), "", INK_SOFT, null, false));
        } else {
            double[] t = a.largestThickness(), c = a.largestCamber();
            notes.add(new Row(words("chord.readout", sectionName(a), fmt("%.1f", 100 * t[0]), fmt("%.1f", 100 * c[0]),
                    fmt("%+.1f", shownIncidence())).getString(), "", INK,
                    words("chord.readout.tip", fmt("%.0f", 100 * t[1]), fmt("%.0f", 100 * c[1]),
                            a.nose() == 0 ? Component.translatable(KEY + "chord.sharp").getString() : fmt("%.2f %%", 100 * a.nose()),
                            a.tail() == 0 ? Component.translatable(KEY + "chord.closed").getString() : fmt("%.2f %%", 100 * a.tail()),
                            AeroPanelKeys.SNAP.getTranslatedKeyMessage()), false));
        }
    }

    private void planformNotes(@Nullable Preview p) {
        if (noDesignNotes()) {
            return;
        }
        markNotes(p);
        List<WingDesign.Station> st = design.stations();
        int k = Math.clamp(selected, 0, st.size() - 2);
        WingDesign.Station a = st.get(k), b = st.get(k + 1);
        double length = b.y() - a.y(), sweep = Math.toDegrees(Math.atan2(b.le() - a.le(), length));
        notes.add(new Row(Component.translatable(KEY + "readout", k + 1, st.size() - 1, fmt("%.2f", length),
                fmt("%.2f", b.chord()), fmt("%.0f", sweep)).getString(), "", INK,
                Component.translatable(KEY + "readout.tip", AeroPanelKeys.SNAP.getTranslatedKeyMessage()), false));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(x0 - 1, y0 - 1, x0 + WIDTH + 1, y0 + HEIGHT + 1, EDGE);
        g.fill(x0, y0, x0 + WIDTH, y0 + HEIGHT, PAPER);
        int tx = x0 + VIEW_X;
        for (Tab t : Tab.values()) {
            drawTab(g, t, tx, TAB_W[t.ordinal()], "tab." + t.name().toLowerCase(Locale.ROOT));
            tx += TAB_W[t.ordinal()] + 2;
        }
        String where = font.plainSubstrByWidth(craftName().getString(), Math.round((x0 + WIDTH - 6 - tx - 2) / TEXT));
        small(g, Component.literal(where), x0 + WIDTH - 6 - Math.round(font.width(where) * TEXT), y0 + 10, INK_SOFT);

        int vx = x0 + VIEW_X, vy = y0 + VIEW_Y;
        g.fill(vx - 1, vy - 1, vx + VIEW_W + 1, vy + VIEW_H + 1, EDGE);
        g.fill(vx, vy, vx + VIEW_W, vy + VIEW_H, PAPER_LIGHT);
        WingSolver.Result<Built> result = solver.latest();
        Built built = result == null ? null : result.value();
        viewTip = null;
        hovered = null;
        hoverKeep = false;
        if (tab == Tab.SPAN || tab == Tab.CHORD || tab == Tab.NACA) {
            g.enableScissor(vx, vy, vx + VIEW_W, vy + (tab == Tab.CHORD ? CHORD_FOOT : VIEW_H));
            if (tab == Tab.CHORD) {
                drawChord(g, mouseX, mouseY);
            } else if (tab == Tab.SPAN) {
                drawSpan(g, mouseX, mouseY);
            } else {
                drawLibrary(g, mouseX, mouseY);
            }
            Preview shown = shownPreview();
            if (solver.busy() || previewSolver.busy() || design != null && shown != null && !shown.design().equals(design)) {
                drawBusy(g, vx, vy);
            }
            g.disableScissor();
        } else if (built != null) {
            g.enableScissor(vx, vy, vx + VIEW_W, vy + VIEW_H);
            drawView(g, built, vx, vy, mouseX, mouseY);
            g.disableScissor();
        }
    }

    // The wing from behind: its panels' cells, the lifting line as Apply would lay it (as it is now, faint) and the
    // design's; below it the section's angle along the span; and below that how much each strip lifts where the wing
    // stalls, against the most its section can.
    private void drawSpan(GuiGraphics g, int mouseX, int mouseY) {
        int vx = x0 + VIEW_X, vy = y0 + VIEW_Y;
        Preview p = shownPreview();
        WingAssembly.Geometry after = p == null || p.after() == null ? null : p.after().geometry();
        if (spanDrag == null) {
            spanAxis = design == null || p == null || p.result() == null || after == null ? null : spanAxis(p);
        }
        SpanAxis a = spanAxis;
        if (a != null && design != null && p != null && after != null) {
            Matrix4f pose = g.pose().last().pose();
            VertexConsumer out = g.bufferSource().getBuffer(RenderType.gui());
            boolean none = design.section() == null;
            int ink = none ? DIM : DESIGN_LINE;
            // the selected station through every band
            for (int half : a.anchor().sides()) {
                float x = spanX(a, half * design.stations().get(spanStation).y());
                rect(out, pose, x - 0.5F, vy + FRONT_Y - FRONT_HALF, x + 0.5F, vy + LIFT_Y, SELECT_FILL);
            }
            drawCells(out, pose, a, p);
            WingSolver.Result<Built> now = solver.latest();
            WingFigures was = now == null || now.value() == null || now.value().geometry() == null ? null : now.value().geometry().surfaceFigures();
            WingFigures laid = after.surfaceFigures();
            drawLiftingLine(out, pose, a, was, DIM);
            drawLiftingLine(out, pose, a, laid, BLUE);
            // the design's line, bending at the stations, parted at the steps it keeps
            java.util.TreeSet<Double> bends = new java.util.TreeSet<>();
            design.stations().forEach(s -> bends.add(s.y()));
            for (int column : a.levels().steps().keySet()) {
                for (int side = 0; side <= 1; side++) {
                    double y = Math.abs(column + side - a.anchor().centre());
                    if (y < design.halfSpan()) {
                        bends.add(y);
                    }
                }
            }
            for (int half : a.anchor().sides()) {
                double from = 0;
                for (double to : bends.tailSet(0.0, false)) {
                    double step = a.line(design, half, 0.5 * (from + to)) - design.rise(0.5 * (from + to));
                    line(out, pose, spanX(a, half * from), frontY(a, design.rise(from) + step), spanX(a, half * to), frontY(a, design.rise(to) + step), 1, ink);
                    from = to;
                }
                List<WingDesign.Station> st = design.stations();
                for (int k = 0; k + 1 < st.size(); k++) {
                    line(out, pose, spanX(a, half * st.get(k).y()), angleY(a, design.angleAt(st.get(k).y())), spanX(a, half * st.get(k + 1).y()),
                            angleY(a, design.angleAt(st.get(k + 1).y())), 1, ink);
                }
            }
            dashed(out, pose, vx + 4, angleY(a, 0), vx + VIEW_W - 4, angleY(a, 0), DIM);
            drawLift(out, pose, a, was, laid, mouseX, mouseY);
            SpanHandle hot = spanDrag != null || !editable() ? null : spanHandleAt(a, mouseX, mouseY);
            for (SpanHandle h : spanHandles(a)) {
                boolean isHot = spanDrag != null ? spanDrag.handle.angle() == h.angle() && spanDrag.handle.station() == h.station()
                        : hot != null && hot.angle() == h.angle() && hot.station() == h.station();
                float r = isHot ? 2.5F : 1.5F;
                rect(out, pose, h.x() - r, h.y() - r, h.x() + r, h.y() + r, isHot ? RED : ink);
                if (!isHot && h.station() > 0 && design.stations().get(h.station()).section() == null) {
                    rect(out, pose, h.x() - 0.5F, h.y() - 0.5F, h.x() + 0.5F, h.y() + 0.5F, PAPER_LIGHT); // a blended section
                }
            }
            if (hot != null) {
                double y = design.stations().get(hot.station()).y();
                viewTip = words(hot.station() == 0 ? "span.handle.root" : hot.angle() ? "span.handle.angle" : "span.handle.height",
                        fmt("%+.1f", hot.angle() ? design.angleAt(y) : design.dihedralAt(hot.station())), AeroPanelKeys.SNAP.getTranslatedKeyMessage());
            }
            g.flush();
        }
        small(g, words("span.front"), vx + 4, vy + 3, INK_SOFT);
        small(g, words("span.angle"), vx + 4, vy + ANGLE_Y - ANGLE_HALF - 5, INK_SOFT);
        small(g, words("span.lift"), vx + 4, vy + LIFT_Y - LIFT_H - 7, INK_SOFT);
    }

    // The shown surface's panels seen from behind, each cell once: amber where one is held short, red where one is outside.
    private void drawCells(VertexConsumer out, Matrix4f pose, SpanAxis a, Preview p) {
        java.util.Map<Long, WingDesignSampler.Mark> cells = new java.util.TreeMap<>();
        List<WingPanels.Panel> panels = p.snapshot().panels();
        for (int i = 0; i < panels.size(); i++) {
            if (p.layout() != null && p.layout().wing()[i] == p.layout().reference()) {
                Vector3D middle = WingAssembly.middle(panels.get(i).rel());
                WingDesignSampler.Mark mark = p.result().marks()[i] == null ? WingDesignSampler.Mark.INSIDE : p.result().marks()[i];
                long key = (Math.round(a.height(middle)) << 32) + Math.round(2 * a.across(middle));
                cells.merge(key, mark, (x, y) -> x.compareTo(y) > 0 ? x : y);
            }
        }
        cells.forEach((key, mark) -> {
            int twice = (int) (long) key;
            double height = (key - twice >> 32);
            float x1 = spanX(a, 0.5 * twice - 0.5), x2 = spanX(a, 0.5 * twice + 0.5), y1 = frontY(a, height + 0.5), y2 = frontY(a, height - 0.5);
            boolean outside = mark == WingDesignSampler.Mark.OUTSIDE, held = mark == WingDesignSampler.Mark.HELD || mark == WingDesignSampler.Mark.PINNED;
            rect(out, pose, Math.min(x1, x2), y1, Math.max(x1, x2), y2, outside ? OUT_FILL : held ? HELD_FILL : GRID);
            for (float y : new float[] {y1, y2}) {
                line(out, pose, x1, y, x2, y, 0.5F, DIM);
            }
            for (float x : new float[] {x1, x2}) {
                line(out, pose, x, y1, x, y2, 0.5F, DIM);
            }
        });
    }

    private void drawLiftingLine(VertexConsumer out, Matrix4f pose, SpanAxis a, @Nullable WingFigures f, int colour) {
        for (int i = 0; f != null && i < f.system().size(); i++) {
            if (f.isReference(i)) {
                Vector3D from = f.system().strip(i).boundStart(), to = f.system().strip(i).boundEnd();
                line(out, pose, spanX(a, a.across(from)), frontY(a, a.height(from)), spanX(a, a.across(to)), frontY(a, a.height(to)), 1.5F, colour);
            }
        }
    }

    // Each strip's lift coefficient where the wing stalls (as it is now, faint) and, above it, its section's limit: the
    // stall starts where they meet.
    private void drawLift(VertexConsumer out, Matrix4f pose, SpanAxis a, @Nullable WingFigures was, @Nullable WingFigures laid, int mouseX, int mouseY) {
        float zero = y0 + VIEW_Y + LIFT_Y;
        line(out, pose, x0 + VIEW_X + 4, zero, x0 + VIEW_X + VIEW_W - 4, zero, 0.5F, DIM);
        double most = 1;
        for (WingFigures f : new WingFigures[] {was, laid}) {
            for (int i = 0; f != null && i < f.system().size(); i++) {
                most = f.isReference(i) ? Math.max(most, f.stripLimit(i)) : most;
            }
        }
        double scale = LIFT_H / most;
        for (WingFigures f : new WingFigures[] {was, laid}) {
            for (int i = 0; f != null && Double.isFinite(f.stallAngle()) && i < f.system().size(); i++) {
                if (!f.isReference(i)) {
                    continue;
                }
                Strip s = f.system().strip(i);
                float x1 = spanX(a, a.across(s.boundStart())), x2 = spanX(a, a.across(s.boundEnd()));
                double lift = f.stripLoading(i, f.stallAngle()), limit = f.stripLimit(i);
                float y = zero - (float) (Math.max(0, lift) * scale), top = zero - (float) (limit * scale);
                line(out, pose, x1, y, x2, y, 1, f == was ? DIM : INK);
                if (f == laid) {
                    line(out, pose, x1, top, x2, top, 1, OUT_FILL);
                    if (i == f.stallStrip()) {
                        rect(out, pose, (x1 + x2) / 2 - 1.5F, y - 1.5F, (x1 + x2) / 2 + 1.5F, y + 1.5F, RED);
                    }
                    if (mouseX >= Math.min(x1, x2) && mouseX < Math.max(x1, x2) && mouseY > zero - LIFT_H - 4 && mouseY <= zero) {
                        viewTip = words("span.lift.tip", fmt("%.1f", Math.abs(a.across(s.quarterChord()))), fmt("%.2f", lift), fmt("%.2f", limit));
                    }
                }
            }
        }
    }

    // The section as the panels will hold it: its outline, camber line, chord, the craft's level line through the
    // quarter chord, the handles, and the grid points the panels give it.
    private void drawChord(GuiGraphics g, int mouseX, int mouseY) {
        Airfoil a = shownSection();
        boolean none = design == null || design.section() == null;
        double incidence = shownIncidence(), scale = chordScale(), tan = Math.tan(Math.toRadians(incidence));
        Matrix4f pose = g.pose().last().pose();
        VertexConsumer out = g.bufferSource().getBuffer(RenderType.gui());
        dashed(out, pose, chordX(0), chordY(0, scale), chordX(1), chordY(0, scale), DIM);
        double from = -0.04;
        dashed(out, pose, chordX(from), chordY((from - 0.25) * tan, scale), chordX(INCIDENCE_AT), chordY((INCIDENCE_AT - 0.25) * tan, scale), BLUE);
        int samples = 120;
        int ink = none ? DIM : INK;
        for (int i = 0; i < samples; i++) {
            double x1 = 0.5 * (1 - Math.cos(Math.PI * i / samples)), x2 = 0.5 * (1 - Math.cos(Math.PI * (i + 1) / samples));
            line(out, pose, chordX(x1), chordY(a.upper(x1), scale), chordX(x2), chordY(a.upper(x2), scale), 1, ink);
            line(out, pose, chordX(x1), chordY(a.lower(x1), scale), chordX(x2), chordY(a.lower(x2), scale), 1, ink);
            line(out, pose, chordX(x1), chordY(a.camber(x1), scale), chordX(x2), chordY(a.camber(x2), scale), 0.5F, none ? DIM : INK_SOFT);
        }
        line(out, pose, chordX(1), chordY(a.upper(1), scale), chordX(1), chordY(a.lower(1), scale), 1, ink);
        // the grid the panels give it: eight points a block of the mean chord
        int points = 8 * chordBlocks();
        for (int k = 0; k <= points; k++) {
            double x = k / (double) points;
            for (double eta : new double[] {a.upper(x), a.lower(x)}) {
                rect(out, pose, chordX(x) - 0.5F, chordY(eta, scale) - 0.5F, chordX(x) + 0.5F, chordY(eta, scale) + 0.5F, GREY);
            }
        }
        // the cage: the handles joined along each surface, and each station's pair through its camber point
        List<ChordHandle> handles = chordHandles(a, incidence, scale);
        for (int k = 0; k < Airfoil.STATIONS; k++) {
            ChordHandle c = handles.get(3 * k), u = handles.get(3 * k + 1), l = handles.get(3 * k + 2);
            line(out, pose, u.x(), u.y(), l.x(), l.y(), 0.5F, BLUE_FILL);
            if (k > 0) {
                ChordHandle pc = handles.get(3 * k - 3), pu = handles.get(3 * k - 2), pl = handles.get(3 * k - 1);
                line(out, pose, pu.x(), pu.y(), u.x(), u.y(), 0.5F, BLUE_FILL);
                line(out, pose, pl.x(), pl.y(), l.x(), l.y(), 0.5F, BLUE_FILL);
                line(out, pose, pc.x(), pc.y(), c.x(), c.y(), 0.5F, BLUE_FILL);
            }
        }
        ChordHandle n = handles.get(3 * Airfoil.STATIONS);
        line(out, pose, chordX(0), chordY(a.camber(0), scale), n.x(), n.y(), 0.5F, BLUE_FILL);
        boolean hoverable = editable() && chordDrag == null;
        ChordHandle hot = hoverable ? chordHandleAt(mouseX, mouseY, scale) : null;
        for (ChordHandle h : handles) {
            boolean isHot = chordDrag != null ? chordDrag.kind == h.kind() && chordDrag.station == h.station()
                    : hot != null && hot.kind() == h.kind() && hot.station() == h.station();
            int colour = isHot ? RED : none ? DIM : DESIGN_LINE;
            float r = isHot ? 2.5F : 1.5F;
            switch (h.kind()) {
                case NOSE, INCIDENCE -> quad(out, pose, new float[] {h.x(), h.y() - r - 0.5F, h.x() - r - 0.5F, h.y(), h.x(),
                        h.y() + r + 0.5F, h.x() + r + 0.5F, h.y()}, colour);
                case TAIL -> rect(out, pose, h.x() - 0.5F, h.y() - r - 1, h.x() + 1.5F, h.y() + r, colour);
                default -> {
                    rect(out, pose, h.x() - r, h.y() - r, h.x() + r, h.y() + r, colour);
                    if (!isHot && h.kind() == Kind.CAMBER) {
                        rect(out, pose, h.x() - 0.5F, h.y() - 0.5F, h.x() + 0.5F, h.y() + 0.5F, PAPER_LIGHT);
                    }
                }
            }
        }
        g.flush();
        if (scale > CHORD_LEN) {
            small(g, Component.translatable(KEY + "chord.stretched"), x0 + VIEW_X + 4, y0 + VIEW_Y + 4, INK_SOFT);
        }
        if (finWords) {
            small(g, Component.translatable(KEY + "chord.from_above"), x0 + VIEW_X + 4, y0 + VIEW_Y + CHORD_FOOT - 9, INK_SOFT);
        }
        if (hot != null) {
            viewTip = handleTip(a, hot);
        }
    }

    private Component handleTip(Airfoil a, ChordHandle h) {
        Component snapKey = AeroPanelKeys.SNAP.getTranslatedKeyMessage();
        return switch (h.kind()) {
            case UPPER, LOWER, CAMBER -> words("handle." + h.kind().name().toLowerCase(Locale.ROOT),
                    fmt("%.0f", 100 * Airfoil.station(h.station())), snapKey);
            case NOSE -> Component.translatable(KEY + "handle.nose", fmt("%.2f", 100 * a.nose()), snapKey);
            case TAIL -> Component.translatable(KEY + "handle.tail", fmt("%.2f", 100 * a.tail()), snapKey);
            case INCIDENCE -> words("handle.incidence", fmt("%+.1f", shownIncidence()), snapKey);
        };
    }

    // The NACA tab: a row that keeps the panels' heights, then the library with a true-scale thumbnail of each.
    private void drawLibrary(GuiGraphics g, int mouseX, int mouseY) {
        int station = editStation();
        Airfoil current = design == null ? null : station == 0 ? design.section() : design.stations().get(station).section();
        String keep = station == 0 ? "naca.keep" : "naca.blend";
        Matrix4f pose = g.pose().last().pose();
        VertexConsumer out = g.bufferSource().getBuffer(RenderType.gui());
        for (int n = -1; n < Airfoil.LIBRARY.size(); n++) {
            int[] r = libraryRow(n);
            Airfoil.Entry e = n < 0 ? null : Airfoil.LIBRARY.get(n);
            boolean over = mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + LIB_ROW;
            boolean chosen = e == null ? design != null && current == null : e.airfoil().equals(current);
            if (chosen || over) {
                rect(out, pose, r[0], r[1], r[0] + r[2], r[1] + LIB_ROW, chosen ? SELECT_FILL : PAPER_DARK);
            }
            if (over) {
                hovered = e;
                hoverKeep = e == null;
            }
            if (e != null) {
                Airfoil a = e.airfoil();
                int th = 15;
                float tx = r[0] + 2, ty = r[1] + 6;
                for (int i = 0; i < th; i++) {
                    double x1 = 0.5 * (1 - Math.cos(Math.PI * i / th)), x2 = 0.5 * (1 - Math.cos(Math.PI * (i + 1) / th));
                    line(out, pose, tx + 28 * (float) x1, ty - 28 * (float) a.upper(x1), tx + 28 * (float) x2, ty - 28 * (float) a.upper(x2), 0.75F, INK);
                    line(out, pose, tx + 28 * (float) x1, ty - 28 * (float) a.lower(x1), tx + 28 * (float) x2, ty - 28 * (float) a.lower(x2), 0.75F, INK);
                }
            }
        }
        g.flush();
        for (int n = -1; n < Airfoil.LIBRARY.size(); n++) {
            int[] r = libraryRow(n);
            Component name = n < 0 ? Component.translatable(KEY + keep) : libraryName(Airfoil.LIBRARY.get(n));
            small(g, name, r[0] + (n < 0 ? 3 : 32), r[1] + 2, INK);
        }
        if (hoverKeep) {
            viewTip = Component.translatable(KEY + keep + ".tip");
        } else if (hovered != null) {
            Airfoil a = hovered.airfoil();
            int points = 8 * chordBlocks() + 1;
            Section s = estimate(a, points);
            double[] t = a.largestThickness(), c = a.largestCamber();
            viewTip = Component.translatable(KEY + "naca.row.tip", libraryName(hovered), fmt("%.1f", 100 * t[0]), fmt("%.0f", 100 * t[1]),
                    fmt("%.1f", 100 * c[0]), fmt("%.0f", 100 * c[1]), fmt("%.2f", 100 * a.nose()), fmt("%.2f", 100 * a.tail()),
                    chordBlocks(), fmt("%.2f", s.maxLift()), fmt("%.1f", Math.toDegrees(s.zeroLiftAngle())), fmt("%.4f", s.minDrag()),
                    fmt("%.3f", s.zeroLiftMoment()), Component.translatable(KEY + "naca.source." + (hovered.id().startsWith("reflex") ? "reflex" : "naca")));
        }
    }

    // Text at three quarters size, its top left at (x, y) on the screen.
    private void small(GuiGraphics g, Component text, int x, int y, int colour) {
        g.pose().pushPose();
        g.pose().scale(TEXT, TEXT, 1);
        g.drawString(font, text, Math.round(x / TEXT), Math.round(y / TEXT), colour, false);
        g.pose().popPose();
    }

    // The open tab joins the view (it covers the view's top edge); the other sits lower, darker.
    private void drawTab(GuiGraphics g, Tab which, int x, int w, String key) {
        boolean open = tab == which;
        int top = y0 + (open ? 4 : 6), bottom = y0 + VIEW_Y - (open ? 0 : 1);
        g.fill(x, top, x + w, bottom, open ? PAPER_LIGHT : PAPER_DARK);
        g.fill(x, top, x + w, top + 1, EDGE);
        g.fill(x, top, x + 1, bottom, EDGE);
        g.fill(x + w - 1, top, x + w, bottom, EDGE);
        Component label = Component.translatable(KEY + key);
        g.drawString(font, label, x + (w - font.width(label)) / 2, top + 5, open ? INK : INK_SOFT, false);
    }

    private Component craftName() {
        SubLevel sub = Sable.HELPER.getContaining(diagram);
        if (sub == null) {
            return Component.translatable(KEY + "ground");
        }
        String name = sub.getName();
        return name == null || name.isBlank() ? Component.translatable(KEY + "craft") : Component.literal(name);
    }

    private void drawView(GuiGraphics g, Built built, int vx, int vy, int mouseX, int mouseY) {
        boolean planform = tab == Tab.PLANFORM, side = fromSide();
        Preview p = shownPreview();
        WingDesignSampler.Anchor anchor = p == null || p.result() == null ? null : p.result().anchor();
        Built shown = planform && p != null && p.after() != null ? p.after() : built;
        Drawing d = shown.drawing(side);
        View v;
        if (drag != null) {
            v = drag.view;
        } else if (frame != null) {
            v = frame.view;
        } else {
            float[] box = {d.minX(), d.maxX(), d.minY(), d.maxY()};
            if (planform) {
                Drawing b = built.drawing(side);
                box = new float[] {Math.min(box[0], b.minX()), Math.max(box[1], b.maxX()), Math.min(box[2], b.minY()),
                        Math.max(box[3], b.maxY())};
                if (anchor != null && design != null) {
                    for (WingDesign.Station s : design.stations()) {
                        for (int half : anchor.sides()) {
                            for (double x : new double[] {s.le(), s.te()}) {
                                Vector3D q = WingDesignSampler.point(anchor, p.wake(), half, s.y(), x);
                                float px = (float) q.dotProduct(d.x()), py = (float) q.dotProduct(d.y());
                                box = new float[] {Math.min(box[0], px), Math.max(box[1], px), Math.min(box[2], py), Math.max(box[3], py)};
                            }
                        }
                    }
                }
            }
            float margin = 10;
            float spanX = Math.max(box[1] - box[0], 1), spanY = Math.max(box[3] - box[2], 1);
            int foot = planform ? PLANFORM_NOTES : tab == Tab.FLAPS || onThisCraft(built) ? FLIGHT_NOTES : 0, head = planform && side ? 12 : 0; // the root button's row
            float scale = Math.min(Math.min((VIEW_W - 2 * margin) / spanX, (VIEW_H - 2 * margin - 10 - foot - head) / spanY), 32);
            float cx = vx + VIEW_W / 2F - (box[0] + box[1]) / 2 * scale;
            float cy = vy + (VIEW_H - foot + head) / 2F + 4 + (box[2] + box[3]) / 2 * scale;
            v = new View(scale, cx, cy, d.x(), d.y(), anchor, p == null ? null : p.wake());
        }
        view = v;
        float scale = v.scale(), cx = v.cx(), cy = v.cy();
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
        if (planform && shown != built) {
            // the wing as it is now, faint, over the panels as Apply would leave them (their own lines cover it
            // where nothing changes)
            Drawing now = built.drawing(side);
            for (float[] l : now.lines()) {
                line(out, pose, cx + l[0] * scale, cy - l[1] * scale, cx + l[2] * scale, cy - l[3] * scale, 1, DIM);
            }
        }
        for (int k = 0; k < d.lines().size(); k++) {
            float[] l = d.lines().get(k);
            line(out, pose, cx + l[0] * scale, cy - l[1] * scale, cx + l[2] * scale, cy - l[3] * scale, 1, d.lineColours().get(k));
        }
        if (tab == Tab.FLAPS) {
            drawFlaps(out, pose, v);
        } else if (design != null && v.maps() && p != null && p.result() != null && side == (v.anchor().side() != 0)) {
            drawGhost(out, pose, v, p);
            drawDesign(out, pose, v, planform, mouseX, mouseY);
        }
        WingAssembly.Flight f = planform && shown != built ? previewFlyer.flight : flyer.flight;
        WingAssembly.Geometry geometry = shown.geometry();
        if (f != null && f.stability() != null && geometry != null && geometry.figures() != null
                && Double.isFinite(f.stability().staticMargin())) {
            // the neutral point as a line across the main wing (from the side, upright): the centre of mass must stay
            // ahead of it
            Vector3D np = f.stability().neutralPoint();
            float y = cy - (float) np.dotProduct(d.y()) * scale;
            float half = side ? 24 : (float) (geometry.figures().span() / 2) * scale + 6;
            float x = cx + (float) np.dotProduct(d.x()) * scale;
            for (int k = 0; k * 6 < 2 * half; k++) {
                float t = 6 * k - half, end = Math.min(t + 3, half);
                rect(out, pose, side ? x : x + t, side ? y + t : y, side ? x + 1 : x + end, side ? y + end : y + 1, GREEN);
            }
        }
        if (sameCraft(built)) {
            BlockPos o = built.snapshot().origin();
            Vector3D com = new Vector3D(craft.comX() - o.getX(), craft.comY() - o.getY(), craft.comZ() - o.getZ());
            float x = cx + (float) com.dotProduct(d.x()) * scale, y = cy - (float) com.dotProduct(d.y()) * scale;
            rect(out, pose, x - 3, y - 0.5F, x + 3, y + 0.5F, RED);
            rect(out, pose, x - 0.5F, y - 3, x + 0.5F, y + 3, RED);
        }
        // the flight arrow
        int ax = vx + 10, ay = vy + 8;
        if (side) {
            rect(out, pose, ax - 2, ay + 6.5F, ax + 10, ay + 7.5F, INK);
            quad(out, pose, new float[] {ax - 4, ay + 7, ax + 1, ay + 4, ax + 1, ay + 10, ax - 4, ay + 7}, INK);
        } else {
            rect(out, pose, ax - 0.5F, ay + 2, ax + 0.5F, ay + 14, INK);
            quad(out, pose, new float[] {ax, ay, ax - 3, ay + 5, ax + 3, ay + 5, ax, ay}, INK);
        }
        g.flush();
        g.drawString(font, Component.translatable(KEY + "flight_arrow"), ax + (side ? 13 : 6), ay + 3, INK_SOFT, false);
        if (solver.busy() || planform && previewSolver.busy()) {
            drawBusy(g, vx, vy);
        }
    }

    // The figures and shapes shown are a moment old: said in the view's top right corner.
    private void drawBusy(GuiGraphics g, int vx, int vy) {
        Component busy = Component.translatable(KEY + "status.computing");
        int w = Math.round(font.width(busy) * TEXT);
        g.fill(vx + VIEW_W - 5 - w, vy + 3, vx + VIEW_W - 3, vy + 11, 0xD0F6F1E3);
        small(g, busy, vx + VIEW_W - 4 - w, vy + 4, INK_SOFT);
    }

    // Panels held short of the design (amber) and outside it (red), and the cells inside it no panel holds (dashed).
    private static void drawGhost(VertexConsumer out, Matrix4f pose, View v, Preview p) {
        WingDesignSampler.Result r = p.result();
        List<WingPanels.Panel> panels = p.snapshot().panels();
        for (int k = 0; k < r.marks().length; k++) {
            WingDesignSampler.Mark m = r.marks()[k];
            if (m == WingDesignSampler.Mark.HELD || m == WingDesignSampler.Mark.PINNED || m == WingDesignSampler.Mark.OUTSIDE) {
                // a light tint, so the panel's own shape shows through, and an edge just inside the cell
                boolean out1 = m == WingDesignSampler.Mark.OUTSIDE;
                float[] s = cell(v, panels.get(k).rel());
                quad(out, pose, s, out1 ? OUT_FILL : HELD_FILL);
                float[] in = inset(s, 1);
                for (int c = 0; c < 4; c++) {
                    int n = (c + 1) % 4;
                    line(out, pose, in[2 * c], in[2 * c + 1], in[2 * n], in[2 * n + 1], 1, out1 ? OUT_EDGE : HELD_EDGE);
                }
            }
        }
        for (BlockPos c : r.placeHere()) {
            float[] s = cell(v, c);
            for (int k = 0; k < 4; k++) {
                int m = (k + 1) % 4;
                dashed(out, pose, s[2 * k], s[2 * k + 1], s[2 * m], s[2 * m + 1], PLACE);
            }
        }
    }

    // The design's outline on both halves (a fin's one): solid with its handles on the Planform tab, dashed on the Wing tab.
    private void drawDesign(VertexConsumer out, Matrix4f pose, View v, boolean planform, int mouseX, int mouseY) {
        List<WingDesign.Station> st = design.stations();
        int sel = Math.clamp(selected, 0, st.size() - 2);
        for (int half : v.anchor().sides()) {
            for (int k = 0; k + 1 < st.size(); k++) {
                WingDesign.Station a = st.get(k), b = st.get(k + 1);
                float[] la = v.design(half, a.y(), a.le()), lb = v.design(half, b.y(), b.le());
                float[] ta = v.design(half, a.y(), a.te()), tb = v.design(half, b.y(), b.te());
                if (planform && k == sel) {
                    quad(out, pose, new float[] {la[0], la[1], lb[0], lb[1], tb[0], tb[1], ta[0], ta[1]}, SELECT_FILL);
                }
                designLine(out, pose, la, lb, planform);
                designLine(out, pose, ta, tb, planform);
            }
            WingDesign.Station tip = st.getLast();
            designLine(out, pose, v.design(half, tip.y(), tip.le()), v.design(half, tip.y(), tip.te()), planform);
        }
        if (!planform) {
            return;
        }
        // the centreline, faint
        WingDesign.Station root = st.getFirst();
        int side = halves(v.anchor(), 0)[0];
        float[] c1 = v.design(side, 0, root.le() - 1), c2 = v.design(side, 0, root.te() + 1);
        dashed(out, pose, c1[0], c1[1], c2[0], c2[1], DIM);
        Handle hot = null;
        if (drag != null && drag.handle != null) {
            hot = drag.handle;
        } else if (drag == null && editable()) {
            List<Near> near = handlesNear(v, mouseX, mouseY);
            hot = near.isEmpty() ? null : near.getFirst().handle();
        }
        for (int k = 0; k < st.size(); k++) {
            for (int half : halves(v.anchor(), k)) {
                for (boolean leading : new boolean[] {true, false}) {
                    WingDesign.Station s = st.get(k);
                    float[] q = v.design(half, s.y(), leading ? s.le() : s.te());
                    boolean isHot = hot != null && hot.station() == k && hot.leading() == leading && (k == 0 || hot.half() == half);
                    float r = isHot ? 2.5F : 1.5F;
                    rect(out, pose, q[0] - r, q[1] - r, q[0] + r, q[1] + r, isHot ? RED : DESIGN_LINE);
                    if (!isHot) {
                        rect(out, pose, q[0] - 0.5F, q[1] - 0.5F, q[0] + 0.5F, q[1] + 0.5F, PAPER_LIGHT);
                    }
                }
            }
        }
    }

    private static void designLine(VertexConsumer out, Matrix4f pose, float[] a, float[] b, boolean solid) {
        if (solid) {
            line(out, pose, a[0], a[1], b[0], b[1], 1, DESIGN_LINE);
        } else {
            dashed(out, pose, a[0], a[1], b[0], b[1], DESIGN_LINE);
        }
    }

    // A block's square as the view sees it, as four screen corners.
    private static float[] cell(View v, BlockPos rel) {
        Vector3D m = WingAssembly.middle(rel), x = v.x().scalarMultiply(0.5), y = v.y().scalarMultiply(0.5);
        Vector3D[] c = {m.subtract(x).subtract(y), m.add(x).subtract(y), m.add(x).add(y), m.subtract(x).add(y)};
        float[] s = new float[8];
        for (int k = 0; k < 4; k++) {
            float[] q = v.screen(c[k]);
            s[2 * k] = q[0];
            s[2 * k + 1] = q[1];
        }
        return s;
    }

    // The corners of a screen square moved d pixels toward its middle.
    private static float[] inset(float[] s, float d) {
        float mx = (s[0] + s[2] + s[4] + s[6]) / 4, my = (s[1] + s[3] + s[5] + s[7]) / 4;
        float[] in = new float[8];
        for (int c = 0; c < 4; c++) {
            in[2 * c] = s[2 * c] + Math.signum(mx - s[2 * c]) * d;
            in[2 * c + 1] = s[2 * c + 1] + Math.signum(my - s[2 * c + 1]) * d;
        }
        return in;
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

    // 3 pixels on, 2 off; counted in whole dashes so a long line can't loop forever.
    private static void dashed(VertexConsumer out, Matrix4f pose, float x1, float y1, float x2, float y2, int colour) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        int n = Math.min((int) Math.ceil(len / 5), 400);
        for (int k = 0; k < n; k++) {
            float t0 = 5 * k / len, t1 = Math.min((5 * k + 3) / len, 1);
            line(out, pose, x1 + dx * t0, y1 + dy * t0, x1 + dx * t1, y1 + dy * t1, 1, colour);
        }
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

    private void figures(@Nullable Built built, @Nullable WingSolver.Result<?> result, @Nullable WingAssembly.Flight fl) {
        if (diagram.hasKeptData()) {
            notes.add(new Row(Component.translatable(KEY + "status.kept").getString(), "", RED, null, false));
        }
        if (result == null || built == null) {
            status("computing");
            return;
        }
        if (result.error() != null) {
            rows.add(new Row(Component.translatable(KEY + "status.error",
                    String.valueOf(result.error().getMessage())).getString(), "", RED, null, false));
            return;
        }
        WingAssembly.Geometry geometry = built.geometry();
        if (geometry == null || geometry.status() == WingAssembly.Status.NO_WING) {
            status(built.snapshot().panels().isEmpty() ? "no_wing" : "fin_alone");
            return;
        }
        if (geometry.status() == WingAssembly.Status.TOO_LARGE) {
            rows.add(new Row(Component.translatable(KEY + "status.too_large", geometry.strips(),
                    WingAssembly.STRIP_LIMIT).getString(), "", RED, null, false));
            return;
        }
        if (!java.util.Objects.equals(built.surface(), shownSurface)) {
            status("computing"); // the figures of the surface shown a moment ago
            return;
        }
        WingFigures f = geometry.surfaceFigures();
        if (f == null) {
            status(goneKey(built));
            return;
        }
        boolean main = geometry.surface() == geometry.reference();
        int root = design != null && design.upright() ? design.side() : built.root();
        if (tab == Tab.CHORD || tab == Tab.NACA) {
            sectionRows(main ? null : surfaceKind(geometry, root));
        } else {
            heading(main ? "wing" : surfaceKind(geometry, root));
            row("area", fmt("%.1f m\u00b2", f.area()));
            row("span", fmt("%.1f m", f.span()));
            row("aspect", fmt("%.1f", f.aspectRatio()));
            if (tab != Tab.SPAN || built.isFin()) { // a fin's roll is the craft's yaw, below
                row("chord", fmt("%.2f m", f.meanAerodynamicChord()));
            } else {
                double roll = fl == null ? Double.NaN : Math.round(fl.rollPerSideslip() * 1e4) / 1e4;
                rows.add(new Row(label("roll"), Double.isFinite(roll) && fl != null && Double.isFinite(fl.rollPerSideslip()) ? fmt("%.4f /\u00b0", roll) : dash(),
                        roll > 0 ? RED : INK, Component.translatable(KEY + (main ? "row.roll.tip" : "row.roll.surface.tip")), false));
            }
        }
        heading("lift");
        if (main || built.isFin()) {
            row("lift_slope", fmt("%.3f /\u00b0", f.liftSlope() * Math.PI / 180));
        } else {
            rows.add(new Row(label("lift_slope"), fmt("%.3f /\u00b0", f.liftSlope() * Math.PI / 180), INK,
                    Component.translatable(KEY + "row.lift_slope.surface.tip"), false));
        }
        // a fin's angles are those of air from the left; sideslip counts air from the right
        row("zero_lift", fmt("%.1f\u00b0", (built.isFin() ? -1 : 1) * Math.toDegrees(f.zeroLiftAngle())));
        double clMax = main && fl != null && fl.damped() != null ? fl.damped().maxLift() : f.maxLift();
        row("max_lift", Double.isFinite(clMax) ? fmt("%.2f", clMax) : dash());
        row("stall", Double.isFinite(f.stallAngle()) ? fmt("%.1f\u00b0", Math.toDegrees(f.stallAngle())) : dash());
        row("stall_start", stallStart(built.isFin() ? 0.5 + 0.5 * root * f.stallAcross() : f.stallStation()));
        double e = f.spanEfficiency();
        row("efficiency", !Double.isFinite(e) ? dash() : e >= 0.995 ? "\u2248 1.00" : fmt("%.2f", e));
        if (main) {
            heading("glide");
        } else { // a surface's glide is the whole craft's: said in the heading's tooltip, for room on the pane
            rows.add(new Row(Component.translatable(KEY + "section.glide").getString(), "", BLUE,
                    Component.translatable(KEY + "glide.whole_craft"), true));
        }
        boolean onCraft = onThisCraft(built);
        if (!onCraft) {
            rows.add(new Row(Component.translatable(KEY + "glide.needs_craft").getString(), "",
                    INK_SOFT, Component.translatable(KEY + "glide.needs_craft.tip"), false));
        } else if (air.density() <= 0) {
            rows.add(new Row(Component.translatable(KEY + "glide.no_air").getString(), "", INK_SOFT, null, false));
        } else if (fl != null && fl.damped() != null) {
            Glide.Result damped = fl.damped(), clean = fl.clean();
            row("stall_speed", Double.isFinite(damped.stallSpeed()) ? fmt("%.1f m/s", damped.stallSpeed()) : dash());
            boolean atStall = damped.bestGlide() != null
                    && damped.bestGlide().alpha() >= geometry.alphaHigh() - (geometry.alphaHigh() - geometry.alphaLow()) / 240;
            row("best_glide", glide(damped.bestGlide()) + (atStall ? " *" : ""));
            row("wing_alone", clean == null ? dash() : glide(clean.bestGlide()));
            row("min_sink", damped.minSink() == null ? dash() : fmt("%.1f m/s", damped.minSink().sinkRate()));
            double speed = fl.handsOff() != null ? fl.handsOff().speed() : damped.bestGlide() != null ? damped.bestGlide().speed() : damped.stallSpeed();
            rows.add(new Row(label("body_drag"), fmt("%.2f m\u00b2", craft.body().area()), INK,
                    Component.translatable(KEY + "row.body_drag.tip", fmt("%.1f", air.density() / 2 * craft.body().area() * speed * speed), fmt("%.1f", speed)), false));
        } else {
            row("stall_speed", dash());
        }
        heading("balance");
        if (fl != null && fl.stability() != null && Double.isFinite(fl.stability().staticMargin())) {
            if (sameCraft(built)) {
                double sm = fl.stability().staticMargin();
                rows.add(new Row(label("margin"), fmt("%+.0f %% MAC", 100 * sm), sm > 0 ? INK : RED,
                        Component.translatable(KEY + "row.margin.tip", fmt("%.2f", fl.stabilityLift())), false));
            } else {
                // how far behind the main wing's centre the neutral point lies (it is on the line through it)
                double aft = fl.stability().neutralPoint().subtract(geometry.referenceCentre())
                        .dotProduct(WingAssembly.vector(geometry.wake()));
                rows.add(new Row(label("neutral"), fmt("%.2f m aft", aft), INK,
                        Component.translatable(KEY + "row.neutral.tip"), false));
            }
        } else {
            row("margin", dash());
        }
        double yaw = fl == null ? Double.NaN : Math.round(fl.yawPerSideslip() * 1e4) / 1e4;
        boolean known = fl != null && Double.isFinite(fl.yawPerSideslip());
        rows.add(new Row(label("yaw"), known ? fmt("%.4f /\u00b0", yaw) : dash(), known && yaw <= 0 ? RED : INK,
                Component.translatable(KEY + "row.yaw.tip"), false));
        if (onCraft) {
            rows.add(new Row(label("mass"), fmt("%.1f kpg", craft.mass()), INK,
                    Component.translatable(KEY + "row.mass.tip", fmt("%.3f", air.density()),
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

    // The section's estimates on the grid the panels give it (the NACA tab's hovered row, else the design's), in place
    // of the wing's size: labels apart from the wing's rows, which the preview's blue is matched by. A surface other
    // than the main wing is named, as the Wing block's heading would.
    private void sectionRows(@Nullable String surface) {
        boolean hover = tab == Tab.NACA && (hovered != null || hoverKeep);
        Airfoil a = hover && hovered != null ? hovered.airfoil() : design == null || design.section() == null || hover && editStation() == 0 ? null
                : hover ? design.withStationSection(editStation(), null).sectionAt(design.stations().get(editStation()).y()) : shownSection();
        int blocks = chordBlocks(), points = 8 * blocks + 1;
        String key = (hover ? "section.section_hovered" : "section.section") + (surface == null ? "" : "_of");
        String title = surface == null ? Component.translatable(KEY + key).getString()
                : Component.translatable(KEY + key, Component.translatable(KEY + "section." + surface)).getString();
        if (a == null) {
            rows.add(new Row(title, "", BLUE, null, true));
            rows.add(new Row(Component.translatable(KEY + "section.none").getString(), "", INK_SOFT, null, false));
            return;
        }
        Section s = estimate(a, points);
        rows.add(new Row(title, "", BLUE, Component.translatable(KEY + "section.section.tip", blocks, points,
                fmt("%.3f", s.zeroLiftMoment())), true));
        row("section_slope", fmt("%.3f /\u00b0", s.liftSlope() * Math.PI / 180));
        row("section_zero", fmt("%.1f\u00b0", Math.toDegrees(s.zeroLiftAngle())));
        row("section_max", fmt("%.2f", s.maxLift()));
        row("section_drag", fmt("%.4f", s.minDrag()));
    }

    // What a surface other than the main wing is, by where its middle lies against the main wing's; a fin in the middle by
    // the end that is its root.
    private static String surfaceKind(WingAssembly.Geometry g, int root) {
        Vector3D forward = WingAssembly.vector(g.wake()).negate(), centre = Vector3D.ZERO;
        double weight = 0;
        for (int i = 0; i < g.system().size(); i++) {
            Strip s = g.system().strip(i);
            if (g.surfaceFigures() != null && g.surfaceFigures().isReference(i)) {
                centre = centre.add(s.area(), s.quarterChord());
                weight += s.area();
            }
        }
        if (weight <= 0) {
            return "surface";
        }
        Vector3D off = centre.scalarMultiply(1 / weight).subtract(g.referenceCentre());
        if (g.fin()) {
            double right = off.dotProduct(WingAssembly.vector(WingAssembly.right(g.wake())));
            return right > 0.75 ? "fin_right" : right < -0.75 ? "fin_left" : root < 0 ? "fin_below" : "fin";
        }
        double ahead = off.dotProduct(forward);
        return ahead < -0.5 ? "tailplane" : ahead > 0.5 ? "canard" : "surface";
    }

    private static String glide(@Nullable Glide.Point p) {
        return p == null ? "\u2014" : fmt("%.1f:1 @ %.1f m/s", p.ratio(), p.speed());
    }

    private String stallStart(double station) {
        if (!Double.isFinite(station)) {
            return dash();
        }
        String where = station < 0.3 ? "root" : station < 0.7 ? "mid" : "tip";
        return words("value." + where).getString() + fmt(" (%.0f %%)", 100 * station);
    }

    private void heading(String key) {
        rows.add(new Row(words("section." + key).getString(), "", BLUE, null, true));
    }

    private void row(String key, String value) {
        rows.add(new Row(label(key), value, INK, words("row." + key + ".tip"), false));
    }

    private void status(String key) {
        rows.add(new Row(Component.translatable(KEY + "status." + key).getString(), "", INK_SOFT, null, false));
    }

    private void note(String key, Object count) {
        notes.add(new Row(Component.translatable(KEY + "status." + key, count).getString(), "", INK_SOFT,
                Component.translatable(KEY + "status." + key + ".tip"), false));
    }

    private String label(String key) {
        return words("row." + key).getString();
    }

    private static String dash() {
        return "\u2014";
    }

    private static String fmt(String format, Object... args) {
        return String.format(Locale.ROOT, format, args).replaceAll("-(0(\\.0+)?)(?![.\\d])", "$1"); // no "-0.0"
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

    // Notes that would cover what the tab draws get a line each, the rest in their tooltips; should the lines still run
    // out, the readout goes first, never a refusal or an outcome (the red and green ones).
    private void fitNotes(int width) {
        int room = switch (tab) {
            case SPAN -> 4;
            case CHORD, NACA -> 5;
            case FLAPS -> 4;
            default -> Integer.MAX_VALUE;
        };
        if (noteLines(width) <= room) {
            return;
        }
        for (int colour : new int[] {INK, INK_SOFT}) {
            while (notes.size() > room && notes.stream().anyMatch(n -> n.colour() == colour)) {
                notes.remove(notes.stream().filter(n -> n.colour() == colour).findFirst().orElseThrow());
            }
        }
        for (boolean readout : new boolean[] {false, true}) { // last: a drag's values show nowhere else
            for (int i = 0; i < notes.size() && noteLines(width) > room; i++) {
                Row n = notes.get(i);
                if (n.colour() == INK != readout || font.width(n.label()) <= width) {
                    continue;
                }
                MutableComponent whole = Component.literal(n.label());
                notes.set(i, new Row(font.plainSubstrByWidth(n.label(), width - font.width("\u2026")) + "\u2026", "", n.colour(),
                        n.tooltip() == null ? whole : whole.append("\n").append(n.tooltip()), false));
            }
        }
    }

    private int noteLines(int width) {
        return notes.stream().mapToInt(n -> font.split(Component.literal(n.label()), width).size()).sum();
    }

    // The notes at the foot of the top view, newest lowest, each wrapped to the view's width on a strip of paper
    // over the grid.
    private @Nullable Component drawNotes(GuiGraphics g, int mouseX, int mouseY) {
        Component tooltip = null;
        float line = 10 * TEXT;
        int x = x0 + VIEW_X + 3, width = Math.round((VIEW_W - 8) / TEXT);
        fitNotes(width);
        List<List<FormattedCharSequence>> wrapped = new ArrayList<>();
        int count = 0;
        for (Row note : notes) {
            List<FormattedCharSequence> lines = font.split(Component.literal(note.label()), width);
            wrapped.add(lines);
            count += lines.size();
        }
        float y = y0 + VIEW_Y + VIEW_H - 3 - count * line;
        for (int n = 0; n < notes.size(); n++) {
            Row note = notes.get(n);
            float top = y;
            for (FormattedCharSequence text : wrapped.get(n)) {
                int w = Math.round(font.width(text) * TEXT) + 2;
                g.fill(x - 1, Math.round(y) - 1, x + w, Math.round(y + line) - 1, 0xD0F6F1E3);
                g.pose().pushPose();
                g.pose().scale(TEXT, TEXT, 1);
                g.drawString(font, text, Math.round(x / TEXT), Math.round(y / TEXT), note.colour(), false);
                g.pose().popPose();
                y += line;
            }
            if (note.tooltip() != null && mouseX >= x && mouseX < x + VIEW_W - 6 && mouseY >= top && mouseY < y) {
                tooltip = note.tooltip();
            }
        }
        return tooltip;
    }
}
