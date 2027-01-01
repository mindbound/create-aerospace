package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.stress.BlockStressValues;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.kinetics.KineticNetwork;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.waterwheel.WaterWheelBlockEntity;
import com.simibubi.create.content.schematics.SchematicExport;
import com.simibubi.create.content.schematics.SchematicItem;
import com.simibubi.create.content.schematics.packet.SchematicPlacePacket;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import com.simibubi.create.foundation.utility.CreatePaths;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.content.blocks.torsion_spring.TorsionSpringBlock;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import dev.simulated_team.simulated.util.extra_kinetics.ExtraKinetics;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import io.github.mindbound.createaerospace.wing.WingHinges.Box;
import io.github.mindbound.createaerospace.wire.SpoolBlockEntity;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.WirePath;
import io.github.mindbound.createaerospace.wire.Wires;
import io.github.mindbound.createaerospace.wire.Wires.Spot;
import io.github.mindbound.createaerospace.wire.Wires.Wire;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.dropped;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.fittings;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.hook;

/** Spools and the wires between them that carry Create's rotation. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SpoolGameTests {

    private SpoolGameTests() {}

    private static final String FIELD = "panel_field";

    // ---- parts ---------------------------------------------------------------------------------------------------------

    private static SpoolBlockEntity spool(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlock(pos, AerospaceRegistry.SPOOL.get().defaultBlockState().setValue(AeroPanelBlock.FACING, facing), 3);
        return at(level, pos);
    }

    private static SpoolBlockEntity at(ServerLevel level, BlockPos pos) {
        return (SpoolBlockEntity) level.getBlockEntity(pos);
    }

    private static float speed(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof KineticBlockEntity k ? k.getSpeed() : Float.NaN;
    }

    // What it would turn at if it weren't overstressed.
    private static float turns(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof KineticBlockEntity k ? k.getTheoreticalSpeed() : Float.NaN;
    }

    /** A creative motor on the end of a spool's shaft that turns it at this speed about the positive axis. */
    private static BlockPos drive(ServerLevel level, SpoolBlockEntity spool, float speed) {
        Direction out = Direction.get(Direction.AxisDirection.NEGATIVE, spool.axes().facing().getAxis());
        BlockPos pos = spool.getBlockPos().relative(out);
        level.setBlock(pos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, out.getOpposite()), 3);
        set(level, pos, (int) speed);
        return pos;
    }

    private static void set(ServerLevel level, BlockPos motor, int speed) {
        ((KineticBlockEntity) level.getBlockEntity(motor)).getBehaviour(ScrollValueBehaviour.TYPE).setValue(speed);
    }

    private static void wire(SpoolBlockEntity from, BlockPos to, boolean plain, Spot... hooks) {
        List<Wire> wires = new ArrayList<>(from.wires());
        wires.add(new Wire(from.toHere(new Spot(to, Wires.SPOOL)), Stream.of(hooks).map(from::toHere).toList(), plain, false, false));
        from.setWires(wires);
    }

    private static void cross(SpoolBlockEntity from) {
        Wire w = from.wires().getFirst();
        from.setWires(List.of(new Wire(w.end(), w.hooks(), !w.away(), w.hidden(), false)));
    }

    // How fast a place on a spool's drum moves; Create's speeds count about the positive axis.
    private static Vec3 moves(SpoolBlockEntity spool, Vec3 from) {
        Direction positive = Direction.get(Direction.AxisDirection.POSITIVE, spool.axes().facing().getAxis());
        return Vec3.atLowerCornerOf(positive.getNormal()).scale(spool.getSpeed()).cross(from);
    }

    /** The strands run as the drums turn: at both ends the red one the way along the wire, or both against it; at the drum's rim, less where the wire isn't square to the shaft. */
    private static void assertRunsWithTheDrums(GameTestHelper helper, SpoolBlockEntity from, Wire w, String what) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity to = at(level, from.fromHere(w.end()).pos());
        WirePath path = WirePath.of(level, from, w);
        int last = path.places().size() - 1;
        Vec3 out = path.places().get(1).subtract(path.places().getFirst()).normalize(), in = path.places().get(last).subtract(path.places().get(last - 1)).normalize();
        double near = moves(from, path.red().getFirst()).dot(out), far = moves(to, path.red().get(last)).dot(in);
        double rim = Math.abs(from.getSpeed()) * WirePath.DRUM;
        double about = from.getSpeed() * from.axes().facing().getAxisDirection().getStep();
        assertTrue(helper, rim > 0 && !path.isCut(), what + ": it stands still or is cut");
        if (square(from, out) < 0.1 || square(to, in) < 0.1) {
            return; // along a shaft no side is the one it runs off
        }
        assertTrue(helper, Math.abs(near - Math.signum(about) * rim * square(from, out)) < 1e-3 * rim, what + ": the red strand leaves at " + near + " of " + rim);
        assertTrue(helper, near * far > 0 && Math.abs(Math.abs(far) - rim * square(to, in)) < 1e-3 * rim, what + ": it leaves at " + near + " and comes in at " + far);
    }

    private static double square(SpoolBlockEntity spool, Vec3 way) {
        return way.cross(Vec3.atLowerCornerOf(spool.axes().facing().getNormal())).length();
    }

    // ---- the rotation --------------------------------------------------------------------------------------------------

    /** For {@code thenWaitUntil}: over after this many ticks in which no spool of the level, another test's too, has let go of its engine. All that is newly wired there waits a tick for that. */
    private static Runnable quiet(GameTestHelper helper, int ticks) {
        int[] left = {ticks + 1}; // the first call comes in the tick of what was before it
        return () -> {
            if (left[0] > ticks || !hasLetGo(helper.getLevel())) {
                left[0]--;
            }
            if (left[0] > 0) {
                helper.fail("still waiting for " + left[0] + " quiet ticks");
            }
        };
    }

    private static boolean hasLetGo(ServerLevel level) {
        try {
            Class<?> type = Class.forName(SpoolBlockEntity.class.getPackageName() + ".SpoolNet");
            Object net = WingForcesGameTests.field(type, "NETS", f -> (Map<?, ?>) f.get(null)).get(level);
            return net != null && WingForcesGameTests.field(type, "looked", f -> f.getLong(net)) == level.getGameTime() && WingForcesGameTests.field(type, "stamp", f -> f.getInt(net)) == -1;
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Every way two shafts can stand to each other, plain and crossed. */
    @GameTest(template = FIELD)
    public static void aSpoolTurnsTheOther(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Runnable> checks = new ArrayList<>();
        for (Direction a : Direction.values()) {
            SpoolBlockEntity from = spool(level, helper.absolutePos(new BlockPos(3, 3, 2 + 4 * a.ordinal())), a);
            float speed = a.ordinal() % 2 == 0 ? 32 : -48;
            BlockPos motor = drive(level, from, speed);
            for (Direction b : Direction.values()) {
                for (boolean plain : new boolean[] {true, false}) {
                    SpoolBlockEntity to = spool(level, helper.absolutePos(new BlockPos(7 + 3 * b.ordinal(), plain ? 1 : 4, 2 + 4 * a.ordinal())), b);
                    boolean kept = b.ordinal() % 2 == 0; // which of the two keeps the wire is the same to the rotation
                    wire(kept ? to : from, (kept ? from : to).getBlockPos(), plain);
                    Wire w = (kept ? to : from).wires().getLast();
                    checks.add(() -> {
                        String what = a + " to " + b + (plain ? ", plain" : ", crossed");
                        assertTrue(helper, from.getSpeed() == speed && speed(level, motor) == speed, what + ": the driven one turns at " + from.getSpeed());
                        assertTrue(helper, Math.abs(to.getSpeed()) == Math.abs(speed) && to.network.equals(from.network), what + ": it turns at " + to.getSpeed());
                        int way = (plain ? 1 : -1) * (a.getAxis() == b.getAxis() ? 1 : a.getAxisDirection().getStep() * b.getAxisDirection().getStep()); // Create's speeds count about the positive axis
                        assertTrue(helper, to.getSpeed() == speed * way, what + ": it turns at " + to.getSpeed() + ", not as it is wired");
                        assertRunsWithTheDrums(helper, kept ? to : from, w, what);
                    });
                }
            }
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> checks.forEach(Runnable::run)).thenSucceed();
    }

    /** What the tests below run: a motor, spool a, over a hook to b with a shaft and a millstone on it, and on to c. */
    private static final class Line {
        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos a, b, c, shaft, mill, motor, stone;
        Spot hook;
        int engine = 32;

        /** @param back whether the wires are kept at their far ends */
        Line(GameTestHelper helper, int z, boolean back) {
            this.helper = helper;
            level = helper.getLevel();
            a = helper.absolutePos(new BlockPos(3, 2, z));
            stone = a.offset(4, 0, 0);
            b = a.offset(9, 0, 0);
            c = b.offset(5, 0, 1);
            shaft = b.above();
            mill = shaft.above();
            SpoolBlockEntity from = spool(level, a, Direction.UP), to = spool(level, b, Direction.UP), on = spool(level, c, Direction.UP);
            level.setBlock(shaft, AllBlocks.SHAFT.getDefaultState(), 3);
            level.setBlock(mill, AllBlocks.MILLSTONE.getDefaultState(), 3);
            level.setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
            hook = hook(level, stone.above(), 5);
            motor = drive(level, from, 32);
            wire(back ? to : from, back ? a : b, true, hook);
            wire(back ? on : to, back ? b : c, true);
        }

        void turns(String when, float far) {
            assertTrue(helper, speed(level, a) == engine && speed(level, motor) == engine, when + ": the driven spool turns at " + speed(level, a));
            for (BlockPos p : List.of(b, shaft, mill, c)) {
                assertTrue(helper, speed(level, p) == far, when + ": " + (p == b ? "the far spool" : p == c ? "the one after it" : p == mill ? "its millstone" : "its shaft") + " turns at " + speed(level, p) + ", not " + far);
            }
        }
    }

    /** With a part of the way gone the far side stands still, with it back it turns again; crossed while it runs it turns round, and nothing breaks. */
    @GameTest(template = FIELD)
    public static void aCutWireTurnsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Line> lines = List.of(new Line(helper, 4, false), new Line(helper, 14, true));
        var run = helper.startSequence();
        class Step {
            void of(String when, Consumer<Line> what, float far) {
                run.thenExecute(() -> lines.forEach(what)).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> lines.forEach(l -> l.turns(when, far)));
            }

            SpoolBlockEntity keeper(Line l) {
                return at(level, l == lines.getFirst() ? l.a : l.b);
            }
        }
        Step step = new Step();
        step.of("wired", l -> {}, 32);
        step.of("without its hook", l -> fittings(level, l.hook.pos()).take(5), 0);
        step.of("with it again", l -> fittings(level, l.hook.pos()).addHook(5), 32);
        step.of("crossed", l -> cross(step.keeper(l)), -32);
        step.of("without the hook's wall", l -> level.destroyBlock(l.stone, false), 0);
        step.of("with a new one", l -> {
            level.setBlock(l.stone, Blocks.STONE.defaultBlockState(), 3);
            hook(level, l.stone.above(), 5);
        }, -32);
        step.of("plain again", l -> cross(step.keeper(l)), 32);
        Wire[] was = new Wire[2];
        step.of("the wire taken off", l -> {
            SpoolBlockEntity k = step.keeper(l);
            was[lines.indexOf(l)] = k.wires().getFirst();
            k.replaceWire(k.wires().getFirst(), null);
        }, 0);
        step.of("laid again", l -> {
            List<Wire> all = new ArrayList<>(step.keeper(l).wires());
            all.addFirst(was[lines.indexOf(l)]);
            step.keeper(l).setWires(all);
        }, 32);
        for (int speed : new int[] {-32, 0, 16, 32}) {
            step.of("the motor set to " + speed, l -> set(level, l.motor, l.engine = speed), speed);
        }
        run.thenExecute(() -> lines.forEach(l -> level.destroyBlock(l.b, true))).thenWaitUntil(quiet(helper, 3)).thenExecute(() -> lines.forEach(l -> {
            boolean back = l == lines.getLast();
            assertTrue(helper, speed(level, l.a) == 32 && speed(level, l.c) == 0 && speed(level, l.shaft) == 0, "without the middle spool the rest turns at " + speed(level, l.c) + ", " + speed(level, l.shaft));
            assertTrue(helper, dropped(level, l.b, AerospaceRegistry.SPOOL_ITEM.get()) == 1 && dropped(level, l.b, AerospaceRegistry.CONTROL_WIRE.get()) == 1, "it drops itself and the wire it keeps, " + back);
            SpoolBlockEntity left = at(level, back ? l.c : l.a);
            assertTrue(helper, Wires.isCut(level, left, left.wires().getFirst()), "its neighbor's wire isn't cut");
            spool(level, l.b, Direction.UP);
        })).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> { // a new spool counts from its third tick on, one later if another test's spool lets go just then
            // the wire kept by the neighbor works again, the one that dropped is gone
            assertTrue(helper, speed(level, lines.getFirst().b) == 32 && speed(level, lines.getFirst().c) == 0, "a new spool where a's wire leads: " + speed(level, lines.getFirst().b));
            assertTrue(helper, speed(level, lines.getLast().b) == 0 && speed(level, lines.getLast().c) == 0, "a new spool without a wire to a: " + speed(level, lines.getLast().b));
            level.destroyBlock(lines.getFirst().a, false);
            spool(level, lines.getFirst().a, Direction.UP);
        }).thenExecuteFor(4, () -> assertTrue(helper, speed(level, lines.getFirst().b) == 0, "the driving one replaced at once by one without wires turns the far one at " + speed(level, lines.getFirst().b)))
                .thenExecute(() -> assertTrue(helper, speed(level, lines.getFirst().a) == 32, "the new one isn't driven")).thenSucceed();
    }

    /** As with shafts: two that drive each other the wrong way cost a block, once; the same way the faster one drives. */
    @GameTest(template = FIELD)
    public static void againstEachOtherOneBreaks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity[] a = new SpoolBlockEntity[2], b = new SpoolBlockEntity[2];
        for (int k = 0; k < 2; k++) {
            a[k] = spool(level, helper.absolutePos(new BlockPos(4, 3, 5 + 12 * k)), Direction.UP);
            b[k] = spool(level, helper.absolutePos(new BlockPos(14, 3, 5 + 12 * k)), Direction.UP);
            drive(level, a[k], 32);
            drive(level, b[k], k == 0 ? -32 : 64);
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 3)).thenExecute(() -> {
            wire(a[0], b[0].getBlockPos(), true);
            wire(a[1], b[1].getBlockPos(), true);
        }).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            long left = Stream.of(a[0], b[0]).filter(s -> !s.isRemoved()).count();
            int spools = dropped(level, a[0].getBlockPos(), AerospaceRegistry.SPOOL_ITEM.get()) + dropped(level, b[0].getBlockPos(), AerospaceRegistry.SPOOL_ITEM.get());
            assertTrue(helper, left == 1 && spools == 1, left + " spools left, " + spools + " dropped");
            SpoolBlockEntity stays = a[0].isRemoved() ? b[0] : a[0];
            assertTrue(helper, Math.abs(stays.getSpeed()) == 32, "the one left turns at " + stays.getSpeed());
            assertTrue(helper, a[1].getSpeed() == 64 && b[1].getSpeed() == 64, "the faster one drives: " + a[1].getSpeed() + ", " + b[1].getSpeed());
        }).thenSucceed();
    }

    /** As a chunk that goes: what turns with it isn't told. */
    private static Runnable unload(ServerLevel level, BlockPos pos) {
        KineticBlockEntity be = (KineticBlockEntity) level.getBlockEntity(pos);
        BlockState state = be.getBlockState();
        CompoundTag tag = be.saveWithFullMetadata(level.registryAccess());
        be.onChunkUnloaded();
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
        return () -> {
            level.setBlock(pos, state, 2 | Block.UPDATE_KNOWN_SHAPE);
            level.getBlockEntity(pos).loadWithComponents(tag, level.registryAccess());
        };
    }

    /** An engine at each end, both the same way round, and their wire crossed while they run: a spool breaks at once, and no engine is turned backward to break later. */
    @GameTest(template = FIELD)
    public static void crossedBetweenTwoEnginesOneBreaks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<List<SpoolBlockEntity>> pairs = new ArrayList<>();
        List<BlockPos> motors = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            BlockPos one = helper.absolutePos(new BlockPos(4, 3, 3 + 6 * k)), other = one.offset(12, 0, 0);
            if (k >= 2) { // a third one that ticks first
                spool(level, one.offset(6, 0, 2), Direction.UP);
            }
            SpoolBlockEntity first = spool(level, k % 2 == 0 ? one : other, Direction.UP);
            motors.add(drive(level, first, 32));
            SpoolBlockEntity second = spool(level, k % 2 == 0 ? other : one, Direction.UP);
            motors.add(drive(level, second, 32));
            wire(first, second.getBlockPos(), true);
            pairs.add(List.of(first, second));
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> pairs.forEach(p -> {
            assertTrue(helper, p.stream().allMatch(s -> !s.isRemoved() && s.getSpeed() == 32), "the same way round they turn at " + p.stream().map(KineticBlockEntity::getSpeed).toList());
            cross(p.getFirst());
        })).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            pairs.forEach(p -> assertTrue(helper, p.stream().filter(s -> !s.isRemoved()).count() == 1, "crossed, spools left: " + p.stream().filter(s -> !s.isRemoved()).count()));
            motors.forEach(m -> assertTrue(helper, speed(level, m) == 32, "a motor turns at " + speed(level, m)));
        }).thenSucceed();
    }

    /** What a chunk was saved with is only believed if the wire still says so. */
    @GameTest(template = FIELD)
    public static void loadedItTurnsOnlyIfStillWired(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line cut = new Line(helper, 4, false), whole = new Line(helper, 14, true), near = new Line(helper, 20, true), off = new Line(helper, 9, true);
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            cut.turns("wired", 32);
            whole.turns("wired", 32);
            near.turns("wired", 32);
            for (Line l : List.of(cut, whole, near, off)) {
                assertStress(helper, l, 5, 32);
                KineticNetwork net = ((KineticBlockEntity) level.getBlockEntity(l.motor)).getOrCreateNetwork();
                List<Runnable> load = (l == near ? Stream.of(l.a, l.motor) : Stream.of(l.a, l.motor, l.b, l.shaft, l.mill, l.c)).map(p -> unload(level, p)).toList();
                if (l == cut) {
                    fittings(level, l.hook.pos()).take(5);
                }
                if (l == off) { // its spool here isn't on the engine's shaft any more: Create stops the far one in its first tick, before what that turns has ticked
                    load = Stream.concat(Stream.of(load.get(1), () -> spool(level, l.a, Direction.EAST)), load.stream().skip(2)).toList();
                }
                if (l != near) { // as in a world just opened: its totals come from what the blocks were saved with
                    net.initialized = false;
                    net.members.clear();
                    net.sources.clear();
                }
                load.forEach(Runnable::run);
            }
        }).thenExecuteFor(5, () -> near.turns("while its engine's end is loaded", 32)).thenExecute(() -> {
            assertTrue(helper, at(level, whole.b).wires().size() == 1, "its wire isn't saved");
            whole.turns("loaded", 32);
            assertStress(helper, whole, 5, 32);
            for (Line l : List.of(cut, off)) { // its count of members that aren't loaded keeps some; Create uses that for nothing
                KineticNetwork left = ((KineticBlockEntity) level.getBlockEntity(l.motor)).getOrCreateNetwork();
                assertTrue(helper, speed(level, l.motor) == 32 && left.members.size() == (l == cut ? 2 : 1) && left.calculateStress() == 0, "the engine it was on keeps " + left.members.size() + " in its network, stress " + left.calculateStress());
            }
            assertTrue(helper, Stream.of(off.a, off.b, off.shaft, off.mill, off.c).allMatch(p -> turns(level, p) == 0), "loaded with its engine's spool off the shaft it turns at " + turns(level, off.b));
            assertTrue(helper, speed(level, cut.b) == 0 && speed(level, cut.c) == 0, "loaded with its hook gone it turns at " + speed(level, cut.b) + ", " + speed(level, cut.c));
            // one network: too much at the far end stops both
            KineticBlockEntity mill = (KineticBlockEntity) level.getBlockEntity(whole.mill);
            for (float load : new float[] {20000, 4}) {
                mill.getOrCreateNetwork().updateStressFor(mill, load);
                assertTrue(helper, Stream.of(whole.a, whole.b, whole.c).allMatch(p -> speed(level, p) == (load > 4 ? 0 : 32) && at(level, p).getTheoreticalSpeed() == 32), "with a load of " + load + " they turn at " + speed(level, whole.a) + ", " + speed(level, whole.b));
            }
        }).thenSucceed();
    }

    /** The engine reversed, geared down or stopped while the far spool's chunk was away: loaded with its old speed it takes on the new one, and nothing breaks. */
    @GameTest(template = FIELD)
    public static void loadedItTakesOnWhatHasChanged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Line> lines = List.of(new Line(helper, 3, false), new Line(helper, 7, true), new Line(helper, 11, false), new Line(helper, 15, true), new Line(helper, 19, false), new Line(helper, 22, true), new Line(helper, 1, false));
        int[] speeds = {-32, -32, 16, 16, 64, 0, 0};
        helper.onEachTick(Wires::changed); // so the wires are looked at between the first and the second tick of what is loaded too
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> lines.forEach(l -> {
            l.turns("wired", 32);
            boolean last = lines.indexOf(l) % 2 != 0; // the spool may tick before what it turns or after it
            List<Runnable> load = (last ? Stream.of(l.shaft, l.mill, l.c, l.b) : Stream.of(l.b, l.shaft, l.mill, l.c)).map(p -> unload(level, p)).toList();
            KineticNetwork net = at(level, l.a).getOrCreateNetwork();
            set(level, l.motor, speeds[lines.indexOf(l)]);
            if (speeds[lines.indexOf(l)] == 0) { // as in a world just opened
                net.initialized = false;
                net.members.clear();
                net.sources.clear();
            }
            load.forEach(Runnable::run);
        })).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> lines.forEach(l -> {
            int now = speeds[lines.indexOf(l)];
            for (BlockPos p : List.of(l.a, l.b, l.shaft, l.mill, l.c)) {
                assertTrue(helper, turns(level, p) == now, lines.indexOf(l) + ": at " + now + " " + (p == l.a ? "the driven spool" : p == l.b ? "the one loaded" : p == l.c ? "the one after it" : "its shaft") + " turns at " + turns(level, p));
            }
            if (now != 0) {
                assertStress(helper, l, 5, Math.abs(now));
            }
            set(level, l.motor, 32);
        })).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> lines.forEach(l -> {
            l.turns(lines.indexOf(l) + ": started again", 32);
            assertStress(helper, l, 5, 32);
        })).thenSucceed();
    }

    /** Create looks now and then whether what turns a block still turns, and stops it without a word to what turns with it: a spool passes that on, or its shaft would turn it again. */
    @GameTest(template = FIELD)
    public static void stoppedByCreateItsShaftStopsToo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Line l = new Line(helper, 5, false);
        BlockPos beside = l.b.east(); // on another engine
        level.setBlock(beside, AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.X), 3);
        level.setBlock(beside.east(), AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.WEST), 3);
        set(level, beside.east(), -48);
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            l.turns("wired", 32);
            SpoolBlockEntity a = at(level, l.a), b = at(level, l.b);
            b.tick(); // the wires are looked at once a tick: not again below
            a.setSpeed(0); // as one that was out of range while its engine was stopped
            for (int k = 0; k < 61; k++) {
                b.tick();
            }
            for (BlockPos p : List.of(l.b, l.shaft, l.mill, l.c)) {
                assertTrue(helper, turns(level, p) == 0, "with its engine's spool at rest " + (p == l.b ? "the far one" : p == l.c ? "the one after it" : "its shaft") + " turns at " + turns(level, p));
            }
            assertTrue(helper, speed(level, beside) == 48, "what it never turned turns at " + speed(level, beside));
            a.updateSpeed = true;
        }).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> {
            l.turns("turned again", 32);
            assertStress(helper, l, 5, 32);
        }).thenSucceed();
    }

    /** An engine here, and beyond its wire a ring of two cogs with a spool on each, wired crossed: the engine's spool, then the ring as the rotation goes round it. */
    private static List<BlockPos> ring(ServerLevel level, BlockPos here, BlockPos end) {
        BlockPos cog = end.above(), top = cog.above();
        List<BlockPos> all = List.of(here, end, cog, top, top.east(), cog.east());
        for (BlockPos q : all) {
            if (q.equals(cog) || q.equals(cog.east())) {
                level.setBlock(q, AllBlocks.COGWHEEL.getDefaultState(), 3);
            } else {
                spool(level, q, Direction.UP);
            }
        }
        drive(level, at(level, here), 32);
        wire(at(level, here), end, true);
        wire(at(level, top), top.east(), false);
        return all;
    }

    private static void assertRing(GameTestHelper helper, List<BlockPos> all, int speed, String what) {
        ServerLevel level = helper.getLevel();
        assertTrue(helper, all.stream().allMatch(q -> turns(level, q) == (all.indexOf(q) < 4 ? speed : -speed)), what + " at " + speed + " a ring turns at " + all.stream().map(q -> turns(level, q)).toList());
        for (int k = 2; k < all.size() && speed != 0; k++) {
            assertTrue(helper, all.get(k - 1).equals(((KineticBlockEntity) level.getBlockEntity(all.get(k))).source), what + " the rotation doesn't go round the ring");
        }
    }

    /** A ring with nothing but one wire to its engine, which was changed while the ring was away: it lets go whole, over its own wire too, which has only just come back with it. */
    @GameTest(template = FIELD)
    public static void aRingLoadedWholeLetsGoWhole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int[] speeds = {0, 16, 64, -32};
        List<List<BlockPos>> rings = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            rings.add(ring(level, helper.absolutePos(new BlockPos(3, 2, 3 + 5 * k)), helper.absolutePos(new BlockPos(12, 2, 3 + 5 * k))));
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> rings.forEach(all -> {
            assertRing(helper, all, 32, "wired");
            List<Runnable> load = all.stream().skip(1).map(q -> unload(level, q)).toList();
            set(level, all.getFirst().below(), speeds[rings.indexOf(all)]);
            load.forEach(Runnable::run);
        })).thenWaitUntil(quiet(helper, 8)).thenExecute(() -> rings.forEach(all -> assertRing(helper, all, speeds[rings.indexOf(all)], "loaded"))).thenSucceed();
    }

    /** Simulated's blocks with a second part that turns inside them, right on the far spool: loaded with its engine stopped neither part turns the other on, nor the spool. */
    @GameTest(template = FIELD)
    public static void whatHasTwoPartsStopsToo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<List<BlockPos>> rigs = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(4, 2, 3 + 5 * k)), Direction.UP), b = spool(level, a.getBlockPos().east(9), Direction.UP);
            BlockPos on = b.getBlockPos().above();
            level.setBlock(on, k < 2 ? SimBlocks.ANALOG_TRANSMISSION.getDefaultState() : SimBlocks.TORSION_SPRING.getDefaultState().setValue(TorsionSpringBlock.FACING, Direction.DOWN), 3); // the spring by the end that it turns
            BlockPos motor = drive(level, a, 32);
            wire(a, b.getBlockPos(), true);
            rigs.add(k % 2 == 0 ? List.of(b.getBlockPos(), on, a.getBlockPos(), motor) : List.of(on, b.getBlockPos(), a.getBlockPos(), motor));
        }
        Function<BlockPos, List<Float>> turn = q -> {
            KineticBlockEntity part = level.getBlockEntity(q) instanceof ExtraKinetics two ? two.getExtraKinetics() : null;
            return part == null ? List.of(turns(level, q)) : List.of(turns(level, q), part.getTheoreticalSpeed());
        };
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> rigs.forEach(all -> {
            assertTrue(helper, all.stream().allMatch(q -> turn.apply(q).contains(32F)), rigs.indexOf(all) + ": wired they turn at " + all.stream().map(turn).toList());
            List<Runnable> load = all.stream().limit(2).map(q -> unload(level, q)).toList();
            set(level, all.get(3), 0);
            load.forEach(Runnable::run);
        })).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> rigs.forEach(all -> assertTrue(helper, all.stream().allMatch(q -> turn.apply(q).stream().allMatch(v -> v == 0)),
                rigs.indexOf(all) + ": with the engine stopped they turn at " + all.stream().map(turn).toList()))).thenSucceed();
    }

    /** A weaker engine beside a spool in a ring: cut off from the strong one, the ring turns as slowly as the weak one turns it, and not on by itself. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aRingCutOffTurnsWithItsOwnEngine(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity engine = spool(level, helper.absolutePos(new BlockPos(3, 2, 6)), Direction.UP), a = spool(level, helper.absolutePos(new BlockPos(10, 2, 6)), Direction.UP), a2 = spool(level, a.getBlockPos().above(2), Direction.UP);
        SpoolBlockEntity b = spool(level, helper.absolutePos(new BlockPos(17, 2, 6)), Direction.UP), b2 = spool(level, b.getBlockPos().above(2), Direction.UP);
        level.setBlock(b.getBlockPos().above(), AllBlocks.SHAFT.getDefaultState(), 3);
        BlockPos wheel = a.getBlockPos().above();
        drive(level, engine, 32);
        wire(engine, a.getBlockPos(), true);
        wire(a, b.getBlockPos(), true);
        wire(a2, b2.getBlockPos(), true);
        List<BlockPos> ring = List.of(a.getBlockPos(), wheel, a2.getBlockPos(), b.getBlockPos(), b.getBlockPos().above(), b2.getBlockPos());
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> level.setBlock(wheel, AllBlocks.WATER_WHEEL.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP), 3)).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> {
            ((WaterWheelBlockEntity) level.getBlockEntity(wheel)).setFlowScoreAndUpdate(1); // as with water running over it
            assertTrue(helper, ring.stream().allMatch(q -> speed(level, q) == 32), "wired they turn at " + ring.stream().map(q -> speed(level, q)).toList());
        }).thenWaitUntil(quiet(helper, 3)).thenExecute(() -> engine.setWires(List.of())).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            assertTrue(helper, engine.getSpeed() == 32 && ring.stream().allMatch(q -> speed(level, q) == 8), "cut off they turn at " + ring.stream().map(q -> speed(level, q)).toList());
            ((WaterWheelBlockEntity) level.getBlockEntity(wheel)).setFlowScoreAndUpdate(0);
        }).thenWaitUntil(quiet(helper, 3)).thenExecute(() -> assertTrue(helper, ring.stream().allMatch(q -> turns(level, q) == 0), "with the wheel at rest too they turn at " + ring.stream().map(q -> turns(level, q)).toList())).thenSucceed();
    }

    /** A ring through an engine with a shaft at both ends, one wire of it cut: the engine turns what still hangs on either end. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aCutRingGoesOnFromBothEndsOfItsEngine(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Runnable> cuts = new ArrayList<>(), checks = new ArrayList<>();
        for (int k = 0; k < 2; k++) {
            BlockPos wheel = helper.absolutePos(new BlockPos(5, 3, 6 + 10 * k)), far = wheel.east(9);
            SpoolBlockEntity below = spool(level, wheel.below(), Direction.UP), above = spool(level, wheel.above(), Direction.UP), b = spool(level, far.below(), Direction.UP), b2 = spool(level, far.above(), Direction.UP);
            level.setBlock(far, AllBlocks.SHAFT.getDefaultState(), 3);
            level.setBlock(wheel, AllBlocks.WATER_WHEEL.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP), 3);
            wire(below, b.getBlockPos(), true);
            wire(above, b2.getBlockPos(), true);
            List<BlockPos> ring = List.of(below.getBlockPos(), wheel, above.getBlockPos(), b.getBlockPos(), far, b2.getBlockPos());
            SpoolBlockEntity cut = k == 0 ? below : above;
            cuts.add(() -> {
                assertTrue(helper, ring.stream().allMatch(q -> speed(level, q) == 8), "wired they turn at " + ring.stream().map(q -> speed(level, q)).toList());
                cut.setWires(List.of());
            });
            checks.add(() -> assertTrue(helper, ring.stream().allMatch(q -> speed(level, q) == 8), (cut == below ? "the lower" : "the upper") + " wire cut they turn at " + ring.stream().map(q -> speed(level, q)).toList()));
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            for (int k = 0; k < 2; k++) {
                ((WaterWheelBlockEntity) level.getBlockEntity(helper.absolutePos(new BlockPos(5, 3, 6 + 10 * k)))).setFlowScoreAndUpdate(1); // as with water running over it
            }
        }).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> cuts.forEach(Runnable::run)).thenWaitUntil(quiet(helper, 8)).thenExecute(() -> checks.forEach(Runnable::run)).thenSucceed();
    }

    /** Another engine took over at the same speed while the far spool was away: it is joined to that one, and stops with it. */
    @GameTest(template = FIELD)
    public static void loadedItFindsAnotherEngine(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(5, 3, 5)), Direction.UP), b = spool(level, helper.absolutePos(new BlockPos(14, 3, 5)), Direction.UP);
        BlockPos on = b.getBlockPos().above(), under = a.getBlockPos().below(), motor = a.getBlockPos().above(); // Create asks what is below first
        level.setBlock(on, AllBlocks.SHAFT.getDefaultState(), 3);
        level.setBlock(under, AllBlocks.SHAFT.getDefaultState(), 3);
        level.setBlock(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.DOWN), 3);
        set(level, motor, -32);
        wire(a, b.getBlockPos(), true);
        List<BlockPos> all = List.of(a.getBlockPos(), b.getBlockPos(), on, under);
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            assertTrue(helper, all.stream().allMatch(p -> speed(level, p) == 32), "wired they turn at " + all.stream().map(p -> speed(level, p)).toList());
            for (BlockPos p : List.of(b.getBlockPos(), on)) {
                ((KineticBlockEntity) level.getBlockEntity(p)).network = 5L; // the old engine's
            }
            Stream.of(b.getBlockPos(), on, a.getBlockPos()).map(p -> unload(level, p)).toList().forEach(Runnable::run);
        }).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            assertTrue(helper, all.stream().allMatch(p -> speed(level, p) == 32), "loaded they turn at " + all.stream().map(p -> speed(level, p)).toList());
            assertTrue(helper, all.stream().map(p -> ((KineticBlockEntity) level.getBlockEntity(p)).network).allMatch(n -> n != null && n.equals(((KineticBlockEntity) level.getBlockEntity(motor)).network)), "they aren't in the engine's network");
            set(level, motor, 0);
        }).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> assertTrue(helper, all.stream().allMatch(p -> speed(level, p) == 0), "with the engine stopped they turn at " + all.stream().map(p -> speed(level, p)).toList())).thenSucceed();
    }

    /** Its engine isn't loaded after the game was started again, and it was wired to a machine meanwhile: what the engine can bear still counts, as over a shaft. By itself:
     * with another test's spool letting go the wires count a tick later, and that hides it. */
    @GameTest(template = FIELD, batch = "spools_without_their_engine")
    public static void loadedItKeepsWhatItsEngineCanBear(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(5, 2, 5)), Direction.UP), b = spool(level, helper.absolutePos(new BlockPos(14, 2, 5)), Direction.UP);
        SpoolBlockEntity first = spool(level, helper.absolutePos(new BlockPos(14, 2, 10)), Direction.UP);
        BlockPos mill = first.getBlockPos().above(), motor = drive(level, a, 32);
        level.setBlock(mill, AllBlocks.MILLSTONE.getDefaultState(), 3);
        wire(a, b.getBlockPos(), true);
        float[] can = new float[1];
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            KineticNetwork net = b.getOrCreateNetwork();
            can[0] = net.calculateCapacity();
            assertTrue(helper, b.getSpeed() == 32 && can[0] > 0 && speed(level, mill) == 0, "wired it turns at " + b.getSpeed() + ", its engine can bear " + can[0]);
            Runnable load = Stream.of(a.getBlockPos(), motor, b.getBlockPos()).map(p -> unload(level, p)).toList().getLast();
            net.initialized = false;
            net.members.clear();
            net.sources.clear();
            wire(first, b.getBlockPos(), true);
            load.run();
            at(level, b.getBlockPos()).source = a.getBlockPos().offset(100000, 0, 0); // in a chunk that isn't loaded
        }).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            KineticNetwork net = at(level, b.getBlockPos()).getOrCreateNetwork();
            float now = net == null ? 0 : net.calculateCapacity();
            assertTrue(helper, now == can[0], "loaded, its engine can bear " + now + ", not " + can[0]);
            assertTrue(helper, first.getSpeed() == 32 && speed(level, mill) == 32, "the machine wired to it turns at " + speed(level, mill));
        }).thenSucceed();
    }

    /** Touching but square to each other they have no shaft in common, though one points at the other: only the wire counts. */
    @GameTest(template = FIELD)
    public static void acrossEachOtherOnlyTheWireCounts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity under = spool(level, helper.absolutePos(new BlockPos(8, 2, 6)), Direction.UP), over = spool(level, under.getBlockPos().above(), Direction.EAST);
        drive(level, over, 32);
        wire(over, under.getBlockPos(), true);
        float[] was = new float[1];
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            was[0] = under.getSpeed();
            assertTrue(helper, Math.abs(was[0]) == 32, "wired it turns at " + was[0]);
            cross(over);
        }).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            assertTrue(helper, !under.isRemoved() && !over.isRemoved() && under.getSpeed() == -was[0] && over.getSpeed() == 32, "crossed they turn at " + under.getSpeed() + " and " + over.getSpeed());
            over.setWires(List.of());
        }).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> assertTrue(helper, under.getSpeed() == 0 && over.getSpeed() == 32, "without the wire it turns at " + under.getSpeed())).thenSucceed();
    }

    /** A new spool in the place of one just broken has nothing of its wires, not for a tick. */
    @GameTest(template = FIELD)
    public static void aNewOneInItsPlaceIsntWired(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(5, 3, 5)), Direction.UP), b = spool(level, helper.absolutePos(new BlockPos(14, 3, 5)), Direction.UP);
        drive(level, a, 32);
        wire(b, a.getBlockPos(), true);
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            assertTrue(helper, b.getSpeed() == 32, "wired it turns at " + b.getSpeed());
            level.setBlock(b.getBlockPos(), Blocks.AIR.defaultBlockState(), 3);
            SpoolBlockEntity anew = spool(level, b.getBlockPos(), Direction.UP);
            assertTrue(helper, !anew.addPropagationLocations((IRotate) anew.getBlockState().getBlock(), anew.getBlockState(), new ArrayList<>()).contains(a.getBlockPos()), "it is taken for joined to the other");
            drive(level, anew, -48);
        }).thenExecuteFor(5, () -> {
            a.attachKinetics(); // as if a shaft were put on it just then
            assertTrue(helper, !a.isRemoved() && level.getBlockState(b.getBlockPos()).is(AerospaceRegistry.SPOOL.get()), "one of them broke");
        }).thenExecute(() -> assertTrue(helper, a.getSpeed() == 32 && speed(level, b.getBlockPos()) == -48, "each with its own engine they turn at " + a.getSpeed() + ", " + speed(level, b.getBlockPos()))).thenSucceed();
    }

    /** The same with the far end joined to the engine twice, by two spools on one shaft: neither is joined anew before the other has let go, and they don't keep each other turning. */
    @GameTest(template = FIELD)
    public static void loadedJoinedTwiceItTakesOnWhatHasChanged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int[] speeds = {-32, 16, 64, 0};
        List<SpoolBlockEntity[]> all = new ArrayList<>();
        List<BlockPos> motors = new ArrayList<>();
        for (int k = 0; k < 8; k++) {
            BlockPos on = helper.absolutePos(new BlockPos(4, 2, 1 + 3 * k)), end = on.offset(10, 0, 0);
            SpoolBlockEntity[] s = {spool(level, on, Direction.UP), spool(level, on.above(), Direction.UP), spool(level, end, Direction.UP), spool(level, end.above(), Direction.UP)};
            motors.add(drive(level, s[0], 32));
            all.add(s);
            wire(s[0], end, true);
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> all.forEach(s -> wire(s[1], s[3].getBlockPos(), true))).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> {
            for (int k = 0; k < 8; k++) {
                SpoolBlockEntity[] s = all.get(k);
                assertTrue(helper, s[3].getSpeed() == 32 && s[2].getBlockPos().equals(s[3].source), "wired it turns at " + s[3].getSpeed() + " from " + s[3].source);
                List<Runnable> load = Stream.of(s[k < 4 ? 2 : 3], s[k < 4 ? 3 : 2]).map(q -> unload(level, q.getBlockPos())).toList();
                set(level, motors.get(k), speeds[k % 4]);
                load.forEach(Runnable::run);
            }
        }).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            for (int k = 0; k < 8; k++) {
                for (SpoolBlockEntity s : all.get(k)) {
                    assertTrue(helper, speed(level, s.getBlockPos()) == speeds[k % 4], k + ": one of them turns at " + speed(level, s.getBlockPos()) + ", not " + speeds[k % 4]);
                }
            }
        }).thenSucceed();
    }

    // The engine's network has what turns with it as members, each once: a motor, and so many others; and the load of a millstone at this speed.
    private static void assertStress(GameTestHelper helper, Line l, int others, int speed) {
        KineticNetwork net = ((KineticBlockEntity) l.level.getBlockEntity(l.motor)).getOrCreateNetwork();
        double stress = speed * BlockStressValues.getImpact(AllBlocks.MILLSTONE.get());
        assertTrue(helper, (speed == 0) == (stress == 0) && net.members.size() == others + 1 && net.calculateStress() == stress && net.getSize() == others + 1,
                "in the network: " + net.members.size() + " here, " + net.getSize() + " in all, stress " + net.calculateStress() + ", not " + stress);
    }

    /** A chunk that goes out of the loaded range stays in memory for a while, and stands still. What changed meanwhile counts once it is back, for all that turns there, and nothing breaks.
     * By itself: a look at the wires for another test's sake touches the far chunk, and that keeps it loaded for a tick more. */
    @GameTest(template = FIELD, batch = "spools_out_of_range", timeoutTicks = 600)
    public static void outOfRangeForAWhile(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos away = new ChunkPos(helper.absolutePos(BlockPos.ZERO).offset(640, 0, 0));
        level.setChunkForced(away.x, away.z, true);
        level.setChunkForced(away.x + 3, away.z, true); // keeps the first in memory without it
        List<SpoolBlockEntity> a = new ArrayList<>(), b = new ArrayList<>(), twice = new ArrayList<>();
        List<BlockPos> motors = new ArrayList<>();
        List<List<BlockPos>> rings = new ArrayList<>();
        int[] ringed = {0, 16, 64, -32};
        int[] then = {-32, 16, 64, 0, 0, -32, 48}; // what each is to turn at in the end: 3 has its wire taken off, 4 its engine's spool broken, the others' engines are changed, that of 6 stood still before
        Runnable there = () -> assertTrue(helper, level.getChunk(away.x, away.z).getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING) && level.areEntitiesLoaded(away.toLong()), "the far chunk doesn't tick"); // what LevelChunk asks
        helper.startSequence().thenWaitUntil(there).thenExecute(() -> {
            for (int k = 0; k < 2; k++) { // two far ones on one shaft, both wired, whichever of them turns the other; they tick first of all, and so have the wires looked at
                BlockPos here = helper.absolutePos(new BlockPos(3 + 3 * k, 2, 10)), end = away.getBlockAt(2 + 3 * k, here.getY(), 11);
                List<SpoolBlockEntity> four = Stream.of(end, end.above(), here, here.above()).map(q -> spool(level, q, Direction.UP)).toList();
                drive(level, four.get(2), 32);
                wire(four.get(3 - k), four.get(1 - k).getBlockPos(), true);
                twice.addAll(four);
            }
            for (int k = 0; k < ringed.length; k++) {
                BlockPos here = helper.absolutePos(new BlockPos(3 + 3 * k, 2, 16));
                rings.add(ring(level, here, away.getBlockAt(1 + 4 * k, here.getY(), 14)));
            }
            for (int k = 0; k < then.length; k++) {
                SpoolBlockEntity near = spool(level, helper.absolutePos(new BlockPos(3 + 3 * k, 3, 4)), Direction.UP), far = spool(level, away.getBlockAt(1 + 2 * k, near.getBlockPos().getY(), 5), Direction.UP);
                level.setBlock(far.getBlockPos().above(), AllBlocks.SHAFT.getDefaultState(), 3);
                motors.add(drive(level, near, k == 6 ? 0 : 32));
                wire(k % 2 == 0 ? near : far, (k % 2 == 0 ? far : near).getBlockPos(), true);
                a.add(near);
                b.add(far);
            }
        }).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            for (int k = 0; k < 2; k++) {
                wire(twice.get(4 * k + 2 + k), twice.get(4 * k + k).getBlockPos(), true);
            }
        }).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            b.forEach(s -> assertTrue(helper, s.getSpeed() == (b.indexOf(s) == 6 ? 0 : 32), "wired it turns at " + s.getSpeed()));
            level.setChunkForced(away.x, away.z, false);
            a.getFirst().tellWires(); // so that the wires are looked at in the tick after its last one
        }).thenWaitUntil(() -> assertTrue(helper, !level.isLoaded(b.getFirst().getBlockPos()), "it is still loaded")).thenWaitUntil(quiet(helper, 2)).thenExecute(() -> {
            assertTrue(helper, b.stream().noneMatch(SpoolBlockEntity::isRemoved), "it isn't in memory any more");
            for (int k = 0; k < then.length; k++) {
                if (then[k] != 0) {
                    set(level, motors.get(k), then[k]);
                }
            }
            for (int k = 0; k < 2; k++) {
                assertTrue(helper, twice.get(4 * k + k).getSpeed() == 32 && twice.get(4 * k + 1 - k).getBlockPos().equals(twice.get(4 * k + k).source), "two far ones, turned at " + twice.get(4 * k + k).getSpeed() + " from " + twice.get(4 * k + k).source);
                set(level, twice.get(4 * k + 2).getBlockPos().below(), -32);
            }
            rings.forEach(all -> {
                assertRing(helper, all, 32, "wired far off");
                set(level, all.getFirst().below(), ringed[rings.indexOf(all)]);
            });
        }).thenWaitUntil(quiet(helper, 2)).thenExecute(() -> {
            b.get(3).setWires(List.of());
            level.destroyBlock(a.get(4).getBlockPos(), false);
        }).thenWaitUntil(quiet(helper, 3)).thenExecute(() -> level.setChunkForced(away.x, away.z, true))
                .thenWaitUntil(there).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            for (int k = 0; k < then.length; k++) {
                BlockPos shaft = b.get(k).getBlockPos().above();
                assertTrue(helper, !b.get(k).isRemoved() && b.get(k).getSpeed() == then[k] && speed(level, shaft) == then[k], k + ": back it turns at " + b.get(k).getSpeed() + ", its shaft at " + speed(level, shaft) + ", not " + then[k]);
            }
            rings.forEach(all -> assertRing(helper, all, ringed[rings.indexOf(all)], "back"));
            twice.forEach(q -> assertTrue(helper, !q.isRemoved() && q.getSpeed() == -32, "joined twice, one of them turns at " + q.getSpeed()));
            level.setChunkForced(away.x, away.z, false);
            level.setChunkForced(away.x + 3, away.z, false);
        }).thenSucceed();
    }

    /** With one way to the engine gone, what still turns by another takes over. */
    @GameTest(template = FIELD)
    public static void theOtherWayRoundTakesOver(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(4, 3, 5)), Direction.UP), b = spool(level, helper.absolutePos(new BlockPos(14, 3, 5)), Direction.UP), c = spool(level, helper.absolutePos(new BlockPos(9, 3, 12)), Direction.UP);
        drive(level, a, 32);
        wire(a, b.getBlockPos(), true);
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            wire(c, a.getBlockPos(), true);
            wire(c, b.getBlockPos(), true);
        }).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            assertTrue(helper, b.getSpeed() == 32 && c.getSpeed() == 32 && a.getBlockPos().equals(b.source), "all wired: " + b.getSpeed() + ", " + c.getSpeed() + " from " + b.source);
            a.setWires(List.of());
        }).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> assertTrue(helper, b.getSpeed() == 32 && c.getBlockPos().equals(b.source), "by the other way: " + b.getSpeed() + " from " + b.source)).thenSucceed();
    }

    /** Two wires over one hook and a third between their far ends: with the hook gone none of them keeps another turning. */
    @GameTest(template = FIELD)
    public static void aRingStopsWithItsHook(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<SpoolBlockEntity[]> rings = new ArrayList<>();
        List<Spot> hooks = new ArrayList<>();
        for (int k = 0; k < 4; k++) { // whichever is looked at first
            BlockPos on = helper.absolutePos(new BlockPos(4, 3, 2 + 6 * k));
            level.setBlock(on.offset(5, -1, 1), Blocks.STONE.defaultBlockState(), 3);
            Spot hook = hook(level, on.offset(5, 0, 1), 5);
            SpoolBlockEntity[] s = {spool(level, on, Direction.UP), spool(level, on.offset(10, 0, 0), Direction.UP), spool(level, on.offset(10, 0, 2), Direction.UP)};
            drive(level, s[0], 32);
            wire(s[k % 2 == 0 ? 0 : 1], s[k % 2 == 0 ? 1 : 0].getBlockPos(), true, hook);
            wire(s[k < 2 ? 0 : 2], s[k < 2 ? 2 : 0].getBlockPos(), true, hook);
            wire(s[1], s[2].getBlockPos(), true);
            rings.add(s);
            hooks.add(hook);
        }
        for (int k = 0; k < 2; k++) { // two shafts with two spools each, side by side
            BlockPos on = helper.absolutePos(new BlockPos(4, 3 , 6 + 12 * k)), end = on.offset(10, 0, 0);
            Spot hook = hook(level, on.offset(5, 0, 1).below(3), 5);
            SpoolBlockEntity[] s = {spool(level, on, Direction.UP), spool(level, k == 0 ? end : end.above(), Direction.UP), spool(level, k == 0 ? end.above() : end, Direction.UP)};
            SpoolBlockEntity above = spool(level, on.above(), Direction.UP);
            drive(level, s[0], 32);
            wire(s[0], end, true, hook);
            wire(above, end.above(), true, hook);
            rings.add(s);
            hooks.add(hook);
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            rings.forEach(s -> assertTrue(helper, s[1].getSpeed() == 32 && s[2].getSpeed() == 32, "wired they turn at " + s[1].getSpeed() + ", " + s[2].getSpeed()));
            hooks.forEach(h -> fittings(level, h.pos()).take(5));
        }).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> rings.forEach(s -> assertTrue(helper, s[0].getSpeed() == 32 && s[1].getSpeed() == 0 && s[2].getSpeed() == 0, "without the hook they turn at " + s[1].getSpeed() + ", " + s[2].getSpeed()))).thenSucceed();
    }

    /** Beside each other on one shaft a wire between them changes nothing; one turned end for end in place still runs with its wire; and what only stands beside one is let alone.
     * By itself, or other tests' wires have these looked at too. */
    @GameTest(template = FIELD, batch = "spools_turned")
    public static void theirOwnShaftComesFirst(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(4, 2, 4)), Direction.UP), b = spool(level, a.getBlockPos().above(), Direction.UP), c = spool(level, helper.absolutePos(new BlockPos(14, 2, 4)), Direction.NORTH);
        drive(level, a, 32);
        wire(a, b.getBlockPos(), false);
        wire(a, c.getBlockPos(), true);
        BlockPos side = a.getBlockPos().east();
        level.setBlock(side, AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.X), 3);
        BlockPos other = helper.absolutePos(new BlockPos(8, 3, 14));
        level.setBlock(other, AllBlocks.SHAFT.getDefaultState(), 3);
        drive(level, spool(level, other.below(), Direction.UP), 48);
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> spool(level, other.east(), Direction.UP))
                .thenExecuteFor(4, () -> assertTrue(helper, speed(level, other) == 48 && speed(level, other.east()) == 0, "a shaft beside a new spool turns at " + speed(level, other))).thenExecute(() -> {
            assertTrue(helper, speed(level, side) == 0, "a shaft on the drum's side turns");
            assertTrue(helper, a.getSpeed() == 32 && b.getSpeed() == 32, "on one shaft, wired crossed: " + a.getSpeed() + ", " + b.getSpeed());
            assertRunsWithTheDrums(helper, a, a.wires().getLast(), "square to each other");
            float was = c.getSpeed();
            level.setBlock(c.getBlockPos(), c.getBlockState().setValue(AeroPanelBlock.FACING, Direction.SOUTH), 3);
            assertTrue(helper, was != 0 && at(level, c.getBlockPos()) == c, "it is another one");
        }).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> {
            assertRunsWithTheDrums(helper, a, a.wires().getLast(), "turned end for end");
            assertTrue(helper, dropped(level, c.getBlockPos(), AerospaceRegistry.SPOOL_ITEM.get()) == 0, "one broke");
        }).thenSucceed();
    }

    /** A wire that leads out of the loaded world turns nothing there and loads nothing; one in line with this spool isn't a shaft on it.
     * By itself, or other tests' wires have these looked at too. */
    @GameTest(template = FIELD, batch = "spools_out_of_the_world", timeoutTicks = 400)
    public static void nothingIsTurnedOutOfTheWorld(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(6, 3, 6)), Direction.EAST), b = spool(level, helper.absolutePos(new BlockPos(16, 3, 6)), Direction.EAST);
        BlockPos far = a.getBlockPos().offset(3000, 0, 0);
        drive(level, a, 32);
        wire(a, far, true);
        wire(a, b.getBlockPos(), false);
        SpoolBlockEntity over = spool(level, helper.absolutePos(new BlockPos(16, 3, 10)), Direction.UP), saved = spool(level, helper.absolutePos(new BlockPos(6, 3, 14)), Direction.UP);
        Spot hook = new Spot(a.getBlockPos().offset(0, 0, 1000), 5); // in a chunk that isn't loaded a hook counts as there, until it is and there is none
        ChunkPos there = new ChunkPos(hook.pos());
        wire(a, over.getBlockPos(), true, hook);
        List<ChunkPos> loaded = new ArrayList<>();
        Consumer<ChunkEvent.Load> heard = e -> {
            if (e.getLevel() == level) {
                loaded.add(e.getChunk().getPos());
            }
        };
        NeoForge.EVENT_BUS.addListener(heard);
        helper.startSequence().thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            assertTrue(helper, a.getSpeed() == 32 && b.getSpeed() == -32, "in line and crossed they turn at " + a.getSpeed() + " and " + b.getSpeed());
            assertTrue(helper, Math.abs(over.getSpeed()) == 32, "over a hook out of the loaded range it turns at " + over.getSpeed());
            saved.source = far; // as loaded with its engine far off
            saved.network = far.asLong();
            saved.setSpeed(32);
            saved.setWires(List.of()); // so that it is asked
            level.setBlock(b.getBlockPos(), AllBlocks.SHAFT.getDefaultState().setValue(BlockStateProperties.AXIS, Direction.Axis.X), 3);
            assertTrue(helper, !a.addPropagationLocations((IRotate) a.getBlockState().getBlock(), a.getBlockState(), new ArrayList<>()).contains(b.getBlockPos()), "what stands in a far spool's place now is taken for a shaft joined to it");
        }).thenWaitUntil(quiet(helper, 5)).thenExecute(() -> {
            assertTrue(helper, saved.getSpeed() == 32 && speed(level, b.getBlockPos()) == 0, "with its engine out of the loaded range it turns at " + saved.getSpeed());
            assertTrue(helper, !loaded.contains(new ChunkPos(far)) && !loaded.contains(there), "it loaded a far chunk");
            NeoForge.EVENT_BUS.unregister(heard);
            level.setChunkForced(there.x, there.z, true);
        }).thenWaitUntil(() -> assertTrue(helper, level.isLoaded(hook.pos()), "the hook's chunk isn't loaded")).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> {
            assertTrue(helper, a.getSpeed() == 32 && over.getSpeed() == 0, "its chunk loaded without the hook it turns at " + over.getSpeed());
            level.setChunkForced(there.x, there.z, false);
        }).thenSucceed();
    }

    // ---- by hand -------------------------------------------------------------------------------------------------------

    @GameTest(template = FIELD)
    public static void aWireIsLaidBetweenSpools(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = spool(level, helper.absolutePos(new BlockPos(3, 2, 5)), Direction.UP), b = spool(level, helper.absolutePos(new BlockPos(12, 2, 5)), Direction.EAST);
        BlockPos stone = helper.absolutePos(new BlockPos(7, 1, 5));
        level.setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(stone.south(2), Blocks.STONE.defaultBlockState(), 3);
        Spot hook = hook(level, stone.above(), 9), servo = WireGameTests.servo(level, stone.offset(0, 1, 2));
        AeroPanelBlockEntity flap = WireGameTests.wing(helper, new BlockPos(8, 2, 14), 4, new Box(new BlockPos(1, 0, 0), new BlockPos(1, 0, 2))).get(1);
        flap.setBearing();
        Spot bearing = new Spot(flap.getBlockPos(), Wires.BEARING);
        Clicker player = new Clicker(level, stone.above(3)).holds(AerospaceRegistry.CONTROL_WIRE.get(), 10);
        assertTrue(helper, player.click(a.spot()).endsWith("wire.started.spool"), "begun at a spool: " + player.told);
        assertTrue(helper, player.click(hook).endsWith("over_hook"), "over a hook: " + player.told);
        for (Spot other : List.of(servo, bearing)) {
            assertTrue(helper, player.click(other).endsWith("spool_to_spool"), "from a spool to " + other + ": " + player.told);
        }
        flap.clearWireParts();
        assertTrue(helper, player.click(new Spot(flap.getBlockPos(), Wires.NONE)).endsWith("spool_to_spool"), "from a spool to a flap without a bearing: " + player.told);
        flap.setBearing();
        assertTrue(helper, player.click(b.spot()).endsWith("wire.done.spool") && player.left() == 9, "to the other one: " + player.told + ", " + player.left());
        assertTrue(helper, a.wires().size() == 1 && b.wires().isEmpty() && Wires.spots(a, a.wires().getFirst()).equals(List.of(a.spot(), hook, b.spot())) && a.wires().getFirst().away(), "laid: " + a.wires());
        // the other way round it is the same wire
        for (boolean plain : new boolean[] {false, true}) {
            player.click(b.spot());
            String told = player.click(a.spot());
            assertTrue(helper, told.endsWith(plain ? "wire.uncrossed" : "wire.crossed") && player.left() == 9 && a.wires().size() == 1 && b.wires().isEmpty() && a.wires().getFirst().away() == plain, "laid again: " + told + " " + a.wires());
        }
        for (Spot first : List.of(servo, bearing)) {
            player.click(first);
            assertTrue(helper, player.click(a.spot()).endsWith("spool_to_spool"), "from " + first + " to a spool: " + player.told);
            player.click(hook.pos(), Direction.UP, Vec3.atCenterOf(hook.pos()), true); // forgets it
        }
        // cut, then mended another way: as it was, crossed or not
        cross(a);
        fittings(level, hook.pos()).take(9);
        player.click(a.spot());
        assertTrue(helper, player.click(b.spot()).endsWith("mended") && player.left() == 9 && a.wires().size() == 1 && a.wires().getFirst().hooks().isEmpty() && !a.wires().getFirst().away(), "mended: " + player.told + " " + a.wires());
        // eight to a spool
        for (int k = 0; k < 8; k++) {
            SpoolBlockEntity c = spool(level, helper.absolutePos(new BlockPos(1 + 2 * k, 4, 9)), Direction.UP);
            player.click(a.spot());
            assertTrue(helper, player.click(c.spot()).endsWith(k < 7 ? "wire.done.spool" : "wire.full.spool") && a.wires().size() == Math.min(8, k + 2), "wire " + (k + 2) + ": " + player.told);
        }
        // the tool's click on a wire
        player.setItemInHand(InteractionHand.MAIN_HAND, AerospaceRegistry.RIGGING_TOOL.toStack());
        player.setPos(Vec3.atCenterOf(a.getBlockPos()).add(1, 0, 0));
        Spot end = a.wires().getLast().end();
        // all that are joined to it are one network, also by wires that another one keeps
        b.setWires(List.of(new Wire(b.toHere(spool(level, helper.absolutePos(new BlockPos(1, 4, 11)), Direction.UP).spot()), List.of(), true, false, false)));
        for (boolean away : new boolean[] {true, false}) {
            String no = WireNetwork.handle(player, new WireNetwork.Edit(a.getBlockPos(), Optional.of(end), Wires.Change.NETWORK));
            assertTrue(helper, no == null && Stream.of(a, b).flatMap(k -> k.wires().stream()).allMatch(w -> w.stowed() == away), "a line of spools, put away " + away + ": " + no + " " + a.wires() + b.wires());
        }
        b.setWires(List.of());
        for (Wires.Change what : List.of(Wires.Change.HIDE, Wires.Change.TAKE)) {
            String no = WireNetwork.handle(player, new WireNetwork.Edit(a.getBlockPos(), Optional.of(end), what));
            assertTrue(helper, no == null && a.wires().stream().anyMatch(w -> w.end().equals(end) && w.hidden()) == (what == Wires.Change.HIDE), what + ": " + no);
        }
        assertTrue(helper, a.wires().size() == 7 && player.has(AerospaceRegistry.CONTROL_WIRE.get()) == 1, "taken off: " + a.wires().size());
        assertTrue(helper, WireNetwork.handle(player, new WireNetwork.Edit(a.getBlockPos(), Optional.empty(), Wires.Change.TAKE)) != null && !a.isRemoved(), "a spool has no bearing to take off");
        // what it takes to print it, and what comes off it
        List<ItemRequirement.StackRequirement> needs = a.getRequiredItems(a.getBlockState()).getRequiredItems();
        assertTrue(helper, needs.stream().anyMatch(n -> n.stack.is(AerospaceRegistry.CONTROL_WIRE.get()) && n.stack.getCount() == 7 && n.usage == ItemRequirement.ItemUseType.CONSUME), "to print it takes " + needs.stream().map(n -> n.stack).toList());
        level.destroyBlock(a.getBlockPos(), true);
        int off = level.getEntitiesOfClass(ItemEntity.class, new AABB(a.getBlockPos()).inflate(1)).stream().map(ItemEntity::getItem).filter(s -> s.is(AerospaceRegistry.CONTROL_WIRE.get())).mapToInt(ItemStack::getCount).sum();
        assertTrue(helper, off == 7, "broken it drops " + off + " wires");
        helper.succeed();
    }

    /** Placed in line with a shaft; the wrench turns it and its wires lead where they did; picked up it gives its wires back. */
    @GameTest(template = FIELD)
    public static void theWrenchTurnsAWiredSpool(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 3, 6));
        SpoolBlockEntity b = spool(level, helper.absolutePos(new BlockPos(14, 3, 8)), Direction.NORTH);
        level.setBlock(on.above(), AllBlocks.SHAFT.getDefaultState(), 3);
        level.setBlock(on.below(), Blocks.STONE.defaultBlockState(), 3);
        Clicker player = new Clicker(level, on.above(3)).holds(AerospaceRegistry.SPOOL_ITEM.get(), 2);
        player.click(on.below(), Direction.UP, Vec3.atBottomCenterOf(on), false);
        SpoolBlockEntity a = at(level, on);
        assertTrue(helper, a != null && player.left() == 1 && a.axes().facing().getAxis() == Direction.Axis.Y, "a spool below a shaft goes in line with it");
        for (boolean sneaking : new boolean[] {true, false}) { // beside a shaft all the same the way of the face, sneaking; and with none beside it the way one looks
            BlockPos stone = helper.absolutePos(new BlockPos(sneaking ? 18 : 21, 3, 16)), at = stone.north();
            level.setBlock(stone, Blocks.STONE.defaultBlockState(), 3);
            if (sneaking) {
                level.setBlock(at.above(), AllBlocks.SHAFT.getDefaultState(), 3);
            }
            player.holds(AerospaceRegistry.SPOOL_ITEM.get(), 1).moveTo(at.getX() + 3.5, at.getY() - 1, at.getZ() + 0.5, 90, 0);
            player.setYHeadRot(90);
            player.click(stone, Direction.NORTH, Vec3.atCenterOf(stone).relative(Direction.NORTH, 0.5), sneaking);
            assertTrue(helper, at(level, at) instanceof SpoolBlockEntity s && s.axes().facing().getAxis() == (sneaking ? Direction.Axis.Z : Direction.Axis.X), (sneaking ? "sneaking" : "alone") + " it goes " + level.getBlockState(at));
        }
        player.moveTo(on.getX() + 0.5, on.getY() + 3, on.getZ() + 0.5, 90, 0);
        wire(a, b.getBlockPos(), true);
        List<Spot> way = Wires.spots(a, a.wires().getFirst());
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        for (Direction[] turn : new Direction[][] {{Direction.NORTH, Direction.EAST}, {Direction.UP, Direction.SOUTH}, {Direction.EAST, Direction.UP}, {Direction.UP, Direction.UP}}) {
            player.click(on, turn[0], Vec3.atCenterOf(on).relative(turn[0], 0.3), false);
            assertTrue(helper, at(level, on) == a && a.axes().facing().getAxis() == turn[1].getAxis(), "turned about " + turn[0] + " it lies along " + a.axes().facing());
            assertTrue(helper, a.wires().size() == 1 && Wires.spots(a, a.wires().getFirst()).equals(way) && a.wires().getFirst().away(), "its wire runs over " + Wires.spots(a, a.wires().getFirst()));
        }
        helper.startSequence().thenWaitUntil(quiet(helper, 1)).thenExecute(() -> drive(level, b, 16)).thenWaitUntil(quiet(helper, 4)).thenExecute(() -> {
            assertTrue(helper, Math.abs(a.getSpeed()) == 16 && speed(level, on.above()) == a.getSpeed(), "turned upright again it drives the shaft: " + a.getSpeed() + ", " + speed(level, on.above()));
            player.click(on, Direction.NORTH, Vec3.atCenterOf(on).relative(Direction.NORTH, 0.3), true);
            assertTrue(helper, level.getBlockState(on).isAir() && player.has(AerospaceRegistry.SPOOL_ITEM.get()) == 1 && player.has(AerospaceRegistry.CONTROL_WIRE.get()) == 1, "picked up: " + player.getInventory().items);
        }).thenWaitUntil(quiet(helper, 3)).thenExecute(() -> assertTrue(helper, speed(level, on.above()) == 0, "the shaft still turns")).thenSucceed();
    }

    // ---- turned, printed, flown ------------------------------------------------------------------------------------------

    private static final BlockPos SIZE = new BlockPos(5, 3, 3);

    /** A motor below spool a; from it a plain wire over a hook to b, and a crossed one to c, which lies along x and has it. */
    private static void build(ServerLevel level, BlockPos on) {
        for (BlockPos q : List.of(new BlockPos(2, 0, 0), new BlockPos(4, 0, 0), new BlockPos(2, 0, 2), new BlockPos(2, 1, 2))) { // on a craft what stands on nothing falls off
            level.setBlock(on.offset(q), Blocks.STONE.defaultBlockState(), 2);
        }
        SpoolBlockEntity a = spool(level, on.offset(0, 1, 0), Direction.UP), b = spool(level, on.offset(4, 1, 0), Direction.UP), c = spool(level, on.offset(2, 2, 2), Direction.EAST);
        wire(a, b.getBlockPos(), true, hook(level, on.offset(2, 1, 0), 2));
        wire(c, a.getBlockPos(), false);
        drive(level, a, 32);
    }

    // Whether a copy has all its wires, whole, where the turn puts them, and runs as they say.
    private static void assertCopied(GameTestHelper helper, Function<BlockPos, BlockPos> to, String how) {
        ServerLevel level = helper.getLevel();
        SpoolBlockEntity a = at(level, to.apply(new BlockPos(0, 1, 0))), b = at(level, to.apply(new BlockPos(4, 1, 0))), c = at(level, to.apply(new BlockPos(2, 2, 2)));
        assertTrue(helper, a != null && b != null && c != null, how + ": a spool is gone: " + a + ", " + b + ", " + c);
        assertTrue(helper, a.wires().size() == 1 && c.wires().size() == 1, how + ": wires " + a.wires() + ", " + c.wires());
        Wire plain = a.wires().getFirst(), crossed = c.wires().getFirst();
        List<BlockPos> way = Wires.spots(a, plain).stream().map(Spot::pos).toList();
        assertTrue(helper, way.equals(List.of(a.getBlockPos(), to.apply(new BlockPos(2, 1, 0)), b.getBlockPos())) && c.fromHere(crossed.end()).equals(a.spot()), how + ": it runs over " + way);
        assertTrue(helper, Math.abs(a.getSpeed()) == 32 && b.getSpeed() == a.getSpeed(), how + ": plain they turn at " + a.getSpeed() + " and " + b.getSpeed());
        BlockPos east = to.apply(new BlockPos(1, 0, 0)).subtract(to.apply(BlockPos.ZERO)); // where the copy has c's east
        assertTrue(helper, c.getSpeed() == -a.getSpeed() * (east.getX() + east.getZ()), how + ": crossed they turn at " + a.getSpeed() + " and " + c.getSpeed());
        assertRunsWithTheDrums(helper, a, plain, how + ", plain");
        assertRunsWithTheDrums(helper, c, crossed, how + ", crossed");
    }

    /** By vanilla's structures and by Create's schematics, turned and mirrored every way. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void copiesRunLikeTheOriginal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 1, 4));
        build(level, on);
        Clicker player = new Clicker(level, on.above(5));
        player.setGameMode(GameType.CREATIVE);
        List<Runnable> checks = new ArrayList<>();
        helper.startSequence().thenWaitUntil(quiet(helper, 6)).thenExecute(() -> {
            assertCopied(helper, on::offset, "the original");
            StructureTemplate template = new StructureTemplate();
            template.fillFromWorld(level, on, SIZE, false, null);
            int n = 0;
            for (Rotation rotation : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    for (boolean schematic : new boolean[] {false, true}) {
                        BlockPos anchor = helper.absolutePos(new BlockPos(6 + 12 * (n % 2), 10 + 4 * (n / 4), 6 + 12 * (n / 2 % 2))); // four to a layer, over the field's own roof
                        n++;
                        if (schematic) {
                            new SchematicPlacePacket(export(level, "spools.nbt", on, SIZE, anchor, rotation, mirror)).handle(player);
                        } else {
                            template.placeInWorld(level, anchor, anchor, new StructurePlaceSettings().setRotation(rotation).setMirror(mirror), level.random, 2);
                        }
                        checks.add(() -> assertCopied(helper, p -> anchor.offset(StructureTemplate.transform(p, mirror, rotation, BlockPos.ZERO)), (schematic ? "schematic " : "structure ") + rotation + " " + mirror));
                        checks.add(() -> BlockPos.betweenClosed(anchor.offset(-5, 0, -5), anchor.offset(5, 2, 5)).forEach(q -> level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE)));
                    }
                }
            }
        }).thenWaitUntil(quiet(helper, 6)).thenExecute(() -> checks.forEach(Runnable::run)).thenSucceed();
    }

    static ItemStack export(ServerLevel level, String name, BlockPos on, Vec3i size, BlockPos anchor, Rotation rotation, Mirror mirror) {
        SchematicExport.SchematicExportResult saved = SchematicExport.saveSchematic(CreatePaths.UPLOADED_SCHEMATICS_DIR.resolve("create_aerospace_gametest"),
                name, true, level, on, on.offset(size).offset(-1, -1, -1));
        ItemStack schematic = SchematicItem.create(level, saved.fileName(), "create_aerospace_gametest");
        schematic.set(AllDataComponents.SCHEMATIC_DEPLOYED, true);
        schematic.set(AllDataComponents.SCHEMATIC_ANCHOR, anchor);
        schematic.set(AllDataComponents.SCHEMATIC_ROTATION, rotation);
        schematic.set(AllDataComponents.SCHEMATIC_MIRROR, mirror);
        return schematic;
    }

    /** On a bearing that puts them down a quarter turn on, upright: the wire leads where the turn puts it. */
    @GameTest(template = FIELD)
    public static void aBearingTakesItsSpoolsAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(12, 24, 4)), row = base.south(); // over the field's own roof
        level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.SOUTH), 3);
        for (int k = 0; k <= 8; k++) {
            level.setBlock(row.offset(k, 0, 0), Blocks.SLIME_BLOCK.defaultBlockState(), 3);
        }
        SpoolBlockEntity a = spool(level, row.offset(0, 1, 0), Direction.SOUTH), b = spool(level, row.offset(8, 1, 0), Direction.SOUTH);
        wire(a, b.getBlockPos(), true, hook(level, row.offset(4, 1, 0), 5));
        MechanicalBearingBlockEntity bearing = (MechanicalBearingBlockEntity) level.getBlockEntity(base);
        bearing.assemble();
        assertTrue(helper, bearing.getMovedContraption() != null && a.isRemoved() && b.isRemoved() && level.getBlockState(row.offset(4, 1, 0)).isAir(), "the bearing leaves some behind");
        bearing.getMovedContraption().setAngle(90);
        bearing.disassemble();
        List<SpoolBlockEntity> there = BlockPos.betweenClosedStream(row.offset(-9, -9, 0), row.offset(9, 9, 0)).map(q -> level.getBlockEntity(q)).filter(SpoolBlockEntity.class::isInstance).map(SpoolBlockEntity.class::cast).toList();
        assertTrue(helper, there.size() == 2 && there.getFirst().getBlockPos().getX() == there.getLast().getBlockPos().getX(), "put down upright, spools: " + there.size());
        SpoolBlockEntity from = there.stream().filter(SpoolBlockEntity::keeps).findFirst().orElseThrow(), to = there.stream().filter(s -> s != from).findFirst().orElseThrow();
        List<Spot> way = Wires.spots(from, from.wires().getFirst());
        assertTrue(helper, way.size() == 3 && way.getLast().equals(to.spot()) && !Wires.isCut(level, from, from.wires().getFirst()), "its wire runs over " + way);
        helper.startSequence().thenWaitUntil(quiet(helper, 3)).thenExecute(() -> drive(level, from, 32)).thenWaitUntil(quiet(helper, 3)).thenExecute(() -> {
            assertTrue(helper, from.getSpeed() == 32 && to.getSpeed() == 32, "put down they turn at " + from.getSpeed() + ", " + to.getSpeed());
            assertTrue(helper, level.getEntitiesOfClass(ItemEntity.class, new AABB(row).inflate(12)).isEmpty(), "something dropped");
        }).thenSucceed();
    }

    /** Assembled while it runs, and taken apart turned round: every wire whole, the speeds as before, nothing dropped. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void aCraftTakesItsSpoolsAlong(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerLevel level = sky.level;
            BlockPos on = HOME;
            build(level, on);
            List<BlockPos> all = new ArrayList<>();
            BlockPos.betweenClosed(on, on.offset(SIZE).offset(-1, -1, -1)).forEach(q -> {
                if (!level.getBlockState(q).isAir()) {
                    all.add(q.immutable());
                }
            });
            List<BlockPos> stone = box(0, 4, -1, -1, 0, 2);
            stone.forEach(q -> level.setBlock(q, Blocks.STONE.defaultBlockState(), 2));
            all.addAll(stone);
            run(level, all, on::offset);
            assertCopied(helper, on::offset, "on the ground");
            // one that doesn't tick for a while, as beyond the distance where blocks do: left out of what its engine does meanwhile, and asked anew when it goes on
            SpoolBlockEntity near = at(level, on.above()), far = at(level, on.offset(4, 1, 0));
            List<BlockPos> others = all.stream().filter(q -> !q.equals(far.getBlockPos())).toList();
            run(level, others, on::offset);
            set(level, on, -32);
            run(level, others, on::offset);
            sky.check(!near.isRemoved() && near.getSpeed() == -32 && far.getSpeed() == 32, "while the far one stands still they turn at %s, %s", near.getSpeed(), far.getSpeed());
            run(level, all, on::offset);
            assertCopied(helper, on::offset, "reversed while the far one stood still");
            set(level, on, 32);
            run(level, all, on::offset);
            ServerSubLevel c = SubLevelAssemblyHelper.assembleBlocks(level, all.getFirst(), all, BoundingBox3i.from(all));
            sky.ready(c);
            sky.check(c.getMassTracker().getMass() > 0, "it weighs nothing");
            BlockPos up = sky.origin(c);
            Function<BlockPos, BlockPos> there = up::offset;
            run(level, all, there);
            assertCopied(helper, there, "on the craft");
            // a hook that didn't come along lies where the craft has no chunk
            SpoolBlockEntity from = at(level, there.apply(new BlockPos(0, 1, 0))), more = spool(level, there.apply(new BlockPos(2, 2, 0)), Direction.UP);
            List<Wire> had = from.wires();
            Spot left = new Spot(up.offset(300, 0, 0), 5);
            wire(from, more.getBlockPos(), true, left);
            List<BlockPos> with = new ArrayList<>(all);
            with.add(on.offset(2, 2, 0));
            run(level, with, there);
            sky.check(!level.isLoaded(left.pos()) && from.getSpeed() == 32 && more.getSpeed() == 0, "over a hook left behind it turns at %s", more.getSpeed());
            from.setWires(had);
            level.setBlock(more.getBlockPos(), Blocks.AIR.defaultBlockState(), 3);
            run(level, all, there);
            SimAssemblyHelper.disassembleSubLevel(level, c, up, on, Rotation.CLOCKWISE_90, false);
            sky.run();
            sky.run();
            Function<BlockPos, BlockPos> turned = Stream.of(Rotation.values()).<Function<BlockPos, BlockPos>>map(r -> p -> on.offset(p.rotate(r)))
                    .filter(to -> level.getBlockEntity(to.apply(new BlockPos(4, 1, 0))) instanceof SpoolBlockEntity).findFirst().orElse(null);
            sky.check(turned != null && !turned.apply(new BlockPos(4, 1, 0)).equals(on.offset(4, 1, 0)), "taken apart its spools aren't where a turn puts them");
            run(level, all, turned);
            assertCopied(helper, turned, "taken apart");
            List<String> lie = level.getEntitiesOfClass(ItemEntity.class, new AABB(HOME).inflate(40)).stream().map(e -> e.getItem().toString()).toList();
            sky.check(lie.isEmpty(), "something dropped: %s", lie);
        });
    }

    // Some ticks of the machines: these tests happen within one of the server's.
    private static void run(ServerLevel level, List<BlockPos> all, Function<BlockPos, BlockPos> to) {
        for (int k = 0; k < 6; k++) {
            ((ServerLevelData) level.getLevelData()).setGameTime(level.getGameTime() + 1);
            for (BlockPos q : all) {
                if (level.getBlockEntity(to.apply(q.subtract(HOME))) instanceof KineticBlockEntity be) {
                    be.tick();
                }
            }
        }
    }
}
