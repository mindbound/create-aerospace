package io.github.mindbound.createaerospace.gametest;

import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.Airfoil;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Section;
import io.github.mindbound.createaerospace.aero.Strip;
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
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.EMPTY;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.FRAMES;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.Placed;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.UP;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertWhole;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.dataAt;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.design;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.player;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.sample;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.setDesigns;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.snapshot;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.wing;

/**
 * The wing design diagram, part 3: a design's section (saving it, refusing what is wrong), laying it onto the panels'
 * heights (every point, every frame, read back by the strips as designed, taper steps, slots, flaps, stacked layers
 * and dihedral, what keeps its heights, hand edits on top), the edit service's height checks, and Apply on the ground
 * and on a craft.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingSectionGameTests {

    private WingSectionGameTests() {}

    private static final int SCALE = AeroPanelShape.SCALE;
    /** A section 40 % thick: over eight blocks, taller than a panel's reach. */
    static final Airfoil TALL = Airfoil.naca("0021").moved(Airfoil.Handle.UPPER, 2, 1, true, false);

    // ---- helpers ---------------------------------------------------------------------------------------------

    static WingDesign asBuilt(WingPanels.Snapshot s) {
        return WingDesignSampler.asBuilt(s, WingAssembly.layout(s.panels(), Direction.EAST));
    }

    /** {top, bottom} of the world surfaces (block-relative to the panel's layer) of panel k's point (i, j), and its shown x and z. */
    static double[] surfaceAt(WingPanels.Snapshot s, int k, int i, int j) {
        WingPanels.Panel p = s.panels().get(k);
        AeroPanelShape shape = p.data().shape();
        Vec3 o = Vec3.atLowerCornerOf(p.rel());
        Vec3 up = AeroPanelFrame.position(p.axes(), shape.u(i, j) * 8, shape.v(i, j) * 8, shape.upper(i, j)).add(o);
        Vec3 lo = AeroPanelFrame.position(p.axes(), shape.u(i, j) * 8, shape.v(i, j) * 8, shape.lower(i, j)).add(o);
        return new double[] {Math.max(up.y, lo.y) - p.rel().getY(), Math.min(up.y, lo.y) - p.rel().getY(), up.x, up.z};
    }

    /** The nominal (x, z) of panel k's point (i, j), in eighths, with its layer, as a key. */
    private static String key(WingPanels.Snapshot s, int k, int i, int j) {
        WingPanels.Panel p = s.panels().get(k);
        Vec3 n = AeroPanelFrame.position(p.axes(), i, j, 0).add(Vec3.atLowerCornerOf(p.rel()));
        return Math.round(n.x * 8) + "," + Math.round(n.z * 8) + "," + p.rel().getY();
    }

    /**
     * Every grid point's world surfaces by its nominal place (x and z in eighths, the layer), checking that every
     * panel holding a point shows it the same (panels facing up and down included).
     */
    static Map<String, double[]> surfaces(GameTestHelper helper, WingPanels.Snapshot s, String what) {
        Map<String, double[]> out = new HashMap<>();
        for (int k = 0; k < s.panels().size(); k++) {
            if (s.panels().get(k).axes().facing().getAxis() != Direction.Axis.Y) {
                continue;
            }
            for (int j = 0; j <= 8; j++) {
                for (int i = 0; i <= 8; i++) {
                    double[] v = surfaceAt(s, k, i, j);
                    double[] seen = out.putIfAbsent(key(s, k, i, j), v);
                    if (seen != null) {
                        assertTrue(helper, Math.abs(seen[0] - v[0]) < 1e-9 && Math.abs(seen[1] - v[1]) < 1e-9,
                                what + ": a shared point's heights differ at " + key(s, k, i, j) + ": " + seen[0] + "/" + seen[1] + " vs " + v[0] + "/" + v[1]);
                    }
                }
            }
        }
        return out;
    }

    /** The world surfaces at nominal (x, z) in layer y. */
    static double[] at(Map<String, double[]> surfaces, double x, double z, int y) {
        double[] v = surfaces.get(Math.round(x * 8) + "," + Math.round(z * 8) + "," + y);
        if (v == null) {
            throw new IllegalArgumentException("no point at " + x + ", " + z + ", " + y);
        }
        return v;
    }

    /** The section's {top, bottom} at xi over a chord c, at incidence (degrees), as the sampler lays it, raw-rounded. */
    private static double[] laid(Airfoil a, double xi, double c, double incidence) {
        double tau = StrictMath.tan(Math.toRadians(incidence)), k = 1 + tau * tau, h = 0.5 - c * tau * (xi - 0.25);
        double up = Math.round((h + c * k * (a.camber(xi) + a.thickness(xi) / 2)) * SCALE) / (double) SCALE;
        double lo = Math.round((h + c * k * (a.camber(xi) - a.thickness(xi) / 2)) * SCALE) / (double) SCALE;
        return new double[] {up, lo};
    }

    private static boolean near(double[] got, double[] want, int raws) {
        return Math.abs(got[0] - want[0]) <= raws / (double) SCALE + 1e-12 && Math.abs(got[1] - want[1]) <= raws / (double) SCALE + 1e-12;
    }

    static String show(double[] v) {
        return String.format("%.5f/%.5f", v[0], v[1]);
    }

    // ---- the section in a design -------------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void sectionsSaveAndRefuseWhatIsWrong(GameTestHelper helper) {
        WingDesign plain = WingDesign.of(6, 0, 2, 0.5, 1.5);
        WingDesign d = plain.withSection(Airfoil.naca("2412"), 2.5);
        assertTrue(helper, d.incidence() == 2.5 && d.section().equals(Airfoil.naca("2412")), "a section and incidence: " + d);
        assertTrue(helper, d.equals(WingDesign.read(d.write())), "saved and read back exactly");
        WingDesign odd = plain.withSection(Airfoil.naca("4415").moved(Airfoil.Handle.UPPER, 3, 0.01234, false, false), -7.123456);
        assertTrue(helper, odd.equals(WingDesign.read(odd.write())) && odd.incidence() == Math.round(-7.123456 * 1024) / 1024.0,
                "a dragged section and an odd incidence too: " + odd.incidence());
        assertTrue(helper, plain.equals(WingDesign.read(plain.write())) && WingDesign.read(plain.write()).section() == null,
                "a design without one reads with none");
        assertTrue(helper, !plain.write().contains("Section") && !d.withSection(d.section(), 0).write().contains("Incidence"),
                "nothing written that isn't there");
        assertTrue(helper, plain.withSection(null, 5).incidence() == 0 && new WingDesign(plain.stations(), null, 5).incidence() == 0,
                "no incidence without a section");
        assertTrue(helper, plain.withSection(Airfoil.naca("0012"), 25).incidence() == WingDesign.MAX_INCIDENCE, "held to the limit");
        // every way of breaking the section makes the whole design null
        List<CompoundTag> bad = new ArrayList<>();
        CompoundTag notCompound = d.write();
        notCompound.putString("Section", "NACA 2412");
        bad.add(notCompound);
        CompoundTag version = d.write();
        version.getCompound("Section").putInt("Version", 2);
        bad.add(version);
        CompoundTag five = d.write();
        five.getCompound("Section").getList("Camber", 6).remove(0);
        bad.add(five);
        CompoundTag thick = d.write();
        ListTag t = thick.getCompound("Section").getList("Thickness", 6);
        t.set(2, DoubleTag.valueOf(0.5));
        bad.add(thick);
        CompoundTag nose = d.write();
        nose.getCompound("Section").putDouble("Nose", Double.NaN);
        bad.add(nose);
        CompoundTag noTail = d.write();
        noTail.getCompound("Section").remove("Tail");
        bad.add(noTail);
        CompoundTag steep = d.write();
        steep.putDouble("Incidence", 11);
        bad.add(steep);
        CompoundTag nan = d.write();
        nan.putDouble("Incidence", Double.NaN);
        bad.add(nan);
        for (int k = 0; k < bad.size(); k++) {
            assertTrue(helper, WingDesign.read(bad.get(k)) == null, "bad section " + k + " refused: " + bad.get(k));
        }
        // the planform's edits keep the section
        for (WingDesign.Preset preset : WingDesign.Preset.values()) {
            WingDesign p = d.preset(preset);
            assertTrue(helper, p != null && d.section().equals(p.section()) && p.incidence() == 2.5, preset + " keeps the section");
        }
        WingDesign split = d.split(0);
        assertTrue(helper, d.section().equals(split.section()) && split.incidence() == 2.5, "split keeps it");
        assertTrue(helper, d.section().equals(split.merge(0).section()), "merge keeps it");
        assertTrue(helper, d.section().equals(d.withEdges(1, 6, 0.4, 1.4).section()), "an edit keeps it");
        assertTrue(helper, Math.abs(plain.meanChord() - 1.5) < 1e-12, "the mean chord: " + plain.meanChord());
        helper.succeed();
    }

    // ---- laying it -------------------------------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void aSectionLaysOntoEveryPoint(GameTestHelper helper) {
        WingPanels.Snapshot s = snapshot(wing(2, -6, 5, UP), Map.of());
        Airfoil a = Airfoil.naca("0012");
        WingDesignSampler.Result r = sample(s, asBuilt(s).withSection(a, 0));
        assertTrue(helper, r.refusal() == null && r.heightsKept() == 0 && r.handShaped() == 0 && r.designs().size() == 24,
                "every panel takes the section: " + r.designs().size() + ", kept " + r.heightsKept());
        WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
        assertWhole(helper, after, "laid");
        Map<String, double[]> surf = surfaces(helper, after, "laid");
        int checked = 0;
        for (int k = 0; k < after.panels().size(); k++) {
            for (int j = 0; j <= 8; j++) {
                for (int i = 0; i <= 8; i++) {
                    double[] v = surfaceAt(after, k, i, j);
                    double[] want = laid(a, v[2] / 2, 2, 0);
                    assertTrue(helper, near(v, want, 1), "the point at x " + v[2] + ": " + show(v) + " for " + show(want));
                    checked++;
                }
            }
        }
        for (int z = -6; z <= 6; z++) {
            double[] le = at(surf, 0, z, 0);
            assertTrue(helper, le[0] == 0.5 && le[1] == 0.5, "the leading edge is closed at the block's middle: " + show(le));
            double[] te = at(surf, 2, z, 0);
            assertTrue(helper, Math.abs(te[0] - te[1] - 2 * a.tail()) < 2.0 / SCALE, "the trailing edge is the section's: " + show(te));
        }
        assertTrue(helper, checked == 24 * 81, "every point checked");
        // no section: the heights stay bit for bit
        WingPanels.Snapshot plain = WingDesignSampler.applied(after, sample(after, asBuilt(after)));
        for (int k = 0; k < after.panels().size(); k++) {
            AeroPanelLayer was = after.panels().get(k).data().design(), now = plain.panels().get(k).data().design();
            assertTrue(helper, java.util.Arrays.equals(was.rawUpper(), now.rawUpper()) && java.util.Arrays.equals(was.rawLower(), now.rawLower()),
                    "a design without a section keeps the heights");
        }
        assertTrue(helper, sample(after, asBuilt(after).withSection(a, 0)).designs().isEmpty(), "laying it again changes nothing");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void everyFrameAndFacingLaysTheSameSurface(GameTestHelper helper) {
        Airfoil a = Airfoil.naca("2412");
        Map<String, double[]> reference = null;
        for (BlockState state : FRAMES) {
            WingPanels.Snapshot s = snapshot(wing(2, -6, 5, state), Map.of());
            WingDesignSampler.Result r = sample(s, asBuilt(s).withSection(a, 4));
            assertTrue(helper, r.refusal() == null && r.heightsKept() == 0, state + ": laid");
            Map<String, double[]> surf = surfaces(helper, WingDesignSampler.applied(s, r), state.toString());
            if (reference == null) {
                reference = surf;
                double[] mid = at(surf, 1, 0.5, 0), want = laid(a, 0.5, 2, 4);
                assertTrue(helper, near(mid, want, 1), "mid-chord as laid: " + show(mid) + " for " + show(want));
                continue;
            }
            assertTrue(helper, surf.keySet().equals(reference.keySet()), state + ": the same points");
            for (Map.Entry<String, double[]> e : reference.entrySet()) {
                double[] v = surf.get(e.getKey());
                assertTrue(helper, Math.abs(v[0] - e.getValue()[0]) < 1e-9 && Math.abs(v[1] - e.getValue()[1]) < 1e-9,
                        state + ": the surface at " + e.getKey() + " is " + show(v) + ", facing up " + show(e.getValue()));
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theStripsReadTheDesignedSection(GameTestHelper helper) {
        WingPanels.Snapshot s = snapshot(wing(2, -6, 5, UP), Map.of());
        WingDesign built = asBuilt(s);
        for (String id : new String[] {"0021", "2412"}) {
            Airfoil a = Airfoil.naca(id);
            Section want = a.section(17);
            for (double incidence : new double[] {0, 6, 10}) {
                WingPanels.Snapshot after = WingDesignSampler.applied(s, sample(s, built.withSection(a, incidence)));
                LiftingSystem system = WingAssembly.build(after.panels(), Direction.EAST).system();
                int mid = 0;
                for (int k = 0; k < system.size(); k++) {
                    Strip st = system.strip(k);
                    if (Math.abs(st.quarterChord().getZ()) > 4) {
                        continue; // the tips' strips
                    }
                    mid++;
                    String what = id + " at " + incidence + " deg, strip " + k;
                    Section got = st.section();
                    assertTrue(helper, Math.abs(got.thickness() - want.thickness()) < 5e-4, what + ": t/c " + got.thickness() + " for " + want.thickness());
                    assertTrue(helper, Math.abs(got.camber() - want.camber()) < 0.002, what + ": camber " + got.camber() + " for " + want.camber());
                    assertTrue(helper, Math.abs(Math.toDegrees(got.zeroLiftAngle() - want.zeroLiftAngle())) < 0.2,
                            what + ": zero lift " + Math.toDegrees(got.zeroLiftAngle()) + " for " + Math.toDegrees(want.zeroLiftAngle()));
                    double angle = Math.toDegrees(-Math.asin(st.chordDir().getY()));
                    assertTrue(helper, Math.abs(angle - incidence) < 0.05, what + ": the chord at " + angle + " deg");
                }
                assertTrue(helper, mid >= 8 * 8, id + ": mid-span strips read: " + mid);
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void taperStepsKeepEveryRunsNoseClosed(GameTestHelper helper) {
        Airfoil a = Airfoil.naca("0012");
        // a stepped taper with the leading edges in line: 3 deep at the root, 2 outboard
        List<Placed> stepped = new ArrayList<>();
        for (int z = -6; z <= 5; z++) {
            int depth = Math.abs(z + 0.5) < 3 ? 3 : 2;
            for (int x = 0; x < depth; x++) {
                stepped.add(new Placed(new BlockPos(x, 0, z), UP));
            }
        }
        WingPanels.Snapshot s = snapshot(stepped, Map.of());
        WingDesignSampler.Result r = sample(s, asBuilt(s).withSection(a, 0));
        assertTrue(helper, r.refusal() == null && r.heightsKept() == 0, "the stepped wing takes it");
        Map<String, double[]> surf = surfaces(helper, WingDesignSampler.applied(s, r), "stepped");
        for (int z : new int[] {3, -3}) {
            double[] le = at(surf, 0, z, 0), te = at(surf, 2, z, 0), mid = at(surf, 1, z, 0);
            assertTrue(helper, le[0] == le[1], "both noses closed on the step line: " + show(le));
            assertTrue(helper, near(te, laid(a, 1, 2, 0), 1), "the shorter run's trailing edge on the step line: " + show(te));
            assertTrue(helper, near(mid, laid(a, 1 / 2.0, 2, 0), 1), "all along its chord, the shorter run's: " + show(mid));
        }
        // a 1-deep staircase touching at corners: each corner is one's nose and another's tail, and the nose wins
        List<Placed> stairs = new ArrayList<>();
        for (int z = -6; z <= 5; z++) {
            stairs.add(new Placed(new BlockPos(z < 0 ? -z - 1 : z, 0, z), UP));
        }
        WingPanels.Snapshot v = snapshot(stairs, Map.of());
        Map<String, double[]> vs = surfaces(helper, WingDesignSampler.applied(v, sample(v, asBuilt(v).withSection(a, 0))), "stairs");
        for (int z = 1; z <= 5; z++) {
            double[] corner = at(vs, z, z, 0);
            assertTrue(helper, corner[0] == 0.5 && corner[1] == 0.5, "the stair's corner is the next one's nose: " + show(corner));
        }
        // a 2-deep staircase, each column a block behind the last
        List<Placed> deep = new ArrayList<>();
        for (int z = -6; z <= 5; z++) {
            int x0 = z < 0 ? -z - 1 : z;
            deep.add(new Placed(new BlockPos(x0, 0, z), UP));
            deep.add(new Placed(new BlockPos(x0 + 1, 0, z), UP));
        }
        WingPanels.Snapshot d = snapshot(deep, Map.of());
        Airfoil cambered = Airfoil.naca("2412");
        WingPanels.Snapshot dAfter = WingDesignSampler.applied(d, sample(d, asBuilt(d).withSection(cambered, 0)));
        Map<String, double[]> ds = surfaces(helper, dAfter, "2-deep stairs");
        for (int z = 1; z <= 5; z++) {
            double[] nose = at(ds, z, z, 0), tail = at(ds, z + 1, z, 0);
            // closed, but for the one-step floor: the inner run passes through this point inside its chord
            assertTrue(helper, nose[0] - nose[1] <= 1.0 / SCALE + 1e-12, "the outer run's nose is closed: " + show(nose));
            assertTrue(helper, near(tail, laid(cambered, 1, 2, 0), 1), "the inner run's tail is its own: " + show(tail));
        }
        // the creases where the runs meet move each strip's zero-lift angle only a little
        LiftingSystem system = WingAssembly.build(dAfter.panels(), Direction.EAST).system();
        double want = Math.toDegrees(cambered.section(17).zeroLiftAngle());
        for (int k = 0; k < system.size(); k++) {
            double got = Math.toDegrees(system.strip(k).section().zeroLiftAngle());
            assertTrue(helper, Math.abs(got - want) < 0.5, "strip " + k + " zero lift " + got + " for " + want);
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void slotsFlapsAndStackedLayersEachGetTheSection(GameTestHelper helper) {
        Airfoil a = Airfoil.naca("0012");
        // a slotted flap: the wing 2 deep, a gap, the flap, joined at the ends
        List<Placed> slotted = new ArrayList<>(wing(2, -4, 3, UP));
        for (int z = -4; z <= 3; z++) {
            slotted.add(new Placed(new BlockPos(3, 0, z), UP));
            if (z == -4 || z == 3) {
                slotted.add(new Placed(new BlockPos(2, 0, z), UP));
            }
        }
        WingPanels.Snapshot s = snapshot(slotted, Map.of());
        WingAssembly.Layout layout = WingAssembly.layout(s.panels(), Direction.EAST);
        for (int k = 0; k < s.panels().size(); k++) {
            assertTrue(helper, layout.wing()[k] == layout.reference(), "the flap is the main wing's");
        }
        WingDesignSampler.Result r = sample(s, asBuilt(s).withSection(a, 0));
        assertTrue(helper, r.refusal() == null && r.heightsKept() == 0, "the slotted wing takes it");
        Map<String, double[]> surf = surfaces(helper, WingDesignSampler.applied(s, r), "slotted");
        assertTrue(helper, at(surf, 0, 0.5, 0)[0] == 0.5 && at(surf, 0, 0.5, 0)[1] == 0.5, "the wing's nose closed");
        assertTrue(helper, near(at(surf, 2, 0.5, 0), laid(a, 1, 2, 0), 1), "the wing's own tail at the slot");
        assertTrue(helper, at(surf, 3, 0.5, 0)[0] == 0.5 && at(surf, 3, 0.5, 0)[1] == 0.5, "the flap's nose closed");
        assertTrue(helper, near(at(surf, 3.5, 0.5, 0), laid(a, 0.5, 1, 0), 1), "the flap's own section");
        assertTrue(helper, near(at(surf, 2, -3.5, 0), laid(a, 0.5, 4, 0), 1), "the end columns one section over 4 blocks");
        // a flap tucked under the trailing edge, a layer down
        List<Placed> flapped = new ArrayList<>(wing(3, -6, 5, UP));
        for (int z = -4; z <= 3; z++) {
            for (int x = 2; x <= 3; x++) {
                flapped.add(new Placed(new BlockPos(x, -1, z), UP));
            }
        }
        WingPanels.Snapshot f = snapshot(flapped, Map.of());
        Map<String, double[]> fs = surfaces(helper, WingDesignSampler.applied(f, sample(f, asBuilt(f).withSection(a, 0))), "flapped");
        assertTrue(helper, near(at(fs, 1.5, 0.5, 0), laid(a, 0.5, 3, 0), 1), "the wing over 3 blocks");
        assertTrue(helper, at(fs, 2, 0.5, -1)[0] == 0.5 && at(fs, 2, 0.5, -1)[1] == 0.5, "the flap's nose closed in its layer");
        assertTrue(helper, near(at(fs, 3, 0.5, -1), laid(a, 0.5, 2, 0), 1), "the flap's own section");
        // dihedral steps: each run's quarter chord at its own block's middle
        List<Placed> placed = new ArrayList<>();
        for (int z = -3; z <= 2; z++) {
            placed.add(new Placed(new BlockPos(0, 0, z), UP));
        }
        for (int z : new int[] {-6, -5, -4, 3, 4, 5}) {
            placed.add(new Placed(new BlockPos(0, 1, z), UP));
        }
        WingPanels.Snapshot h = snapshot(placed, Map.of());
        WingDesignSampler.Result rh = sample(h, WingDesign.of(6, 0, 1, 0, 1).withSection(a, 6));
        assertTrue(helper, rh.refusal() == null && rh.heightsKept() == 0, "both steps take it");
        Map<String, double[]> hs = surfaces(helper, WingDesignSampler.applied(h, rh), "dihedral");
        for (int[] zy : new int[][] {{0, 0}, {-2, 0}, {4, 1}, {-5, 1}}) {
            double[] q = at(hs, 0.25, zy[0] + 0.5, zy[1]), le = at(hs, 0, zy[0] + 0.5, zy[1]);
            assertTrue(helper, Math.abs((q[0] + q[1]) / 2 - 0.5) <= 1.0 / SCALE, "the quarter chord at the middle, layer " + zy[1] + ": " + show(q));
            assertTrue(helper, near(le, laid(a, 0, 1, 6), 1), "the nose raised by the incidence: " + show(le));
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void heightsAreKeptWhereTheyMust(GameTestHelper helper) {
        Airfoil a = Airfoil.naca("0012");
        // a run with a panel outside the design keeps its heights whole (Strips would read it as one element)
        WingPanels.Snapshot s = snapshot(wing(3, -6, 5, UP), Map.of());
        WingDesignSampler.Result r = sample(s, WingDesign.of(6, 0, 3, 0, 1).withSection(a, 0));
        assertTrue(helper, r.count(WingDesignSampler.Mark.OUTSIDE) == 2 && r.heightsKept() == 4,
                "the outer columns' runs keep their heights: outside " + r.count(WingDesignSampler.Mark.OUTSIDE) + ", kept " + r.heightsKept());
        WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
        for (int k = 0; k < s.panels().size(); k++) {
            int z = s.panels().get(k).rel().getZ();
            AeroPanelLayer was = s.panels().get(k).data().design(), now = after.panels().get(k).data().design();
            boolean same = java.util.Arrays.equals(was.rawUpper(), now.rawUpper()) && java.util.Arrays.equals(was.rawLower(), now.rawLower());
            assertTrue(helper, same == (z == 5 || z == -6), "heights kept only in the outer columns, at z " + z);
        }
        // the heights follow the new, tapered chord: the strips read the section's own thickness
        LiftingSystem tapered = WingAssembly.build(after.panels(), Direction.EAST).system();
        int read = 0;
        for (int k = 0; k < tapered.size(); k++) {
            Strip st = tapered.strip(k);
            if (Math.abs(st.quarterChord().getZ()) < 4.5) {
                read++;
                assertTrue(helper, Math.abs(st.section().thickness() - a.section(25).thickness()) < 2e-3,
                        "a tapered strip reads t/c " + st.section().thickness() + " at chord " + st.chord());
            }
        }
        assertTrue(helper, read >= 9 * 8, "tapered strips read: " + read);
        // design layers that differ at shared points (a printed schematic) are joined again by the section
        List<Placed> seamed = new ArrayList<>(wing(1, -4, 3, UP));
        AeroPanelLayer.Builder raised = AeroPanelData.DEFAULT.design().toBuilder();
        for (int j = 0; j <= 8; j++) {
            for (int i = 0; i <= 8; i++) {
                raised.upper(i, j, 4700);
            }
        }
        int middle = 4; // the panel at z = 0
        seamed.set(middle, new Placed(new BlockPos(0, 0, 0), UP, new AeroPanelData(raised.build(), AeroPanelLayer.ZERO)));
        WingPanels.Snapshot sm = snapshot(seamed, Map.of());
        WingDesignSampler.Result rs = sample(sm, asBuilt(sm).withSection(a, 0));
        Map<String, double[]> healed = surfaces(helper, WingDesignSampler.applied(sm, rs), "joined");
        assertTrue(helper, rs.pointsKept() == 0 && near(at(healed, 0.5, 0, 0), laid(a, 0.5, 1, 0), 1), "the seam is joined: " + show(at(healed, 0.5, 0, 0)));
        // hand edits that differ at shared points stay as they are, on top of one section under all of them
        List<Placed> handSeam = new ArrayList<>(wing(1, -4, 3, UP));
        AeroPanelLayer.Builder lifted = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 0; j <= 8; j++) {
            for (int i = 0; i <= 8; i++) {
                lifted.upper(i, j, 100);
            }
        }
        handSeam.set(middle, new Placed(new BlockPos(0, 0, 0), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), lifted.build())));
        WingPanels.Snapshot hs = snapshot(handSeam, Map.of());
        WingDesignSampler.Result rh = sample(hs, asBuilt(hs).withSection(a, 0));
        WingPanels.Snapshot hsAfter = WingDesignSampler.applied(hs, rh);
        for (int j : new int[] {0, 4, 8}) {
            double[] lifted0 = surfaceAt(hsAfter, middle, 4, j), beside = surfaceAt(hsAfter, middle + (j == 0 ? -1 : 1), 4, 8 - j);
            assertTrue(helper, rh.pointsKept() == 0 && near(new double[] {lifted0[0] - 100.0 / SCALE, lifted0[1]}, laid(a, 0.5, 1, 0), 1)
                    && (j == 4 || near(beside, laid(a, 0.5, 1, 0), 1)), "the section under the hand seam: " + rh.pointsKept() + ", " + show(lifted0) + ", " + show(beside));
        }
        // a fin beside the tip is no reason to keep the tip's heights
        List<Placed> finned = new ArrayList<>(wing(1, -4, 3, UP));
        finned.add(new Placed(new BlockPos(0, 0, 4), frame(Direction.SOUTH, 0, false)));
        WingPanels.Snapshot fs = snapshot(finned, Map.of());
        Map<String, double[]> fsurf = surfaces(helper, WingDesignSampler.applied(fs, sample(fs, asBuilt(fs).withSection(a, 0))), "finned");
        assertTrue(helper, near(at(fsurf, 0.5, 4, 0), laid(a, 0.5, 1, 0), 1), "the tip beside the fin takes the section: " + show(at(fsurf, 0.5, 4, 0)));
        // a section taller than a panel's reach fits at no height: kept whole, nothing changed
        WingPanels.Snapshot big = snapshot(wing(8, -2, 1, UP), Map.of());
        WingDesignSampler.Result rb = sample(big, asBuilt(big).withSection(TALL, 0));
        assertTrue(helper, rb.refusal() == null && rb.designs().isEmpty() && rb.heightsKept() == 32,
                "an 8-block chord 40 % thick keeps its heights: " + rb.designs().size() + ", kept " + rb.heightsKept());
        // a hand edit bringing an out-of-range trailing edge back in range doesn't count: the section is laid where it fits
        // on its own, or clearing the edit would leave a clamped one
        List<Placed> raisedTail = new ArrayList<>();
        AeroPanelLayer.Builder up = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 0; j <= 8; j++) {
            for (int i = 0; i <= 8; i++) { // the whole wing raised by hand: with it, every point of the section is in range
                up.upper(i, j, 1024).lower(i, j, 1024);
            }
        }
        for (int z = -1; z <= 0; z++) {
            for (int x = 0; x < 8; x++) {
                raisedTail.add(new Placed(new BlockPos(x, 0, z), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), up.build())));
            }
        }
        WingPanels.Snapshot rt = snapshot(raisedTail, Map.of());
        WingDesignSampler.Result rr = sample(rt, asBuilt(rt).withSection(a, 10));
        int lowest = Integer.MAX_VALUE;
        for (AeroPanelLayer l : rr.designs().values()) {
            for (short v : l.rawLower()) {
                lowest = Math.min(lowest, v);
            }
        }
        assertTrue(helper, rr.heightsKept() == 0 && rr.designs().size() == 16 && rr.count(WingDesignSampler.Mark.HELD) == 16
                && Math.abs(lowest - AeroPanelShape.MIN_RAW) <= 1 && lowest >= AeroPanelShape.MIN_RAW, "laid just inside the limit, and marked: " + lowest);
        // a taper to the shortest tip chord: no cell without thickness anywhere
        WingPanels.Snapshot tp = snapshot(wing(1, -6, 5, UP), Map.of());
        WingPanels.Snapshot tpAfter = WingDesignSampler.applied(tp, sample(tp, WingDesign.of(6, 0, 1, 15 / 32.0, 17 / 32.0).withSection(a, 0)));
        assertWhole(helper, tpAfter, "pointed");
        for (WingPanels.Panel p : tpAfter.panels()) {
            for (int ci = 0; ci < 8; ci++) {
                for (int cj = 0; cj < 8; cj++) {
                    assertTrue(helper, !p.data().shape().isCellEmpty(ci, cj), "a cell with no thickness at " + p.rel());
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void handEditsStayOnTopAndPinnedPanelsGetHeights(GameTestHelper helper) {
        Airfoil a = Airfoil.naca("0012");
        List<Placed> edited = new ArrayList<>(wing(1, -4, 3, UP));
        // a bump inside one panel, and a nose thinned by hand on another: both stay on top of the section
        AeroPanelLayer.Builder bump = AeroPanelLayer.ZERO.toBuilder(), thin = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 1; j <= 7; j++) {
            for (int i = 1; i <= 7; i++) {
                bump.upper(i, j, 410).lower(i, j, 410);
            }
            thin.upper(0, j, -246);
        }
        edited.set(4, new Placed(new BlockPos(0, 0, 0), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), bump.build())));
        edited.set(6, new Placed(new BlockPos(0, 0, 2), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), thin.build())));
        WingPanels.Snapshot s = snapshot(edited, Map.of());
        WingDesignSampler.Result r = sample(s, asBuilt(s).withSection(a, 0));
        assertTrue(helper, r.refusal() == null && r.heightsKept() == 0 && r.handShaped() == 2, "laid, two hand-shaped: " + r.handShaped());
        WingPanels.Snapshot after = WingDesignSampler.applied(s, r);
        AeroPanelData bumped = after.panels().get(4).data();
        double[] top = laid(a, 0.5, 1, 0);
        assertTrue(helper, bumped.design().upperRaw(4, 4) == Math.round(top[0] * SCALE)
                && bumped.shape().upperRaw(4, 4) == Math.round(top[0] * SCALE) + 410, "shown is the section and the bump: " + bumped.shape().upperRaw(4, 4));
        AeroPanelShape thinned = after.panels().get(6).data().shape();
        assertTrue(helper, thinned.lowerRaw(0, 4) <= thinned.upperRaw(0, 4) && thinned.upperRaw(0, 4) == 4096 - 246, "the thinned nose: " + thinned.upperRaw(0, 4));
        // a hand edit at the limit takes its run out of range with the section on it: that run keeps its heights
        List<Placed> high = new ArrayList<>(wing(1, -4, 3, UP));
        high.set(2, new Placed(new BlockPos(0, 0, -2), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(),
                AeroPanelLayer.ZERO.toBuilder().upper(4, 4, 8000).build())));
        WingPanels.Snapshot hi = snapshot(high, Map.of());
        WingDesignSampler.Result rhi = sample(hi, asBuilt(hi).withSection(a, 0));
        assertTrue(helper, rhi.heightsKept() == 1 && !rhi.designs().containsKey(2) && rhi.designs().containsKey(3),
                "only the run with the hand edit at the limit keeps its heights: " + rhi.heightsKept());
        assertTrue(helper, rhi.pointsKept() == 2, "its neighbours keep the points they share with it: " + rhi.pointsKept());
        // a panel held whole in the planform still takes the section
        WingPanels.Snapshot corner = snapshot(wing(1, -4, 3, UP), Map.of(new BlockPos(-1, 0, 4), WingPanels.Cell.BLOCKED));
        WingDesignSampler.Result rc = sample(corner, WingDesign.of(4.3, -0.25, 1, -0.25, 1).withSection(a, 0));
        int tip = 7;
        assertTrue(helper, rc.marks()[tip] == WingDesignSampler.Mark.PINNED && rc.designs().containsKey(tip), "the pinned tip panel: " + rc.marks()[tip]);
        double[] pinned = surfaceAt(WingDesignSampler.applied(corner, rc), tip, 4, 4);
        assertTrue(helper, near(pinned, laid(a, 0.5, 1, 0), 1), "takes the section over its own chord: " + show(pinned));
        // an edge moved by hand inside a run: the section goes where the planform shows it
        List<Placed> moved = new ArrayList<>(wing(2, -4, 3, UP));
        AeroPanelLayer.Builder back = AeroPanelLayer.ZERO.toBuilder(), fore = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 1; j <= 7; j++) {
            back.edgeU(8, j, 2048);
            fore.edgeU(0, j, 2048);
        }
        int front = 8, behind = 9; // the column at z = 0
        assertTrue(helper, moved.get(front).pos().equals(new BlockPos(0, 0, 0)) && moved.get(behind).pos().equals(new BlockPos(1, 0, 0)), "the column");
        moved.set(front, new Placed(new BlockPos(0, 0, 0), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), back.build())));
        moved.set(behind, new Placed(new BlockPos(1, 0, 0), UP, new AeroPanelData(AeroPanelData.DEFAULT.design(), fore.build())));
        WingPanels.Snapshot ms = snapshot(moved, Map.of());
        WingPanels.Snapshot mAfter = WingDesignSampler.applied(ms, sample(ms, asBuilt(ms).withSection(a, 0)));
        double[] shifted = surfaceAt(mAfter, front, 8, 4);
        assertTrue(helper, Math.abs(shifted[2] - 1.25) < 1e-9 && near(shifted, laid(a, 0.625, 2, 0), 1),
                "the moved edge at x " + shifted[2] + " takes the section there: " + show(shifted));
        helper.succeed();
    }

    // ---- the edit service ------------------------------------------------------------------------------------------

    @GameTest(template = FIELD)
    public static void setDesignsChecksHeights(GameTestHelper helper) {
        // past the limit with the hand edit on top
        BlockPos a = new BlockPos(4, 2, 4);
        place(helper, a, UP).setData(new AeroPanelData(AeroPanelData.DEFAULT.design(), AeroPanelLayer.ZERO.toBuilder().upper(4, 4, 4000).build()));
        AeroPanelData aWas = dataAt(helper, a);
        AeroPanelEdits.Result high = setDesigns(helper, Map.of(a, aWas.design().toBuilder().upper(4, 4, 9000).build()));
        assertTrue(helper, !high.refused().isEmpty() && high.refused().getFirst().contains("range") && dataAt(helper, a).equals(aWas),
                "a height past the limit with its hand edit: " + high.refused());
        AeroPanelEdits.Result low = setDesigns(helper, Map.of(a, aWas.design().toBuilder().lower(4, 4, AeroPanelShape.MIN_RAW - 1).build()));
        assertTrue(helper, !low.refused().isEmpty() && dataAt(helper, a).equals(aWas), "and below it: " + low.refused());
        // the design alone past the limit, though the hand edit brings it back in
        BlockPos k = new BlockPos(22, 2, 4);
        place(helper, k, UP).setData(new AeroPanelData(AeroPanelData.DEFAULT.design(), AeroPanelLayer.ZERO.toBuilder().lower(4, 4, 1000).build()));
        AeroPanelData kWas = dataAt(helper, k);
        AeroPanelEdits.Result alone = setDesigns(helper, Map.of(k, kWas.design().toBuilder().lower(4, 4, AeroPanelShape.MIN_RAW - 500).build()));
        assertTrue(helper, !alone.refused().isEmpty() && alone.refused().getFirst().contains("range") && dataAt(helper, k).equals(kWas),
                "a design height past the limit on its own: " + alone.refused());
        // a shared height changed by one holder only, then by both
        BlockPos b = new BlockPos(10, 2, 4), c = new BlockPos(10, 2, 5);
        place(helper, b, UP);
        place(helper, c, UP);
        AeroPanelLayer bUp = AeroPanelData.DEFAULT.design().toBuilder().upper(4, 8, 5000).build();
        AeroPanelEdits.Result seam = setDesigns(helper, Map.of(b, bUp));
        assertTrue(helper, !seam.refused().isEmpty() && seam.refused().getFirst().contains("seam"), "a height seam is refused: " + seam.refused());
        AeroPanelEdits.Result both = setDesigns(helper, Map.of(b, bUp, c, AeroPanelData.DEFAULT.design().toBuilder().upper(4, 0, 5000).build()));
        assertTrue(helper, both.refused().isEmpty() && dataAt(helper, b).design().equals(bUp), "both holders together: " + both.refused());
        // the surfaces may cross (the shape takes no thickness there)
        BlockPos d = new BlockPos(16, 2, 4);
        place(helper, d, UP);
        AeroPanelLayer crossed = AeroPanelData.DEFAULT.design().toBuilder().lower(4, 4, 5000).build();
        AeroPanelEdits.Result cross = setDesigns(helper, Map.of(d, crossed));
        assertTrue(helper, cross.refused().isEmpty() && dataAt(helper, d).shape().lowerRaw(4, 4) == dataAt(helper, d).shape().upperRaw(4, 4),
                "crossed surfaces meet: " + cross.refused());
        // heights alone beside an edge already out of range
        BlockPos e = new BlockPos(4, 2, 12);
        place(helper, e, UP).setData(new AeroPanelData(AeroPanelData.DEFAULT.design().toBuilder().edgeU(0, 4, -2000).build(),
                AeroPanelLayer.ZERO.toBuilder().edgeU(0, 4, -3000).build()));
        AeroPanelLayer eNew = dataAt(helper, e).design().toBuilder().upper(0, 4, 4200).build();
        AeroPanelEdits.Result edge = setDesigns(helper, Map.of(e, eNew));
        assertTrue(helper, edge.refused().isEmpty() && dataAt(helper, e).design().equals(eNew), "heights beside an old edge: " + edge.refused());
        // an old height seam doesn't block a change on one side
        BlockPos f = new BlockPos(16, 2, 12), g = new BlockPos(16, 2, 13);
        place(helper, f, UP).setData(new AeroPanelData(AeroPanelData.DEFAULT.design().toBuilder().upper(4, 8, 5000).build(), AeroPanelLayer.ZERO));
        place(helper, g, UP);
        AeroPanelLayer fNew = dataAt(helper, f).design().toBuilder().upper(4, 8, 5100).build();
        AeroPanelEdits.Result old = setDesigns(helper, Map.of(f, fNew));
        assertTrue(helper, old.refused().isEmpty() && dataAt(helper, f).design().equals(fNew), "an old seam: " + old.refused());
        helper.succeed();
    }

    // ---- Apply ---------------------------------------------------------------------------------------------------

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void applyLaysTheSectionInOneUndoableStep(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 110, 4); // above the other tests' wings, beyond any gathering reach
        List<BlockPos> wing = new ArrayList<>();
        for (int z = 0; z < 8; z++) {
            for (int x = 0; x < 2; x++) {
                place(helper, base.offset(x, 0, z), UP);
                wing.add(helper.absolutePos(base.offset(x, 0, z)));
            }
        }
        BlockPos support = helper.absolutePos(base.offset(0, 0, 3));
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(diagram);
        ServerPlayer player = player(helper, support);
        Map<BlockPos, AeroPanelData> before = new HashMap<>();
        for (BlockPos p : wing) {
            before.put(p, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData());
        }
        WingPanels.Snapshot snapshot = WingPanels.gather(level, support);
        WingAssembly.Layout layout = WingAssembly.layout(snapshot.panels(), WingAssembly.defaultWake(snapshot.panels()));
        WingDesign d = WingDesignSampler.asBuilt(snapshot, layout).withSection(Airfoil.naca("2412"), 2);
        WingPanels.Snapshot preview = WingDesignSampler.applied(snapshot, WingDesignSampler.sample(snapshot, layout, d));
        Map<BlockPos, AeroPanelData> expected = new HashMap<>();
        for (WingPanels.Panel p : preview.panels()) {
            expected.put(p.rel().offset(snapshot.origin()), p.data());
        }
        WingDiagramNetwork.Outcome applied = design(player, diagram, d, true, 0);
        assertTrue(helper, applied != null && applied.done(), "applied: " + applied);
        for (BlockPos p : wing) {
            AeroPanelData now = ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData();
            assertTrue(helper, now.equals(expected.get(p)) && !now.equals(before.get(p)), "the panel at " + p + " as previewed");
        }
        assertTrue(helper, AeroPanelSharing.mismatches(level, wing).isEmpty(), "every shared point agrees");
        assertTrue(helper, d.equals(diagram.design()), "the sheet keeps the section");
        helper.runAfterDelay(12, () -> {
            WingDiagramNetwork.Outcome undone = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(diagram.getId(), false));
            assertTrue(helper, undone.done(), "undo: " + undone.message());
            for (BlockPos p : wing) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(before.get(p)), "undone in one step");
            }
            WingDiagramNetwork.Outcome redone = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(diagram.getId(), true));
            assertTrue(helper, redone.done(), "redo: " + redone.message());
        });
        helper.runAfterDelay(30, () -> {
            WingDiagramNetwork.Outcome again = design(player, diagram, d, true, 0);
            assertTrue(helper, again != null && again.done() && again.message().contains("already"), "again changes nothing: " + again);
        });
        helper.runAfterDelay(50, () -> {
            // the planform alone: the section laid stays bit for bit
            WingDiagramNetwork.Outcome plain = design(player, diagram, d.withSection(null, 0), true, 0);
            assertTrue(helper, plain != null && plain.done() && plain.message().contains("already"), "no section changes nothing: " + plain);
            for (BlockPos p : wing) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(expected.get(p)), "the section stays");
            }
            // a wing the section can't be laid on says so (8 blocks deep whichever way it flies)
            BlockPos deep = new BlockPos(4, 130, 12);
            for (int z = 0; z < 8; z++) {
                for (int x = 0; x < 8; x++) {
                    place(helper, deep.offset(x, 0, z), UP);
                }
            }
            BlockPos on = helper.absolutePos(deep);
            WingDiagramEntity sheet = new WingDiagramEntity(level, on.above(), Direction.UP, Direction.NORTH);
            level.addFreshEntity(sheet);
            WingPanels.Snapshot ds = WingPanels.gather(level, on);
            WingDesign steep = WingDesignSampler.asBuilt(ds, WingAssembly.layout(ds.panels(), WingAssembly.defaultWake(ds.panels())))
                    .withSection(TALL, 0);
            WingDiagramNetwork.Outcome refused = design(player(helper, on), sheet, steep, true, 0);
            assertTrue(helper, refused != null && !refused.done() && refused.message().contains("can't be laid"), "out of the limits: " + refused);
            helper.succeed();
        });
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void applyLaysTheSectionOnACraft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 2, 4);
        List<BlockPos> blocks = new ArrayList<>();
        for (int z = 0; z < 4; z++) {
            place(helper, base.offset(0, 0, z), UP);
            blocks.add(helper.absolutePos(base.offset(0, 0, z)));
        }
        BlockPos first = blocks.getFirst(), last = blocks.getLast();
        WingDiagramEntity sheet = new WingDiagramEntity(level, blocks.get(1).above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(sheet);
        ServerPlayer player = player(helper, blocks.get(1));
        dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(level, first, blocks,
                new dev.ryanhcode.sable.companion.math.BoundingBox3i(first.getX(), first.getY(), first.getZ(), last.getX(), last.getY(), last.getZ()));
        helper.runAfterDelay(6, () -> {
            BlockPos support = sheet.getPos().below();
            WingPanels.Snapshot s = WingPanels.gather(level, support);
            assertTrue(helper, s.onCraft() && s.panels().size() == 4, "the wing on the craft: " + s.panels().size());
            int turns = WingDiagramEntity.craftTurns(level, sheet.getPos());
            Direction wake = WingAssembly.turned(WingAssembly.defaultWake(s.panels()), turns);
            WingAssembly.Layout layout = WingAssembly.layout(s.panels(), wake);
            WingDesign d = WingDesignSampler.asBuilt(s, layout).withSection(Airfoil.naca("4412"), 3);
            WingPanels.Snapshot preview = WingDesignSampler.applied(s, WingDesignSampler.sample(s, layout, d));
            double zeroBefore = WingAssembly.build(s.panels(), wake).figures().zeroLiftAngle();
            WingDiagramNetwork.Outcome done = design(player, sheet, d, true, turns);
            assertTrue(helper, done != null && done.done(), "applied on the craft: " + done);
            for (WingPanels.Panel p : preview.panels()) {
                BlockPos at = p.rel().offset(s.origin());
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(at)).getData().equals(p.data()), "the craft's panel at " + at + " as previewed");
            }
            double zeroAfter = WingAssembly.build(WingPanels.gather(level, support).panels(), wake).figures().zeroLiftAngle();
            assertTrue(helper, Math.toDegrees(zeroAfter) < Math.toDegrees(zeroBefore) - 5, "the craft's wing lifts at zero: "
                    + Math.toDegrees(zeroBefore) + " -> " + Math.toDegrees(zeroAfter));
        });
        helper.runAfterDelay(30, helper::succeed);
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void handHeightsAreClearedInOneUndoableStep(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // the edit itself: a hand height two panels share is cleared in both or refused
        BlockPos a = new BlockPos(4, 2, 4), b = new BlockPos(4, 2, 5);
        AeroPanelLayer sharedA = AeroPanelLayer.ZERO.toBuilder().upper(4, 8, 300).build(), sharedB = AeroPanelLayer.ZERO.toBuilder().upper(4, 0, 300).build();
        place(helper, a, UP).setData(new AeroPanelData(AeroPanelData.DEFAULT.design(), sharedA));
        place(helper, b, UP).setData(new AeroPanelData(AeroPanelData.DEFAULT.design(), sharedB));
        AeroPanelEdits.Result one = AeroPanelEdits.apply(level, List.of(new AeroPanelEdits.ClearHeights(BlockPos.ZERO, List.of(helper.absolutePos(a)))), p -> true);
        assertTrue(helper, !one.refused().isEmpty() && one.refused().getFirst().contains("seam") && dataAt(helper, a).offset().equals(sharedA),
                "one holder alone is refused: " + one.refused());
        AeroPanelEdits.Result both = AeroPanelEdits.apply(level, List.of(new AeroPanelEdits.ClearHeights(BlockPos.ZERO,
                List.of(helper.absolutePos(a), helper.absolutePos(b)))), p -> true);
        assertTrue(helper, both.refused().isEmpty() && dataAt(helper, a).offset().isZero() && dataAt(helper, b).offset().isZero(), "both: " + both.refused());
        // through the sheet: the shown surface's hand heights go (a tailplane's stay), their edges stay, one undo step
        // brings them back
        BlockPos base = new BlockPos(4, 170, 4); // above the other tests' wings
        List<BlockPos> wing = new ArrayList<>(), tail = new ArrayList<>();
        AeroPanelLayer.Builder bump = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 1; j <= 7; j++) {
            for (int i = 1; i <= 7; i++) {
                bump.upper(i, j, 400).lower(i, j, 200);
            }
        }
        AeroPanelLayer bumped = bump.edgeU(8, 4, -300).build();
        for (int z = 0; z < 4; z++) {
            AeroPanelBlockEntity panel = place(helper, base.offset(0, 0, z), UP);
            if (z == 1 || z == 2) {
                panel.setData(new AeroPanelData(AeroPanelData.DEFAULT.design(), bumped));
                AeroPanelBlockEntity t = place(helper, base.offset(3, 0, z), UP);
                t.setData(new AeroPanelData(AeroPanelData.DEFAULT.design(), bumped));
                tail.add(helper.absolutePos(base.offset(3, 0, z)));
            }
            wing.add(helper.absolutePos(base.offset(0, 0, z)));
        }
        BlockPos support = helper.absolutePos(base.offset(0, 0, 1));
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(diagram);
        ServerPlayer player = player(helper, support);
        BlockPos tailOffset = new BlockPos(3, 0, 0);
        WingDiagramNetwork.Outcome moved = WingDiagramNetwork.handleClearHeights(player, new WingDiagramNetwork.ClearHeights(diagram.getId(), 0,
                Optional.of(tailOffset)));
        assertTrue(helper, !moved.done() && moved.message().contains("changed"), "made for the tailplane while the main wing is shown: refused: " + moved.message());
        helper.runAfterDelay(12, () -> { // past the rate limit the refused clear above used (APPLY_TICKS, 10)
            // another panel of the surface shown names the same surface
            WingDiagramNetwork.Outcome cleared = WingDiagramNetwork.handleClearHeights(player, new WingDiagramNetwork.ClearHeights(diagram.getId(), 0,
                    Optional.of(new BlockPos(0, 0, 2))));
            assertTrue(helper, cleared.done() && cleared.message().contains("2 panels"), "cleared: " + cleared.message());
            WingDiagramNetwork.Outcome soon = WingDiagramNetwork.handleClearHeights(player, new WingDiagramNetwork.ClearHeights(diagram.getId(), 0, Optional.empty()));
            assertTrue(helper, !soon.done() && soon.message().contains("soon"), "a second clear at once: " + soon.message());
            for (int z : new int[] {1, 2}) {
                AeroPanelLayer offset = ((AeroPanelBlockEntity) level.getBlockEntity(wing.get(z))).getData().offset();
                assertTrue(helper, !offset.hasHeights() && offset.edgeURaw(8, 4) == -300, "the heights go, the edge stays");
            }
            for (BlockPos t : tail) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(t)).getData().offset().equals(bumped), "the tailplane's stay");
            }
            assertTrue(helper, AeroPanelSharing.mismatches(level, wing).isEmpty(), "every shared point agrees");
        });
        helper.runAfterDelay(30, () -> {
            WingDiagramNetwork.Outcome undone = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(diagram.getId(), false));
            assertTrue(helper, undone.done(), "undo: " + undone.message());
            for (int z : new int[] {1, 2}) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(wing.get(z))).getData().offset().equals(bumped), "back in one step");
            }
            assertTrue(helper, WingDiagramNetwork.handleSurface(player, new WingDiagramNetwork.Surface(diagram.getId(), Optional.of(tailOffset))) == null,
                    "the tailplane shown");
        });
        helper.runAfterDelay(50, () -> {
            WingDiagramNetwork.Outcome cleared = WingDiagramNetwork.handleClearHeights(player, new WingDiagramNetwork.ClearHeights(diagram.getId(), 0,
                    Optional.of(tailOffset)));
            assertTrue(helper, cleared.done() && cleared.message().contains("2 panels"), "the tailplane cleared: " + cleared.message());
            for (BlockPos t : tail) {
                assertTrue(helper, !((AeroPanelBlockEntity) level.getBlockEntity(t)).getData().offset().hasHeights(), "the tailplane's go");
            }
            for (int z : new int[] {1, 2}) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(wing.get(z))).getData().offset().equals(bumped), "the main wing's stay");
            }
        });
        helper.runAfterDelay(70, () -> {
            WingDiagramNetwork.Outcome none = WingDiagramNetwork.handleClearHeights(player, new WingDiagramNetwork.ClearHeights(diagram.getId(), 0,
                    Optional.of(tailOffset)));
            assertTrue(helper, none.done() && none.message().contains("no heights"), "nothing to clear: " + none.message());
            // a wing going on past the sheet's reach: refused as Apply is, nothing cleared
            BlockPos far = new BlockPos(4, 210, 0);
            List<BlockPos> longWing = new ArrayList<>();
            for (int z = 0; z <= 20; z++) {
                AeroPanelBlockEntity panel = place(helper, far.offset(0, 0, z), UP);
                panel.setData(new AeroPanelData(AeroPanelData.DEFAULT.design(), bumped));
                longWing.add(helper.absolutePos(far.offset(0, 0, z)));
            }
            BlockPos on = helper.absolutePos(far);
            WingDiagramEntity sheet = new WingDiagramEntity(level, on.above(), Direction.UP, Direction.NORTH);
            level.addFreshEntity(sheet);
            WingDiagramNetwork.Outcome cut = WingDiagramNetwork.handleClearHeights(player(helper, on), new WingDiagramNetwork.ClearHeights(sheet.getId(), 0, Optional.empty()));
            assertTrue(helper, !cut.done() && cut.message().contains("past"), "a wing past the reach: " + cut.message());
            for (BlockPos p : longWing) {
                assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().offset().equals(bumped), "nothing cleared");
            }
            helper.succeed();
        });
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void applyLaysATaperWithItsSectionAndSaysWhatItKept(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 190, 4); // above the other tests' wings
        List<BlockPos> wing = new ArrayList<>();
        AeroPanelLayer.Builder bump = AeroPanelLayer.ZERO.toBuilder();
        for (int j = 1; j <= 7; j++) {
            for (int i = 1; i <= 7; i++) {
                bump.upper(i, j, 300);
            }
        }
        for (int z = 0; z < 8; z++) {
            for (int x = 0; x < 2; x++) {
                AeroPanelBlockEntity panel = place(helper, base.offset(x, 0, z), UP);
                if (z == 2 && x == 0) {
                    panel.setData(new AeroPanelData(panel.getData().design(), bump.build())); // a bump inside, kept on top
                } else if (z == 5 && x == 1) {
                    panel.setData(new AeroPanelData(panel.getData().design(), AeroPanelLayer.ZERO.toBuilder().upper(4, 4, 8000).build()));
                }
                wing.add(helper.absolutePos(base.offset(x, 0, z)));
            }
        }
        BlockPos support = helper.absolutePos(base.offset(0, 0, 3));
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(diagram);
        ServerPlayer player = player(helper, support);
        WingPanels.Snapshot snapshot = WingPanels.gather(level, support);
        WingAssembly.Layout layout = WingAssembly.layout(snapshot.panels(), WingAssembly.defaultWake(snapshot.panels()));
        WingDesign tapered = WingDesignSampler.asBuilt(snapshot, layout).preset(WingDesign.Preset.TAPERED).withSection(Airfoil.naca("2412"), 2);
        WingDesignSampler.Result r = WingDesignSampler.sample(snapshot, layout, tapered);
        WingPanels.Snapshot preview = WingDesignSampler.applied(snapshot, r);
        Map<BlockPos, AeroPanelData> expected = new HashMap<>();
        for (WingPanels.Panel p : preview.panels()) {
            expected.put(p.rel().offset(snapshot.origin()), p.data());
        }
        assertTrue(helper, r.heightsKept() == 2 && r.handShaped() >= 1, "the run with a hand edit at the limit is kept: " + r.heightsKept());
        WingDiagramNetwork.Outcome applied = design(player, diagram, tapered, true, 0);
        assertTrue(helper, applied != null && applied.done() && applied.message().contains("section not laid on 2"), "applied: " + applied);
        for (BlockPos p : wing) {
            assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(expected.get(p)), "the panel at " + p + " as previewed");
        }
        AeroPanelData bumped = ((AeroPanelBlockEntity) level.getBlockEntity(wing.get(4))).getData();
        assertTrue(helper, bumped.offset().equals(bump.build()) && bumped.shape().upperRaw(4, 4) == bumped.design().upperRaw(4, 4) + 300,
                "the hand bump stays on top of the section on the real panel");
        assertTrue(helper, AeroPanelSharing.mismatches(level, wing).isEmpty(), "every shared point agrees");
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void sheetsAndPayloadsCarryTheSection(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 150, 20); // apart from the other tests' wings
        for (int z = -1; z <= 1; z++) {
            place(helper, base.offset(0, 0, z), UP);
        }
        BlockPos support = helper.absolutePos(base);
        WingDiagramEntity diagram = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(diagram);
        WingDesign d = WingDesign.of(1.5, 0, 1, 0, 1).withSection(Airfoil.naca("23015"), -1.5);
        ServerPlayer player = player(helper, support);
        // a section that doesn't make one: the whole design refused
        CompoundTag bad = d.write();
        bad.getCompound("Section").putDouble("Tail", 0.5);
        WingDiagramNetwork.Outcome refused = WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(diagram.getId(), bad, true, 0, Optional.empty()));
        assertTrue(helper, refused != null && !refused.done() && refused.message().contains("isn't a wing design") && diagram.design() == null,
                "a bad section is refused: " + refused);
        assertTrue(helper, design(player, diagram, d, false, 0) == null && d.equals(diagram.design()), "a save keeps the section");
        // an empty Apply is refused; an empty save (a screen undone back to the wing as built) leaves the sheet with none
        WingDiagramNetwork.Outcome emptyApply = WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(diagram.getId(), new CompoundTag(), true, 0, Optional.empty()));
        assertTrue(helper, emptyApply != null && !emptyApply.done() && d.equals(diagram.design()), "an empty Apply: " + emptyApply);
        assertTrue(helper, WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(diagram.getId(), new CompoundTag(), false, 0, Optional.of(new BlockPos(0, 0, 1)))) == null
                && d.equals(diagram.design()), "an empty save made for another surface changes nothing");
        assertTrue(helper, WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(diagram.getId(), new CompoundTag(), false, 0, Optional.empty())) == null
                && diagram.design() == null, "an empty save leaves none");
        assertTrue(helper, design(player, diagram, d, false, 0) == null && d.equals(diagram.design()), "saved again");
        // saved with it, format 3 read without one, a newer format kept as it is
        CompoundTag tag = new CompoundTag();
        diagram.save(tag);
        assertTrue(helper, WingDiagramEntity.VERSION == 6, "a new form of the sheet needs a new version, and a test that the last one loads");
        assertTrue(helper, tag.getCompound("Diagram").getInt("Version") == WingDiagramEntity.VERSION && tag.getCompound("Diagram").getCompound("Design").contains("Section"),
                "saved with its section: " + tag.getCompound("Diagram"));
        CompoundTag copy = tag.copy();
        copy.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity loaded = (WingDiagramEntity) EntityType.loadEntityRecursive(copy, level, e -> e);
        assertTrue(helper, loaded != null && d.equals(loaded.design()), "loaded with its section");
        CompoundTag v5 = tag.copy(); // the same but for fins, which it had none of
        v5.getCompound("Diagram").putInt("Version", 5);
        v5.putUUID("UUID", UUID.randomUUID());
        assertTrue(helper, !tag.getCompound("Diagram").getCompound("Design").contains("Upright")
                && EntityType.loadEntityRecursive(v5, level, e -> e) instanceof WingDiagramEntity old && d.equals(old.design()), "format 5 loads as it was");
        CompoundTag v3 = tag.copy();
        v3.getCompound("Diagram").putInt("Version", 3);
        v3.getCompound("Diagram").getCompound("Design").remove("Section");
        v3.getCompound("Diagram").getCompound("Design").remove("Incidence");
        v3.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity three = (WingDiagramEntity) EntityType.loadEntityRecursive(v3, level, e -> e);
        assertTrue(helper, three != null && !three.hasKeptData() && three.design() != null && three.design().section() == null
                && three.design().stations().equals(d.stations()), "a format 3 sheet reads its planform");
        CompoundTag next = tag.copy();
        next.getCompound("Diagram").putInt("Version", WingDiagramEntity.VERSION + 1);
        next.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity later = (WingDiagramEntity) EntityType.loadEntityRecursive(next, level, e -> e);
        assertTrue(helper, later != null && later.hasKeptData() && later.design() == null, "a newer format's sheet is read only");
        helper.succeed();
    }
}
