package io.github.mindbound.createaerospace.cockpit.client;

import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.network.client.ClientSableInterpolationState;
import dev.ryanhcode.sable.network.client.SubLevelSnapshotInterpolator.Snapshot;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.aero.Readings;
import io.github.mindbound.createaerospace.aero.Readings.Attitude;
import io.github.mindbound.createaerospace.aero.Readings.Motion;
import io.github.mindbound.createaerospace.aero.Readings.Place;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.wing.WingForces;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * How a craft flies at one console, for all instruments on it, worked out by the client from what it is told anyway. Attitude and height are those of the craft as drawn in
 * this frame. Speeds and what is felt come from the places the server sent, once a tick, and are eased; Sable's own velocity on the client jumps. They are kept in the
 * craft's axes, or in a turn the easing would let them lag to one side.
 */
final class Flight {

    /** @param known whether there is a reading at all */
    record Shown(double airspeed, double climb, double turn, double ball, double height, Attitude attitude, boolean known) {}

    /** In a blueprint, a list, Ponder: something to look at. */
    private static final Shown PICTURE = new Shown(21, 1.6, 14, 2.5, 146, new Attitude(43, 5, 18), true);
    /** On a contraption of Create, which turns and moves without its blocks knowing. */
    private static final Shown NOTHING = new Shown(0, 0, 0, 0, 0, new Attitude(0, 0, 0), false);
    private static final Vector3D UP = Vector3D.PLUS_J;
    /** How long a needle takes for most of the way, in seconds. */
    private static final double SPEED = 0.15, CLIMB = 0.35, TURN = 0.25, BALL = 0.4;

    private static final Map<PanelBlockEntity, Flight> ALL = new WeakHashMap<>(); // each by its console, which it doesn't hold

    private final Vector3d point; // measured here, in the console's own block
    private final Attitude[] last = new Attitude[4];
    private long tick = Long.MIN_VALUE, nanos;
    private int newest = Integer.MIN_VALUE; // the last snapshot worked in
    private Motion motion = Motion.REST;
    private double gravity;
    private Vector3D air = Vector3D.ZERO, felt = UP, shownAir, shownFelt; // through the air as an airspeed indicator has it, and what is felt; the craft's axes
    private double climb, turn, shownClimb, shownTurn;

    private Flight(Vec3 point) {
        this.point = new Vector3d(point.x, point.y, point.z);
    }


    static Shown of(PanelBlockEntity console, InstrumentPart part, float partialTick) {
        if (console.getLevel() instanceof VirtualRenderWorld) {
            return NOTHING;
        }
        // a console that is only shown somewhere has a level too, and a place that isn't its own
        if (!(console.getLevel() instanceof ClientLevel level) || !(level.getBlockEntity(console.getBlockPos()) instanceof PanelBlockEntity there) || !there.consoles().contains(console)) {
            return PICTURE;
        }
        Vec3 here = console.getBlockPos().getCenter();
        ClientSubLevel craft = Sable.HELPER.getContainingClient(console.getBlockPos());
        return ALL.computeIfAbsent(console, c -> new Flight(here)).show(level, craft, part.nose().ahead(console.getBlockState(), part.side()), partialTick);
    }

    private Shown show(ClientLevel level, @Nullable ClientSubLevel craft, Direction ahead, float partialTick) {
        if (level.getGameTime() != tick) {
            tick = level.getGameTime();
            look(level, craft);
        }
        ease();
        Vector3D nose = new Vector3D(ahead.getStepX(), 0, ahead.getStepZ()), aheadInWorld = nose, up = UP;
        double height = point.y;
        if (craft != null) {
            Pose3dc pose = craft.renderPose(partialTick);
            aheadInWorld = of(pose.transformNormal(new Vector3d(ahead.getStepX(), 0, ahead.getStepZ())));
            up = of(pose.transformNormal(new Vector3d(0, 1, 0)));
            height = pose.transformPosition(new Vector3d(point)).y;
        }
        int way = ahead.get2DDataValue();
        last[way] = Readings.attitude(aheadInWorld, up, last[way] == null ? new Attitude(0, 0, 0) : last[way]);
        return new Shown(shownAir.dotProduct(nose), shownClimb, shownTurn, Readings.ball(shownFelt, nose, UP, gravity), height, last[way], true);
    }

    private void look(ClientLevel level, @Nullable ClientSubLevel craft) {
        Vector3D down = of(DimensionPhysicsData.getGravity(level)), wind = of(WingForces.wind(level, point));
        gravity = down.getNorm();
        Vector3d place = new Vector3d(point);
        if (craft == null) {
            motion = Motion.REST;
        } else {
            move(level, craft);
            craft.logicalPose().transformPosition(place);
        }
        Vector3D way = Readings.throughTheAir(motion.velocity(), wind, DimensionPhysicsData.getAirPressure(level, place)), weight = Readings.felt(motion.acceleration(), down);
        climb = motion.velocity().getY();
        turn = Readings.turn(motion.spin());
        air = craft == null ? way : aboard(craft, way);
        felt = craft == null ? weight : aboard(craft, weight);
    }

    private static Vector3D aboard(ClientSubLevel craft, Vector3D v) {
        return of(craft.logicalPose().transformNormalInverse(new Vector3d(v.getX(), v.getY(), v.getZ())));
    }

    // The server sends a craft's place each tick while it moves, and nothing once it stands. When everything stutters the pointer waits for the newest place
    // of any craft, so one that lies well behind the pointer stands; until that is clear the last motion holds, and so it does over one that can't be.
    private void move(ClientLevel level, ClientSubLevel craft) {
        List<Snapshot> buffer = craft.getInterpolator().buffer;
        ClientSableInterpolationState state = SubLevelContainer.getContainer(level).getInterpolation();
        synchronized (buffer) {
            int n = buffer.size();
            if (n < 3 || state.isStopped() || state.getTickPointer() > buffer.get(n - 1).gameTick() + 2) {
                motion = Motion.REST;
                newest = Integer.MIN_VALUE;
            } else if (buffer.get(n - 1).gameTick() != newest) {
                newest = buffer.get(n - 1).gameTick();
                Motion now = Readings.motion(place(buffer.get(n - 3)), place(buffer.get(n - 2)), place(buffer.get(n - 1)));
                motion = now.isPossible() ? now : motion;
            }
        }
    }

    private Place place(Snapshot s) {
        Quaterniondc q = s.pose().orientation();
        return new Place(s.gameTick() / 20.0, of(s.pose().transformPosition(new Vector3d(point))), q.x(), q.y(), q.z(), q.w());
    }

    private void ease() {
        long now = System.nanoTime();
        double dt = shownAir == null ? Double.POSITIVE_INFINITY : (now - nanos) / 1e9;
        nanos = now;
        shownAir = eased(shownAir == null ? air : shownAir, air, dt / SPEED);
        shownFelt = eased(shownFelt == null ? felt : shownFelt, felt, dt / BALL);
        shownClimb += (climb - shownClimb) * -Math.expm1(-dt / CLIMB);
        shownTurn += (turn - shownTurn) * -Math.expm1(-dt / TURN);
    }

    private static Vector3D eased(Vector3D from, Vector3D to, double time) {
        double left = Math.exp(-time);
        return new Vector3D(left, from, 1 - left, to);
    }

    private static Vector3D of(Vector3d v) {
        return new Vector3D(v.x, v.y, v.z);
    }
}
