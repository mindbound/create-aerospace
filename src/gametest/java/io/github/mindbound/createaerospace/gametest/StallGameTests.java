package io.github.mindbound.createaerospace.gametest;

import dev.mccastle91.createcontrolling.api.ConsoleApi;
import dev.mccastle91.createcontrolling.api.PartWorld;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity;
import dev.ryanhcode.offroad.index.OffroadDataComponents;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.cockpit.Clearance;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.cockpit.StallWatch;
import io.github.mindbound.createaerospace.gametest.WingFlapGameTests.Rig;
import io.github.mindbound.createaerospace.gametest.WingForcesGameTests.Sky;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.github.mindbound.createaerospace.wing.WingHinges.Angles;
import io.github.mindbound.createaerospace.wing.WingSolver;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.BATCH;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;

/** What the lift gauge, the airspeed indicator's bar and the height over ground go by, on crafts in Sable's physics; and what of it is signaled and sent. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StallGameTests {

    private StallGameTests() {}

    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    /** A craft with what its design sheet says of it. */
    private record Known(Sky sky, ServerSubLevel c, WingFigures figures, double speed) {

        static Known of(Sky sky, ServerSubLevel c) {
            WingAssembly.Geometry g = WingAssembly.build(sky.snapshot(c), sky.wake(c), null, true);
            BlockPos o = sky.origin(c);
            WingFlaps.Whole whole = WingFlaps.whole(c);
            Vector3dc m = whole.centre();
            WingAssembly.Flight f = WingAssembly.fly(g, whole.mass(), new Vector3D(m.x() - o.getX(), m.y() - o.getY(), m.z() - o.getZ()), WingForces.dragOf(c),
                    new WingAssembly.Air(sky.density(sky.home), DimensionPhysicsData.getGravity(sky.level).length(), DimensionPhysicsData.getUniversalDrag(sky.level)));
            bar(sky, c);
            return new Known(sky, c, g.figures(), f.damped().stallSpeed());
        }

        /** The angle of attack at which this share of the wing's lift is in use. */
        double angle(double share) {
            double low = figures.zeroLiftAngle() - 1, high = figures.stallAngle() + 0.2;
            for (int i = 0; i < 60; i++) {
                double mid = (low + high) / 2;
                low = figures.linearLift(mid) < share * figures.maxLift() ? mid : low;
                high = figures.linearLift(mid) < share * figures.maxLift() ? high : mid;
            }
            return low;
        }

        /** Flown level through still air for a tick, this share in use. */
        double fly(double share, double speed) {
            return go(new Quaterniond().rotateZ(-angle(share)), new Vector3d(-speed, 0, 0));
        }

        double go(Quaterniond turn, Vector3d v) {
            sky.set(c, sky.home, turn, v, new Vector3d());
            sky.run();
            return WingForces.stallOf(c).share();
        }
    }

    /** The bar stands where the sheet has the stall, for sea level's air; at so many times that speed the hand shows what that leaves. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void theGaugeAgreesWithTheSheet(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            Known k = Known.of(sky, c);
            sky.near("the stall's speed", k.speed * Math.sqrt(DimensionPhysicsData.getAirPressure(sky.level, sky.home)), WingForces.stallOf(c).speed(), 0.005);
            for (double n : new double[] {1.5, 1.3, 1.1, 1}) {
                sky.near("in use at " + n + " times that", 1 / (n * n), k.fly(1 / (n * n), n * k.speed), 0.06);
            }
            // heavier it stalls faster, and says so without a new wing
            double before = WingForces.stallOf(c).speed(), mass = c.getMassTracker().getMass();
            sky.level.setBlock(sky.origin(c).offset(0, 1, 6), Blocks.IRON_BLOCK.defaultBlockState(), 3);
            sky.ready(c);
            sky.near("heavier", before * Math.sqrt(c.getMassTracker().getMass() / mass), WingForces.stallOf(c).speed(), 1e-3);
            sky.check(c.getMassTracker().getMass() > 1.02 * mass, "not heavier");
        });
    }

    /** It works from half the stall speed on, with the air from ahead: nothing on the ground, nothing going backward, but all through a flat fall. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void theGaugeRestsUnlessItFlies(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            Known k = Known.of(sky, c);
            Quaterniond level = new Quaterniond();
            sky.check(k.go(level, new Vector3d()) == 0, "at rest: %s", WingForces.stallOf(c));
            sky.check(k.fly(0.9, 0.45 * k.speed) == 0 && k.fly(0.9, 0.55 * k.speed) > 0.8, "rolling: %s", WingForces.stallOf(c));
            sky.check(k.go(level, new Vector3d(1.5 * k.speed, 0, 0)) == 0, "backward: %s", WingForces.stallOf(c));
            for (int nose : new int[] {-10, 0, 10}) { // stalled through and through, falling straight down
                sky.check(k.go(new Quaterniond().rotateZ(Math.toRadians(-nose)), new Vector3d(0, -1.2 * k.speed, 0)) > 1.5, "a flat fall, its nose at %d: %s", nose, WingForces.stallOf(c));
            }
            for (int side : new int[] {-1, 1}) { // rolling in a side wind, which meets one half of the raised wing from below
                sky.check(k.go(level, new Vector3d(-0.15 * k.speed, 0, 0.9 * side * k.speed)) == 0, "a side wind: %s", WingForces.stallOf(c));
            }
            sky.check(k.go(new Quaterniond().rotateZ(Math.PI), new Vector3d(1.5 * k.speed, 0, 0)) > 0, "on its back: %s", WingForces.stallOf(c));
            // a slip stalls the fin, not the wing
            double straight = k.fly(0.4, 1.6 * k.speed), slip = Math.toRadians(35);
            double slipping = k.go(new Quaterniond().rotateZ(-k.angle(0.4)), new Vector3d(-1.6 * k.speed * Math.cos(slip), 0, 1.6 * k.speed * Math.sin(slip)));
            sky.check(slipping > 0 && slipping < 0.8, "in a slip: %.2f, %.2f straight", slipping, straight);
            // parked, whatever the wind: its push is held, and worked out anew now and then
            for (double wind : new double[] {-1.5, 0.4, 0.8}) {
                WingForcesGameTests.blow(sky, q -> new Vector3d(wind * k.speed, 0, 0));
                double share = 0;
                for (int i = 0; i < 25; i++) {
                    share = Math.max(share, k.go(new Quaterniond().rotateZ(-k.angle(0.9)), new Vector3d()));
                }
                sky.check(share == 0 && WingForces.stallOf(c).speed() > 0, "parked in %.1f times its stall speed: %.3f", wind, share);
            }
        });
    }

    /** Landing flaps that a servo holds down take the bar along, as they do on the sheet; what a pilot's hand does with them shows on the hand of the gauge alone. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void heldFlapsMoveTheBar(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 1), p(1, 0, 11), new Angles(0, 200, 200));
            BlockPos servo = p(-5, 0, 6), flap = p(1, 0, 6);
            r.power(servo, 0, 0);
            r.wire(flap, servo, false);
            sky.ready(r.c);
            double plain = bar(sky, r.c), sheet = Known.of(sky, r.c).speed;
            sky.near("with its flaps' weight", sheet * Math.sqrt(DimensionPhysicsData.getAirPressure(sky.level, sky.home)), plain, 0.005);
            r.power(servo, 0, 15);
            for (int i = 0; i < 20; i++) {
                r.tick();
            }
            sky.near("the flap", 20, r.turned(flap), 0.01);
            sky.near("by hand", plain, bar(sky, r.c), 1e-6);
            FittingsBlockEntity f = (FittingsBlockEntity) sky.level.getBlockEntity(r.at(servo));
            f.setHolding(true);
            WireGameTests.ticks(f, 400);
            r.power(servo, 0, 0);
            for (int i = 0; i < 20; i++) {
                r.tick();
            }
            double held = bar(sky, r.c), then = Known.of(sky, r.c).speed;
            sky.near("held", plain * then / sheet, held, 0.002);
            sky.check(held < 0.95 * plain, "held down they don't slow it: %.2f, %.2f before", held, plain);
        });
    }

    /** Two wings of one craft, the plain one below stalls long before the shaped one above: the bar stands where the sheet's stall speed is, not where the upper wing alone would have it. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aBiplanesBarIsItsSheets(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 12);
            flat.addAll(box(0, 1, -3, -3, 0, 12));
            flat.addAll(box(9, 9, 0, 0, 4, 8));
            List<BlockPos> stone = box(-8, 9, -1, -1, 6, 6);
            stone.addAll(box(0, 0, -2, -2, 6, 6));
            ServerSubLevel c = sky.shaped(sky.assemble(flat, box(9, 9, 1, 2, 6, 6), stone));
            Known k = Known.of(sky, c);
            sky.near("the stall's speed", k.speed * Math.sqrt(DimensionPhysicsData.getAirPressure(sky.level, sky.home)), WingForces.stallOf(c).speed(), 0.005);
            sky.check(k.figures.maxLift() > 1.1 * k.figures.runtimeCoefficients(k.figures.stallAngle())[0], "both stall together: %.3f", k.figures.maxLift());
        });
    }

    /** Ailerons far down use up lift where they are, a little; they aren't a stall. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void anAileronIsNoStall(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), new Angles(0, 200, 200));
            BlockPos servo = p(-5, 0, 6);
            r.power(servo, 0, 0);
            r.wire(p(1, 0, 11), servo, false);
            sky.ready(r.c);
            Known k = Known.of(sky, r.c);
            for (int red : new int[] {0, 15}) {
                r.power(servo, red, 15 - red);
                for (int i = 0; i < 20; i++) {
                    r.tick();
                }
                sky.near("the aileron", 20, r.turned(p(1, 0, 11)), 0.01);
                double share = k.fly(1 / 1.69, 1.3 * k.speed);
                sky.check(share > 0.5 && share < 0.83, "with an aileron at 20 degrees: %.3f", share);
            }
        });
    }

    private static double bar(Sky sky, ServerSubLevel c) {
        sky.repeat(() -> WingForces.stallOf(c) != null && !((WingSolver.Slot<?>) WingForcesGameTests.inside(c, "restSolver")).busy(), () -> {});
        return WingForces.stallOf(c).speed();
    }

    /** What the instruments tick by: the level's clock, which stands still within a test. */
    private static void next(Sky sky) {
        ((ServerLevelData) sky.level.getLevelData()).setGameTime(sky.level.getGameTime() + 1);
    }

    private static PanelBlockEntity console(Sky sky, BlockPos at, Instrument... with) {
        BlockState state = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_controlling:control_panel")).defaultBlockState();
        sky.level.setBlock(at, state.setValue(PanelBlock.FACE, AttachFace.FLOOR).setValue(PanelBlock.FACING, Direction.WEST), 3);
        PanelBlockEntity console = ConsoleApi.console(sky.level, at).orElseThrow();
        for (int i = 0; i < with.length; i++) {
            InstrumentPart part = with[i].type().create();
            part.setPos(1 + 5 * i, 1);
            sky.check(console.getLayout().addElement(part), "no room for %s", with[i]);
        }
        return console;
    }

    /** On in the red, off well below it, on for half a second at least; no change without one. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void theStallSignalDoesntRattle(GameTestHelper helper) {
        fly(helper, sky -> {
            long time = sky.level.getGameTime();
            ServerSubLevel c = sky.glider();
            PanelBlockEntity console = console(sky, sky.origin(c).offset(-4, 0, 6), Instrument.LIFT_GAUGE, Instrument.AIRSPEED);
            sky.ready(c);
            Known k = Known.of(sky, c);
            InstrumentPart gauge = (InstrumentPart) console.getLayout().elements().getFirst(), airspeed = (InstrumentPart) console.getLayout().elements().getLast();
            sky.check(gauge.instrument == Instrument.LIFT_GAUGE && gauge.isTransmitter() && !gauge.takesClicks() && !airspeed.isTransmitter(), "which one sends?");
            int[] flips = {0};
            PanelBlockEntity.SignalListener counts = (be, element, strength) -> flips[0] += element == gauge ? 1 : 0;
            PanelBlockEntity.addSignalListener(counts);
            try {
                record Leg(double share, int ticks, boolean on, int flips) {} // it reads some 4 to 8 % less than that share
                for (Leg l : List.of(new Leg(0.5, 5, false, 0), new Leg(0.86, 5, false, 0), new Leg(0.89, 1, true, 1), new Leg(0.8, 30, true, 1), new Leg(0.89, 3, true, 1), new Leg(0.77, 1, false, 2),
                        new Leg(0.86, 5, false, 2), new Leg(0.89, 1, true, 3), new Leg(0.5, 9, true, 3), new Leg(0.5, 1, false, 4), new Leg(0.5, 20, false, 4),
                        new Leg(1.1, 15, true, 5), new Leg(1.1, 1, false, 6), new Leg(1.1, 3, false, 6), new Leg(1.1, 1, true, 7), new Leg(1.1, 60, true, 13), new Leg(0.9, 40, true, 13))) {
                    for (int i = 0; i < l.ticks; i++) {
                        next(sky);
                        k.fly(l.share, 1.5 * k.speed);
                        console.serverTick();
                    }
                    sky.check(gauge.outputStrength() == (l.on ? 15 : 0) && flips[0] == l.flips, "%s: %d after %d changes, reads %s", l, gauge.outputStrength(), flips[0], WingForces.stallOf(c));
                }
                // a wing that shakes at its stall: whatever hears the signal gets none of that
                for (int i = 0; i < 60; i++) {
                    next(sky);
                    double share = k.fly(i % 3 == 0 ? 1.1 : 0.95, 1.5 * k.speed);
                    sky.check(share >= 1 == (i % 3 == 0), "it doesn't shake at its stall: %.3f", share);
                    console.serverTick();
                }
                sky.check(flips[0] == 15, "shaken at its stall: %d changes", flips[0] - 13);
                // not in its place, as on a contraption of Create that rides along: no reading; then the wing gone from under it
                PartWorld elsewhere = (PartWorld) Proxy.newProxyInstance(PartWorld.class.getClassLoader(), new Class<?>[] {PartWorld.class},
                        (self, method, args) -> method.getName().equals("level") ? sky.level : console.getBlockPos().above());
                sky.check(gauge.tickInWorld(elsewhere) && gauge.outputStrength() == 0, "a console that isn't in its place reads the craft");
                next(sky);
                k.fly(0.9, 1.5 * k.speed);
                console.serverTick();
                sky.check(gauge.outputStrength() == 15, "not on again");
                sky.panels(c).forEach(q -> sky.level.setBlock(q.rel().offset(sky.origin(c)), Blocks.AIR.defaultBlockState(), 2));
                sky.until(c, "the wing is gone", () -> WingForces.stallOf(c) == null);
                for (int i = 0; i < 10; i++) { // once on it stays for that long
                    next(sky);
                    console.serverTick();
                }
                sky.check(WingForces.stallOf(c) == null && gauge.outputStrength() == 0, "without a wing: %s, %d", WingForces.stallOf(c), gauge.outputStrength());
            } finally {
                PanelBlockEntity.removeSignalListener(counts);
                ((ServerLevelData) sky.level.getLevelData()).setGameTime(time);
            }
        });
    }

    /** Who sees the craft is told once a second while nothing changes, at most every second tick while it does, and when there is no wing any more; nothing without an instrument that asks. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    @SuppressWarnings("unchecked")
    public static void itIsToldToWhoSeesTheCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            long time = sky.level.getGameTime();
            ServerSubLevel c = sky.glider();
            PanelBlockEntity console = console(sky, sky.origin(c).offset(-4, 0, 6), Instrument.AIRSPEED, Instrument.ALTIMETER);
            sky.ready(c);
            Known k = Known.of(sky, c);
            FakePlayer player = WingFlapGameTests.player(sky, GameType.SURVIVAL, HOME);
            List<StallWatch.Told> heard = new ArrayList<>();
            player.connection = new ServerGamePacketListenerImpl(sky.level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
                @Override
                public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundCustomPayloadPacket q && q.payload() instanceof StallWatch.Told t) {
                        heard.add(t);
                    }
                }
            };
            Map<UUID, ServerPlayer> players = WingForcesGameTests.field(PlayerList.class, "playersByUUID", f -> (Map<UUID, ServerPlayer>) f.get(sky.level.getServer().getPlayerList()));
            players.put(player.getUUID(), player);
            try {
                record Leg(double from, double to, int ticks, int least, int most) {}
                k.fly(0.5, 1.5 * k.speed);
                for (Leg l : List.of(new Leg(0.5, 0.5, 101, 5, 7), new Leg(0.5, 0.9, 40, 15, 20))) {
                    heard.clear();
                    for (int i = 0; i < l.ticks; i++) {
                        next(sky);
                        k.fly(l.from + (l.to - l.from) * i / l.ticks, 1.5 * k.speed);
                        c.getTrackingPlayers().add(player.getUUID()); // Sable's tick drops one who isn't really there
                        console.serverTick();
                    }
                    StallWatch.Told last = heard.getLast();
                    sky.check(heard.size() >= l.least && heard.size() <= l.most, "%s: told %d times", l, heard.size());
                    sky.check(last.craft().equals(c.getUniqueId()) && Math.abs(last.share() - l.to) < 0.06 && Math.abs(last.speed() - WingForces.stallOf(c).speed()) < 0.06, "%s: told %s", l, last);
                }
                // at once, too, when the bar moves, and when the wing is gone
                List<Runnable> changes = List.of(() -> sky.level.setBlock(sky.origin(c).offset(0, 1, 6), Blocks.IRON_BLOCK.defaultBlockState(), 3),
                        () -> sky.panels(c).forEach(q -> sky.level.setBlock(q.rel().offset(sky.origin(c)), Blocks.AIR.defaultBlockState(), 2)));
                for (Runnable change : changes) {
                    Runnable tick = () -> {
                        next(sky);
                        sky.set(c, sky.home, new Quaterniond().rotateZ(-k.angle(0.5)), new Vector3d(-1.5 * k.speed, 0, 0), new Vector3d()); // the same share all the while
                        sky.run();
                        c.getTrackingPlayers().add(player.getUUID());
                        console.serverTick();
                    };
                    heard.clear();
                    for (int i = 0; i < 2 * StallWatch.AGAIN; i++) { // told by the clock alone by now, and just told
                        if (i > StallWatch.AGAIN && !heard.isEmpty()) {
                            break;
                        }
                        tick.run();
                        if (i <= StallWatch.AGAIN) {
                            heard.clear();
                        }
                    }
                    float before = heard.getLast().speed();
                    heard.clear();
                    change.run();
                    if (sky.panels(c).isEmpty()) {
                        sky.until(c, "the wing is gone", () -> WingForces.stallOf(c) == null);
                    }
                    for (int i = 0; i < 4; i++) {
                        tick.run();
                    }
                    sky.check(!heard.isEmpty() && !(Math.abs(heard.getLast().speed() - before) < 0.05), "a change of the craft isn't told: %s, %.3f before", heard, before);
                }
                sky.check(Float.isNaN(heard.getLast().share()) && Float.isNaN(heard.getLast().speed()), "without a wing: %s", heard.getLast());
                heard.clear();
                console.getLayout().removeElement(console.getLayout().elements().getFirst().id()); // the altimeter alone asks for nothing
                for (int i = 0; i < 50; i++) {
                    next(sky);
                    console.serverTick();
                }
                sky.check(heard.isEmpty(), "told without anyone asking");
                StallWatch.Told said = new StallWatch.Told(c.getUniqueId(), 0.25F, 12.5F);
                ByteBuf wire = Unpooled.buffer();
                StallWatch.Told.STREAM_CODEC.encode(wire, said);
                sky.check(wire.getFloat(16) == 0.25F && wire.getFloat(20) == 12.5F && StallWatch.Told.STREAM_CODEC.decode(wire).equals(said) && !wire.isReadable(), "it doesn't come through the wire");
            } finally {
                players.remove(player.getUUID());
                c.getTrackingPlayers().remove(player.getUUID());
                ((ServerLevelData) sky.level.getLevelData()).setGameTime(time);
            }
        });
    }

    // ---- height over ground ----------------------------------------------------------------------------------------

    /** The lowest corner of anything on a craft, looked for block by block. */
    private static double lowest(Sky sky, ServerSubLevel c, Pose3dc pose) {
        double low = Double.POSITIVE_INFINITY;
        var b = c.getPlot().getBoundingBox();
        for (BlockPos q : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) {
            VoxelShape shape = sky.level.getBlockState(q).getCollisionShape(sky.level, q);
            if (!shape.isEmpty()) {
                AABB box = shape.bounds().move(q);
                for (int i = 0; i < 8; i++) {
                    low = Math.min(low, pose.transformPosition(new Vector3d((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ)).y);
                }
            }
        }
        return low;
    }

    private static Pose3d pose(ServerSubLevel c, double x, double y, double z, Quaterniond turn) {
        Pose3d pose = new Pose3d(c.logicalPose());
        pose.position().set(HOME.getX() + x, HOME.getY() + y, HOME.getZ() + z);
        pose.orientation().set(turn);
        return pose;
    }

    /** From the lowest part, however the craft is turned, to what is right under it: stone, water; what is over it doesn't count, and far down under a roof, or over nothing loaded, there is no reading. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void theGroundIsUnderTheLowestPart(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            BlockPos.betweenClosed(HOME.offset(-20, -10, -20), HOME.offset(20, -10, 20)).forEach(q -> sky.level.setBlock(q, Blocks.STONE.defaultBlockState(), 2));
            List<BlockPos> more = new ArrayList<>();
            try {
                Clearance clearance = new Clearance();
                double ground = HOME.getY() - 9;
                Random random = new Random(7);
                for (int i = 0; i < 60; i++) {
                    Quaterniond turn = i == 0 ? new Quaterniond() : new Quaterniond(random.nextGaussian(), random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
                    Pose3d at = pose(c, 0, 3, 0, turn);
                    double expected = lowest(sky, c, at) - ground, got = clearance.of(sky.level, c, at);
                    sky.check(Math.abs(expected - got) < 1e-6, "turned %s: %.4f, not %.4f", turn, got, expected);
                }
                Pose3d level = pose(c, 0, 0, 0, new Quaterniond());
                double plain = clearance.of(sky.level, c, level);
                // a post under a wing tip, then water over all of it, then a roof over one tip, over everything
                Vector3d tip = level.transformPosition(new Vector3d(sky.origin(c).getX() + 0.5, sky.origin(c).getY(), sky.origin(c).getZ() + 0.5));
                set(sky, more, BlockPos.containing(tip.x, HOME.getY() - 9, tip.z), 7, Blocks.STONE.defaultBlockState());
                double post = clearance.of(sky.level, c, level), height = tip.y - (HOME.getY() - 2);
                sky.check(height > 0 && height < plain && post >= height && post < height + 0.5, "over a post: %.3f, not %.3f; %.3f without", post, height, plain);
                more.forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
                for (BlockPos q : BlockPos.betweenClosed(HOME.offset(-20, -9, -20), HOME.offset(20, -9, 20))) {
                    if (sky.level.getBlockState(q).isAir()) {
                        set(sky, more, q.immutable(), 1, Blocks.WATER.defaultBlockState());
                    }
                }
                Pose3d far = pose(c, 0, 8, 0, new Quaterniond());
                double over = clearance.of(sky.level, c, far);
                sky.check(Math.abs(over - (lowest(sky, c, far) - ground - 1)) < 1e-6, "over water: %.3f", over);
                double sunk = clearance.of(sky.level, c, pose(c, 0, 8.1 - (lowest(sky, c, far) - ground), 0, new Quaterniond()));
                sky.check(sunk == 0, "afloat, 0.9 deep: %.3f", sunk);
                BlockPos above = BlockPos.containing(tip.x, HOME.getY() + 20, tip.z);
                set(sky, more, above, 1, Blocks.STONE.defaultBlockState());
                sky.check(clearance.of(sky.level, c, far) == over, "a block over one tip: %.3f, not %.3f", clearance.of(sky.level, c, far), over);
                for (int half : new int[] {0, -20}) { // under half a roof, under a whole one
                    for (BlockPos q : BlockPos.betweenClosed(HOME.offset(-20, 25, half), HOME.offset(20, 25, 20))) {
                        set(sky, more, q.immutable(), 1, Blocks.STONE.defaultBlockState());
                    }
                    sky.check(Math.abs(clearance.of(sky.level, c, far) - over) < 1e-6, "under a roof from %d: %.3f, not %.3f", half, clearance.of(sky.level, c, far), over);
                }
                BlockPos.betweenClosed(HOME.offset(-20, -10, -20), HOME.offset(20, -9, 20)).forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
                sky.check(Double.isNaN(clearance.of(sky.level, c, far)), "under a roof, nothing near below: %.3f", clearance.of(sky.level, c, far));
                sky.check(Double.isNaN(clearance.of(sky.level, c, pose(c, 4000, 0, 0, new Quaterniond()))), "where nothing is loaded");
                // no ground at all: the world's own taken away
                more.forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
                int bottom = sky.level.getMinBuildHeight();
                double high = clearance.of(sky.level, c, far);
                Map<BlockPos, BlockState> world = new LinkedHashMap<>();
                BlockPos.betweenClosed(new BlockPos(HOME.getX() - 20, bottom, HOME.getZ() - 20), new BlockPos(HOME.getX() + 20, bottom + 8, HOME.getZ() + 20))
                        .forEach(q -> world.put(q.immutable(), sky.level.getBlockState(q)));
                world.keySet().forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
                double none = clearance.of(sky.level, c, far);
                world.forEach((q, state) -> sky.level.setBlock(q, state, 2));
                sky.check(high > 100 && Double.isNaN(none), "over the world's own ground %.3f, over none %.3f", high, none);
            } finally {
                more.forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
                BlockPos.betweenClosed(HOME.offset(-20, -10, -20), HOME.offset(20, -10, 20)).forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
            }
        });
    }

    private static void set(Sky sky, List<BlockPos> all, BlockPos from, int high, BlockState state) {
        for (int i = 0; i < high; i++) {
            sky.level.setBlock(from.above(i), state, 2);
            all.add(from.above(i));
        }
    }

    /** Landing gear that turns on a swivel bearing is a craft of its own to Sable, and still what touches first. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void gearOnABearingCounts(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = WingForcesGameTests.withBearing(sky, box(0, 1, 0, 0, 0, 8), box(-8, 9, -1, -1, 4, 4), HOME.offset(1, -2, 4), Direction.DOWN, box(1, 1, -5, -3, 4, 4), true);
            ServerSubLevel gear = WingForcesGameTests.out(sky, c);
            double ground = HOME.getY() - 5, leg = lowest(sky, gear, gear.logicalPose()) - ground, hull = lowest(sky, c, c.logicalPose()) - ground;
            double got = new Clearance().of(sky.level, c, c.logicalPose());
            sky.check(leg < hull - 1 && Math.abs(got - Math.max(0, leg)) < 1e-6, "%.3f, its gear is at %.3f, the rest at %.3f", got, leg, hull);
            sky.check(Math.abs(new Clearance().of(sky.level, gear, gear.logicalPose()) - Math.max(0, leg)) < 1e-6, "the gear itself");
        });
    }

    /** Wheels hang below the blocks, and what is built on in flight counts within seconds. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void wheelsAndNewBlocksCount(GameTestHelper helper) {
        fly(helper, sky -> {
            long time = sky.level.getGameTime();
            sky.floor(true);
            try {
                ServerSubLevel c = sky.glider();
                Clearance clearance = new Clearance();
                double bare = clearance.of(sky.level, c, c.logicalPose());
                WingForcesGameTests.wheels(sky, c, sky.panels(c).getFirst().rel());
                sky.ready(c);
                for (int i = 0; i < 100; i++) {
                    next(sky);
                }
                Pose3dc at = c.logicalPose();
                double wheels = clearance.of(sky.level, c, at), boom = lowest(sky, c, at) - (HOME.getY() - 5);
                WheelMountBlockEntity mount = (WheelMountBlockEntity) sky.level.getBlockEntity(sky.panels(c).getFirst().rel().offset(sky.origin(c)).offset(-7, -1, 6).north());
                // a small tire's radius under a hub that hangs 0.65 below the middle of its block
                float radius = mount.getHeldItem().get(OffroadDataComponents.TIRE).radius();
                sky.check(radius > 0.2 && Math.abs(boom - wheels - (0.15 + radius)) < 0.02, "on wheels of %.2f: %.3f, the boom %.3f, bare %.3f", radius, wheels, boom, bare);
            } finally {
                ((ServerLevelData) sky.level.getLevelData()).setGameTime(time);
            }
        });
    }
}
