package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.hipparchus.util.FastMath;

/**
 * What flight instruments show, worked out from where a craft is and how it is turned. The world's axes: x east, y up, z south; meters, seconds, radians, but
 * for the angles a dial shows, which are degrees. Plain values in and out, so a client's positions serve as well as a server's; easing a needle is the dial's.
 */
public final class Readings {

    private Readings() {}

    /** Below this share of a circle's radius a direction is noise: the nose within 6 degrees of straight up or down. */
    private static final double STEEP = 0.1;
    /** The ball goes by no less weight than this share of gravity, or it would jump from end to end in free fall. Nor by less than 1 m/s2, for places without gravity. */
    private static final double LEAST_WEIGHT = 0.3;
    /** More than any crash: 100 m/s from one tick to the next. */
    private static final double IMPOSSIBLE = 2000;

    /** Where one and the same point of a craft is at a time, and how the craft is turned: a unit quaternion. */
    public record Place(double time, Vector3D at, double x, double y, double z, double w) {}

    /** How it moves: over the ground, not through the air. */
    public record Motion(Vector3D velocity, Vector3D acceleration, Vector3D spin) {
        public static final Motion REST = new Motion(Vector3D.ZERO, Vector3D.ZERO, Vector3D.ZERO);

        /** Not so when the craft was put elsewhere, or when a time came twice (then it isn't even a number). */
        public boolean isPossible() {
            return acceleration.getNorm() < IMPOSSIBLE;
        }
    }

    /** The way the nose points (0 north, 90 east), how far it is up, and how far the right wing is down; degrees. */
    public record Attitude(double heading, double pitch, double roll) {}

    /** From three places one after the other. */
    public static Motion motion(Place before, Place last, Place now) {
        double dt = now.time - last.time;
        Vector3D velocity = now.at.subtract(last.at).scalarMultiply(1 / dt), old = last.at.subtract(before.at).scalarMultiply(1 / (last.time - before.time));
        Vector3D acceleration = velocity.subtract(old).scalarMultiply(2 / (now.time - before.time)); // each velocity is the one halfway
        return new Motion(velocity, acceleration, spin(last, now));
    }

    /** How fast it turns from one place to the next, about the world's axes. */
    public static Vector3D spin(Place last, Place now) {
        // the turn from last to now, now * conjugate(last), is a small one: twice its vector part, whichever of the two signs a quaternion comes with
        double x = now.x * last.w - now.w * last.x - now.y * last.z + now.z * last.y, y = now.y * last.w - now.w * last.y - now.z * last.x + now.x * last.z,
                z = now.z * last.w - now.w * last.z - now.x * last.y + now.y * last.x, w = now.w * last.w + now.x * last.x + now.y * last.y + now.z * last.z;
        double s = FastMath.sqrt(x * x + y * y + z * z), angle = 2 * FastMath.atan2(s, FastMath.abs(w));
        return s < 1e-12 ? Vector3D.ZERO : new Vector3D(FastMath.copySign(angle / s / (now.time - last.time), w), new Vector3D(x, y, z));
    }

    /** How a craft's middle moves, out of how a place aboard does, and the arms from the middle to there at the last two of its places: a craft that turns on the spot goes nowhere. */
    public static Vector3D ofMiddle(Motion motion, Vector3D last, Vector3D now) {
        return motion.velocity.subtract(motion.spin.crossProduct(last.add(now).scalarMultiply(0.5))); // halfway, as the speed is
    }

    /** With the nose nearly straight up or down heading and roll have no meaning, and keep what they were. */
    public static Attitude attitude(Vector3D ahead, Vector3D up, Attitude last) {
        double pitch = FastMath.toDegrees(FastMath.asin(FastMath.max(-1, FastMath.min(1, ahead.getY()))));
        if (FastMath.hypot(ahead.getX(), ahead.getZ()) < STEEP) {
            return new Attitude(last.heading, pitch, last.roll);
        }
        double heading = FastMath.toDegrees(FastMath.atan2(ahead.getX(), -ahead.getZ()));
        return new Attitude(heading < 0 ? heading + 360 : heading, pitch, FastMath.toDegrees(FastMath.atan2(-ahead.crossProduct(up).getY(), up.getY())));
    }

    /** The way over the ground as seen from above, along the pilot's ahead and right; meters a second. */
    public record Drift(double ahead, double right) {
        public double speed() {
            return FastMath.hypot(ahead, right);
        }
    }

    /**
     * Right is where the right wing points, laid flat, and ahead is square to that: where the nose points, and the belly once the craft stands on its tail, the way it flew before it pulled
     * up. So there is nothing to switch between the two. With a wing within 6 degrees of straight up or down there is no such way: not a number.
     */
    public static Drift drift(Vector3D velocity, Vector3D ahead, Vector3D up) {
        Vector3D right = ahead.crossProduct(up);
        double x = right.getX(), z = right.getZ(), flat = FastMath.hypot(x, z);
        return flat < STEEP ? new Drift(Double.NaN, Double.NaN) : new Drift((velocity.getX() * z - velocity.getZ() * x) / flat, (velocity.getX() * x + velocity.getZ() * z) / flat);
    }

    /** How far an engine is turned up that pushes so much up and so much ahead, in degrees: 90 straight up. From -135 to 225, or one turned on past 180 would jump to the far end of its dial. */
    public static double tilt(double up, double ahead) {
        double tilt = FastMath.toDegrees(FastMath.atan2(up, ahead));
        return tilt < -135 ? tilt + 360 : tilt;
    }

    /** What a scale aboard would feel, as an acceleration: up at rest. */
    public static Vector3D felt(Vector3D acceleration, Vector3D gravity) {
        return acceleration.subtract(gravity);
    }

    /** How far the ball of a turn and slip indicator is off to the right, in degrees: to where weight is felt. */
    public static double ball(Vector3D felt, Vector3D ahead, Vector3D up, double gravity) {
        return FastMath.toDegrees(FastMath.atan2(-felt.dotProduct(ahead.crossProduct(up)), FastMath.max(felt.dotProduct(up), FastMath.max(LEAST_WEIGHT * gravity, 1))));
    }

    /** Degrees a second, a turn to the right positive. */
    public static double turn(Vector3D spin) {
        return -FastMath.toDegrees(spin.getY());
    }

    /** The speed below which a wing can't carry a weight in straight flight, as {@link #throughTheAir} counts speeds: the same at every height. */
    public static double stallSpeed(double weight, double area, double maxLift) {
        return FastMath.sqrt(2 * weight / (Glide.DENSITY_PER_PRESSURE * area * maxLift));
    }

    /** The way through the air, as long as the speed at sea level that would press as hard: what an airspeed indicator shows along the nose, and what a wing goes by. */
    public static Vector3D throughTheAir(Vector3D velocity, Vector3D wind, double pressure) {
        return new Vector3D(FastMath.sqrt(FastMath.max(0, pressure)), velocity.subtract(wind));
    }
}
