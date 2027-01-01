package io.github.mindbound.createaerospace.gametest;

import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.gametest.WingDesignGameTests.Placed;
import io.github.mindbound.createaerospace.wire.Wires;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingHinges.Angles;
import io.github.mindbound.createaerospace.wing.WingHinges.Box;
import io.github.mindbound.createaerospace.wing.WingHinges.Hinge;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.FRAMES;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.UP;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.snapshot;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.wing;

/** Hinges as the panels keep them and the wing design diagram sets them; what the flaps then do is in {@link WingFlapGameTests}. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingHingeGameTests {

    private WingHingeGameTests() {}

    private static final String EMPTY = "empty", FIELD = "panel_field";
    private static final Angles SET = new Angles(-30, 250, 120);

    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    /** The panels with a plan carried out. */
    private static List<Placed> with(GameTestHelper helper, List<Placed> placed, Direction wake, @Nullable Angles angles, Box... boxes) {
        WingHinges.Plan plan = WingHinges.plan(snapshot(placed, Map.of()).panels(), wake, List.of(boxes), angles);
        assertTrue(helper, plan.refusal() == null, "refused: " + plan.refusal());
        return placed.stream().map(q -> plan.hinges().containsKey(q.pos()) ? new Placed(q.pos(), q.state(), q.data().withHinge(plan.hinges().get(q.pos()))) : q).toList();
    }

    private static List<Hinge> found(List<Placed> placed, Direction wake) {
        return WingHinges.find(snapshot(placed, Map.of()).panels(), wake);
    }

    private static AeroPanelBlockEntity load(GameTestHelper helper, BlockPos pos, BlockState state, CompoundTag tag) {
        AeroPanelBlockEntity panel = new AeroPanelBlockEntity(pos, state);
        panel.loadWithComponents(tag, registries(helper));
        return panel;
    }

    private static HolderLookup.Provider registries(GameTestHelper helper) {
        return helper.getLevel().registryAccess();
    }

    // ---- what the panels keep ----------------------------------------------------------------------------------------

    /** In every frame, turned every way and mirrored: the same flap, down is down, its wires where they went; a fin's left is a mirrored one's right. */
    @GameTest(template = EMPTY)
    public static void aHingeTurnsWithItsWing(GameTestHelper helper) {
        List<Placed> fin = new ArrayList<>();
        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 2; x++) {
                fin.add(new Placed(p(x, y, 0), frame(Direction.SOUTH, 1, true)));
            }
        }
        record Case(String name, List<Placed> panels, Box box, boolean upright, boolean allMoving) {}
        List<Case> cases = new ArrayList<>();
        for (BlockState state : FRAMES) {
            cases.add(new Case("wing of " + state, wing(2, -4, 3, state), new Box(p(1, 0, 1), p(1, 0, 3)), false, false));
        }
        cases.add(new Case("two deep", wing(4, 0, 4, FRAMES[2]), new Box(p(2, 0, 0), p(3, 0, 2)), false, false));
        cases.add(new Case("all of it", wing(2, 0, 4, FRAMES[4]), new Box(p(0, 0, 0), p(1, 0, 4)), false, true));
        cases.add(new Case("rudder", fin, new Box(p(1, 0, 0), p(1, 2, 0)), true, false));
        cases.add(new Case("whole fin", fin, new Box(p(0, 0, 0), p(1, 2, 0)), true, true));
        for (Case c : cases) {
            List<Placed> set = with(helper, c.panels, Direction.EAST, SET, c.box);
            Hinge h = found(set, Direction.EAST).getFirst();
            assertTrue(helper, h.fault() == null && h.box().equals(c.box) && h.angles().equals(SET) && h.allMoving() == c.allMoving && h.first().equals(c.box.from()), c.name + ": " + h);
            assertTrue(helper, set.stream().filter(q -> q.data().hinge() != null).count() == c.box.cells().size(), c.name + ": other panels say they are part of it");
            long bars = set.stream().filter(q -> q.data().hinge() != null && q.data().hinge().bar()).peek(q -> assertTrue(helper, q.pos().getX() == c.box.from().getX(), c.name + ": a bar behind the front")).count();
            assertTrue(helper, bars == (c.allMoving ? 0 : c.box.size(c.upright ? Direction.Axis.Y : Direction.Axis.Z)), c.name + ": bars on " + bars);
            // about the axis, down (left) is positive: the trailing edge goes there
            Vector3D goes = h.axis().crossProduct(Vector3D.PLUS_I);
            assertTrue(helper, goes.dotProduct(c.upright ? Vector3D.PLUS_K : Vector3D.MINUS_J) > 0.99, c.name + ": turns to " + goes);
            assertTrue(helper, Math.abs(h.point().getX() - (c.allMoving ? 0.5 : c.box.from().getX())) < 1e-6, c.name + ": the line at " + h.point());
            Wires.Spot servo = new Wires.Spot(c.box.from().offset(-3, 1, 2), Wires.SERVO), hook = new Wires.Spot(c.box.from().offset(-1, 0, 5), 7);
            for (Rotation rotation : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    String how = c.name + ", " + rotation + ", " + mirror + ": ";
                    List<Placed> turned = new ArrayList<>();
                    for (Placed q : set) {
                        BlockState state = q.state().mirror(mirror).rotate(helper.getLevel(), q.pos(), rotation);
                        BlockPos to = StructureTemplate.transform(q.pos(), mirror, rotation, BlockPos.ZERO);
                        AeroPanelBlockEntity was = new AeroPanelBlockEntity(q.pos(), q.state());
                        was.setData(q.data());
                        was.setBearing();
                        was.setWires(List.of(new Wires.Wire(was.toHere(servo), List.of(was.toHere(hook)), true, true, false)));
                        AeroPanelBlockEntity now = load(helper, to, state, was.saveWithoutMetadata(registries(helper)));
                        assertTrue(helper, now.getData().equals(q.data()), how + "saved as " + q.data().hinge() + ", read as " + now.getData().hinge());
                        assertTrue(helper, now.hasBearing() && now.wires().equals(was.wires()), how + "wires " + now.wires());
                        Wires.Wire wire = now.wires().getFirst();
                        for (Wires.Spot spot : List.of(servo, hook)) {
                            Wires.Spot found = now.fromHere(spot == servo ? wire.end() : wire.hooks().getFirst());
                            assertTrue(helper, found.equals(new Wires.Spot(StructureTemplate.transform(spot.pos(), mirror, rotation, BlockPos.ZERO), spot.part())), how + "a part at " + found);
                        }
                        turned.add(new Placed(to, state, now.getData()));
                    }
                    Direction wake = rotation.rotate(mirror.mirror(Direction.EAST));
                    List<Hinge> all = found(turned, wake);
                    Angles swapped = new Angles(-SET.neutral(), SET.up(), SET.down());
                    assertTrue(helper, all.size() == 1 && all.getFirst().fault() == null && all.getFirst().allMoving() == c.allMoving, how + all);
                    assertTrue(helper, all.getFirst().box().equals(Box.of(StructureTemplate.transform(c.box.from(), mirror, rotation, BlockPos.ZERO),
                            StructureTemplate.transform(c.box.to(), mirror, rotation, BlockPos.ZERO))), how + all.getFirst().box());
                    assertTrue(helper, all.getFirst().angles().equals(c.upright && mirror != Mirror.NONE ? swapped : SET), how + all.getFirst().angles());
                    assertTrue(helper, found(turned, wake.getOpposite()).getFirst().fault().contains("another way"), how + "fine for a craft that flies the other way");
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void hingesAreSavedAndCheckedWhenRead(GameTestHelper helper) {
        List<Placed> set = with(helper, wing(2, 0, 3, UP), Direction.EAST, SET, new Box(p(1, 0, 0), p(1, 0, 2)));
        for (Placed q : set) {
            AeroPanelBlockEntity panel = new AeroPanelBlockEntity(q.pos(), q.state());
            panel.setData(q.data());
            CompoundTag safe = new CompoundTag(); // what Create's schematics keep
            panel.writeSafe(safe, registries(helper));
            CompoundTag full = panel.saveWithoutMetadata(registries(helper));
            for (CompoundTag tag : List.of(safe, full)) {
                assertTrue(helper, load(helper, q.pos(), q.state(), tag).getData().equals(q.data()), "read back: " + tag);
                CompoundTag shape = shape(tag);
                assertTrue(helper, shape == null || shape.getInt("Version") == (q.data().hinge() == null ? 2 : 3), "an older Aerospace takes it for its own: " + shape);
            }
            if (q.data().hinge() == null) {
                continue;
            }
            int[] right = shape(full).getIntArray("Hinge");
            CompoundTag other = full.copy(); // the first panel says it is another, another says it is the first
            int[] steps = right.clone();
            steps[0] = q.data().hinge().isFirst() ? 1 : 0;
            steps[1] = 0;
            shape(other).putIntArray("Hinge", steps);
            AeroPanelBlockEntity taken = load(helper, q.pos(), q.state(), other);
            assertTrue(helper, taken.hasKeptData() || taken.getData().hinge() == null, "taken for a hinge: " + taken.getData().hinge());
            for (int k = 0; k < right.length; k++) {
                for (int wrong : new int[] {Integer.MIN_VALUE, 1000}) {
                    CompoundTag tag = full.copy();
                    int[] bad = right.clone();
                    bad[k] = wrong;
                    shape(tag).putIntArray("Hinge", bad);
                    AeroPanelBlockEntity read = load(helper, q.pos(), q.state(), tag);
                    boolean flag = k == 3 || k == 8; // any number but 0 is yes
                    assertTrue(helper, flag || read.hasKeptData() || read.getData().hinge() == null, "number " + k + " as " + wrong + " is taken for a hinge: " + read.getData().hinge());
                }
            }
        }
        helper.succeed();
    }

    private static @Nullable CompoundTag shape(CompoundTag tag) {
        for (String key : tag.getAllKeys()) {
            if (tag.get(key) instanceof CompoundTag t && t.contains("Version")) {
                return t;
            }
        }
        return null;
    }

    /** What becomes of the flaps in a box: taken away, gone on with. */
    @GameTest(template = EMPTY)
    public static void aFlapTakesAnothersPlace(GameTestHelper helper) {
        List<Placed> set = with(helper, wing(3, 0, 9, UP), Direction.EAST, SET, new Box(p(2, 0, 1), p(2, 0, 4)), new Box(p(2, 0, 6), p(2, 0, 9)));
        assertTrue(helper, found(set, Direction.EAST).size() == 2, "a pair");
        record Case(String name, Box box, BlockPos first, int left) {}
        for (Case c : List.of(new Case("smaller, its first panel in it", new Box(p(2, 0, 0), p(2, 0, 2)), p(2, 0, 1), 1),
                new Case("without its first panel", new Box(p(2, 0, 3), p(2, 0, 5)), p(2, 0, 3), 1),
                new Case("deeper", new Box(p(1, 0, 1), p(2, 0, 4)), p(2, 0, 1), 1),
                new Case("over both", new Box(p(2, 0, 0), p(2, 0, 9)), p(2, 0, 1), 0),
                new Case("beside them", new Box(p(2, 0, 5), p(2, 0, 5)), p(2, 0, 5), 2))) {
            WingHinges.Plan plan = WingHinges.plan(snapshot(set, Map.of()).panels(), Direction.EAST, List.of(c.box), Angles.USUAL);
            assertTrue(helper, plan.refusal() == null, c.name + ": " + plan.refusal());
            List<Placed> then = with(helper, set, Direction.EAST, Angles.USUAL, c.box);
            List<Hinge> all = found(then, Direction.EAST);
            assertTrue(helper, all.size() == c.left + 1 && all.stream().allMatch(h -> h.fault() == null), c.name + ": " + all);
            assertTrue(helper, all.stream().anyMatch(h -> h.box().equals(c.box) && h.first().equals(c.first) && h.angles().equals(Angles.USUAL)), c.name + ": " + all);
            assertTrue(helper, then.stream().filter(q -> q.data().hinge() != null).count() == all.stream().mapToLong(h -> h.box().cells().size()).sum(), c.name + ": panels of no flap left over");
        }
        // taken away by any of its panels, and again: nothing to do
        List<Placed> without = with(helper, set, Direction.EAST, null, new Box(p(2, 0, 4), p(2, 0, 4)));
        assertTrue(helper, found(without, Direction.EAST).size() == 1 && without.stream().filter(q -> q.data().hinge() != null).count() == 4, "one taken away");
        assertTrue(helper, WingHinges.plan(snapshot(without, Map.of()).panels(), Direction.EAST, List.of(new Box(p(2, 0, 4), p(2, 0, 4))), null).hinges().isEmpty(), "nothing to take away");
        // the first panel lost: what is left is seen, can't turn, and can be taken away
        List<Placed> broken = set.stream().filter(q -> !q.pos().equals(p(2, 0, 1))).toList();
        List<Hinge> all = found(broken, Direction.EAST);
        assertTrue(helper, all.size() == 2 && all.stream().filter(h -> h.fault() != null && h.box().equals(new Box(p(2, 0, 2), p(2, 0, 4)))).count() == 1, "without its first panel: " + all);
        assertTrue(helper, found(with(helper, broken, Direction.EAST, null, new Box(p(2, 0, 2), p(2, 0, 4))), Direction.EAST).size() == 1, "the rest can't be taken away");
        // another panel in its place says nothing of a flap
        List<Placed> replaced = new ArrayList<>(broken);
        replaced.add(new Placed(p(2, 0, 1), UP));
        assertTrue(helper, found(replaced, Direction.EAST).stream().filter(h -> h.fault() != null).count() == 1, "a new panel in the first one's place makes it whole");
        // a flap made on it leaves nothing of the old one, and marks left by a schematic say nothing of the flap they point to
        List<Placed> alone = with(helper, replaced, Direction.EAST, SET, new Box(p(2, 0, 1), p(2, 0, 1)));
        assertTrue(helper, alone.stream().filter(q -> q.data().hinge() != null).count() == 5, "the rest of the old one stays");
        List<Placed> printed = new ArrayList<>(alone.stream().filter(q -> q.pos().getX() != 2 || q.pos().getZ() < 2 || q.pos().getZ() > 4).toList());
        set.stream().filter(q -> q.pos().getX() == 2 && q.pos().getZ() >= 2 && q.pos().getZ() <= 4).forEach(printed::add);
        for (Angles by : new Angles[] {SET, null}) {
            Box over = new Box(p(2, 0, 3), p(2, 0, 4));
            WingHinges.Plan plan = WingHinges.plan(snapshot(printed, Map.of()).panels(), Direction.EAST, List.of(over), by);
            assertTrue(helper, plan.refusal() == null, "over old marks: " + plan);
            List<Placed> then = with(helper, printed, Direction.EAST, by, over);
            assertTrue(helper, found(then, Direction.EAST).stream().filter(h -> h.fault() == null).count() == (by == null ? 2 : 3), "over old marks: " + found(then, Direction.EAST));
            assertTrue(helper, then.stream().filter(q -> q.pos().getZ() > 2 && q.pos().getZ() < 5 && q.data().hinge() != null).count() == (by == null ? 0 : 2), "old marks stay under it");
        }
        replaced = new ArrayList<>(set.stream().filter(q -> !q.pos().equals(p(2, 0, 3))).toList());
        replaced.add(new Placed(p(2, 0, 3), UP));
        assertTrue(helper, found(replaced, Direction.EAST).stream().filter(h -> h.fault() != null && h.first().equals(p(2, 0, 1))).count() == 1, "a new panel within it makes it whole");
        List<Placed> tail = new ArrayList<>(with(helper, wing(2, 0, 4, UP), Direction.EAST, SET, new Box(p(0, 0, 0), p(1, 0, 4))));
        tail.add(new Placed(p(-1, 0, 2), UP));
        assertTrue(helper, String.valueOf(found(tail, Direction.EAST).getFirst().fault()).contains("in front"), "a wing put before a whole tail: " + found(tail, Direction.EAST));
        // panels that can't be one
        record No(String why, Box box, Placed other) {}
        for (No n : List.of(new No("facing the same way", new Box(p(2, 0, 0), p(2, 0, 2)), new Placed(p(2, 0, 1), FRAMES[3])),
                new No("facing the same way", new Box(p(2, 0, 8), p(2, 0, 10)), new Placed(p(2, 0, 12), UP)),
                new No("along the flight", new Box(p(2, 0, 12), p(2, 0, 12)), new Placed(p(2, 0, 12), frame(Direction.EAST, 0, false))))) {
            List<Placed> odd = new ArrayList<>(wing(3, 0, 9, UP).stream().filter(q -> !q.pos().equals(n.other.pos())).toList());
            odd.add(n.other);
            String why = WingHinges.plan(snapshot(odd, Map.of()).panels(), Direction.EAST, List.of(n.box), SET).refusal();
            assertTrue(helper, why != null && why.contains(n.why), n + ": " + why);
        }
        assertTrue(helper, new Box(p(Integer.MIN_VALUE, 0, Integer.MIN_VALUE), p(Integer.MAX_VALUE, 0, Integer.MAX_VALUE)).isTooLarge(), "a box whose size is too large to count");
        // more than the craft can have, wherever the last one lies
        List<Placed> many = wing(2, -2, 39, UP);
        for (int k = 0; k <= WingHinges.FLAP_LIMIT; k++) {
            WingHinges.Plan plan = WingHinges.plan(snapshot(many, Map.of()).panels(), Direction.EAST, List.of(new Box(p(1, 0, 2 * k), p(1, 0, 2 * k))), SET);
            assertTrue(helper, (plan.refusal() == null) == (k < WingHinges.FLAP_LIMIT), "flap " + (k + 1) + ": " + plan.refusal());
            many = k < WingHinges.FLAP_LIMIT ? with(helper, many, Direction.EAST, SET, new Box(p(1, 0, 2 * k), p(1, 0, 2 * k))) : many;
        }
        String over = WingHinges.plan(snapshot(many, Map.of()).panels(), Direction.EAST, List.of(new Box(p(1, 0, -2), p(1, 0, -2))), SET).refusal();
        assertTrue(helper, over != null && over.contains("at most"), "one more before the others: " + over);
        assertTrue(helper, WingHinges.plan(snapshot(many, Map.of()).panels(), Direction.EAST, List.of(new Box(p(1, 0, 0), p(1, 0, 0))), Angles.USUAL).refusal() == null, "one of as many as there can be isn't set");
        // the other half of the wing: across its middle, whatever its rows
        List<BlockPos> places = wing(2, -5, 4, UP).stream().map(Placed::pos).toList();
        assertTrue(helper, WingHinges.mirrored(new Box(p(1, 0, 2), p(1, 0, 4)), places, Direction.EAST).equals(new Box(p(1, 0, -5), p(1, 0, -3))), "mirrored");
        helper.succeed();
    }

    // ---- the sheet's payload -------------------------------------------------------------------------------------------

    private static ServerPlayer player(GameTestHelper helper, BlockPos at) {
        return WingDesignGameTests.player(helper, at);
    }

    /** Boxes by their places in the test, sent as the screen does: from the block the sheet hangs on. */
    private static WingDiagramNetwork.Outcome send(ServerPlayer by, WingDiagramEntity sheet, @Nullable Angles angles, int stroke, Box... boxes) {
        return WingDiagramNetwork.handleHinges(by, new WingDiagramNetwork.Hinges(sheet.getId(), 0, Optional.ofNullable(sheet.surface()), List.of(boxes), Optional.ofNullable(angles), stroke));
    }

    private static void refused(GameTestHelper helper, String why, WingDiagramNetwork.Outcome o) {
        assertTrue(helper, !o.done() && o.message().contains(why), "to be refused with \"" + why + "\": " + o);
    }

    private static void done(GameTestHelper helper, WingDiagramNetwork.Outcome o) {
        assertTrue(helper, o.done(), "refused: " + o);
    }

    @GameTest(template = FIELD)
    public static void theSheetMakesFlaps(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(6, 18, 12); // its own height: gathering reaches 8 up and down
        for (int z = -5; z <= 5; z++) {
            for (int x = 0; x < 2; x++) {
                place(helper, base.offset(x, 0, z), UP);
            }
        }
        BlockPos on = helper.absolutePos(base);
        WingDiagramEntity sheet = new WingDiagramEntity(level, on.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(sheet);
        WingPanels.Snapshot s = WingPanels.gather(level, on);
        Direction wake = WingAssembly.defaultWake(s.panels());
        assertTrue(helper, wake == Direction.EAST, "it flies " + wake);
        Box left = new Box(p(1, 0, -5), p(1, 0, -3)), right = new Box(p(1, 0, 3), p(1, 0, 5));
        java.util.function.Supplier<List<Hinge>> now = () -> WingHinges.find(WingPanels.gather(level, on).panels(), wake);
        ServerPlayer one = player(helper, on);
        // what it won't take
        ServerPlayer far = player(helper, on.offset(30, 0, 0));
        refused(helper, "reach", send(far, sheet, SET, 1, left));
        ServerPlayer other = player(helper, on);
        refused(helper, "can't be a flap", send(other, sheet, SET, 1));
        refused(helper, "can't be a flap", send(other, sheet, new Angles(0, 451, 0), 1, left));
        refused(helper, "can't be a flap", send(other, sheet, new Angles(50, 40, 0), 1, left));
        refused(helper, "can't be a flap", send(other, sheet, new Angles(Integer.MIN_VALUE, 40, 0), 1, left));
        refused(helper, "can't be a flap", send(other, sheet, SET, 1, new Box(p(Integer.MIN_VALUE, 0, 0), p(Integer.MAX_VALUE, 0, 0))));
        refused(helper, "share a panel", send(other, sheet, SET, 1, left, new Box(p(1, 0, -3), p(1, 0, -1))));
        refused(helper, "behind it", send(other, sheet, SET, 1, right, new Box(p(0, 0, -5), p(0, 0, -3))));
        ServerPlayer third = player(helper, on);
        refused(helper, "direction", WingDiagramNetwork.handleHinges(third, new WingDiagramNetwork.Hinges(sheet.getId(), 1, Optional.empty(), List.of(left), Optional.of(SET), 1)));
        refused(helper, "surface", WingDiagramNetwork.handleHinges(third, new WingDiagramNetwork.Hinges(sheet.getId(), 0, Optional.of(p(0, 40, 0)), List.of(left), Optional.of(SET), 1)));
        assertTrue(helper, now.get().isEmpty(), "refused, but there: " + now.get());
        // a pair, then its angles by three presses: two steps to undo
        done(helper, send(one, sheet, Angles.USUAL, 7, left, right));
        assertTrue(helper, now.get().size() == 2 && now.get().stream().allMatch(h -> h.fault() == null && h.angles().equals(Angles.USUAL)), "the pair: " + now.get());
        for (int k = 1; k <= 3; k++) {
            done(helper, send(one, sheet, new Angles(0, 200 + 10 * k, 200), 8, left, right));
        }
        assertTrue(helper, now.get().stream().allMatch(h -> h.angles().down() == 230), "pressed three times: " + now.get());
        // a design laid on the wing leaves them
        List<AeroPanelData> before = datas(level, s);
        done(helper, WingDesignGameTests.design(player(helper, on), sheet, WingDesign.of(5.5, 0, 2, 0.5, 1.75), true, 0));
        assertTrue(helper, !before.equals(datas(level, s)) && now.get().size() == 2 && now.get().stream().allMatch(h -> h.fault() == null && h.angles().down() == 230), "after a design: " + now.get());
        ServerPlayer lays = one;
        done(helper, WingDiagramNetwork.handleUndo(lays, new WingDiagramNetwork.Undo(sheet.getId(), false)));
        assertTrue(helper, now.get().size() == 2 && now.get().stream().allMatch(h -> h.angles().equals(Angles.USUAL)), "undone in one go: " + now.get());
        helper.runAfterDelay(20, () -> { // undo has its rate
            done(helper, WingDiagramNetwork.handleUndo(lays, new WingDiagramNetwork.Undo(sheet.getId(), false)));
            assertTrue(helper, now.get().isEmpty(), "the pair undone: " + now.get());
            done(helper, WingDiagramNetwork.handleUndo(lays, new WingDiagramNetwork.Undo(sheet.getId(), true)));
            assertTrue(helper, now.get().size() == 2, "the pair done again: " + now.get());
            done(helper, send(player(helper, on), sheet, null, 9, left));
            assertTrue(helper, now.get().size() == 1 && now.get().getFirst().box().equals(right), "one of them taken away: " + now.get());
            helper.succeed();
        });
    }

    private static List<AeroPanelData> datas(ServerLevel level, WingPanels.Snapshot s) {
        return s.panels().stream().map(q -> ((AeroPanelBlockEntity) level.getBlockEntity(q.rel().offset(s.origin()))).getData()).toList();
    }

    /** Steps are undone for what they changed: a shape under a hinge set since, a hinge on a panel shaped since; a flap as a whole or not at all. */
    @GameTest(template = FIELD)
    public static void undoTellsHingesFromShapes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(6, 305, 12);
        for (int z = 0; z < 4; z++) {
            for (int x = 0; x < 2; x++) {
                place(helper, base.offset(x, 0, z), UP);
            }
        }
        BlockPos on = helper.absolutePos(base), aft = on.offset(1, 0, 1);
        Box box = new Box(p(1, 0, 0), p(1, 0, 2));
        java.util.function.Supplier<List<Hinge>> now = () -> WingHinges.find(WingPanels.gather(level, on).panels(), Direction.EAST);
        java.util.function.BiFunction<@Nullable Angles, Box, List<AeroPanelEdits.Change>> set = (angles, b) -> {
            WingPanels.Snapshot s = WingPanels.gather(level, on);
            WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(b), angles);
            assertTrue(helper, plan.refusal() == null, "refused: " + plan.refusal());
            return WingHinges.set(level, s, on, plan, q -> true).changes();
        };
        java.util.function.DoubleFunction<List<AeroPanelEdits.Change>> bump = h ->
                AeroPanelEdits.apply(level, List.of(new AeroPanelEdits.SetHeight(aft, 4, 4, AeroPanelEdits.Surface.UPPER, false, h))).changes();
        java.util.function.Supplier<AeroPanelData> data = () -> ((AeroPanelBlockEntity) level.getBlockEntity(aft)).getData();
        AeroPanelData plain = data.get();
        AeroPanelHistory shaper = AeroPanelHistory.of(UUID.randomUUID()), hinger = AeroPanelHistory.of(UUID.randomUUID());
        // shaped, then made a flap by another player; the first undoes: the shape goes, the flap stays
        shaper.record(level.dimension(), 1, bump.apply(0.7));
        hinger.record(level.dimension(), 1, set.apply(SET, box));
        assertTrue(helper, shaper.undo(level.getServer()).restored() == 1 && data.get().isShapedAs(plain) && now.get().size() == 1 && now.get().getFirst().fault() == null, "the shape undone: " + now.get());
        assertTrue(helper, shaper.redo(level.getServer()).restored() == 1 && !data.get().isShapedAs(plain) && now.get().size() == 1, "the shape done again: " + now.get());
        // the other undoes the flap: the shape stays
        assertTrue(helper, hinger.undo(level.getServer()).restored() == 3 && now.get().isEmpty() && !data.get().isShapedAs(plain), "the flap undone: " + now.get());
        assertTrue(helper, hinger.redo(level.getServer()).restored() == 3 && now.get().size() == 1, "the flap done again");
        // its angles set by someone else since, which is on the first panel alone: none of it is undone
        set.apply(Angles.USUAL, box);
        assertTrue(helper, hinger.undo(level.getServer()).restored() == 0 && now.get().size() == 1 && now.get().getFirst().fault() == null, "half a flap: " + now.get());
        // one of its panels gone since: the rest is undone
        set.apply(null, box);
        hinger.record(level.dimension(), 2, set.apply(SET, box));
        level.setBlock(on.offset(1, 0, 2), Blocks.AIR.defaultBlockState(), 3);
        assertTrue(helper, hinger.undo(level.getServer()).restored() == 2 && now.get().isEmpty(), "with a panel gone: " + now.get());
        // and it isn't made again without that panel
        assertTrue(helper, hinger.redo(level.getServer()).restored() == 0 && now.get().isEmpty(), "part of a flap made again: " + now.get());
        helper.succeed();
    }

    /** A bearing is its panel's: whatever becomes of the flap, it and its wires stay, and an undo brings no second one. */
    @GameTest(template = FIELD)
    public static void theBearingStaysOnItsPanel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(6, 335, 12);
        for (int z = 0; z < 8; z++) {
            for (int x = 0; x < 2; x++) {
                place(helper, base.offset(x, 0, z), UP);
            }
        }
        BlockPos on = helper.absolutePos(base);
        java.util.function.BiFunction<@Nullable Angles, Box, List<AeroPanelEdits.Change>> set = (angles, b) -> {
            WingPanels.Snapshot s = WingPanels.gather(level, on);
            WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(b), angles);
            AeroPanelEdits.Result done = plan.refusal() == null ? WingHinges.set(level, s, on, plan, q -> true) : null;
            assertTrue(helper, done != null && done.refused().isEmpty(), "refused: " + plan.refusal());
            return done.changes();
        };
        java.util.function.IntFunction<AeroPanelBlockEntity> at = z -> (AeroPanelBlockEntity) level.getBlockEntity(on.offset(1, 0, z));
        AeroPanelHistory history = AeroPanelHistory.of(UUID.randomUUID());
        history.record(level.dimension(), 1, set.apply(SET, new Box(p(1, 0, 0), p(1, 0, 3))));
        WingFlapGameTests.wire(level, on.offset(1, 0, 2), on.offset(0, 1, 5), true);
        List<Wires.Wire> wires = at.apply(2).wires();
        List<Runnable> steps = List.of(() -> history.undo(level.getServer()), () -> history.redo(level.getServer()), () -> set.apply(Angles.USUAL, new Box(p(1, 0, 2), p(1, 0, 4))),
                () -> set.apply(null, new Box(p(1, 0, 3), p(1, 0, 3))), () -> set.apply(SET, new Box(p(1, 0, 1), p(1, 0, 6))));
        for (int i = 0; i < steps.size(); i++) {
            steps.get(i).run();
            for (int z = 0; z < 8; z++) {
                assertTrue(helper, at.apply(z).hasBearing() == (z == 2) && at.apply(z).wires().equals(z == 2 ? wires : List.of()), "step " + i + ": at " + z + " " + at.apply(z).wires());
            }
        }
        at.apply(7).accept(at.apply(2)); // as a schematic printed over it does
        assertTrue(helper, at.apply(7).hasBearing() && at.apply(7).wires().equals(wires), "printed over: " + at.apply(7).wires());
        helper.succeed();
    }

    // ---- what the sheet says of them --------------------------------------------------------------------------------------

    /** What the sheet says is missing at the nose makes a tail-heavy craft glide steadily, clear of its stall, and a little less doesn't; where no weight would do, it says none. */
    @GameTest(template = EMPTY)
    public static void theBallastSuffices(GameTestHelper helper) {
        List<Placed> craft = new ArrayList<>(wing(2, -6, 6, UP));
        for (int z = -2; z <= 2; z++) {
            craft.add(new Placed(p(9, 0, z), UP));
        }
        WingAssembly.Air air = new WingAssembly.Air(0.2, 11, 0.09);
        for (Rotation turn : Rotation.values()) {
            Direction wake = turn.rotate(Direction.EAST);
            Vector3D back = WingAssembly.vector(wake);
            BlockPos origin = new BlockPos(100, 5, -40);
            BoundingBox3i box = BoundingBox3i.from(Stream.of(p(-7, 0, -3), p(9, 2, 4)).map(q -> q.rotate(turn).offset(origin)).toList());
            double ahead = WingAssembly.ahead(box, origin, wake, back.scalarMultiply(2).add(new Vector3D(0.5, 0.5, 0.5)));
            assertTrue(helper, Math.abs(ahead - 9) < 1e-9, turn + ": the first block, 7 before the middle one, lies " + ahead + " before a place 2 behind that");
            List<Placed> turned = with(helper, craft, Direction.EAST, new Angles(-40, 200, 200), new Box(p(9, 0, -2), p(9, 0, 2))).stream().map(q -> new Placed(q.pos().rotate(turn), q.state().rotate(helper.getLevel(), q.pos(), turn), q.data())).toList();
            WingAssembly.Geometry g = WingAssembly.build(snapshot(turned, Map.of()), wake, null, true);
            // a tail tilted too much, or held so by a servo, is no matter of weight, though weight would do
            for (int k = 0; k < 2; k++) {
                List<Placed> steep = with(helper, craft, Direction.EAST, new Angles(k == 0 ? -70 : 0, 200, 200), new Box(p(9, 0, -2), p(9, 0, 2))).stream().map(q -> new Placed(q.pos().rotate(turn), q.state().rotate(helper.getLevel(), q.pos(), turn), q.data())).toList();
                WingPanels.Snapshot n = snapshot(steep, Map.of());
                BlockPos first = WingHinges.find(n, wake).getFirst().first();
                WingAssembly.Geometry t = WingAssembly.build(new WingPanels.Snapshot(n.origin(), n.craft(), n.panels(), n.keptData(), n.truncated(), n.cells(), n.out(), k == 0 ? Map.of() : Map.of(first, -4.0)), wake, null, true);
                Vector3D middle = back.scalarMultiply(k).add(new Vector3D(0.5, 0.5, 0.5));
                WingAssembly.Flight f = WingAssembly.fly(t, 30, middle, BodyDrag.NONE, air);
                assertTrue(helper, f.handsOff() == null && f.stability().staticMargin() > 0.15 == (k == 0), turn + ", tilted " + k + ": " + f.handsOff() + ", " + f.stability());
                assertTrue(helper, Double.isNaN(WingAssembly.noseBallast(t, f, 30, middle, BodyDrag.NONE, 8)), turn + ": tilted " + k + ", weight is said to do");
            }
            Vector3D far = back.scalarMultiply(4).add(new Vector3D(0.5, 0.5, 0.5));
            assertTrue(helper, Double.isNaN(WingAssembly.noseBallast(g, WingAssembly.fly(g, 30, far, BodyDrag.NONE, air), 30, far, BodyDrag.NONE, 8)), turn + ": more than its own weight at the nose");
            for (double aft : new double[] {0.8, 1, 2}) {
                for (double area : new double[] {0, 5}) { // a body a little under the wing, with a good part of the craft's drag
                    Vector3D middle = back.scalarMultiply(aft).add(new Vector3D(0.5, 0.5, 0.5));
                    BodyDrag body = new BodyDrag(area, middle.add(new Vector3D(0, -0.1, 0)));
                    WingAssembly.Flight f = WingAssembly.fly(g, 30, middle, body, air);
                    String how = turn + ", " + aft + " back, a body of " + area + ": ";
                    double b = WingAssembly.noseBallast(g, f, 30, middle, body, 8);
                    assertTrue(helper, f.handsOff() == null && b > 0 && b < 15, how + "it wants " + b + ", hands off " + f.handsOff());
                    WingAssembly.Flight with = WingAssembly.fly(g, 30 + b, middle.subtract(back.scalarMultiply(8 * b / (30 + b))), body, air), less = WingAssembly.fly(g, 30 + 0.97 * b, middle.subtract(back.scalarMultiply(8 * 0.97 * b / (30 + 0.97 * b))), body, air);
                    // the most it can lift, over what it lifts: the square of its speed over the slowest one, but for how steeply it glides
                    double most = f.damped().maxLift();
                    assertTrue(helper, with.handsOff() != null && most / with.handsOff().lift() >= 1.399 * 1.399 && most / with.handsOff().lift() < 1.45 * 1.45, how + "with " + b + " it flies " + with.handsOff() + ", stalls at " + with.damped().stallSpeed());
                    assertTrue(helper, less.handsOff() == null || most / less.handsOff().lift() < 1.4 * 1.4, how + "less would do");
                    assertTrue(helper, Double.isNaN(WingAssembly.noseBallast(g, with, 30 + b, middle.subtract(back.scalarMultiply(8 * b / (30 + b))), body, 8)), how + "with it, it wants more");
                    assertTrue(helper, WingAssembly.noseBallast(g, f, 30, middle, body, 16) < b, how + "a longer nose wants as much");
                    assertTrue(helper, Double.isNaN(WingAssembly.noseBallast(g, f, 30, middle, body, 0)) && Double.isNaN(WingAssembly.noseBallast(g, f, 30, middle, body, 0.5)), how + "weight at the middle is said to do");
                }
            }
        }
        helper.succeed();
    }

    /** An elevator down is nose down, the left aileron down banks it right, a rudder to the left turns it left, whichever way the craft faces. */
    @GameTest(template = EMPTY)
    public static void theFiguresCountTheFlaps(GameTestHelper helper) {
        List<Placed> craft = new ArrayList<>(wing(2, -6, 6, UP));
        for (int z = -2; z <= 2; z++) {
            craft.add(new Placed(p(9, 0, z), UP));
        }
        for (int y = 1; y <= 3; y++) {
            craft.add(new Placed(p(8, y, 0), frame(Direction.SOUTH, 0, false)));
            craft.add(new Placed(p(9, y, 0), frame(Direction.SOUTH, 0, false)));
        }
        Box right = new Box(p(1, 0, -6), p(1, 0, -4)), left = new Box(p(1, 0, 4), p(1, 0, 6)), tail = new Box(p(9, 0, -2), p(9, 0, 2)), rudder = new Box(p(9, 1, 0), p(9, 3, 0));
        for (Rotation turn : Rotation.values()) {
            Direction wake = turn.rotate(Direction.EAST);
            List<Placed> set = craft;
            for (Box b : List.of(left, right, tail, rudder)) {
                set = with(helper, set, Direction.EAST, new Angles(b == tail ? -40 : 0, 200, 200), b);
            }
            List<Placed> turned = set.stream().map(q -> new Placed(q.pos().rotate(turn), q.state().rotate(helper.getLevel(), q.pos(), turn), q.data())).toList();
            WingPanels.Snapshot s = snapshot(turned, Map.of());
            WingAssembly.Geometry g = WingAssembly.build(s, wake, null, true);
            Vector3D middle = WingAssembly.vector(wake).scalarMultiply(-0.2).add(new Vector3D(0.5, 0.5, 0.5));
            WingAssembly.Flight f = WingAssembly.fly(g, 40, middle, BodyDrag.NONE, new WingAssembly.Air(0.2, 11, 0.09));
            String how = turn + ": ";
            assertTrue(helper, g.ok() && g.hinges().size() == 4 && f.handsOff() != null && f.handsOff().alpha() > 0.02, how + "with the tail's trailing edge up it flies nose up: " + f.handsOff());
            WingAssembly.Geometry flat = WingAssembly.build(snapshot(turned.stream().map(q -> new Placed(q.pos(), q.state(), q.data().withHinge(null))).toList(), Map.of()), wake, null, true);
            WingAssembly.Flight level = WingAssembly.fly(flat, 40, middle, BodyDrag.NONE, new WingAssembly.Air(0.2, 11, 0.09));
            assertTrue(helper, level.handsOff() == null || level.handsOff().alpha() < f.handsOff().alpha() - 0.02, how + "no other than with a level tail");
            Map<Box, Hinge> by = new HashMap<>();
            for (Box b : List.of(left, right, tail, rudder)) {
                by.put(b, g.hinges().stream().filter(h -> h.box().equals(Box.of(b.from().rotate(turn), b.to().rotate(turn)))).findFirst().orElseThrow());
            }
            WingAssembly.Effect ailerons = WingAssembly.effect(g, f, middle, by.get(left), by.get(right)), elevator = WingAssembly.effect(g, f, middle, by.get(tail), null),
                    yaw = WingAssembly.effect(g, f, middle, by.get(rudder), null);
            assertTrue(helper, elevator.nose() < -0.3 && Math.abs(elevator.roll()) < 1e-6, how + "the elevator down: " + elevator);
            assertTrue(helper, ailerons.roll() > 1 && Math.abs(ailerons.nose()) < Math.abs(elevator.nose()), how + "the left aileron down: " + ailerons);
            WingAssembly.Effect swapped = WingAssembly.effect(g, f, middle, by.get(right), by.get(left));
            assertTrue(helper, Math.abs(swapped.roll() + ailerons.roll()) < 0.02 * ailerons.roll() && Math.abs(swapped.nose() - ailerons.nose()) < 1e-6, how + "the right one down: " + swapped);
            assertTrue(helper, yaw.slip() > 0.1, how + "the rudder to the left: " + yaw);
            assertTrue(helper, Double.isNaN(WingAssembly.effect(g, f, null, by.get(tail), null).nose()), how + "where the nose goes, with no centre of mass");
            // a tail that a servo holds four degrees up is one whose neutral is there
            WingPanels.Snapshot n = snapshot(with(helper, set, Direction.EAST, new Angles(0, 200, 200), tail).stream()
                    .map(q -> new Placed(q.pos().rotate(turn), q.state().rotate(helper.getLevel(), q.pos(), turn), q.data())).toList(), Map.of());
            WingPanels.Snapshot held = new WingPanels.Snapshot(n.origin(), n.craft(), n.panels(), n.keptData(), n.truncated(), n.cells(), n.out(), Map.of(by.get(tail).first(), -3.0));
            WingAssembly.Geometry gh = WingAssembly.build(held, wake, null, true);
            WingAssembly.Flight fh = WingAssembly.fly(gh, 40, middle, BodyDrag.NONE, new WingAssembly.Air(0.2, 11, 0.09));
            WingAssembly.Effect eh = WingAssembly.effect(gh, fh, middle, gh.hinges().stream().filter(h -> h.box().equals(by.get(tail).box())).findFirst().orElseThrow(), null);
            assertTrue(helper, fh.handsOff() != null && Math.abs(fh.handsOff().alpha() - f.handsOff().alpha()) < 1e-9 && Math.abs(eh.nose() - elevator.nose()) < 1e-6, how + "held up: " + fh.handsOff() + ", " + eh);
            assertTrue(helper, n.isSameWing(held) && held.isSameWing(n) && !held.equals(n) && !held.isSameWing(s) && !held.isSameWing(null), how + "the same wing whatever is held");
            // on a craft only those that are out count
            WingPanels.Snapshot in = new WingPanels.Snapshot(s.origin(), UUID.randomUUID(), s.panels(), 0, false, s.cells());
            WingAssembly.Geometry inside = WingAssembly.build(in, wake, null, true);
            WingAssembly.Flight home = WingAssembly.fly(inside, 40, middle, BodyDrag.NONE, new WingAssembly.Air(0.2, 11, 0.09));
            WingAssembly.Effect same = WingAssembly.effect(inside, f, middle, by.get(tail), null);
            assertTrue(helper, Math.abs(same.nose() - elevator.nose()) < 1e-6, how + "what a flap does goes by which are out: " + same);
            assertTrue(helper, java.util.Objects.equals(home.handsOff(), level.handsOff()), how + "a flap that stays in counts as turned: " + home.handsOff() + ", " + level.handsOff());
        }
        // near the stall too an elevator's degree down is nose down, not past it
        boolean near = false;
        for (int up = 0; up <= 200; up += 10) {
            WingAssembly.Geometry g = WingAssembly.build(snapshot(with(helper, craft, Direction.EAST, new Angles(-up, 200, 200), tail), Map.of()), Direction.EAST, null, true);
            Vector3D middle = new Vector3D(0.7, 0.5, 0.5);
            WingAssembly.Flight f = WingAssembly.fly(g, 40, middle, BodyDrag.NONE, new WingAssembly.Air(0.2, 11, 0.09));
            WingAssembly.Effect e = WingAssembly.effect(g, f, middle, g.hinges().getFirst(), null);
            if (e != null && f.handsOff() != null) {
                assertTrue(helper, e.nose() < 0 && Double.isFinite(e.nose()), "resting " + up / 10 + " degrees up: " + e);
                near |= -e.nose() > Math.toDegrees(g.alphaHigh() - f.handsOff().alpha());
            }
        }
        assertTrue(helper, near, "none settles near the stall");
        // a degree more of a flap that rests far down does less
        double[] roll = new double[2];
        for (int k = 0; k < 2; k++) {
            List<Placed> set = with(helper, with(helper, craft, Direction.EAST, new Angles(250 * k, 300, 300), left), Direction.EAST, new Angles(250 * k, 300, 300), right);
            WingAssembly.Geometry g = WingAssembly.build(snapshot(set, Map.of()), Direction.EAST, null, true);
            Vector3D middle = new Vector3D(0.3, 0.5, 0.5);
            Hinge one = g.hinges().stream().filter(h -> h.box().equals(left)).findFirst().orElseThrow(), other = g.hinges().stream().filter(h -> h.box().equals(right)).findFirst().orElseThrow();
            WingAssembly.Effect e = WingAssembly.effect(g, WingAssembly.fly(g, 40, middle, BodyDrag.NONE, new WingAssembly.Air(0.2, 11, 0.09)), middle, one, other);
            roll[k] = e.roll() / e.speed();
        }
        assertTrue(helper, roll[1] > 0 && roll[1] < 0.9 * roll[0], "from level " + roll[0] + ", from 25 degrees " + roll[1]);
        helper.succeed();
    }
}
