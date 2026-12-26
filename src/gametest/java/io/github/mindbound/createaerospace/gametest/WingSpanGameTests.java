package io.github.mindbound.createaerospace.gametest;

import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aero.Airfoil;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingDesign.Station;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingDesignSampler.Mark;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.EMPTY;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.FRAMES;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.Placed;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.UP;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertWhole;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.design;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.player;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.sample;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.snapshot;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.wing;
import static io.github.mindbound.createaerospace.gametest.WingSectionGameTests.asBuilt;
import static io.github.mindbound.createaerospace.gametest.WingSectionGameTests.show;
import static io.github.mindbound.createaerospace.gametest.WingSectionGameTests.surfaceAt;
import static io.github.mindbound.createaerospace.gametest.WingSectionGameTests.surfaces;

/**
 * The wing design diagram, part 4: a design's dihedral, twist and station sections (saving them, refusing what is wrong,
 * how its edits keep them), laying them onto the panels (every frame, steps kept and joined, flaps and slats, where the
 * line leaves the blocks), what the strips read back, and Apply on the ground and on a craft.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingSpanGameTests {

    private WingSpanGameTests() {}

    private static final double RAW = 1.0 / AeroPanelShape.SCALE;
    private static final Airfoil A = Airfoil.naca("0012"), B = Airfoil.naca("4418");

    // ---- helpers ---------------------------------------------------------------------------------------------

    private static boolean close(double a, double b, double by) {
        return Math.abs(a - b) <= by;
    }

    /** One straight segment of dihedral on a plain wing of the given half span and chord. */
    private static WingDesign dihedral(double half, double chord, double degrees, boolean smooth) {
        return new WingDesign(List.of(new Station(0, 0, chord), new Station(half, 0, chord, degrees, 0, null)), A, 0, smooth);
    }

    /** {top, bottom} above the bottom of the block layer the line lies in, worked out from the design by hand. */
    static double[] expected(WingDesign d, double y, double x, double sweep, int shift) {
        double[] e = d.at(y);
        double c = e[1] - e[0], xi = Math.max(0, Math.min(1, (x - e[0]) / c));
        double tau = Math.tan(Math.toRadians(d.angleAt(y))), g = d.slopeAt(y);
        double k = g == 0 ? 1 + tau * tau : Math.sqrt((1 + tau * tau) * (1 + tau * tau + (g + tau * sweep) * (g + tau * sweep)));
        double mid = 0.5 + d.rise(y) - shift - c * tau * (xi - 0.25) + c * k * d.sectionAt(y).camber(xi);
        double half = c * k * d.sectionAt(y).thickness(xi) / 2;
        return new double[] {mid + half, mid - half};
    }

    /**
     * Every grid point of the panels {@code of} lies where the design says, within 3 raw steps; {@code shift} is how many
     * layers the design's line starts below each panel's own. The wing's chord runs from x = 0, its centreline at z = 0.
     */
    private static void assertLaid(GameTestHelper helper, WingPanels.Snapshot after, WingDesign d, double sweep,
                                   java.util.function.ToIntFunction<BlockPos> shift, String what) {
        for (int k = 0; k < after.panels().size(); k++) {
            BlockPos at = after.panels().get(k).rel();
            for (int i = 0; i <= 8; i++) {
                for (int j = 0; j <= 8; j++) {
                    double[] v = surfaceAt(after, k, i, j), want = expected(d, Math.abs(v[3]), v[2], sweep, shift.applyAsInt(at));
                    assertTrue(helper, close(v[0], want[0], 3 * RAW) && close(v[1], want[1], 3 * RAW),
                            what + ": the panel at " + at + " at x " + v[2] + ", z " + v[3] + ": " + show(v) + " for " + show(want));
                }
            }
        }
    }

    /** A strip's bank out from the centreline, in degrees: tip up positive, for the wing on the ground flying east. */
    private static double bank(Strip st) {
        return Math.toDegrees(Math.atan2(-Math.signum(st.quarterChord().getZ()) * st.normal().getZ() * Math.signum(st.normal().getY()),
                Math.abs(st.normal().getY())));
    }

    private static LiftingSystem strips(WingPanels.Snapshot s) {
        return WingAssembly.build(s.panels(), Direction.EAST).system();
    }

    /** One run of panels a column, x from 0 to {@code depth}, each |z| column in the layer {@code layers} gives it. */
    private static List<Placed> stepped(int depth, int... layers) {
        List<Placed> out = new ArrayList<>();
        for (int c = 0; c < layers.length; c++) {
            for (int x = 0; x < depth; x++) {
                out.add(new Placed(new BlockPos(x, layers[c], c), UP));
                out.add(new Placed(new BlockPos(x, layers[c], -1 - c), UP));
            }
        }
        return out;
    }

    private static WingPanels.Snapshot laidOn(GameTestHelper helper, WingPanels.Snapshot s, WingDesign d, String what) {
        WingDesignSampler.Result r = sample(s, d);
        assertTrue(helper, r.refusal() == null && r.heightsKept() == 0, what + ": laid: " + r.refusal() + ", kept " + r.heightsKept());
        WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
        assertWhole(helper, after, what);
        return after;
    }

    // ---- the design ------------------------------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void spanSavesAndRefusesWhatIsWrong(GameTestHelper helper) {
        List<Station> stations = List.of(new Station(0, 0, 2), new Station(3, 0.1, 1.9, 5.123, -1.5, B), new Station(6, 0.5, 1.5, -12, -3, null));
        WingDesign d = new WingDesign(stations, A, 2, true);
        assertTrue(helper, d.equals(WingDesign.read(d.write())), "saved and read back exactly: " + d.write());
        assertTrue(helper, d.stations().get(1).dihedral() == Math.round(5.123 * 1024) / 1024.0, "held to 1/1024 degree");
        // without a section a design holds none of it
        WingDesign plain = d.withSection(null, 0);
        assertTrue(helper, !plain.smooth() && plain.stations().equals(stations.stream().map(s -> new Station(s.y(), s.le(), s.te())).toList()),
                "no section, no dihedral, twist or station section: " + plain);
        CompoundTag part3 = WingDesign.of(6, 0, 2, 0.5, 1.5).withSection(A, 3).write();
        assertTrue(helper, !part3.contains("Smooth") && part3.getList("Stations", Tag.TAG_COMPOUND).getCompound(1).getAllKeys().size() == 3,
                "nothing written that isn't there: " + part3);
        List<Consumer<CompoundTag>> breaks = List.of(
                t -> station(t, 1).putDouble("Dihedral", 45.1), t -> station(t, 1).putDouble("Dihedral", Double.NaN),
                t -> station(t, 2).putDouble("Twist", -10.1), t -> station(t, 0).putDouble("Dihedral", 1),
                t -> station(t, 0).putDouble("Twist", 1), t -> station(t, 0).put("Section", t.getCompound("Section").copy()),
                t -> station(t, 1).getCompound("Section").putDouble("Tail", 0.5), t -> station(t, 1).putString("Section", "NACA 4418"),
                t -> t.remove("Section"));
        for (int k = 0; k < breaks.size(); k++) {
            CompoundTag bad = d.write();
            breaks.get(k).accept(bad);
            assertTrue(helper, WingDesign.read(bad) == null, "break " + k + " refused: " + bad);
        }
        for (Station s : List.of(new Station(3, 0, 2, 46, 0, null), new Station(3, 0, 2, 0, 11, null))) {
            boolean refused = false;
            try {
                new WingDesign(List.of(new Station(0, 0, 2), s), A, 0);
            } catch (IllegalArgumentException e) {
                refused = true;
            }
            assertTrue(helper, refused, "no design with " + s);
        }
        helper.succeed();
    }

    private static CompoundTag station(CompoundTag design, int k) {
        return design.getList("Stations", Tag.TAG_COMPOUND).getCompound(k);
    }

    @GameTest(template = EMPTY)
    public static void editsKeepTheSpan(GameTestHelper helper) {
        WingDesign d = new WingDesign(List.of(new Station(0, 0, 2), new Station(2, 0, 2, 0, -1, null), new Station(4, 0, 2, 10, -2, B),
                new Station(6, 0.5, 1.5, 30, -5, null)), A, 1, true);
        double t10 = Math.tan(Math.toRadians(10)), t30 = Math.tan(Math.toRadians(30));
        assertTrue(helper, d.rise(1.5) == 0 && close(d.rise(3), t10, 1e-9) && close(d.rise(-6), 2 * t10 + 2 * t30, 1e-9)
                && close(d.rise(7), 2 * t10 + 3 * t30, 1e-9), "the height along the span, going on past the tip: " + d.rise(7));
        assertTrue(helper, close(d.slopeAt(3), t10, 1e-9) && close(d.slopeAt(4), t10, 1e-9) && close(d.slopeAt(9), t30, 1e-9), "a station's slope is its inner one's");
        assertTrue(helper, close(d.angleAt(5), 1 - 3.5, 1e-9) && close(d.angleAt(-9), -4, 1e-9) && d.angleAt(0) == 1, "the angle, held past the tip");
        assertTrue(helper, d.sectionAt(0) == A && d.sectionAt(4) == B && d.sectionAt(-5) == B
                && d.sectionAt(1).equals(Airfoil.blend(A, B, 0.25))
                && d.withStationSection(3, A).sectionAt(4.5).equals(Airfoil.blend(B, A, 0.25)), "sections blend between the stations that have one");
        // split: nothing moves; merge: the height further out stays
        for (int k = 0; k < 3; k++) {
            sameSpan(helper, d, d.split(k), 6.5, 0.006, "split " + k);
        }
        WingDesign merged = d.merge(1);
        assertTrue(helper, merged.stations().size() == 3 && close(merged.rise(6), d.rise(6), 1e-3) && close(merged.rise(1), 0, 1e-9)
                && merged.stations().getLast().twist() == -5, "merged, the tip as high: " + merged);
        assertTrue(helper, close(d.merge(2).rise(6), d.rise(6), 1e-3) && d.merge(2).smooth(), "the tip segment merged inward");
        assertTrue(helper, d.withEdges(2, 4, 0.2, 1.8).stations().get(2).equals(new Station(4, 0.2, 1.8, 10, -2, B)), "a chord drag keeps the rest");
        // dihedral: the straight run up to the station, or its segment alone
        WingDesign straight = d.withDihedral(2, 0, false);
        WingDesign run = straight.withDihedral(2, 8, false);
        assertTrue(helper, dihedrals(run).equals(List.of(0.0, 8.0, 8.0, 30.0)), "both straight segments turn: " + dihedrals(run));
        assertTrue(helper, dihedrals(straight.withDihedral(2, 8, true)).equals(List.of(0.0, 0.0, 8.0, 30.0)), "alone, one does");
        assertTrue(helper, dihedrals(d.withDihedral(3, 80, false)).equals(List.of(0.0, 0.0, 10.0, 45.0)), "held to the limit");
        // the dihedral that takes a station to a height, bent where withDihedral bends it
        for (boolean alone : new boolean[] {false, true}) {
            for (WingDesign was : List.of(straight, run, d)) {
                WingDesign raised = was.withDihedral(3, was.dihedralTo(3, 1.5, alone), alone);
                assertTrue(helper, close(raised.rise(6), 1.5, 1e-3), "the tip at 1.5, not " + raised.rise(6) + ", " + dihedrals(raised));
            }
        }
        // the angle: stations on a straight line follow, one off it doesn't; the root's is the incidence
        WingDesign angled = d.withAngle(2, -5, false);
        assertTrue(helper, twists(angled).equals(List.of(0.0, -3.0, -6.0, -5.0)), "the station inboard stays on the line: " + twists(angled));
        assertTrue(helper, twists(d.withAngle(2, -5, true)).equals(List.of(0.0, -1.0, -6.0, -5.0)), "alone it stays put");
        assertTrue(helper, twists(d.withAngle(3, -7, false)).equals(List.of(0.0, -1.0, -2.0, -8.0)), "a kink stays: " + twists(d.withAngle(3, -7, false)));
        // a chord step's two stations, a gap of 1/64 apart: a soft knee there is still one; the gap bends with the segment inboard
        WingDesign taper = new WingDesign(List.of(new Station(0, 0, 3), new Station(4, 0, 3), new Station(4 + 1 / 64.0, 0, 2), new Station(12, 0, 2, 0, -0.9, null)), A, 0, false);
        assertTrue(helper, twists(taper.withAngle(3, -1.4, false)).get(1) == 0 && close(twists(taper.withAngle(3, -1.4, false)).get(2), 0, 0.01), "a soft knee at a chord step stays: "
                + twists(taper.withAngle(3, -1.4, false)));
        for (WingDesign bent : List.of(taper.withDihedral(2, 7, true), taper.withDihedral(1, 7, false), taper.withDihedral(1, 7, true), taper.withDihedral(2, 7, false))) {
            assertTrue(helper, dihedrals(bent).equals(List.of(0.0, 7.0, 7.0, 0.0)), "the gap bends with its inner segment: " + dihedrals(bent));
        }
        assertTrue(helper, dihedrals(taper.withDihedral(3, 7, false)).equals(List.of(0.0, 7.0, 7.0, 7.0)) && dihedrals(taper.withDihedral(3, 7, true)).equals(List.of(0.0, 0.0, 0.0, 7.0)),
                "straight across the gap: " + dihedrals(taper.withDihedral(3, 7, false)));
        assertTrue(helper, close(taper.dihedralTo(2, 1, true), Math.toDegrees(Math.atan(1 / (4 + 1 / 64.0))), 1e-9), "not over the gap: " + taper.dihedralTo(2, 1, true));
        // both stations of the step turn, whichever is taken, alone or not
        for (WingDesign turned : List.of(taper.withAngle(2, -5, true), taper.withAngle(1, -5, true), taper.withAngle(2, -5, false), taper.withAngle(1, -5, false))) {
            assertTrue(helper, close(twists(turned).get(1), -5, 0.03) && close(twists(turned).get(2), -5, 0.03) && close(twists(turned).get(3), -0.9, 0.01),
                    "the step turns as one: " + twists(turned));
        }
        // a knee right at a chord step, as As built leaves one: the gap has the outer segment's dihedral and slope of twist
        List<Station> steps = taper.stations();
        WingDesign knee = new WingDesign(List.of(new Station(0, 0, 3), new Station(4, 0, 3, 0, -5, null), new Station(12, 0, 3, 10, 0, null)), A, 0, false).respanned(steps);
        assertTrue(helper, close(dihedrals(knee).get(2), 10, 0.01) && knee.dihedralAt(2) == 0 && close(knee.dihedralAt(3), 10, 0.01) && knee.dihedralAt(1) == 0 && knee.dihedralAt(0) == 0,
                "a step's dihedral is its inner segment's: " + dihedrals(knee));
        WingDesign up = knee.withDihedral(2, knee.dihedralAt(2) + 0.5, false);
        assertTrue(helper, dihedrals(up).subList(0, 3).equals(List.of(0.0, 0.5, 0.5)) && close(dihedrals(up).get(3), 10, 0.01), "half a degree more is half a degree: " + dihedrals(up));
        assertTrue(helper, twists(knee.withAngle(2, 0, false)).equals(List.of(0.0, 0.0, 0.0, 0.0)), "the knee dragged level: " + twists(knee.withAngle(2, 0, false)));
        assertTrue(helper, dihedrals(d.withDihedralChanged(20)).equals(List.of(0.0, 20.0, 30.0, 45.0)), "every segment by as much, to the limit");
        assertTrue(helper, d.withAngle(0, 3, false).incidence() == 3 && twists(d.withAngle(0, 3, false)).equals(twists(d)), "the root's angle carries the rest");
        assertTrue(helper, d.withAngle(3, -40, false).stations().get(3).twist() == -10, "held to the limit");
        assertTrue(helper, d.withStationSection(2, null).sectionAt(4) == A && d.withStationSection(0, B).section() == B
                && d.withStationSection(1, B).stations().get(1).section() == B, "a station's own section, set and blended again");
        // presets and an as-built planform keep the height, the angle and the sections
        for (WingDesign.Preset preset : WingDesign.Preset.values()) {
            WingDesign p = d.preset(preset);
            assertTrue(helper, p.smooth() && p.section() == A && p.incidence() == 1 && p.sectionAt(6) == B, preset + " keeps the root and what the tip has");
            for (Station s : p.stations()) {
                assertTrue(helper, close(p.rise(s.y()), d.rise(s.y()), 2e-3) && close(p.angleAt(s.y()), d.angleAt(s.y()), 2e-3),
                        preset + " at " + s.y() + ": height " + p.rise(s.y()) + " for " + d.rise(s.y()) + ", angle " + p.angleAt(s.y()));
            }
        }
        WingDesign tipped = d.withStationSection(3, A).respanned(List.of(new Station(0, 0, 2), new Station(4, 0, 2), new Station(5, 0, 1)));
        assertTrue(helper, tipped.stations().get(1).section() == B && tipped.stations().get(2).section() == A, "sections stay at their y and at the tip");
        assertTrue(helper, d.respanned(d.stations()).stations().equals(d.stations()), "on its own stations nothing changes, a blended tip stays one");
        WingDesign ends = d.respanned(List.of(new Station(0, 0, 2), new Station(6, 0, 1)));
        assertTrue(helper, ends.stations().getLast().section() == B, "the tip takes over a section whose station goes");
        // a remembered station after the stations change
        WingDesign three = d.merge(1);
        assertTrue(helper, three.stationNear(d, 0) == 0 && three.stationNear(d, 3) == 2 && three.stationNear(d, 1) == 1 && d.stationNear(three, 2) == 3,
                "root, tip and nearest");
        WingDesign apart = d.withEdges(1, 3, 0, 2), moved = apart.withEdges(2, 5.9, 0, 2);
        assertTrue(helper, moved.stationNear(apart, 2) == 2, "a station dragged past its neighbour's half way is still the one dragged");
        helper.succeed();
    }

    private static List<Double> dihedrals(WingDesign d) {
        return d.stations().stream().map(Station::dihedral).toList();
    }

    private static List<Double> twists(WingDesign d) {
        return d.stations().stream().map(Station::twist).toList();
    }

    private static void sameSpan(GameTestHelper helper, WingDesign d, WingDesign e, double to, double by, String what) {
        for (double y = 0; y <= to; y += 0.125) {
            assertTrue(helper, close(d.rise(y), e.rise(y), by) && close(d.angleAt(y), e.angleAt(y), by) && close(d.sectionAt(y).thickness(0.4),
                    e.sectionAt(y).thickness(0.4), 1e-3) && close(d.at(Math.min(y, 6))[0], e.at(Math.min(y, 6))[0], 1e-3), what + " changes the wing at " + y);
        }
    }

    // ---- laying it --------------------------------------------------------------------------------------------------

    /** The layers a design lays on a wing, as one number (AeroPanelLayer hashes its content). */
    private static int digest(List<Placed> placed, WingDesign planform, Airfoil a, double incidence) {
        WingPanels.Snapshot s = snapshot(placed, Map.of());
        return new TreeMap<>(sample(s, (planform != null ? planform : asBuilt(s)).withSection(a, incidence)).designs()).hashCode();
    }

    /**
     * Designs without dihedral, twist or station sections lay what they did before those existed (143519a), bit for bit, on
     * these five wings, but for the first two's lines where the chord steps, which the shorter chord has whole now. Two
     * more things were changed on purpose: a run the section doesn't fit at the block's middle moves up or down to where
     * it does, and points where neighbours' hand-shaped heights differ are laid too.
     */
    @GameTest(template = EMPTY)
    public static void olderDesignsLayTheSame(GameTestHelper helper) {
        List<Placed> stepped = new ArrayList<>(), flapped = new ArrayList<>(wing(3, -6, 5, UP)), slotted = new ArrayList<>(wing(2, -4, 3, UP));
        for (int z = -6; z <= 5; z++) {
            for (int x = 0; x < (Math.abs(z + 0.5) < 3 ? 3 : 2); x++) {
                stepped.add(new Placed(new BlockPos(x, 0, z), UP));
            }
        }
        for (int z = -4; z <= 3; z++) {
            flapped.add(new Placed(new BlockPos(2, -1, z), UP));
            flapped.add(new Placed(new BlockPos(3, -1, z), UP));
            slotted.add(new Placed(new BlockPos(3, 0, z), UP));
            if (z == -4 || z == 3) {
                slotted.add(new Placed(new BlockPos(2, 0, z), UP));
            }
        }
        List<Placed> hand = new ArrayList<>(wing(2, -6, 5, UP));
        AeroPanelLayer.Builder bump = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 1; j <= 7; j++) {
            bump.edgeU(8, j, 700);
            for (int i = 1; i <= 7; i++) {
                bump.upper(i, j, 300 + 10 * i).lower(i, j, -40 * j);
            }
        }
        hand.set(5, new Placed(new BlockPos(1, 0, -4), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), bump.build())));
        WingDesign taper = WingDesign.of(6, 0.1, 2, 0.6, 1.5);
        List<Integer> now = List.of(digest(stepped, null, Airfoil.naca("2412"), 3), digest(slotted, null, Airfoil.naca("4415"), -2),
                digest(flapped, null, A, 5), digest(hand, taper, Airfoil.naca("23012"), 4), digest(wing(2, -6, 5, FRAMES[4]), taper, Airfoil.naca("4412"), 6.5));
        assertTrue(helper, now.equals(List.of(771479841, -255838465, 1462544270, -537442786, -1383471016)), "the layers of 143519a: " + now);
        WingPanels.Snapshot deep = snapshot(wing(8, -6, 5, UP), Map.of());
        WingDesignSampler.Result moved = sample(deep, asBuilt(deep).withSection(A, 10));
        assertTrue(helper, moved.refusal() == null && moved.heightsKept() == 0 && moved.designs().size() == 96 && moved.count(Mark.HELD) == 96,
                "a deep section moved to where it fits: " + moved.heightsKept() + " kept, " + moved.count(Mark.HELD) + " held");
        List<Placed> uneven = new ArrayList<>(wing(2, -6, 5, UP));
        uneven.set(5, new Placed(uneven.get(5).pos(), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), AeroPanelLayer.ZERO.toBuilder().upper(4, 0, 300).upper(4, 8, 300).build())));
        WingPanels.Snapshot us = snapshot(uneven, Map.of());
        WingDesignSampler.Result over = sample(us, asBuilt(us).withSection(Airfoil.naca("4415"), 3));
        assertTrue(helper, over.refusal() == null && over.heightsKept() == 0 && over.pointsKept() == 0 && over.designs().size() == 24, "laid under differing hand edits: " + over.pointsKept());
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void dihedralTwistAndBlendsLieWhereDesigned(GameTestHelper helper) {
        // swept, tapered, rising by less than a block's reach, washed out, thinner at the tip
        WingDesign d = new WingDesign(List.of(new Station(0, 0, 2), new Station(3, 0.1875, 1.8125, 6, 0, null), new Station(6, 0.375, 1.625, 8, -3, B)), A, 2, false);
        // the quarter-chord line's sweep, straight all the way: from x 0.5 to 0.6875
        double sweep = 0.1875 / 6;
        WingDesign even = new WingDesign(List.of(new Station(0, 0, 2), new Station(6, 0.375, 1.625, 6, -3, B)), A, 2, false);
        Map<String, double[]> reference = null;
        for (BlockState state : FRAMES) {
            WingPanels.Snapshot s = snapshot(wing(2, -6, 5, state), Map.of()), after = laidOn(helper, s, even, state.toString());
            assertLaid(helper, after, even, sweep, p -> 0, state.toString());
            Map<String, double[]> surf = surfaces(helper, after, state.toString());
            for (Map.Entry<String, double[]> e : (reference == null ? surf : reference).entrySet()) {
                assertTrue(helper, close(surf.get(e.getKey())[0], e.getValue()[0], 1e-9) && close(surf.get(e.getKey())[1], e.getValue()[1], 1e-9),
                        state + ": the same surface at " + e.getKey());
            }
            reference = surf;
        }
        // read back by the strips: the bank, the angle, the blended thickness, on both halves
        WingPanels.Snapshot after = laidOn(helper, snapshot(wing(2, -6, 5, UP), Map.of()), d, "two segments");
        LiftingSystem system = strips(after);
        for (int k = 0; k < system.size(); k++) {
            Strip st = system.strip(k);
            double y = Math.abs(st.quarterChord().getZ());
            String what = "the strip at z " + st.quarterChord().getZ();
            assertTrue(helper, close(st.quarterChord().getY(), 0.5 + d.rise(y), 2e-3), what + ": height " + st.quarterChord().getY() + " for " + (0.5 + d.rise(y)));
            assertTrue(helper, close(Math.toDegrees(-Math.asin(st.chordDir().getY())), d.angleAt(y), 0.06), what + ": angle " + Math.toDegrees(-Math.asin(st.chordDir().getY())) + " for " + d.angleAt(y));
            double want = d.sectionAt(y).section(17).thickness();
            assertTrue(helper, close(st.section().thickness(), want, 0.012 * want), what + ": thickness " + st.section().thickness() + " for " + want);
            assertTrue(helper, close(bank(st), Math.toDegrees(Math.atan(d.slopeAt(y))), 0.6), what + ": bank " + bank(st));
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void stepsStayOrJoin(GameTestHelper helper) {
        // two columns a layer up each: 1 up in 2 out
        WingPanels.Snapshot s = snapshot(stepped(2, 0, 0, 1, 1, 2, 2), Map.of());
        WingDesignSampler.Levels levels = sample(s, asBuilt(s)).levels();
        assertTrue(helper, levels.root() == 0 && levels.stepped() && levels.steps().equals(new TreeMap<>(Map.ofEntries(
                Map.entry(-6, 2), Map.entry(-5, 2), Map.entry(-4, 1), Map.entry(-3, 1), Map.entry(-2, 0), Map.entry(-1, 0),
                Map.entry(0, 0), Map.entry(1, 0), Map.entry(2, 1), Map.entry(3, 1), Map.entry(4, 2), Map.entry(5, 2)))), "the steps: " + levels);
        double fit = levels.fit();
        assertTrue(helper, close(fit, Math.toDegrees(Math.atan(1 / 3.0)), 1e-6), "one dihedral through them: " + fit);
        // kept: the same angle again on top of every step
        WingDesign kept = dihedral(6, 2, 3, false), joined = dihedral(6, 2, fit, true);
        assertLaid(helper, laidOn(helper, s, kept, "kept"), kept, 0, p -> 0, "kept");
        // joined: one line, whichever layer a column is in
        WingPanels.Snapshot after = laidOn(helper, s, joined, "joined");
        assertLaid(helper, after, joined, 0, BlockPos::getY, "joined");
        LiftingSystem system = strips(after);
        for (int k = 0; k < system.size(); k++) {
            assertTrue(helper, close(bank(system.strip(k)), fit, 0.3), "banked as designed at z " + system.strip(k).quarterChord().getZ() + ": " + bank(system.strip(k)));
        }
        // smooth without steps is the same as not
        WingPanels.Snapshot flat = snapshot(wing(2, -6, 5, UP), Map.of());
        assertTrue(helper, sample(flat, dihedral(6, 2, 5, true)).designs().equals(sample(flat, dihedral(6, 2, 5, false)).designs())
                && !sample(flat, asBuilt(flat)).levels().stepped(), "no steps, nothing to join");
        // four treads of four columns, as wings are built: a line through the root still passes within reach of each
        WingPanels.Snapshot stairs = snapshot(stepped(1, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3), Map.of());
        double stairFit = sample(stairs, asBuilt(stairs)).levels().fit();
        WingDesignSampler.Result onStairs = sample(stairs, dihedral(16, 1, stairFit, true));
        assertTrue(helper, stairFit > 8 && stairFit < 14 && onStairs.count(Mark.INSIDE) == 32, "a staircase: " + stairFit + ", " + onStairs.count(Mark.HELD) + " held");
        // steps no one dihedral passes near
        assertTrue(helper, Double.isNaN(sample(snapshot(stepped(1, 0, 1, 2, 1, 0, 0), Map.of()), WingDesign.of(6, 0, 1, 0, 1)).levels().fit()), "no fit");
        // the common layer at the root is the root, whichever side is further down; anhedral steps count down
        WingDesignSampler.Levels down = sample(snapshot(stepped(1, 3, 3, 2, 2, 1, 1), Map.of()), WingDesign.of(6, 0, 1, 0, 1)).levels();
        assertTrue(helper, down.root() == 3 && down.steps().get(5) == -2 && close(down.fit(), -fit, 1e-9), "drooping: " + down);
        assertTrue(helper, levels.at(0.5, 0) == 0 && levels.at(2, 0) == 0 && levels.at(2.01, 0) == 1 && levels.at(-2, 0) == 0 && levels.at(-2.01, 0) == 1
                && levels.at(9, 0) == 2, "a line on a boundary belongs to the column inboard");
        helper.succeed();
    }

    /** With {@code joined} the wing's own columns lie on one line, and its other parts go with it, no strip far off the bank. */
    private static WingPanels.Snapshot joins(GameTestHelper helper, List<Placed> placed, double degrees, double most, String what) {
        WingPanels.Snapshot s = snapshot(placed, Map.of());
        WingDesign d = new WingDesign(asBuilt(s).stations(), A, 0, true);
        for (int k = 1; k < d.stations().size(); k++) {
            d = d.withDihedral(k, degrees, true);
        }
        WingPanels.Snapshot after = laidOn(helper, s, d, what);
        LiftingSystem system = strips(after);
        for (int k = 0; k < system.size(); k++) {
            assertTrue(helper, close(bank(system.strip(k)), degrees, most), what + ": the strip at " + system.strip(k).quarterChord() + " banks " + bank(system.strip(k)));
        }
        return after;
    }

    private static double middle(WingPanels.Snapshot s, BlockPos at, int i) {
        for (int k = 0; k < s.panels().size(); k++) {
            if (s.panels().get(k).rel().equals(at)) {
                double[] v = surfaceAt(s, k, i, 4);
                return at.getY() + (v[0] + v[1]) / 2;
            }
        }
        throw new IllegalArgumentException("no panel at " + at);
    }

    @GameTest(template = EMPTY)
    public static void flapsSlatsAndOverlapsGoWithTheirWing(GameTestHelper helper) {
        // a flap one layer down under part of its tail, a slat as deep one layer up over the root's nose: each keeps its step
        List<Placed> parts = new ArrayList<>(stepped(2, 0, 0, 0, 0, 0, 0));
        for (int z = -4; z <= 3; z++) {
            parts.add(new Placed(new BlockPos(1, -1, z), UP));
            parts.add(new Placed(new BlockPos(2, -1, z), UP));
            if (Math.abs(z + 0.5) < 2) {
                parts.add(new Placed(new BlockPos(-1, 1, z), UP));
                parts.add(new Placed(new BlockPos(0, 1, z), UP));
            }
        }
        WingPanels.Snapshot after = joins(helper, parts, 4, 0.6, "flap");
        double g = Math.tan(Math.toRadians(4));
        assertTrue(helper, close(middle(after, new BlockPos(0, 0, 2), 4), 0.5 + 2.5 * g, 2 * RAW)
                && close(middle(after, new BlockPos(1, -1, 2), 4), -0.5 + 2.5 * g, 2 * RAW)
                && close(middle(after, new BlockPos(-1, 1, 1), 4), 1.5 + 1.5 * g, 2 * RAW), "the flap a layer under the wing, the slat a layer over it: "
                + middle(after, new BlockPos(1, -1, 2), 4) + ", " + middle(after, new BlockPos(-1, 1, 1), 4));
        // a cut-out: the wing's middle column shorter, the flap filling it from below; the wing's layer stays its own
        List<Placed> cut = new ArrayList<>(stepped(2, 0, 0, 0, 0, 0, 0));
        for (int z = -6; z <= 5; z++) {
            cut.add(new Placed(new BlockPos(2, Math.abs(z + 0.5) < 2 ? -1 : 0, z), UP));
        }
        joins(helper, cut, 4, 1.2, "cut-out");
        // steps that overlap for a column: both runs there lie on the line, each in its own layer
        List<Placed> overlapped = new ArrayList<>(stepped(1, 0, 0, 0, 1, 1, 1));
        for (int z : new int[] {2, -3}) {
            overlapped.add(new Placed(new BlockPos(1, 1, z), UP));
        }
        for (int z : new int[] {3, 4, 5, -4, -5, -6}) {
            overlapped.add(new Placed(new BlockPos(1, 1, z), UP));
        }
        WingPanels.Snapshot over = joins(helper, overlapped, 12, 1.5, "overlap");
        double t = Math.tan(Math.toRadians(12));
        assertTrue(helper, close(middle(over, new BlockPos(0, 0, 2), 4), 0.5 + 2.5 * t, 2 * RAW) && close(middle(over, new BlockPos(1, 1, 2), 4), 0.5 + 2.5 * t, 2 * RAW),
                "both layers on one line where they overlap: " + middle(over, new BlockPos(1, 1, 2), 4));
        // a centre section raised over the fuselage: the root is the raised one, the wing steps down from it
        WingPanels.Snapshot raised = snapshot(stepped(1, 1, 0, 0, 0, 0, 0), Map.of());
        WingDesignSampler.Levels levels = sample(raised, asBuilt(raised)).levels();
        assertTrue(helper, levels.root() == 1 && levels.steps().get(3) == -1 && levels.steps().get(0) == 0, "a raised centre: " + levels);
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theLineIsHeldWhereItLeavesTheBlocks(GameTestHelper helper) {
        // 15 degrees rise 1.6 blocks over 6: past the panels' reach of one block up
        WingPanels.Snapshot s = snapshot(wing(1, -6, 5, UP), Map.of());
        WingDesign steep = dihedral(6, 1, 15, false);
        WingDesignSampler.Result r = sample(s, steep);
        assertTrue(helper, r.refusal() == null && r.heightsKept() == 0 && r.designs().size() == 12, "laid all the same");
        WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
        double g = Math.tan(Math.toRadians(15)), highest = 0;
        for (int k = 0; k < 12; k++) {
            int z = after.panels().get(k).rel().getZ();
            double outer = Math.abs(z + 0.5) + 0.5;
            double top = 1.5 - surfaceTop(after, k), want = 0.5 + (Math.abs(z + 0.5)) * g;
            boolean reaches = 0.5 + outer * g + 0.063 < 1.5;
            assertTrue(helper, (r.marks()[k] == Mark.INSIDE) == reaches && top >= 0, "marked where held short, at z " + z + ": " + r.marks()[k]);
            if (reaches) {
                assertTrue(helper, close(middle(after, new BlockPos(0, 0, z), 0), want, 2 * RAW), "on the line at z " + z);
            }
            highest = Math.max(highest, surfaceTop(after, k));
        }
        assertTrue(helper, close(highest, 1.5, 2 * RAW), "the tip as high as it goes: " + highest);
        // anhedral, facing down
        WingPanels.Snapshot sd = snapshot(wing(1, -6, 5, FRAMES[3]), Map.of());
        WingDesignSampler.Result rd = sample(sd, steep.withDihedral(1, -15, false));
        assertTrue(helper, rd.refusal() == null && rd.marks()[0] == Mark.HELD && rd.marks()[5] == Mark.INSIDE, "drooping the same: " + rd.marks()[0]);
        // a run that keeps its heights beside a lifted one would stand a step off it: refused, and why
        List<Placed> high = new ArrayList<>(wing(1, -6, 5, UP));
        high.set(1, new Placed(new BlockPos(0, 0, -5), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), AeroPanelLayer.ZERO.toBuilder().upper(4, 4, 8000).build())));
        WingPanels.Snapshot hs = snapshot(high, Map.of());
        WingDesignSampler.Result torn = sample(hs, dihedral(6, 1, 4, false));
        assertTrue(helper, torn.refusal() != null && torn.refusal().startsWith("1 panels") && torn.designs().isEmpty() && torn.levels() != null, "torn: " + torn.refusal());
        WingDesignSampler.Result level = sample(hs, dihedral(6, 1, 0, false));
        assertTrue(helper, level.refusal() == null && level.heightsKept() == 1, "level, it stays beside the rest as before");
        assertTrue(helper, sample(hs, dihedral(6, 1, 1, false)).refusal() == null, "within an eighth of a block it may");
        // the outermost columns outside the design, raised by hand to where the line gets (facing down too), or not
        double at5 = 5 * Math.tan(Math.toRadians(4));
        for (int f : new int[] {0, 3}) {
            for (double raised : new double[] {0, at5}) {
                AeroPanelLayer.Builder hand = AeroPanelLayer.ZERO.toBuilder();
                int raw = (int) Math.round((FRAMES[f].getValue(io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock.FACING) == Direction.DOWN ? -raised : raised) * AeroPanelShape.SCALE);
                for (int i = 0; i <= 8; i++) {
                    for (int j = 0; j <= 8; j++) {
                        hand.upper(i, j, raw).lower(i, j, raw);
                    }
                }
                List<Placed> ends = new ArrayList<>();
                for (Placed p : wing(1, -6, 5, FRAMES[f])) {
                    ends.add(p.pos().getZ() == -6 || p.pos().getZ() == 5 ? new Placed(p.pos(), p.state(), new AeroPanelData(AeroPanelData.DEFAULT.design(), hand.build())) : p);
                }
                WingPanels.Snapshot es = snapshot(ends, Map.of());
                assertTrue(helper, (sample(es, dihedral(4, 1, 4, false)).refusal() == null) == (raised > 0), "frame " + f + ", raised " + raised + ": the step is what counts");
                assertTrue(helper, sample(es, dihedral(4, 1, 0, false)).refusal() == null, "frame " + f + ", raised " + raised + ": beside a level wing hand edits are the player's");
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aWingMayNotTear(GameTestHelper helper) {
        // laid with dihedral, then designed shorter and level: the ends left outside still stand where they were lifted to
        WingPanels.Snapshot s = snapshot(wing(2, -6, 5, UP), Map.of());
        WingPanels.Snapshot lifted = laidOn(helper, s, dihedral(6, 2, 8, true), "lifted");
        for (double degrees : new double[] {0, 1}) {
            WingDesignSampler.Result r = sample(lifted, dihedral(4, 2, degrees, true));
            assertTrue(helper, r.refusal() != null && r.refusal().startsWith("4 panels keep"), "back to " + degrees + " degrees beside lifted ends: " + r.refusal());
        }
        assertTrue(helper, sample(lifted, dihedral(4, 2, 8, true)).refusal() == null, "the same dihedral, the ends stay in line");
        // a deep cambered section stands off the block's middle by its camber alone: shorter and level it doesn't tear
        WingPanels.Snapshot cs = snapshot(wing(6, -6, 5, UP), Map.of());
        WingPanels.Snapshot cambered = laidOn(helper, cs, dihedral(6, 6, 0, true).withSection(Airfoil.naca("4415"), 0), "cambered");
        for (double degrees : new double[] {0, 0.5}) {
            assertTrue(helper, sample(cambered, dihedral(4, 6, degrees, true).withSection(Airfoil.naca("4415"), 0)).refusal() == null, "a level cambered wing at " + degrees);
        }
        // the ends touch the rest only corner to corner, in 45-degree stairs
        List<Placed> stairs = new ArrayList<>();
        for (int c = 0; c < 6; c++) {
            stairs.add(new Placed(new BlockPos(c, 0, c), UP));
            stairs.add(new Placed(new BlockPos(c, 0, -1 - c), UP));
        }
        WingDesignSampler.Result corner = sample(snapshot(stairs, Map.of()), new WingDesign(List.of(new Station(0, 0, 1), new Station(4, 4, 5, 8, 0, null)), A, 0, true));
        assertTrue(helper, corner.refusal() != null && corner.refusal().startsWith("2 panels keep"), "torn at a corner: " + corner.refusal());
        // no height has room for the section toward the tips: says so
        WingPanels.Snapshot deep = snapshot(wing(8, -8, 7, UP), Map.of());
        WingDesignSampler.Result full = sample(deep, new WingDesign(List.of(new Station(0, 0, 8), new Station(8, 0, 8, 3, -8, null)), A, -5, false));
        assertTrue(helper, full.refusal() != null && full.refusal().contains("no room for the section"), "too deep: " + full.refusal());
        // a closed trailing edge right at the top of the limits, inside the next run's chord at a taper step
        List<Placed> taper = new ArrayList<>(wing(2, -6, 5, UP));
        taper.removeIf(p -> p.pos().getX() == 1 && (p.pos().getZ() == -6 || p.pos().getZ() == 5));
        WingPanels.Snapshot ts = snapshot(taper, Map.of());
        for (Airfoil a : List.of(A, Airfoil.tryOf(A.camber(), A.thickness(), A.nose(), 0))) {
            WingDesign d = new WingDesign(asBuilt(ts).stations(), a, 0, true).withAngle(asBuilt(ts).stations().size() - 1, -10, false).withDihedralChanged(12);
            WingDesignSampler.Result r = sample(ts, d);
            assertTrue(helper, r.refusal() == null && r.heightsKept() == 0, "at the limit with a tail of " + a.tail() + ": " + r.refusal());
            assertWhole(helper, WingDesignSampler.applied(ts, r), "at the limit");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aStepOverAFlapIsStillAStep(GameTestHelper helper) {
        // the wing steps up over its own outer flap, which lies in the inner wing's layer; upside down, a slat over a step down
        for (int up : new int[] {1, -1}) {
            for (int flap : new int[] {1, 2}) {
                for (boolean inner : new boolean[] {false, true}) {
                    List<Placed> parts = new ArrayList<>();
                    for (Placed p : wing(3, -6, 5, UP)) {
                        boolean out = Math.abs(p.pos().getZ() + 0.5) > 3;
                        parts.add(new Placed(p.pos().above(out ? up : 0), UP));
                        // {x, layer} of the flap or slat: behind the wing, or before it, over its edge or not
                        for (int n = 0; n < flap && p.pos().getX() == 0 && (out || inner); n++) {
                            int x = up > 0 ? 3 - n : n - 1;
                            parts.add(new Placed(new BlockPos(x, (out ? up : 0) - up, p.pos().getZ()), UP));
                        }
                    }
                    WingPanels.Snapshot s = snapshot(parts, Map.of());
                    String what = "up " + up + ", flap " + flap + ", inner " + inner;
                    WingDesignSampler.Levels levels = sample(s, asBuilt(s)).levels();
                    assertTrue(helper, levels.stepped() && levels.steps().get(3) == up && levels.steps().get(5) == up && levels.steps().get(-6) == up
                            && levels.steps().get(2) == 0 && close(levels.fit(), up * 9.46, 0.05), what + ": " + levels);
                    WingPanels.Snapshot after = laidOn(helper, s, new WingDesign(asBuilt(s).stations(), A, 0, true).withDihedralChanged(3 * up), what);
                    double in = middle(after, new BlockPos(1, 0, 2), 4), out = middle(after, new BlockPos(1, up, 3), 4);
                    assertTrue(helper, close(out - in, up * Math.tan(Math.toRadians(3)), 3 * RAW), what + ": joined at the step: " + in + ", " + out);
                }
            }
        }
        // half as deep outside, a flap as deep as that behind it in the inner wing's layer: the leading edge tells
        List<Placed> halved = new ArrayList<>();
        for (Placed p : wing(4, -6, 5, UP)) {
            boolean raised = Math.abs(p.pos().getZ() + 0.5) > 3 && p.pos().getX() < 2;
            halved.add(new Placed(p.pos().above(raised ? 1 : 0), UP));
        }
        WingPanels.Snapshot hs = snapshot(halved, Map.of());
        assertTrue(helper, sample(hs, asBuilt(hs)).levels().steps().get(5) == 1, "a taper step over a flap: " + sample(hs, asBuilt(hs)).levels());
        // stepping down and back behind a slat that keeps the inner wing's layer and leading edge: the longer run tells
        List<Placed> slatted = new ArrayList<>();
        for (Placed p : wing(4, -6, 5, UP)) {
            slatted.add(new Placed(p.pos().above(Math.abs(p.pos().getZ() + 0.5) > 3 && p.pos().getX() > 0 ? 0 : 1), UP));
        }
        WingPanels.Snapshot ss = snapshot(slatted, Map.of());
        assertTrue(helper, sample(ss, asBuilt(ss)).levels().steps().get(5) == -1, "a step down behind a slat: " + sample(ss, asBuilt(ss)).levels());
        // half as deep outside with the trailing edge straight, a slat as deep as that a block ahead: both ends tell
        List<Placed> ahead = new ArrayList<>();
        for (Placed p : wing(4, -6, 5, UP)) {
            boolean out = Math.abs(p.pos().getZ() + 0.5) > 3;
            ahead.add(!out ? p : new Placed(p.pos().getX() > 1 ? p.pos().above() : p.pos().west(), UP));
        }
        WingPanels.Snapshot as = snapshot(ahead, Map.of());
        assertTrue(helper, sample(as, asBuilt(as)).levels().steps().get(5) == 1, "a taper step behind a slat: " + sample(as, asBuilt(as)).levels());
        // swept wings: the slats or flaps of the next column lie nearer to a column's chord than the wing itself does
        for (int sweep : new int[] {1, -1}) {
            for (int step : new int[] {0, 1, -1}) {
                for (int device : new int[] {1, -1}) { // slats a layer up, flaps a layer down
                    List<Placed> parts = new ArrayList<>();
                    for (Placed p : wing(3, -6, 5, UP)) {
                        int n = p.pos().getZ() < 0 ? -1 - p.pos().getZ() : p.pos().getZ(), at = n * sweep, y = n > 2 ? step : 0;
                        parts.add(new Placed(p.pos().offset(at, y, 0), UP));
                        if (p.pos().getX() < 2) {
                            parts.add(new Placed(new BlockPos(at + (device > 0 ? p.pos().getX() - 1 : 2 + p.pos().getX()), y + device, p.pos().getZ()), UP));
                        }
                    }
                    WingPanels.Snapshot s = snapshot(parts, Map.of());
                    String what = "sweep " + sweep + ", step " + step + ", device " + device;
                    WingDesignSampler.Levels levels = sample(s, asBuilt(s)).levels();
                    assertTrue(helper, levels.stepped() == (step != 0) && levels.steps().get(1) == 0 && levels.steps().get(5) == step && levels.steps().get(-4) == step
                            && close(levels.fit(), step * 9.46, 0.05), what + ": " + levels);
                }
            }
        }
        helper.succeed();
    }

    /** A wing of these chords by column (root first), its leading edges {@code firsts}, with a flap a layer {@code over}, its nose {@code under} blocks under the tail. */
    private static List<Placed> flapped(int[] chords, int[] firsts, int deep, int from, int over, int under) {
        List<Placed> parts = new ArrayList<>();
        for (int n = 0; n < chords.length; n++) {
            for (int z : new int[] {n, -1 - n}) {
                for (int x = 0; x < chords[n]; x++) {
                    parts.add(new Placed(new BlockPos(firsts[n] + x, 0, z), UP));
                }
                for (int x = chords[n] - under; n >= from && x < chords[n] - under + deep; x++) {
                    parts.add(new Placed(new BlockPos(firsts[n] + x, over, z), UP));
                }
            }
        }
        return parts;
    }

    /** Both halves alike, each column {first, end, the other surface's layer, first, end}, both {@code up} higher from column {@code from} on. */
    private static List<Placed> columns(int[][] half, int up, int from) {
        List<Placed> parts = new ArrayList<>();
        for (int n = 0; n < half.length; n++) {
            int[] c = half[n];
            for (int z : new int[] {n, -1 - n}) {
                for (int x = c[0]; x < c[1]; x++) {
                    parts.add(new Placed(new BlockPos(x, n < from ? 0 : up, z), UP));
                }
                for (int x = c[3]; x < c[4]; x++) {
                    parts.add(new Placed(new BlockPos(x, c[2] + (n < from ? 0 : up), z), UP));
                }
            }
        }
        return parts;
    }

    @GameTest(template = EMPTY)
    public static void aFlapDeeperThanTheTipIsStillAFlap(GameTestHelper helper) {
        int read = 0;
        for (int[] chords : new int[][] {{3, 3, 2, 2, 1, 1}, {2, 2, 2, 1, 1, 1}, {3, 2, 1, 1, 1, 1}, {2, 2, 1, 1}}) {
            for (int taper = 0; taper < 3; taper++) { // the leading edge straight, the middle, the trailing edge
                int[] firsts = new int[chords.length];
                for (int n = 0; n < chords.length; n++) {
                    firsts[n] = taper * (chords[0] - chords[n]) / 2;
                }
                for (int deep : new int[] {2, 3}) {
                    for (int from : new int[] {0, 1, chords.length / 2}) {
                        for (int over : new int[] {1, -1}) {
                            WingPanels.Snapshot s = snapshot(flapped(chords, firsts, deep, from, over, 0), Map.of());
                            WingDesignSampler.Result r = sample(s, asBuilt(s));
                            // as deep at the root too, only a straight leading edge tells them apart, and deeper nothing does; or the
                            // flap is a surface of its own
                            if (from == 0 && deep >= chords[0] + (taper == 0 ? 1 : 0) || java.util.Arrays.asList(r.marks()).contains(null)) {
                                continue;
                            }
                            read++;
                            assertTrue(helper, !r.levels().stepped() && r.levels().root() == 0, "chords " + java.util.Arrays.toString(chords)
                                    + ", taper " + taper + ", a flap of " + deep + " from " + from + ", layer " + over + ": " + r.levels());
                        }
                    }
                }
            }
        }
        assertTrue(helper, read == 80, "wings read with their flap: " + read);
        // a flap half under the wing: going over to it leaves the wing, which carries on, and joins the flap part-way along
        List<List<Placed>> wings = new ArrayList<>(List.of(flapped(new int[] {3, 2, 2, 1}, new int[4], 2, 2, 1, 1)));
        // swept, as deep all along: the one in front
        wings.add(flapped(new int[] {2, 2, 2, 2}, new int[] {0, 1, 2, 3}, 2, 0, -1, 0));
        // a slat as deep as the wing, on one half to the tip: which one is the wing there, the other half tells
        List<Placed> slat = new ArrayList<>(wing(2, -4, 3, UP));
        for (int z = -4; z < 2; z++) {
            slat.add(new Placed(new BlockPos(-1, 1, z), UP));
            slat.add(new Placed(new BlockPos(0, 1, z), UP));
        }
        wings.add(slat);
        // ordinary wings with a step of sweep, some taper or a cut-out, each with a flap or slat it was once misread for:
        // {the wing's first and last, the other's layer, first and last} a column
        for (int[][] half : new int[][][] {
                {{0, 3, 1, -1, 1}, {0, 3, 1, -1, 1}, {0, 3, 1, -1, 1}, {1, 4, 1, 0, 2}, {1, 4, 1, 0, 2}, {1, 4, 1, 0, 2}},
                {{0, 2, 1, -1, 0}, {0, 2, 1, -1, 0}, {0, 2, 1, -1, 0}, {1, 3, 1, 0, 1}, {1, 3, 1, 0, 1}, {1, 3, 1, 0, 1}},
                {{0, 5, 0, 0, 0}, {0, 5, -1, 0, 1}, {0, 4, -1, 0, 1}, {0, 4, -1, 0, 1}, {0, 3, -1, 0, 1}, {0, 3, -1, 0, 1}, {0, 2, -1, 0, 1}, {0, 2, -1, 0, 1}},
                {{0, 4, 0, 0, 0}, {0, 4, -1, 3, 4}, {2, 5, -1, 4, 5}, {2, 5, -1, 4, 5}, {3, 5, -1, 4, 5}, {3, 5, -1, 4, 5}},
                {{1, 2, 0, 0, 0}, {0, 2, 1, 1, 2}, {0, 2, 1, 1, 2}, {0, 2, 1, 1, 2}, {0, 2, 1, 1, 2}}}) {
            wings.add(columns(half, 0, half.length));
        }
        // the wing a layer up from its fourth column on, its slat with it
        List<Placed> stepped = columns(new int[][] {{0, 4, -1, -1, 1}, {0, 4, -1, -1, 1}, {0, 4, -1, -1, 1}, {1, 5, -1, 0, 2}, {1, 5, -1, 0, 2}, {1, 5, -1, 0, 2}}, 1, 3);
        wings.add(stepped);
        for (List<Placed> parts : wings) {
            for (boolean mirrored : new boolean[] {false, true}) { // the other way round it is the same wing
                WingPanels.Snapshot s = snapshot(!mirrored ? parts : parts.stream().map(q -> new Placed(new BlockPos(q.pos().getX(), q.pos().getY(),
                        -1 - q.pos().getZ()), q.state())).toList(), Map.of());
                WingDesignSampler.Result r = sample(s, asBuilt(s));
                boolean as = r.levels().steps().entrySet().stream().allMatch(e -> e.getValue() == (parts == stepped && Math.abs(e.getKey() + 0.5) > 3 ? 1 : 0));
                assertTrue(helper, !java.util.Arrays.asList(r.marks()).contains(null) && as && r.levels().root() == 0,
                        "wing " + wings.indexOf(parts) + (mirrored ? ", mirrored: " : ": ") + r.levels());
            }
        }
        // joined, the tip and its deeper flap rise together, each in its own layer
        WingPanels.Snapshot after = joins(helper, flapped(new int[] {3, 3, 2, 2, 1, 1}, new int[6], 2, 2, -1, 0), 4, 1.2, "a deeper flap");
        double g = Math.tan(Math.toRadians(4));
        double wing = middle(after, new BlockPos(0, 0, 4), 4), flap = middle(after, new BlockPos(1, -1, 4), 4);
        assertTrue(helper, close(wing, 0.5 + 4.5 * g, 2 * RAW) && close(flap, -0.5 + 4.5 * g, 2 * RAW), "the tip and its flap: " + wing + ", " + flap);
        helper.succeed();
    }

    /** {the layer, the first, the end} of each run in each column out from the root, the wing's own first, "-" for a gap: "0,0,2 1,1,2|-|0,0,2". */
    private static int[][][] runs(String half) {
        return java.util.Arrays.stream(half.split("\\|")).map(column -> java.util.Arrays.stream(column.split(" ")).filter(run -> !run.equals("-"))
                .map(run -> java.util.Arrays.stream(run.split(",")).mapToInt(Integer::parseInt).toArray()).toArray(int[][]::new)).toArray(int[][][]::new);
    }

    // Small wings that would each be misread without one part of what makes a way out along the span one wing.
    @GameTest(template = EMPTY)
    public static void theWingIsTheWayOutMostLikeOneWing(GameTestHelper helper) {
        for (String[] wing : new String[][] {
                {"the whole way counts", "0,0,1|0,0,1|0,1,2|0,1,2 -1,2,3|0,2,3 -1,3,4"},
                {"the longest run", "0,0,2|0,0,2 1,1,2|0,0,2 1,1,2|-1,0,2 0,1,2|-1,0,2 0,1,2|-1,0,2 0,1,2"},
                {"edges near the last ones", "0,0,1|0,1,2|0,1,2 -1,-1,1|0,2,3 -1,0,2"},
                {"no bend", "0,0,1|0,1,2 -1,2,4|0,2,3 -1,3,5|0,3,4 -1,4,6|-1,4,5"},
                {"leaving what goes on", "0,0,2|0,0,2|0,0,2 1,-1,0|0,0,2 1,-1,0|0,1,3 1,0,1"},
                {"joining what is there", "0,0,3 -1,-2,0|0,1,4 -1,-1,1|0,1,3 -1,-1,1|0,1,3 -1,-1,1|0,1,2 -1,-1,1|0,2,3 -1,0,2"},
                {"the better way to each run", "0,0,1|0,1,2 -1,0,1|0,2,3 -1,1,2|0,3,4"},
                {"staying on one surface is free", "0,0,1|0,0,1|0,1,2|1,1,2 2,1,2|1,1,2 2,1,2|1,1,2"},
                {"the leading edge before the trailing one", "0,0,3|0,0,3 1,2,3|0,1,3 1,2,3|1,1,3 2,2,3"},
                {"the layer", "0,0,1|0,1,2|0,2,3 -1,1,2|0,3,4 -1,2,3"},
                {"both halves", "0,0,2 1,-1,1|0,0,2 1,-1,1|0,0,2 1,-1,1", "0,0,2 1,-1,1|0,0,2|0,0,2"},
                {"a slat under a step carries nothing on", "0,0,2 -1,0,1|0,0,2 -1,0,1|0,0,2 -1,0,1|1,0,2 0,0,1|1,0,2 0,0,1|1,0,2 0,0,1|2,0,2 1,0,1|2,0,2 1,0,1|2,0,2 1,0,1"},
                {"nor one before the nose", "0,0,2 -1,-1,0|0,0,2 -1,-1,0|0,0,2 -1,-1,0|1,0,2 0,-1,0|1,0,2 0,-1,0|1,0,2 0,-1,0"},
                {"swept past a nacelle", "0,0,3 1,-1,1|0,0,3 1,-1,1|-|0,1,4 1,0,2|0,1,4 1,0,2|0,1,4 1,0,2"},
                {"swept past a wide one, slats outside", "0,0,4|0,0,4|-|-|-|0,2,6 1,0,2|0,2,6 1,0,2|0,2,6 1,0,2"},
                {"as deep past a gap as before it", "0,0,2|0,0,2|-|-|-|0,1,3 -1,0,1"},
                {"as swept past a gap as before it", "0,0,3|-|0,0,2 -1,0,1|-1,0,2 -2,0,1"},
                {"the longest at the root", "0,0,3 -1,2,4|0,2,3 -1,2,4|0,2,3 -1,2,4"},
                {"one run in a root column", "0,0,2|0,0,2|0,0,2|0,0,2", "0,0,2 1,0,2|1,0,2|1,0,2|1,0,2"}}) {
            boolean odd = wing.length > 2; // the halves differ, one root column between them
            int[][][] high = runs(wing[1]), low = runs(wing[wing.length - 1]);
            for (boolean mirrored : new boolean[] {false, true}) {
                List<Placed> parts = new ArrayList<>();
                Map<Integer, Integer> want = new java.util.HashMap<>();
                for (int n = 0; n < high.length; n++) {
                    for (int half = odd && n == 0 ? 1 : 0; half < 2; half++) {
                        int out = half == 0 ? n : odd ? -n : -1 - n, z = mirrored ? -1 - out : out;
                        int[][] column = half == 0 ? high[n] : low[n];
                        if (column.length > 0) {
                            want.put(z, column[0][0]);
                        }
                        for (int[] run : column) {
                            for (int x = run[1]; x < run[2]; x++) {
                                parts.add(new Placed(new BlockPos(x, run[0], z), UP));
                            }
                        }
                    }
                }
                WingPanels.Snapshot s = snapshot(parts, Map.of());
                WingDesignSampler.Result r = sample(s, asBuilt(s));
                assertTrue(helper, !java.util.Arrays.asList(r.marks()).contains(null) && r.levels().root() == 0 && r.levels().steps().equals(want),
                        wing[0] + (mirrored ? ", mirrored: " : ": ") + r.levels() + " for " + want);
            }
        }
        helper.succeed();
    }

    private static double surfaceTop(WingPanels.Snapshot s, int k) {
        double top = 0;
        for (int i = 0; i <= 8; i++) {
            for (int j = 0; j <= 8; j++) {
                top = Math.max(top, surfaceAt(s, k, i, j)[0]);
            }
        }
        return top;
    }

    @GameTest(template = EMPTY)
    public static void theFiguresFollowTheSpan(GameTestHelper helper) {
        WingPanels.Snapshot s = snapshot(wing(1, -4, 3, UP), Map.of());
        WingAssembly.Air air = new WingAssembly.Air(0.2, 11, 0.09);
        double[] roll = new double[3];
        for (int k = 0; k < 3; k++) {
            WingPanels.Snapshot after = laidOn(helper, s, dihedral(4, 1, 6 * (k - 1), true), "dihedral " + k);
            roll[k] = WingAssembly.fly(WingAssembly.build(after.panels(), Direction.EAST), 0, null, BodyDrag.NONE, air).rollPerSideslip();
        }
        assertTrue(helper, close(roll[1], 0, 1e-4) && roll[2] < -0.0012 && roll[2] > -0.002 && close(roll[0], -roll[2], 2e-4), "roll in sideslip: " + java.util.Arrays.toString(roll));
        WingDesign washed = new WingDesign(List.of(new Station(0, 0, 1), new Station(4, 0, 1, 0, -4, null)), A, 0, false);
        double zero = Math.toDegrees(WingAssembly.build(laidOn(helper, s, washed, "washout").panels(), Direction.EAST).figures().zeroLiftAngle());
        assertTrue(helper, close(zero, 1.83, 0.06), "4 degrees of washout lift the zero-lift angle: " + zero);
        // where the chord steps, turning the whole wing only shifts its angles: its leading edge, its middle or its trailing
        // edge straight
        for (int[] w : new int[][] {{4, 2, 0}, {4, 2, 1}, {4, 2, 2}, {3, 2, 0}, {3, 2, 1}}) {
            assertTurnsAsOne(helper, java.util.Arrays.toString(w), wing(w[0], -6, 5, UP).stream()
                    .filter(p -> Math.abs(p.pos().getZ() + 0.5) < 3 || p.pos().getX() >= w[2] && p.pos().getX() < w[2] + w[1]).toList());
        }
        // and where a flap or a slat behind a slot meets the deeper wing beside it in one corner
        for (String columns : new String[] {"####,####,###.#,###.#,###.#,###", "####,####,###.#,###.#", ".####,.####,#.###,#.###,#.###,..###"}) {
            String[] c = columns.split(",");
            List<Placed> parts = new ArrayList<>();
            for (int n = 0; n < c.length; n++) {
                for (int x = 0; x < c[n].length(); x++) {
                    if (c[n].charAt(x) == '#') {
                        parts.add(new Placed(new BlockPos(x, 0, n), UP));
                        parts.add(new Placed(new BlockPos(x, 0, -1 - n), UP));
                    }
                }
            }
            assertTurnsAsOne(helper, columns, parts);
        }
        // a picked surface's own: a level wing with a tail of dihedral behind
        List<Placed> craft = new ArrayList<>(wing(1, -4, 3, UP));
        wing(1, -2, 1, UP).forEach(p -> craft.add(new Placed(p.pos().offset(6, 0, 0), UP)));
        WingPanels.Snapshot both = snapshot(craft, Map.of());
        BlockPos tail = new BlockPos(6, 0, 0);
        WingAssembly.Layout layout = WingAssembly.layout(both.panels(), Direction.EAST);
        WingPanels.Snapshot after = WingDesignSampler.applied(both, WingDesignSampler.sample(both,
                layout.withReference(WingAssembly.surfaceWing(layout, both.panels(), tail)), dihedral(2, 1, 12, true)));
        double wingRoll = WingAssembly.fly(WingAssembly.build(after.panels(), Direction.EAST), 0, null, BodyDrag.NONE, air).rollPerSideslip();
        double tailRoll = WingAssembly.fly(WingAssembly.build(after, Direction.EAST, tail, false), 0, null, BodyDrag.NONE, air).rollPerSideslip();
        assertTrue(helper, close(wingRoll, 0, 1e-4) && tailRoll < -0.0005, "the tail's own roll: " + tailRoll + ", the wing's " + wingRoll);
        assertTrue(helper, Double.isNaN(WingAssembly.fly(WingAssembly.build(List.of(), Direction.EAST), 0, null, BodyDrag.NONE, air).rollPerSideslip()), "no wing, no figure");
        helper.succeed();
    }

    // Laid at any incidence a wing keeps its span efficiency and lift slope, and its stall only shifts by it.
    private static void assertTurnsAsOne(GameTestHelper helper, String name, List<Placed> parts) {
        WingPanels.Snapshot s = snapshot(parts, Map.of());
        WingFigures level = null;
        for (double incidence : new double[] {0, 5, 10, -5}) {
            WingFigures f = WingAssembly.build(laidOn(helper, s, asBuilt(s).withSection(Airfoil.naca("2412"), incidence), name).panels(), Direction.EAST).figures();
            level = level == null ? f : level;
            String what = name + " at " + incidence + ": ";
            assertTrue(helper, close(f.spanEfficiency(), level.spanEfficiency(), 0.005) && f.spanEfficiency() > 0.98, what + "span efficiency " + f.spanEfficiency());
            assertTrue(helper, close(f.liftSlope() / level.liftSlope(), 1, 0.015), what + "lift slope " + f.liftSlope());
            double stall = Math.toDegrees(f.stallAngle() - level.stallAngle()) + incidence;
            assertTrue(helper, close(stall, 0, 0.45), what + "the stall is off by " + stall);
        }
    }

    // ---- Apply ---------------------------------------------------------------------------------------------------

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void applyLaysTheSpanOnTheGroundAndOnACraft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // on the ground: steps joined, one undoable step, the sheet keeps the design
        BlockPos base = new BlockPos(8, 230, 4); // above the other tests' wings, beyond any gathering reach
        List<BlockPos> wing = new ArrayList<>();
        int[] layers = {2, 1, 1, 0, 0, 1, 1, 2};
        for (int z = 0; z < 8; z++) {
            place(helper, base.offset(0, layers[z], z), UP);
            wing.add(helper.absolutePos(base.offset(0, layers[z], z)));
        }
        BlockPos support = wing.get(3);
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(diagram);
        ServerPlayer player = player(helper, support);
        Map<BlockPos, AeroPanelData> before = new HashMap<>();
        for (BlockPos p : wing) {
            before.put(p, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData());
        }
        WingPanels.Snapshot snapshot = WingPanels.gather(level, support);
        WingAssembly.Layout layout = WingAssembly.layout(snapshot.panels(), WingAssembly.defaultWake(snapshot.panels()));
        double fit = WingDesignSampler.sample(snapshot, layout, WingDesignSampler.asBuilt(snapshot, layout)).levels().fit();
        assertTrue(helper, fit > 20 && fit < 35, "one dihedral through the steps: " + fit);
        WingDesign d = new WingDesign(List.of(new Station(0, 0, 1), new Station(4, 0, 1, fit, -2, B)), A, 2, true);
        assertApplied(helper, level, snapshot, layout, d, design(player, diagram, d, true, 0));
        assertTrue(helper, AeroPanelSharing.mismatches(level, wing).isEmpty() && d.equals(diagram.design()), "shared points agree, the sheet keeps it");
        helper.runAfterDelay(12, () -> {
            WingDiagramNetwork.Outcome undone = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(diagram.getId(), false));
            assertTrue(helper, undone.done(), "undo: " + undone.message());
            for (BlockPos p : wing) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(before.get(p)), "undone in one step");
            }
        });
        // on a craft
        BlockPos low = new BlockPos(4, 2, 4);
        List<BlockPos> blocks = new ArrayList<>();
        for (int z = 0; z < 4; z++) {
            place(helper, low.offset(0, 0, z), UP);
            blocks.add(helper.absolutePos(low.offset(0, 0, z)));
        }
        BlockPos first = blocks.getFirst(), last = blocks.getLast();
        WingDiagramEntity sheet = new WingDiagramEntity(level, blocks.get(1).above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(sheet);
        ServerPlayer rider = player(helper, blocks.get(1));
        dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(level, first, blocks,
                new dev.ryanhcode.sable.companion.math.BoundingBox3i(first.getX(), first.getY(), first.getZ(), last.getX(), last.getY(), last.getZ()));
        helper.runAfterDelay(6, () -> {
            WingPanels.Snapshot s = WingPanels.gather(level, sheet.getPos().below());
            assertTrue(helper, s.onCraft() && s.panels().size() == 4, "the wing on the craft: " + s.panels().size());
            int turns = WingDiagramEntity.craftTurns(level, sheet.getPos());
            Direction wake = WingAssembly.turned(WingAssembly.defaultWake(s.panels()), turns);
            WingAssembly.Layout on = WingAssembly.layout(s.panels(), wake);
            WingDesign c = new WingDesign(List.of(new Station(0, 0, 1), new Station(2, 0, 1, 10, -3, B)), A, 1, true);
            assertApplied(helper, level, s, on, c, design(rider, sheet, c, true, turns));
            double roll = WingAssembly.fly(WingAssembly.build(WingPanels.gather(level, sheet.getPos().below()).panels(), wake), 0, null, BodyDrag.NONE,
                    new WingAssembly.Air(0.2, 11, 0.09)).rollPerSideslip();
            assertTrue(helper, roll < -0.001, "the craft's wing rolls out of a sideslip: " + roll);
        });
        helper.runAfterDelay(30, helper::succeed);
    }

    private static void assertApplied(GameTestHelper helper, ServerLevel level, WingPanels.Snapshot s, WingAssembly.Layout layout, WingDesign d,
                                      WingDiagramNetwork.Outcome outcome) {
        assertTrue(helper, outcome != null && outcome.done(), "applied: " + outcome);
        WingDesignSampler.Result r = WingDesignSampler.sample(s, layout, d);
        assertTrue(helper, r.designs().size() == s.panels().size(), "every panel changes: " + r.designs().size());
        for (WingPanels.Panel p : WingDesignSampler.applied(s, r).panels()) {
            BlockPos at = p.rel().offset(s.origin());
            assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(at)).getData().equals(p.data()), "the panel at " + at + " as previewed");
        }
    }
}
