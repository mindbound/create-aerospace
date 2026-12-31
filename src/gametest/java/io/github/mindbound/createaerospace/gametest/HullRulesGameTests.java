package io.github.mindbound.createaerospace.gametest;

import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.Cover.Panel;
import io.github.mindbound.createaerospace.airframe.Cover.Place;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.airframe.Station;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.Pieces;
import io.github.mindbound.createaerospace.gametest.HullGameTests.Body;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** How a hull is worked out, without a world: bodies along the x axis with their first frame at the origin, and what is said to stand in each place. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HullRulesGameTests {

    private HullRulesGameTests() {}

    /** A cabin whose skin runs a pixel inside of the cells round its room. */
    private static final Body TIGHT = new Body("a tight cabin", 5, Map.of(0, HullGameTests.data(new Outline(46, 46, 3, 3, 1), null, null), 4, HullGameTests.data(new Outline(46, 46, 3, 3, 1), null, null)));

    static List<Station> stations(Map<Integer, AirframeData> frames, boolean solid) {
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(AirframeGameTests.frame(Direction.UP, Direction.EAST, false));
        List<Integer> at = frames.keySet().stream().sorted().toList();
        double[] planes = new double[at.size()];
        List<Station> out = List.of();
        for (int round = 0; round < 2; round++) { // where a hoop stands doesn't go by where the next ones do
            out = IntStream.range(0, at.size()).mapToObj(i -> new Station(BlockPos.ZERO.relative(axes.v(), at.get(i)), new Look(axes, frames.get(at.get(i)), side(frames, at, planes, i, 1), side(frames, at, planes, i, -1), 0, true, solid, Set.of()))).toList();
            for (int i = 0; i < planes.length; i++) {
                planes[i] = out.get(i).look().plane();
            }
        }
        return out;
    }

    private static Look.Side side(Map<Integer, AirframeData> frames, List<Integer> at, double[] planes, int i, int way) {
        int n = i + way;
        return n < 0 || n >= at.size() ? new Look.Side(0, null, false, 0, 0) : new Look.Side(Math.abs(at.get(n) - at.get(i)), frames.get(at.get(n)).hoop(), n == 0 || n == at.size() - 1, 0, way * planes[n]);
    }

    /** One place, and what is in all others. */
    private static Function<BlockPos, Hull.Place> put(Hull.Place there, BlockPos p, Function<BlockPos, Hull.Place> others) {
        return q -> q.equals(p) ? there : others.apply(q);
    }

    private static Hull.Place free(BlockPos p) {
        return Hull.Place.FREE;
    }

    /** On a craft no cell can be set where there is none. */
    private static Hull.Place inFlight(Set<BlockPos> room, BlockPos p) {
        return !room.contains(p) ? Hull.Place.FREE : isRow(p) ? Hull.Place.TAKEN : Hull.Place.MISSING;
    }

    private static boolean isRow(BlockPos p) {
        return p.getY() == 0 && p.getZ() == 0;
    }

    private static boolean weighs(Map<BlockPos, Hull.Cell> cells, BlockPos p) {
        return cells.get(p) instanceof Hull.Cell c && c.depth() < CellBlock.SKIN_ONLY;
    }

    /** The pieces that lie in a place, whichever cell has them. */
    private static List<Pieces.Skin> in(Map<BlockPos, Hull.Cell> cells, BlockPos p) {
        List<Pieces.Skin> out = new ArrayList<>();
        cells.forEach((at, c) -> c.skins().stream().filter(k -> {
            Vector3d middle = new Vector3d();
            Pieces.middle(k.sheet(), middle);
            return BlockPos.containing(middle.x, middle.y, middle.z).offset(at).equals(p);
        }).forEach(out::add));
        return out;
    }

    /** Where covers are missing no cell weighs anything; the tip of a long needle is a whole block, and a short one weighs nothing. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void onlySkinHasWeight(GameTestHelper helper) {
        for (Body b : Stream.concat(HullGameTests.BODIES.stream(), Stream.of(TIGHT)).toList()) {
            for (int bare : b.frames().keySet()) {
                Map<Integer, AirframeData> frames = new HashMap<>(b.frames());
                frames.computeIfPresent(bare, (k, d) -> d.withCover(null));
                List<Station> body = stations(frames, false);
                Map<BlockPos, Double> skin = new HashMap<>();
                body.forEach(s -> Hull.panels(s, (p, panel, part) -> skin.merge(p, Pieces.middle(part, new Vector3d()), Double::sum)));
                Map<BlockPos, Hull.Cell> cells = Hull.cells(body, HullRulesGameTests::free);
                List<String> wrong = cells.keySet().stream().filter(p -> weighs(cells, p) && skin.getOrDefault(p, 0.0) < 0.05 && Direction.stream().map(p::relative).noneMatch(n -> skin.containsKey(n) && !weighs(cells, n))).map(BlockPos::toShortString).toList();
                assertTrue(helper, wrong.isEmpty(), b.name() + " without covers on frame " + bare + " has cells with weight where there is no skin: " + wrong);
            }
        }
        for (int length : new int[] {32, 48}) {
            Outline thin = HullGameTests.round(0.5);
            AirframeData.End needle = new AirframeData.End(length, thin);
            Map<BlockPos, Hull.Cell> cells = Hull.cells(stations(Map.of(0, HullGameTests.data(thin, null, needle), 3, HullGameTests.data(thin, needle, null)), false), p -> isRow(p) && p.getX() >= 0 && p.getX() < 4 ? Hull.Place.TAKEN : Hull.Place.FREE);
            for (int x : new int[] {-3, 6}) {
                BlockPos tip = new BlockPos(x, 0, 0), before = new BlockPos(x < 0 ? -2 : 5, 0, 0);
                assertTrue(helper, length == 32 ? !weighs(cells, tip) : weighs(cells, tip) && cells.get(tip).depth() == 8, "the tip of a needle " + length + " pixels long at " + x + " has the depth " + (cells.get(tip) instanceof Hull.Cell c ? c.depth() : -1));
                assertTrue(helper, cells.containsKey(before) && !weighs(cells, before), "a needle " + length + " pixels long has weight short of its tip, or no skin, at " + before.toShortString());
            }
        }
        helper.succeed();
    }

    /**
     * What becomes of one place in the skin after the other. Broken by a player: nobody bumps into anything there. With a block in it: the crosshair goes through the skin to that. Without a cell in flight: one looks
     * through. Shot out of a solid skin: the pieces round it show their edges.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aPlaceInTheSkinIsByItself(GameTestHelper helper) {
        for (Body b : List.of(TIGHT, HullGameTests.BODIES.get(3))) {
            List<Station> body = stations(b.frames(), true);
            Map<BlockPos, Hull.Cell> whole = Hull.cells(body, HullRulesGameTests::free);
            Set<BlockPos> room = Hull.room(body);
            whole.keySet().forEach(p -> {
                String where = " at " + p.toShortString() + " in " + b.name();
                Hull.Cell cut = Hull.cells(body, put(Hull.Place.CUT, p, HullRulesGameTests::free)).get(p);
                assertTrue(helper, cut == null || new Pieces(cut.skins()).shape().isEmpty(), "one bumps into a cell that is broken" + where);
                if (in(whole, p).stream().noneMatch(Pieces.Skin::seen)) {
                    return;
                }
                List<Pieces.Skin> before = in(Hull.cells(body, put(Hull.Place.TAKEN, p, HullRulesGameTests::free)), p);
                assertTrue(helper, before.stream().anyMatch(Pieces.Skin::seen) && new Pieces(before).aimed().isEmpty(), "the crosshair doesn't get through the skin to a chest" + where);
                if (Direction.stream().map(p::relative).anyMatch(n -> room.contains(n) && !isRow(n))) {
                    List<Pieces.Skin> gone = in(Hull.cells(body, put(Hull.Place.MISSING, p, q -> inFlight(room, q))), p);
                    assertTrue(helper, gone.stream().noneMatch(Pieces.Skin::seen), "in flight skin is drawn over the gap" + where);
                }
                Map<BlockPos, Hull.Cell> shot = Hull.cells(body, put(Hull.Place.HOLE, p, HullRulesGameTests::free));
                assertTrue(helper, joined(shot, p) < joined(whole, p), "one sees into the skin round a hole" + where);
            });
        }
        helper.succeed();
    }

    /** At how many sides solid pieces aren't drawn, as others go on there; those of one cell left out. */
    private static int joined(Map<BlockPos, Hull.Cell> cells, BlockPos but) {
        return cells.entrySet().stream().filter(e -> !e.getKey().equals(but)).flatMap(e -> e.getValue().skins().stream()).mapToInt(k -> Integer.bitCount(k.joined())).sum();
    }

    /** A block that stood against the wall outside has the wall's place; with the ground gone the wall closes there also where a torch stands behind it. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void aTorchByTheWallIsNoHole(GameTestHelper helper) {
        List<Station> body = stations(HullGameTests.BODIES.getFirst().frames(), false);
        Set<BlockPos> room = Hull.room(body);
        for (int x = 0; x < 9; x++) {
            BlockPos torch = new BlockPos(x, 0, 1), wall = torch.south();
            assertTrue(helper, room.contains(torch) && !room.contains(wall), "no wall at " + wall);
            Set<BlockPos> torn = Hull.torn(body, put(Hull.Place.HUNG, torch, put(Hull.Place.MISSING, wall, q -> inFlight(room, q))));
            assertTrue(helper, torn.equals(Set.of(wall)), "behind a torch the wall at " + wall + " stays open in flight: " + torn);
            BlockPos belly = torch.below(), floor = torch.above(); // it stood on the ground, and its floor lies over it
            Set<BlockPos> under = Hull.torn(body, put(Hull.Place.FREE, floor, put(Hull.Place.HUNG, torch, put(Hull.Place.MISSING, belly, q -> inFlight(room, q)))));
            assertTrue(helper, under.equals(Set.of(belly)), "under a torch below a floor the belly at " + belly + " stays open in flight: " + under);
        }
        helper.succeed();
    }

    /** Thick pieces leave out the sides at which they go on into each other at a hoop, but not at a waist: there one looks between them from inside. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void thickPiecesShowTheirSidesAtAWaist(GameTestHelper helper) {
        for (boolean waist : new boolean[] {false, true}) {
            AirframeData ends = HullGameTests.data(HullGameTests.round(waist ? 2.5 : 1.5), null, null), middle = HullGameTests.data(HullGameTests.round(waist ? 1.5 : 2.5), null, null);
            int[] at = {0, 0}; // sides at the middle hoop: all, and those left out
            Hull.cells(stations(Map.of(0, ends, 4, middle, 8, ends), true), HullRulesGameTests::free).forEach((p, c) -> c.skins().stream().filter(k -> k.isSkin() && k.seen()).forEach(k -> {
                List<double[]> corners = k.sheet().polygon();
                for (int i = 0; i < corners.size(); i++) {
                    double[] a = corners.get(i), b = corners.get((i + 1) % corners.size());
                    if (Math.abs(p.getX() + k.sheet().at(a[0], a[1]).x - 4.5) < 1e-6 && Math.abs(p.getX() + k.sheet().at(b[0], b[1]).x - 4.5) < 1e-6) {
                        at[0]++;
                        at[1] += k.joined() >> i & 1;
                    }
                }
            }));
            assertTrue(helper, at[0] > 20 && at[1] == (waist ? 0 : at[0]), (waist ? "at a waist " : "where it is widest ") + at[1] + " of " + at[0] + " sides are left out");
        }
        helper.succeed();
    }

    /** What goes by a piece of skin within a hundredth of a block meets it, but not far past the point of a sliver, though both its long edges run on there. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void aSliverEndsAtItsPoint(GameTestHelper helper) {
        Sheet sliver = new Sheet(new Vector3d(), new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), List.of(new double[] {0, 0}, new double[] {1, 0.01}, new double[] {1, 0}));
        Vector3d way = new Vector3d(0, 0, 1);
        assertTrue(helper, sliver.meet(new Vector3d(0.5, 0.012, -0.5), way, 0.011) == 0.5 && Double.isNaN(sliver.meet(new Vector3d(0.5, 0.012, -0.5), way)), "beside its edge it isn't met");
        assertTrue(helper, Double.isNaN(sliver.meet(new Vector3d(-0.5, 0, -0.5), way, 0.011)), "half a block past its point it is met");
        helper.succeed();
    }

    /** A block put into an opening, or a torch hung there, brings no skin back, also where the panel runs past an edge of the hull. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aBlockInAnOpeningBringsNoSkinBack(GameTestHelper helper) {
        Map<Place, Panel> open = Stream.of(Place.values()).collect(Collectors.toMap(p -> p, p -> new Panel(null, true)));
        for (Body b : List.of(TIGHT, HullGameTests.BODIES.getFirst(), HullGameTests.BODIES.get(3))) {
            Map<Integer, AirframeData> frames = new HashMap<>();
            b.frames().forEach((k, d) -> frames.put(k, d.withCover(HullGameTests.with(open))));
            List<Station> body = stations(frames, false);
            Set<BlockPos> all = Hull.cells(body, HullRulesGameTests::free).keySet();
            for (Hull.Place there : List.of(Hull.Place.TAKEN, Hull.Place.HUNG)) {
                List<String> wrong = all.stream().filter(p -> Hull.cells(body, put(there, p, HullRulesGameTests::free)).values().stream().anyMatch(c -> c.skins().stream().anyMatch(k -> k.kind() != Pieces.Kind.OPEN))).map(BlockPos::toShortString).toList();
                assertTrue(helper, wrong.isEmpty(), "all panels of " + b.name() + " are open, and yet there is skin round a block (" + there + ") at " + wrong.size() + " of " + all.size() + " places: " + wrong);
            }
        }
        helper.succeed();
    }
}
