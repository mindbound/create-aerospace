package io.github.mindbound.createaerospace.cockpit;

import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.aero.Readings;
import io.github.mindbound.createaerospace.aero.Readings.Attitude;
import io.github.mindbound.createaerospace.aero.Readings.Place;
import io.github.mindbound.createaerospace.wing.WingForces;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How a craft flies, as a computer reads it off one of its cockpit plates: what the dials on that plate show, worked out on the server and not eased. The dials
 * themselves go by what the client knows ({@link io.github.mindbound.createaerospace.cockpit.client.Flight}). Server thread only.
 */
public final class FlightReadings {

    /** Final: graphs and scripts name them. */
    public static final List<String> NAMES = List.of("airspeed", "climb", "altitude", "height_over_ground", "heading", "pitch", "roll", "turn", "drift_ahead", "drift_right", "lift_share", "stall_speed");

    private static final double TICK = 0.05;
    private static final Attitude NONE = new Attitude(Double.NaN, Double.NaN, Double.NaN);

    /** What is kept of a craft: the ground under it, looked for once a tick at most, and for each way ahead the last heading and roll, which go on counting while its nose is straight up or down. */
    private static final class Kept {
        private final Clearance clearance = new Clearance();
        private final Attitude[] last = {NONE, NONE, NONE, NONE};
        private long tick = Long.MIN_VALUE;
        private double height;

        double under(ServerSubLevel craft) {
            if (tick != craft.getLevel().getGameTime()) {
                tick = craft.getLevel().getGameTime();
                height = clearance.of(craft.getLevel(), craft, craft.logicalPose());
            }
            return height;
        }
    }

    /** Its values hold their craft, so nothing here goes by itself. */
    private static final Map<ServerSubLevel, Kept> KEPT = new HashMap<>();

    private FlightReadings() {}

    public static void onServerStopped(ServerStoppedEvent event) {
        KEPT.clear();
    }

    /** The craft a plate is on; null: none. */
    public static @Nullable ServerSubLevel craft(PanelBlockEntity plate) {
        return Sable.HELPER.getContaining(plate) instanceof ServerSubLevel craft ? craft : null;
    }

    /** One of {@link #NAMES}; null: there is no such reading now. */
    public static @Nullable Double read(PanelBlockEntity plate, String name) {
        ServerSubLevel craft = craft(plate);
        if (craft == null) {
            return null;
        }
        Vec3 middle = plate.getBlockPos().getCenter();
        Vector3d at = new Vector3d(middle.x, middle.y, middle.z);
        double value = switch (name) {
            case "airspeed" -> Readings.throughTheAir(velocity(craft, at), of(WingForces.wind(craft.getLevel(), at)), DimensionPhysicsData.getAirPressure(craft.getLevel(), craft.logicalPose().transformPosition(new Vector3d(at)))).dotProduct(ahead(craft, plate));
            case "climb" -> velocity(craft, at).getY();
            case "altitude" -> craft.logicalPose().transformPosition(new Vector3d(at)).y;
            case "height_over_ground" -> kept(craft).under(craft);
            case "heading" -> attitude(craft, plate).heading();
            case "pitch" -> attitude(craft, plate).pitch();
            case "roll" -> attitude(craft, plate).roll();
            case "turn" -> Readings.turn(Readings.spin(place(craft.lastPose(), 0), place(craft.logicalPose(), TICK)));
            case "drift_ahead" -> drift(craft, plate).ahead();
            case "drift_right" -> drift(craft, plate).right();
            case "lift_share" -> WingForces.stallOf(craft) instanceof WingForces.Stall s ? s.share() : Double.NaN;
            case "stall_speed" -> WingForces.stallOf(craft) instanceof WingForces.Stall s ? s.speed() : Double.NaN;
            default -> Double.NaN;
        };
        return Double.isFinite(value) ? value : null;
    }

    private static Kept kept(ServerSubLevel craft) {
        KEPT.keySet().removeIf(SubLevel::isRemoved);
        return KEPT.computeIfAbsent(craft, c -> new Kept());
    }

    private static Attitude attitude(ServerSubLevel craft, PanelBlockEntity plate) {
        Attitude[] last = kept(craft).last;
        int way = ahead(plate).get2DDataValue();
        return last[way] = Readings.attitude(ahead(craft, plate), up(craft), last[way]);
    }

    private static Readings.Drift drift(ServerSubLevel craft, PanelBlockEntity plate) {
        return Readings.drift(velocity(craft, new Vector3d(craft.logicalPose().rotationPoint())), ahead(craft, plate), up(craft)); // its middle: a turn on the spot goes nowhere
    }

    /** Over the last tick, out of where the place was: Sable's own velocity runs ahead of the way a craft goes. */
    private static Vector3D velocity(ServerSubLevel craft, Vector3d inPlot) {
        return of(craft.logicalPose().transformPosition(new Vector3d(inPlot)).sub(craft.lastPose().transformPosition(new Vector3d(inPlot))).div(TICK));
    }

    private static Vector3D ahead(ServerSubLevel craft, PanelBlockEntity plate) {
        return turned(craft, ahead(plate));
    }

    /** As for the block's first dial that can be told where the nose is. */
    private static Direction ahead(PanelBlockEntity plate) {
        return plate.consoles().stream().flatMap(c -> c.getLayout().elements().stream()).filter(e -> e instanceof InstrumentPart p && p.instrument.needsNose).findFirst()
                .map(e -> ((InstrumentPart) e).nose().ahead(plate.getBlockState(), 0)).orElse(plate.getBlockState().getValue(PlateBlock.AHEAD));
    }

    private static Vector3D up(ServerSubLevel craft) {
        return turned(craft, Direction.UP);
    }

    private static Vector3D turned(ServerSubLevel craft, Direction way) {
        return of(craft.logicalPose().transformNormal(new Vector3d(way.getStepX(), way.getStepY(), way.getStepZ())));
    }

    private static Place place(Pose3dc pose, double time) {
        Quaterniondc q = pose.orientation();
        return new Place(time, Vector3D.ZERO, q.x(), q.y(), q.z(), q.w()); // where it is doesn't count for how it turns
    }

    private static Vector3D of(Vector3d v) {
        return new Vector3D(v.x, v.y, v.z);
    }
}
