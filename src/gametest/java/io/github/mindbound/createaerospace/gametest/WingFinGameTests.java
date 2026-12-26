package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aero.Airfoil;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelLayer;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.gametest.WingDesignGameTests.Placed;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingDesign.Station;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.EMPTY;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.RAW;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.UP;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.snapshot;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.wing;

/**
 * The wing design diagram, part 5: fins. Which end a fin grows from, the parts above and below a fuselage, laying a design
 * on one (every frame, flight direction and mirror image, its right side the section's upper one), what it shares with the
 * wings around it, the sheet that shows one, Apply on the ground and on a craft, and the figures.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingFinGameTests {

    private WingFinGameTests() {}

    private static final Airfoil A = Airfoil.naca("0012"), B = Airfoil.naca("4418");
    private static final BlockState FIN = frame(Direction.NORTH, 0, false);
    // A swept, tapering fin 4 high from its root, leaning right, toed right and twisted back, a cambered tip section.
    private static final WingDesign DESIGN = new WingDesign(List.of(new Station(0, 0, 2), new Station(4, 0.25, 1.75, 4, -2, B)), A, 1, false, 1);

    // ---- helpers ---------------------------------------------------------------------------------------------

    /** A fin of a craft flying west (the air going east, its right side north), chord from x = 0, in the cells z = 0. */
    private static List<Placed> fin(int depth, int fromY, int toY, BlockState state) {
        List<Placed> out = new ArrayList<>();
        for (int y = fromY; y <= toY; y++) {
            for (int x = 0; x < depth; x++) {
                out.add(new Placed(new BlockPos(x, y, 0), state));
            }
        }
        return out;
    }

    private static Map<BlockPos, WingPanels.Cell> stone(int depth, int y) {
        Map<BlockPos, WingPanels.Cell> out = new HashMap<>();
        for (int x = 0; x < depth; x++) {
            out.put(new BlockPos(x, y, 0), WingPanels.Cell.BLOCKED);
        }
        return out;
    }

    private static WingAssembly.Layout showing(WingPanels.Snapshot s, Direction wake, BlockPos panel) {
        return WingAssembly.layout(s.panels(), wake).showing(s, panel);
    }

    private static WingDesignSampler.Result laid(GameTestHelper helper, WingPanels.Snapshot s, BlockPos panel, WingDesign d, String what) {
        WingDesignSampler.Result r = WingDesignSampler.sample(s, showing(s, Direction.EAST, panel), d);
        assertTrue(helper, r.refusal() == null && r.heightsKept() == 0 && r.pointsKept() == 0, what + ": laid: " + r.refusal() + ", " + r.heightsKept() + " and " + r.pointsKept() + " kept");
        return r;
    }

    /** {right side, left side} of panel k's point (i, j), from the left face of its cell towards the craft's right (north), and its shown x and y. */
    private static double[] sidesAt(WingPanels.Snapshot s, int k, int i, int j) {
        WingPanels.Panel p = s.panels().get(k);
        AeroPanelShape shape = p.data().shape();
        Vec3 o = Vec3.atLowerCornerOf(p.rel());
        Vec3 a = AeroPanelFrame.position(p.axes(), shape.u(i, j) * 8, shape.v(i, j) * 8, shape.upper(i, j)).add(o);
        Vec3 b = AeroPanelFrame.position(p.axes(), shape.u(i, j) * 8, shape.v(i, j) * 8, shape.lower(i, j)).add(o);
        double left = p.rel().getZ() + 1;
        return new double[] {left - Math.min(a.z, b.z), left - Math.max(a.z, b.z), a.x, a.y};
    }

    /** Every point of the fin's panels lies where the design says, {@code side} up or down from the root at height {@code root}. */
    private static void assertLaid(GameTestHelper helper, WingPanels.Snapshot after, WingDesign d, double root, int side, String what) {
        double sweep = 0.125 / 4; // the quarter-chord line's, of DESIGN
        for (int k = 0; k < after.panels().size(); k++) {
            for (int i = 0; i <= 8; i++) {
                for (int j = 0; j <= 8; j++) {
                    double[] v = sidesAt(after, k, i, j), want = WingSpanGameTests.expected(d, side * (v[3] - root), v[2], sweep, 0);
                    assertTrue(helper, Math.abs(v[0] - want[0]) < 3 * RAW && Math.abs(v[1] - want[1]) < 3 * RAW, what + ": the panel at " + after.panels().get(k).rel()
                            + " at x " + v[2] + ", y " + v[3] + ": " + Arrays.toString(v) + " for " + Arrays.toString(want));
                }
            }
        }
    }

    /** The least and most shown x of the grid line at height {@code y}. */
    private static double[] chordAt(WingPanels.Snapshot s, double y) {
        double[] out = {Double.MAX_VALUE, -Double.MAX_VALUE};
        for (WingPanels.Panel p : s.panels()) {
            for (int i = 0; i <= 8; i++) {
                for (int j = 0; j <= 8; j++) {
                    if (Math.abs(AeroPanelFrame.position(p.axes(), i, j, 0).y + p.rel().getY() - y) < 1e-9) {
                        double x = AeroPanelFrame.position(p.axes(), p.data().shape().u(i, j) * 8, p.data().shape().v(i, j) * 8, 0).x + p.rel().getX();
                        out[0] = Math.min(out[0], x);
                        out[1] = Math.max(out[1], x);
                    }
                }
            }
        }
        return out;
    }

    /** Two results lay the same layer on every panel, to a raw step. */
    private static void assertSameLayers(GameTestHelper helper, WingDesignSampler.Result a, WingDesignSampler.Result b, String what) {
        assertTrue(helper, b.refusal() == null && a.designs().keySet().equals(b.designs().keySet()) && Arrays.equals(a.marks(), b.marks()), what + ": the same panels change: " + b.refusal());
        a.designs().forEach((p, layer) -> {
            AeroPanelShape one = new AeroPanelData(layer, AeroPanelLayer.ZERO).shape(), two = new AeroPanelData(b.designs().get(p), AeroPanelLayer.ZERO).shape();
            for (int i = 0; i <= 8; i++) {
                for (int j = 0; j <= 8; j++) {
                    assertTrue(helper, Math.abs(one.upperRaw(i, j) - two.upperRaw(i, j)) <= 1 && Math.abs(one.lowerRaw(i, j) - two.lowerRaw(i, j)) <= 1
                            && Math.abs(one.u(i, j) - two.u(i, j)) < 1.5 * RAW && Math.abs(one.v(i, j) - two.v(i, j)) < 1.5 * RAW, what + ": panel " + p + " at " + i + ", " + j);
                }
            }
        });
    }

    private static ServerPlayer player(GameTestHelper helper, BlockPos absolute) {
        ServerPlayer player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "aerospace_test"));
        Vec3 at = Vec3.atBottomCenterOf(absolute).add(0, 0, -2);
        player.moveTo(at.x, at.y, at.z, 0, 30);
        return player;
    }

    // ---- laying a design on a fin ------------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void aFinIsLaidAsDesignedInEveryFrame(GameTestHelper helper) {
        BlockPos any = new BlockPos(1, 2, 0);
        WingDesignSampler.Result first = null;
        for (Direction facing : new Direction[] {Direction.NORTH, Direction.SOUTH}) {
            for (int k = 0; k < 8; k++) {
                BlockState state = frame(facing, k);
                WingPanels.Snapshot s = snapshot(fin(2, 1, 4, state), stone(2, 0));
                WingDesignSampler.Result r = laid(helper, s, any, DESIGN, state.toString());
                assertTrue(helper, r.designs().size() == 8 && r.count(WingDesignSampler.Mark.INSIDE) == 8, state + ": every panel as designed");
                assertLaid(helper, WingDesignSampler.applied(s, r), DESIGN, 1, 1, state.toString());
                first = first == null ? r : first;
            }
        }
        // hanging from the fuselage, the same going down
        WingPanels.Snapshot below = snapshot(fin(2, -4, -1, FIN), stone(2, 0));
        assertLaid(helper, WingDesignSampler.applied(below, laid(helper, below, new BlockPos(0, -3, 0), DESIGN.withSide(-1), "a ventral fin")), DESIGN, 0, -1, "a ventral fin");
        // the craft turned to fly every way, and mirrored with the design's mirror image: every panel gets the same layer
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                List<Placed> turned = new ArrayList<>();
                for (Placed p : fin(2, 1, 4, FIN)) {
                    turned.add(new Placed(StructureTemplate.transform(p.pos(), mirror, rotation, BlockPos.ZERO), p.state().mirror(mirror).rotate(helper.getLevel(), p.pos(), rotation)));
                }
                Map<BlockPos, WingPanels.Cell> cells = new HashMap<>();
                stone(2, 0).forEach((p, c) -> cells.put(StructureTemplate.transform(p, mirror, rotation, BlockPos.ZERO), c));
                WingPanels.Snapshot s = snapshot(turned, cells);
                Direction wake = rotation.rotate(mirror.mirror(Direction.EAST));
                WingDesignSampler.Result r = WingDesignSampler.sample(s, showing(s, wake, turned.getFirst().pos()), mirror == Mirror.NONE ? DESIGN : DESIGN.mirrored());
                assertSameLayers(helper, first, r, rotation + ", " + mirror);
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aFinGrowsFromWhatItStandsOn(GameTestHelper helper) {
        Map<BlockPos, WingPanels.Cell> both = new HashMap<>(stone(1, 0));
        both.putAll(stone(1, 4));
        List<Placed> onTail = fin(1, 1, 3, FIN), underWing = fin(1, 1, 3, FIN);
        for (int z = -2; z <= 1; z++) {
            onTail.add(new Placed(new BlockPos(0, 0, z), UP));
            underWing.add(new Placed(new BlockPos(0, 4, z), UP));
        }
        List<Placed> highWing = fin(1, 1, 3, FIN), lowWing = fin(1, 1, 3, FIN), parasol = new ArrayList<>(onTail);
        for (int z = -4; z <= 3; z++) {
            highWing.add(new Placed(new BlockPos(-6, 6, z), UP));
            parasol.add(new Placed(new BlockPos(-6, 6, z), UP));
            lowWing.add(new Placed(new BlockPos(-6, -2, z), UP));
        }
        Map<BlockPos, WingPanels.Cell> engines = new HashMap<>(stone(1, 0));
        for (int k = 0; k < 4; k++) {
            engines.put(new BlockPos(k & 1, 3, k < 2 ? 1 : -1), WingPanels.Cell.BLOCKED);
        }
        record Case(String what, WingPanels.Snapshot s, int side) {}
        for (Case c : List.of(new Case("on a block", snapshot(fin(2, 1, 3, FIN), stone(1, 0)), 1), new Case("under a block", snapshot(fin(2, 1, 3, FIN), stone(1, 4)), -1),
                new Case("in the air", snapshot(fin(2, 1, 3, FIN), Map.of()), 1), new Case("between two", snapshot(fin(2, 1, 3, FIN), both), 1),
                new Case("on the ground under a boom, the wing above", snapshot(highWing, both), -1), new Case("between a boom and a tail boom, the wing below", snapshot(lowWing, both), 1),
                new Case("on a block, engines on its sides", snapshot(fin(2, 1, 3, FIN), engines), 1), new Case("on a tailplane", snapshot(onTail, Map.of()), 1),
                new Case("on a tailplane, the wing above", snapshot(parasol, Map.of()), 1), new Case("under a wing", snapshot(underWing, Map.of()), -1))) {
            WingAssembly.Layout layout = showing(c.s, Direction.EAST, new BlockPos(0, 2, 0));
            assertTrue(helper, WingDesignSampler.rootSide(c.s, layout) == c.side, "a fin " + c.what + ": " + WingDesignSampler.rootSide(c.s, layout));
            // as built is a fin's design, and laid again changes nothing; tapered, only the end away from the root narrows
            WingDesign built = WingDesignSampler.asBuilt(c.s, layout);
            int deep = c.s.panels().getFirst().rel().equals(new BlockPos(0, 1, 0)) && c.s.panels().get(1).rel().getX() == 1 ? 2 : 1;
            assertTrue(helper, built != null && built.side() == c.side && built.halfSpan() == 3 && built.at(1.5)[1] - built.at(1.5)[0] == deep, "a fin " + c.what + " as built: " + built);
            assertTrue(helper, WingDesignSampler.sample(c.s, layout, built).designs().isEmpty(), "a fin " + c.what + " laid as built stays");
            WingDesignSampler.Result r = WingDesignSampler.sample(c.s, layout, WingDesign.of(3, 0, deep, 0.25, deep - 0.25).withSide(c.side));
            WingPanels.Snapshot after = WingDesignSampler.applied(c.s, r);
            double[] low = chordAt(after, 1), high = chordAt(after, 4), root = c.side > 0 ? low : high, tip = c.side > 0 ? high : low;
            assertTrue(helper, r.refusal() == null && Arrays.equals(root, new double[] {0, deep}) && Math.abs(tip[0] - 0.25) < RAW && Math.abs(tip[1] - deep + 0.25) < RAW,
                    "a fin " + c.what + " tapered: root " + Arrays.toString(root) + ", tip " + Arrays.toString(tip) + " " + r.refusal());
        }
        // alone in the air its own shape says nothing
        List<Placed> topHeavy = fin(1, 1, 3, FIN);
        topHeavy.add(new Placed(new BlockPos(1, 3, 0), FIN));
        WingPanels.Snapshot loose = snapshot(topHeavy, Map.of());
        assertTrue(helper, WingDesignSampler.rootSide(loose, showing(loose, Direction.EAST, new BlockPos(0, 2, 0))) == 1, "a fin in the air, longer on top");
        // its tip moves up and down, its root doesn't
        WingPanels.Snapshot s = snapshot(fin(1, 1, 3, FIN), stone(1, 0));
        WingPanels.Snapshot shorter = WingDesignSampler.applied(s, laid(helper, s, new BlockPos(0, 1, 0), WingDesign.of(2.75, 0, 1, 0, 1).withSide(1), "shorter"));
        double least = Double.MAX_VALUE, most = -Double.MAX_VALUE;
        for (int k = 0; k < 3; k++) {
            for (int i = 0; i <= 8; i++) {
                for (int j = 0; j <= 8; j++) {
                    least = Math.min(least, sidesAt(shorter, k, i, j)[3]);
                    most = Math.max(most, sidesAt(shorter, k, i, j)[3]);
                }
            }
        }
        assertTrue(helper, least == 1 && Math.abs(most - 3.75) < RAW, "a quarter block off the tip: from " + least + " to " + most);
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aFuselagePartsAFinAndAWingDoesNot(GameTestHelper helper) {
        List<Placed> parts = fin(1, -3, -1, FIN);
        parts.addAll(fin(1, 1, 3, FIN));
        BlockPos up = new BlockPos(0, 2, 0), down = new BlockPos(0, -2, 0);
        WingPanels.Snapshot s = snapshot(parts, stone(1, 0));
        WingAssembly.Layout layout = WingAssembly.layout(s.panels(), Direction.EAST);
        assertTrue(helper, layout.wing()[0] >= 0 && layout.wing()[0] == layout.wing()[5], "one wing to the air");
        assertTrue(helper, !WingAssembly.sameSurface(layout, s, up, down) && WingAssembly.sameSurface(layout, s, up, new BlockPos(0, 3, 0))
                && WingAssembly.sameSurface(layout, s, down, new BlockPos(0, -1, 0)), "two to design");
        for (BlockPos p : List.of(up, down)) {
            WingDesignSampler.Result r = laid(helper, s, p, WingDesign.of(3, 0, 1, 0.25, 0.75).withSide(Integer.signum(p.getY())), "the part at " + p);
            for (int k = 0; k < 6; k++) {
                boolean picked = s.panels().get(k).rel().getY() * p.getY() > 0;
                assertTrue(helper, r.designs().containsKey(k) == picked && (r.marks()[k] != null) == picked, "the part at " + p + " and panel " + k);
            }
            assertTrue(helper, r.anchor().side() == Integer.signum(p.getY()) && r.anchor().centre() == (p.getY() > 0 ? 1 : 0), "its root at the fuselage: " + r.anchor());
        }
        // a tailplane through the gap: one fin where a boom holds it, and the points that touch the tailplane move as the others do
        for (int z = -2; z <= 1; z++) {
            parts.add(new Placed(new BlockPos(0, 0, z), UP));
        }
        WingPanels.Snapshot through = snapshot(parts, stone(1, -4)), alone = snapshot(parts, Map.of());
        WingAssembly.Layout crossed = WingAssembly.layout(through.panels(), Direction.EAST);
        assertTrue(helper, WingAssembly.sameSurface(crossed, through, up, down) && !WingAssembly.sameSurface(crossed, through, up, new BlockPos(0, 0, 1)), "one fin through the tailplane");
        WingDesign narrow = WingDesign.of(7, 0.25, 0.75, 0.25, 0.75).withSide(1);
        WingPanels.Snapshot after = WingDesignSampler.applied(through, laid(helper, through, up, narrow, "through the tailplane"));
        WingPanels.Snapshot fin = new WingPanels.Snapshot(BlockPos.ZERO, null, after.panels().subList(0, 6), 0, false, Map.of());
        for (int y : new int[] {-3, -1, 0, 1, 2, 4}) {
            double[] c = chordAt(fin, y);
            assertTrue(helper, Math.abs(c[0] - 0.25) < RAW && Math.abs(c[1] - 0.75) < RAW, "narrow at " + y + ": " + Arrays.toString(c));
        }
        // nothing but the tailplane holds it: two, up and down from there
        assertTrue(helper, !WingAssembly.sameSurface(crossed, alone, up, down), "two fins on a tailplane");
        for (BlockPos p : List.of(up, down)) {
            WingDesignSampler.Result r = laid(helper, alone, p, WingDesign.of(3, 0, 1, 0.25, 0.75).withSide(Integer.signum(p.getY())), "the fin at " + p);
            assertTrue(helper, WingDesignSampler.rootSide(alone, showing(alone, Direction.EAST, p)) == Integer.signum(p.getY()) && r.anchor().centre() == (p.getY() > 0 ? 1 : 0)
                    && r.designs().size() == 3, "its root at the tailplane: " + r.anchor());
        }
        // on a block, and another over it that touches nothing: two
        List<Placed> over = fin(1, -2, -1, FIN);
        over.addAll(fin(1, 2, 3, FIN));
        WingPanels.Snapshot loose = snapshot(over, stone(1, 0));
        assertTrue(helper, !WingAssembly.sameSurface(WingAssembly.layout(loose.panels(), Direction.EAST), loose, up, down), "one of two fins loose over a block");
        // a wing's design isn't a fin's
        WingDesignSampler.Result wrong = WingDesignSampler.sample(s, showing(s, Direction.EAST, up), WingDesign.of(3, 0, 1, 0, 1));
        WingPanels.Snapshot flat = snapshot(wing(1, -3, 2, UP), Map.of());
        WingDesignSampler.Result back = WingDesignSampler.sample(flat, WingAssembly.layout(flat.panels(), Direction.EAST), WingDesign.of(3, 0, 1, 0, 1).withSide(1));
        assertTrue(helper, wrong.refusal() != null && wrong.designs().isEmpty() && back.refusal() != null && back.designs().isEmpty(), "refused: " + wrong.refusal() + "; " + back.refusal());
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aFinsDesignKeepsItsRoot(GameTestHelper helper) {
        // a ventral fin hanging from a boom above, its foot on the ground's stones: of two ends alike the lower one is taken,
        // one stone up its back tells it hangs
        Map<BlockPos, WingPanels.Cell> cells = new HashMap<>(stone(2, 0));
        cells.putAll(stone(2, 4));
        BlockPos on = new BlockPos(0, 2, 0);
        WingPanels.Snapshot parked = snapshot(fin(2, 1, 3, FIN), cells);
        WingAssembly.Layout layout = showing(parked, Direction.EAST, on);
        assertTrue(helper, WingDesignSampler.rootSide(parked, layout) == 1, "as many blocks below as above");
        cells.put(new BlockPos(2, 3, 0), WingPanels.Cell.BLOCKED);
        assertTrue(helper, WingDesignSampler.rootSide(snapshot(fin(2, 1, 3, FIN), cells), layout) == -1, "more above");
        // told which end, it is read and laid from there, whatever it touches
        WingDesign built = WingDesignSampler.asBuilt(parked, layout, -1), down = WingDesign.of(3, 0, 2, 0.5, 1.5).withSide(-1);
        assertTrue(helper, built != null && built.side() == -1 && WingDesignSampler.sample(parked, layout, built).designs().isEmpty(), "as built from above: " + built);
        WingPanels.Snapshot hanging = WingDesignSampler.applied(parked, laid(helper, parked, on, down, "from above"));
        WingDesign read = WingDesignSampler.asBuilt(hanging, layout, -1);
        assertTrue(helper, Arrays.equals(chordAt(hanging, 4), new double[] {0, 2}) && Math.abs(chordAt(hanging, 1)[0] - 0.5) < RAW && read.halfSpan() == 3
                && Math.abs(read.at(3)[0] - 0.5) < 2 * RAW && read.at(0)[0] == 0, "it narrows downward: " + read);
        // turned over: the tip's edge that was drawn in goes back to the root's line
        WingPanels.Snapshot shorter = WingDesignSampler.applied(parked, laid(helper, parked, on, WingDesign.of(2.75, 0, 2, 0, 2).withSide(-1), "shorter from above"));
        WingDesign over = WingDesignSampler.asBuilt(shorter, layout, 1); // read from that end, its line is the root's all the same
        assertTrue(helper, over != null && over.stations().getFirst().y() == 0 && over.halfSpan() == 3, "read from the drawn-in end: " + over);
        WingPanels.Snapshot back = WingDesignSampler.applied(shorter, laid(helper, shorter, on, WingDesign.of(3, 0, 2, 0, 2).withSide(1), "from below again"));
        for (int k = 0; k < 6; k++) {
            assertTrue(helper, back.panels().get(k).data().equals(parked.panels().get(k).data()) || Math.abs(sidesAt(back, k, 0, 0)[3] - sidesAt(parked, k, 0, 0)[3]) < RAW,
                    "flat again: " + back.panels().get(k).rel());
        }
        // the cells a taller design asks for lie past its tip alone
        for (int side : new int[] {1, -1}) {
            WingDesignSampler.Result taller = WingDesignSampler.sample(snapshot(fin(2, 1, 3, FIN), Map.of()), layout, WingDesign.of(5, 0, 2, 0, 2).withSide(side));
            assertTrue(helper, taller.placeHere().size() == 4 && taller.placeHere().stream().allMatch(p -> side > 0 ? p.getY() == 4 || p.getY() == 5 : p.getY() == 0 || p.getY() == -1),
                    "cells to fill, " + side + ": " + taller.placeHere());
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aSteppedFinLaidAsBuiltStays(GameTestHelper helper) {
        // {first, last} column of each row, from the root up: swept, drawn in, grown out behind, a rudder's foot below
        for (int[][] rows : new int[][][] {{{0, 2}, {1, 3}, {2, 4}}, {{0, 3}, {1, 3}, {2, 2}}, {{1, 1}, {0, 2}, {0, 2}, {1, 2}}, {{3, 3}, {0, 3}, {1, 3}, {3, 4}}}) {
            for (int way : new int[] {1, -1, 2, -2}) { // up, down, and both with the rows from the second on a layer over
                int side = Integer.signum(way);
                List<Placed> placed = new ArrayList<>();
                for (int r = 0; r < rows.length; r++) {
                    for (int x = rows[r][0]; x <= rows[r][1]; x++) {
                        placed.add(new Placed(new BlockPos(x, side * r, r > 0 ? Math.abs(way) - 1 : 0), FIN));
                    }
                }
                WingPanels.Snapshot s = snapshot(placed, stone(5, -side));
                WingAssembly.Layout layout = showing(s, Direction.EAST, BlockPos.ZERO.offset(rows[0][0], 0, 0));
                WingDesign built = WingDesignSampler.asBuilt(s, layout);
                WingDesignSampler.Result r = WingDesignSampler.sample(s, layout, built);
                assertTrue(helper, built != null && built.side() == side && r.refusal() == null && r.designs().isEmpty() && r.pointsKept() == 0,
                        Arrays.deepToString(rows) + ", " + way + ": " + built + " changes " + r.designs().size() + ", keeps " + r.pointsKept());
                double longest = Arrays.stream(rows).mapToInt(row -> row[1] - row[0] + 1).max().orElseThrow();
                WingDesign straight = built.preset(WingDesign.Preset.RECTANGULAR);
                assertTrue(helper, straight != null && straight.stations().getFirst().chord() == longest, "a preset takes the longest row, not a step's two: " + straight);
            }
        }
        helper.succeed();
    }

    // ---- the sheet ---------------------------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void aFinsDesignIsSavedAndMirroredWithTheSheet(GameTestHelper helper) {
        assertTrue(helper, DESIGN.equals(WingDesign.read(DESIGN.write())), "reads back");
        WingDesign plain = WingDesign.of(3, 0, 1, 0, 1).withSide(1), wing = plain.withSide(0);
        assertTrue(helper, plain.equals(WingDesign.read(plain.write())) && wing.equals(WingDesign.read(wing.write())) && !plain.equals(wing), "without a section too");
        for (WingDesign d : List.of(DESIGN.withSection(A, 2), DESIGN.withSmooth(true), DESIGN.withAngle(0, -1, false), DESIGN.split(0), DESIGN.withDihedral(1, 6, false), DESIGN.withSide(-1).withAngle(1, 2, false).split(0))) {
            assertTrue(helper, d != null && d.upright() && d.equals(WingDesign.read(d.write())), "edits keep a fin's design a fin's: " + d);
        }
        assertTrue(helper, DESIGN.mirrored().mirrored().equals(DESIGN) && !DESIGN.mirrored().equals(DESIGN) && DESIGN.withSide(0).mirrored().equals(DESIGN.withSide(0)),
                "a fin's sides change places, a wing's design stays");
        for (double x : new double[] {0.1, 0.4, 0.9}) {
            assertTrue(helper, DESIGN.withSide(-1).mirrored().side() == -1 && B.inverted().camber(x) == -B.camber(x) && B.inverted().thickness(x) == B.thickness(x), "the camber turned over at " + x);
        }
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(BlockPos.ZERO).above(40), other = new BlockPos(3, 1, 0);
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                WingDiagramEntity sheet = new WingDiagramEntity(level, at, Direction.UP, Direction.NORTH);
                sheet.selectSurface(other, java.util.Objects::equals);
                sheet.setDesign(DESIGN);
                sheet.selectSurface(null, java.util.Objects::equals);
                sheet.setDesign(plain.withSection(B, 3));
                sheet.rotate(rotation);
                sheet.mirror(mirror);
                WingDesign shown = plain.withSection(B, 3);
                assertTrue(helper, (mirror == Mirror.NONE ? shown : shown.mirrored()).equals(sheet.design()), rotation + ", " + mirror + ": the design shown");
                sheet.selectSurface(StructureTemplate.transform(other, mirror, rotation, BlockPos.ZERO), java.util.Objects::equals);
                assertTrue(helper, (mirror == Mirror.NONE ? DESIGN : DESIGN.mirrored()).equals(sheet.design()), rotation + ", " + mirror + ": and the one kept");
            }
        }
        helper.succeed();
    }

    private static WingDiagramEntity hung(GameTestHelper helper, ServerPlayer player, BlockPos support, Direction face) {
        return hung(helper, player, support, face, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get()));
    }

    private static WingDiagramEntity hung(GameTestHelper helper, ServerPlayer player, BlockPos support, Direction face, ItemStack stack) {
        ServerLevel level = helper.getLevel();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        AerospaceRegistry.WING_DIAGRAM.get().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(support), face, support, false)));
        List<WingDiagramEntity> found = level.getEntitiesOfClass(WingDiagramEntity.class, new AABB(support.relative(face)));
        assertTrue(helper, found.size() == 1, "a sheet hung on " + support + ": " + found.size());
        return found.getFirst();
    }

    @GameTest(template = FIELD)
    public static void aFinGoingOnPastTheDiagramIsRefused(GameTestHelper helper) {
        // a fin past the box's top; only standing panels go on with it, only lying ones with a wing
        BlockPos base = new BlockPos(3, 290, 12); // above the other tests' wings, beyond any gathering reach
        for (int y = 0; y <= 9; y++) {
            place(helper, base.above(y), FIN);
        }
        place(helper, base.offset(17, 0, 0), UP);
        WingPanels.Snapshot s = WingPanels.gather(helper.getLevel(), helper.absolutePos(base));
        assertTrue(helper, s.panels().size() == 9 && s.cell(new BlockPos(0, 9, 0)) == WingPanels.Cell.FOREIGN_UPRIGHT && s.cell(new BlockPos(17, 0, 0)) == WingPanels.Cell.FOREIGN,
                "left out as what they are: " + s.panels().size() + ", " + s.cells());
        WingDesign fin = WingDesign.of(3, 0, 2, 0, 1).withSide(1), wing = WingDesign.of(2, 0, 1, 0, 0.5);
        for (WingPanels.Cell kind : new WingPanels.Cell[] {WingPanels.Cell.FOREIGN, WingPanels.Cell.FOREIGN_UPRIGHT}) {
            WingPanels.Snapshot f = snapshot(fin(2, 1, 3, FIN), Map.of(new BlockPos(0, 4, 0), kind)), w = snapshot(wing(1, -2, 1, UP), Map.of(new BlockPos(0, 0, 2), kind));
            boolean standing = kind == WingPanels.Cell.FOREIGN_UPRIGHT;
            assertTrue(helper, (WingDesignSampler.sample(f, showing(f, Direction.EAST, new BlockPos(0, 1, 0)), fin).refusal() != null) == standing
                    && (WingDesignSampler.sample(w, showing(w, Direction.EAST, BlockPos.ZERO), wing).refusal() != null) == !standing, "a panel left out, " + kind);
        }
        helper.succeed();
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aSheetOnAFinDesignsIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // on the ground: a wing across the flight, a fuselage behind it and a fin on its end
        BlockPos base = new BlockPos(6, 250, 12); // above the other tests' wings, beyond any gathering reach
        for (int z = -4; z <= 3; z++) {
            place(helper, base.offset(0, 0, z), UP);
        }
        for (int x = 1; x <= 6; x++) {
            helper.setBlock(base.offset(x, 0, 0), Blocks.STONE);
        }
        List<BlockPos> fin = new ArrayList<>();
        for (int y = 1; y <= 3; y++) {
            place(helper, base.offset(6, y, 0), FIN);
            fin.add(helper.absolutePos(base.offset(6, y, 0)));
        }
        ServerPlayer player = player(helper, fin.getFirst());
        WingDiagramEntity sheet = hung(helper, player, fin.get(1), Direction.NORTH);
        assertTrue(helper, BlockPos.ZERO.equals(sheet.surface()), "a sheet hung on a fin shows it: " + sheet.surface());
        WingDiagramEntity onStone = hung(helper, player(helper, fin.getFirst()), helper.absolutePos(base.offset(4, 0, 0)), Direction.UP);
        WingDiagramEntity onWing = hung(helper, player(helper, fin.getFirst()), helper.absolutePos(base.offset(0, 0, 2)), Direction.UP);
        assertTrue(helper, onStone.surface() == null && onWing.surface() == null, "on a block or the wing it shows the wing");
        // one that holds the wing's design still shows the wing
        CompoundTag held = new CompoundTag(), saved = new CompoundTag();
        onWing.addAdditionalSaveData(saved);
        held.putString("id", EntityType.getKey(onWing.getType()).toString());
        held.put("Diagram", saved.getCompound("Diagram"));
        held.getCompound("Diagram").remove("Facing"); // a dropped sheet keeps no place
        held.getCompound("Diagram").remove("Orientation");
        ItemStack holds = new ItemStack(AerospaceRegistry.WING_DIAGRAM.get());
        holds.set(DataComponents.ENTITY_DATA, CustomData.of(held));
        WingDiagramEntity moved = hung(helper, player, fin.getFirst(), Direction.SOUTH, holds);
        assertTrue(helper, moved.surface() == null, "a sheet with a design keeps its surface: " + moved.surface());
        moved.discard();
        // picked by a click on another sheet, and back
        BlockPos picked = fin.get(2).subtract(helper.absolutePos(base.offset(4, 0, 0)));
        WingDiagramNetwork.Outcome pick = WingDiagramNetwork.handleSurface(player, new WingDiagramNetwork.Surface(onStone.getId(), Optional.of(picked)));
        assertTrue(helper, pick == null && picked.equals(onStone.surface()), "a fin picked: " + pick);
        // Apply reshapes the fin alone, as previewed; one undo step
        WingDesign d = new WingDesign(List.of(new Station(0, 0, 1), new Station(3, 0.25, 0.75, 5, -2, null)), Airfoil.naca("2412"), 2, false, 1);
        WingPanels.Snapshot s = WingPanels.gather(level, sheet.getPos().relative(sheet.getDirection().getOpposite()));
        Direction wake = WingAssembly.turned(WingAssembly.defaultWake(s.panels()), sheet.turns());
        Map<BlockPos, AeroPanelData> want = new HashMap<>(), before = new HashMap<>();
        for (WingPanels.Panel p : s.panels()) {
            before.put(p.rel().offset(s.origin()), p.data());
        }
        for (WingPanels.Panel p : WingDesignSampler.applied(s, WingDesignSampler.sample(s, showing(s, wake, BlockPos.ZERO), d)).panels()) {
            want.put(p.rel().offset(s.origin()), p.data());
        }
        WingDiagramNetwork.Outcome applied = WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(), d.write(), true, sheet.turns(), Optional.of(BlockPos.ZERO)));
        assertTrue(helper, applied != null && applied.done() && d.equals(sheet.design()), "applied to the fin: " + applied);
        want.forEach((p, data) -> assertTrue(helper, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(data)
                && fin.contains(p) != data.equals(before.get(p)), "the panel at " + p + " as previewed"));
        assertTrue(helper, AeroPanelSharing.mismatches(level, fin).isEmpty(), "shared points agree");
        helper.runAfterDelay(12, () -> {
            WingDiagramNetwork.Outcome undone = WingDiagramNetwork.handleUndo(player, new WingDiagramNetwork.Undo(sheet.getId(), false));
            before.forEach((p, data) -> assertTrue(helper, undone.done() && ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(data), "undone: " + undone));
        });
        // on a craft: the same shape, two panels of wing and two of fin
        BlockPos low = new BlockPos(4, 2, 4);
        List<BlockPos> blocks = new ArrayList<>();
        for (int z = 0; z < 5; z++) {
            place(helper, low.offset(0, 0, z), UP);
            blocks.add(helper.absolutePos(low.offset(0, 0, z)));
        }
        for (int x = 1; x <= 3; x++) {
            helper.setBlock(low.offset(x, 0, 2), Blocks.STONE);
            blocks.add(helper.absolutePos(low.offset(x, 0, 2)));
        }
        for (int y = 1; y <= 2; y++) {
            place(helper, low.offset(3, y, 2), FIN);
            blocks.add(helper.absolutePos(low.offset(3, y, 2)));
        }
        ServerPlayer rider = player(helper, blocks.getLast());
        WingDiagramEntity riding = hung(helper, rider, blocks.getLast(), Direction.NORTH);
        BlockPos from = helper.absolutePos(low), to = helper.absolutePos(low.offset(3, 2, 4));
        dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(level, blocks.getFirst(), blocks,
                new dev.ryanhcode.sable.companion.math.BoundingBox3i(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ()));
        helper.runAfterDelay(6, () -> {
            BlockPos support = riding.getPos().relative(riding.getDirection().getOpposite());
            WingPanels.Snapshot on = WingPanels.gather(level, support);
            assertTrue(helper, on.onCraft() && on.panels().size() == 7 && BlockPos.ZERO.equals(riding.surface()), "the sheet rides along, on the fin: " + on.panels().size());
            WingDesign c = WingDesign.of(2, 0, 1, 0.25, 0.75).withSide(1).withSection(A, 0);
            WingDiagramNetwork.Outcome o = WingDiagramNetwork.handleDesign(rider, new WingDiagramNetwork.Design(riding.getId(), c.write(), true, riding.turns(), Optional.of(BlockPos.ZERO)));
            long changed = WingPanels.gather(level, support).panels().stream().filter(p -> !p.data().equals(AeroPanelData.DEFAULT)).count();
            assertTrue(helper, o != null && o.done() && changed == 2, "applied on the craft: " + o + ", " + changed);
        });
        helper.runAfterDelay(30, helper::succeed);
    }

    @GameTest(template = "panel_field")
    public static void clearHeightsLeavesTheFinBelow(GameTestHelper helper) {
        BlockPos base = new BlockPos(6, 350, 12); // above the other tests' wings, beyond any gathering reach
        for (int z = -4; z <= 3; z++) {
            place(helper, base.offset(0, 0, z), UP);
        }
        for (int x = 1; x <= 6; x++) {
            helper.setBlock(base.offset(x, 0, 0), Blocks.STONE);
        }
        List<AeroPanelBlockEntity> fins = new ArrayList<>();
        for (int y : new int[] {-2, -1, 1, 2}) {
            place(helper, base.offset(6, y, 0), FIN);
            AeroPanelBlockEntity panel = helper.getBlockEntity(base.offset(6, y, 0));
            panel.setData(new AeroPanelData(panel.getData().design(), AeroPanelLayer.ZERO.toBuilder().upper(4, 4, 300).build()));
            fins.add(panel);
        }
        BlockPos on = helper.absolutePos(base.offset(6, 1, 0));
        ServerPlayer player = player(helper, on);
        WingDiagramEntity sheet = hung(helper, player, on, Direction.NORTH);
        WingDiagramNetwork.handleClearHeights(player, new WingDiagramNetwork.ClearHeights(sheet.getId(), sheet.turns(), Optional.ofNullable(sheet.surface())));
        List<Boolean> shaped = fins.stream().map(p -> p.getData().offset().hasHeights()).toList();
        assertTrue(helper, shaped.equals(List.of(true, true, false, false)), "only the part above the boom is cleared: " + shaped);
        helper.succeed();
    }

    // ---- the figures -------------------------------------------------------------------------------------------

    @GameTest(template = EMPTY)
    public static void aFinSteadiesTheCraftInYaw(GameTestHelper helper) {
        List<Placed> plain = wing(2, -6, 5, UP), behind = new ArrayList<>(plain), ahead = new ArrayList<>(plain);
        for (int y = 1; y <= 3; y++) {
            behind.add(new Placed(new BlockPos(8, y, 0), FIN));
            ahead.add(new Placed(new BlockPos(-7, y, 0), FIN));
        }
        WingAssembly.Air air = new WingAssembly.Air(0.2, 11, 0.09);
        double[] yaw = new double[3];
        for (int k = 0; k < 3; k++) {
            WingPanels.Snapshot s = snapshot(List.of(plain, behind, ahead).get(k), Map.of());
            WingAssembly.Geometry g = WingAssembly.build(s.panels(), Direction.EAST);
            yaw[k] = WingAssembly.fly(g, 0, null, BodyDrag.NONE, air).yawPerSideslip();
        }
        // about l S_v a_v / (S b) for the fin's own slope, 3.5 a radian over the wing: 7.25 x 3 x 3.5 / (24 x 12) / 57.3
        assertTrue(helper, Math.abs(yaw[0]) < 1e-4 && Math.abs(yaw[1] - 0.0046) < 0.0006 && Math.abs(yaw[2] + yaw[1]) < 0.0015, "yaw in sideslip: " + Arrays.toString(yaw));
        // the fin's own figures: its height and area, no force straight ahead; toed right it needs air from the right to make none
        WingPanels.Snapshot s = snapshot(behind, stone(1, 0));
        BlockPos on = new BlockPos(8, 2, 0);
        WingAssembly.Geometry g = WingAssembly.build(s, Direction.EAST, on, false);
        WingFigures f = g.surfaceFigures();
        WingAssembly.Flight flight = WingAssembly.fly(g, 0, null, BodyDrag.NONE, air);
        assertTrue(helper, g.fin() && Double.isNaN(flight.rollPerSideslip()) && Math.abs(flight.yawPerSideslip() - yaw[1]) < 1e-6, "a fin has no roll of its own: " + flight.rollPerSideslip());
        assertTrue(helper, g.surface() != g.reference() && f != null && Math.abs(f.area() - 3) < 1e-6 && Math.abs(f.span() - 3) < 1e-6 && f.liftSlope() > 2 && f.liftSlope() < 4
                && Math.abs(f.zeroLiftAngle()) < 1e-3, "the fin's own figures: " + f.area() + ", " + f.span() + ", " + f.liftSlope() + ", " + f.zeroLiftAngle());
        WingDesignSampler.Result toed = laid(helper, s, on, WingDesign.of(3, 0, 1, 0, 1).withSide(1).withSection(A, 3), "toed");
        WingFigures t = WingAssembly.build(WingDesignSampler.applied(s, toed), Direction.EAST, on, false).surfaceFigures();
        assertTrue(helper, Math.abs(Math.toDegrees(t.zeroLiftAngle()) + 3) < 0.4, "toed 3 degrees right, no force in air 3 degrees from the right: " + Math.toDegrees(t.zeroLiftAngle()));
        // its whole height counts, with the tip drawn past its block or short of it, up and down
        for (int side : new int[] {1, -1}) {
            List<Placed> parts = new ArrayList<>(plain);
            for (int y = 1; y <= 3; y++) {
                parts.add(new Placed(new BlockPos(8, side * y, 0), FIN));
            }
            WingPanels.Snapshot built = snapshot(parts, Map.of(new BlockPos(8, 0, 0), WingPanels.Cell.BLOCKED));
            BlockPos middle = new BlockPos(8, 2 * side, 0);
            for (double tip : new double[] {0.45, 0.25, -0.25}) {
                WingDesignSampler.Result r = laid(helper, built, middle, WingDesign.of(3 + tip, 0, 1, 0, 1).withSide(side), "a tip at " + tip);
                WingFigures h = WingAssembly.build(WingDesignSampler.applied(built, r), Direction.EAST, middle, false).surfaceFigures();
                assertTrue(helper, Math.abs(h.area() - 3 - tip) < 2 * RAW && Math.abs(h.span() - 3 - tip) < 2 * RAW, "a fin " + side + " with its tip at " + tip + ": " + h.area() + ", " + h.span());
            }
        }
        // above and below a boom: one wing to the air, each part its own figures
        List<Placed> both = new ArrayList<>(behind);
        both.add(new Placed(new BlockPos(8, -1, 0), FIN));
        WingPanels.Snapshot cross = snapshot(both, Map.of(new BlockPos(8, 0, 0), WingPanels.Cell.BLOCKED));
        WingAssembly.Geometry up = WingAssembly.build(cross, Direction.EAST, on, false), down = WingAssembly.build(cross, Direction.EAST, new BlockPos(8, -1, 0), false);
        assertTrue(helper, up.surface() == down.surface() && Math.abs(up.surfaceFigures().area() - 3) < 1e-6 && Math.abs(down.surfaceFigures().area() - 1) < 1e-6
                && up.shown()[plain.size()] && !up.shown()[both.size() - 1] && !down.shown()[plain.size()] && down.shown()[both.size() - 1],
                "each part's own: " + up.surfaceFigures().area() + ", " + down.surfaceFigures().area());
        // no level flight to judge it in: a wing too small to say where it stalls
        double none = WingAssembly.fly(WingAssembly.build(WingPanels.Snapshot.of(wing(1, 0, 0, UP).stream().map(p -> snapshot(List.of(p), Map.of()).panels().getFirst()).toList()),
                Direction.EAST, null, false), 0, null, BodyDrag.NONE, air).yawPerSideslip();
        assertTrue(helper, Double.isNaN(none) || Math.abs(none) < 1e-3, "one panel: " + none);
        helper.succeed();
    }
}
