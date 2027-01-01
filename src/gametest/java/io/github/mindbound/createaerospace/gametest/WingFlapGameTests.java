package io.github.mindbound.createaerospace.gametest;

import com.google.common.collect.Lists;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.network.packets.tcp.ClientboundFreezePlayerPacket;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.Glide;
import io.github.mindbound.createaerospace.aero.FlightStep;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock.Part;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.gametest.WingForcesGameTests.Sky;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.Wires;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingHinges.Angles;
import io.github.mindbound.createaerospace.wing.WingHinges.Hinge;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;

/**
 * Flaps in Sable's own physics, on {@link WingForcesGameTests}' crafts: nose to -x, wings along z (its left is +z), the main wing at
 * x 0 and 1, a tail at x 9 from z 4 to 8, a fin over its middle.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingFlapGameTests {

    private static final String BATCH = WingForcesGameTests.BATCH;

    private WingFlapGameTests() {}

    /** A craft and what is done to its flaps. Places are those it was built at, from its first panel. */
    static final class Rig {
        final Sky sky;
        final ServerSubLevel c;

        Rig(Sky sky, ServerSubLevel c) {
            this.sky = sky;
            this.c = c;
        }

        BlockPos at(BlockPos rel) {
            return rel.offset(sky.origin(c));
        }

        BlockPos at(int x, int y, int z) {
            return at(new BlockPos(x, y, z));
        }

        /** These panels made a flap, its body there. */
        Rig out(BlockPos a, BlockPos b, int degrees) {
            return out(a, b, new Angles(0, 10 * degrees, 10 * degrees));
        }

        Rig out(BlockPos a, BlockPos b, Angles angles) {
            String refused = hinge(a, b, angles);
            sky.check(refused == null, "refused: %s", refused);
            sky.run(); // the physics step sees the hinge, the next tick puts it out
            sky.run();
            sky.check(body(a) != null, "no body for the flap at %s", a);
            return this;
        }

        /** As the wing design diagram sets it; no angles: none. Why not, or null. */
        @Nullable String hinge(BlockPos a, BlockPos b, @Nullable Angles angles) {
            return WingFlapGameTests.hinge(sky, c, a, b, angles);
        }

        List<Hinge> hinges() {
            return WingHinges.find(sky.snapshot(c).panels(), sky.wake(c));
        }

        /** A servo that points at the nose, and this much redstone into its red side (the right one, -z) and its blue one. */
        void power(BlockPos servo, int red, int blue) {
            WingFlapGameTests.power(sky.level, at(servo), red, blue);
        }

        /** A wire from a flap's bearing to a servo, over no hooks, in place of what was there: plain, the red side pulls its trailing edge up or left. */
        void wire(BlockPos flap, BlockPos servo, boolean crossed) {
            WingFlapGameTests.wire(sky.level, at(flap), at(servo), crossed);
        }

        List<ServerSubLevel> bodies() {
            return sky.container.getAllSubLevels().stream().filter(s -> WingFlaps.isFlap(s) && !s.isRemoved()).toList();
        }

        @Nullable AeroPanelBlockEntity skin(BlockPos rel) {
            for (ServerSubLevel b : bodies()) {
                for (WingPanels.Panel p : sky.snapshot(b).panels()) {
                    if (at(rel).equals(sky.at(b, p.rel()).master())) {
                        return sky.at(b, p.rel());
                    }
                }
            }
            return null;
        }

        @Nullable ServerSubLevel body(BlockPos rel) {
            AeroPanelBlockEntity skin = skin(rel);
            return skin == null ? null : bodies().stream().filter(b -> b.getPlot().contains(Vec3.atCenterOf(skin.getBlockPos()))).findFirst().orElse(null);
        }

        /** A tick, then the craft back home with its flaps as they hang. */
        void tick() {
            sky.run();
            Vector3d by = new Vector3d(sky.home).sub(c.logicalPose().position());
            List<ServerSubLevel> all = new ArrayList<>(bodies());
            all.add(c);
            for (ServerSubLevel s : all) {
                sky.system.getPipeline().teleport(s, new Vector3d(s.logicalPose().position()).add(by), new Quaterniond(s.logicalPose().orientation()));
            }
        }

        /** The height of a panel's leading edge over its cell's floor, in the middle of its thickness and width. */
        double front(BlockPos rel) {
            WingPanels.Panel panel = sky.panels(c).stream().filter(q -> q.rel().equals(rel)).findFirst().orElseThrow();
            for (int[] g : new int[][] {{0, 4}, {8, 4}, {4, 0}, {4, 8}}) {
                double h = (panel.data().shape().upper(g[0], g[1]) + panel.data().shape().lower(g[0], g[1])) / 2;
                Vec3 at = AeroPanelFrame.position(panel.axes(), g[0] / 8.0, g[1] / 8.0, h);
                if (Math.abs(at.x) < 1e-6) {
                    return at.y;
                }
            }
            throw new IllegalStateException("no edge ahead");
        }

        /** Where a point of a panel's cell is drawn, as seen from the craft (its place is that of the panel when the flap is at home). */
        Vector3d drawn(BlockPos rel, double x, double y, double z) {
            BlockPos s = skin(rel).getBlockPos();
            Vector3d world = body(rel).logicalPose().transformPosition(new Vector3d(s.getX() + x, s.getY() + y, s.getZ() + z));
            BlockPos o = sky.origin(c);
            return c.logicalPose().transformPositionInverse(world).sub(o.getX(), o.getY(), o.getZ());
        }

        /** How far the flap's body is turned against the craft, degrees. */
        double turned(BlockPos rel) {
            Quaterniond q = new Quaterniond(c.logicalPose().orientation()).conjugate().mul(body(rel).logicalPose().orientation());
            return Math.toDegrees(2 * Math.asin(Math.min(1, Math.sqrt(q.x * q.x + q.y * q.y + q.z * q.z))));
        }

        Part part(BlockPos rel) {
            return partAt(sky, at(rel));
        }

        void home(String when, BlockPos... cells) {
            for (BlockPos p : cells) {
                sky.check(part(p) == Part.HOME, "%s: the panel at %s is %s", when, p, part(p));
            }
            sky.check(bodies().isEmpty(), "%s: %d bodies left", when, bodies().size());
        }
    }

    static void power(ServerLevel level, BlockPos servo, int red, int blue) {
        if (!level.getBlockState(servo).is(AerospaceRegistry.FITTINGS)) {
            level.setBlock(servo, AerospaceRegistry.FITTINGS.get().defaultBlockState(), 3);
            FittingsBlockEntity f = (FittingsBlockEntity) level.getBlockEntity(servo);
            f.add(FittingsBlockEntity.Device.SERVO, 5, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
        }
        Direction side = ((FittingsBlockEntity) level.getBlockEntity(servo)).red();
        for (BlockPos at : List.of(servo.relative(side), servo.relative(side.getOpposite()))) {
            BlockState target = Blocks.TARGET.defaultBlockState();
            if (!level.getBlockState(at).is(Blocks.TARGET)) {
                level.setBlock(at, target, 2); // one that is new sets itself to 0
            }
            level.setBlock(at, target.setValue(BlockStateProperties.POWER, at.equals(servo.relative(side)) ? red : blue), 2);
        }
    }

    static void wire(ServerLevel level, BlockPos flap, BlockPos servo, boolean crossed) {
        AeroPanelBlockEntity panel = (AeroPanelBlockEntity) level.getBlockEntity(flap);
        panel.setBearing();
        panel.setWires(List.of(new Wires.Wire(panel.toHere(new Wires.Spot(servo, Wires.SERVO)), List.of(), Wires.isPlainAway(level, flap) != crossed, false, false)));
    }

    static @Nullable String hinge(Sky sky, ServerSubLevel c, BlockPos a, BlockPos b, @Nullable Angles angles) {
        WingPanels.Snapshot s = sky.snapshot(c);
        WingHinges.Plan plan = WingHinges.plan(s.panels(), WingForces.wakeOf(c), List.of(WingHinges.Box.of(a, b)), angles);
        if (plan.refusal() != null) {
            return plan.refusal();
        }
        List<String> refused = WingHinges.set(sky.level, s, sky.origin(c), plan, p -> true).refused();
        return refused.isEmpty() ? null : refused.getFirst();
    }

    private static @Nullable Part partAt(Sky sky, BlockPos pos) {
        BlockState state = sky.level.getBlockState(pos);
        return state.is(AerospaceRegistry.AERO_PANEL) ? state.getValue(AeroPanelBlock.PART) : null;
    }

    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static void near(Sky sky, String what, Vector3dc expected, Vector3dc got, double by) {
        sky.check(expected.distance(got) <= by, "%s: %s, not %s", what, got, expected);
    }

    // ---- out and in ------------------------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapGoesOutAndComesBack(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider());
            WingFlaps.Whole before = WingFlaps.whole(r.c);
            LiftingSystem wing = WingForces.wingOf(r.c);
            sky.check(r.hinge(p(1, 0, 10), p(1, 0, 12), new Angles(0, 200, 200)) == null, "refused");
            sky.run();
            NeoForge.EVENT_BUS.post(new LevelTickEvent.Pre(() -> true, sky.level)); // as the server does before Sable's tick
            sky.check(r.bodies().size() == 1, "the server's tick makes no body");
            Pose3d split = r.body(p(1, 0, 10)).getSplitFromPose(); // the clients draw it from here for a moment: about the point it turns round
            near(sky, "made at", new Vector3d(1.5, 0.5, 11.5), r.drawn(p(1, 0, 11), 0.5, 0.5, 0.5), 1e-3);
            near(sky, "split off about", r.body(p(1, 0, 10)).logicalPose().rotationPoint(), split.rotationPoint(), 1e-6);
            sky.run();
            r.out(p(9, 0, 4), p(9, 0, 8), 20);
            for (BlockPos m : List.of(p(1, 0, 10), p(1, 0, 12), p(9, 0, 6))) {
                BlockState state = sky.level.getBlockState(r.at(m));
                AeroPanelBlockEntity master = (AeroPanelBlockEntity) sky.level.getBlockEntity(r.at(m)), skin = r.skin(m);
                sky.check(r.part(m) == Part.OUT && state.getCollisionShape(sky.level, r.at(m)).isEmpty(), "%s is still there: %s", m, state);
                sky.check(state.getRenderShape() == RenderShape.INVISIBLE, "%s is drawn twice", m);
                sky.check(BlockMovementChecks.isMovementNecessary(state, sky.level, r.at(m)), "a contraption leaves %s behind", m);
                sky.check(partAt(sky, skin.getBlockPos()) == Part.SKIN && skin.getData().equals(master.getData()), "%s has another copy", m);
                near(sky, "drawn at", new Vector3d(m.getX() + 0.5, m.getY() + 0.5, m.getZ() + 0.5), r.drawn(m, 0.5, 0.5, 0.5), 1e-3);
            }
            sky.check(!WingForces.stands(sky.level, r.c, false), "it stands on its own flaps");
            for (ServerSubLevel b : r.bodies()) {
                sky.check(WingForces.wingOf(b) == wing && !WingForcesGameTests.field(WingForces.class, "CRAFTS", f -> (Map<?, ?>) f.get(null)).containsKey(b),
                        "a flap flies by itself, on %s", WingForces.wingOf(b));
            }
            sky.check(r.bodies().size() == 2 && r.part(p(1, 0, 9)) == Part.HOME && r.part(p(0, 0, 10)) == Part.HOME, "%d bodies", r.bodies().size());
            sky.near("the craft's own mass", before.mass() - 8 * 0.125, r.c.getMassTracker().getMass(), 1e-6);
            for (int out = 1; out >= 0; out--) {
                WingFlaps.Whole now = WingFlaps.whole(r.c);
                sky.near("mass of the whole", before.mass(), now.mass(), 1e-6);
                near(sky, "its centre", before.centre(), now.centre(), 1e-6);
                sky.check(new Matrix3d(before.inertia()).equals(now.inertia(), 1e-3), "its inertia: %s, not %s", now.inertia(), before.inertia());
                sky.ready(r.c);
                sky.check(WingForces.wingOf(r.c) == wing, "it flies on another wing");
                sky.check(r.hinges().size() == 2 * out, "%d hinges", r.hinges().size());
                if (out == 1) {
                    sky.check(r.hinge(p(1, 0, 11), p(1, 0, 11), null) == null && r.hinge(p(9, 0, 5), p(9, 0, 5), null) == null, "not taken away");
                    sky.run();
                    sky.run();
                    r.home("brought in", p(1, 0, 10), p(1, 0, 11), p(1, 0, 12), p(9, 0, 4), p(9, 0, 8));
                }
            }
        });
    }

    /** Set on the ground, wired there too: out by itself once it is a craft, home again on the ground, and out again when that is made one anew. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void flapsComeOutWhenAssembled(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 12), all = new ArrayList<>(flat);
            all.addAll(box(-8, 9, -1, -1, 6, 6));
            flat.addAll(box(9, 9, 0, 0, 4, 8));
            all.addAll(box(9, 9, 0, 0, 4, 8));
            all.forEach(p -> sky.level.setBlock(p, flat.contains(p) ? WingForcesGameTests.panel(Direction.UP) : Blocks.STONE.defaultBlockState(), 2));
            WingPanels.Snapshot s = WingPanels.gather(sky.level, HOME);
            WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(new WingHinges.Box(p(1, 0, 10), p(1, 0, 12)), new WingHinges.Box(p(1, 0, 0), p(1, 0, 2))), new Angles(50, 300, 100));
            sky.check(plan.refusal() == null && WingHinges.set(sky.level, s, HOME, plan, q -> true).refused().isEmpty(), "refused: %s", plan.refusal());
            BlockPos servo = HOME.offset(-7, 0, 6);
            power(sky.level, servo, 15, 0);
            wire(sky.level, HOME.offset(1, 0, 11), servo, true);
            wire(sky.level, HOME.offset(1, 0, 1), servo, false);
            all.addAll(List.of(servo, servo.north(), servo.south()));
            sky.run();
            sky.check(flat.stream().allMatch(q -> partAt(sky, q) == Part.HOME), "a flap goes out on the ground");
            Rotation turn = Rotation.CLOCKWISE_90;
            List<BlockPos> blocks = all;
            for (int time = 0; time < 2; time++) {
                Rig r = new Rig(sky, sky.ready(SubLevelAssemblyHelper.assembleBlocks(sky.level, blocks.getFirst(), blocks, BoundingBox3i.from(blocks))));
                for (int i = 0; i < 25; i++) {
                    r.tick();
                }
                List<Hinge> out = r.hinges();
                sky.check(out.size() == 2 && r.bodies().size() == 2, "time %d: %d flaps, %d bodies", time, out.size(), r.bodies().size());
                double[] turned = out.stream().mapToDouble(h -> r.turned(h.first())).sorted().toArray();
                sky.check(Math.abs(turned[0] - 10) < 0.1 && Math.abs(turned[1] - 30) < 0.1, "time %d: turned %s", time, Arrays.toString(turned));
                sky.check(sky.snapshot(r.c).out().equals(Set.copyOf(out.stream().flatMap(h -> h.box().cells().stream()).toList())), "time %d: said to be out: %s", time, sky.snapshot(r.c).out());
                SimAssemblyHelper.disassembleSubLevel(sky.level, r.c, sky.origin(r.c), HOME, turn, false);
                sky.run();
                sky.run();
                sky.check(r.bodies().isEmpty(), "time %d: %d bodies left on the ground", time, r.bodies().size());
                blocks = BlockPos.betweenClosedStream(HOME.offset(-14, -2, -14), HOME.offset(14, 2, 14)).filter(q -> !sky.level.getBlockState(q).isAir()).map(BlockPos::immutable)
                        .sorted(Comparator.comparing(q -> !q.equals(HOME))).toList(); // about the same block again
                List<BlockPos> down = blocks;
                sky.check(blocks.size() == all.size() && down.stream().allMatch(q -> partAt(sky, q) == null || partAt(sky, q) == Part.HOME), "time %d: %d blocks of %d", time, blocks.size(), all.size());
            }
            blocks.forEach(q -> sky.level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE)); // or the servo drops with its stone
        });
    }

    /** It goes out turned as it rests, and goes out again when a panel was only set back as it was. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapGoesOutAsItRests(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockPos flap = p(1, 0, 11);
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), new Angles(200, 300, 100));
            sky.near("as it goes out", 20, r.turned(flap), 0.5);
            sky.level.setBlock(r.at(flap), sky.level.getBlockState(r.at(flap)).setValue(AeroPanelBlock.PART, Part.HOME), 2);
            r.tick();
            r.home("a panel set back", p(1, 0, 10), flap, p(1, 0, 12));
            for (int i = 0; i < 25; i++) {
                r.tick();
            }
            sky.check(r.part(flap) == Part.OUT && r.bodies().size() == 1, "it stays at home");
            sky.near("out again", 20, r.turned(flap), 0.5);
        });
    }

    /** An elevator that rests turned trims the craft: with no lever it flies the glide its sheet gives. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aTrimmedGliderFliesAsItsSheetSays(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider());
            double plain = sky.handsOff(r.c).speed();
            r.out(p(9, 0, 4), p(9, 0, 8), new Angles(-15, 200, 200));
            sky.check(sky.handsOff(r.c).speed() < 0.95 * plain, "%.2f m/s, %.2f without", sky.handsOff(r.c).speed(), plain);
            sky.glides(r.c);
            sky.near("the elevator", 1.5, r.turned(p(9, 0, 6)), 0.05);
        });
    }

    /** The same trim from a servo that holds, its signal gone: the sheet counts it, and it flies that glide; a stick's lever isn't in it. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aServoTrimsAGlider(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockPos tail = p(9, 0, 6), trim = p(-5, 0, 6), stick = p(-7, 0, 6);
            Rig r = new Rig(sky, sky.glider()).out(p(9, 0, 4), p(9, 0, 8), new Angles(0, 60, 75));
            r.power(trim, 0, 0);
            r.power(stick, 0, 0);
            Glide.Point plain = sky.handsOff(r.c); // with what the servos and their redstone weigh
            AeroPanelBlockEntity panel = (AeroPanelBlockEntity) sky.level.getBlockEntity(r.at(tail));
            panel.setBearing();
            boolean up = Wires.isPlainAway(sky.level, r.at(tail));
            panel.setWires(java.util.stream.Stream.of(trim, stick).map(s -> new Wires.Wire(panel.toHere(new Wires.Spot(r.at(s), Wires.SERVO)), List.of(), up, false, false)).toList());
            FittingsBlockEntity servo = (FittingsBlockEntity) sky.level.getBlockEntity(r.at(trim));
            sky.check(sky.snapshot(r.c).held().isEmpty(), "servos that hold nothing are in the sheet: %s", sky.snapshot(r.c).held());
            servo.setHolding(true);
            r.power(trim, 15, 0);
            WireGameTests.ticks(servo, 60);
            r.power(trim, 0, 0);
            WireGameTests.ticks(servo, 60);
            record Case(int red, int blue, double up) {}
            for (Case k : List.of(new Case(0, 0, 1.5), new Case(5, 0, 4), new Case(15, 0, 7.5), new Case(0, 3, 0), new Case(0, 13, -4), new Case(0, 15, -4.8), new Case(0, 0, 1.5))) {
                r.power(stick, k.red, k.blue);
                for (int i = 0; i < 12; i++) {
                    r.tick();
                }
                double turned = r.turned(tail); // never quite 0: it comes from two crafts' poses
                sky.check(Math.abs(turned - Math.abs(k.up)) < 0.03, "%s and the trim: %.4f", k, turned);
                sky.check(Math.abs(k.up) < 1 || r.drawn(tail, 1, 0.5, 0.5).y > 0.5 == k.up > 0, "%s: its trailing edge is at %.3f", k, r.drawn(tail, 1, 0.5, 0.5).y);
                Map<BlockPos, Double> held = sky.snapshot(r.c).held();
                sky.check(held.size() == 1 && Math.abs(held.values().iterator().next()) == 3, "%s: the sheet counts %s", k, held);
            }
            sky.ready(r.c);
            double speed = sky.handsOff(r.c).speed();
            sky.check(speed < 0.95 * plain.speed(), "%.2f m/s, %.2f without", speed, plain.speed());
            sky.glides(r.c);
            sky.near("the elevator", 1.5, r.turned(tail), 0.05);
            r.wire(tail, trim, true); // crossed: nose down
            sky.check(sky.handsOff(r.c).sinkRate() > 1.05 * plain.sinkRate(), "crossed it sinks %.2f m/s, %.2f without", sky.handsOff(r.c).sinkRate(), plain.sinkRate());
        });
    }

    /** By redstone, as strong as the signal says, at its rate; the hinge holds while the craft flies and turns. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapTurnsByRedstone(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockPos flap = p(1, 0, 11), end = p(1, 0, 10);
            Rig r = new Rig(sky, sky.glider()).out(end, p(1, 0, 12), 30);
            double front = r.front(flap); // over half a block up: the wing has dihedral
            Vector3d tail = r.drawn(flap, 1, front, 0.5);
            BlockPos servo = p(-5, 0, 6);
            r.power(servo, 0, 0);
            r.wire(flap, servo, true);
            sky.set(r.c, sky.home, new Quaterniond(), new Vector3d(-14, 0, 0), new Vector3d(0.3, 0.6, 0));
            r.power(servo, 15, 0);
            for (int i = 1; i <= 20; i++) {
                sky.run();
                sky.check(Math.abs(r.turned(flap) - Math.min(30, 3 * i)) < 0.5, "after %d ticks at %.2f degrees", i, r.turned(flap));
                near(sky, "the hinge after " + i + " ticks", new Vector3d(1, front, 11.5), r.drawn(flap, 0, front, 0.5), 0.01);
            }
            sky.near("its trailing edge went down", -Math.sin(Math.toRadians(30)), r.drawn(flap, 1, front, 0.5).y - tail.y, 0.02);
            record Case(int red, int blue, double down) {}
            for (Case k : List.of(new Case(15, 11, 8), new Case(15, 15, 0), new Case(2, 7, -10), new Case(0, 15, -30))) {
                r.power(servo, k.red, k.blue);
                for (int i = 0; i < 25; i++) {
                    r.tick();
                }
                sky.check(Math.abs(Math.abs(k.down) - r.turned(flap)) < 0.05, "%s: turned by %.3f", k, r.turned(flap));
                double up = r.drawn(flap, 1, front, 0.5).y - tail.y;
                sky.check(Math.abs(up + Math.sin(Math.toRadians(k.down))) < 0.005, "%s: its trailing edge went up by %.3f", k, up);
            }
            r.wire(flap, servo, false);
            for (int i = 0; i < 25; i++) {
                r.tick();
            }
            sky.near("uncrossed", -Math.sin(Math.toRadians(30)), r.drawn(flap, 1, front, 0.5).y - tail.y, 0.02);
            ((FittingsBlockEntity) sky.level.getBlockEntity(r.at(servo))).take(5);
            for (int i = 0; i < 15; i++) {
                r.tick();
            }
            sky.check(r.turned(flap) < 0.1, "without its servo: %.2f degrees", r.turned(flap));
        });
    }

    // ---- flying ----------------------------------------------------------------------------------------------------

    /** The spin it has a tick after it was sent off level at a speed, craft axes. */
    private static Vector3d kicked(Rig r, double speed) {
        for (int i = 0; i < 3; i++) { // the first ones bring the bodies along
            r.sky.send(r.c, speed);
            ((FlightStep) WingForcesGameTests.inside(r.c, "step")).reset(); // what being sent off taught it
            r.sky.run();
        }
        return r.c.logicalPose().transformNormalInverse(r.sky.spin(r.c));
    }

    /** The same as two of {@link FlightStep}'s steps on a wing give it, the flap's weight a part of the craft's. */
    private static Vector3d worked(Rig r, LiftingSystem wing, double speed) {
        BlockPos o = r.sky.origin(r.c);
        WingFlaps.Whole body = WingFlaps.whole(r.c);
        Vector3D centre = new Vector3D(body.centre().x() - o.getX(), body.centre().y() - o.getY(), body.centre().z() - o.getZ()), v = new Vector3D(-speed, 0, 0), w = Vector3D.ZERO;
        double[][] inertia = new double[3][3];
        for (int i = 0; i < 9; i++) {
            inertia[i / 3][i % 3] = body.inertia().get(i / 3, i % 3);
        }
        Matrix3d back = new Matrix3d(body.inertia()).invert();
        Vector3D fall = new Vector3D(0, -11, 0);
        FlightStep step = new FlightStep();
        for (int k = 0; k < 2; k++) {
            FlightStep.Impulse add = step.step(wing, WingForces.dragOf(r.c), r.sky.density(r.sky.home), new Vector3D[] {Vector3D.PLUS_I, Vector3D.PLUS_J, Vector3D.PLUS_K}, centre, body.mass(),
                    inertia, v, w, null, fall, 0.025, 0);
            Vector3d dw = back.transform(new Vector3d(add.angular().getX(), add.angular().getY(), add.angular().getZ()));
            v = v.add(1 / body.mass(), add.linear()).add(0.025, fall);
            w = w.add(new Vector3D(dw.x, dw.y, dw.z));
        }
        return new Vector3d(w.getX(), w.getY(), w.getZ());
    }

    /** An aileron rolls the craft, an elevator pitches it, a rudder yaws it, each the right way and as hard as the air on the wing says. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void flapsSteerTheCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            record Case(String name, BlockPos a, BlockPos b, Vector3d way) {}
            for (Case k : List.of(new Case("left aileron down", p(1, 0, 10), p(1, 0, 12), new Vector3d(-1, 0, 0)),
                    new Case("right aileron down", p(1, 0, 0), p(1, 0, 2), new Vector3d(1, 0, 0)),
                    new Case("elevator down", p(9, 0, 4), p(9, 0, 8), new Vector3d(0, 0, 1)),
                    new Case("rudder left", p(9, 1, 6), p(9, 2, 6), new Vector3d(0, 1, 0)))) {
                Rig r = new Rig(sky, sky.glider()).out(k.a, k.b, 10).out(p(1, 0, 8), p(1, 0, 9), 10); // the second stays as it is
                r.power(p(-5, 0, 6), 15, 0);
                Vector3d straight = kicked(r, 20);
                r.wire(k.a, p(-5, 0, 6), k.way.y == 0);
                for (int i = 0; i < 10; i++) {
                    r.tick();
                }
                sky.near(k.name + ": turned", 10, r.turned(k.a), 0.03);
                Vector3d turned = kicked(r, 20).sub(straight);
                LiftingSystem flown = (LiftingSystem) WingForcesGameTests.inside(r.c, "turned");
                Vector3d right = worked(r, flown, 20).sub(worked(r, WingForces.wingOf(r.c), 20));
                sky.check(turned.dot(k.way) > 0 && (k.way.y != 0 || turned.angleCos(k.way) > 0.99), "%s turns it by %s", k.name, turned);
                CreateAerospace.LOGGER.info("[wing forces] {}: {}, expected {}", k.name, turned, right);
                near(sky, k.name, right, turned, 0.015 * right.length()); // 0.02 with the impulse about the wrong centre
                sky.drop(r.c);
                sky.run();
                sky.check(r.bodies().isEmpty(), "the body outlived its craft");
                sky.check(!WingForcesGameTests.field(WingFlaps.class, "CRAFTS", f -> (Map<?, ?>) f.get(null)).containsKey(r.c), "a craft that is gone is kept");
            }
        });
    }

    /** The flap's strips have another section, all others the one they had, however the wing is built. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void onlyTheFlapsStripsTurn(GameTestHelper helper) {
        fly(helper, sky -> {
            record Build(String name, List<BlockPos> flat, BlockPos a, BlockPos b, double hinge, double share, int boom) {}
            List<BlockPos> slotted = box(0, 1, 0, 0, 0, 7), stepped = box(0, 1, 0, 0, 0, 5), tailed = box(0, 0, 0, 0, 0, 7), gap = box(0, 1, 0, 0, 0, 4);
            slotted.addAll(box(2, 2, -1, -1, 2, 5));
            stepped.addAll(box(0, 1, 1, 1, 6, 9));
            tailed.addAll(box(2, 2, 0, 0, 0, 7));
            gap.addAll(box(0, 1, 0, 0, 6, 10));
            for (Build k : List.of(new Build("a flap a layer down", slotted, p(2, -1, 2), p(2, -1, 5), 2, 1, -2),
                    new Build("a flap that ends at a step", stepped, p(1, 0, 3), p(1, 0, 5), 1, 0.5, -1),
                    new Build("a tail right behind the wing", tailed, p(2, 0, 0), p(2, 0, 7), 2.25, 1, -1),
                    new Build("a flap beside the fuselage", gap, p(1, 0, 1), p(1, 0, 4), 1, 0.5, -1))) {
                ServerSubLevel c = sky.ready(sky.assemble(k.flat, List.of(), box(-6, 8, k.boom, k.boom, 5, 5)));
                Rig r = new Rig(sky, c).out(k.a, k.b, 15);
                r.power(p(-5, k.boom + 1, 5), 15, 0);
                r.wire(k.a, p(-5, k.boom + 1, 5), true);
                for (int i = 0; i < 10; i++) {
                    r.tick();
                }
                LiftingSystem wing = WingForces.wingOf(c), flown = (LiftingSystem) WingForcesGameTests.inside(c, "turned");
                int turned = 0;
                for (int i = 0; i < wing.size(); i++) {
                    Strip s = wing.strip(i);
                    Vector3D te = s.trailingEdge();
                    boolean flap = te.getX() > k.a.getX() + 0.5 && te.getX() < k.a.getX() + 1.5 && te.getZ() > k.a.getZ() && te.getZ() < k.b.getZ() + 1
                            && Math.abs(te.getY() - k.a.getY() - 0.5) < 0.3;
                    sky.check(flap == (flown.strip(i).section() != s.section()), "%s: the strip that ends at %s", k.name, te);
                    double due = s.section().flapped(k.share, Math.toRadians(15)).lift(0), got = flown.strip(i).section().lift(0);
                    sky.check(!flap || Math.abs(got - due) < 0.01 * due, "%s: it lifts %.3f at no angle, not %.3f", k.name, got, due);
                    turned += flap ? 1 : 0;
                }
                sky.check(turned == 8 * (k.b.getZ() - k.a.getZ() + 1), "%s: %d strips", k.name, turned);
                Vector3d still = r.drawn(k.a, k.hinge - k.a.getX(), 0.5, 0.5);
                near(sky, k.name + ": its hinge", new Vector3d(k.hinge, k.a.getY() + 0.5, k.a.getZ() + 0.5), still, 0.01);
                double by = worked(r, flown, 15).distance(worked(r, wing, 15));
                sky.check(Double.isFinite(by) && by > 0, "%s: turned by %s", k.name, by);
                sky.drop(c);
            }
        });
    }

    /** Turned as far as they go, an elevator and a rudder reach into each other: on a craft of 2 kpg a push between them would show. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void anElevatorAndARudderMayCross(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockPos elevator = p(1, 0, 3), rudder = p(1, 1, 3), servo = p(0, 1, 6);
            Rig r = new Rig(sky, sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 6), box(1, 1, 1, 2, 3, 3), List.of())))
                    .out(p(1, 0, 2), p(1, 0, 4), 45).out(rudder, p(1, 2, 3), 45);
            r.power(servo, 15, 0);
            r.wire(elevator, servo, false);
            r.wire(rudder, servo, false);
            for (int i = 1; i <= 25; i++) {
                sky.set(r.c, sky.home, new Quaterniond(), new Vector3d(), new Vector3d());
                sky.run();
                sky.check(sky.spin(r.c).length() < 0.5, "after %d ticks they throw the craft: %s", i, sky.spin(r.c));
            }
            for (BlockPos f : List.of(elevator, rudder)) {
                sky.near("turned", 45, r.turned(f), 1e-4);
            }
        });
    }

    /** A wing on a bearing passes through the flap of the craft that holds it, and so does its own flap, until it has come off. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aPartOnABearingPassesThroughAFlap(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = WingForcesGameTests.withBearing(sky, box(0, 1, 0, 0, 0, 8), box(-8, 9, -1, -1, 4, 4), HOME.offset(1, 0, 9), Direction.SOUTH, box(0, 1, 0, 0, 10, 11), true);
            Rig r = new Rig(sky, sky.ready(c));
            BlockPos wing = sky.panels(c).stream().map(WingPanels.Panel::rel).min(Comparator.naturalOrder()).orElseThrow(), flap = wing.offset(1, 0, 6);
            r.out(wing.offset(1, 0, 5), wing.offset(1, 0, 8), 30);
            ServerSubLevel outer = sky.ready(WingForcesGameTests.out(sky, c));
            List<BlockPos> rows = sky.panels(outer).stream().map(q -> q.rel().offset(sky.origin(outer))).toList(); // from the nose back
            String refused = hinge(sky, outer, rows.get(2).subtract(sky.origin(outer)), rows.get(3).subtract(sky.origin(outer)), new Angles(0, 300, 300));
            sky.check(refused == null, "refused: %s", refused);
            sky.run();
            sky.run();
            for (String way : List.of("wing", "flap", "off")) { // which of the outer wing's rows comes down on the flap; off its bearing
                if (way.equals("off")) {
                    sky.level.setBlock(WingForcesGameTests.bearing(c).getBlockPos(), Blocks.AIR.defaultBlockState(), 2);
                    sky.run();
                }
                sky.set(c, sky.home, new Quaterniond(), new Vector3d(), new Vector3d());
                sky.run();
                // upright, so that the air hardly slows it, thrown down at the flap from half a block over it; beside the wing it hangs on
                Vector3d at = r.body(flap).logicalPose().transformPosition(JOMLConversion.toJOML(r.skin(flap).getBlockPos().getCenter())).add(0.5, 1.6, 0);
                sky.set(outer, at, new Quaterniond().rotateY(way.equals("flap") ? Math.PI : 0).rotateX(Math.PI / 2), sky.velocity(c).add(0, -5, 0), new Vector3d());
                for (int i = 0; i < 6; i++) {
                    sky.run();
                }
                double down = sky.velocity(c).y - sky.velocity(outer).y;
                CreateAerospace.LOGGER.info("[wing forces] onto a flap, {}: goes on down at {} m/s", way, down);
                sky.check(!way.equals("off") == down > 3, "%s: goes on down at %.2f m/s", way, down);
            }
        });
    }

    /** Two panels deep, on a craft that flies the other way: a flap turns about its own front edge, a tail about a quarter of its whole chord. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aDeepFlapTurnsAboutItsFront(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 2, 0, 0, 0, 7);
            flat.addAll(box(-6, -5, 0, 0, 2, 5));
            Rig r = new Rig(sky, sky.ready(sky.assemble(flat, List.of(), box(-7, 8, -1, -1, 4, 4))));
            WingDiagramEntity sheet = sky.hang(r.at(2, 0, 7), 0, UUID.randomUUID());
            sky.turn(r.c, sheet, 2, Direction.WEST);
            sky.ready(r.c);
            r.out(p(0, 0, 2), p(1, 0, 4), 30).out(p(-6, 0, 2), p(-5, 0, 5), 30);
            r.power(p(5, 0, 4), 15, 0);
            r.wire(p(0, 0, 3), p(5, 0, 4), true);
            r.wire(p(-5, 0, 3), p(5, 0, 4), true);
            for (int i = 0; i < 12; i++) {
                r.tick();
            }
            near(sky, "the flap's front edge", new Vector3d(2, 0.5, 3.5), r.drawn(p(1, 0, 3), 1, 0.5, 0.5), 0.01);
            near(sky, "its trailing edge", new Vector3d(2 - 2 * Math.cos(Math.toRadians(30)), -0.5, 3.5), r.drawn(p(0, 0, 3), 0, 0.5, 0.5), 0.01);
            near(sky, "the tail's quarter chord", new Vector3d(-4.5, 0.5, 3.5), r.drawn(p(-5, 0, 3), 0.5, 0.5, 0.5), 0.01);
            near(sky, "its trailing edge", new Vector3d(-4.5 - 1.5 * Math.cos(Math.toRadians(30)), -0.25, 3.5), r.drawn(p(-6, 0, 3), 0, 0.5, 0.5), 0.01);
            sheet.discard();
            sky.drop(r.c);
            flat = box(0, 1, 0, 0, 0, 7); // and one that flies the usual way
            flat.addAll(box(6, 7, 0, 0, 2, 5));
            Rig usual = new Rig(sky, sky.ready(sky.assemble(flat, List.of(), box(-7, 8, -1, -1, 4, 4)))).out(p(6, 0, 2), p(7, 0, 5), 30);
            usual.power(p(-5, 0, 4), 15, 0);
            usual.wire(p(6, 0, 3), p(-5, 0, 4), true);
            for (int i = 0; i < 12; i++) {
                usual.tick();
            }
            near(sky, "the usual tail's quarter chord", new Vector3d(6.5, 0.5, 3.5), usual.drawn(p(6, 0, 3), 0.5, 0.5, 0.5), 0.01);
        });
    }

    /** Weight behind: a light craft with a large tail that turns as one, fast, hit from below. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aLightCraftIsntShakenByItsTail(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 8);
            flat.addAll(box(7, 7, 0, 0, 2, 6));
            Rig r = new Rig(sky, sky.ready(sky.assemble(flat, List.of(), box(-3, 6, -1, -1, 4, 4)))).out(p(7, 0, 2), p(7, 0, 6), 20);
            kicked(r, 60);
            sky.system.getPipeline().addLinearAndAngularVelocity(r.c, new Vector3d(), new Vector3d(0, 0, 2));
            double most = 0;
            for (int i = 0; i < 40; i++) {
                sky.run();
                double pitch = Math.abs(sky.spin(r.c).z);
                most = i < 20 ? 0 : Math.max(most, pitch);
                near(sky, "the tail after " + i + " ticks", new Vector3d(7.5, 0.5, 4.5), r.drawn(p(7, 0, 4), 0.5, 0.5, 0.5), 0.05);
            }
            sky.check(most < 1.5, "it still pitches at %.2f rad/s", most);
        });
    }

    // ---- standing ---------------------------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapOnAParkedCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            BlockPos flap = p(9, 0, 4);
            ServerSubLevel before = sky.assemble(box(0, 0, 0, 0, 0, 0), List.of(), box(1, 7, 0, 7, 0, 7));
            sky.set(before, new Vector3d(sky.home).add(0, 60, 0), new Quaterniond(), new Vector3d(), new Vector3d());
            Rig r = new Rig(sky, sky.glider());
            BlockPos place = before.getPlot().getCenterBlock();
            sky.drop(before, false); // the flap gets its plot: nothing of the rock that stood there a moment ago may hang on it
            r.out(flap, p(9, 0, 8), 40);
            BlockPos servo = p(-5, 0, 6);
            r.power(servo, 15, 0);
            sky.check(r.body(flap).getPlot().getCenterBlock().equals(place), "the flap got another plot");
            for (int i = 0; i < 300; i++) {
                sky.run();
            }
            Vector3d at = new Vector3d(r.c.logicalPose().position());
            for (int i = 0; i < 100; i++) {
                sky.run();
            }
            sky.check(at.equals(r.c.logicalPose().position()), "crept from %s to %s", at, r.c.logicalPose().position());
            sky.system.getPipeline().applyLinearAndAngularImpulse(r.c, new Vector3d(0, 14, 0), new Vector3d(), false); // lost on one that sleeps
            sky.check(sky.velocity(r.c).length() < 0.5, "its flap keeps it awake: %s", sky.velocity(r.c));
            for (int due : new int[] {40, -40, 0}) { // in still air nothing but the flap itself wakes the two
                if (due != 0) {
                    r.wire(flap, servo, due < 0);
                } else {
                    sky.at(r.c, flap).setWires(List.of());
                }
                for (int i = 0; i < 40; i++) {
                    sky.run();
                }
                sky.check(Math.abs(r.turned(flap) - Math.abs(due)) < 0.5, "it slept on: %.2f degrees, not %d", r.turned(flap), due);
                // one of the two ways would push the rock into the ground
                sky.check(at.distance(r.c.logicalPose().position()) < 0.05, "at %d degrees it was pushed from %s to %s", due, at, r.c.logicalPose().position());
            }
            // in the wind the flap's force on it changes at once, though nothing moves
            WingForcesGameTests.blow(sky, x -> new Vector3d(5, 0, 0));
            for (int i = 0; i < 100; i++) {
                sky.run();
            }
            Object held = WingForcesGameTests.inside(r.c, "held");
            sky.check(held != null, "it isn't at rest in the wind");
            Vector3d nose = r.c.logicalPose().transformPosition(JOMLConversion.toJOML(r.at(-1, -1, 6).getCenter()), new Vector3d());
            r.wire(flap, servo, false);
            for (int i = 0; i < 20; i++) {
                Object wing = WingForcesGameTests.inside(r.c, "turned");
                sky.run();
                sky.check(i > 12 || WingForcesGameTests.inside(r.c, "turned") != wing, "tick %d: the air still feels it as it was", i);
            }
            sky.near("turned", 40, r.turned(flap), 0.02);
            sky.check(WingForcesGameTests.inside(r.c, "held") != held, "the wind pushes it as before");
            Vector3d now = r.c.logicalPose().transformPosition(JOMLConversion.toJOML(r.at(-1, -1, 6).getCenter()), new Vector3d());
            sky.check(now.distance(nose) < 0.05, "it jumped from %s to %s, %s", nose, now, r.c.logicalPose().orientation());
        });
    }

    // ---- taken apart, broken, saved -----------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aCraftTakenApartHasAllItsPanels(GameTestHelper helper) {
        fly(helper, sky -> {
            for (Rotation turn : List.of(Rotation.NONE, Rotation.CLOCKWISE_90)) {
                Rig r = new Rig(sky, sky.glider());
                BlockPos last = r.at(9, 0, 8); // Sable takes it after everything that weighs something
                FakePlayer player = player(sky, GameType.SURVIVAL, last.above(2));
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.OAK_PLANKS));
                player.gameMode.useItemOn(player, sky.level, player.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(last), Direction.UP, last, false));
                sky.check(player.getMainHandItem().isEmpty(), "no planks on the panel");
                r.out(p(1, 0, 10), p(1, 0, 12), 30).out(p(9, 0, 4), p(9, 0, 8), 30);
                Set<Integer> there = new HashSet<>();
                sky.level.getAllEntities().forEach(e -> there.add(e.getId()));
                int panels = sky.panels(r.c).size();
                AeroPanelData shape = sky.at(r.c, p(1, 0, 11)).getData();
                SimAssemblyHelper.disassembleSubLevel(sky.level, r.c, r.at(0, 0, 0), HOME, turn, false);
                sky.run();
                sky.run();
                sky.check(r.bodies().isEmpty(), "%d bodies left", r.bodies().size());
                List<WingPanels.Panel> down = WingPanels.gather(sky.level, HOME).panels();
                sky.check(down.size() == panels, "%d panels of %d", down.size(), panels);
                for (WingPanels.Panel p : down) {
                    sky.check(partAt(sky, HOME.offset(p.rel())) == Part.HOME, "the panel at %s is %s", p.rel(), partAt(sky, HOME.offset(p.rel())));
                }
                sky.check(down.stream().anyMatch(p -> p.data().equals(shape)), "the aileron's shape is lost");
                sky.level.getAllEntities().forEach(e -> sky.check(!(e instanceof ItemEntity i) || there.contains(e.getId()), "%s: dropped %s", turn, e));
                BlockPos.betweenClosed(HOME.offset(-14, -2, -14), HOME.offset(14, 3, 14)).forEach(p -> sky.level.setBlock(p, Blocks.AIR.defaultBlockState(), 2));
            }
        });
    }

    /** The outer wing comes off, half of the flap on it, with a chest: nothing is lost, and both halves have whole panels. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aPieceBrokenOffTakesItsPanels(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 8), p(1, 0, 11), 30);
            sky.level.setBlock(r.at(0, 1, 12), Blocks.CHEST.defaultBlockState(), 3);
            ((ChestBlockEntity) sky.level.getBlockEntity(r.at(0, 1, 12))).setItem(3, new ItemStack(Items.DIAMOND, 7));
            sky.run();
            List<BlockPos> piece = new ArrayList<>(sky.columns(r.c, 10, 12));
            piece.add(p(0, 1, 12));
            ServerSubLevel off = sky.take(r.c, piece);
            sky.check(r.bodies().isEmpty(), "the body stays in the way of the panels that left");
            sky.run();
            sky.run();
            r.home("the piece gone", p(1, 0, 8), p(1, 0, 9));
            sky.check(!off.isRemoved(), "the piece went");
            int found = 0;
            for (BlockPos p : BlockPos.betweenClosed(sky.origin(off).offset(-4, -4, -4), sky.origin(off).offset(4, 4, 4))) {
                Part part = partAt(sky, p);
                sky.check(part == null || part == Part.HOME, "a panel of the piece is %s", part);
                found += part != null ? 1 : sky.level.getBlockEntity(p) instanceof ChestBlockEntity chest && chest.getItem(3).getCount() == 7 ? 100 : 0;
            }
            sky.check(found == 106, "panels and chest: %d", found);
        });
    }

    /** What breaks off in the very tick the flap comes in gets its body's place: it lies on the ground like anything else. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aPieceInTheBodysPlaceIsSolid(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 12);
            flat.addAll(box(9, 9, 0, 0, 6, 11));
            Rig r = new Rig(sky, sky.ready(sky.assemble(flat, List.of(), box(-8, 9, -1, -1, 6, 6)))).out(p(9, 0, 7), p(9, 0, 11), 20);
            BlockPos place = r.body(p(9, 0, 9)).getPlot().getCenterBlock();
            sky.level.destroyBlock(r.at(9, 0, 7), false);
            sky.run();
            ServerSubLevel off = sky.container.getAllSubLevels().stream().filter(s -> s != r.c && !s.isRemoved()).findFirst().orElse(null);
            sky.check(off != null && !WingFlaps.isFlap(off) && off.getPlot().getCenterBlock().equals(place), "no piece, or at another place: %s", off);
            for (int i = 0; i < 100; i++) {
                sky.run();
            }
            sky.check(off.logicalPose().position().y() > HOME.getY() - 6, "it fell through the ground: %s", off.logicalPose().position());
        });
    }

    static FakePlayer player(Sky sky, GameType mode, BlockPos at) {
        FakePlayer player = FakePlayerFactory.get(sky.level, new GameProfile(UUID.randomUUID(), "flapper"));
        player.setGameMode(mode);
        player.setPos(Vec3.atCenterOf(at));
        return player;
    }

    /** A click on the copy is one on the panel, breaking it breaks that; it drops what one panel drops. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapIsBuiltOnAndBroken(GameTestHelper helper) {
        fly(helper, sky -> {
            for (GameType mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
                BlockPos m = p(1, 0, 11);
                Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 30);
                BlockPos skin = r.skin(m).getBlockPos();
                FakePlayer player = player(sky, mode, skin.above(2));
                ItemStack planks = new ItemStack(Blocks.OAK_PLANKS, 5);
                player.setItemInHand(InteractionHand.MAIN_HAND, planks);
                player.gameMode.useItemOn(player, sky.level, planks, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(skin), Direction.UP, skin, false));
                sky.run();
                sky.check(sky.at(r.c, m).getMaterial().is(Blocks.OAK_PLANKS) && r.skin(m).getMaterial().is(Blocks.OAK_PLANKS),
                        "%s: the panel is of %s, its copy of %s", mode, sky.at(r.c, m).getMaterial(), r.skin(m).getMaterial());
                sky.check(planks.getCount() == (mode == GameType.CREATIVE ? 5 : 4), "%s: %d planks left", mode, planks.getCount());
                planks.setCount(5);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.STONE));
                player.gameMode.useItemOn(player, sky.level, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(skin), Direction.UP, skin, false));
                sky.check(sky.level.getBlockState(skin.above()).isAir() && sky.level.getBlockState(r.at(m).above()).isAir(), "%s: a stone stands on the flap", mode);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                Set<Integer> there = new HashSet<>(); // other tests'
                sky.level.getAllEntities().forEach(e -> there.add(e.getId()));
                if (mode == GameType.CREATIVE) { // a wrench of another mod, which Create sees to before other listeners
                    r.out(p(9, 0, 4), p(9, 0, 8), 30);
                    BlockPos tail = r.skin(p(9, 0, 6)).getBlockPos();
                    player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                    player.setShiftKeyDown(true);
                    player.gameMode.useItemOn(player, sky.level, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(tail), Direction.UP, tail, false));
                    player.setShiftKeyDown(false);
                    player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    sky.check(sky.level.getBlockState(r.at(9, 0, 6)).isAir(), "the wrench does nothing");
                }
                player.gameMode.destroyBlock(skin);
                sky.check(sky.level.getBlockState(r.at(m)).isAir(), "%s: the panel is still there", mode);
                sky.run();
                r.home(mode + ", broken", p(1, 0, 10), p(1, 0, 12));
                List<ItemEntity> items = new ArrayList<>();
                sky.level.getAllEntities().forEach(e -> {
                    if (e instanceof ItemEntity i && !there.contains(e.getId())) {
                        items.add(i);
                    }
                });
                int panels = items.stream().filter(i -> i.getItem().is(AerospaceRegistry.AERO_PANEL.get().asItem())).mapToInt(i -> i.getItem().getCount()).sum();
                int wood = items.stream().filter(i -> i.getItem().is(Items.OAK_PLANKS)).mapToInt(i -> i.getItem().getCount()).sum();
                int due = mode == GameType.CREATIVE ? 0 : 1;
                sky.check(panels == due && wood == due, "%s: dropped %d panels and %d planks", mode, panels, wood);
                items.forEach(ItemEntity::discard);
                sky.drop(r.c);
            }
        });
    }

    /** A shell that hits the copy breaks the panel; what got onto the body in spite of all is dropped, not lost. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapIsShotAndLoaded(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 30);
            Set<Integer> there = new HashSet<>();
            sky.level.getAllEntities().forEach(e -> there.add(e.getId()));
            BlockPos on = r.skin(p(1, 0, 10)).getBlockPos().above();
            sky.level.setBlock(on, Blocks.CHEST.defaultBlockState(), 3);
            ((ChestBlockEntity) sky.level.getBlockEntity(on)).setItem(3, new ItemStack(Items.DIAMOND, 7));
            sky.level.destroyBlock(r.skin(p(1, 0, 11)).getBlockPos(), true);
            sky.check(sky.level.getBlockState(r.at(1, 0, 11)).isAir(), "the panel is still there");
            sky.run();
            r.home("shot", p(1, 0, 10), p(1, 0, 12));
            int panels = 0, diamonds = 0;
            for (Entity e : Lists.newArrayList(sky.level.getAllEntities())) { // a copy: one discarded on the way can hide the next
                if (e instanceof ItemEntity i && !there.contains(e.getId())) {
                    panels += i.getItem().is(AerospaceRegistry.AERO_PANEL.get().asItem()) ? i.getItem().getCount() : 0;
                    diamonds += i.getItem().is(Items.DIAMOND) ? i.getItem().getCount() : 0;
                    i.discard();
                }
            }
            sky.check(panels == 1 && diamonds == 7, "dropped %d panels and %d diamonds", panels, diamonds);
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapIsThereAfterLoading(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockPos flap = p(1, 0, 11);
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 30).out(p(9, 0, 4), p(9, 0, 8), 30);
            r.power(p(-5, 0, 6), 15, 0);
            r.wire(flap, p(-5, 0, 6), true);
            r.wire(p(9, 0, 6), p(-5, 0, 6), false);
            for (int i = 0; i < 12; i++) {
                sky.tick(r.c);
            }
            AeroPanelBlockEntity skin = r.skin(flap);
            sky.check(!skin.saveWithoutMetadata(sky.level.registryAccess()).contains("Master") && skin.getUpdateTag(sky.level.registryAccess()).contains("Master"),
                    "whose copy it is is for the clients, not for the save");
            sky.near("the tail", 30, r.turned(p(9, 0, 6)), 0.01);
            CompoundTag craft = SubLevelSerializer.toData(r.c, List.of()).fullTag().copy(), body = SubLevelSerializer.toData(r.body(flap), List.of()).fullTag().copy();
            for (boolean lost : new boolean[] {false, true}) { // the second time what says of the flap is gone
                List.copyOf(sky.container.getAllSubLevels()).forEach(s -> {
                    if (!s.isRemoved()) {
                        sky.container.removeSubLevel(s, SubLevelRemovalReason.REMOVED);
                    }
                });
                sky.run();
                ServerSubLevel old = SubLevelSerializer.fullyLoad(sky.level, SubLevelSerializer.fromData(body));
                Rig back = new Rig(sky, SubLevelSerializer.fullyLoad(sky.level, SubLevelSerializer.fromData(craft)));
                FakePlayer player = player(sky, GameType.SURVIVAL, HOME); // who left the world standing on the flap
                List<Object> sent = new ArrayList<>();
                new ServerGamePacketListenerImpl(sky.level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
                    @Override
                    public void send(Packet<?> packet) {
                        sent.add(packet instanceof ClientboundCustomPayloadPacket p ? p.payload() : packet);
                    }
                };
                Vector3d on = old.logicalPose().transformPosition(JOMLConversion.toJOML(old.getPlot().getCenterBlock().getCenter())), feet = back.c.logicalPose().transformPositionInverse(new Vector3d(on));
                player.setPos(on.x, on.y, on.z);
                if (lost) { // already let go by the server
                    sky.panels(back.c).forEach(p -> sky.at(back.c, p.rel()).setData(p.data().withHinge(null)));
                    ((EntityMovementExtension) player).sable$setTrackingSubLevel(old);
                } else {
                    ((PlayerFreezeExtension) player).sable$freezeTo(old.getUniqueId(), new Vector3d());
                }
                sky.level.players().add(player);
                sky.run();
                sky.run();
                sky.level.players().remove(player);
                sky.check(old.isRemoved(), "the body that was saved is still there");
                sky.check(back.c.getUniqueId().equals(((PlayerFreezeExtension) player).sable$getFrozenToSubLevel()), "the player waits for a body that is gone");
                near(sky, "the player's place", feet, ((PlayerFreezeExtension) player).sable$getFrozenToSubLevelAnchor(), 1e-6);
                sky.check(sent.stream().anyMatch(s -> s instanceof ClientboundFreezePlayerPacket f && f.subLevelID().equals(back.c.getUniqueId())), "the client isn't told: %s", sent);
                if (lost) {
                    back.home("its flap forgotten", p(1, 0, 10), flap, p(1, 0, 12), p(9, 0, 4), p(9, 0, 8));
                } else {
                    sky.check(back.bodies().size() == 2, "%d bodies", back.bodies().size());
                    sky.near("loaded, turned", 30, back.turned(flap), 0.01);
                    BlockPos tail = p(9, 0, 6);
                    double front = back.front(tail);
                    sky.near("loaded, the tail turned", 30, back.turned(tail), 0.01);
                    near(sky, "the tail's quarter chord", new Vector3d(9.25, front, 6.5), back.drawn(tail, 0.25, front, 0.5), 0.01);
                    near(sky, "the tail's trailing edge", new Vector3d(9.25 + 0.75 * Math.cos(Math.toRadians(30)), front + 0.75 * 0.5, 6.5), back.drawn(tail, 1, front, 0.5), 0.01);
                    back.hinge(tail, tail, null); // whose body may have the plot the saved one is to go to
                    back.hinge(flap, flap, null); // the saved body comes later, its craft there but not its flap
                    sky.run();
                    sky.run();
                    old = SubLevelSerializer.fullyLoad(sky.level, SubLevelSerializer.fromData(body));
                    sky.run();
                    sky.check(old.isRemoved(), "a body no flap has is still there");
                }
            }
        });
    }

    /** Whatever becomes of a body, the next tick has one at its place. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aLostBodyIsMadeAnew(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockPos flap = p(1, 0, 11);
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 30);
            Vector3d at = new Vector3d(1.5, 0.5, 11.5);
            List<Runnable> blows = List.of(() -> sky.container.removeSubLevel(r.body(flap), SubLevelRemovalReason.REMOVED),
                    () -> r.body(flap).markRemoved(),
                    () -> sky.level.setBlock(r.skin(p(1, 0, 12)).getBlockPos(), Blocks.AIR.defaultBlockState(), 2 | 64), // moved off, not broken
                    () -> sky.system.getPipeline().teleport(r.c, new Vector3d(sky.home).add(30, 5, 30), new Quaterniond().rotateY(2)),
                    () -> sky.system.getPipeline().teleport(r.body(flap), new Vector3d(sky.home).add(0, 9, 0), new Quaterniond().rotateX(1)));
            for (int i = 0; i < blows.size(); i++) {
                blows.get(i).run();
                sky.run();
                sky.run();
                sky.check(r.bodies().size() == 1, "blow %d: %d bodies", i, r.bodies().size());
                near(sky, "blow " + i, at, r.drawn(flap, 0.5, 0.5, 0.5), 0.02);
                sky.check(r.part(flap) == Part.OUT, "blow %d: it came in", i);
            }
        });
    }

    /** Something wrong with a flap costs the craft that flap, not the game. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFaultTakesTheFlapIn(GameTestHelper helper) {
        fly(helper, sky -> {
            for (String broken : List.of("jointed", "cells")) { // the first is asked for in every physics step, the second in every tick too
                Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 30);
                Object k = WingForcesGameTests.field(WingFlaps.class, "CRAFTS", f -> ((Map<?, ?>) f.get(null)).get(r.c));
                List<?> flaps = WingForcesGameTests.field(WingFlaps.class, "flaps", f -> (List<?>) f.get(k));
                Object flap = flaps.getFirst();
                WingForcesGameTests.field(flap.getClass(), broken, f -> {
                    f.set(flap, null);
                    return null;
                });
                for (int i = 0; i < 45; i++) { // nor is it tried again every second
                    r.tick();
                    sky.check(i < 3 || flaps.isEmpty() && r.bodies().isEmpty(), "without its %s the flap stays, tick %d", broken, i);
                }
                if (broken.equals("jointed")) {
                    r.home("after a fault", p(1, 0, 10), p(1, 0, 11), p(1, 0, 12));
                }
                sky.level.destroyBlock(r.at(1, 0, 0), false); // a panel elsewhere: it is looked at anew
                for (int i = 0; i < 30; i++) {
                    r.tick();
                }
                sky.check(r.body(p(1, 0, 11)) != null, "without its %s once, it never goes out again", broken);
                sky.drop(r.c);
            }
        });
    }

    // ---- edits ---------------------------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void editsReachTheFlapAndUndo(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockPos flap = p(1, 0, 11);
            Rig r = new Rig(sky, sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 12), List.of(), box(-8, 9, -1, -1, 6, 6))));
            AeroPanelHistory history = AeroPanelHistory.of(UUID.randomUUID());
            AeroPanelData plain = sky.at(r.c, flap).getData();
            history.record(sky.level.dimension(), 1, AeroPanelEdits.apply(sky.level,
                    List.of(new AeroPanelEdits.SetHeight(r.at(flap), 4, 4, AeroPanelEdits.Surface.UPPER, false, 0.7))).changes());
            AeroPanelData first = sky.at(r.c, flap).getData();
            r.out(p(1, 0, 10), p(1, 0, 12), 30);
            ServerSubLevel body = r.body(flap);
            sky.check(!first.isShapedAs(plain) && r.skin(flap).getData().equals(sky.at(r.c, flap).getData()), "the copy isn't shaped as its panel");
            for (int j = 0; j <= 8; j += 8) {
                AeroPanelEdits.apply(sky.level, List.of(new AeroPanelEdits.SetHeight(r.at(flap), 0, j, AeroPanelEdits.Surface.UPPER, true, 0.9)));
            }
            sky.run();
            sky.check(r.body(flap) == body && r.skin(flap).getData().equals(sky.at(r.c, flap).getData()), "the edit doesn't show on the flap");
            AeroPanelEdits.apply(sky.level, List.of(new AeroPanelEdits.ClearPanel(r.at(flap))));
            sky.run();
            sky.check(r.skin(flap).getData().equals(sky.at(r.c, flap).getData()), "the edit taken back doesn't show on the flap");
            AeroPanelEdits.apply(sky.level, List.of(new AeroPanelEdits.SetHeight(r.at(flap), 4, 4, AeroPanelEdits.Surface.UPPER, false, 0.7)));
            if (sky.at(r.c, flap).getData().isShapedAs(first)) {
                sky.check(history.undo(sky.level.getServer()).restored() == 1 && sky.at(r.c, flap).getData().isShapedAs(plain), "a step from before it went out isn't undone");
            } else {
                sky.check(false, "the test's edits don't lead back: %s", sky.at(r.c, flap).getData());
            }
            for (int z = 10; z <= 12; z++) { // the front edge up: the hinge goes with it
                for (int j = 0; j <= 8; j++) {
                    AeroPanelEdits.apply(sky.level, List.of(new AeroPanelEdits.SetHeight(r.at(1, 0, z), 0, j, AeroPanelEdits.Surface.UPPER, true, 0.9)));
                }
            }
            r.power(p(-5, 0, 6), 15, 0);
            r.wire(flap, p(-5, 0, 6), true);
            for (int i = 0; i < 12; i++) {
                r.tick();
            }
            double front = r.front(flap);
            sky.check(front > 0.7 && Math.abs(r.turned(flap) - 30) < 0.5, "front edge at %.2f, turned %.1f degrees", front, r.turned(flap));
            near(sky, "the hinge at the edge as it is now", new Vector3d(1, front, 11.5), r.drawn(flap, 0, front, 0.5), 0.01);
        });
    }

    /** Panels said to be out or copies by something else than a flap (a schematic, a command) are what they can be. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void copiesWithoutAFlapGo(GameTestHelper helper) {
        fly(helper, sky -> {
            BlockState panel = WingForcesGameTests.panel(Direction.UP);
            sky.level.setBlock(HOME, panel.setValue(AeroPanelBlock.PART, Part.OUT), 3);
            sky.level.setBlock(HOME.east(), panel.setValue(AeroPanelBlock.PART, Part.SKIN), 3);
            sky.check(partAt(sky, HOME) == Part.HOME, "a panel out of nothing: %s", partAt(sky, HOME));
            sky.level.setBlock(HOME, panel.setValue(AeroPanelBlock.PART, Part.OUT), 3); // over one that is there
            sky.check(partAt(sky, HOME) == Part.HOME, "printed over: %s", partAt(sky, HOME));
            sky.run();
            sky.check(sky.level.getBlockState(HOME.east()).isAir(), "a copy stands: %s", sky.level.getBlockState(HOME.east()));
            sky.level.setBlock(HOME, Blocks.AIR.defaultBlockState(), 3);
            // a flap's body taken along by something: its copies become no panels
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 30);
            sky.level.setBlock(r.at(1, 0, 11), sky.level.getBlockState(r.at(1, 0, 11)).setValue(BlockStateProperties.WATERLOGGED, true), 3);
            sky.check(r.part(p(1, 0, 11)) == Part.OUT, "water brings it in");
            BlockPos skin = r.skin(p(1, 0, 11)).getBlockPos();
            ServerSubLevel off = SubLevelAssemblyHelper.assembleBlocks(sky.level, skin, List.of(skin), BoundingBox3i.from(List.of(skin)));
            sky.run();
            sky.run();
            sky.check(off.isRemoved() && r.bodies().size() == 1, "a copy flies off by itself; %d bodies", r.bodies().size());
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void theSheetCountsTheFlap(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider());
            WingDiagramEntity sheet = sky.hang(r.c, 0);
            FakePlayer[] by = {player(sky, GameType.SURVIVAL, sheet.getPos()), player(sky, GameType.SURVIVAL, sheet.getPos())};
            WingDiagramNetwork.CraftInfo before = WingDiagramNetwork.handleCraftRequest(by[0], new WingDiagramNetwork.CraftRequest(sheet.getId()));
            r.out(p(9, 0, 4), p(9, 0, 8), 30);
            WingDiagramNetwork.CraftInfo after = WingDiagramNetwork.handleCraftRequest(by[1], new WingDiagramNetwork.CraftRequest(sheet.getId()));
            sky.check(before != null && after != null && before.mass() > 1, "no answer");
            sky.near("mass", before.mass(), after.mass(), 1e-6);
            sky.check(Math.abs(before.comX() - after.comX()) < 1e-5 && Math.abs(before.comY() - after.comY()) < 1e-5 && Math.abs(before.comZ() - after.comZ()) < 1e-5,
                    "centre of mass: %s, %s", before, after);
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void whatCantBeAFlap(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider());
            Angles far = new Angles(0, 200, 200);
            record Case(String why, BlockPos a, BlockPos b) {}
            for (Case k : List.of(new Case("in one plane", p(1, 0, 0), p(1, 0, 40)), new Case("goes on behind", p(0, 0, 0), p(0, 0, 2)),
                    new Case("in one plane", p(1, 0, 11), p(1, 0, 13)), new Case("in one plane", p(9, 0, 6), p(9, 2, 6)), new Case("must be a panel", p(0, -1, 6), p(1, 0, 6)),
                    new Case("in one plane", p(1, 0, 6), p(0, -1, 6)), new Case("at most", p(1, 0, 0), p(9, 2, 8)), new Case("at most", p(1, 0, 0), p(1, 0, 64)),
                    new Case("at most", p(Integer.MIN_VALUE, 0, 0), p(Integer.MAX_VALUE, 0, 12)), new Case("at most", p(-200, 0, -200), p(200, 0, 200)))) {
                String refused = r.hinge(k.a, k.b, far);
                sky.check(refused != null && refused.contains(k.why), "%s: %s", k.why, refused);
            }
            sky.check(r.hinges().isEmpty(), "refused, but set: %s", r.hinges());
            // set, but not to go out now
            WingDiagramEntity sheet = sky.hang(r.at(1, 0, 3), 0, UUID.randomUUID());
            sky.check(r.hinge(p(1, 0, 2), p(1, 0, 4), far) == null, "refused under a sheet");
            for (int i = 0; i < 25; i++) {
                r.tick();
            }
            r.home("with a sheet on it", p(1, 0, 2), p(1, 0, 4));
            sheet.discard();
            for (int i = 0; i < 25; i++) {
                r.tick();
            }
            sky.check(r.body(p(1, 0, 3)) != null, "the sheet gone, it stays in");
            sky.level.tickRateManager().setFrozen(true);
            sky.level.tickRateManager().tick();
            r.hinge(p(1, 0, 5), p(1, 0, 6), far);
            sky.run();
            sky.run();
            sky.check(r.bodies().size() == 1, "one went out with the game frozen");
            sky.level.tickRateManager().setFrozen(false);
            sky.level.tickRateManager().tick();
            sky.run();
            sky.run();
            sky.check(r.bodies().size() == 2, "the game goes on, but %d bodies", r.bodies().size());
            AeroPanelBlockEntity newer = sky.at(r.c, p(1, 0, 11));
            CompoundTag shape = newer.saveWithoutMetadata(sky.level.registryAccess());
            for (String key : shape.getAllKeys()) {
                if (shape.get(key) instanceof CompoundTag t && t.contains("Version")) {
                    t.putInt("Version", 99);
                }
            }
            newer.loadWithComponents(shape, sky.level.registryAccess());
            String unknown = r.hinge(p(1, 0, 10), p(1, 0, 12), far);
            sky.check(newer.hasKeptData() && unknown != null && unknown.contains("in one plane"), "of a newer version: %s", unknown);
            sky.drop(r.c);
            // too heavy for the rest, until that weighs more
            record Weight(String name, List<BlockPos> flat, BlockPos a, BlockPos b, boolean out) {}
            for (Weight w : List.of(new Weight("as heavy as the rest", box(0, 1, 0, 0, 0, 5), p(1, 0, 0), p(1, 0, 5), true),
                    new Weight("heavier", box(0, 2, 0, 0, 0, 7), p(1, 0, 0), p(2, 0, 7), false))) {
                Rig light = new Rig(sky, sky.ready(sky.assemble(w.flat, List.of(), List.of())));
                String no = light.hinge(w.a, w.b, far);
                sky.check(no == null, "%s: %s", w.name, no);
                for (int i = 0; i < 25; i++) {
                    light.tick();
                }
                sky.check((light.bodies().size() == 1) == w.out, "%s: %d bodies", w.name, light.bodies().size());
                if (!w.out) {
                    sky.level.setBlock(light.at(0, 1, 3), Blocks.STONE.defaultBlockState(), 3);
                    for (int i = 0; i < 25; i++) {
                        light.tick();
                    }
                    sky.check(light.bodies().size() == 1, "%s, but not with a stone: %d bodies", w.name, light.bodies().size());
                }
                sky.drop(light.c);
            }
            Rig two = new Rig(sky, sky.ready(sky.assemble(box(0, 2, 0, 0, 0, 7), List.of(), List.of())));
            two.out(p(1, 0, 0), p(2, 0, 3), 20);
            two.hinge(p(1, 0, 4), p(2, 0, 6), far);
            for (int i = 0; i < 25; i++) {
                two.tick();
            }
            sky.check(two.bodies().size() == 1, "10 panels carry 8 and 6");
        });
    }

    /** With a panel put behind it, it isn't the end of the wing any more and would turn for nothing: it comes in. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapWithMoreWingBehindComesIn(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 30);
            for (BlockState behind : List.of(Blocks.STONE.defaultBlockState(), WingForcesGameTests.panel(Direction.SOUTH))) {
                sky.level.setBlock(r.at(2, 0, 11), behind, 3);
                sky.run();
                sky.run();
                sky.check(r.part(p(1, 0, 11)) == Part.OUT, "%s behind it takes it in", behind);
            }
            sky.level.setBlock(r.at(2, 0, 11), WingForcesGameTests.panel(Direction.UP), 3);
            sky.run();
            sky.run();
            r.home("more wing", p(1, 0, 10), p(1, 0, 11), p(1, 0, 12));
            sky.level.destroyBlock(r.at(2, 0, 11), false);
            sky.run();
            sky.run();
            sky.check(r.body(p(1, 0, 11)) != null, "the end of the wing again, it stays in");
        });
    }

    /** Set to fly another way, the hinge would be at the wrong end: the flap comes in. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aTurnedCraftTakesItsFlapsIn(GameTestHelper helper) {
        fly(helper, sky -> {
            Rig r = new Rig(sky, sky.glider());
            WingDiagramEntity sheet = sky.hang(r.c, 0);
            r.out(p(1, 0, 10), p(1, 0, 12), 30);
            for (int i = 0; i < 5; i++) {
                sky.tick(r.c);
            }
            sky.check(r.part(p(1, 0, 11)) == Part.OUT, "it came in by itself");
            sky.turn(r.c, sheet, 2, Direction.WEST);
            sky.run();
            r.home("turned round", p(1, 0, 10), p(1, 0, 11), p(1, 0, 12));
            sky.turn(r.c, sheet, 0, Direction.EAST);
            sky.run();
            sky.check(r.body(p(1, 0, 11)) != null, "turned back, it stays in");
        });
    }
}
