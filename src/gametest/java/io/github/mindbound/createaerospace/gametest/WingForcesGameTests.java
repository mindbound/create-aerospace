package io.github.mindbound.createaerospace.gametest;

import com.enzonic.aeronauticswinds.WindsSim;
import com.enzonic.aeronauticswinds.config.WindsConfig;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlock;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlockEntity;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.Airfoil;
import io.github.mindbound.createaerospace.aero.FlightStep;
import io.github.mindbound.createaerospace.aero.Glide;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Strip;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.github.mindbound.createaerospace.wing.WingSolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

/**
 * Wings in Sable's own physics. Test structures lie millions of blocks out, too far for positions to be exact, so the crafts
 * fly near the origin and are put back home after each tick; and a tick of Sable moves every craft of the level, so these
 * tests have a batch of their own, each running from start to end in one server tick.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingForcesGameTests {

    static final String BATCH = "wing_forces";
    static final BlockPos HOME = new BlockPos(200, 150, 200);

    private WingForcesGameTests() {}

    static void fly(GameTestHelper helper, Consumer<Sky> test) {
        listen();
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                helper.getLevel().setChunkForced((HOME.getX() >> 4) + x, (HOME.getZ() >> 4) + z, true);
            }
        }
        helper.runAfterDelay(40, () -> {
            if (ModList.get().isLoaded("aeronauticswinds")) {
                Atmospherics.blows(false);
            }
            Sky sky = new Sky(helper);
            try {
                test.accept(sky);
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException e) { // the report has its message only
                CreateAerospace.LOGGER.error("[wing forces] thrown in {}", helper.testInfo.getTestName(), e);
                throw e;
            } finally {
                sky.clear();
                // and what a test built there: the next one builds in the same place
                for (BlockPos q : BlockPos.betweenClosed(HOME.offset(-25, -5, -25), HOME.offset(25, 5, 25))) {
                    if (!sky.level.getBlockState(q).isAir()) {
                        sky.level.setBlock(q.immutable(), Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
                    }
                }
                sky.level.getEntitiesOfClass(ItemEntity.class, new AABB(HOME).inflate(40)).forEach(Entity::discard);
            }
            helper.runAfterDelay(25, helper::succeed); // Sable drops a craft a few ticks after it went
        });
    }

    /** The level's crafts and what the tests do to them. World axes: a craft is built nose to -x, wings along z. */
    static final class Sky {
        final GameTestHelper helper;
        final ServerLevel level;
        final ServerSubLevelContainer container;
        final SubLevelPhysicsSystem system;
        final Vector3d home = new Vector3d(HOME.getX(), HOME.getY(), HOME.getZ());

        Sky(GameTestHelper helper) {
            this.helper = helper;
            level = helper.getLevel();
            container = SubLevelContainer.getContainer(level);
            system = container.physicsSystem();
        }

        /** A tick of the level, as far as crafts go. */
        void run() {
            WingFlaps.tick(level);
            container.tick();
        }

        void check(boolean right, String message, Object... args) {
            helper.assertTrue(right, String.format(Locale.ROOT, message, args));
        }

        void near(String what, double expected, double got, double share) {
            CreateAerospace.LOGGER.info("[wing forces] {}: {}, expected {}", what, got, expected);
            check(Math.abs(got - expected) <= share * Math.abs(expected), "%s: %.4f, not %.4f", what, got, expected);
        }

        // ---- crafts ----

        ServerSubLevel assemble(List<BlockPos> flat, List<BlockPos> upright, List<BlockPos> stone) {
            List<BlockPos> all = new ArrayList<>();
            put(all, flat, panel(Direction.UP));
            put(all, upright, panel(Direction.SOUTH));
            put(all, stone, Blocks.STONE.defaultBlockState());
            return SubLevelAssemblyHelper.assembleBlocks(level, all.getFirst(), all, BoundingBox3i.from(all));
        }

        private void put(List<BlockPos> all, List<BlockPos> at, BlockState state) {
            at.forEach(p -> level.setBlock(p, state, 2));
            all.addAll(at);
        }

        /** 13 x 2 with 6 degrees of dihedral, a tail and a fin, on a stone boom a block low. */
        ServerSubLevel glider() {
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 12);
            flat.addAll(box(9, 9, 0, 0, 4, 8));
            return shaped(assemble(flat, box(9, 9, 1, 2, 6, 6), box(-8, 9, -1, -1, 6, 6)));
        }

        ServerSubLevel shaped(ServerSubLevel c) {
            List<BlockPos> flat = panels(c).stream().filter(p -> p.axes().facing() == Direction.UP).map(WingPanels.Panel::rel).toList();
            lay(c, flat.getFirst(), "2412", 0, 6);
            lay(c, flat.getLast(), "0012", -1, 0);
            return ready(c);
        }

        void lay(ServerSubLevel c, BlockPos on, String naca, double incidence, double dihedral) {
            WingPanels.Snapshot s = snapshot(c);
            WingAssembly.Layout l = WingAssembly.layout(s.panels(), WingAssembly.defaultWake(s.panels())).showing(s, on);
            WingDesign d = WingDesignSampler.asBuilt(s, l).withSection(Airfoil.naca(naca), incidence).withDihedralChanged(dihedral);
            for (WingPanels.Panel p : WingDesignSampler.applied(s, WingDesignSampler.sample(s, l, d)).panels()) {
                at(c, p.rel()).setData(p.data());
            }
        }

        /** A short, deep wing on a boom: without its two tips it is deeper than it is wide, so its panels alone say another direction. */
        ServerSubLevel stubby() {
            return ready(assemble(box(0, 2, 0, 0, 0, 3), List.of(), box(-3, 9, -1, -1, 1, 1)));
        }

        /** The panels of the stubby wing's tips taken off; put back by {@code back}. */
        void tips(ServerSubLevel c, @Nullable List<BlockPos> back) {
            BlockState state = panel(Direction.UP);
            for (BlockPos p : back != null ? back : tips(c)) {
                level.setBlock(p.offset(origin(c)), back != null ? state : Blocks.AIR.defaultBlockState(), 3);
            }
        }

        List<BlockPos> tips(ServerSubLevel c) {
            List<BlockPos> at = panels(c).stream().map(WingPanels.Panel::rel).toList();
            int z0 = at.getFirst().getZ(), z1 = at.getLast().getZ();
            return at.stream().filter(p -> p.getZ() == z0 || p.getZ() == z1).toList();
        }

        BlockPos origin(ServerSubLevel c) {
            return c.getPlot().getCenterBlock();
        }

        WingPanels.Snapshot snapshot(ServerSubLevel c) {
            return WingPanels.gather(level, origin(c));
        }

        /** From the nose back. */
        List<WingPanels.Panel> panels(ServerSubLevel c) {
            return snapshot(c).panels().stream().sorted(Comparator.comparingInt((WingPanels.Panel p) -> p.rel().getX())
                    .thenComparingInt(p -> p.rel().getZ())).toList();
        }

        AeroPanelBlockEntity at(ServerSubLevel c, BlockPos rel) {
            return (AeroPanelBlockEntity) level.getBlockEntity(rel.offset(origin(c)));
        }

        Direction wake(ServerSubLevel c) {
            Vector3D w = WingForces.wingOf(c).wake();
            return Direction.getNearest(w.getX(), w.getY(), w.getZ());
        }

        /** What a sheet on the craft works its figures out with. */
        Direction shown(ServerSubLevel c, WingDiagramEntity sheet) {
            return WingAssembly.turned(WingAssembly.defaultWake(snapshot(c).panels()), sheet.turns());
        }

        WingDiagramEntity hang(ServerSubLevel c, int turns) {
            return hang(panels(c).getFirst().rel().offset(origin(c)), turns, UUID.randomUUID());
        }

        WingDiagramEntity hang(BlockPos on, int turns, UUID id) {
            WingDiagramEntity sheet = new WingDiagramEntity(level, on.above(), Direction.UP, Direction.NORTH);
            sheet.setTurns(turns);
            sheet.setUUID(id);
            level.addFreshEntity(sheet);
            return sheet;
        }

        /** The way a player hangs a new one. */
        WingDiagramEntity place(ServerSubLevel c, BlockPos rel, Direction face) {
            BlockPos on = rel.offset(origin(c));
            FakePlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "hanger"));
            ItemStack stack = new ItemStack(AerospaceRegistry.WING_DIAGRAM.get());
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(on), face, on, false)));
            return WingDiagramEntity.peers(level, origin(c)).stream().filter(e -> e.getPos().equals(on.relative(face))).findFirst().orElseThrow();
        }

        BlockPos fin(ServerSubLevel c) {
            return panels(c).stream().filter(p -> p.axes().facing().getAxis() != Direction.Axis.Y).findFirst().orElseThrow().rel();
        }

        /** Some of a craft's blocks made a craft of their own, as a bearing does. */
        ServerSubLevel take(ServerSubLevel c, List<BlockPos> rel) {
            List<BlockPos> at = rel.stream().map(p -> p.offset(origin(c))).toList();
            return SubLevelAssemblyHelper.assembleBlocks(level, at.getFirst(), at, BoundingBox3i.from(at));
        }

        /** The panels of a craft whose place along the span is one of these, the first from the lowest z. */
        List<BlockPos> columns(ServerSubLevel c, int from, int to) {
            List<BlockPos> at = panels(c).stream().map(WingPanels.Panel::rel).toList();
            int z0 = at.stream().mapToInt(BlockPos::getZ).min().orElseThrow();
            return at.stream().filter(p -> p.getZ() - z0 >= from && p.getZ() - z0 <= to).toList();
        }

        /** Its sheet turned to this, and the wings with it. */
        void turn(ServerSubLevel c, WingDiagramEntity sheet, int turns, Direction to) {
            sheet.setTurns(turns);
            until(c, "turned to " + to, () -> wake(c) == to);
        }

        // ---- flying ----

        Vector3d velocity(ServerSubLevel c) {
            return system.getPipeline().getLinearVelocity(c, new Vector3d());
        }

        Vector3d spin(ServerSubLevel c) {
            return system.getPipeline().getAngularVelocity(c, new Vector3d());
        }

        void set(ServerSubLevel c, Vector3dc at, Quaterniondc turn, Vector3dc v, Vector3dc w) {
            system.getPipeline().teleport(c, at, turn);
            system.getPipeline().addLinearAndAngularVelocity(c, v.sub(velocity(c), new Vector3d()), w.sub(spin(c), new Vector3d()));
        }

        /** Nose first at a speed, level. */
        void send(ServerSubLevel c, double speed) {
            send(c, speed, new Quaterniond());
        }

        void send(ServerSubLevel c, double speed, Quaterniondc turn) {
            Direction nose = wake(c).getOpposite();
            set(c, home, turn, turn.transform(new Vector3d(nose.getStepX(), 0, nose.getStepZ())).mul(speed), new Vector3d());
        }

        void tick(ServerSubLevel c) {
            tick(c, home);
        }

        void tick(ServerSubLevel c, Vector3dc at) {
            run();
            system.getPipeline().teleport(c, at, new Quaterniond(c.logicalPose().orientation()));
        }

        /** Ticks with the craft held still at home, in real time (wings are worked out on another thread), until it is so. */
        void until(ServerSubLevel c, String what, BooleanSupplier so) {
            // no joint holds here, and in a long wait what hangs on a bearing glides to where no chunk is loaded: Sable puts it away, its craft with it
            Map<ServerSubLevel, Pose3d> others = new HashMap<>();
            container.getAllSubLevels().stream().filter(s -> s != c && !WingFlaps.isFlap(s)).forEach(s -> others.put(s, new Pose3d(s.logicalPose())));
            Runnable hold = () -> {
                set(c, home, new Quaterniond(), new Vector3d(), new Vector3d());
                others.forEach((s, at) -> {
                    if (!s.isRemoved()) {
                        set(s, at.position(), at.orientation(), new Vector3d(), new Vector3d());
                    }
                });
                run();
            };
            repeat(so, hold);
            check(so.getAsBoolean(), "never happened: %s", what);
        }

        /** By the clock, not by tries: the wings' thread has the lowest priority and starves on a busy machine. */
        void repeat(BooleanSupplier until, Runnable what) {
            for (long end = System.nanoTime() + 20_000_000_000L; !until.getAsBoolean() && System.nanoTime() < end;) {
                what.run();
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        }

        /** Held at home until its wing and every other craft's fly as their panels are now. */
        ServerSubLevel ready(ServerSubLevel c) {
            for (int i = 0; i < 2; i++) {
                set(c, home, new Quaterniond(), new Vector3d(), new Vector3d());
                run();
            }
            until(c, "the wings worked out", () -> container.getAllSubLevels().stream().noneMatch(s -> !WingFlaps.isFlap(s) && (slot(s).busy() || (int) inside(s, "wait") > 0 || ((WingSolver.Slot<?>) inside(s, "bodySolver")).busy())));
            set(c, home, new Quaterniond(), new Vector3d(), new Vector3d());
            run();
            return c;
        }

        double density(Vector3dc at) {
            return Glide.DENSITY_PER_PRESSURE * DimensionPhysicsData.getAirPressure(level, at);
        }

        /** The glide the sheet's screen gives for hands off the controls. */
        Glide.Point handsOff(ServerSubLevel c) {
            WingPanels.Snapshot s = snapshot(c);
            BlockPos o = origin(c);
            WingFlaps.Whole whole = WingFlaps.whole(c);
            Vector3dc m = whole.centre();
            WingAssembly.Geometry g = WingAssembly.build(s, WingAssembly.defaultWake(s.panels()), null, true);
            Glide.Point p = WingAssembly.fly(g, whole.mass(), new Vector3D(m.x() - o.getX(), m.y() - o.getY(), m.z() - o.getZ()), WingForces.dragOf(c),
                    new WingAssembly.Air(density(home), DimensionPhysicsData.getGravity(level).length(), DimensionPhysicsData.getUniversalDrag(level))).handsOff();
            check(p != null, "the craft has no steady glide");
            return p;
        }

        Glide.Point glides(ServerSubLevel c) {
            return glides(c, new Vector3d());
        }

        /** Lets a craft go off its trim and holds the last 20 of 80 seconds against the sheet's glide, as seen from the air. */
        Glide.Point glides(ServerSubLevel c, Vector3dc wind) {
            Glide.Point p = handsOff(c);
            double path = Math.atan2(1, p.ratio());
            Quaterniond heading = new Quaterniond().rotateY(1); // along none of the world's axes
            set(c, home, new Quaterniond(heading).rotateZ(path - p.alpha()),
                    heading.transform(new Vector3d(-1.1 * p.speed() * Math.cos(path), -p.speed() * Math.sin(path), 0)).add(wind), new Vector3d());
            double fell = 0, went = 0;
            for (int i = 0; i < 1600; i++) {
                run();
                Vector3dc at = c.logicalPose().position().fma(-0.05, wind, new Vector3d()); // the height it lost, not the velocity Sable gives, which runs ahead
                if (i >= 1200) {
                    fell += (home.y - at.y()) / 20;
                    went += Math.hypot(at.x() - home.x, at.z() - home.z) / 20;
                }
                if (i < 1599) {
                    Vector3d back = new Vector3d(home).sub(c.logicalPose().position());
                    container.getAllSubLevels().stream().filter(b -> b == c || WingFlaps.isFlap(b)).toList().forEach(b ->
                            system.getPipeline().teleport(b, new Vector3d(b.logicalPose().position()).add(back), new Quaterniond(b.logicalPose().orientation())));
                }
            }
            near("speed", p.speed(), Math.hypot(fell, went), 0.01);
            near("sink", p.sinkRate(), fell, 0.01);
            return p;
        }

        void floor(boolean there) {
            for (BlockPos p : box(-70, 14, -6, -6, -14, 26)) {
                level.setBlock(p, (there ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
            }
        }

        void drop(ServerSubLevel c) {
            drop(c, true);
        }

        /** Sable's engine keeps a dropped craft's blocks for a while, and the next craft would get them with its place, unseen: emptied first, or left. */
        void drop(ServerSubLevel c, boolean emptied) {
            if (emptied && !c.isRemoved()) {
                BoundingBox3ic b = c.getPlot().getBoundingBox();
                LevelChunkSection none = new LevelChunkSection(level.registryAccess().registryOrThrow(Registries.BIOME));
                SectionPos.betweenClosedStream(b.minX() >> 4, b.minY() >> 4, b.minZ() >> 4, b.maxX() >> 4, b.maxY() >> 4, b.maxZ() >> 4)
                        .forEach(q -> system.getPipeline().handleChunkSectionAddition(none, q.x(), q.y(), q.z(), false));
            }
            if (!c.isRemoved()) {
                container.removeSubLevel(c, SubLevelRemovalReason.REMOVED);
            }
            run();
            // the next craft may get this one's place, and the level remembers its last four chunks, a dropped craft's too
            for (int i = 0; i < 8; i++) {
                level.getChunk((HOME.getX() >> 4) + i % 4, (HOME.getZ() >> 4) + i / 4);
            }
        }

        void clear() {
            carried = null;
            watched = null;
            air = null;
            List.copyOf(container.getAllSubLevels()).forEach(this::drop);
            floor(false);
            // a dropped craft leaves its sheets where the next one is built, which would take them aboard
            level.getEntitiesOfClass(WingDiagramEntity.class, new AABB(HOME).inflate(80), e -> true).forEach(Entity::discard);
        }
    }

    static BlockState panel(Direction facing) {
        return AerospaceRegistry.AERO_PANEL.get().defaultBlockState().setValue(AeroPanelBlock.FACING, facing);
    }

    static List<BlockPos> box(int x0, int x1, int y0, int y1, int z0, int z1) {
        List<BlockPos> l = new ArrayList<>();
        BlockPos.betweenClosed(HOME.offset(x0, y0, z0), HOME.offset(x1, y1, z1)).forEach(p -> l.add(p.immutable()));
        return l;
    }

    // Insides, for what can't be seen or brought about from outside.
    interface Use<T> {
        T of(Field f) throws ReflectiveOperationException;
    }

    static <T> T field(Class<?> in, String name, Use<T> use) {
        try {
            Field f = in.getDeclaredField(name);
            f.setAccessible(true);
            return use.of(f);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Object inside(ServerSubLevel c, String name) {
        Object keeper = field(WingForces.class, "CRAFTS", f -> ((Map<?, ?>) f.get(null)).get(c));
        return field(WingForces.class, name, f -> f.get(keeper));
    }

    @SuppressWarnings("unchecked")
    private static WingSolver.Slot<WingForces.Built> slot(ServerSubLevel c) {
        return (WingSolver.Slot<WingForces.Built>) inside(c, "solver");
    }

    // ---- the glide -------------------------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aGliderFliesAsItsSheetSays(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            c.enableIndividualQueuedForcesTracking(true);
            Glide.Point p = sky.glides(c);
            // Simulated's diagram draws these arrows
            double lift = c.getMassTracker().getMass() * 11 * Math.cos(Math.atan2(1, p.ratio()));
            BlockPos nose = sky.panels(c).getFirst().rel().offset(sky.origin(c));
            Vector3d[] sums = {new Vector3d(), new Vector3d()};
            for (boolean up : new boolean[] {true, false}) {
                List<QueuedForceGroup.PointForce> arrows = c.getOrCreateQueuedForceGroup((up ? ForceGroups.LIFT : ForceGroups.DRAG).get()).getRecordedPointForces();
                sky.check(arrows.size() == (up ? 3 : 4), "an arrow each for wing, tail and fin, and one for the drag of the boom: %d", arrows.size());
                Vector3d sum = sums[up ? 0 : 1];
                arrows.forEach(a -> sum.add(a.force()));
                sky.near(up ? "lift arrows" : "drag arrows", up ? lift : lift * p.drag() / p.lift(), sum.length() * 40, 0.01);
                Vector3dc at = arrows.stream().limit(3).max(Comparator.comparingDouble(a -> a.force().length())).orElseThrow().point();
                sky.check(Math.abs(at.x() - nose.getX() - 0.5) < 0.1 && Math.abs(at.z() - nose.getZ() - 6.5) < 0.2, "the wing's arrow at %.2f %.2f from its nose panel",
                        at.x() - nose.getX(), at.z() - nose.getZ());
            }
            sky.check(Math.abs(sums[0].angleCos(sums[1])) < 1e-3, "lift isn't square to drag: %.4f", sums[0].angleCos(sums[1]));
        });
    }

    /** Panels as they are placed, no design: it trims close to no lift at all and dives. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aPlainGliderDivesAsItsSheetSays(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 12);
            flat.addAll(box(9, 9, 0, 0, 4, 8));
            Glide.Point p = sky.glides(sky.ready(sky.assemble(flat, box(9, 9, 1, 2, 6, 6), box(-8, 9, 0, 0, 6, 6).stream().filter(b -> !flat.contains(b)).toList())));
            sky.check(p.speed() > 30, "not a dive: %.1f m/s", p.speed());
        });
    }

    /** Halves on both sides of a fuselage: the strips across it carry too, in the figures and in the air. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aBridgedGliderFliesAsItsSheetSays(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 5);
            flat.addAll(box(0, 1, 0, 0, 7, 12));
            flat.addAll(box(9, 9, 0, 0, 4, 8));
            ServerSubLevel c = sky.shaped(sky.assemble(flat, box(9, 9, 1, 2, 6, 6), box(-8, 8, 0, 0, 6, 6)));
            LiftingSystem wing = WingForces.wingOf(c);
            sky.check(wing.size() == 13 * 8 + 5 * 8 + 2 * 8, "strips with the bridge: %d", wing.size());
            // what runs through the body carries, but it rubs no air: the body does that
            List<Strip> through = IntStream.range(0, wing.size()).mapToObj(wing::strip).filter(s -> s.first() == null).toList();
            sky.check(through.size() == 8 && through.stream().allMatch(s -> s.section().minDrag() == 0), "%d strips in the body, the first with a drag of %.4f", through.size(), through.getFirst().section().minDrag());
            sky.glides(c);
        });
    }

    private static @Nullable ServerSubLevel carried, watched;
    private static double share; // of the carried one's weight
    private static final List<Vector3d> SPEEDS = new ArrayList<>(); // the watched craft's, before each physics step
    private static boolean listening;

    private static void listen() {
        if (!listening) {
            NeoForge.EVENT_BUS.addListener(WingForcesGameTests::carry);
            listening = true;
        }
    }

    private static void carry(ForgeSablePrePhysicsTickEvent e) {
        if (watched != null && !watched.isRemoved()) {
            SPEEDS.add(e.getPhysicsSystem().getPipeline().getLinearVelocity(watched, new Vector3d()));
        }
        if (carried != null && !carried.isRemoved()) {
            Vector3d up = carried.logicalPose().transformNormalInverse(new Vector3d(0, share * 11 * carried.getMassTracker().getMass() * e.getTimeStep(), 0));
            carried.getOrCreateQueuedForceGroup(ForceGroups.LEVITATION.get()).getForceTotal().applyLinearAndAngularImpulse(up, new Vector3d());
        }
    }

    /** A force of someone else's holds half the weight: the glide is that of half the weight. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aHalfCarriedGliderFliesAsHalfItsWeight(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            Glide.Point p = sky.handsOff(c);
            carried = c;
            share = 0.5;
            // half the lift at the same angle; universal drag stays that of the whole craft
            double cl = p.lift(), cd = p.drag(), area = WingAssembly.build(sky.snapshot(c), sky.wake(c), null, true).figures().area();
            double q = 0.5 * sky.density(sky.home) * area, mass = c.getMassTracker().getMass(), speed = p.speed();
            for (int i = 0; i < 200; i++) { // (L V^2)^2 + (D V^2 + mu m V)^2 = (W/2)^2
                double drag = q * cd * speed * speed + 0.09 * mass * speed;
                speed = Math.sqrt(Math.sqrt(Math.max(0, Math.pow(5.5 * mass, 2) - drag * drag)) / (q * cl)) * 0.5 + speed * 0.5;
            }
            double sink = speed * (q * cd * speed * speed + 0.09 * mass * speed) / (5.5 * mass);
            sky.send(c, 12);
            double fell = 0, went = 0;
            for (int i = 0; i < 1600; i++) {
                sky.container.tick();
                Vector3dc at = c.logicalPose().position();
                if (i >= 1200) {
                    fell += (sky.home.y - at.y()) / 20;
                    went += Math.hypot(at.x() - sky.home.x, at.z() - sky.home.z) / 20;
                }
                sky.system.getPipeline().teleport(c, sky.home, new Quaterniond(c.logicalPose().orientation()));
            }
            sky.near("half carried, speed", speed, Math.hypot(fell, went), 0.01);
            sky.near("half carried, sink", sink, fell, 0.01);
        });
    }

    // ---- in wind ---------------------------------------------------------------------------------------------------

    // how the air moves at a place in the world; null: it doesn't
    private static @Nullable UnaryOperator<Vector3d> air;
    private static boolean told;

    static void blow(Sky sky, UnaryOperator<Vector3d> wind) {
        air = wind;
        if (!told) { // Sable takes a wind for good
            told = true;
            SubLevelHelper.registerWindProvider((pos, level) -> air == null || level != sky.level ? null
                    : air.apply(Sable.HELPER.projectOutOfSubLevel(level, new Vector3d(pos))));
        }
    }

    /** From the side, a little from behind and rising: through the air it glides as its sheet says. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aSteadyWindOnlyCarriesAGlider(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            Vector3d wind = new Vector3d(7, 1, 9);
            blow(sky, p -> new Vector3d(wind));
            c.enableIndividualQueuedForcesTracking(true);
            sky.glides(c, wind);
            Vector3d lift = new Vector3d();
            c.getOrCreateQueuedForceGroup(ForceGroups.LIFT.get()).getRecordedPointForces().forEach(a -> lift.add(a.force()));
            Vector3d through = c.logicalPose().transformNormalInverse(sky.velocity(c).sub(wind));
            sky.check(Math.abs(lift.angleCos(through)) < 0.02, "the lift arrows aren't square to its way through the air: %.4f", lift.angleCos(through));
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aStormMovesAParkedGlider(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = sky.glider();
            Vector3d at = new Vector3d();
            int[] now = {0};
            for (double breeze : new double[] {1.5, 5}) { // the second pushes it with a twelfth of its weight, which the ground holds
                blow(sky, p -> new Vector3d(breeze + 0.1 * Math.sin(now[0] * 0.1), 0, 0));
                for (now[0] = 0; now[0] < 400; now[0]++) {
                    sky.container.tick();
                }
                at.set(c.logicalPose().position());
                Object loads = ((FlightStep) inside(c, "step")).loads();
                int solved = 0;
                for (; now[0] < 500; now[0]++) {
                    sky.container.tick();
                    Object next = ((FlightStep) inside(c, "step")).loads();
                    solved += next == loads ? 0 : 1;
                    loads = next;
                }
                sky.check(at.equals(c.logicalPose().position()), "%s m/s moves it from %s to %s", breeze, at, c.logicalPose().position());
                sky.check(breeze < 2 || solved > 5 && solved < 20, "%s m/s: worked out in %d of 100 ticks", breeze, solved);
                sky.system.getPipeline().applyLinearAndAngularImpulse(c, new Vector3d(0, c.getMassTracker().getMass(), 0), new Vector3d(), false);
                sky.check(sky.velocity(c).length() < 0.5, "%s m/s keeps it awake: %s", breeze, sky.velocity(c));
            }
            blow(sky, p -> new Vector3d(36, 0, 0)); // it had gone to sleep
            for (int i = 0; i < 60; i++) {
                sky.container.tick();
            }
            double back = c.logicalPose().position().x() - at.x;
            sky.check(back > 3, "a storm leaves it where it is: %.2f", back);
        });
    }

    /** An airship with wings, at rest: a wind that rises slowly takes it along. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFloatingCraftGoesWithTheWind(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            sky.set(c, sky.home, new Quaterniond(), new Vector3d(0, -0.13, 0), new Vector3d());
            carried = c;
            share = 1 - 0.13 * 0.09 / 11; // a push once a step and gravity all along it leave it rising by 0.13 m/s
            double[] wind = {0};
            blow(sky, p -> new Vector3d(wind[0], 0, 0));
            for (int i = 0; i < 100; i++) {
                sky.container.tick();
            }
            double off = c.logicalPose().position().distance(sky.home);
            sky.check(off < 0.1 && inside(c, "held") != null, "it moves %.2f blocks in still air", off);
            for (int i = 0; i < 400; i++) {
                wind[0] = Math.min(4, i * 0.04);
                sky.container.tick();
            }
            Vector3d v = sky.velocity(c);
            sky.check(v.x > 2.5 && v.x < 4.1, "after 20 s 4 m/s of wind take it along at %s", v);
        });
    }

    /** Its push is held for half a second, but not over a change of its wing: the arrows would be drawn from the old wing's strips. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aParkedPlaneCanLoseAPanelInWind(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = sky.glider();
            blow(sky, p -> new Vector3d(8, 0, 0));
            for (int i = 0; i < 100; i++) {
                sky.container.tick();
            }
            c.enableIndividualQueuedForcesTracking(true);
            LiftingSystem whole = WingForces.wingOf(c);
            sky.check(inside(c, "held") instanceof FlightStep.Impulse i && i.linear().getNorm() > 0, "no push: %s", inside(c, "held"));
            List<BlockPos> tip = List.of(sky.panels(c).get(12).rel(), sky.panels(c).get(25).rel());
            tip.forEach(p -> sky.level.setBlock(p.offset(sky.origin(c)), Blocks.AIR.defaultBlockState(), 3));
            sky.repeat(() -> WingForces.wingOf(c) != whole, sky.container::tick);
            for (int i = 0; i < 30; i++) {
                sky.container.tick();
            }
            sky.check(WingForces.wingOf(c).size() < whole.size(), "%d strips, before %d", WingForces.wingOf(c).size(), whole.size());
            sky.check(inside(c, "failed").equals(false), "its wings gave up");
        });
    }

    /** Four small wheels on the boom, two to a side. */
    static void wheels(Sky sky, ServerSubLevel c, BlockPos nose) {
        for (int x : new int[] {-7, 8}) {
            for (Direction side : new Direction[] {Direction.NORTH, Direction.SOUTH}) {
                BlockPos at = nose.offset(sky.origin(c)).offset(x, -1, 6).relative(side);
                sky.level.setBlock(at, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("offroad:wheel_mount")).defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, side), 3);
                ((WheelMountBlockEntity) sky.level.getBlockEntity(at)).getInventory()
                        .setItem(0, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("offroad:small_tire"))));
            }
        }
    }

    /** An aileron on a bearing stands on the wheels of the craft that holds it, while they reach the ground. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void anAileronStandsOnItsCraftsWheels(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = withBearing(sky, box(0, 1, 0, 0, 0, 8), box(-8, 9, -1, -1, 4, 4), HOME.offset(1, 0, 9), Direction.SOUTH, box(1, 1, 0, 0, 10, 11), true);
            ServerSubLevel aileron = out(sky, c);
            Vector3d low = new Vector3d(sky.home).sub(0, 3.5, 0);
            for (boolean there : new boolean[] {false, true}) {
                if (there) {
                    wheels(sky, c, sky.panels(c).getFirst().rel().offset(0, 0, -2));
                }
                for (Vector3d at : List.of(low, sky.home)) {
                    sky.set(c, at, new Quaterniond(), new Vector3d(), new Vector3d());
                    sky.container.tick();
                    boolean stands = WingForces.stands(sky.level, aileron, true);
                    sky.check(stands == (there && at == low), "wheels %s, at %s: stands %s", there, c.logicalPose().position(), stands);
                }
            }
        });
    }

    /** Every mod's wheel mounts count, over the ground or a ship's deck three blocks down; what only a wingtip is beside doesn't. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void wheelsStandOnWhatTheyReach(GameTestHelper helper) {
        fly(helper, sky -> {
            List<Block> mounts = BuiltInRegistries.BLOCK.stream().filter(b -> BuiltInRegistries.BLOCK.getKey(b).getPath().endsWith("wheel_mount")).toList();
            CreateAerospace.LOGGER.info("[wing forces] wheel mounts: {}", mounts);
            sky.check(!mounts.isEmpty(), "no wheel mounts");
            for (Block mount : mounts) {
                ServerSubLevel c = sky.glider();
                BlockPos at = sky.panels(c).getFirst().rel().offset(sky.origin(c)).offset(8, -1, 7);
                sky.level.setBlock(at, mount.defaultBlockState(), 3);
                BlockPos tip = BlockPos.containing(c.logicalPose().transformPosition(Vec3.atCenterOf(sky.panels(c).getFirst().rel().offset(sky.origin(c))))).below();
                sky.level.setBlock(tip, Blocks.STONE.defaultBlockState(), 2);
                sky.check(WingForces.stands(sky.level, c, false), "%s: a block at its wingtip isn't seen", mount);
                sky.check(!WingForces.stands(sky.level, c, true), "%s: a block at its wingtip holds its wheels", mount);
                sky.level.setBlock(tip, Blocks.AIR.defaultBlockState(), 2);
                sky.check(!WingForces.stands(sky.level, c, false), "%s: it stands on air", mount);
                Vec3 under = c.logicalPose().transformPosition(Vec3.atBottomCenterOf(at));
                for (double gap : new double[] {2.5, 3.5}) {
                    BlockPos ground = BlockPos.containing(under.x, HOME.getY() - 20, under.z);
                    Vector3d low = new Vector3d(c.logicalPose().position()).add(0, ground.getY() + 1 + gap - under.y, 0);
                    under = under.add(0, low.y - c.logicalPose().position().y(), 0);
                    sky.set(c, low, new Quaterniond(), new Vector3d(), new Vector3d());
                    sky.container.tick();
                    sky.check(!WingForces.stands(sky.level, c, true), "%s: it stands on air down there", mount);
                    sky.level.setBlock(ground, Blocks.STONE.defaultBlockState(), 2);
                    sky.check(WingForces.stands(sky.level, c, true) == gap < 3, "%s, %s above the ground: %s", mount, gap, gap >= 3);
                    // the same block as a craft of its own: a deck
                    ServerSubLevel deck = SubLevelAssemblyHelper.assembleBlocks(sky.level, ground, List.of(ground), BoundingBox3i.from(List.of(ground)));
                    sky.container.tick();
                    sky.check(sky.level.getBlockState(ground).isAir(), "the deck is still ground");
                    sky.check(WingForces.stands(sky.level, c, true) == gap < 3, "%s, %s above a deck: %s", mount, gap, gap >= 3);
                    sky.drop(deck);
                }
                sky.drop(c);
            }
        });
    }

    /** Offroad's wheels never hold a craft quite still, their brakes only slow it: a breeze leaves it parked all the same. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aBreezeDoesntRollAPlaneAway(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = sky.glider();
            wheels(sky, c, sky.panels(c).getFirst().rel());
            for (int i = 0; i < 300; i++) {
                sky.container.tick();
            }
            blow(sky, p -> new Vector3d(4, 0, 0));
            for (double taxi : new double[] {0, 1}) {
                sky.set(c, new Vector3d(c.logicalPose().position()), new Quaterniond(c.logicalPose().orientation()), new Vector3d(-taxi, 0, 0), new Vector3d());
                for (int i = 0; i < 600 * taxi; i++) { // it rolls to a stop
                    sky.container.tick();
                }
                Vector3d at = new Vector3d(c.logicalPose().position());
                int still = 0;
                for (int i = 0; i < 600; i++) {
                    sky.container.tick();
                    still += inside(c, "held") == null ? 0 : 1;
                }
                double rolled = c.logicalPose().position().distance(at);
                sky.check(still > 500, "parked on its wheels it counts as at rest in %d of 600 ticks only", still);
                sky.check(rolled < 0.1, "a breeze rolls it %.2f blocks in half a minute, after %s m/s", rolled, taxi);
            }
        });
    }

    /** Held at 20 m/s of wind, on a stand: the wings push with all they have, as nothing gives way. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aHeldCraftFeelsAllOfTheWind(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            blow(sky, p -> new Vector3d(20, 0, 0));
            for (int i = 0; i < 2; i++) {
                // nose up; what hangs on a rope reads as sinking by what gravity does in a step
                sky.set(c, sky.home, new Quaterniond().rotateZ(-0.09), new Vector3d(0, -0.13, 0), new Vector3d());
                ((Vector3d) inside(c, "last")).set(sky.home); // put there, it didn't move there
                SPEEDS.clear();
                watched = c;
                sky.container.tick();
            }
            Vector3d got = SPEEDS.get(1).sub(SPEEDS.get(0), new Vector3d()).mul(40).add(0, 11, 0).mul(c.getMassTracker().getMass());
            LiftingSystem wing = WingForces.wingOf(c);
            Vector3d wind = c.logicalPose().transformNormalInverse(new Vector3d(20, 0, 0));
            Vector3D[] air = new Vector3D[wing.size()];
            double[] rho = new double[wing.size()];
            Arrays.fill(air, new Vector3D(wind.x, wind.y, wind.z));
            Arrays.fill(rho, sky.density(sky.home));
            Vector3D whole = Arrays.stream(wing.loads(air, rho)).map(LiftingSystem.StripLoad::force).reduce(Vector3D.ZERO, Vector3D::add);
            sky.check(whole.getNorm() > 300, "no wind: %s", whole);
            whole = whole.add(0.09 * c.getMassTracker().getMass() + rho[0] / 2 * WingForces.dragOf(c).area() * 20, air[0]); // Sable's universal drag, against the air, and the boom's
            sky.near("held", whole.getNorm(), got.length(), 0.02);
        });
    }

    /** Up under one half of a flat wing and down on the other: that only turns it, and wakes it all the same. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aWhirlTurnsAParkedGlider(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 12), List.of(), box(-8, 9, -1, -1, 6, 6)));
            for (int i = 0; i < 200; i++) {
                sky.container.tick();
            }
            Quaterniond before = new Quaterniond(c.logicalPose().orientation());
            double middle = c.logicalPose().position().z();
            double low = -Math.signum(before.transform(new Vector3d(0, 0, 1)).y); // it lies on one wing tip or the other: that one is lifted
            blow(sky, p -> new Vector3d(0, Math.abs(p.z - middle) < 0.4 ? 0 : 20 * low * Math.signum(p.z - middle), 0)); // no push on the whole
            double turned = 0;
            for (int i = 0; i < 80; i++) {
                sky.container.tick();
                turned = Math.max(turned, before.difference(c.logicalPose().orientation(), new Quaterniond()).angle());
            }
            CreateAerospace.LOGGER.info("[wing forces] parked in a whirl: turned {}", turned);
            sky.check(turned > 0.02, "a whirl leaves it as it is: %.4f", turned);
        });
    }

    /** Rising air under the half towards +z only. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aGustUnderOneWingRollsAGlider(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            sky.send(c, 16);
            blow(sky, p -> new Vector3d(0, p.z > c.logicalPose().position().z() ? 3 : 0, 0));
            for (int i = 0; i < 10; i++) {
                sky.tick(c);
            }
            double roll = sky.spin(c).x;
            sky.check(roll < -0.1 && roll > -1, "rolls at %.3f rad/s", roll); // +z up
        });
    }

    /** Hanging from a balloon that drifts, or parked in a gale, a craft isn't flying the way its nose happens to point; in still air it is. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void driftingWithTheWindIsNotFlying(GameTestHelper helper) {
        fly(helper, sky -> {
            for (double[] speedAndWind : new double[][] {{12, -12}, {0, 12}, {12, 0}}) { // nose towards -x
                ServerSubLevel c = sky.stubby();
                blow(sky, p -> new Vector3d(speedAndWind[1], 0, 0));
                for (int i = 0; i < 4; i++) {
                    sky.send(c, speedAndWind[0]);
                    sky.container.tick();
                }
                CompoundTag tag = c.getUserDataTag();
                sky.check((tag != null && tag.contains("create_aerospace:wake")) == (speedAndWind[1] == 0), "direction kept at %s m/s in %s: %s",
                        speedAndWind[0], speedAndWind[1], tag);
                sky.drop(c);
            }
        });
    }

    /** Create: Atmospherics' own wind, when a run has that mod (-Poptional). */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void atmosphericsWindReachesTheWings(GameTestHelper helper) {
        if (!ModList.get().isLoaded("aeronauticswinds")) {
            helper.succeed();
            return;
        }
        fly(helper, Atmospherics::check);
    }

    private static final class Atmospherics {

        static void blows(boolean on) {
            WindsConfig.COMMON.enableWindOnContraptions.set(on);
        }

        static void check(Sky sky) {
            Vector3d wind = new Vector3d(5, 1, -7);
            WindsSim.forLevel(sky.level).setWindOverrideVec(wind.x, wind.y, wind.z);
            try {
                ServerSubLevel c = sky.glider();
                BlockPos panel = sky.panels(c).getFirst().rel().offset(sky.origin(c));
                Vector3d plot = new Vector3d(panel.getX() + 0.5, panel.getY() + 0.5, panel.getZ() + 0.5);
                blows(true);
                sky.set(c, sky.home, new Quaterniond().rotateY(1), new Vector3d(-20, 0, 3), new Vector3d(0, 1, 0)); // the craft's own motion isn't wind
                for (Vector3d at : List.of(plot, new Vector3d(sky.home))) {
                    Vector3d told = WingForces.wind(sky.level, at);
                    sky.check(told.distance(wind) < 1e-6, "the wind at %s: %s", at, told);
                }
                long from = System.nanoTime();
                for (int i = 0; i < 20000; i++) {
                    WingForces.wind(sky.level, plot);
                }
                CreateAerospace.LOGGER.info("[wing forces] a cached reading of Atmospherics' wind: {} us", (System.nanoTime() - from) / 2e7);
                Vector3d under = c.logicalPose().transformPosition(plot, new Vector3d());
                BlockPos roof = BlockPos.containing(under.x, under.y + 5, under.z);
                sky.level.setBlock(roof, Blocks.GLASS.defaultBlockState(), 2);
                sky.check(WingForces.wind(sky.level, plot).length() == 0, "wind under a roof");
                sky.level.setBlock(roof, Blocks.AIR.defaultBlockState(), 2);
                sky.check(WingForces.wind(sky.level, plot).length() > 0, "no wind once the roof is gone");
                // read once a tick
                WindsSim.forLevel(sky.level).setWindOverrideVec(1, 0, 0);
                sky.check(WingForces.wind(sky.level, plot).x > 1, "read anew within a tick");
                ServerLevelData time = (ServerLevelData) sky.level.getLevelData();
                time.setGameTime(time.getGameTime() + 1);
                sky.check(WingForces.wind(sky.level, plot).distance(1, 0, 0) < 1e-6, "still the last tick's wind");
                // and where it was asked for
                WindsSim.forLevel(sky.level).clearWindOverride();
                time.setGameTime(time.getGameTime() + 1);
                Vector3d least = new Vector3d(1e9), most = new Vector3d(-1e9);
                for (int i = 0; i < 12; i++) {
                    Vector3d at = new Vector3d(sky.home).add(900 * Math.cos(i), 4 * i, 900 * Math.sin(i));
                    sky.level.getChunk(BlockPos.containing(at.x, at.y, at.z));
                    Vector3dc there = WindsSim.forLevel(sky.level).sampleWind(sky.level, at.x, at.y, at.z);
                    Vector3d told = WingForces.wind(sky.level, at);
                    sky.check(told.distance(there) < 0.2, "the wind at %s: %s, not %s", at, told, there);
                    least.min(told);
                    most.max(told);
                }
                sky.check(most.distance(least) > 0.6, "the same wind everywhere: %s to %s", least, most);
                blows(false);
                sky.check(WingForces.wind(sky.level, plot).length() == 0, "wind though its switch is off");
            } finally {
                WindsSim.forLevel(sky.level).clearWindOverride();
                blows(false);
            }
        }
    }

    // ---- fast, high, low -------------------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void fastFlightStaysCalm(GameTestHelper helper) {
        fly(helper, sky -> {
            for (double speed : new double[] {60, 90, 140}) {
                ServerSubLevel c = sky.glider();
                Vector3d low = new Vector3d(sky.home).sub(0, 80, 0);
                sky.set(c, low, new Quaterniond().rotateZ(-0.02), new Vector3d(-speed, 0, 0), new Vector3d(0.5, 0.05, 0.05));
                double last = speed;
                for (int i = 0; i < 100; i++) {
                    sky.tick(c, low);
                    double now = sky.velocity(c).length();
                    sky.check(now <= last + 0.6, "at %.0f m/s: faster in tick %d, %.2f after %.2f", speed, i, now, last);
                    last = now;
                    double roll = Math.abs(sky.spin(c).x);
                    sky.check(i != 5 || roll < 0.05, "at %.0f m/s: still rolling at %.3f rad/s after 6 ticks", speed, roll);
                }
                sky.drop(c);
            }
        });
    }

    /** Three times its weight hung on it by a joint, which the wings' step knows nothing of. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aLoadOnAJointDoesntShakeIt(GameTestHelper helper) {
        fly(helper, sky -> {
            for (double speed : new double[] {20, 100}) {
                List<BlockPos> stones = box(-2, 2, -6, -3, 5, 7);
                ServerSubLevel load = sky.assemble(List.of(), List.of(), stones), c = sky.glider();
                BlockPos from = stones.getFirst(), o = sky.origin(c), l = sky.origin(load);
                Vector3d hook = new Vector3d(HOME.getX() + 1, HOME.getY() - 1, HOME.getZ() + 6.5);
                BlockPos wing = sky.panels(c).getFirst().rel();
                sky.set(load, sky.home, new Quaterniond(), new Vector3d(), new Vector3d());
                var joint = sky.system.getPipeline().addConstraint(c, load, new GenericConstraintConfiguration(
                        new Vector3d(o.getX() + wing.getX() + 1, o.getY() + wing.getY() - 1, o.getZ() + wing.getZ() + 6.5),
                        new Vector3d(l.getX(), l.getY(), l.getZ()).add(hook).sub(from.getX(), from.getY(), from.getZ()),
                        new Quaterniond(), new Quaterniond(), EnumSet.allOf(ConstraintJointAxis.class)));
                joint.setContactsEnabled(false);
                for (ServerSubLevel s : List.of(c, load)) {
                    sky.system.getPipeline().addLinearAndAngularVelocity(s, new Vector3d(-speed, 0, 0), new Vector3d(0.02, 0.02, 0.02));
                }
                SPEEDS.clear();
                watched = c;
                for (int i = 0; i < 100; i++) {
                    sky.container.tick();
                    Vector3d now = sky.velocity(c);
                    sky.check(now.length() < speed + 60, "blown at %.0f m/s: %s", speed, now);
                    Vector3d back = sky.home.sub(c.logicalPose().position(), new Vector3d());
                    sky.system.getPipeline().teleport(load, back.add(load.logicalPose().position()), new Quaterniond(load.logicalPose().orientation()));
                    sky.system.getPipeline().teleport(c, sky.home, new Quaterniond(c.logicalPose().orientation()));
                }
                double most = 0;
                for (int i = 42; i < SPEEDS.size(); i++) { // two a tick: a shake that turns over each time looks calm from tick to tick
                    Vector3d was = SPEEDS.get(i - 1).sub(SPEEDS.get(i - 2), new Vector3d()), is = SPEEDS.get(i).sub(SPEEDS.get(i - 1), new Vector3d());
                    most = is.dot(was) < 0 ? Math.max(most, Math.min(is.length(), was.length())) : most;
                }
                CreateAerospace.LOGGER.info("[wing forces] load on a joint at {}: turned over by {} m/s, ends at {}", speed, most, sky.velocity(c));
                sky.check(SPEEDS.size() == 200 && most < 0.1, "at %.0f m/s its velocity turns over from step to step by %.3f m/s", speed, most);
                sky.drop(load);
                sky.drop(c);
            }
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void noAirNoForce(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            Vector3d high = new Vector3d(sky.home.x, 340, sky.home.z);
            sky.set(c, high, new Quaterniond(), new Vector3d(-30, 0, 0), new Vector3d());
            for (int i = 0; i < 20; i++) {
                sky.tick(c, high);
            }
            sky.near("free fall", -11 / 0.09 * (1 - Math.exp(-0.09)), sky.velocity(c).y, 0.005);
            sky.near("speed kept", -30 * Math.exp(-0.09), sky.velocity(c).x, 0.005);
            sky.check(sky.spin(c).length() < 1e-6, "turned by something: %s", sky.spin(c));
            // back in the air it flies as if it had never been away: what it did up there isn't taken for a push
            double[] sinks = new double[2];
            for (int k = 0; k < 2; k++) {
                sky.send(c, 16);
                sky.tick(c);
                if (k == 1) {
                    sky.send(c, 16);
                    sky.tick(c);
                    sky.set(c, high, new Quaterniond(), new Vector3d(-16, -40, 0), new Vector3d());
                    sky.tick(c, high);
                } else {
                    sky.set(c, high, new Quaterniond(), new Vector3d(), new Vector3d());
                    sky.tick(c, high);
                    sky.tick(c, high);
                }
                sky.send(c, 16);
                sky.tick(c);
                sinks[k] = sky.velocity(c).y;
            }
            sky.check(Math.abs(sinks[1] - sinks[0]) < 1e-3, "back from up there it sinks %.4f, else %.4f", sinks[1], sinks[0]);
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aParkedCraftSleeps(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = sky.glider();
            for (int i = 0; i < 400; i++) {
                sky.container.tick();
            }
            Vector3d at = new Vector3d(c.logicalPose().position());
            for (int i = 0; i < 400; i++) {
                sky.container.tick();
            }
            sky.check(at.equals(c.logicalPose().position()), "crept from %s to %s", at, c.logicalPose().position());
            // an impulse that doesn't wake it is lost on a craft that sleeps
            sky.system.getPipeline().applyLinearAndAngularImpulse(c, new Vector3d(0, c.getMassTracker().getMass(), 0), new Vector3d(), false);
            sky.check(sky.velocity(c).length() < 0.5, "kept awake: %s", sky.velocity(c));
            sky.check(((FlightStep) inside(c, "step")).loads().length == 0, "its wings are worked out at rest");
            // built on while it sleeps, it has the new wing when it leaves
            LiftingSystem old = WingForces.wingOf(c);
            sky.at(c, sky.panels(c).getFirst().rel()).setData(AeroPanelData.DEFAULT);
            sky.repeat(() -> WingForces.wingOf(c) != old, sky.container::tick);
            sky.check(WingForces.wingOf(c) != old, "still the old wing");
            sky.send(c, 25);
            for (int i = 0; i < 20; i++) {
                sky.tick(c);
            }
            sky.check(sky.velocity(c).y > -5, "sent off, it falls like a stone: %s", sky.velocity(c));
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void landingAndCrashingStayDown(GameTestHelper helper) {
        fly(helper, sky -> {
            sky.floor(true);
            ServerSubLevel c = sky.glider();
            sky.set(c, sky.home, new Quaterniond().rotateZ(0.066), new Vector3d(-16.8, -3.5, 0), new Vector3d());
            double up = 0;
            int still = -1;
            for (int i = 0; i < 400; i++) {
                sky.container.tick();
                up = i > 25 ? Math.max(up, sky.velocity(c).y) : 0;
                still = sky.velocity(c).length() > 0 ? -1 : still < 0 ? i : still;
            }
            CreateAerospace.LOGGER.info("[wing forces] landed: up at {}, still from tick {}", up, still);
            sky.check(up < 0.5, "thrown up again at %.2f m/s", up);
            sky.check(still >= 0, "never comes to rest");
            sky.drop(c);
            c = sky.glider();
            sky.set(c, new Vector3d(sky.home).add(0, 6, 0), new Quaterniond(), new Vector3d(-0.287, -0.958, 0).mul(40), new Vector3d());
            double most = 0;
            for (int i = 0; i < 100 && !c.isRemoved(); i++) {
                sky.container.tick();
                most = Math.max(most, sky.velocity(c).length());
            }
            sky.check(most < 41, "faster than it came: %.1f m/s", most);
        });
    }

    private static double area(LiftingSystem wing) {
        double area = 0;
        for (int i = 0; i < wing.size(); i++) {
            area += wing.strip(i).area();
        }
        return area;
    }

    // ---- a wing that changes ---------------------------------------------------------------------------------------

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void everyChangeGivesANewWing(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            WingPanels.Panel tip = sky.panels(c).get(12);
            double area = area(WingForces.wingOf(c));
            List<Runnable> changes = List.of(
                    () -> sky.level.destroyBlock(tip.rel().offset(sky.origin(c)), false),
                    () -> sky.at(c, sky.panels(c).getFirst().rel()).setData(AeroPanelData.DEFAULT));
            for (Runnable change : changes) {
                LiftingSystem old = WingForces.wingOf(c);
                change.run();
                sky.send(c, 20);
                sky.repeat(() -> WingForces.wingOf(c) != old, () -> {
                    sky.tick(c);
                    sky.check(WingForces.wingOf(c) != null, "no wing while the new one is worked out");
                });
                sky.check(WingForces.wingOf(c) != old, "the old wing flies on");
            }
            sky.near("area without a panel", area - 1, area(WingForces.wingOf(c)), 0.005);
            // one that can't be worked out: the last one flies on
            LiftingSystem last = WingForces.wingOf(c);
            slot(c).submit(() -> {
                throw new IllegalStateException("wanted by a test");
            });
            sky.ready(c);
            sky.check(WingForces.wingOf(c) == last, "the wing went");
            sky.until(c, "it still carries the craft", () -> WingForces.stallOf(c) != null);
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void finsAloneGetNoForce(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.assemble(List.of(), box(9, 9, 1, 2, 6, 6), box(-8, 9, 0, 0, 6, 6));
            sky.ready(c);
            sky.set(c, sky.home, new Quaterniond(), new Vector3d(-20, 0, 5), new Vector3d());
            for (int i = 0; i < 20; i++) {
                sky.tick(c);
            }
            sky.check(WingForces.wingOf(c) == null && sky.spin(c).length() < 1e-6, "turned by its fin: %s", sky.spin(c));
        });
    }

    // ---- the flight direction --------------------------------------------------------------------------------------

    /** Longer than it is wide, its tail far behind: the wing says which way it flies, not the craft's outline. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aLongCraftFliesAlongItsLength(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 2, 0, 0, 0, 8);
            flat.addAll(box(12, 12, 0, 0, 3, 5));
            ServerSubLevel c = sky.ready(sky.assemble(flat, List.of(), box(-3, 12, -1, -1, 4, 4)));
            sky.check(sky.wake(c).getAxis() == Direction.Axis.X, "flies along %s", sky.wake(c));
            // halves of a wing beside a wide hull: the two largest pieces count together
            flat = box(0, 3, 0, 0, 0, 2);
            flat.addAll(box(0, 3, 0, 0, 8, 10));
            ServerSubLevel wide = sky.ready(sky.assemble(flat, List.of(), box(0, 3, -1, -1, 0, 10)));
            sky.check(sky.wake(wide).getAxis() == Direction.Axis.X, "halves: flies along %s", sky.wake(wide));
            // one of them short of a panel, each deeper than it is wide
            flat.removeLast();
            ServerSubLevel shot = sky.ready(sky.assemble(flat, List.of(), box(0, 3, -1, -1, 0, 10)));
            sky.check(sky.wake(shot).getAxis() == Direction.Axis.X, "a panel short: flies along %s", sky.wake(shot));
        });
    }

    /** Turned by a player on a sheet; the sheet taken down; a new one hung; turned back. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aSheetsTurnsStayWithTheCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            Direction nose = sky.wake(c);
            WingDiagramEntity sheet = sky.hang(c, 0);
            sky.ready(c);
            sheet.setTurns(2);
            sky.until(c, "turned round", () -> sky.wake(c) == nose.getOpposite());
            sheet.discard();
            sky.ready(c);
            sky.check(sky.wake(c) == nose.getOpposite(), "turned back when the sheet went");
            WingDiagramEntity raw = sky.hang(c, 0);
            sky.ready(c);
            sky.check(sky.wake(c) == nose.getOpposite() && raw.turns() == 2, "a sheet that just came turned the craft; it shows %d", raw.turns());
            raw.discard();
            WingDiagramEntity hung = sky.place(c, sky.panels(c).getFirst().rel(), Direction.UP);
            sky.check(hung.turns() == 2, "a new sheet shows other turns: %d", hung.turns());
            sky.ready(c);
            sky.check(sky.wake(c) == nose.getOpposite() && hung.turns() == 2, "a new sheet turned the craft");
            sky.turn(c, hung, 0, nose);
            sky.ready(c);
            sky.check(sky.wake(c) == nose && hung.turns() == 0, "turned round again by itself");
        });
    }

    /** Turned on its sheet, taken apart and assembled again with the sheet on it: it goes on flying that way. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aSheetBringsTheDirectionBack(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> all = box(0, 1, 0, 0, 0, 12);
            ServerSubLevel c = sky.ready(sky.assemble(all, List.of(), List.of()));
            Direction wake = sky.wake(c);
            sky.turn(c, sky.hang(c, 0), 2, wake.getOpposite());
            SimAssemblyHelper.disassembleSubLevel(sky.level, c, sky.panels(c).getFirst().rel().offset(sky.origin(c)), all.getFirst(), Rotation.NONE, false);
            ServerSubLevel again = sky.ready(SubLevelAssemblyHelper.assembleBlocks(sky.level, all.getFirst(), all, BoundingBox3i.from(all)));
            List<WingDiagramEntity> sheets = WingDiagramEntity.peers(sky.level, sky.origin(again));
            sky.check(again != c && sheets.size() == 1, "%d sheets on the new craft", sheets.size());
            sky.check(sky.wake(again) == wake.getOpposite() && sheets.getFirst().turns() == 2, "flies %s, at first %s; its sheet shows %d", sky.wake(again), wake, sheets.getFirst().turns());
        });
    }

    /** Tandem wings, taken by themselves, fly sideways. Turned right by a player, a new sheet on the fin reads it as a fin. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aNewSheetReadsItsSurfaceTheCraftsWay(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> flat = box(0, 1, 0, 0, 0, 8);
            flat.addAll(box(9, 10, 0, 0, 0, 8));
            ServerSubLevel c = sky.ready(sky.assemble(flat, box(9, 10, 1, 2, 4, 4), box(-3, 10, -1, -1, 4, 4)));
            sky.check(sky.wake(c).getAxis() == Direction.Axis.Z, "the test's panels say it by themselves");
            WingDiagramEntity sheet = sky.hang(c, 0);
            sky.ready(c);
            sky.turn(c, sheet, 3, sky.wake(c).getCounterClockWise());
            sheet.discard();
            sky.ready(c);
            WingDiagramEntity hung = sky.place(c, sky.fin(c), Direction.SOUTH);
            sky.check(hung.turns() == 3 && BlockPos.ZERO.equals(hung.surface()), "turns %d, surface %s", hung.turns(), hung.surface());
        });
    }

    /** One more sheet comes aboard and shows other turns, whichever of the two is read first; then the craft's own is taken down. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aSecondSheetDoesntTurnTheCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            for (long id : new long[] {Long.MIN_VALUE, Long.MAX_VALUE}) {
                ServerSubLevel c = sky.glider();
                Direction nose = sky.wake(c).getOpposite();
                WingDiagramEntity own = sky.hang(sky.panels(c).getFirst().rel().offset(sky.origin(c)), 0, new UUID(0, 1));
                sky.ready(c);
                sky.turn(c, own, 2, nose);
                WingDiagramEntity other = sky.hang(sky.panels(c).getLast().rel().offset(sky.origin(c)), 0, new UUID(id, 1));
                sky.ready(c);
                sky.check(sky.wake(c) == nose && own.turns() == 2 && other.turns() == 2, "another came: flies %s, the sheets show %d and %d", sky.wake(c), own.turns(), other.turns());
                own.discard();
                sky.ready(c);
                sky.check(sky.wake(c) == nose && other.turns() == 2, "its own taken down: flies %s, the other shows %d", sky.wake(c), other.turns());
                sky.drop(c);
            }
            // two that differ, too far apart to know of each other on the ground
            List<BlockPos> wing = box(0, 1, 0, 0, 0, 24);
            wing.forEach(p -> sky.level.setBlock(p, panel(Direction.UP), 2));
            WingDiagramEntity one = sky.hang(wing.getFirst(), 2, new UUID(0, 1)), far = sky.hang(wing.getLast(), 0, new UUID(0, 2));
            ServerSubLevel c = sky.ready(sky.assemble(wing, List.of(), box(0, 3, -1, -1, 12, 12)));
            Direction wake = sky.wake(c);
            sky.check(far.turns() == 2 && one.turns() == 2 && wake == WingAssembly.defaultWake(sky.snapshot(c).panels()).getOpposite(), "assembled: flies %s, the sheets show %d and %d", wake, one.turns(), far.turns());
            one.discard();
            sky.ready(c);
            sky.check(sky.wake(c) == wake, "one taken down: turned to %s", sky.wake(c));
        });
    }

    /** Tips shot off in flight, then repaired after a reload: the nose stays the nose, on the craft and on its sheet. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void lostTipsDontTurnTheCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            for (boolean sheeted : new boolean[] {false, true}) {
                ServerSubLevel c = sky.stubby();
                CompoundTag other = new CompoundTag();
                other.putString("someone", "else's");
                c.setUserDataTag(other);
                WingDiagramEntity sheet = sheeted ? sky.hang(c, 0) : null;
                sky.ready(c);
                Direction wake = sky.wake(c);
                sky.send(c, 15, new Quaterniond().rotateY(0.5 * Math.PI)); // the craft's nose, wherever that points
                sky.tick(c);
                List<BlockPos> tips = sky.tips(c);
                sky.tips(c, null);
                sky.ready(c);
                sky.check(WingAssembly.defaultWake(sky.snapshot(c).panels()).getAxis() != wake.getAxis(), "the test's panels still say the same direction");
                sky.check(WingForces.wingOf(c).size() == 2 * 8, "strips left: %d", WingForces.wingOf(c).size());
                sky.check(sky.wake(c) == wake, "turned from %s to %s", wake, sky.wake(c));
                sky.check(sheet == null || sky.shown(c, sheet) == wake, "its sheet says %s", sheet == null ? null : sky.shown(c, sheet));
                CompoundTag tag = c.getUserDataTag();
                sky.check("else's".equals(tag.getString("someone")), "another mod's data went: %s", tag);
                if (!sheeted) {
                    CompoundTag saved = SubLevelSerializer.toData(c, List.of()).fullTag().copy();
                    sky.drop(c);
                    ServerSubLevel back = SubLevelSerializer.fullyLoad(sky.level, SubLevelSerializer.fromData(saved));
                    sky.ready(back);
                    sky.check(sky.wake(back) == wake, "loaded: turned from %s to %s", wake, sky.wake(back));
                    c = back;
                }
                sky.tips(c, tips);
                sky.ready(c);
                sky.check(WingForces.wingOf(c).size() == 4 * 8 && sky.wake(c) == wake, "repaired: %d strips, %s", WingForces.wingOf(c).size(), sky.wake(c));
                sky.check(sheet == null || sheet.turns() == 0, "repaired: the sheet's turns %d", sheet == null ? 0 : sheet.turns());
                for (List<BlockPos> back : Arrays.asList(null, tips)) { // off and on again in two steps on end
                    sky.tips(c, back);
                    WingForces.onPrePhysicsTick(new ForgeSablePrePhysicsTickEvent(sky.system, 0.025));
                }
                sky.ready(c);
                sky.check(sky.wake(c) == wake && (sheet == null || sheet.turns() == 0), "off and on: turned to %s", sky.wake(c));
            }
        });
    }

    /** A row of panels laid on a hull that drifts, slowly or mostly sideways: whatever the first of them says, the whole wing decides. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aDriftingHullTakesItsWingsDirection(GameTestHelper helper) {
        fly(helper, sky -> {
            for (Vector3d drift : List.of(new Vector3d(3, 0, 0), new Vector3d(-3, 0, 0), new Vector3d(0, 0, 3), new Vector3d(-6, 0, 20), new Vector3d(6, 0, 20))) {
                ServerSubLevel c = sky.ready(sky.assemble(box(0, 0, 0, 0, 0, 0), List.of(), box(0, 6, -1, -1, -3, 3)));
                Direction alone = sky.wake(c);
                BlockPos first = sky.panels(c).getFirst().rel();
                for (int x = 1; x <= 6; x++) {
                    sky.ready(c);
                    sky.set(c, sky.home, new Quaterniond(), drift, new Vector3d());
                    sky.tick(c);
                    sky.level.setBlock(first.offset(x, 0, 0).offset(sky.origin(c)), panel(Direction.UP), 3);
                }
                sky.ready(c);
                sky.check(alone.getAxis() == Direction.Axis.X && sky.wake(c).getAxis() == Direction.Axis.Z, "drifting %s: flies along %s, at first %s", drift, sky.wake(c), alone);
            }
        });
    }

    /** The boom cut, whichever part stays the old craft: both parts keep the direction a player gave the whole. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aPieceBrokenOffKeepsTheDirection(GameTestHelper helper) {
        fly(helper, sky -> {
            for (boolean tailFirst : new boolean[] {false, true}) {
                List<BlockPos> wing = box(0, 2, 0, 0, 0, 8), tail = box(12, 12, 0, 0, 3, 5), flat = new ArrayList<>(tailFirst ? tail : wing);
                flat.addAll(tailFirst ? wing : tail);
                ServerSubLevel c = sky.ready(sky.assemble(flat, List.of(), box(-3, 12, -1, -1, 4, 4)));
                Direction nose = sky.wake(c).getOpposite();
                sky.hang(c, 2);
                sky.until(c, "turned round", () -> sky.wake(c) == nose);
                int strips = WingForces.wingOf(c).size();
                BlockPos boom = sky.panels(c).getFirst().rel().offset(7, -1, 4).offset(sky.origin(c));
                sky.check(sky.level.getBlockState(boom).is(Blocks.STONE), "no boom at %s", boom);
                sky.level.destroyBlock(boom, false);
                sky.repeat(() -> sky.container.getAllSubLevels().size() == 2
                        && sky.container.getAllSubLevels().stream().allMatch(s -> WingForces.wingOf(s) != null && WingForces.wingOf(s).size() != strips), () -> {
                    sky.container.tick();
                    sky.container.getAllSubLevels().forEach(s -> sky.set(s, sky.home.add(0, s == c ? 0 : 20, 0, new Vector3d()), new Quaterniond(), new Vector3d(), new Vector3d()));
                });
                List<ServerSubLevel> parts = List.copyOf(sky.container.getAllSubLevels());
                sky.check(parts.size() == 2, "parts: %d", parts.size());
                sky.check(parts.stream().mapToInt(s -> WingForces.wingOf(s).size()).sum() == strips, "strips of the parts don't add up to %d", strips);
                for (ServerSubLevel s : parts) {
                    sky.check(sky.wake(s) == nose, "%s part turned to %s", s == c ? "the old" : "the new", sky.wake(s));
                    sky.drop(s);
                }
            }
        });
    }

    /** What a swivel bearing does with an aileron: two panels become a craft of their own, deeper than wide. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void anAileronOfItsOwnTakesItsCraftsDirection(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            sky.hang(c, 2);
            Direction nose = sky.wake(c).getOpposite();
            sky.until(c, "turned round", () -> sky.wake(c) == nose);
            List<BlockPos> take = List.of(sky.panels(c).get(12).rel().offset(sky.origin(c)), sky.panels(c).get(25).rel().offset(sky.origin(c)));
            ServerSubLevel aileron = SubLevelAssemblyHelper.assembleBlocks(sky.level, take.getFirst(), take, BoundingBox3i.from(take));
            sky.ready(aileron);
            sky.check(sky.wake(aileron) == nose, "the aileron flies %s", sky.wake(aileron));
        });
    }

    /** A wing built as a craft of its own, its sheet turned round by hand, merged into a hull with a tailplane that never flew. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aWingMergedIntoAHullBringsItsDirection(GameTestHelper helper) {
        fly(helper, sky -> {
            for (Rotation turn : new Rotation[] {Rotation.NONE, Rotation.CLOCKWISE_90}) {
                boolean along = turn == Rotation.NONE;
                ServerSubLevel wing = sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 12), List.of(), List.of()));
                WingDiagramEntity sheet = sky.hang(wing, 0);
                sky.ready(wing);
                Direction nose = sky.wake(wing).getOpposite();
                sky.turn(wing, sheet, 2, nose);
                // last, and held: left to itself it would glide off and keep the direction it flew in
                ServerSubLevel hull = sky.ready(along ? sky.assemble(box(9, 9, 0, 0, 4, 8), List.of(), box(-8, 9, -1, -1, 6, 6))
                        : sky.assemble(box(4, 8, 0, 0, 9, 9), List.of(), box(6, 6, -1, -1, -8, 9)));
                BlockPos tail = sky.panels(hull).getFirst().rel().offset(sky.origin(hull));
                SimAssemblyHelper.disassembleSubLevel(sky.level, wing, sky.panels(wing).getFirst().rel().offset(sky.origin(wing)),
                        along ? tail.offset(-9, 0, -4) : tail.offset(8, 0, -9), turn, false);
                sky.ready(hull);
                sky.check(sky.panels(hull).size() == 31, "the hull has %d panels", sky.panels(hull).size());
                sky.check(sky.wake(hull) == turn.rotate(nose), "merged %s it flies %s, the wing flew %s", turn, sky.wake(hull), nose);
                sky.clear();
            }
        });
    }

    /** The craft's only sheet hangs on the aileron, and it never flew: put back by its bearing, the sheet doesn't turn the craft. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void anAileronThatComesBackDoesntTurnItsCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            Direction wake = sky.wake(c);
            List<BlockPos> take = List.of(sky.panels(c).get(12).rel(), sky.panels(c).get(25).rel());
            BlockPos back = take.getFirst().offset(sky.origin(c));
            sky.hang(back, 0, UUID.randomUUID());
            sky.ready(c);
            ServerSubLevel aileron = sky.ready(sky.take(c, take));
            WingDiagramEntity sheet = WingDiagramEntity.peers(sky.level, sky.origin(aileron)).getFirst();
            sky.check(sky.wake(aileron) == wake && sheet.turns() != 0, "the aileron flies %s, its sheet shows %d", sky.wake(aileron), sheet.turns());
            SimAssemblyHelper.disassembleSubLevel(sky.level, aileron, sky.panels(aileron).getFirst().rel().offset(sky.origin(aileron)), back, Rotation.NONE, false);
            sky.ready(c);
            List<WingDiagramEntity> sheets = WingDiagramEntity.peers(sky.level, sky.origin(c));
            sky.check(sky.panels(c).stream().anyMatch(p -> p.rel().equals(take.getFirst())) && sheets.size() == 1, "not put back: %d sheets", sheets.size());
            sky.check(sky.wake(c) == wake && sheets.getFirst().turns() == 0, "the craft flies %s, its sheet shows %d", sky.wake(c), sheets.getFirst().turns());
        });
    }

    /** A craft with a swivel bearing and panels glued together beyond it, for the bearing to take. */
    static ServerSubLevel withBearing(Sky sky, List<BlockPos> flat, List<BlockPos> stone, BlockPos bearing, Direction facing, List<BlockPos> aileron, boolean outFirst) {
        List<BlockPos> all = new ArrayList<>(), out = new ArrayList<>();
        sky.put(all, stone, Blocks.STONE.defaultBlockState());
        sky.put(all, flat, panel(Direction.UP));
        sky.put(all, List.of(bearing), SimBlocks.SWIVEL_BEARING.getDefaultState().setValue(SwivelBearingBlock.FACING, facing));
        sky.put(out, aileron, panel(Direction.UP));
        sky.level.addFreshEntity(new SuperGlueEntity(sky.level, new AABB(aileron.getFirst()).minmax(new AABB(aileron.getLast()))));
        if (outFirst) {
            ((SwivelBearingBlockEntity) sky.level.getBlockEntity(bearing)).assemble();
        } else {
            all.addAll(out);
        }
        return SubLevelAssemblyHelper.assembleBlocks(sky.level, all.getFirst(), all, BoundingBox3i.from(all));
    }

    static SwivelBearingBlockEntity bearing(ServerSubLevel c) {
        for (var actor : c.getPlot().getBlockEntityActors()) {
            if (actor instanceof SwivelBearingBlockEntity b) {
                return b;
            }
        }
        throw new IllegalStateException("no bearing");
    }

    /** The craft a bearing has put out. */
    static ServerSubLevel out(Sky sky, ServerSubLevel c) {
        return (ServerSubLevel) sky.container.getSubLevel(bearing(c).getSubLevelID());
    }

    /** A real bearing, its aileron put out on the ground or in the air: both go one way, whichever of their sheets is turned. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void anAileronOnABearingGoesTheCraftsWay(GameTestHelper helper) {
        fly(helper, sky -> {
            for (boolean outFirst : new boolean[] {false, true}) {
                ServerSubLevel c = withBearing(sky, box(0, 1, 0, 0, 0, 8), box(-3, 10, -1, -1, 4, 4), HOME.offset(1, 0, 9), Direction.SOUTH,
                        outFirst ? box(0, 1, 0, 0, 10, 10) : box(1, 1, 0, 0, 10, 12), outFirst); // 2 x 1: flies sideways by itself
                sky.ready(c);
                Direction wake = sky.wake(c);
                if (!outFirst) {
                    bearing(c).assemble();
                }
                ServerSubLevel aileron = out(sky, c);
                sky.ready(c);
                sky.check(sky.panels(aileron).size() == (outFirst ? 2 : 1), "the bearing took %d panels", sky.panels(aileron).size()); // assembled by hand the craft leaves the glue behind
                sky.check(sky.wake(aileron) == wake, "the aileron flies %s, the craft %s", sky.wake(aileron), wake);
                sky.turn(c, sky.hang(c, 0), 2, wake.getOpposite());
                sky.ready(c);
                sky.check(sky.wake(aileron) == wake.getOpposite(), "the craft's sheet turned: the aileron flies %s", sky.wake(aileron));
                WingDiagramEntity own = sky.hang(aileron, 0);
                sky.ready(c);
                sky.check(sky.wake(c) == wake.getOpposite() && sky.wake(aileron) == wake.getOpposite(), "a sheet that just came turned them");
                own.setTurns(own.turns() + 2);
                sky.ready(c);
                sky.check(sky.wake(c) == wake && sky.wake(aileron) == wake, "the aileron's sheet turned: it flies %s, the craft %s", sky.wake(aileron), sky.wake(c));
                sky.clear();
            }
        });
    }

    /** Landed on another heading, taken apart with its aileron still out, the sheet turned on the ground, assembled anew: one way in the world. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void anAileronLeftOutGoesTheNewCraftsWay(GameTestHelper helper) {
        fly(helper, sky -> {
            for (Rotation landed : new Rotation[] {Rotation.NONE, Rotation.CLOCKWISE_90}) {
                List<BlockPos> flat = box(0, 1, 0, 0, 0, 8), stone = box(-3, 10, -1, -1, 4, 4);
                ServerSubLevel c = withBearing(sky, flat, stone, HOME.offset(1, 0, 9), Direction.SOUTH, box(1, 1, 0, 0, 10, 12), true);
                sky.ready(c);
                ServerSubLevel aileron = out(sky, c);
                Direction wake = sky.wake(c), own = sky.wake(aileron);
                WingDiagramEntity sheet = sky.hang(c, 0);
                sky.ready(c);
                SimAssemblyHelper.disassembleSubLevel(sky.level, c, sheet.getPos().below(), HOME, landed, false);
                List<BlockPos> all = new ArrayList<>(List.of(HOME));
                box(-14, 14, -1, 0, -14, 14).stream().filter(p -> !p.equals(HOME) && !sky.level.getBlockState(p).isAir()).forEach(all::add);
                sky.check(all.size() == flat.size() + stone.size() + 1, "on the ground: %d blocks", all.size());
                WingDiagramEntity.peers(sky.level, HOME).getFirst().setTurns(2);
                ServerSubLevel again = SubLevelAssemblyHelper.assembleBlocks(sky.level, HOME, all, BoundingBox3i.from(all));
                sky.ready(again);
                sky.check(sky.wake(again) == landed.rotate(wake.getOpposite()), "the craft flies %s, first %s", sky.wake(again), wake);
                sky.check(out(sky, again) == aileron && sky.wake(aileron) == own.getOpposite(), "landed %s: the aileron flies %s, first %s", landed, sky.wake(aileron), own);
                sky.clear();
            }
        });
    }

    /** A rotor on a bearing that faces up goes by its blades, laid along the fuselage; the craft by its tailplane. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aRotorGoesItsOwnWay(GameTestHelper helper) {
        fly(helper, sky -> {
            for (boolean outFirst : new boolean[] {false, true}) {
                ServerSubLevel c = withBearing(sky, box(9, 9, 0, 0, 2, 6), box(-6, 9, -1, -1, 4, 4), HOME.offset(0, 0, 4), Direction.UP, box(-4, 4, 1, 1, 4, 4), outFirst);
                if (!outFirst) {
                    // assembled by hand the craft left the glue behind
                    sky.level.addFreshEntity(new SuperGlueEntity(sky.level, new AABB(bearing(c).getBlockPos().above()).inflate(4, 0, 0)));
                    sky.ready(c);
                    sky.check(sky.wake(c).getAxis() == Direction.Axis.Z, "the whole goes by its rotor");
                    bearing(c).assemble();
                }
                sky.ready(c);
                ServerSubLevel rotor = out(sky, c);
                sky.check(sky.panels(rotor).size() == 9, "the bearing took %d panels", sky.panels(rotor).size());
                sky.check(sky.wake(rotor).getAxis() == Direction.Axis.Z && sky.wake(c).getAxis() == Direction.Axis.X, "the rotor flies %s, the craft %s", sky.wake(rotor), sky.wake(c));
                Direction blades = sky.wake(rotor);
                sky.turn(c, sky.hang(c, 0), 2, sky.wake(c).getOpposite());
                sky.ready(c);
                sky.check(sky.wake(rotor) == blades, "the craft's sheet turned the rotor to %s", sky.wake(rotor));
                Direction flies = sky.wake(c);
                WingDiagramEntity own = sky.hang(rotor, 0);
                sky.ready(c);
                own.setTurns(own.turns() + 2);
                sky.ready(c);
                sky.check(sky.wake(rotor) == blades.getOpposite() && sky.wake(c) == flies, "the rotor's sheet turned: it flies %s, the craft %s", sky.wake(rotor), sky.wake(c));
                sky.clear();
            }
        });
    }

    /** The only sheet hangs on a blade: put out, the rotor doesn't take the craft's turns; put back, turned or flown sideways, the craft not the rotor's. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aSheetOnARotorIsItsAlone(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = withBearing(sky, box(9, 9, 0, 0, 2, 6), box(-6, 9, -1, -1, 4, 4), HOME.offset(0, 0, 4), Direction.UP, box(-4, 4, 1, 1, 4, 4), false);
            BlockPos hub = bearing(c).getBlockPos().above();
            sky.level.addFreshEntity(new SuperGlueEntity(sky.level, new AABB(hub).inflate(4, 0, 0)));
            sky.ready(c);
            WingDiagramEntity sheet = sky.hang(hub.west(3), 0, UUID.randomUUID());
            sky.ready(c);
            sky.turn(c, sheet, 1, sky.wake(c).getClockWise());
            Direction wake = sky.wake(c);
            bearing(c).assemble();
            sky.ready(c);
            sky.check(sky.wake(out(sky, c)).getAxis() == Direction.Axis.Z && sheet.turns() == 0, "put out the rotor flies %s, its sheet shows %d", sky.wake(out(sky, c)), sheet.turns());
            sky.check(sky.wake(c) == wake, "the rotor put out: the craft flies %s, not %s", sky.wake(c), wake);
            sky.clear();
            for (boolean turned : new boolean[] {true, false}) {
                List<BlockPos> wing = box(-1, 1, 0, 0, -6, 3);
                wing.addAll(box(-1, 1, 0, 0, 5, 14));
                ServerSubLevel d = withBearing(sky, wing, box(-6, 9, -1, -1, 4, 4), HOME.offset(0, 0, 4), Direction.UP, box(-4, 4, 1, 1, 4, 4), true);
                sky.ready(d);
                ServerSubLevel rotor = out(sky, d);
                Direction flies = sky.wake(d), blades = sky.wake(rotor);
                WingDiagramEntity own = sky.hang(rotor, 0);
                sky.ready(d);
                if (turned) {
                    own.setTurns(2);
                } else {
                    for (ServerSubLevel s : List.of(d, rotor)) {
                        sky.set(s, new Vector3d(s.logicalPose().position()), new Quaterniond(), new Vector3d(0, 0, -blades.getStepZ() * 10), new Vector3d());
                    }
                    WingForces.onPrePhysicsTick(new ForgeSablePrePhysicsTickEvent(sky.system, 0.025));
                }
                sky.ready(d);
                sky.check(rotor.getUserDataTag().contains("create_aerospace:wake"), "the rotor keeps no direction of its own");
                bearing(d).disassemble();
                sky.ready(d);
                sky.check(sky.panels(d).size() == 69 && sky.wake(d) == flies, "turned %b: the rotor put back (%d panels in all), the craft flies %s, not %s", turned, sky.panels(d).size(), sky.wake(d), flies);
                sky.clear();
            }
        });
    }

    /** An aileron with a sheet on it, tried on its bearing before the hull has a wing: the wing says where the craft flies. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aSheetHungOnAnAileronSaysNothingToItsHull(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> stone = box(-3, 10, -1, -1, 4, 4);
            ServerSubLevel c = withBearing(sky, List.of(), stone, HOME.offset(1, -1, 5), Direction.SOUTH, box(0, 1, -1, -1, 6, 6), true);
            sky.ready(c);
            ServerSubLevel aileron = out(sky, c);
            Direction alone = sky.wake(aileron);
            sky.hang(aileron, 0);
            sky.ready(c);
            box(0, 1, 0, 0, 0, 8).forEach(p -> sky.level.setBlock(p.subtract(stone.getFirst()).offset(sky.origin(c)), panel(Direction.UP), 3));
            sky.ready(c);
            sky.check(alone.getAxis() == Direction.Axis.Z && sky.wake(c).getAxis() == Direction.Axis.X, "the aileron said %s, the craft flies %s", alone, sky.wake(c));
            sky.check(sky.wake(aileron) == sky.wake(c), "the aileron flies %s", sky.wake(aileron));
        });
    }

    /** A bearing on a bare arm on a bearing; the flap built on the plate of the outer one once that is out. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFlapOnABareArmGoesTheCraftsWay(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> arm = List.of(HOME.offset(1, 0, 10));
            ServerSubLevel c = withBearing(sky, box(0, 1, 0, 0, 0, 8), box(-3, 10, -1, -1, 4, 4), HOME.offset(1, 0, 9), Direction.SOUTH, arm, true);
            sky.ready(c);
            Direction wake = sky.wake(c);
            ServerSubLevel first = out(sky, c);
            sky.level.setBlock(sky.panels(first).getFirst().rel().offset(sky.origin(first)), SimBlocks.SWIVEL_BEARING.getDefaultState().setValue(SwivelBearingBlock.FACING, Direction.SOUTH), 3);
            sky.ready(c);
            bearing(first).assemble();
            sky.ready(c);
            ServerSubLevel flap = out(sky, first);
            BlockPos plate = bearing(first).getPlatePos();
            for (int x = 0; x < 2; x++) { // 2 x 1: flies sideways by itself
                sky.level.setBlock(plate.offset(-x, 0, 1), panel(Direction.UP), 3);
            }
            sky.ready(c);
            sky.check(sky.panels(first).isEmpty() && sky.panels(flap).size() == 2, "the arm has %d panels, the flap %d", sky.panels(first).size(), sky.panels(flap).size());
            sky.turn(c, sky.hang(c, 0), 2, wake.getOpposite());
            sky.ready(c);
            sky.check(sky.wake(flap) == wake.getOpposite(), "the flap flies %s, the craft %s", sky.wake(flap), sky.wake(c));
        });
    }

    /** Built and merged from parts whose panels say another way by themselves: the finished craft flies as if built at once. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void partsDontSayWhereTheFinishedCraftFlies(GameTestHelper helper) {
        fly(helper, sky -> {
            // an aileron tried on its bearing before there is a wing
            ServerSubLevel c = sky.ready(sky.assemble(box(0, 1, -1, -1, 5, 5), List.of(), box(-3, 10, -1, -1, 4, 4)));
            Direction alone = sky.wake(c);
            List<BlockPos> two = sky.columns(c, 0, 0);
            BlockPos corner = two.getFirst().offset(0, 1, -7);
            ServerSubLevel aileron = sky.ready(sky.take(c, two));
            SimAssemblyHelper.disassembleSubLevel(sky.level, aileron, sky.panels(aileron).getFirst().rel().offset(sky.origin(aileron)), two.getFirst().offset(sky.origin(c)), Rotation.NONE, false);
            sky.ready(c);
            sky.check(sky.panels(c).size() == 2, "not put back: %d panels", sky.panels(c).size());
            box(0, 1, 0, 0, 0, 12).forEach(p -> sky.level.setBlock(corner.offset(p.subtract(HOME)).offset(sky.origin(c)), panel(Direction.UP), 3));
            sky.ready(c);
            sky.check(alone.getAxis() == Direction.Axis.Z && sky.wake(c).getAxis() == Direction.Axis.X, "the aileron says %s, the finished craft flies %s", alone, sky.wake(c));
            sky.clear();
            // a section with a sheet of its own, untouched or turned to fly the craft's way, put onto a craft that never flew
            for (boolean turned : new boolean[] {false, true}) {
                ServerSubLevel part = sky.ready(sky.assemble(box(0, 1, 0, 0, 13, 13), List.of(), List.of()));
                Direction wake = WingAssembly.turned(sky.wake(part), 3);
                WingDiagramEntity sheet = sky.hang(part, 0);
                sky.ready(part);
                if (turned) {
                    sky.turn(part, sheet, 3, wake);
                }
                ServerSubLevel whole = sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 12), List.of(), box(-8, 9, -1, -1, 6, 6))); // last, as above
                sky.check(sky.wake(whole) == wake, "the craft flies %s before", sky.wake(whole));
                BlockPos to = sky.panels(whole).get(12).rel().offset(0, 0, 1).offset(sky.origin(whole));
                SimAssemblyHelper.disassembleSubLevel(sky.level, part, sky.panels(part).getFirst().rel().offset(sky.origin(part)), to, Rotation.NONE, false);
                sky.ready(whole);
                List<WingDiagramEntity> sheets = WingDiagramEntity.peers(sky.level, sky.origin(whole));
                sky.check(sky.panels(whole).size() == 28 && sheets.size() == 1, "not put on: %d panels, %d sheets", sky.panels(whole).size(), sheets.size());
                sky.check(sky.wake(whole) == wake && sheets.getFirst().turns() == 0, "turned %b: the craft flies %s, not %s; its sheet shows %d", turned, sky.wake(whole), wake, sheets.getFirst().turns());
                sky.clear();
            }
        });
    }

    /** The wing taken off to be rebuilt, the sheet on the fin turned meanwhile: the new wing flies that way. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aTurnWithoutAWingIsHeardLater(GameTestHelper helper) {
        fly(helper, sky -> {
            for (boolean hungBefore : new boolean[] {true, false}) {
                ServerSubLevel c = sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 12), box(9, 9, 0, 1, 6, 6), box(-8, 9, -1, -1, 6, 6)));
                Direction wake = sky.wake(c);
                WingDiagramEntity sheet = hungBefore ? sky.place(c, sky.fin(c), Direction.SOUTH) : null;
                sky.send(c, 15);
                sky.tick(c);
                List<BlockPos> flat = sky.panels(c).stream().filter(p -> p.axes().facing() == Direction.UP).map(p -> p.rel().offset(sky.origin(c))).toList();
                flat.forEach(p -> sky.level.setBlock(p, Blocks.AIR.defaultBlockState(), 3));
                if (!hungBefore) {
                    sheet = sky.place(c, sky.fin(c), Direction.SOUTH);
                }
                sky.ready(c);
                sky.check(c.getUserDataTag().contains("create_aerospace:wake"), "it didn't fly");
                sheet.setTurns(2);
                sky.ready(c);
                sky.check(!c.getUserDataTag().contains("create_aerospace:wake"), "loaded before it has a wing, it would fly its old way");
                flat.forEach(p -> {
                    sky.level.setBlock(p, panel(Direction.UP), 3);
                    sky.set(c, sky.home, new Quaterniond(), new Vector3d(), new Vector3d());
                    sky.container.tick();
                });
                sky.ready(c);
                sky.check(sky.wake(c) == wake.getOpposite() && sheet.turns() == 2, "flies %s, at first %s; the sheet shows %d", sky.wake(c), wake, sheet.turns());
                sky.clear();
            }
        });
    }

    /** The whole wing taken off a hull that keeps none, half a wing, a part of a part: each flies on the way the whole did. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aPartKeepsTheDirectionWhateverStays(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 12), List.of(), box(-8, 9, -1, -1, 6, 6)));
            Direction nose = sky.wake(c).getOpposite();
            WingDiagramEntity sheet = sky.hang(c, 0);
            sky.ready(c);
            sky.turn(c, sheet, 2, nose);
            sheet.discard();
            sky.ready(c);
            ServerSubLevel wing = sky.ready(sky.take(c, sky.columns(c, 0, 12)));
            sky.check(sky.wake(wing) == nose, "the wing off its hull flies %s", sky.wake(wing));
            // a part of a part, both made between two steps
            ServerSubLevel half = sky.take(wing, sky.columns(wing, 9, 12)), tip = sky.take(half, sky.columns(half, 3, 3));
            sky.ready(half);
            sky.ready(tip);
            sky.check(sky.wake(half) == nose && sky.wake(tip) == nose, "half flies %s, its tip %s", sky.wake(half), sky.wake(tip));
            sky.clear();
            // never flown, both halves taken at once: what stays is deeper than wide, and says another direction by itself
            ServerSubLevel whole = sky.ready(sky.assemble(box(0, 1, 0, 0, 0, 12), List.of(), box(-8, 9, -1, -1, 6, 6)));
            Direction wake = sky.wake(whole);
            for (ServerSubLevel part : List.of(sky.take(whole, sky.columns(whole, 7, 12)), sky.take(whole, sky.columns(whole, 0, 5)))) {
                sky.ready(part);
                sky.check(sky.wake(part) == wake, "a half flies %s", sky.wake(part));
            }
            sky.ready(whole);
            sky.check(WingAssembly.defaultWake(sky.snapshot(whole).panels()).getAxis() != wake.getAxis(), "the test's middle says the same direction");
            sky.check(sky.wake(whole) == wake, "the middle flies %s", sky.wake(whole));
        });
    }

    // ---- what goes wrong -------------------------------------------------------------------------------------------

    /** One craft's wing fails: the server goes on, the others fly, it stays off, and a change to its panels while it moves tries again. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aFaultStaysWithItsCraft(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel broken = sky.glider(), other = sky.glider();
            Vector3d beside = new Vector3d(sky.home).add(0, 0, 60);
            LiftingSystem good = WingForces.wingOf(broken);
            LiftingSystem bad = LiftingSystem.of(IntStream.range(0, good.size()).mapToObj(good::strip).toList(), good.wake());
            Object strips = field(LiftingSystem.class, "strips", f -> f.get(bad));
            slot(broken).submit(() -> new WingForces.Built(bad, 0));
            for (int round = 0; round < 3; round++) {
                Object now = round == 1 ? strips : null; // nothing can be worked out without them; in round 1 it is whole again
                field(LiftingSystem.class, "strips", f -> {
                    f.set(bad, now);
                    return null;
                });
                if (round == 2) {
                    sky.at(broken, sky.panels(broken).getFirst().rel()).setData(AeroPanelData.DEFAULT);
                }
                LiftingSystem was = round == 0 ? good : round == 1 ? null : bad;
                sky.repeat(() -> WingForces.wingOf(broken) != was, () -> {
                    sky.set(broken, sky.home, new Quaterniond(), new Vector3d(-20, 0, 0), new Vector3d());
                    sky.set(other, beside, new Quaterniond(), new Vector3d(-20, 0, 0), new Vector3d()); // or it falls out of the world if this takes long
                    sky.tick(broken);
                });
                sky.set(broken, sky.home, new Quaterniond(), new Vector3d(-20, 0, 0), new Vector3d());
                sky.set(other, beside, new Quaterniond(), new Vector3d(-20, 0, 0), new Vector3d());
                for (int i = 0; i < 20; i++) {
                    sky.tick(broken);
                    sky.system.getPipeline().teleport(other, beside, new Quaterniond(other.logicalPose().orientation()));
                }
                double fell = sky.velocity(broken).y;
                sky.check(round < 2 ? fell < -10 : fell > -6, "round %d: the broken craft at %.2f m/s", round, fell);
                sky.check(sky.velocity(other).y > -6, "round %d: the other craft at %.2f m/s", round, sky.velocity(other).y);
            }
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 400)
    public static void aCraftGetsOverAVelocityThatIsntANumber(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerSubLevel c = sky.glider();
            sky.send(c, 17);
            sky.tick(c);
            sky.system.getPipeline().addLinearAndAngularVelocity(c, new Vector3d(Double.NaN, 0, 0), new Vector3d());
            for (int i = 0; i < 10; i++) {
                sky.container.tick();
            }
            sky.check(!c.isRemoved(), "the craft is gone");
            sky.send(c, 17);
            for (int i = 0; i < 40; i++) {
                sky.tick(c);
            }
            sky.check(sky.velocity(c).isFinite() && sky.velocity(c).y > -7, "doesn't fly: %s", sky.velocity(c));
        });
    }
}
