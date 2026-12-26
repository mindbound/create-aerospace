package io.github.mindbound.createaerospace.wing;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlock;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlockEntity;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.link_block.SwivelBearingPlateBlock;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.link_block.SwivelBearingPlateBlockEntity;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aero.FlightStep;
import io.github.mindbound.createaerospace.aero.Glide;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aero.Readings;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3dc;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The air's force on one craft's wings, put on it just before each of Sable's physics steps (two a tick). The craft's
 * panels are read again each time, so whatever changes them, in whatever way, gives it a new wing.
 */
public final class WingForces {

    // by the craft itself: Sable makes a new object when it loads one, and drops it when the craft goes. Server thread only.
    private static final Map<ServerSubLevel, WingForces> CRAFTS = new WeakHashMap<>();
    /** Slower than this (m/s and rad/s) a craft is at rest. */
    private static final double REST = 0.05;
    /** A craft at rest is asked again after so many steps, and keeps the push it had unless it changed by this share of its weight. */
    private static final double STIR = 0.05;
    private static final int LOOK_AGAIN = 20;
    /** A craft's blocks are gone through for their drag at most once in so many steps. */
    private static final int GO_THROUGH = 40;
    /**
     * Faster than this (m/s), and mostly nose first, a craft flies the way its wings face, and keeps that direction from
     * then on. Slower, it may be drifting while someone builds on it.
     */
    private static final double FLYING = 5;
    private static final String WAKE = "create_aerospace:wake";

    /** @param main the number of the main wing's strips */
    public record Built(LiftingSystem system, int main) {}

    private final WingSolver.Slot<Built> solver = new WingSolver.Slot<>();
    private final FlightStep step = new FlightStep();
    private List<WingPanels.Panel> panels = List.of();
    private @Nullable Direction base; // the direction the panels give by themselves
    private int turns = -1; // its sheets' turns from there; -1: no sheet
    private @Nullable Direction wake;
    private @Nullable LiftingSystem wing, turned; // as built, and with its flaps as they are now
    private int flaps, main;
    private record Rest(double area, double maxLift) {}

    // for the instruments, worked out while one asks: the main wing with its flaps at rest, and what that was asked for
    private final WingSolver.Slot<Rest> restSolver = new WingSolver.Slot<>();
    private @Nullable LiftingSystem asked;
    private Map<WingHinges.Hinge, Double> resting = Map.of();
    private double weight, density; // as of the last step
    // all of the craft that isn't wing: what it was when last looked at and which way it flew, and the drag that makes
    private final WingSolver.Slot<BodyDrag> bodySolver = new WingSolver.Slot<>();
    private CraftBody.@Nullable Stamp seen;
    private @Nullable CraftBody blocks;
    private @Nullable Direction through;
    private int wait; // steps until it may be looked at again
    private BodyDrag drag = BodyDrag.NONE;
    private boolean failed;
    // what the wind gives a craft at rest in each step, null while it moves, and the steps left until the wind is asked again.
    // Always the same, as Sable wakes a craft whose force changes
    private FlightStep.@Nullable Impulse held;
    private @Nullable Vector3d last; // where the craft was a step ago
    private int calm;

    private WingForces() {}

    /** The wing a craft (or the one a flap is part of) flies on now, its flaps at home, or null: none, or its first one isn't ready. */
    public static @Nullable LiftingSystem wingOf(ServerSubLevel craft) {
        WingForces f = CRAFTS.get(WingFlaps.isFlap(craft) ? WingFlaps.craftOf(craft) : craft);
        return f == null ? null : f.wing;
    }

    /** The drag of all of a craft that isn't wing, as it flies with it now; its place counts from the plot's centre block. */
    public static BodyDrag dragOf(ServerSubLevel craft) {
        WingForces f = CRAFTS.get(craft);
        return f == null ? BodyDrag.NONE : f.drag;
    }

    /** The way a craft's wings face now, in its plot's axes. */
    public static @Nullable Direction wakeOf(ServerSubLevel craft) {
        WingForces f = CRAFTS.get(craft);
        return f == null ? null : f.wake;
    }

    /**
     * How near a craft's main wing is to its stall.
     *
     * @param share how much of the lift it can give is in use, 1: it stalls; 0 at rest and while the air is too slow to fly on, under half the stall speed
     * @param speed at which it stalls in straight flight with its flaps as they rest, as {@link Readings#throughTheAir} counts speeds; what a sheet gives, at sea level
     */
    public record Stall(double share, double speed) {}

    /** Null: no wing, or not worked out yet. The first to ask starts that. */
    public static @Nullable Stall stallOf(ServerSubLevel craft) {
        WingForces f = CRAFTS.get(craft);
        return f == null || f.wing == null || f.failed ? null : f.stall(craft);
    }

    private @Nullable Stall stall(ServerSubLevel craft) {
        Map<WingHinges.Hinge, Double> rest = Map.copyOf(WingFlaps.angles(craft, true));
        if (asked != wing || !resting.equals(rest) && !restSolver.busy()) {
            LiftingSystem is = asked = wing;
            int its = main;
            resting = rest;
            restSolver.submit(() -> {
                WingFigures f = new WingFigures(WingFlaps.turned(is, rest), WingAssembly.UP, its);
                double most = Double.NaN, from = f.zeroLiftAngle(), step = (f.stallAngle() - from) / 40;
                for (int i = 1; i <= 40; i++) { // as Glide finds the sheet's: another surface may stall first
                    double lift = f.runtimeCoefficients(from + i * step)[0];
                    most = lift <= most ? most : lift;
                }
                return new Rest(f.area(), most);
            });
        }
        WingSolver.Result<Rest> made = restSolver.latest();
        if (made == null || made.value() == null || !(made.value().maxLift > 0)) {
            return null;
        }
        double area = made.value().area, most = made.value().maxLift, share = 0;
        // what comes from ahead, or from below as in a flat stalled fall; from the side it meets a raised wing at any angle, and lifts nothing
        double ahead = Math.max(0, -step.way().dotProduct(turned.wake())), down = step.way().dotProduct(WingAssembly.UP);
        if (held == null && step.loads().length == turned.size() && 4 * 0.5 * density * (ahead * ahead + down * down) * area * most > weight) {
            share = turned.share(step.loads(), main);
        }
        return new Stall(share, Readings.stallSpeed(weight, area, most));
    }

    /** The craft's panels as of the last physics step, from its plot's centre block: another list whenever one of them has changed. Null before its first. */
    static @Nullable List<WingPanels.Panel> panelsOf(ServerSubLevel craft) {
        WingForces f = CRAFTS.get(craft);
        return f == null ? null : f.panels;
    }

    public static void onPrePhysicsTick(ForgeSablePrePhysicsTickEvent event) {
        SubLevelPhysicsSystem system = event.getPhysicsSystem();
        // newest first: a part that just left a craft asks for the direction that had, before the craft looks at what is left of it
        for (ServerSubLevel craft : SubLevelContainer.getContainer(system.getLevel()).getAllSubLevels().reversed()) {
            if (craft.isRemoved() || WingFlaps.isFlap(craft)) { // a flap's force goes to its craft
                continue;
            }
            WingForces f = CRAFTS.computeIfAbsent(craft, c -> new WingForces());
            try {
                f.step(system, craft, event.getTimeStep());
            } catch (RuntimeException e) { // let through, it would stop the game, and again each time this world loads
                if (!f.failed) {
                    CreateAerospace.LOGGER.error("Craft {} gets no lift until its panels change", craft.getUniqueId(), e);
                }
                f.failed = true;
            }
        }
    }

    // ---- the flight direction --------------------------------------------------------------------------------------

    /**
     * The flight direction a craft keeps, in its plot's axes; null while it has none of its own and takes what its panels
     * give. That can turn by 90 degrees with one panel more or less (a tail shot off), so a craft keeps the direction a
     * player set on a sheet, the one it flew in, or the one it had when a part of its wings left it.
     */
    static @Nullable Direction kept(ServerSubLevel craft) {
        CompoundTag tag = craft.getUserDataTag();
        return tag != null && tag.contains(WAKE, Tag.TAG_BYTE) ? Direction.from2DDataValue(tag.getByte(WAKE)) : null;
    }

    // The direction of the craft this one broke off from (or was made a bearing's part of). If what is left of that one says
    // another by itself, it keeps its own from then on; else it may still be being built. Sable tells of it only at first.
    private static @Nullable Direction parents(ServerSubLevel craft) {
        if (craft.getSplitFromSubLevel() == null || !(SubLevelContainer.getContainer(craft.getLevel())
                .getSubLevel(craft.getSplitFromSubLevel()) instanceof ServerSubLevel parent)) {
            return null;
        }
        Direction wake = kept(parent);
        if (wake == null) {
            WingForces whole = CRAFTS.get(parent);
            wake = whole != null && whole.wake != null ? whole.wake : parents(parent); // one that broke off in this step itself
            Direction left = WingAssembly.defaultWake(WingPanels.onCraft(parent, parent.getPlot().getCenterBlock()));
            if (wake != null && left != null && left != wake) {
                keep(parent, wake);
            }
        }
        return wake;
    }

    // in the craft's own saved tag, which other mods write in too: a copy with our key set, never the tag Sable may be saving
    static void keep(ServerSubLevel craft, @Nullable Direction wake) {
        CompoundTag tag = craft.getUserDataTag();
        tag = tag == null ? new CompoundTag() : tag.copy();
        if (wake == null) {
            tag.remove(WAKE);
        } else {
            tag.putByte(WAKE, (byte) wake.get2DDataValue());
        }
        craft.setUserDataTag(tag);
    }

    /**
     * Where a craft hangs on another's swivel bearing. An aileron or a folding wing flies the holder's way, a rotor (on a
     * bearing that faces up or down) its own. {@code off}: quarter turns from the holder's axes to the craft's, which are the
     * same when the bearing puts it out, and no longer once the holder landed on another heading and was assembled anew.
     */
    private record Hinge(ServerSubLevel holder, boolean rotor, int off) {

        static @Nullable Hinge of(ServerSubLevel craft) {
            for (BlockEntitySubLevelActor actor : craft.getPlot().getBlockEntityActors()) {
                Iterable<SubLevel> on = actor instanceof SwivelBearingPlateBlockEntity plate ? plate.sable$getConnectionDependencies() : null;
                if (on == null || !(on.iterator().next() instanceof ServerSubLevel holder) || holder == craft) {
                    continue;
                }
                BlockPos plate = ((SwivelBearingPlateBlockEntity) actor).getBlockPos();
                for (BlockEntitySubLevelActor other : holder.getPlot().getBlockEntityActors()) {
                    if (other instanceof SwivelBearingBlockEntity bearing && plate.equals(bearing.getPlatePos())) {
                        Direction from = bearing.getBlockState().getValue(SwivelBearingBlock.FACING);
                        Direction to = ((SwivelBearingPlateBlockEntity) actor).getBlockState().getValue(SwivelBearingPlateBlock.FACING);
                        boolean rotor = from.getAxis() == Direction.Axis.Y;
                        return new Hinge(holder, rotor, rotor ? 0 : turns(from, to));
                    }
                }
            }
            return null;
        }

        /** The holder's way in the craft's axes; null while the holder has none. */
        @Nullable Direction way() {
            WingForces f = CRAFTS.get(holder);
            Direction way = f != null && f.wake != null ? f.wake : kept(holder);
            return way == null ? null : WingAssembly.turned(way, off);
        }
    }

    private static boolean ahead(Vector3dc v, Direction wake) {
        double ahead = -(v.x() * wake.getStepX() + v.z() * wake.getStepZ());
        return ahead > FLYING && ahead > 0.7 * v.length();
    }

    // through the air as well: carried along by the wind it isn't flying
    private static boolean flies(ServerSubLevel craft, BlockPos origin, Vector3dc v, Direction wake) {
        return ahead(v, wake) && ahead(v.sub(craft.logicalPose().transformNormalInverse(
                wind(craft.getLevel(), new Vector3d(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5))), new Vector3d()), wake);
    }

    private static int turns(Direction base, Direction wake) {
        return Math.floorMod(wake.get2DDataValue() - base.get2DDataValue(), 4);
    }

    /** The turns a sheet newly hung on a craft has to show; null when the craft has no direction of its own yet. */
    public static @Nullable Integer turnsFor(ServerSubLevel craft) {
        Direction kept = kept(craft), base = WingAssembly.defaultWake(WingPanels.onCraft(craft, craft.getPlot().getCenterBlock()));
        return kept == null || base == null ? null : turns(base, kept);
    }

    /** A new wing for the craft when its panels or its flight direction changed; {@code v}: its velocity, craft axes. */
    private void watch(ServerSubLevel craft, BlockPos origin, Vector3d v) {
        List<WingPanels.Panel> now = WingPanels.onCraft(craft, origin);
        boolean same = now.equals(panels);
        if (!same) {
            base = WingAssembly.defaultWake(now);
        }
        List<WingDiagramEntity> sheets = WingDiagramEntity.peers(craft.getLevel(), origin);
        // a player turns all of a craft's sheets at once: while one shows what they showed, another that differs only came aboard
        int shown = sheets.isEmpty() ? -1 : sheets.stream().anyMatch(s -> s.turns() == turns) ? turns : sheets.get(0).turns();
        Direction to = null, kept = kept(craft);
        Hinge hinge = Hinge.of(craft);
        boolean rotor = hinge != null && hinge.rotor();
        Direction led = hinge == null || rotor ? null : hinge.way();
        if (base != null) {
            if (kept == null && wake == null && !rotor && (kept = parents(craft)) != null) {
                keep(craft, kept);
            }
            Direction given = led != null ? led : kept;
            // sheets that were there and turned are a player's word; the first to come aboard only if the craft has no direction
            // yet, and what one that came with a part shows counts from that part's panels: it brings the part's direction, and a
            // rotor's bearing that took one along took the craft's, which isn't the rotor's
            boolean told = shown >= 0 && shown != turns && (turns >= 0 || given == null && !(rotor && sheets.get(0).way != null));
            Direction brought = told && turns < 0 && wake != null ? sheets.get(0).way : null;
            to = brought != null ? brought : told ? WingAssembly.turned(base, shown) : given != null ? given : base;
            if (told && turns >= 0 && hinge != null && !rotor) { // the craft it hangs on goes the same way
                keep(hinge.holder(), WingAssembly.turned(to, -hinge.off()));
            }
            if (kept != to && (kept != null || to != base || flies(craft, origin, v, to))) {
                keep(craft, kept = to);
            }
            int right = turns(base, to);
            for (WingDiagramEntity s : sheets) { // the panels' own direction may have changed under them
                s.setTurns(right);
                s.way = rotor ? hinge.way() : kept; // put back, a rotor's sheet leaves the craft its own
            }
            shown = sheets.isEmpty() ? -1 : right;
        } else {
            if (led != null && led != kept) { // a bare arm: for what hangs on it in turn
                keep(craft, kept = led);
            } else if (kept != null && turns >= 0 && shown >= 0 && shown != turns) {
                keep(craft, kept = null); // turned while there is no wing
            }
            if (kept == null) {
                shown = -1; // what a sheet shows by then is heard once there is a wing
            }
        }
        turns = shown;
        boolean flies = to == wake && isShapedAs(now, panels);
        if (!same) {
            panels = now;
        }
        wake = to;
        if (flies) { // a hinge set or moved is nothing to the wing
            return;
        }
        Direction flown = to;
        // shortcut: builds the sheet's figures too and drops them, split them off when large wings rebuild too slowly
        solver.submit(() -> {
            WingAssembly.Geometry g = flown == null ? null : WingAssembly.build(now, flown);
            return new Built(g == null ? null : g.system(), g == null ? -1 : g.reference());
        });
    }

    private static boolean isShapedAs(List<WingPanels.Panel> a, List<WingPanels.Panel> b) {
        for (int i = 0; i < a.size() && a.size() == b.size(); i++) {
            WingPanels.Panel p = a.get(i), q = b.get(i);
            if (!p.rel().equals(q.rel()) || !p.axes().equals(q.axes()) || !p.data().isShapedAs(q.data())) {
                return false;
            }
        }
        return a.size() == b.size();
    }

    /**
     * How the air itself moves at a place of the level or of a craft's plot, m/s along the world's axes: what the mods that make
     * wind have told Sable. On the client, too.
     */
    public static Vector3d wind(Level level, Vector3dc at) {
        Vector3d v = Sable.HELPER.getVelocity(level, at, new Vector3d());
        return v.sub(SubLevelHelper.getVelocityRelativeToAir(level, at, new Vector3d()));
    }

    // the wind at each strip: one reading a block, so that a gust under one wing tip rolls the craft
    private Vector3D[] winds(ServerLevel level, BlockPos origin) {
        Map<BlockPos, Vector3D> read = new HashMap<>();
        Vector3D[] winds = new Vector3D[wing.size()];
        for (int k = 0; k < winds.length; k++) {
            Vector3D p = wing.strip(k).quarterChord();
            winds[k] = read.computeIfAbsent(BlockPos.containing(p.getX(), p.getY(), p.getZ()).offset(origin),
                    b -> of(wind(level, new Vector3d(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5))));
        }
        return winds;
    }

    // Its body's drag worked out anew when that or the flight direction changed. Sable's mass moves in its last digits with every lamp that blinks, so the blocks
    // are gone through at most once a second, and only what is really another body goes to the solver
    private void look(ServerSubLevel craft, BlockPos origin) {
        if (wait > 0) {
            wait--;
        } else if (wake != null) {
            CraftBody.Stamp now = CraftBody.Stamp.of(craft);
            if (!now.equals(seen) || wake != through) {
                wait = GO_THROUGH;
                seen = now;
                CraftBody is = CraftBody.of(craft, origin);
                if (!is.equals(blocks) || wake != through) {
                    blocks = is;
                    through = wake;
                    Vector3D way = WingAssembly.vector(wake);
                    bodySolver.submit(() -> BodyDrag.of(is.boxes(), is.hulls(), way));
                }
            }
        }
        WingSolver.Result<BodyDrag> made = bodySolver.latest();
        if (made != null && made.error() == null && made.value() != drag) {
            drag = made.value();
        }
    }

    // ---- the force ------------------------------------------------------------------------------------------------

    private void step(SubLevelPhysicsSystem system, ServerSubLevel craft, double dt) {
        ServerLevel level = system.getLevel();
        BlockPos origin = craft.getPlot().getCenterBlock();
        RigidBodyHandle handle = system.getPhysicsHandle(craft);
        Vector3d v = handle.getLinearVelocity(new Vector3d()), w = handle.getAngularVelocity(new Vector3d());
        Quaterniondc q = craft.logicalPose().orientation();
        watch(craft, origin, q.transformInverse(v, new Vector3d()));
        WingSolver.Result<Built> built = solver.latest();
        if (built != null && built.error() == null && built.value().system != wing) { // the old wing flies on until the new one is ready, or if it can't be built
            wing = built.value().system;
            main = built.value().main;
            failed = false;
            calm = 0; // what is held is the old wing's
        }
        look(craft, origin);
        if (wing != null && (calm == 0 || flaps != WingFlaps.stamp(craft))) {
            flaps = WingFlaps.stamp(craft);
            turned = WingFlaps.turned(craft, wing);
            calm = 0;
        }
        WingFlaps.Whole body = WingFlaps.whole(craft); // the flaps' air pushes the craft, so it has to carry their weight along
        density = Glide.DENSITY_PER_PRESSURE * DimensionPhysicsData.getAirPressure(level, craft.logicalPose().position());
        Vector3dc gravity = DimensionPhysicsData.getGravity(level);
        weight = body == null ? 0 : body.mass() * gravity.length();
        // by the way it went: with a craft that stands on wheels or hangs on a rope, v is off by what gravity or they do in a step
        Vector3d at = new Vector3d(craft.logicalPose().position());
        double speed = last == null ? v.length() : at.distance(last) / dt;
        last = at;
        boolean rest = speed < REST && w.length() < REST && v.length() < 0.5;
        if (wing == null || failed || body == null || !(density > 0)) {
            held = null;
            calm = 0;
            step.reset();
            return;
        }
        if (!rest) {
            held = null;
            calm = 0;
        } else if (calm > 0) {
            calm--;
            give(craft, origin, held, dt);
            return;
        } else {
            step.reset();
        }
        Vector3D[] axes = {of(q.transform(new Vector3d(1, 0, 0))), of(q.transform(new Vector3d(0, 1, 0))), of(q.transform(new Vector3d(0, 0, 1)))};
        Matrix3dc i = body.inertia(); // symmetric
        double[][] inertia = {{i.m00(), i.m01(), i.m02()}, {i.m10(), i.m11(), i.m12()}, {i.m20(), i.m21(), i.m22()}};
        Vector3D[] winds = winds(level, origin);
        // the velocity read here runs ahead of the one Sable moves the craft with, by gravity over its solver's iterations
        double late = (1 - 1.0 / Math.max(1, system.getConfig().solverIterations)) / 2;
        Vector3D centre = of(body.centre()).subtract(new Vector3D(origin.getX(), origin.getY(), origin.getZ()));
        Vector3d off = body.centre().sub(craft.getMassTracker().getCenterOfMass(), new Vector3d()); // Sable's v is that of the craft without its flaps
        v.add(w.cross(q.transform(off, new Vector3d()), new Vector3d()));
        // shortcut: what Sable has already put on the craft in this step (Create sails, levitite) is in v and in what the step
        // learned, so it counts twice: about 1 % off with some sails, 4.5 % where they carry half the weight. Read v before
        // Sable's own forces if that ever shows
        // Sable slows every craft against the ground, as air at rest would; air that moves takes the craft along by as much, and pushes on its body. Not one that
        // stands or hardly moves on wheels: they only slow it, and a breeze would roll it away
        boolean rolls = speed < 2 && stands(level, craft, true);
        double felt = rolls ? speed * speed / 4 : 1;
        FlightStep.Impulse add = step.step(turned, new BodyDrag(drag.area() * felt, drag.at()), density, axes, centre, body.mass(), inertia, rest ? Vector3D.ZERO : of(v), of(w), winds,
                rest ? Vector3D.ZERO : of(gravity), dt, late);
        if (rest) {
            add = step.unyielding(centre, dt);
        }
        double slowed = body.mass() * DimensionPhysicsData.getUniversalDrag(level) * dt * felt;
        add = new FlightStep.Impulse(add.linear().add(of(q.transformInverse(to(FlightStep.mean(turned, winds))).mul(slowed))), add.angular());
        add = new FlightStep.Impulse(add.linear(), add.angular().add(of(off).crossProduct(add.linear()))); // about its own centre
        if (rest) {
            calm = LOOK_AGAIN;
            double stir = STIR * body.mass() * gravity.length() * dt;
            FlightStep.Impulse before = held == null ? FlightStep.Impulse.NONE : held;
            // shortcut: while a flap turns this is asked every tick, and so is whether a craft at rest touches nothing, 5 to 8 ms for the box of an
            // airship 100 blocks long: keep that answer for LOOK_AGAIN steps if a servo that moves slowly there ever shows in a profile
            held = add.linear().distance(before.linear()) > stir || add.angular().distance(before.angular()) > stir
                    || !rolls && !stands(level, craft, false) ? add : before; // what floats goes with every breeze
            add = held;
            if (add == FlightStep.Impulse.NONE) {
                step.reset();
            }
        }
        give(craft, origin, add, dt);
    }

    /**
     * Whether a craft, or one joined to it (landing gear on a bearing), is within reach of the world or of a craft apart from them, a
     * ship's deck; by wheels, whether one of their wheels is.
     */
    // shortcut: near is taken for on: a wall that touches an airship's box, or ground close below the wheels of a craft that hovers.
    // Ask Sable for the contacts if it ever tells them
    public static boolean stands(ServerLevel level, ServerSubLevel craft, boolean byWheels) {
        Collection<SubLevel> joined = SubLevelHelper.getConnectedChain(craft);
        for (SubLevel s : joined) {
            if (!byWheels) {
                if (near(level, joined, s.boundingBox().toMojang().inflate(0.1))) {
                    return true;
                }
                continue;
            }
            for (BlockEntitySubLevelActor actor : s.getPlot().getBlockEntityActors()) {
                // by name: Create: Mechanical Drive's mounts roll as Offroad's do, but aren't made from them
                if (actor instanceof BlockEntity mount
                        && BuiltInRegistries.BLOCK.getKey(mount.getBlockState().getBlock()).getPath().endsWith("wheel_mount")
                        // the largest wheel ends three blocks below the middle of its mount
                        && near(level, joined, AABB.ofSize(s.logicalPose().transformPosition(Vec3.atCenterOf(mount.getBlockPos())), 3, 7, 3))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean near(ServerLevel level, Collection<SubLevel> joined, AABB box) {
        if (!level.noBlockCollision(null, box)) {
            return true;
        }
        for (SubLevel other : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(box))) {
            if (!joined.contains(other) && !joined.contains(WingFlaps.craftOf(other))) {
                return true;
            }
        }
        return false;
    }

    private void give(ServerSubLevel craft, BlockPos origin, FlightStep.Impulse add, double dt) {
        if (add == FlightStep.Impulse.NONE) {
            return;
        }
        QueuedForceGroup lift = craft.getOrCreateQueuedForceGroup(ForceGroups.LIFT.get());
        lift.getForceTotal().applyLinearAndAngularImpulse(to(add.linear()), to(add.angular()));
        if (craft.isTrackingIndividualQueuedForces() && step.way().getNorm() > 0.1) {
            record(craft, lift, origin, step.way().normalize(), dt);
        }
    }

    /** Several strips' forces as one arrow, drawn where their sizes balance. */
    private static final class Arrow {
        private Vector3D force = Vector3D.ZERO, at = Vector3D.ZERO;
        private double size;

        void add(Vector3D f, Vector3D point) {
            force = force.add(f);
            at = at.add(f.getNorm(), point);
            size += f.getNorm();
        }

        void record(QueuedForceGroup group, BlockPos origin, double dt) {
            if (size > 0) {
                Vector3D p = at.scalarMultiply(1 / size);
                group.recordPointForce(to(p).add(origin.getX(), origin.getY(), origin.getZ()), to(force.scalarMultiply(dt)));
            }
        }
    }

    // For Simulated's contraption diagram: each surface's lift (square to the craft's way through the air) and drag (against it), an arrow each, and the drag of all the rest.
    private void record(ServerSubLevel craft, QueuedForceGroup lift, BlockPos origin, Vector3D way, double dt) {
        Map<Integer, Arrow[]> surfaces = new HashMap<>();
        LiftingSystem.StripLoad[] loads = step.loads();
        for (int k = 0; k < loads.length; k++) {
            Arrow[] s = surfaces.computeIfAbsent(wing.strip(k).wing(), w -> new Arrow[] {new Arrow(), new Arrow()});
            Vector3D force = loads[k].force(), along = way.scalarMultiply(force.dotProduct(way));
            s[0].add(force.subtract(along), loads[k].point());
            s[1].add(along, loads[k].point());
        }
        QueuedForceGroup against = craft.getOrCreateQueuedForceGroup(ForceGroups.DRAG.get());
        surfaces.values().forEach(s -> {
            s[0].record(lift, origin, dt);
            s[1].record(against, origin, dt);
        });
        Arrow body = new Arrow();
        body.add(step.drag(), drag.at());
        body.record(against, origin, dt);
    }

    private static Vector3D of(Vector3dc v) {
        return new Vector3D(v.x(), v.y(), v.z());
    }

    private static Vector3d to(Vector3D v) {
        return new Vector3d(v.getX(), v.getY(), v.getZ());
    }
}
