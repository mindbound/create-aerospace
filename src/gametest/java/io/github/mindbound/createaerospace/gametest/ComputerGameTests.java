package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import com.rieno.gadgetsandgizmos.lib.graph.GraphValue;
import com.rieno.gadgetsandgizmos.lib.probe.BlockEntityDataAdapterRegistry;
import com.rieno.gadgetsandgizmos.lib.script.ScriptMethods;
import dan200.computercraft.api.lua.ILuaContext;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaTask;
import dan200.computercraft.api.lua.MethodResult;
import dan200.computercraft.api.lua.ObjectArguments;
import dan200.computercraft.api.peripheral.IDynamicPeripheral;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import dev.mccastle91.createcontrolling.api.ConsoleApi;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElements;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.Clearance;
import io.github.mindbound.createaerospace.cockpit.FlightReadings;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.gametest.WingFlapGameTests.Rig;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.github.mindbound.createaerospace.wing.WingHinges.Angles;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.PilotPart;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.BATCH;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;

/** What computers read of our blocks and set on them. Without Gadgets & Gizmos what is behind it runs all the same; what needs that mod is skipped. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ComputerGameTests {

    private static final String FIELD = "panel_field";
    private static final boolean GRAPHS = ModList.get().isLoaded("gadgetsngizmos"), SCRIPTS = GRAPHS && ModList.get().isLoaded("computercraft");

    private ComputerGameTests() {}

    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static void check(GameTestHelper helper, boolean right, String message, Object... args) {
        helper.assertTrue(right, String.format(Locale.ROOT, message, args));
    }

    private static boolean near(double a, @Nullable Double b, double by) {
        return b != null && Math.abs(a - b) <= by;
    }

    /** Their classes, in one of ours that isn't looked at where they aren't there. */
    private static final class Theirs {

        /** Every port of ours or Control Panels', as {@code id:type:r}, {@code w} or {@code rw}. */
        static Map<String, String> ports(BlockEntity b) {
            Map<String, String> read = BlockEntityDataAdapterRegistry.readableData(b), write = BlockEntityDataAdapterRegistry.writableData(b), all = new TreeMap<>();
            read.forEach((id, type) -> all.put(id, type + (write.containsKey(id) ? ":rw" : ":r")));
            write.forEach((id, type) -> all.putIfAbsent(id, type + ":w"));
            all.remove("nbt"); // their own look into any block
            return all;
        }

        static long revision(BlockEntity b) {
            return BlockEntityDataAdapterRegistry.dataSchemaRevision(b);
        }

        static Object read(BlockEntity b, String port) {
            GraphValue v = BlockEntityDataAdapterRegistry.read(b, port);
            return v == null ? null : v.value();
        }

        static boolean write(BlockEntity b, String port, Object value) {
            return BlockEntityDataAdapterRegistry.write(b, port, GraphValue.of(value));
        }

        static Object call(BlockEntity b, String method, Object... with) {
            try {
                Object[] back = new ScriptMethods().data(b).call(method, Arrays.asList(with));
                return back.length == 0 ? null : back[0];
            } catch (Exception e) {
                return e.toString();
            }
        }
    }

    /** CC: Tweaked's. */
    private static final class Scripts {

        static IDynamicPeripheral of(ServerLevel level, BlockPos pos) {
            return (IDynamicPeripheral) level.getCapability(PeripheralCapability.get(), pos, null);
        }

        static Object call(ServerLevel level, BlockPos pos, String method, Object... with) {
            IDynamicPeripheral is = of(level, pos);
            ILuaContext here = new ILuaContext() {
                @Override
                public long issueMainThreadTask(LuaTask task) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public MethodResult executeMainThreadTask(LuaTask task) throws LuaException {
                    return MethodResult.of(task.execute());
                }
            };
            try {
                Object[] back = is.callMethod(null, here, List.of(is.getMethodNames()).indexOf(method), new ObjectArguments(with)).getResult();
                return back == null || back.length == 0 ? null : back[0];
            } catch (LuaException e) {
                return "error: " + e.getMessage();
            }
        }

        static boolean same(ServerLevel level, BlockPos pos, Object before) {
            return of(level, pos).equals((IDynamicPeripheral) before) && of(level, pos).getTarget() == level.getBlockEntity(pos);
        }
    }

    // ---- the servo -----------------------------------------------------------------------------------------------------

    /** It adds to the redstone and to a held place, and ends by itself. */
    @GameTest(template = FIELD, timeoutTicks = 120)
    public static void aComputersPullComesOnTop(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(p(5, 2, 5));
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 3);
        WingFlapGameTests.power(level, at, 0, 0);
        FittingsBlockEntity f = (FittingsBlockEntity) level.getBlockEntity(at);
        f.compute(4.5);
        check(helper, f.pull() == 4.5 && f.pull(Wires.SERVO) == 4.5 && f.held(Wires.SERVO) == 0, "alone it pulls %.2f, at rest %.2f", f.pull(), f.held(Wires.SERVO));
        WingFlapGameTests.power(level, at, 5, 0);
        check(helper, f.pull() == 9.5, "with redstone %.2f", f.pull());
        f.compute(-15);
        check(helper, f.pull() == -10, "against redstone %.2f", f.pull());
        f.compute(1e300);
        check(helper, f.pull() == 15, "together more than all: %.2f", f.pull());
        f.compute(Double.NaN);
        check(helper, f.pull() == 5, "no number: %.2f", f.pull());
        WingFlapGameTests.power(level, at, 0, 0);
        WireGameTests.hold(f, -6.25);
        f.compute(2);
        check(helper, f.pull() == -4.25 && f.held(Wires.SERVO) == -6.25, "trimmed it pulls %.2f, at rest %.2f", f.pull(), f.held(Wires.SERVO));
        WireGameTests.ticks(f, 1);
        CompoundTag told = f.getUpdateTag(level.registryAccess()), saved = f.saveWithoutMetadata(level.registryAccess());
        check(helper, told.getFloat("Computed") == 2 && !saved.contains("Computed") && saved.getInt("Held") == -6.25 * 300, "told %s, saved %s", told, saved);
        FittingsBlockEntity again = new FittingsBlockEntity(at, f.getBlockState());
        again.loadWithComponents(saved, level.registryAccess());
        again.setLevel(level);
        check(helper, again.pull() == -6.25, "loaded it still pulls for the computer: %.2f", again.pull());
        helper.runAfterDelay(FittingsBlockEntity.LASTS - 1, () -> check(helper, f.pull() == -4.25, "it let go too early: %.2f", f.pull()));
        helper.runAfterDelay(FittingsBlockEntity.LASTS, () -> check(helper, f.pull() == -6.25, "it doesn't let go: %.2f", f.pull()));
        helper.runAfterDelay(FittingsBlockEntity.LASTS + 2, () -> {
            check(helper, f.getUpdateTag(level.registryAccess()).getFloat("Computed") == 0, "the clients aren't told that it let go");
            for (double steps : new double[] {0.3, 0.1, 0}) { // small changes aren't told, the last one is
                f.compute(steps);
                WireGameTests.ticks(f, 1);
            }
            check(helper, f.getUpdateTag(level.registryAccess()).getFloat("Computed") == 0, "a rest of %.2f stays in the goggles", f.getUpdateTag(level.registryAccess()).getFloat("Computed"));
            helper.succeed();
        });
    }

    /** A wired flap goes where a computer pulls it, in fractions of redstone's steps; the stall figures go on by the flaps at rest. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapFollowsAComputer(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), new Angles(0, 200, 200));
            BlockPos servo = p(-5, 0, 6), flap = p(1, 0, 11);
            r.power(servo, 0, 0);
            r.wire(flap, servo, false);
            sky.ready(r.c);
            FittingsBlockEntity f = (FittingsBlockEntity) sky.level.getBlockEntity(r.at(servo));
            for (double steps : new double[] {4.65, -11.1, 0}) {
                f.compute(steps);
                for (int i = 0; i < 30; i++) {
                    r.tick();
                }
                sky.check(Math.abs(r.turned(flap) - Math.abs(steps) * 20 / 15) < 0.01, "at %.2f steps it is turned by %.3f degrees", steps, r.turned(flap));
            }
        });
    }

    // ---- the plate -----------------------------------------------------------------------------------------------------

    /** Turned and sent every way, a craft reads as it was sent, from a plate that looks at its nose and from one that looks aside. Of stone: a wing would push it off its way within a tick. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aPlateReadsTheFlight(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.assemble(List.of(), List.of(), WingForcesGameTests.box(-6, 6, 0, 0, 0, 0));
            PanelBlockEntity ahead = plate(sky, c, p(-6, 1, 0), Direction.WEST), aside = plate(sky, c, p(6, 1, 0), Direction.NORTH);
            double pressed = Math.sqrt(DimensionPhysicsData.getAirPressure(sky.level, sky.home));
            for (double[] want : new double[][] {{30, 5, 20, 22}, {200, -12, -40, 18}, {100, 0, 0, 25}}) { // degrees to the right of west, up, right wing down; m/s
                double yaw = Math.toRadians(want[0]), pitch = Math.toRadians(want[1]), bank = Math.toRadians(want[2]);
                Quaterniond turn = new Quaterniond().rotateY(-yaw).rotateZ(-pitch).rotateX(-bank); // built nose to the west, its right to the north
                sky.set(c, sky.home, turn, new Vector3d(-want[3], 0, 0).rotateY(-yaw).add(0, 3, 0), new Vector3d());
                sky.run();
                double heading = (270 + want[0]) % 360, off = Math.atan(Math.tan(bank) * Math.sin(pitch)); // right is where the right wing points, laid flat
                sky.check(near(heading, read(ahead, "heading"), 0.1) && near(want[1], read(ahead, "pitch"), 0.1) && near(want[2], read(ahead, "roll"), 0.1), "heading %.1f: %s, %s, %s", heading, read(ahead, "heading"), read(ahead, "pitch"), read(ahead, "roll"));
                sky.check(near(pressed * (want[3] * Math.cos(pitch) + 3 * Math.sin(pitch)), read(ahead, "airspeed"), 0.5), "airspeed %s", read(ahead, "airspeed"));
                sky.check(near(3, read(ahead, "climb"), 0.6) && near(want[3] * Math.cos(off), read(ahead, "drift_ahead"), 0.2) && near(want[3] * Math.sin(off), read(ahead, "drift_right"), 0.1), "climb %s, drift %s, %s", read(ahead, "climb"), read(ahead, "drift_ahead"), read(ahead, "drift_right"));
                sky.check(near(0, read(ahead, "turn"), 0.1), "turn %s", read(ahead, "turn"));
                BlockPos at = ahead.getBlockPos();
                double y = c.logicalPose().transformPosition(new Vector3d(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5)).y, was = c.lastPose().transformPosition(new Vector3d(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5)).y;
                sky.check(near(20 * (y - was), read(ahead, "climb"), 0.01), "it rose by %.4f in a tick, the climb says %s", y - was, read(ahead, "climb"));
                sky.check(near(y, read(ahead, "altitude"), 1e-6), "altitude %s, not %.3f", read(ahead, "altitude"), y);
            }
            // level: ahead of the other plate is the craft's right
            sky.check(near(100, read(aside, "heading"), 0.1) && near(0, read(aside, "airspeed"), 0.1) && near(-25, read(aside, "drift_right"), 0.2) && near(0, read(aside, "drift_ahead"), 0.1), "aside: heading %s, airspeed %s, drift %s, %s", read(aside, "heading"), read(aside, "airspeed"), read(aside, "drift_ahead"), read(aside, "drift_right"));

            // with a dial on it that was told so its ahead is the craft's nose
            InstrumentPart dial = (InstrumentPart) put(aside, Instrument.ATTITUDE.type().create(), 5, 5, "");
            sky.check(near(100, read(aside, "heading"), 0.1), "a new dial turned it: %s", read(aside, "heading"));
            dial.setOption("nose", InstrumentPart.Nose.LEFT.ordinal());
            sky.check(near(10, read(aside, "heading"), 0.1) && near(25 * pressed, read(aside, "airspeed"), 0.5), "by its dial: heading %s, airspeed %s", read(aside, "heading"), read(aside, "airspeed"));
            aside.getLayout().removeElement(dial.id());
            PanelBlockEntity second = ((PlateBlockEntity) aside).addPiece(PlateGameTests.state(Direction.NORTH, Direction.NORTH)); // the same dial on the next plate, behind one that has no nose
            PanelElement height = put(aside, Instrument.ALTIMETER.type().create(), 5, 5, "");
            ((InstrumentPart) put(second, Instrument.ATTITUDE.type().create(), 5, 5, "")).setOption("nose", InstrumentPart.Nose.LEFT.ordinal());
            sky.check(near(10, read(aside, "heading"), 0.1) && near(10, read(second, "heading"), 0.1), "by the next plate's dial: %s, %s", read(aside, "heading"), read(second, "heading"));
            ((PlateBlockEntity) aside).removePiece(second);
            aside.getLayout().removeElement(height.id());

            // on the spot: to the right; then its nose up and its tail down
            sky.set(c, sky.home, new Quaterniond(), new Vector3d(), new Vector3d(0, -1, 0));
            sky.run();
            sky.check(near(Math.toDegrees(1), read(ahead, "turn"), 0.5) && near(0, read(ahead, "drift_ahead"), 0.05) && near(0, read(ahead, "drift_right"), 0.05), "on the spot: turn %s, drift %s, %s", read(ahead, "turn"), read(ahead, "drift_ahead"), read(ahead, "drift_right"));
            sky.set(c, sky.home, new Quaterniond(), new Vector3d(), new Vector3d(0, 0, -1));
            sky.run();
            sky.check(near(12, read(ahead, "climb") - read(aside, "climb"), 0.2), "nose up: %s ahead, %s behind", read(ahead, "climb"), read(aside, "climb"));

            // the wind counts for the airspeed only
            WingForcesGameTests.blow(sky, q -> new Vector3d(8, 0, 0));
            sky.set(c, sky.home, new Quaterniond(), new Vector3d(-20, 0, 0), new Vector3d());
            sky.run();
            Double air = read(ahead, "airspeed");
            WingForcesGameTests.blow(sky, null);
            sky.check(near(28 * pressed, air, 0.3) && near(20, read(ahead, "drift_ahead"), 0.2), "against the wind: %s, %s over the ground", air, read(ahead, "drift_ahead"));

            // nose straight up heading and roll stay as they were last read, as on the dial
            sky.check(near(270, read(ahead, "heading"), 0.5) && near(0, read(ahead, "roll"), 0.5), "level again: %s, %s", read(ahead, "heading"), read(ahead, "roll"));
            sky.set(c, sky.home, new Quaterniond().rotateZ(-Math.PI / 2), new Vector3d(), new Vector3d());
            sky.run();
            sky.check(near(90, read(ahead, "pitch"), 1) && near(270, read(ahead, "heading"), 0.5) && near(0, read(ahead, "roll"), 0.5), "straight up: %s, %s, %s", read(ahead, "pitch"), read(ahead, "heading"), read(ahead, "roll"));

            // over the ground, as the instrument has it; a rock put under it counts from the next tick on
            sky.set(c, sky.home, new Quaterniond(), new Vector3d(), new Vector3d());
            sky.run();
            read(ahead, "height_over_ground");
            WingForcesGameTests.box(-12, 12, -9, -9, -3, 3).forEach(q -> sky.level.setBlock(q, Blocks.STONE.defaultBlockState(), 2));
            nextTick(sky);
            double over = new Clearance().of(sky.level, c, c.logicalPose());
            sky.check(Math.abs(over - 7.5) < 0.5 && near(over, read(ahead, "height_over_ground"), 1e-6), "over the ground %.2f: %s", over, read(ahead, "height_over_ground"));
            sky.check(FlightReadings.NAMES.stream().allMatch(n -> List.of("lift_share", "stall_speed").contains(n) == (read(ahead, n) == null)), "without a wing: %s", FlightReadings.NAMES.stream().filter(n -> read(ahead, n) == null).toList());

            // a plate that stands on the ground doesn't fly
            BlockPos stands = WingForcesGameTests.HOME.offset(0, 14, 0);
            sky.level.setBlock(stands, PlateGameTests.state(Direction.DOWN, Direction.WEST), 3);
            PanelBlockEntity ground = (PanelBlockEntity) sky.level.getBlockEntity(stands);
            sky.check(FlightReadings.craft(ahead) == c && FlightReadings.craft(ground) == null && FlightReadings.NAMES.stream().allMatch(n -> read(ground, n) == null), "on the ground it flies");
            sky.level.setBlock(stands, Blocks.AIR.defaultBlockState(), 2);
            WingForcesGameTests.box(-12, 12, -9, -9, -3, 3).forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2)); // the next test's glider would scrape it
        });
    }

    /** The level's clock, which stands still within a test. */
    private static void nextTick(WingForcesGameTests.Sky sky) {
        ((ServerLevelData) sky.level.getLevelData()).setGameTime(sky.level.getGameTime() + 1);
    }

    private static Double read(PanelBlockEntity plate, String name) {
        return FlightReadings.read(plate, name);
    }

    /** One that lies on a craft's block, its ahead there. */
    private static PanelBlockEntity plate(WingForcesGameTests.Sky sky, ServerSubLevel c, BlockPos rel, Direction ahead) {
        BlockPos at = rel.offset(sky.origin(c));
        sky.level.setBlock(at, PlateGameTests.state(Direction.DOWN, ahead), 3);
        return (PanelBlockEntity) sky.level.getBlockEntity(at);
    }

    // ---- as their computers see them -----------------------------------------------------------------------------------

    private static PanelElement put(PanelBlockEntity c, PanelElement e, float x, float y, String name) {
        e.setPos(x, y);
        if (!c.getLayout().addElement(e) || !name.isEmpty() && !e.setName(name)) {
            throw new IllegalStateException("no room for " + name);
        }
        c.markLayoutChanged();
        return e;
    }

    /** A servo, a stick and pedals have their ports, and only while they are there; what is written gets where it belongs. */
    @GameTest(template = FIELD, timeoutTicks = 60)
    public static void computersSeeServosAndSticks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(p(5, 2, 5)), other = helper.absolutePos(p(9, 2, 5));
        List.of(at, other).forEach(q -> level.setBlock(q.below(), Blocks.STONE.defaultBlockState(), 3));
        WingFlapGameTests.power(level, at, 6, 0);
        FittingsBlockEntity f = (FittingsBlockEntity) level.getBlockEntity(at), g = WireGameTests.fittings(level, other);
        g.add(Device.STICK, 5, 0);
        if (GRAPHS) {
            check(helper, Theirs.ports(f).equals(Map.of("pull", "number:r", "command", "number:w", "trim", "number:r")), "a servo's: %s", Theirs.ports(f));
            check(helper, Theirs.ports(g).equals(Map.of("stick_held", "boolean:r", "stick_right", "number:r", "stick_back", "number:r")), "a stick's: %s", Theirs.ports(g));
            check(helper, Theirs.read(f, "pull").equals(0.4) && Theirs.read(f, "command") == null, "a servo reads %s, %s", Theirs.read(f, "pull"), Theirs.read(f, "command"));
            check(helper, Theirs.write(f, "command", 0.123456) && Math.abs(f.pull() - 6 - 1.85184) < 1e-9 && Theirs.read(f, "pull").equals(0.523), "commanded it pulls %.4f, reads %s", f.pull(), Theirs.read(f, "pull"));
            WireGameTests.hold(f, -7.5);
            check(helper, !Theirs.write(f, "trim", 0.5) && !Theirs.write(f, "pull", 0.5) && Theirs.read(f, "trim").equals(-0.5), "trimmed it reads %s", Theirs.read(f, "trim"));
            check(helper, Theirs.call(f, "setCommand", -1) == null && f.pull() == -15 && Theirs.call(f, "getPull").equals(-1.0), "a script's: %.2f, %s", f.pull(), Theirs.call(f, "getPull"));

            FakePlayer pilot = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "pilot"));
            pilot.moveTo(other.getX() + 0.5, other.getY(), other.getZ() + 0.5);
            check(helper, Theirs.read(g, "stick_held").equals(false) && g.take(Device.STICK, pilot) && g.steer(Device.STICK, pilot, 0.25F, -0.75F), "no stick to take");
            check(helper, Theirs.read(g, "stick_held").equals(true) && Theirs.read(g, "stick_right").equals(0.25) && Theirs.read(g, "stick_back").equals(-0.75), "the stick reads %s, %s, %s", Theirs.read(g, "stick_held"), Theirs.read(g, "stick_right"), Theirs.read(g, "stick_back"));
            g.letGo(Device.STICK);
            long was = Theirs.revision(g);
            g.take(5);
            check(helper, was != Theirs.revision(g), "a graph isn't told that the stick is gone");
            check(helper, Theirs.ports(g).isEmpty() && g.add(Device.PEDALS, 0, 0) && Theirs.ports(g).keySet().equals(Set.of("pedals_held", "pedals_right")), "pedals': %s", Theirs.ports(g));
            check(helper, g.take(Device.PEDALS, pilot) && g.steer(Device.PEDALS, pilot, 1, 0) && Theirs.read(g, "pedals_right").equals(1.0) && Theirs.read(g, "pedals_held").equals(true), "the pedals read %s", Theirs.read(g, "pedals_right"));
        }
        if (SCRIPTS) {
            Object before = Scripts.of(level, at);
            check(helper, Scripts.of(level, at).getType().equals("create_aerospace:fittings") && Scripts.same(level, at, before), "of type %s", Scripts.of(level, at).getType());
            f.setHolding(false);
            WingFlapGameTests.power(level, at, 6, 0);
            check(helper, Scripts.call(level, at, "setCommand", 0.2) == null && Math.abs(f.pull() - 9) < 1e-9 && Scripts.call(level, at, "getPull").equals(0.6), "by a script it pulls %.2f, says %s", f.pull(), Scripts.call(level, at, "getPull"));
            check(helper, String.valueOf(Scripts.call(level, at, "setCommand")).startsWith("error: Expected one value"), "without a value: %s", Scripts.call(level, at, "setCommand"));
            f.addHook(15);
            check(helper, Scripts.same(level, at, before), "a hook makes it another one");
            f.take(5);
            BlockCapabilityCache<?, ?> beside = BlockCapabilityCache.create(PeripheralCapability.get(), level, at, null); // as a computer next to it keeps it
            check(helper, beside.getCapability() == null, "a hook alone is something to a computer");
            f.add(Device.STICK, 0, 0);
            check(helper, beside.getCapability() != null, "a computer beside it doesn't hear of the stick");
            check(helper, !Scripts.same(level, at, before) && !List.of(Scripts.of(level, at).getMethodNames()).contains("setCommand"), "without its servo it is the same: %s", List.of(Scripts.of(level, at).getMethodNames()));
        }
        helper.succeed();
    }

    /** All plates of a block count as one panel, and none of it stops anything where there is no reading. */
    @GameTest(template = FIELD, timeoutTicks = 60)
    public static void computersSeeAllPlates(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(p(5, 2, 5));
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(at, PlateGameTests.state(Direction.DOWN, Direction.WEST), 3);
        PlateBlockEntity first = (PlateBlockEntity) level.getBlockEntity(at);
        PanelBlockEntity front = first.addPiece(PlateGameTests.state(Direction.WEST, Direction.WEST)), side = first.addPiece(PlateGameTests.state(Direction.SOUTH, Direction.WEST));
        put(first, PanelElements.LAMP.create(), 2, 12, "Both");
        put(front, PanelElements.LAMP.create(), 2, 12, "Both");
        PanelElement lamp = put(front, PanelElements.LAMP.create(), 6, 12, "Gear"), toggle = put(side, PanelElements.TOGGLE_SWITCH.create(), 6, 8, "Leveler");
        List.of(front, side).forEach(c -> put(c, PanelElements.DISPLAY_BOARD.create(), 2, c == front ? 5 : 3, ""));
        PanelElement floorLamp = put(first, PanelElements.LAMP.create(), 12, 12, "Gear front");
        for (Device d : Device.values()) {
            if (d != Device.SERVO) {
                PanelElement e = put(first, PilotPart.kind(d).create(), d == Device.STICK ? 6 : 3, d == Device.STICK ? 7 : 2, "");
                CompoundTag old = e.save(level.registryAccess());
                old.putString(PanelElement.TAG_NAME, "Old");
                e.load(old, level.registryAccess());
                check(helper, !e.setName("New") && e.name().isEmpty(), "the %s has the name %s", d, e.name());
            }
        }
        if (GRAPHS) {
            Map<String, String> ports = Theirs.ports(first);
            List<String> want = List.of("flight_valid", "flight_height_valid", "readings", "stick_held", "stick_right", "stick_back", "pedals_held", "pedals_right", "console_both", "console_both_floor", "console_both_front", "console_gear_front", "console_leveler_left", "console_line_1_front", "console_line_1_left");
            check(helper, ports.keySet().containsAll(want) && FlightReadings.NAMES.stream().allMatch(n -> "number:r".equals(ports.get("flight_" + n))), "its ports: %s", ports);
            check(helper, ports.get("console_gear_front").equals("number:rw") && ports.get("console_leveler_left").equals("number:r") && ports.get("console_line_1_front").equals("string:rw") && ports.get("readings").equals("map:r"), "their kinds: %s", ports);
            check(helper, Theirs.read(first, "flight_height_valid").equals(false) && Theirs.read(first, "flight_valid").equals(false) && Theirs.read(first, "flight_airspeed") == null && Theirs.read(first, "readings").equals(Map.of()), "on the ground: %s, %s", Theirs.read(first, "flight_airspeed"), Theirs.read(first, "readings"));
            check(helper, Theirs.write(first, "console_gear_front", 9) && ConsoleApi.signal(lamp) == 9 && Theirs.read(first, "console_gear_front").equals(9.0) && ConsoleApi.signal(floorLamp) == 0, "the lamp on the second plate shows %d", ConsoleApi.signal(lamp));
            check(helper, Theirs.write(first, "console_gear_front_floor", 3) && ConsoleApi.signal(floorLamp) == 3 && ConsoleApi.signal(lamp) == 9, "the one with a side in its name shows %d", ConsoleApi.signal(floorLamp));
            check(helper, Theirs.read(first, "console_leveler_left").equals(0.0) && ConsoleApi.setSignal(side, toggle, 15) && Theirs.read(first, "console_leveler_left").equals(15.0), "the switch on the third reads %s", Theirs.read(first, "console_leveler_left"));
            check(helper, Theirs.write(first, "console_line_1_front", "Roll 5") && front.displayLine(1).getString().equals("Roll 5") && Theirs.read(first, "console_line_1_front").equals("Roll 5"), "the board on the second says %s", front.displayLine(1).getString());
            check(helper, Theirs.write(first, "console_line_1_left", "Bank 3") && side.displayLine(1).getString().equals("Bank 3") && front.displayLine(1).getString().equals("Roll 5"), "the board on the third says %s", side.displayLine(1).getString());
            check(helper, Theirs.write(first, "console_both", 4) && Theirs.write(first, "console_both_front", 7) && lamps(first) == 4 && lamps(front) == 7, "of two with one name the wrong one is lit: %d, %d", lamps(first), lamps(front));
            check(helper, !Theirs.write(first, "flight_airspeed", 3) && Theirs.call(first, "getFlightAirspeed") == null && Theirs.call(first, "getReadings").equals(Map.of()), "a script reads %s, %s", Theirs.call(first, "getFlightAirspeed"), Theirs.call(first, "getReadings"));
            check(helper, Theirs.write(first, "console_both_floor", 5) && lamps(first) == 5 && ports.keySet().stream().noneMatch(k -> k.matches("console_create_aerospace.*_(floor|front|left)")), "by its plate's name: %d", lamps(first));
            FakePlayer pilot = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "pilot"));
            pilot.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            Controls grips = Controls.at(level, at);
            check(helper, grips.take(Device.STICK, pilot) && grips.steer(Device.STICK, pilot, 0.25F, -0.75F) && grips.take(Device.PEDALS, pilot) && grips.steer(Device.PEDALS, pilot, 0.5F, 0), "nothing to take");
            List<Object> steered = Stream.of("stick_held", "stick_right", "stick_back", "pedals_held", "pedals_right").map(n -> Theirs.read(first, n)).toList();
            check(helper, steered.equals(List.of(true, 0.25, -0.75, true, 0.5)), "stick and pedals read %s", steered);
            // the client's editor asks its own copy: with other ports there it cuts the wires
            PlateBlockEntity copy = new PlateBlockEntity(at, first.getBlockState());
            copy.setLevel(level);
            copy.handleUpdateTag(first.getUpdateTag(level.registryAccess()), level.registryAccess());
            check(helper, Theirs.ports(copy).equals(ports) && Theirs.revision(copy) == Theirs.revision(first), "a client's copy has %s", Theirs.ports(copy));
            long was = Theirs.revision(first);
            check(helper, was == Theirs.revision(first) && toggle.setName("Other") && was != Theirs.revision(first) && Theirs.ports(first).containsKey("console_other_left") && toggle.setName("Leveler"), "a graph isn't told of a new name");
            // nothing here may throw: a plate in no level is what their editor may hold
            BlockEntity nowhere = new PlateBlockEntity(at, first.getBlockState());
            check(helper, Theirs.ports(nowhere).containsKey("flight_valid") && Theirs.read(nowhere, "flight_airspeed") == null && !Theirs.write(nowhere, "console_gear_front", 1), "nowhere: %s", Theirs.ports(nowhere));
        }
        if (SCRIPTS) {
            BlockCapabilityCache<?, ?> beside = BlockCapabilityCache.create(PeripheralCapability.get(), level, at, null);
            List<String> before = List.of(((IDynamicPeripheral) beside.getCapability()).getMethodNames());
            put(front, PanelElements.LAMP.create(), 10, 12, "Late");
            List<String> late = List.of(((IDynamicPeripheral) beside.getCapability()).getMethodNames());
            first.removePiece(front);
            List<String> after = List.of(((IDynamicPeripheral) beside.getCapability()).getMethodNames());
            check(helper, before.contains("setConsoleGearFront") && !before.contains("setConsoleLateFront") && late.contains("setConsoleLateFront") && !after.contains("setConsoleBothFront") && after.contains("getConsoleLevelerLeft"), "a computer beside it calls %s, then %s, then %s", before, late, after);
            check(helper, Scripts.of(level, at).getType().equals("create_aerospace:cockpit_plate") && Scripts.call(level, at, "getConsoleLevelerLeft").equals(15.0) && Scripts.call(level, at, "getReadings").equals(Map.of()) && Scripts.call(level, at, "getFlightPitch") == null,
                    "a script: %s", Scripts.call(level, at, "getReadings"));
            check(helper, String.valueOf(Scripts.call(level, at, "setConsoleBothFloor", (Object) null)).equals("error: Expected a value, got nil"), "handed nil it says %s", Scripts.call(level, at, "setConsoleBothFloor", (Object) null));
        }
        if (GRAPHS) { // what stays keeps its names, down to the last plate
            List.copyOf(first.consoles()).stream().filter(c -> c != first).forEach(first::removePiece);
            check(helper, first.consoles().size() == 1 && Theirs.write(first, "console_both_floor", 2) && lamps(first) == 2 && !Theirs.ports(first).containsKey("console_leveler_left"), "alone it has %s", Theirs.ports(first));
        }
        helper.succeed();
    }

    private static int lamps(PanelBlockEntity c) {
        return ConsoleApi.signal(c.getLayout().elements().stream().filter(e -> e.name().equals("Both")).findFirst().orElseThrow());
    }

    /** All of a flight in one call, rounded so that a graph sees a change where there is one. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void computersReadTheFlight(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            PanelBlockEntity plate = plate(sky, c, p(-6, 0, 6), Direction.WEST);
            sky.ready(c);
            sky.repeat(() -> WingForces.stallOf(c) != null, () -> {});
            sky.set(c, sky.home, new Quaterniond().rotateX(-0.3), new Vector3d(-20, 1, 0), new Vector3d());
            sky.run();
            sky.check(near(WingForces.stallOf(c).share(), read(plate, "lift_share"), 1e-9) && near(WingForces.stallOf(c).speed(), read(plate, "stall_speed"), 1e-9), "stall %s, %s", read(plate, "lift_share"), read(plate, "stall_speed"));
            if (!GRAPHS) {
                return;
            }
            Map<?, ?> all = (Map<?, ?>) Theirs.read(plate, "readings");
            for (String name : FlightReadings.NAMES) {
                Double exact = read(plate, name);
                Object got = Theirs.read(plate, "flight_" + name);
                sky.check(exact == null ? got == null && !all.containsKey(name) : Double.valueOf(Math.round(exact * (name.equals("lift_share") ? 1000 : 100)) / (name.equals("lift_share") ? 1000.0 : 100)).equals(got) && got.equals(all.get(name)), "%s: %s, read %s, in all %s", name, exact, got, all.get(name));
            }
            sky.check(Theirs.read(plate, "flight_valid").equals(true) && Theirs.read(plate, "flight_height_valid").equals(true) && all.keySet().equals(Set.copyOf(FlightReadings.NAMES)), "read: %s", all);
            sky.check(((Map<?, ?>) Theirs.call(plate, "getReadings")).get("roll").equals(all.get("roll")), "a script's: %s", Theirs.call(plate, "getReadings"));
            sky.set(c, new Vector3d(sky.home).add(5000, 0, 0), new Quaterniond(), new Vector3d(), new Vector3d()); // where no chunk is loaded nobody knows the ground
            nextTick(sky);
            sky.check(Theirs.read(plate, "flight_valid").equals(true) && Theirs.read(plate, "flight_height_valid").equals(false) && Theirs.read(plate, "flight_height_over_ground") == null
                    && !((Map<?, ?>) Theirs.read(plate, "readings")).containsKey("height_over_ground"), "without ground: %s", Theirs.read(plate, "readings"));
            sky.set(c, sky.home, new Quaterniond(), new Vector3d(), new Vector3d());
        });
    }

    /** Thrusters and bearings of theirs beside a row of airframes don't widen its hoops: every name in our list is a block of theirs. */
    @GameTest(template = "empty")
    public static void theirEnginesAreOutsideOurHoops(GameTestHelper helper) {
        if (GRAPHS) {
            TagKey<Block> tag = TagKey.create(Registries.BLOCK, CreateAerospace.id("outside_hoops"));
            for (String name : List.of("thruster", "celebration_thruster", "rcs_thruster", "creative_rcs_thruster", "thruster_bearing", "aileron_bearing", "vector_bearing")) {
                check(helper, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("createthrusters", name)).defaultBlockState().is(tag), "%s isn't", name);
            }
        }
        helper.succeed();
    }
}
