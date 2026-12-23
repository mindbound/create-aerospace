package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;

/**
 * The wing design diagram, part 2: designs (saving, presets, editing), laying a design onto a wing's panels (as built
 * changes nothing and reads back what was laid, tapers and sweeps land where designed in every panel frame, tips move,
 * limits and blocked cells hold points, steps, staircases and holes stay whole, hand edits are kept, every shared point
 * agrees), the edit service's checks, and Apply and undo through the sheet's payloads.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingDesignGameTests {

    private WingDesignGameTests() {}

    static final String EMPTY = "empty";
    static final String FIELD = "panel_field";
    static final double RAW = 1.0 / AeroPanelShape.SCALE;
    static final BlockState UP = frame(Direction.UP, 0, false);
    /** Panel frames whose grids run every way against the wing (rolled, mirrored, facing down). */
    static final BlockState[] FRAMES = {frame(Direction.UP, 0, false), frame(Direction.UP, 2, false),
            frame(Direction.UP, 1, true), frame(Direction.DOWN, 0, false), frame(Direction.DOWN, 3, true)};

    // ---- helpers ---------------------------------------------------------------------------------------------

    record Placed(BlockPos pos, BlockState state, AeroPanelData data) {
        Placed(BlockPos pos, BlockState state) {
            this(pos, state, AeroPanelData.DEFAULT);
        }
    }

    static WingPanels.Snapshot snapshot(List<Placed> placed, Map<BlockPos, WingPanels.Cell> cells) {
        List<WingPanels.Panel> panels = new ArrayList<>();
        for (Placed p : placed) {
            panels.add(new WingPanels.Panel(p.pos(), AeroPanelFrame.axes(p.state()), p.data()));
        }
        return new WingPanels.Snapshot(BlockPos.ZERO, null, List.copyOf(panels), 0, false, Map.copyOf(cells));
    }

    /** A wing flying east (x downstream), span along z: depth panels deep from x = 0, columns z from - to +. */
    static List<Placed> wing(int depth, int fromZ, int toZ, BlockState state) {
        List<Placed> out = new ArrayList<>();
        for (int z = fromZ; z <= toZ; z++) {
            for (int x = 0; x < depth; x++) {
                out.add(new Placed(new BlockPos(x, 0, z), state));
            }
        }
        return out;
    }

    static void assertTrue(GameTestHelper helper, boolean ok, String what) {
        helper.assertTrue(ok, what);
    }

    /** An edge grid point of a panel: where it is nominally and where it is shown, in the snapshot's frame. */
    record GridPoint(int panel, int i, int j, Vec3 nominal, Vec3 shown) {}

    static List<GridPoint> gridPoints(WingPanels.Snapshot s) {
        List<GridPoint> out = new ArrayList<>();
        for (int k = 0; k < s.panels().size(); k++) {
            WingPanels.Panel p = s.panels().get(k);
            AeroPanelShape shape = p.data().shape();
            Vec3 o = Vec3.atLowerCornerOf(p.rel());
            for (int j = 0; j <= 8; j++) {
                for (int i = 0; i <= 8; i++) {
                    if (i == 0 || i == 8 || j == 0 || j == 8) {
                        out.add(new GridPoint(k, i, j, AeroPanelFrame.position(p.axes(), i, j, 0).add(o),
                                AeroPanelFrame.position(p.axes(), shape.u(i, j) * 8, shape.v(i, j) * 8, 0).add(o)));
                    }
                }
            }
        }
        return out;
    }

    /**
     * No panel folds or narrows, and every grid point of a layer's horizontal panels nominally in one place is shown in
     * one place by all of them (panels facing up and down included, whose grids lie at the block's bottom and top).
     */
    static void assertWhole(GameTestHelper helper, WingPanels.Snapshot s, String what) {
        for (WingPanels.Panel p : s.panels()) {
            AeroPanelShape shape = p.data().shape();
            assertTrue(helper, shape.isPlanformValid() && !shape.areExtentsHeld(), what + ": the panel at " + p.rel() + " folds or narrows");
        }
        Map<String, Vec3> seen = new HashMap<>();
        int compared = 0;
        for (GridPoint g : gridPoints(s)) {
            WingPanels.Panel p = s.panels().get(g.panel());
            if (p.axes().facing().getAxis() != Direction.Axis.Y) {
                continue;
            }
            String key = Math.round(g.nominal().x * 8) + "," + Math.round(g.nominal().z * 8) + "," + p.rel().getY();
            Vec3 other = seen.putIfAbsent(key, g.shown());
            if (other != null) {
                compared++;
                assertTrue(helper, Math.abs(other.x - g.shown().x) < 1e-9 && Math.abs(other.z - g.shown().z) < 1e-9,
                        what + ": a shared point splits at " + key + ": " + other + " vs " + g.shown());
            }
        }
        assertTrue(helper, compared > 0 || s.panels().size() < 2, what + ": no shared points compared");
    }

    /** Every panel's grid point nominally at (x, z) in layer y is shown there still. */
    static void assertUnmoved(GameTestHelper helper, WingPanels.Snapshot s, double x, double z, int y, String what) {
        int found = 0;
        for (GridPoint g : gridPoints(s)) {
            if (s.panels().get(g.panel()).rel().getY() == y && Math.abs(g.nominal().x - x) < 1e-9 && Math.abs(g.nominal().z - z) < 1e-9) {
                found++;
                assertTrue(helper, Math.abs(g.shown().x - x) < 1e-9 && Math.abs(g.shown().z - z) < 1e-9,
                        what + ": the point at " + x + ", " + z + " moved to " + g.shown());
            }
        }
        assertTrue(helper, found > 0, what + ": no point at " + x + ", " + z);
    }

    /** Where the point nominally at (x, z) in layer y is shown (the first panel holding it). */
    static Vec3 shownAt(WingPanels.Snapshot s, double x, double z, int y) {
        for (GridPoint g : gridPoints(s)) {
            if (s.panels().get(g.panel()).rel().getY() == y && Math.abs(g.nominal().x - x) < 1e-9 && Math.abs(g.nominal().z - z) < 1e-9) {
                return g.shown();
            }
        }
        throw new IllegalArgumentException("no point at " + x + ", " + z);
    }

    private static Vector3D v(Vec3 p) {
        return new Vector3D(p.x, p.y, p.z);
    }

    /**
     * Every spanwise grid line of the wing against the design, measured in the design's own coordinates: its leading
     * edge (the most forward point shown on the line) and its trailing edge at the design's values where they now lie
     * along the span, and the chordwise lines between at even steps from one to the other.
     */
    private static void assertOnDesign(GameTestHelper helper, WingPanels.Snapshot after, WingDesignSampler.Anchor anchor,
                                       Direction wake, WingDesign design, String what) {
        assertOnDesign(helper, after, anchor, wake, design, true, what);
    }

    /** As above; without {@code edges}, only the lines between, at even steps from the edges as shown. */
    private static void assertOnDesign(GameTestHelper helper, WingPanels.Snapshot after, WingDesignSampler.Anchor anchor,
                                       Direction wake, WingDesign design, boolean edges, String what) {
        Map<Long, double[]> lines = new TreeMap<>(); // eighths from the centreline -> {le, its y, te, its y}
        Map<Long, Map<Long, Double>> between = new HashMap<>(); // line -> whole blocks behind the anchor -> shown x
        for (GridPoint g : gridPoints(after)) {
            double[] n = WingDesignSampler.coords(anchor, wake, v(g.nominal())), c = WingDesignSampler.coords(anchor, wake, v(g.shown()));
            long s8 = Math.round(n[0] * 8);
            double[] l = lines.computeIfAbsent(s8, k -> new double[] {Double.MAX_VALUE, 0, -Double.MAX_VALUE, 0});
            if (c[1] < l[0]) {
                l[0] = c[1];
                l[1] = c[0];
            }
            if (c[1] > l[2]) {
                l[2] = c[1];
                l[3] = c[0];
            }
            long x8 = Math.round(n[1] * 8);
            if (x8 % 8 == 0) {
                between.computeIfAbsent(s8, k -> new HashMap<>()).put(x8 / 8, c[1]);
            }
        }
        for (Map.Entry<Long, double[]> e : lines.entrySet()) {
            double[] l = e.getValue();
            double le = design.at(Math.abs(l[1]))[0], te = design.at(Math.abs(l[3]))[1];
            assertTrue(helper, !edges || Math.abs(l[0] - le) < 2 * RAW, what + ": the leading edge on line " + e.getKey() + "/8: " + l[0] + " for " + le);
            assertTrue(helper, !edges || Math.abs(l[2] - te) < 2 * RAW, what + ": the trailing edge on line " + e.getKey() + "/8: " + l[2] + " for " + te);
            Map<Long, Double> inner = between.get(e.getKey());
            long depth = inner.keySet().stream().mapToLong(Long::longValue).max().orElse(0);
            for (long k = 1; k < depth; k++) {
                double want = l[0] + (l[2] - l[0]) * k / depth;
                assertTrue(helper, Math.abs(inner.get(k) - want) < 2 * RAW,
                        what + ": the line " + k + " of " + depth + " back on line " + e.getKey() + "/8: " + inner.get(k) + " for " + want);
            }
        }
    }

    static WingDesignSampler.Result sample(WingPanels.Snapshot s, WingDesign design) {
        return WingDesignSampler.sample(s, WingAssembly.layout(s.panels(), Direction.EAST), design);
    }

    // ---- the design itself -------------------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void designsSaveCheckAndEdit(GameTestHelper helper) {
        WingDesign d = WingDesign.of(6, 0, 2, 0.5, 1.5);
        CompoundTag tag = d.write();
        assertTrue(helper, d.equals(WingDesign.read(tag)), "a design reads back as written");
        CompoundTag newer = tag.copy();
        newer.putInt("Version", WingDesign.VERSION + 1);
        assertTrue(helper, WingDesign.read(newer) == null, "a newer design isn't read");
        CompoundTag broken = tag.copy();
        broken.getList("Stations", 10).getCompound(1).putDouble("Y", 0);
        assertTrue(helper, WingDesign.read(broken) == null, "stations must run outward");
        // what a client could send: too many stations, a value that isn't a number, one past the limit, an edge
        // ending before it starts
        CompoundTag many = tag.copy();
        ListTag stations = new ListTag();
        for (int k = 0; k <= WingDesign.MAX_STATIONS; k++) {
            CompoundTag st = new CompoundTag();
            st.putDouble("Y", k);
            st.putDouble("LE", 0);
            st.putDouble("TE", 1);
            stations.add(st);
        }
        many.put("Stations", stations);
        assertTrue(helper, WingDesign.read(many) == null, "at most " + WingDesign.MAX_STATIONS + " stations");
        for (String field : new String[] {"Y", "LE", "TE"}) {
            for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, WingDesign.LIMIT + 1}) {
                CompoundTag t = tag.copy();
                t.getList("Stations", 10).getCompound(1).putDouble(field, bad);
                assertTrue(helper, WingDesign.read(t) == null, field + " = " + bad + " isn't a design");
            }
        }
        CompoundTag backwards = tag.copy();
        backwards.getList("Stations", 10).getCompound(1).putDouble("TE", 0.25);
        assertTrue(helper, WingDesign.read(backwards) == null, "a trailing edge ahead of the leading edge");
        boolean refused = false;
        try {
            new WingDesign(List.of(new WingDesign.Station(0, 0, 1), new WingDesign.Station(3, 2, 1)));
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        assertTrue(helper, refused, "a station ending before it starts is refused");
        assertTrue(helper, new WingDesign.Station(1e-9, 0.1, 0.3).y() == 0, "values are held to 1/8192");
        // presets keep the root and the span
        for (WingDesign.Preset preset : WingDesign.Preset.values()) {
            WingDesign p = d.preset(preset);
            assertTrue(helper, p.halfSpan() == 6 && p.stations().getFirst().le() == 0 && p.stations().getFirst().chord() == 2,
                    preset + " keeps the root and span");
        }
        WingDesign elliptic = d.preset(WingDesign.Preset.ELLIPTIC);
        assertTrue(helper, elliptic.stations().size() == 9 && Math.abs(elliptic.at(3)[1] - elliptic.at(3)[0] - 2 * Math.sqrt(0.75)) < 0.05,
                "the elliptic chord follows its formula");
        // a root at the limit with no chord can't take a preset's narrowest chord: no design, no exception
        WingDesign edge = new WingDesign(List.of(new WingDesign.Station(0, WingDesign.LIMIT, WingDesign.LIMIT), new WingDesign.Station(2, 0, 1)));
        assertTrue(helper, edge.preset(WingDesign.Preset.TAPERED) == null, "a preset past the limit is no design");
        // split keeps the shape; merge drops a station but never the span; with() checks what it is given
        WingDesign split = d.split(0);
        assertTrue(helper, split.stations().size() == 3 && Math.abs(split.at(3)[0] - d.at(3)[0]) < 1e-9, "a split keeps the shape");
        WingDesign merged = split.merge(1);
        assertTrue(helper, merged.stations().size() == 2 && merged.halfSpan() == 6, "merging the tip segment keeps the span");
        assertTrue(helper, d.merge(0) == null, "one segment can't be merged away");
        assertTrue(helper, d.withEdges(1, 5, 0.25, 1.75).stations().get(1).y() == 5, "a station moved");
        assertTrue(helper, d.withEdges(1, 0, 0.25, 1.75) == null, "a tip on the root is no design");
        assertTrue(helper, d.withEdges(1, 5, 1.75, 0.25) == null, "nor a station turned round");
        helper.succeed();
    }

    // ---- laying a design onto panels ---------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void asBuiltChangesNothingInAnyFrameOrFlight(GameTestHelper helper) {
        for (BlockState state : FRAMES) {
            for (int depth = 1; depth <= 2; depth++) {
                WingPanels.Snapshot s = snapshot(wing(depth, -5, 6, state), Map.of());
                for (Direction wake : new Direction[] {Direction.EAST, Direction.WEST}) {
                    WingAssembly.Layout layout = WingAssembly.layout(s.panels(), wake);
                    WingDesign built = WingDesignSampler.asBuilt(s, layout);
                    WingDesignSampler.Result r = WingDesignSampler.sample(s, layout, built);
                    assertTrue(helper, r.refusal() == null && r.designs().isEmpty(),
                            "as built changes nothing (" + state + ", " + depth + " deep, " + wake + "): " + r.designs().size() + " " + built);
                    assertTrue(helper, Math.abs(built.halfSpan() - 6) < 1e-9 && built.stations().getFirst().chord() == depth,
                            "as built measures the wing: " + built);
                }
            }
        }
        helper.succeed();
    }

    // As built of the snapshot, then laid onto it: nothing may change.
    private static WingDesign assertAsBuiltIsTheWing(GameTestHelper helper, WingPanels.Snapshot s, String what) {
        WingAssembly.Layout layout = WingAssembly.layout(s.panels(), Direction.EAST);
        WingDesign built = WingDesignSampler.asBuilt(s, layout);
        assertTrue(helper, built != null, what + ": as built is a design");
        WingDesignSampler.Result r = WingDesignSampler.sample(s, layout, built);
        assertTrue(helper, r.refusal() == null && r.designs().isEmpty(), what + ": laying as built changes " + r.designs().size() + " panels: " + built);
        return built;
    }

    @GameTest(template = EMPTY)
    public static void asBuiltReadsBackTheWingAsItIs(GameTestHelper helper) {
        // a shaped wing, an even and an odd number of columns (the root on a block face, or in a block's middle):
        // as built is the design that shaped it, one segment
        for (int[] columns : new int[][] {{-6, 5}, {-5, 5}}) {
            WingPanels.Snapshot s = snapshot(wing(3, columns[0], columns[1], UP), Map.of());
            double half = (columns[1] - columns[0] + 1) / 2.0;
            WingDesign design = new WingDesign(List.of(new WingDesign.Station(0, 0, 3), new WingDesign.Station(half, 0.3, 2.6)));
            WingPanels.Snapshot after = WingDesignSampler.applied(s, sample(s, design));
            Map<BlockPos, Double> held = Map.of(s.panels().getFirst().rel(), 2.0);
            assertTrue(helper, WingDesignSampler.applied(new WingPanels.Snapshot(s.origin(), null, s.panels(), 0, false, s.cells(), s.out(), held), sample(s, design)).held().equals(held), "a design laid loses what servos hold");
            WingDesign built = assertAsBuiltIsTheWing(helper, after, (columns[1] - columns[0] + 1) + " columns");
            assertTrue(helper, built.stations().size() == 2, "a straight taper is one segment: " + built);
            for (double y = 0; y <= half; y += 0.25) {
                assertTrue(helper, Math.abs(built.at(y)[0] - design.at(y)[0]) < 2 * RAW && Math.abs(built.at(y)[1] - design.at(y)[1]) < 2 * RAW,
                        "as built reads the design back at " + y + ": " + built);
            }
        }
        // a stepped wing: 3 deep at the root, 2 outboard
        List<Placed> stepped = new ArrayList<>();
        for (int z = -6; z <= 5; z++) {
            for (int x = 0; x < (Math.abs(z + 0.5) < 3 ? 3 : 2); x++) {
                stepped.add(new Placed(new BlockPos(x, 0, z), UP));
            }
        }
        assertAsBuiltIsTheWing(helper, snapshot(stepped, Map.of()), "stepped");
        // the same with the tips a layer up, where the two sides of the step share no points
        for (int from = 0; from <= 1; from++) {
            List<Placed> up = new ArrayList<>();
            for (int z = -6; z <= 5; z++) {
                boolean tip = Math.abs(z + 0.5) > 3;
                for (int x = tip ? from : 0; x < (tip ? 2 + 2 * from : 3); x++) {
                    up.add(new Placed(new BlockPos(x, tip ? 1 : 0, z), UP));
                }
            }
            assertAsBuiltIsTheWing(helper, snapshot(up, Map.of()), "stepped, the tips a layer up from " + from);
        }
        // halves across a fuselage, tapered and swept (within the panels' reach: as built is exact for edges running
        // straight across each block)
        List<Placed> halves = new ArrayList<>(wing(3, -7, -1, UP));
        halves.addAll(wing(3, 1, 7, UP));
        WingPanels.Snapshot h = snapshot(halves, Map.of());
        WingDesign gapDesign = new WingDesign(List.of(new WingDesign.Station(0, 0, 3), new WingDesign.Station(7.5, 0.375, 2.625)));
        assertAsBuiltIsTheWing(helper, WingDesignSampler.applied(h, sample(h, gapDesign)), "across a fuselage");
        // a flap tucked under the trailing edge, a layer down, over part of the span
        List<Placed> flapped = new ArrayList<>(wing(3, -6, 5, UP));
        for (int z = -4; z <= 3; z++) {
            for (int x = 2; x <= 3; x++) {
                flapped.add(new Placed(new BlockPos(x, -1, z), UP));
            }
        }
        WingPanels.Snapshot f = snapshot(flapped, Map.of());
        WingAssembly.Layout fl = WingAssembly.layout(f.panels(), Direction.EAST);
        int inWing = 0;
        for (int k = 0; k < f.panels().size(); k++) {
            inWing += fl.wing()[k] == fl.reference() ? 1 : 0;
        }
        assertTrue(helper, inWing == f.panels().size(), "the flap is part of the main wing: " + inWing);
        WingDesign flapBuilt = assertAsBuiltIsTheWing(helper, f, "with a flap");
        assertTrue(helper, Math.abs(flapBuilt.at(0)[1] - 4) < RAW && Math.abs(flapBuilt.at(5.5)[1] - 3) < RAW, "the flap's trailing edge is the wing's: " + flapBuilt);
        // more steps than a design holds stations: one segment
        List<Placed> ragged = new ArrayList<>();
        for (int z = -18; z <= 17; z++) {
            for (int x = 0; x < 2 + (int) Math.floor(Math.abs(z + 0.5)) % 2; x++) { // the same steps on both halves
                ragged.add(new Placed(new BlockPos(x, 0, z), UP));
            }
        }
        WingPanels.Snapshot r = snapshot(ragged, Map.of());
        WingDesign raggedBuilt = WingDesignSampler.asBuilt(r, WingAssembly.layout(r.panels(), Direction.EAST));
        assertTrue(helper, raggedBuilt != null && raggedBuilt.stations().size() == 2, "a ragged wing is one segment: " + raggedBuilt);
        // a wing wider than a design reaches is no design (not an exception)
        WingPanels.Snapshot huge = snapshot(wing(1, -66, 65, UP), Map.of());
        assertTrue(helper, WingDesignSampler.asBuilt(huge, WingAssembly.layout(huge.panels(), Direction.EAST)) == null,
                "a wing 132 blocks across has no design");
        helper.succeed();
    }

    @GameTest(template = EMPTY, timeoutTicks = 200)
    public static void aTaperAndASweepLandWhereDesignedInEveryFrame(GameTestHelper helper) {
        // three deep, 12 wide; the design tapers the trailing edge to 2.6 at the tip and sweeps the whole wing back
        WingDesign design = new WingDesign(List.of(new WingDesign.Station(0, 0, 3), new WingDesign.Station(6, 0.3, 2.6)));
        List<List<Placed>> wings = new ArrayList<>();
        for (BlockState state : FRAMES) {
            wings.add(wing(3, -6, 5, state));
        }
        // and the rows in different frames (a front row and a rear row built facing each other)
        List<Placed> mixed = new ArrayList<>();
        for (Placed p : wing(3, -6, 5, UP)) {
            mixed.add(new Placed(p.pos(), p.pos().getX() == 0 ? UP : frame(Direction.UP, 2, false)));
        }
        wings.add(mixed);
        for (int w = 0; w < wings.size(); w++) {
            WingPanels.Snapshot s = snapshot(wings.get(w), Map.of());
            WingDesignSampler.Result r = sample(s, design);
            String what = "frame " + w;
            assertTrue(helper, r.refusal() == null && !r.designs().isEmpty(), what + ": the design changes the wing");
            WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
            assertWhole(helper, after, what);
            assertOnDesign(helper, after, r.anchor(), Direction.EAST, design, what);
            assertTrue(helper, r.count(WingDesignSampler.Mark.INSIDE) == 36, what + ": every panel as designed: " + r.count(WingDesignSampler.Mark.INSIDE));
            // wider by 0.3 each side: the tips move out, whichever way the panels' grids run
            WingDesign wider = new WingDesign(List.of(new WingDesign.Station(0, 0, 3), new WingDesign.Station(6.3, 0.3, 2.6)));
            WingDesignSampler.Result rw = sample(s, wider);
            WingPanels.Snapshot afterWider = WingDesignSampler.applied(s, rw);
            assertWhole(helper, afterWider, what + " wider");
            assertOnDesign(helper, afterWider, rw.anchor(), Direction.EAST, wider, what + " wider");
            double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
            for (GridPoint g : gridPoints(afterWider)) {
                low = Math.min(low, g.shown().z);
                high = Math.max(high, g.shown().z);
            }
            assertTrue(helper, Math.abs(low + 6.3) < RAW && Math.abs(high - 6.3) < RAW, what + ": the tips moved out: " + low + ", " + high);
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theDrawnDesignIsWhereApplyPutsItInEveryFlight(GameTestHelper helper) {
        WingDesign design = new WingDesign(List.of(new WingDesign.Station(0, 0, 2), new WingDesign.Station(4, 0.5, 1.5)));
        for (Direction wake : Direction.Plane.HORIZONTAL) {
            List<Placed> placed = new ArrayList<>();
            for (int s = -4; s <= 3; s++) {
                for (int c = 0; c < 2; c++) {
                    placed.add(new Placed(wake.getAxis() == Direction.Axis.X ? new BlockPos(c, 0, s) : new BlockPos(s, 0, c), UP));
                }
            }
            WingPanels.Snapshot s = snapshot(placed, Map.of());
            WingAssembly.Layout layout = WingAssembly.layout(s.panels(), wake);
            WingDesignSampler.Result r = WingDesignSampler.sample(s, layout, design);
            WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
            assertWhole(helper, after, "flying " + wake);
            assertOnDesign(helper, after, r.anchor(), wake, design, "flying " + wake);
            // the screen draws both halves with point(): each maps back to its own side
            for (int half : new int[] {-1, 1}) {
                Vector3D tip = WingDesignSampler.point(r.anchor(), wake, half, 4, 0.5);
                double[] back = WingDesignSampler.coords(r.anchor(), wake, tip);
                assertTrue(helper, Math.abs(back[0] - 4 * half) < 1e-9 && Math.abs(back[1] - 0.5) < 1e-9, "the mapping goes both ways, half " + half);
            }
            // the drawn tip's leading edge is a panel's corner on each side
            for (int half : new int[] {-1, 1}) {
                Vector3D corner = WingDesignSampler.point(r.anchor(), wake, half, 4, 0.5);
                boolean found = false;
                for (GridPoint g : gridPoints(after)) {
                    found |= Math.abs(g.shown().x - corner.getX()) < 2 * RAW && Math.abs(g.shown().z - corner.getZ()) < 2 * RAW;
                }
                assertTrue(helper, found, "flying " + wake + ": a panel's corner at the drawn tip, half " + half);
            }
            double area = WingAssembly.build(after.panels(), wake).figures().area();
            assertTrue(helper, Math.abs(area - 12) < 0.12, "flying " + wake + ": the design's area: " + area);
            assertTrue(helper, WingDesignSampler.sample(after, WingAssembly.layout(after.panels(), wake), design).designs().isEmpty(),
                    "flying " + wake + ": applying again changes nothing");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void limitsAndBlockedCellsHoldPoints(GameTestHelper helper) {
        WingPanels.Snapshot s = snapshot(wing(1, -4, 3, UP), Map.of());
        // a leading edge 0.8 forward can reach only so far out of its cell
        WingDesignSampler.Result far = sample(s, WingDesign.of(4, -0.8, 1, -0.8, 1));
        WingPanels.Snapshot after = WingDesignSampler.applied(s, far);
        assertWhole(helper, after, "far forward");
        assertTrue(helper, Math.abs(shownAt(after, 0, 0.5, 0).x + AeroPanelShape.MAX_OUTWARD_RAW * RAW) < RAW,
                "held at the reach: " + shownAt(after, 0, 0.5, 0));
        assertTrue(helper, far.count(WingDesignSampler.Mark.HELD) == 8, "every panel held short");
        // a leading edge hand-edited 0.4 out: the design may take it only to the reach, on top of the hand edit
        List<Placed> edited = new ArrayList<>(wing(1, -4, 3, UP));
        edited.set(4, new Placed(new BlockPos(0, 0, 0), UP, new AeroPanelData(AeroPanelLayer.ZERO, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -3277).build())));
        WingPanels.Snapshot e = snapshot(edited, Map.of());
        WingDesignSampler.Result re = sample(e, WingDesign.of(4, -0.1, 1, -0.1, 1));
        after = WingDesignSampler.applied(e, re);
        assertWhole(helper, after, "hand edit at the reach");
        assertTrue(helper, Math.abs(shownAt(after, 0, 0.5, 0).x + AeroPanelShape.MAX_OUTWARD_RAW * RAW) < RAW
                        && Math.abs(shownAt(after, 0, 2.5, 0).x + 0.1) < RAW && re.marks()[4] == WingDesignSampler.Mark.HELD,
                "the hand-edited edge stops at the reach, the others follow the design: " + shownAt(after, 0, 0.5, 0));
        // a trailing edge held at the reach: the lines between are spaced from where it is, not where it was meant to be
        WingPanels.Snapshot deep = snapshot(wing(3, -4, 3, UP), Map.of());
        WingDesign longer = WingDesign.of(4, 0, 3.8, 0, 3.8);
        WingDesignSampler.Result rl = sample(deep, longer);
        WingPanels.Snapshot deepAfter = WingDesignSampler.applied(deep, rl);
        assertWhole(helper, deepAfter, "held trailing edge");
        assertTrue(helper, Math.abs(shownAt(deepAfter, 3, 0.5, 0).x - (3 + AeroPanelShape.MAX_OUTWARD_RAW * RAW)) < RAW, "held at the reach");
        assertOnDesign(helper, deepAfter, rl.anchor(), Direction.EAST, longer, false, "held trailing edge");
        // a block ahead of one panel: its leading edge stays, the others move
        WingPanels.Snapshot blocked = snapshot(wing(1, -4, 3, UP), Map.of(new BlockPos(-1, 0, 0), WingPanels.Cell.BLOCKED));
        WingDesignSampler.Result ahead = sample(blocked, WingDesign.of(4, -0.25, 0.8, -0.25, 0.8));
        after = WingDesignSampler.applied(blocked, ahead);
        assertWhole(helper, after, "blocked");
        assertTrue(helper, Math.abs(shownAt(after, 0, 0.5, 0).x) < RAW && Math.abs(shownAt(after, 0, 2.5, 0).x + 0.25) < RAW,
                "the blocked panel's leading edge stays, the others move");
        assertTrue(helper, Math.abs(shownAt(after, 1, 0.5, 0).x - 0.8) < RAW && ahead.marks()[4] == WingDesignSampler.Mark.HELD,
                "the blocked panel's trailing edge still follows the design: " + shownAt(after, 1, 0.5, 0) + ", " + ahead.marks()[4]);
        // a block ahead of a tip and beyond it: the tip's corner can't go out both ways, so that tip panel stays
        WingPanels.Snapshot corner = snapshot(wing(1, -4, 3, UP), Map.of(new BlockPos(-1, 0, 4), WingPanels.Cell.BLOCKED));
        WingDesignSampler.Result both = sample(corner, WingDesign.of(4.3, -0.25, 1, -0.25, 1));
        after = WingDesignSampler.applied(corner, both);
        assertWhole(helper, after, "corner blocked");
        assertUnmoved(helper, after, 0, 4, 0, "the blocked tip's corner");
        int tip = 7; // the panel at z = 3
        assertTrue(helper, corner.panels().get(tip).rel().getZ() == 3 && both.marks()[tip] == WingDesignSampler.Mark.PINNED,
                "the blocked tip's panel is held as it is: " + both.marks()[tip]);
        Vec3 other = shownAt(after, 0, -4, 0);
        assertTrue(helper, Math.abs(other.x + 0.25) < RAW && Math.abs(other.z + 4.3) < RAW, "the other tip's corner moves out both ways: " + other);
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void stepsStaircasesAndHolesKeepTheirShape(GameTestHelper helper) {
        // stepped taper: 3 deep at the root, 2 deep outboard, both halves; the steps' corners stay
        List<Placed> stepped = new ArrayList<>();
        for (int z = -6; z <= 5; z++) {
            int depth = Math.abs(z + 0.5) < 3 ? 3 : 2;
            for (int x = 0; x < depth; x++) {
                stepped.add(new Placed(new BlockPos(x, 0, z), UP));
            }
        }
        WingPanels.Snapshot s = snapshot(stepped, Map.of());
        WingDesignSampler.Result r = sample(s, WingDesign.of(6, 0, 3.2, 0, 1.8));
        assertTrue(helper, r.refusal() == null && !r.designs().isEmpty(), "a stepped wing takes a design");
        WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
        assertWhole(helper, after, "stepped");
        assertUnmoved(helper, after, 2, 3, 0, "the step's corner");
        assertUnmoved(helper, after, 2, -3, 0, "the other step's corner");
        assertTrue(helper, r.count(WingDesignSampler.Mark.HELD) > 0, "panels at the steps are held short");
        // a swept staircase (a V of single panels touching at their corners): the corners they touch at stay
        List<Placed> stairs = new ArrayList<>();
        for (int z = -6; z <= 5; z++) {
            stairs.add(new Placed(new BlockPos(z < 0 ? -z - 1 : z, 0, z), UP));
        }
        WingPanels.Snapshot v = snapshot(stairs, Map.of());
        WingAssembly.Layout layout = WingAssembly.layout(v.panels(), Direction.EAST);
        WingDesignSampler.Result rv = WingDesignSampler.sample(v, layout, WingDesignSampler.asBuilt(v, layout));
        WingPanels.Snapshot stairsAfter = WingDesignSampler.applied(v, rv);
        assertWhole(helper, stairsAfter, "staircase");
        for (int z = 1; z <= 5; z++) {
            assertUnmoved(helper, stairsAfter, z, z, 0, "a stair's corner");
            assertUnmoved(helper, stairsAfter, z, -z, 0, "a stair's corner on the other half");
        }
        assertTrue(helper, rv.count(WingDesignSampler.Mark.INSIDE) == 0 && rv.count(WingDesignSampler.Mark.HELD) + rv.count(WingDesignSampler.Mark.PINNED) == 12,
                "every stair is held short at its corners: " + rv.count(WingDesignSampler.Mark.HELD));
        double before = WingAssembly.build(v.panels(), Direction.EAST).figures().area();
        double now = WingAssembly.build(stairsAfter.panels(), Direction.EAST).figures().area();
        assertTrue(helper, now > 0.85 * before, "the staircase keeps its area: " + before + " -> " + now);
        // a hole inside a deep wing: the edges facing it stay, so it isn't closed up
        List<Placed> holed = new ArrayList<>(wing(4, -6, 5, UP));
        holed.removeIf(p -> p.pos().equals(new BlockPos(1, 0, 0)));
        WingPanels.Snapshot h = snapshot(holed, Map.of());
        WingDesign taper = new WingDesign(List.of(new WingDesign.Station(0, 0, 4), new WingDesign.Station(6, 0.3, 3.6)));
        WingDesignSampler.Result rh = sample(h, taper);
        WingPanels.Snapshot holeAfter = WingDesignSampler.applied(h, rh);
        assertWhole(helper, holeAfter, "holed");
        for (int b = 0; b <= 8; b++) {
            assertUnmoved(helper, holeAfter, 1, b / 8.0, 0, "the hole's front edge");
            assertUnmoved(helper, holeAfter, 2, b / 8.0, 0, "the hole's back edge");
        }
        double te = shownAt(holeAfter, 4, 0.5, 0).x, inner = shownAt(holeAfter, 3, 0.5, 0).x;
        assertTrue(helper, Math.abs(te - taper.at(0.5)[1]) < 2 * RAW, "behind the hole the trailing edge follows the design: " + te);
        assertTrue(helper, Math.abs(inner - (2 + te) / 2) < 2 * RAW, "the edge between, halfway from the hole's edge: " + inner);
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void outsidePanelsSeamsAndHandEditsAreKept(GameTestHelper helper) {
        // a design two blocks narrower each side: the outer columns are outside it and keep their shape
        WingPanels.Snapshot s = snapshot(wing(1, -6, 5, UP), Map.of());
        WingDesignSampler.Result narrow = sample(s, WingDesign.of(4, 0.2, 1, 0.2, 1));
        assertTrue(helper, narrow.count(WingDesignSampler.Mark.OUTSIDE) == 2, "the outermost columns are outside: " + narrow.count(WingDesignSampler.Mark.OUTSIDE));
        for (int p = 0; p < s.panels().size(); p++) {
            if (narrow.marks()[p] == WingDesignSampler.Mark.OUTSIDE) {
                assertTrue(helper, !narrow.designs().containsKey(p), "an outside panel is left as it is");
            }
        }
        assertWhole(helper, WingDesignSampler.applied(s, narrow), "narrower");
        // panels facing up and down meeting in one layer don't share points: the seam's corners stay where both are
        List<Placed> mixed = new ArrayList<>();
        for (int z = -4; z <= 3; z++) {
            mixed.add(new Placed(new BlockPos(0, 0, z), z < 0 ? UP : frame(Direction.DOWN, 0, false)));
        }
        WingPanels.Snapshot m = snapshot(mixed, Map.of());
        WingDesignSampler.Result rm = sample(m, WingDesign.of(4, -0.2, 1.2, -0.2, 1.2));
        WingPanels.Snapshot mAfter = WingDesignSampler.applied(m, rm);
        assertWhole(helper, mAfter, "up and down");
        assertUnmoved(helper, mAfter, 0, 0, 0, "the seam's leading corner");
        assertUnmoved(helper, mAfter, 1, 0, 0, "the seam's trailing corner");
        assertTrue(helper, Math.abs(shownAt(mAfter, 0, 2.5, 0).x + 0.2) < RAW && Math.abs(shownAt(mAfter, 0, -2.5, 0).x + 0.2) < RAW,
                "both sides of the seam take the design");
        // a hand edit on a tip stays shown on top of the design
        AeroPanelLayer offset = AeroPanelLayer.ZERO.toBuilder().edgeV(0, 8, 1000).edgeV(8, 8, 1000).build();
        List<Placed> edited = new ArrayList<>(wing(1, -4, 2, UP));
        edited.add(new Placed(new BlockPos(0, 0, 3), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), offset)));
        WingPanels.Snapshot e = snapshot(edited, Map.of());
        WingDesign tapered = WingDesign.of(4, 0, 1, 0.2, 0.9);
        WingDesignSampler.Result re = sample(e, tapered);
        WingPanels.Snapshot eAfter = WingDesignSampler.applied(e, re);
        assertWhole(helper, eAfter, "hand edited");
        AeroPanelShape tip = eAfter.panels().get(eAfter.panels().size() - 1).data().shape();
        assertTrue(helper, Math.abs(tip.v(0, 8) - (1 + 1000 * RAW)) < RAW && Math.abs(tip.v(8, 8) - (1 + 1000 * RAW)) < RAW,
                "the tip's hand edit still shows: " + tip.v(0, 8));
        assertTrue(helper, Math.abs(tip.u(0, 4) - tapered.at(3.5)[0]) < 2 * RAW, "and the design moves its edge: " + tip.u(0, 4));
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void dihedralStepsAndWhatIsRefused(GameTestHelper helper) {
        List<Placed> placed = new ArrayList<>();
        for (int z = -3; z <= 2; z++) {
            placed.add(new Placed(new BlockPos(0, 0, z), UP));
        }
        for (int z : new int[] {-6, -5, -4, 3, 4, 5}) {
            placed.add(new Placed(new BlockPos(0, 1, z), UP));
        }
        WingPanels.Snapshot s = snapshot(placed, Map.of());
        WingDesignSampler.Result r = sample(s, WingDesign.of(6, 0, 1, 0.3, 0.9));
        assertTrue(helper, r.refusal() == null && r.designs().size() == 12, "both steps take the design: " + r.designs().size());
        int marked = 0;
        for (WingDesignSampler.Mark mark : r.marks()) {
            marked += mark != null ? 1 : 0;
        }
        assertTrue(helper, marked == 12, "both steps are the main wing: " + marked);
        assertWhole(helper, WingDesignSampler.applied(s, r), "dihedral");
        // wider: only the outer step's tips move; the inner step's ends, under the outer one, stay
        WingDesignSampler.Result wider = sample(s, WingDesign.of(6.3, 0, 1, 0, 1));
        WingPanels.Snapshot after = WingDesignSampler.applied(s, wider);
        assertTrue(helper, Math.abs(shownAt(after, 0, 6, 1).z - 6.3) < RAW && Math.abs(shownAt(after, 0, -6, 1).z + 6.3) < RAW, "the tips move out");
        assertUnmoved(helper, after, 0, 3, 0, "the inner step's end");
        assertUnmoved(helper, after, 0, -3, 0, "the inner step's other end");
        // refused: a craft cut short, and a wing that goes on past the snapshot (or beside a newer panel)
        WingPanels.Snapshot cut = new WingPanels.Snapshot(BlockPos.ZERO, null, s.panels(), 0, true, Map.of());
        assertTrue(helper, sample(cut, WingDesign.of(6, 0, 1, 0, 1)).refusal() != null, "a craft cut short is refused");
        WingPanels.Snapshot beyond = snapshot(wing(1, -4, 3, UP), Map.of(new BlockPos(0, 0, 4), WingPanels.Cell.FOREIGN));
        assertTrue(helper, sample(beyond, WingDesign.of(4, 0, 1, 0, 1)).refusal() != null, "a wing going on past the snapshot is refused");
        // left out but possibly the wing's: across a gap along the span, a step up or down; not behind it, nor two
        // layers off
        for (BlockPos foreign : new BlockPos[] {new BlockPos(0, 0, 12), new BlockPos(1, 1, 6), new BlockPos(0, -1, -9)}) {
            WingPanels.Snapshot cutOff = snapshot(wing(1, -4, 3, UP), Map.of(foreign, WingPanels.Cell.FOREIGN));
            assertTrue(helper, sample(cutOff, WingDesign.of(4, 0, 1, 0, 1)).refusal() != null, "a panel left out at " + foreign + " is refused");
        }
        for (BlockPos foreign : new BlockPos[] {new BlockPos(3, 0, 0), new BlockPos(0, 2, 0), new BlockPos(-3, 1, 0)}) {
            WingPanels.Snapshot aside = snapshot(wing(1, -4, 3, UP), Map.of(foreign, WingPanels.Cell.FOREIGN));
            assertTrue(helper, sample(aside, WingDesign.of(4, 0, 1, 0, 1)).refusal() == null, "a panel at " + foreign + " doesn't matter");
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theGhostListsTheCellsToFill(GameTestHelper helper) {
        // a design wider and longer than an 8 x 1 wing: the cells inside it with no panel
        WingPanels.Snapshot s = snapshot(wing(1, -4, 3, UP), Map.of());
        WingDesignSampler.Result r = sample(s, WingDesign.of(6, 0, 2, 0, 2));
        Set<BlockPos> want = new HashSet<>();
        for (int z = -6; z <= 5; z++) {
            for (int x = 0; x <= 1; x++) {
                if (x == 1 || z < -4 || z > 3) {
                    want.add(new BlockPos(x, 0, z));
                }
            }
        }
        assertTrue(helper, new HashSet<>(r.placeHere()).equals(want) && r.placeHere().size() == want.size(),
                "the cells to fill: " + r.placeHere());
        // a fuselage between the halves isn't a cell to fill
        List<Placed> halves = new ArrayList<>(wing(1, -4, -1, UP));
        halves.addAll(wing(1, 1, 4, UP));
        WingDesignSampler.Result rg = sample(snapshot(halves, Map.of()), WingDesign.of(4.5, 0, 2, 0, 2));
        assertTrue(helper, rg.placeHere().size() == 8 && rg.placeHere().stream().noneMatch(p -> p.getZ() == 0),
                "only the second row, not the gap: " + rg.placeHere());
        helper.succeed();
    }

    // ---- the edit service --------------------------------------------------------------------------------------

    static AeroPanelData dataAt(GameTestHelper helper, BlockPos relative) {
        return ((AeroPanelBlockEntity) helper.getLevel().getBlockEntity(helper.absolutePos(relative))).getData();
    }

    static AeroPanelEdits.Result setDesigns(GameTestHelper helper, Map<BlockPos, AeroPanelLayer> designs) {
        Map<BlockPos, AeroPanelLayer> absolute = new HashMap<>();
        designs.forEach((p, layer) -> absolute.put(helper.absolutePos(p), layer));
        return AeroPanelEdits.apply(helper.getLevel(), List.of(new AeroPanelEdits.SetDesigns(BlockPos.ZERO, absolute)), p -> true);
    }

    @GameTest(template = FIELD)
    public static void setDesignsChecksWhatItIsGiven(GameTestHelper helper) {
        BlockPos a = new BlockPos(4, 2, 4), b = new BlockPos(4, 2, 5);
        place(helper, a, UP);
        place(helper, b, UP);
        // a seam: one holder of a shared point moves it, the other doesn't
        AeroPanelLayer forward = AeroPanelLayer.ZERO.toBuilder().edgeU(0, 8, -500).build();
        AeroPanelEdits.Result seam = setDesigns(helper, Map.of(a, forward));
        assertTrue(helper, !seam.refused().isEmpty() && seam.refused().getFirst().contains("seam"), "a seam is refused: " + seam.refused());
        assertTrue(helper, dataAt(helper, a).equals(AeroPanelData.DEFAULT) && dataAt(helper, b).equals(AeroPanelData.DEFAULT), "nothing changed");
        // both holders move it together
        AeroPanelEdits.Result shut = setDesigns(helper, Map.of(a, forward, b, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 0, -500).build()));
        assertTrue(helper, shut.refused().isEmpty() && dataAt(helper, a).design().equals(forward), "a shared point moved by both: " + shut.refused());
        // too far: the design and the hand edit together past half a block
        BlockPos c = new BlockPos(10, 2, 4);
        place(helper, c, UP).setData(new AeroPanelData(AeroPanelLayer.ZERO, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -3000).build()));
        AeroPanelData cWas = dataAt(helper, c);
        AeroPanelEdits.Result tooFar = setDesigns(helper, Map.of(c, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -2000).build()));
        assertTrue(helper, !tooFar.refused().isEmpty() && tooFar.refused().getFirst().contains("too far") && dataAt(helper, c).equals(cWas),
                "past half a block with the hand edit: " + tooFar.refused());
        // into a taken cell
        BlockPos d = new BlockPos(16, 2, 4);
        place(helper, d, UP);
        helper.setBlock(d.west(), Blocks.STONE);
        AeroPanelEdits.Result taken = setDesigns(helper, Map.of(d, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -1000).build()));
        assertTrue(helper, !taken.refused().isEmpty() && taken.refused().getFirst().contains("taken") && dataAt(helper, d).equals(AeroPanelData.DEFAULT),
                "into a block: " + taken.refused());
        // further out than the reach, into a free cell
        BlockPos k = new BlockPos(22, 2, 20);
        place(helper, k, UP);
        AeroPanelEdits.Result beyond = setDesigns(helper, Map.of(k, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -4000).build()));
        assertTrue(helper, !beyond.refused().isEmpty() && dataAt(helper, k).equals(AeroPanelData.DEFAULT), "past the reach: " + beyond.refused());
        // an edge already out in a cell since taken may come back in
        BlockPos l = new BlockPos(10, 2, 20);
        place(helper, l, UP).setData(new AeroPanelData(AeroPanelLayer.ZERO, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -3000).build()));
        helper.setBlock(l.west(), Blocks.STONE);
        AeroPanelLayer back = AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, 1000).build();
        AeroPanelEdits.Result in = setDesigns(helper, Map.of(l, back));
        assertTrue(helper, in.refused().isEmpty() && dataAt(helper, l).design().equals(back), "back in from a taken cell: " + in.refused());
        // narrower than the shortest chord
        BlockPos e = new BlockPos(10, 2, 12);
        place(helper, e, UP);
        AeroPanelLayer.Builder thin = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 0; j <= 8; j++) {
            thin.edgeU(0, j, 4000).edgeU(8, j, -4000);
        }
        AeroPanelEdits.Result narrow = setDesigns(helper, Map.of(e, thin.build()));
        assertTrue(helper, !narrow.refused().isEmpty() && dataAt(helper, e).equals(AeroPanelData.DEFAULT), "too narrow: " + narrow.refused());
        // all or nothing: a good change with a bad one leaves both
        BlockPos f = new BlockPos(16, 2, 12);
        place(helper, f, UP);
        AeroPanelEdits.Result mixed = setDesigns(helper, Map.of(f, AeroPanelLayer.ZERO.toBuilder().edgeU(8, 4, -1000).build(),
                d, AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -1000).build()));
        assertTrue(helper, !mixed.refused().isEmpty() && dataAt(helper, f).equals(AeroPanelData.DEFAULT), "all or nothing: " + mixed.refused());
        // a seam that was already open (a printed schematic, say: the corner apart along the span) doesn't stop both
        // holders moving the corner along the chord, nor a change elsewhere on the panel
        BlockPos g = new BlockPos(4, 2, 12), h = new BlockPos(4, 2, 13);
        place(helper, g, UP).setData(new AeroPanelData(AeroPanelLayer.ZERO.toBuilder().edgeV(0, 8, -300).build(), AeroPanelLayer.ZERO));
        place(helper, h, UP);
        AeroPanelLayer gNew = dataAt(helper, g).design().toBuilder().edgeU(0, 8, -500).edgeU(8, 4, -500).build();
        AeroPanelLayer hNew = AeroPanelLayer.ZERO.toBuilder().edgeU(0, 0, -500).build();
        AeroPanelEdits.Result open = setDesigns(helper, Map.of(g, gNew, h, hNew));
        assertTrue(helper, open.refused().isEmpty() && dataAt(helper, g).design().equals(gNew) && dataAt(helper, h).design().equals(hNew),
                "an old seam doesn't block the change: " + open.refused());
        helper.succeed();
    }

    // ---- the sheet's payloads ----------------------------------------------------------------------------------

    static ServerPlayer player(GameTestHelper helper, BlockPos absolute) {
        ServerPlayer player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "aerospace_test"));
        Vec3 at = Vec3.atBottomCenterOf(absolute).add(0, 0, -2);
        player.moveTo(at.x, at.y, at.z, 0, 30);
        return player;
    }

    static WingDiagramNetwork.Outcome design(ServerPlayer player, WingDiagramEntity diagram, WingDesign d, boolean apply, int turns) {
        return WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(diagram.getId(), d.write(), apply, turns,
                java.util.Optional.ofNullable(diagram.surface())));
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void applyReshapesTheWingAsPreviewedInOneUndoableStep(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // well above the field: the server gathers panels within 8 blocks up and down, so no other test's reach it
        BlockPos base = new BlockPos(4, 30, 4);
        AeroPanelLayer handEdit = AeroPanelLayer.ZERO.toBuilder().edgeU(8, 4, -500).edgeU(0, 4, 300).build();
        List<BlockPos> wing = new ArrayList<>();
        for (int z = 0; z < 8; z++) {
            AeroPanelBlockEntity panel = place(helper, base.offset(0, 0, z), UP);
            if (z == 2) {
                panel.setData(new AeroPanelData(panel.getData().design(), handEdit));
            }
            wing.add(helper.absolutePos(base.offset(0, 0, z)));
        }
        // blocks ahead of and behind one panel: its edges stay, in the preview and the Apply alike
        helper.setBlock(base.offset(-1, 0, 5), Blocks.STONE);
        helper.setBlock(base.offset(1, 0, 5), Blocks.STONE);
        BlockPos support = helper.absolutePos(base.offset(0, 0, 3));
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(diagram);
        ServerPlayer player = player(helper, support);
        Map<BlockPos, AeroPanelData> before = new HashMap<>();
        for (BlockPos p : wing) {
            before.put(p, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData());
        }
        assertTrue(helper, diagram.design() == null, "a new sheet has no design");
        // the flight turned round: the preview and the Apply both lay the design that way
        assertTrue(helper, WingDiagramNetwork.handleSettings(player, new WingDiagramNetwork.Settings(diagram.getId(), 2)) == null, "turned");
        // the leading edge further forward than any panel reaches (held at the reach), the trailing edge tapered
        WingDesign tapered = WingDesign.of(4, -0.8, 1, 0, 0.75);
        WingPanels.Snapshot snapshot = WingPanels.gather(level, support);
        Direction wake = WingAssembly.turned(WingAssembly.defaultWake(snapshot.panels()), 2);
        WingPanels.Snapshot preview = WingDesignSampler.applied(snapshot,
                WingDesignSampler.sample(snapshot, WingAssembly.layout(snapshot.panels(), wake), tapered));
        Map<BlockPos, AeroPanelData> expected = new HashMap<>();
        for (WingPanels.Panel p : preview.panels()) {
            expected.put(p.rel().offset(snapshot.origin()), p.data());
        }
        assertTrue(helper, expected.size() == 8 && !expected.equals(before), "the preview changes the wing");

        // refused: a preview for another flight direction (the design is kept all the same), something not a design
        WingDiagramNetwork.Outcome refusedTurns = design(player, diagram, tapered, true, 0);
        assertTrue(helper, refusedTurns != null && !refusedTurns.done() && refusedTurns.message().contains("flight"),
                "a preview for another flight direction is refused: " + refusedTurns);
        assertTrue(helper, tapered.equals(diagram.design()), "the design is kept though the Apply was refused");
        CompoundTag nonsense = new CompoundTag();
        nonsense.putString("Stations", "no");
        WingDiagramNetwork.Outcome refusedDesign = WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(diagram.getId(), nonsense, true, 2, java.util.Optional.empty()));
        assertTrue(helper, refusedDesign != null && !refusedDesign.done() && tapered.equals(diagram.design()), "something that isn't a design is refused");
        // a save keeps the design and says nothing
        WingDesign other = WingDesign.of(4, 0, 1, 0.1, 0.9);
        assertTrue(helper, design(player, diagram, other, false, 2) == null && other.equals(diagram.design()), "a save");
        for (BlockPos p : wing) {
            assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(before.get(p)), "nothing applied yet");
        }

        helper.runAfterDelay(12, () -> {
            WingDiagramNetwork.Outcome applied = design(player, diagram, tapered, true, 2);
            assertTrue(helper, applied != null && applied.done(), "the design is applied: " + applied);
            assertTrue(helper, tapered.equals(diagram.design()), "the sheet keeps the design");
            for (BlockPos p : wing) {
                AeroPanelData now = ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData();
                assertTrue(helper, now.equals(expected.get(p)), "the panel at " + p + " is as the preview showed it");
                assertTrue(helper, now.offset().equals(before.get(p).offset()), "hand edits stay");
            }
            assertTrue(helper, AeroPanelSharing.mismatches(level, wing).isEmpty(), "every shared point agrees");
            // too soon after it: refused, but the design sent is kept
            WingDiagramNetwork.Outcome soon = design(player, diagram, other, true, 2);
            assertTrue(helper, soon != null && !soon.done() && soon.message().contains("soon") && other.equals(diagram.design()),
                    "a second Apply at once is refused, its design kept: " + soon);
            design(player, diagram, tapered, false, 2);
            // undo from out of reach: refused, nothing undone
            player.moveTo(player.getX() + 30, player.getY(), player.getZ());
            WingDiagramNetwork.Outcome away = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(diagram.getId(), false));
            assertTrue(helper, !away.done() && away.message().contains("reach"), "undo from afar is refused: " + away.message());
            for (BlockPos p : wing) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(expected.get(p)), "nothing undone from afar");
            }
            player.moveTo(player.getX() - 30, player.getY(), player.getZ());
            // the design travels with the sheet
            CompoundTag tag = new CompoundTag();
            diagram.save(tag);
            WingDiagramEntity copy = (WingDiagramEntity) EntityType.loadEntityRecursive(tag, level, e -> e);
            assertTrue(helper, tapered.equals(copy.design()), "saved and loaded with its design");
        });
        helper.runAfterDelay(24, () -> {
            WingDiagramNetwork.Outcome undone = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(diagram.getId(), false));
            assertTrue(helper, undone.done(), "undo from the diagram: " + undone.message());
            for (BlockPos p : wing) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(before.get(p)), "the Apply is undone in one step");
            }
            assertTrue(helper, tapered.equals(diagram.design()), "the design stays on the sheet");
            WingDiagramNetwork.Outcome redone = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(diagram.getId(), true));
            assertTrue(helper, redone.done(), "redo: " + redone.message());
            for (BlockPos p : wing) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(expected.get(p)), "the Apply is back");
            }
            ServerPlayer fresh = player(helper, support);
            WingDiagramNetwork.Outcome nothing = WingDiagramNetwork.handleUndo(fresh, new WingDiagramNetwork.Undo(diagram.getId(), false));
            assertTrue(helper, !nothing.done(), "nothing to undo for another player: " + nothing.message());
        });
        helper.runAfterDelay(40, () -> {
            WingDiagramNetwork.Outcome again = design(player, diagram, tapered, true, 2);
            assertTrue(helper, again != null && again.done() && again.message().contains("already"), "applying again changes nothing: " + again);
            helper.succeed();
        });
    }

    @GameTest(template = FIELD)
    public static void designPayloadsAreChecked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 50, 20); // apart from the other tests' wings, beyond any gathering reach
        for (int z = -1; z <= 1; z++) {
            place(helper, base.offset(0, 0, z), UP);
        }
        BlockPos support = helper.absolutePos(base);
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(diagram);
        WingDesign d = WingDesign.of(1.5, 0, 0.75, 0, 0.75);
        ServerPlayer far = player(helper, support);
        far.moveTo(far.getX() + 30, far.getY(), far.getZ());
        WingDiagramNetwork.Outcome away = design(far, diagram, d, true, 0);
        assertTrue(helper, away != null && !away.done() && design(far, diagram, d, false, 0) == null && diagram.design() == null,
                "out of reach: refused, nothing kept");
        assertTrue(helper, !WingDiagramNetwork.handleUndo(far, new WingDiagramNetwork.Undo(diagram.getId(), false)).done(), "nor undone from afar");
        ServerPlayer spectator = player(helper, support);
        spectator.setGameMode(GameType.SPECTATOR);
        assertTrue(helper, !design(spectator, diagram, d, true, 0).done() && diagram.design() == null, "a spectator changes nothing");
        ServerPlayer adventurer = player(helper, support);
        adventurer.setGameMode(GameType.ADVENTURE);
        assertTrue(helper, !design(adventurer, diagram, d, true, 0).done() && diagram.design() == null, "nor a player who may not build");
        CompoundTag tag = new CompoundTag();
        diagram.save(tag);
        tag.getCompound("Diagram").putInt("Version", 99);
        tag.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity newer = (WingDiagramEntity) EntityType.loadEntityRecursive(tag, level, e -> e);
        level.addFreshEntity(newer);
        ServerPlayer player = player(helper, support);
        assertTrue(helper, newer.hasKeptData() && !design(player, newer, d, true, 0).done() && newer.design() == null,
                "a newer Aerospace's sheet is read only");
        newer.discard();
        // a place the player may not change (here: outside the world border, moved away for a moment)
        var border = level.getWorldBorder();
        double cx = border.getCenterX(), cz = border.getCenterZ(), size = border.getSize();
        WingDiagramNetwork.Outcome guarded;
        try {
            border.setCenter(support.getX() + 1000, support.getZ() + 1000);
            border.setSize(16);
            guarded = design(player, diagram, d, true, 0);
        } finally {
            border.setCenter(cx, cz);
            border.setSize(size);
        }
        assertTrue(helper, !guarded.done() && guarded.message().contains("may not") && diagram.design() == null,
                "a protected place changes nothing: " + guarded);
        // the sheet may be changed but a panel of the wing may not: the whole Apply is refused
        Map<BlockPos, AeroPanelData> was = new HashMap<>();
        for (int z = -1; z <= 1; z++) {
            was.put(support.offset(0, 0, z), ((AeroPanelBlockEntity) level.getBlockEntity(support.offset(0, 0, z))).getData());
        }
        WingDiagramNetwork.Outcome panelGuarded;
        try {
            border.setCenter(support.getX() + 0.5, support.getZ() + 0.5);
            border.setSize(1);
            panelGuarded = design(player, diagram, d, true, 0);
        } finally {
            border.setCenter(cx, cz);
            border.setSize(size);
        }
        assertTrue(helper, !panelGuarded.done() && panelGuarded.message().contains("may not be changed"), "a protected panel: " + panelGuarded);
        was.forEach((pos, data) -> assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(pos)).getData().equals(data), "nothing changed"));
        // a sheet with no wing under it
        BlockPos stone = helper.absolutePos(base.offset(0, 12, 0));
        level.setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        WingDiagramEntity bare = new WingDiagramEntity(level, stone.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(bare);
        ServerPlayer up = player(helper, stone);
        WingDiagramNetwork.Outcome noWing = design(up, bare, d, true, 0);
        assertTrue(helper, !noWing.done() && noWing.message().contains("no wing"), "no wing here: " + noWing);
        bare.discard();
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void aWingTheReachCutsIsRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // halves across an 11-block fuselage; from a sheet on one half, the other lies (mostly) beyond the box
        BlockPos base = new BlockPos(4, 70, 12); // apart from the other tests' wings
        for (int z = 6; z <= 20; z++) {
            place(helper, base.offset(0, 0, z), UP);
            place(helper, base.offset(0, 0, -z), UP);
        }
        for (int z : new int[] {12, 6}) {
            BlockPos support = helper.absolutePos(base.offset(0, 0, z));
            WingPanels.Snapshot s = WingPanels.gather(level, support);
            Direction wake = WingAssembly.defaultWake(s.panels());
            WingDesignSampler.Result r = WingDesignSampler.sample(s, WingAssembly.layout(s.panels(), wake), WingDesign.of(20.5, 0, 1, 0, 0.5));
            assertTrue(helper, r.refusal() != null, "a sheet at z " + z + " sees only part of the wing: refused");
        }
        // and with a dihedral step beyond the box: the outer sections a layer up
        BlockPos step = new BlockPos(14, 70, 12);
        for (int z = -16; z <= 16; z++) {
            place(helper, step.offset(0, Math.abs(z) > 10 ? 1 : 0, z), UP);
        }
        WingPanels.Snapshot s = WingPanels.gather(level, helper.absolutePos(step.offset(0, 0, -6)));
        WingDesignSampler.Result r = WingDesignSampler.sample(s, WingAssembly.layout(s.panels(), Direction.EAST), WingDesign.of(16.5, 0, 1, 0, 0.5));
        assertTrue(helper, r.refusal() != null, "a step beyond the box: refused");
        helper.succeed();
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void applyWorksOnACraft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 2, 4);
        List<BlockPos> blocks = new ArrayList<>();
        for (int z = 0; z < 3; z++) {
            place(helper, base.offset(0, 0, z), UP);
            blocks.add(helper.absolutePos(base.offset(0, 0, z)));
        }
        BlockPos a = blocks.getFirst(), b = blocks.getLast();
        WingDiagramEntity sheet = new WingDiagramEntity(level, blocks.get(1).above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(sheet);
        ServerPlayer player = player(helper, blocks.get(1));
        dev.ryanhcode.sable.sublevel.ServerSubLevel craft = dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(level, a, blocks,
                new dev.ryanhcode.sable.companion.math.BoundingBox3i(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ()));
        helper.runAfterDelay(6, () -> {
            assertTrue(helper, !sheet.isRemoved() && dev.ryanhcode.sable.Sable.HELPER.getContaining(sheet) == craft, "the sheet rides on the craft");
            BlockPos support = sheet.getPos().below();
            WingPanels.Snapshot s = WingPanels.gather(level, support);
            assertTrue(helper, s.onCraft() && s.panels().size() == 3, "the wing on the craft: " + s.panels().size());
            int turns = WingDiagramEntity.craftTurns(level, sheet.getPos());
            Direction wake = WingAssembly.turned(WingAssembly.defaultWake(s.panels()), turns);
            WingDesign d = WingDesign.of(1.5, 0, 0.75, 0.1, 0.6);
            WingPanels.Snapshot preview = WingDesignSampler.applied(s, WingDesignSampler.sample(s, WingAssembly.layout(s.panels(), wake), d));
            WingDiagramNetwork.Outcome done = design(player, sheet, d, true, turns);
            assertTrue(helper, done != null && done.done(), "applied on the craft: " + done);
            for (WingPanels.Panel p : preview.panels()) {
                BlockPos at = p.rel().offset(s.origin());
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(at)).getData().equals(p.data()), "the craft's panel at " + at + " as previewed");
            }
        });
        helper.runAfterDelay(30, helper::succeed);
    }

    @GameTest(template = FIELD)
    public static void sheetsKeepTheirDesignAcrossFormats(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos support = helper.absolutePos(new BlockPos(4, 2, 4));
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        WingDesign d = WingDesign.of(3, 0, 1, 0.25, 0.75);
        diagram.setDesign(d);
        CompoundTag tag = new CompoundTag();
        diagram.save(tag);
        assertTrue(helper, tag.getCompound("Diagram").getInt("Version") == WingDiagramEntity.VERSION
                && tag.getCompound("Diagram").contains("Design"), "saved with its design: " + tag.getCompound("Diagram"));
        // a sheet of format 1 had no design
        CompoundTag v1 = tag.copy();
        v1.getCompound("Diagram").putInt("Version", 1);
        v1.getCompound("Diagram").remove("Design");
        v1.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity old = (WingDiagramEntity) EntityType.loadEntityRecursive(v1, level, e -> e);
        assertTrue(helper, old != null && !old.hasKeptData() && old.design() == null, "a format 1 sheet loads with no design");
        // a newer format's sheet keeps what it holds, design included, and shows none
        CompoundTag v99 = tag.copy();
        v99.getCompound("Diagram").putInt("Version", 99);
        v99.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity newer = (WingDiagramEntity) EntityType.loadEntityRecursive(v99, level, e -> e);
        assertTrue(helper, newer.hasKeptData() && newer.design() == null, "a newer sheet shows no design");
        CompoundTag again = new CompoundTag();
        newer.save(again);
        assertTrue(helper, again.getCompound("Diagram").getInt("Version") == 99
                && again.getCompound("Diagram").getCompound("Design").equals(tag.getCompound("Diagram").getCompound("Design")),
                "and writes its design back unchanged");
        helper.succeed();
    }
}
