package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Section;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aero.Strips;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.aero.WingPatch;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelPatch;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;

/**
 * The wing design diagram, part 1: finding a craft's wings in the world and working out the main wing's figures
 * (against the aerodynamics core built by hand), and the hanging diagram itself (placing, saving, turning, riding
 * along on a Sable craft, its payloads).
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingDiagramGameTests {

    private WingDiagramGameTests() {}

    private static final String FIELD = "panel_field";
    /** The wing's leading edge row lies at x = 4, its span along z from 4. */
    private static final BlockPos BASE = new BlockPos(4, 2, 4);

    // ---- helpers ---------------------------------------------------------------------------------------------

    /** {@code count} panels in a row along z from {@code start}, all in one frame. */
    private static void row(GameTestHelper helper, BlockPos start, int count, BlockState state) {
        for (int k = 0; k < count; k++) {
            place(helper, start.offset(0, 0, k), state);
        }
    }

    /**
     * The panels near {@code near} (relative), only those inside this test's structure: tests run side by side, and a
     * neighbour's panels can be within the gathering reach.
     */
    static WingPanels.Snapshot gatherHere(GameTestHelper helper, BlockPos near) {
        WingPanels.Snapshot s = WingPanels.gather(helper.getLevel(), helper.absolutePos(near));
        AABB bounds = helper.getBounds();
        List<WingPanels.Panel> mine = s.panels().stream()
                .filter(p -> bounds.contains(Vec3.atCenterOf(p.rel().offset(s.origin())))).toList();
        return new WingPanels.Snapshot(s.origin(), s.craft(), mine, s.keptData(), s.truncated(), s.cells());
    }

    private static WingAssembly.Geometry geometry(GameTestHelper helper, BlockPos near) {
        WingPanels.Snapshot s = gatherHere(helper, near);
        Direction wake = WingAssembly.defaultWake(s.panels());
        helper.assertTrue(wake != null, "the panels give a flight direction");
        return WingAssembly.build(s.panels(), wake);
    }

    private static void near(GameTestHelper helper, double expected, double actual, double tolerance, String what) {
        helper.assertTrue(Double.isNaN(expected) && Double.isNaN(actual)
                        || Math.abs(expected - actual) <= tolerance * Math.max(1, Math.abs(expected)),
                what + ": expected " + expected + ", got " + actual);
    }

    /** The harness's 12 plain panels in a row, built straight from the core: chord +x, span +y, up +z. */
    private static WingFigures coreTwelve() {
        List<WingPatch> patches = new ArrayList<>();
        for (int s = 0; s < 12; s++) {
            patches.add(AeroPanelPatch.of(AeroPanelShape.DEFAULT, 0, s, new Vector3D(0, s, 0), Vector3D.PLUS_I,
                    Vector3D.PLUS_J, Vector3D.PLUS_K, false, false, false));
        }
        List<Strip> strips = Strips.cut(0, patches);
        return new WingFigures(LiftingSystem.of(strips, Vector3D.PLUS_I), Vector3D.PLUS_K, -1);
    }

    /** Panels as data (no world): one per position, all in one frame, plain shape. */
    private static List<WingPanels.Panel> panels(BlockState state, List<BlockPos> at) {
        List<WingPanels.Panel> out = new ArrayList<>();
        for (BlockPos p : at) {
            out.add(new WingPanels.Panel(p, AeroPanelFrame.axes(state), AeroPanelData.DEFAULT));
        }
        return out;
    }

    /** Positions x = 0, y = 0, z from {@code from} to {@code to} inclusive. */
    private static List<BlockPos> rowZ(int y, int from, int to) {
        List<BlockPos> out = new ArrayList<>();
        for (int z = from; z <= to; z++) {
            out.add(new BlockPos(0, y, z));
        }
        return out;
    }

    private static void sameFigures(GameTestHelper helper, WingAssembly.Geometry a, WingAssembly.Geometry b, String what) {
        helper.assertTrue(a.ok() && b.ok(), what + ": both are wings (" + a.status() + ", " + b.status() + ")");
        near(helper, a.figures().area(), b.figures().area(), 1e-9, what + " area");
        near(helper, a.figures().span(), b.figures().span(), 1e-9, what + " span");
        near(helper, a.figures().liftSlope(), b.figures().liftSlope(), 1e-9, what + " lift slope");
        near(helper, a.figures().spanEfficiency(), b.figures().spanEfficiency(), 1e-9, what + " span efficiency");
        near(helper, a.figures().stallAngle(), b.figures().stallAngle(), 1e-9, what + " stall angle");
    }

    private static ServerPlayer player(GameTestHelper helper, BlockPos near) {
        ServerPlayer player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "aerospace_test"));
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(near)).add(0, 0, -2);
        player.moveTo(at.x, at.y, at.z, 0, 30);
        return player;
    }

    // ---- finding the wings and their figures -------------------------------------------------------------------

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void twelvePanelsInARowGiveTheCoresFiguresInEveryFrame(GameTestHelper helper) {
        WingFigures core = coreTwelve();
        // the harness's numbers (explore-panels-2.txt): S 12, AR 12, CL_alpha 4.943, e 0.959, CLmax 0.712, stall 8.3 deg
        near(helper, 12, core.area(), 1e-9, "core area");
        near(helper, 4.943, core.liftSlope(), 2e-4, "core lift slope");
        BlockState[] frames = {frame(Direction.UP, 0, false), frame(Direction.UP, 2, false), frame(Direction.UP, 0, true),
                frame(Direction.DOWN, 0, false), frame(Direction.DOWN, 1, true)};
        for (int k = 0; k < frames.length; k++) {
            BlockPos start = BASE.offset(0, k, 0);
            row(helper, start, 12, frames[k]);
            // a panel of another layer gathers its own row only if the rows lie apart: build, check, clear
            WingAssembly.Geometry g = geometry(helper, start);
            helper.assertTrue(g.ok(), "frame " + k + " gives a wing: " + g.status());
            WingFigures f = g.figures();
            near(helper, core.area(), f.area(), 1e-9, "frame " + k + " area");
            near(helper, core.span(), f.span(), 1e-9, "frame " + k + " span");
            near(helper, core.liftSlope(), f.liftSlope(), 1e-9, "frame " + k + " lift slope");
            near(helper, core.spanEfficiency(), f.spanEfficiency(), 1e-9, "frame " + k + " span efficiency");
            near(helper, core.stallAngle(), f.stallAngle(), 1e-9, "frame " + k + " stall angle");
            near(helper, core.maxLift(), f.maxLift(), 1e-9, "frame " + k + " max lift");
            for (int z = 0; z < 12; z++) {
                helper.setBlock(start.offset(0, 0, z), Blocks.AIR);
            }
        }
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void aFinAndACoplanarTailStayApartFromTheMainWing(GameTestHelper helper) {
        row(helper, BASE, 12, frame(Direction.UP, 0, false));
        // a tailplane in the wing's own layer, behind a gap, and a fin two blocks tall and two long on it
        for (int z = 8; z < 12; z++) {
            place(helper, new BlockPos(9, 2, z), frame(Direction.UP, 0, false));
        }
        for (int x = 8; x < 10; x++) {
            for (int y = 3; y < 5; y++) {
                place(helper, new BlockPos(x, y, 8), frame(Direction.SOUTH, 0, false));
            }
        }
        WingAssembly.Geometry g = geometry(helper, BASE);
        helper.assertTrue(g.ok(), "a craft with a fin works out: " + g.status());
        helper.assertTrue(g.wake() == Direction.EAST, "flying west, the panels' leading edges ahead: " + g.wake());
        near(helper, 12, g.figures().area(), 1e-9, "the main wing's area leaves the tail out");
        near(helper, 12, g.figures().span(), 1e-9, "the main wing's span");
        int fins = 0;
        for (int i = 0; i < g.system().size(); i++) {
            Strip s = g.system().strip(i);
            if (Math.abs(s.normal().dotProduct(WingAssembly.UP)) < 0.01) {
                fins++;
            }
        }
        helper.assertTrue(fins == 16, "the fin's 16 strips stand upright: " + fins);
        // the tail behind the centre of mass makes the craft stabler in pitch
        WingPanels.Snapshot all = gatherHere(helper, BASE);
        List<WingPanels.Panel> wingOnly = all.panels().stream().filter(p -> p.rel().getX() == 0).toList();
        WingAssembly.Geometry bare = WingAssembly.build(wingOnly, Direction.EAST);
        Vector3D com = bare.referenceCentre();
        double alpha = Math.toRadians(4);
        double withTail = g.figures().stability(com, alpha).staticMargin();
        double without = bare.figures().stability(com, alpha).staticMargin();
        helper.assertTrue(withTail > without + 0.3, "the tail moves the neutral point aft: " + without + " -> " + withTail);
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void halvesAcrossAFuselageAreBridged(GameTestHelper helper) {
        row(helper, BASE, 6, frame(Direction.UP, 0, false));
        helper.setBlock(BASE.offset(0, 0, 6), Blocks.STONE);
        helper.setBlock(BASE.offset(0, 0, 7), Blocks.STONE);
        row(helper, BASE.offset(0, 0, 8), 6, frame(Direction.UP, 0, false));
        WingAssembly.Geometry g = geometry(helper, BASE.offset(0, 0, 6));
        helper.assertTrue(g.ok() && g.bridges().size() == 2, "the halves make one wing, the gap bridged: " + g.bridges().size());
        // carried across the fuselage, the wing flies as one 14-block wing
        BlockState up = frame(Direction.UP, 0, false);
        sameFigures(helper, WingAssembly.build(panels(up, rowZ(0, 0, 13)), Direction.EAST), g, "bridged halves vs one wing");
        near(helper, 14, g.figures().area(), 1e-9, "the gross area, across the fuselage");

        // a gap wider than the bridge stays open
        List<BlockPos> apart = new ArrayList<>(rowZ(0, 0, 5));
        apart.addAll(rowZ(0, 10, 15));
        WingAssembly.Geometry open = WingAssembly.build(panels(up, apart), Direction.EAST);
        helper.assertTrue(open.bridges().isEmpty(), "a 4-block gap is not bridged");
        near(helper, 12, open.figures().area(), 1e-9, "the open halves' area");
        helper.assertTrue(open.figures().spanEfficiency() < g.figures().spanEfficiency() - 0.1, "an open gap costs span efficiency");

        // a notch in the rear row is no gap: its column holds a panel at the front
        List<BlockPos> notched = new ArrayList<>(rowZ(0, 0, 9));
        for (int z = 0; z < 10; z++) {
            if (z != 4 && z != 5) {
                notched.add(new BlockPos(1, 0, z));
            }
        }
        WingAssembly.Geometry notch = WingAssembly.build(panels(up, notched), Direction.EAST);
        helper.assertTrue(notch.ok() && notch.bridges().isEmpty(), "a notch is not filled in");
        near(helper, 18, notch.figures().area(), 1e-9, "the notched wing's area");
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void mixedFramesAlongTheChordFlyEveryWay(GameTestHelper helper) {
        // two rows deep: the front row as placed, the rear row turned round and half of it facing down
        List<WingPanels.Panel> mixed = new ArrayList<>(panels(frame(Direction.UP, 0, false), rowZ(0, 0, 5)));
        for (int z = 0; z < 6; z++) {
            BlockState rear = z < 3 ? frame(Direction.UP, 2, false) : frame(Direction.DOWN, 0, false);
            mixed.add(new WingPanels.Panel(new BlockPos(1, 0, z), AeroPanelFrame.axes(rear), AeroPanelData.DEFAULT));
        }
        List<WingPanels.Panel> plain = new ArrayList<>(panels(frame(Direction.UP, 0, false), rowZ(0, 0, 5)));
        plain.addAll(panels(frame(Direction.UP, 0, false), List.of(new BlockPos(1, 0, 0), new BlockPos(1, 0, 1),
                new BlockPos(1, 0, 2), new BlockPos(1, 0, 3), new BlockPos(1, 0, 4), new BlockPos(1, 0, 5))));
        for (Direction wake : new Direction[] {Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH}) {
            sameFigures(helper, WingAssembly.build(plain, wake), WingAssembly.build(mixed, wake), "mixed frames, wake " + wake);
        }
        // a symmetric wing flies the same either way along its chord
        sameFigures(helper, WingAssembly.build(plain, Direction.EAST), WingAssembly.build(plain, Direction.WEST), "east vs west");
        near(helper, 2, WingAssembly.build(plain, Direction.WEST).figures().meanAerodynamicChord(), 1e-9, "two blocks of chord");
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void dihedralInStepsIsOneWingAndABiplaneTwo(GameTestHelper helper) {
        BlockState up = frame(Direction.UP, 0, false);
        List<BlockPos> at = new ArrayList<>(rowZ(0, -3, 3));
        at.addAll(rowZ(1, 4, 6));
        at.addAll(rowZ(1, -6, -4));
        WingAssembly.Geometry g = WingAssembly.build(panels(up, at), Direction.EAST);
        for (int k = 1; k < g.wing().length; k++) {
            helper.assertTrue(g.wing()[k] == g.wing()[0], "the steps are one wing");
        }
        near(helper, 13, g.figures().area(), 1e-9, "all three steps' area");
        near(helper, 13, g.figures().span(), 1e-9, "tip to tip");
        for (int i = 0; i < g.system().size(); i++) {
            near(helper, Section.normalForceAt90(13), g.system().strip(i).section().normalForce(), 1e-12,
                    "post-stall from the whole wing's aspect ratio");
        }
        // two identical wings two blocks apart: two wings, and the upper one is the main wing whatever the order
        List<BlockPos> biplane = new ArrayList<>(rowZ(0, 0, 7));
        biplane.addAll(rowZ(2, 0, 7));
        List<WingPanels.Panel> lowerFirst = panels(up, biplane);
        List<WingPanels.Panel> upperFirst = new ArrayList<>(lowerFirst.subList(8, 16));
        upperFirst.addAll(lowerFirst.subList(0, 8));
        for (List<WingPanels.Panel> order : List.of(lowerFirst, upperFirst)) {
            WingAssembly.Geometry b = WingAssembly.build(order, Direction.EAST);
            helper.assertTrue(b.ok() && b.referenceCentre().getY() > 1.5, "the upper wing is the main one: " + b.referenceCentre());
            near(helper, 8, b.figures().area(), 1e-9, "one wing's area");
        }
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void aSweptWingKeepsItsTailApartAndCornersJoin(GameTestHelper helper) {
        BlockState up = frame(Direction.UP, 0, false);
        List<BlockPos> at = new ArrayList<>();
        for (int k = -8; k <= 8; k++) {
            at.add(new BlockPos(Math.abs(k), 0, k));
            at.add(new BlockPos(Math.abs(k) + 1, 0, k));
        }
        for (int z = -2; z <= 2; z++) {
            at.add(new BlockPos(8, 0, z));
            at.add(new BlockPos(9, 0, z));
        }
        WingAssembly.Geometry g = WingAssembly.build(panels(up, at), Direction.EAST);
        near(helper, 34, g.figures().area(), 1e-9, "the swept wing alone, its tail behind the root apart");
        // the same across a fuselage: swept halves and a tail split by the fuselage, each tail half behind the other
        // wing half's chord range; the halves face each other at the root, the tail halves at the tail
        List<BlockPos> split = new ArrayList<>();
        for (int z = 2; z <= 8; z++) {
            for (int side : new int[] {-1, 1}) {
                split.add(new BlockPos(z - 2, 0, side * z));
                split.add(new BlockPos(z - 1, 0, side * z));
            }
        }
        List<BlockPos> tail = new ArrayList<>();
        for (int z : new int[] {-3, -2, 2, 3}) {
            tail.add(new BlockPos(6, 0, z));
            tail.add(new BlockPos(7, 0, z));
        }
        split.addAll(tail);
        WingAssembly.Geometry fighter = WingAssembly.build(panels(up, split), Direction.EAST);
        near(helper, 28 + 6, fighter.figures().area(), 1e-9, "the swept halves bridged at the root, the tail apart");
        int tailWing = fighter.wing()[split.size() - 1];
        helper.assertTrue(tailWing != fighter.reference(), "the split tail is its own wing");
        // a centre section raised a block over the fuselage covers the gap: nothing is bridged under it
        List<BlockPos> raised = new ArrayList<>(rowZ(0, 0, 5));
        raised.addAll(rowZ(0, 9, 14));
        raised.addAll(rowZ(1, 6, 8));
        WingAssembly.Geometry centre = WingAssembly.build(panels(up, raised), Direction.EAST);
        helper.assertTrue(centre.bridges().isEmpty(), "no bridge under the raised centre section: " + centre.bridges().size());
        near(helper, 15, centre.figures().area(), 1e-9, "the three parts' area, once");
        // a surface beside the wing but behind it (not side by side along the chord) is apart too
        List<BlockPos> offset = new ArrayList<>(rowZ(0, 0, 5));
        offset.add(new BlockPos(5, 0, 8));
        offset.add(new BlockPos(5, 0, 9));
        near(helper, 6, WingAssembly.build(panels(up, offset), Direction.EAST).figures().area(), 1e-9,
                "a surface off to the side and behind is its own wing");
        // panels touching only at their corners are one wing
        List<BlockPos> stairs = new ArrayList<>();
        for (int k = 0; k < 6; k++) {
            stairs.add(new BlockPos(k, 0, k));
        }
        near(helper, 6, WingAssembly.build(panels(up, stairs), Direction.EAST).figures().area(), 1e-9, "a staircase is one wing");
        // too many strips: six layers of 23 panels
        List<BlockPos> big = new ArrayList<>();
        for (int y = 0; y < 6; y++) {
            big.addAll(rowZ(y, 0, 22));
        }
        WingAssembly.Geometry large = WingAssembly.build(panels(up, big), Direction.EAST);
        helper.assertTrue(large.status() == WingAssembly.Status.TOO_LARGE && large.strips() > WingAssembly.STRIP_LIMIT,
                "too many strips are refused: " + large.status() + ", " + large.strips());
        helper.succeed();
    }

    @GameTest(template = FIELD)
    @SuppressWarnings("deprecation") // BlockState.rotate: how structures turn blocks
    public static void theDefaultFlightTurnsWithTheCraft(GameTestHelper helper) {
        // whatever way a craft is turned or mirrored, its flight direction from the panels turns with it, so turns
        // stored relative to it (mirrored: the other way round) keep pointing the same way along the craft
        record Placed(BlockPos pos, BlockState state) {}
        List<List<Placed>> crafts = new ArrayList<>();
        List<Placed> alongX = new ArrayList<>(), alongXDown = new ArrayList<>(), deep = new ArrayList<>();
        for (int x = 0; x < 6; x++) {
            alongX.add(new Placed(new BlockPos(x, 0, 0), frame(Direction.UP, 0, false))); // u along the row: v decides
            alongXDown.add(new Placed(new BlockPos(x, 0, 0), frame(Direction.DOWN, 1, true)));
            deep.add(new Placed(new BlockPos(0, 0, x), frame(Direction.UP, 0, false))); // u along the chord
            deep.add(new Placed(new BlockPos(1, 0, x), frame(Direction.UP, 0, false)));
        }
        crafts.add(alongX);
        crafts.add(alongXDown);
        crafts.add(deep);
        // equal reaches and equal u counts both ways: the votes pick the axis
        crafts.add(List.of(new Placed(BlockPos.ZERO, frame(Direction.UP, 0, false)), new Placed(new BlockPos(1, 0, 1), frame(Direction.UP, 1, false))));
        // ten rolled panels (v downstream) outvote one with u the other way
        List<Placed> mostly = new ArrayList<>();
        for (int z = 0; z < 10; z++) {
            mostly.add(new Placed(new BlockPos(0, 0, z), frame(Direction.UP, 3, false)));
        }
        mostly.add(new Placed(new BlockPos(0, 0, 10), frame(Direction.UP, 2, false)));
        crafts.add(mostly);
        for (int c = 0; c < crafts.size(); c++) {
            List<WingPanels.Panel> craft = crafts.get(c).stream()
                    .map(p -> new WingPanels.Panel(p.pos(), AeroPanelFrame.axes(p.state()), AeroPanelData.DEFAULT)).toList();
            Direction base = WingAssembly.defaultWake(craft);
            if (c == crafts.size() - 1) {
                helper.assertTrue(base == Direction.EAST, "the panels' majority decides the default flight: " + base);
            }
            for (Mirror m : Mirror.values()) {
                for (Rotation r : Rotation.values()) {
                    List<WingPanels.Panel> moved = new ArrayList<>();
                    for (Placed p : crafts.get(c)) {
                        moved.add(new WingPanels.Panel(StructureTemplate.transform(p.pos(), m, r, BlockPos.ZERO),
                                AeroPanelFrame.axes(p.state().mirror(m).rotate(r)), AeroPanelData.DEFAULT));
                    }
                    Direction movedBase = WingAssembly.defaultWake(moved);
                    for (int t = 0; t < 4; t++) {
                        Direction expected = r.rotate(m.mirror(WingAssembly.turned(base, t)));
                        Direction got = WingAssembly.turned(movedBase, m == Mirror.NONE ? t : -t);
                        helper.assertTrue(got == expected, "craft " + c + ", " + m + " " + r + ", turns " + t + ": " + got + " not " + expected);
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void theDefaultFlightRunsAcrossTheLongerReachAndTurns(GameTestHelper helper) {
        // a row built along x with every panel's u along the row: the chord is the short way (z)
        for (int x = 0; x < 6; x++) {
            place(helper, BASE.offset(x, 0, 0), frame(Direction.UP, 0, false));
        }
        // and two panels broadside to that flight
        place(helper, BASE.offset(0, 2, 3), frame(Direction.NORTH, 0, false));
        place(helper, BASE.offset(1, 2, 3), frame(Direction.NORTH, 0, false));
        WingPanels.Snapshot s = gatherHere(helper, BASE);
        Direction wake = WingAssembly.defaultWake(s.panels());
        helper.assertTrue(wake == Direction.SOUTH, "the chord runs the short way: " + wake);
        WingAssembly.Geometry g = WingAssembly.build(s.panels(), wake);
        near(helper, 6, g.figures().span(), 1e-9, "span along the row");
        helper.assertTrue(g.broadside() == 2, "the two panels facing the flight are left out: " + g.broadside());
        helper.assertTrue(WingAssembly.turned(Direction.EAST, 1) == Direction.SOUTH
                && WingAssembly.turned(Direction.EAST, 4) == Direction.EAST
                && WingAssembly.turned(Direction.EAST, -1) == Direction.NORTH, "quarter turns run clockwise from above");
        boolean refused = false;
        try {
            WingAssembly.build(s.panels(), Direction.UP);
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        helper.assertTrue(refused, "a vertical flight direction is refused");
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void theFlightFiguresFollowMassAndAir(GameTestHelper helper) {
        row(helper, BASE, 12, frame(Direction.UP, 0, false));
        WingAssembly.Geometry g = geometry(helper, BASE);
        WingAssembly.Air air = new WingAssembly.Air(0.2, 11, 0.09);
        WingAssembly.Flight none = WingAssembly.fly(g, Double.NaN, null, BodyDrag.NONE, air);
        helper.assertTrue(none.damped() == null && none.stability() != null,
                "no mass: no glide, but the neutral point shows");
        // the harness: 12 plain panels at 40 kpg per 18 m^2 stall at 18.6 m/s and glide 2.9:1 with universal drag
        WingAssembly.Flight f = WingAssembly.fly(g, 40.0 / 18 * 12, null, BodyDrag.NONE, air);
        near(helper, 18.6, f.damped().stallSpeed(), 0.01, "stall speed");
        near(helper, 2.9, f.damped().bestGlide().ratio(), 0.02, "best glide with universal drag");
        near(helper, 5.2, f.clean().bestGlide().ratio(), 0.02, "best glide without it");
        helper.assertTrue(f.stabilityAlpha() < g.alphaHigh(), "the margin is taken below the stall");
        WingAssembly.Flight noAir = WingAssembly.fly(g, 26.7, null, BodyDrag.NONE, new WingAssembly.Air(0, 11, 0.09));
        helper.assertTrue(noAir.damped() == null, "no air, no glide");
        // a lone straight wing's neutral point lies at its quarter chord, where the stand-in centre of mass is
        near(helper, 0, none.stability().staticMargin(), 0.05, "a lone wing's margin about its own centre");
        // a centre of mass a tenth of a chord further forward is a tenth more stable
        Vector3D ahead = g.referenceCentre().add(0.1, WingAssembly.vector(g.wake()).negate());
        WingAssembly.Flight forward = WingAssembly.fly(g, 26.7, ahead, BodyDrag.NONE, air);
        near(helper, none.stability().staticMargin() + 0.1, forward.stability().staticMargin(), 0.01, "the margin follows the centre of mass");
        helper.succeed();
    }

    // ---- the hanging diagram -----------------------------------------------------------------------------------

    @GameTest(template = FIELD)
    public static void aDiagramHangsSavesAndTurns(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        place(helper, BASE, frame(Direction.UP, 0, false));
        ServerPlayer player = player(helper, BASE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get()));
        BlockPos panel = helper.absolutePos(BASE);
        var used = AerospaceRegistry.WING_DIAGRAM.get().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(panel).add(0, 0.5, 0), Direction.UP, panel, false)));
        helper.assertTrue(used.consumesAction(), "the item hangs a diagram on the panel's top: " + used);
        List<WingDiagramEntity> found = level.getEntitiesOfClass(WingDiagramEntity.class, new AABB(panel).inflate(2));
        helper.assertTrue(found.size() == 1, "one diagram: " + found.size());
        WingDiagramEntity d = found.get(0);
        helper.assertTrue(d.getDirection() == Direction.UP && d.getPos().equals(panel.above()) && d.survives(),
                "it lies on the panel's top, facing up");

        d.setTurns(3);
        CompoundTag tag = new CompoundTag();
        d.save(tag);
        Entity loaded = EntityType.loadEntityRecursive(tag, level, e -> e);
        helper.assertTrue(loaded instanceof WingDiagramEntity w && w.turns() == 3 && w.getDirection() == Direction.UP
                && w.orientation() == d.orientation() && w.getPos().equals(d.getPos()) && !w.hasKeptData(),
                "saved and loaded the same, and this version's data isn't kept as newer");

        Direction o = d.orientation();
        d.rotate(Rotation.CLOCKWISE_90);
        helper.assertTrue(d.orientation() == o.getClockWise() && d.turns() == 3, "a rotation turns the sheet, not the turns");
        d.mirror(Mirror.LEFT_RIGHT);
        helper.assertTrue(d.turns() == 1, "a mirror swaps a right turn for a left one: " + d.turns());
        for (int t : new int[] {0, 2}) {
            d.setTurns(t);
            d.mirror(Mirror.FRONT_BACK);
            helper.assertTrue(d.turns() == t, "a mirror keeps straight on and straight back: " + t + " -> " + d.turns());
        }
        d.setTurns(1);

        // a newer Aerospace's data is kept as it was and read only
        CompoundTag newer = new CompoundTag();
        d.save(newer);
        newer.getCompound("Diagram").putInt("Version", 99);
        newer.getCompound("Diagram").putString("Future", "kept");
        WingDiagramEntity kept = (WingDiagramEntity) EntityType.loadEntityRecursive(newer, level, e -> e);
        CompoundTag again = new CompoundTag();
        kept.save(again);
        helper.assertTrue(kept.hasKeptData() && again.getCompound("Diagram").equals(newer.getCompound("Diagram")),
                "newer data comes back unchanged");

        // turned and mirrored copies of newer data keep what they share with this version up to date
        kept.rotate(Rotation.CLOCKWISE_90);
        CompoundTag turned = new CompoundTag();
        kept.save(turned);
        helper.assertTrue(turned.getCompound("Diagram").getString("Future").equals("kept")
                        && turned.getCompound("Diagram").getByte("Orientation") == kept.orientation().get3DDataValue(),
                "the newer data stays, its orientation follows the turn");

        // on a wall: a stone block's side; a rotation turns it, and a structure's rotate-then-mirror lands where the
        // blocks do (mirrored first, then rotated)
        helper.setBlock(BASE.offset(3, 0, 0), Blocks.STONE);
        WingDiagramEntity wall = new WingDiagramEntity(level, helper.absolutePos(BASE.offset(3, 0, -1)), Direction.NORTH, Direction.UP);
        helper.assertTrue(wall.survives(), "a diagram hangs on a stone block's side");
        wall.rotate(Rotation.CLOCKWISE_90);
        helper.assertTrue(wall.getDirection() == Direction.EAST, "a wall sheet turns: " + wall.getDirection());
        WingDiagramEntity copy = new WingDiagramEntity(level, BlockPos.ZERO, Direction.EAST, Direction.UP);
        copy.rotate(Rotation.CLOCKWISE_90);
        copy.mirror(Mirror.LEFT_RIGHT);
        helper.assertTrue(copy.getDirection() == Rotation.CLOCKWISE_90.rotate(Mirror.LEFT_RIGHT.mirror(Direction.EAST)),
                "rotate then mirror lands as mirror then rotate: " + copy.getDirection());

        // a second diagram on the same wing takes the flight already set
        d.setTurns(2);
        place(helper, BASE.offset(0, 0, 1), frame(Direction.UP, 0, false));
        BlockPos next = helper.absolutePos(BASE.offset(0, 0, 1));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get()));
        AerospaceRegistry.WING_DIAGRAM.get().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(next).add(0, 0.5, 0), Direction.UP, next, false)));
        List<WingDiagramEntity> both = level.getEntitiesOfClass(WingDiagramEntity.class, new AABB(next).inflate(0.5));
        helper.assertTrue(both.stream().anyMatch(e -> e != d && e.turns() == 2), "the new diagram copies the turns");
        helper.succeed();
    }

    @GameTest(template = FIELD)
    public static void diagramsOnOneCraftShareTheFlightAndRideAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        row(helper, BASE, 3, frame(Direction.UP, 0, false));
        BlockPos a = helper.absolutePos(BASE), b = helper.absolutePos(BASE.offset(0, 0, 2));
        WingDiagramEntity first = new WingDiagramEntity(level, a.above(), Direction.UP, Direction.NORTH);
        WingDiagramEntity second = new WingDiagramEntity(level, b.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(first);
        level.addFreshEntity(second);
        ServerPlayer player = player(helper, BASE);
        String refused = WingDiagramNetwork.handleSettings(player, new WingDiagramNetwork.Settings(first.getId(), 2));
        helper.assertTrue(refused == null && first.turns() == 2 && second.turns() == 2,
                "the flight direction is the craft's: every diagram takes it (" + refused + ")");
        helper.assertTrue(WingDiagramNetwork.handleSettings(player, new WingDiagramNetwork.Settings(first.getId(), 4)) != null,
                "turns past 3 are refused");
        WingDiagramNetwork.CraftInfo ground = WingDiagramNetwork.handleCraftRequest(player, new WingDiagramNetwork.CraftRequest(first.getId()));
        helper.assertTrue(ground != null && !ground.onCraft() && ground.craft().isEmpty(), "on the ground there is no mass");
        helper.assertTrue(WingDiagramNetwork.handleCraftRequest(player, new WingDiagramNetwork.CraftRequest(first.getId())) == null,
                "a second request within the rate limit is dropped");

        // refused: out of reach, a spectator, a removed diagram, a newer Aerospace's diagram
        ServerPlayer far = player(helper, BASE);
        far.moveTo(far.getX() + 30, far.getY(), far.getZ());
        helper.assertTrue(WingDiagramNetwork.handleSettings(far, new WingDiagramNetwork.Settings(first.getId(), 1)) != null
                && WingDiagramNetwork.handleCraftRequest(far, new WingDiagramNetwork.CraftRequest(first.getId())) == null,
                "out of reach");
        ServerPlayer spectator = player(helper, BASE);
        spectator.setGameMode(GameType.SPECTATOR);
        helper.assertTrue(WingDiagramNetwork.handleSettings(spectator, new WingDiagramNetwork.Settings(first.getId(), 1)) != null,
                "a spectator changes nothing");
        WingDiagramEntity gone = new WingDiagramEntity(level, a.above().above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(gone);
        int goneId = gone.getId();
        gone.discard();
        helper.assertTrue(WingDiagramNetwork.handleSettings(player, new WingDiagramNetwork.Settings(goneId, 1)) != null,
                "a removed diagram");
        CompoundTag tag = new CompoundTag();
        second.save(tag);
        tag.getCompound("Diagram").putInt("Version", 99);
        tag.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity newer = (WingDiagramEntity) EntityType.loadEntityRecursive(tag, level, e -> e);
        level.addFreshEntity(newer);
        helper.assertTrue(WingDiagramNetwork.handleSettings(player, new WingDiagramNetwork.Settings(newer.getId(), 1)) != null,
                "a newer Aerospace's diagram is read only");
        helper.assertTrue(first.turns() == 2 && second.turns() == 2, "nothing refused changed the turns");
        newer.discard();

        List<BlockPos> blocks = new ArrayList<>();
        for (int z = 0; z < 3; z++) {
            blocks.add(helper.absolutePos(BASE.offset(0, 0, z)));
        }
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, a, blocks,
                new BoundingBox3i(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ()));
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(!first.isRemoved() && Sable.HELPER.getContaining(first) == craft,
                    "the diagram rides along into the craft");
            helper.assertTrue(WingDiagramEntity.craftTurns(level, first.getPos()) == 2, "and keeps the craft's turns");
            helper.assertTrue(first.survives(), "it still hangs on its panel in the craft");
            WingDiagramNetwork.CraftInfo info = WingDiagramNetwork.handleCraftRequest(player,
                    new WingDiagramNetwork.CraftRequest(first.getId()));
            helper.assertTrue(info != null && info.onCraft() && info.craft().equals(java.util.Optional.of(craft.getUniqueId()))
                    && Math.abs(info.mass() - craft.getMassTracker().getMass()) < 1e-9
                    && info.mass() > 0, "the server reports the craft's mass, past the rate limit: " + info);
            var com = craft.getMassTracker().getCenterOfMass();
            helper.assertTrue(com != null && Math.abs(info.comX() - com.x()) < 1e-9 && Math.abs(info.comY() - com.y()) < 1e-9
                    && Math.abs(info.comZ() - com.z()) < 1e-9, "and its centre of mass: " + info);
            WingPanels.Snapshot s = WingPanels.gather(level, first.getPos().below());
            helper.assertTrue(s.onCraft() && s.panels().size() == 3, "the wing is found on the craft: " + s.panels().size());
        });
        helper.runAfterDelay(30, helper::succeed);
    }
}
