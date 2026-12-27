package io.github.mindbound.createaerospace.aero;

import io.github.mindbound.createaerospace.aero.Readings.Attitude;
import io.github.mindbound.createaerospace.aero.Readings.Drift;
import io.github.mindbound.createaerospace.aero.Readings.Motion;
import io.github.mindbound.createaerospace.aero.Readings.Place;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Flight instruments against motions whose readings are known. */
class ReadingsTest {

    private static final double G = 11;
    private static final Vector3D UP = Vector3D.PLUS_J, NORTH = Vector3D.MINUS_K, GRAVITY = new Vector3D(-G, UP);
    private static final Attitude LEVEL = new Attitude(0, 0, 0);

    private static Vector3D turned(Vector3D v, Vector3D axis, double degrees) { // the right hand's way, Rodrigues
        double a = Math.toRadians(degrees);
        return new Vector3D(Math.cos(a), v, Math.sin(a), axis.crossProduct(v), (1 - Math.cos(a)) * axis.dotProduct(v), axis);
    }

    /** Nose and up of a craft that points north, after a turn to a heading, then the nose up, then the right wing down. */
    private static Vector3D[] craft(double heading, double pitch, double roll) {
        Vector3D ahead = turned(NORTH, UP, -heading), right = ahead.crossProduct(UP);
        ahead = turned(ahead, right, pitch);
        return new Vector3D[] {ahead, turned(right.crossProduct(ahead), ahead, roll)};
    }

    private static Place place(double time, Vector3D at, Vector3D axis, double degrees) {
        double a = Math.toRadians(degrees) / 2;
        return new Place(time, at, axis.getX() * Math.sin(a), axis.getY() * Math.sin(a), axis.getZ() * Math.sin(a), Math.cos(a));
    }

    @Test
    void attitudeComesBackWhateverItIs() {
        Random random = new Random(4);
        for (int i = 0; i < 20_000; i++) {
            double heading = random.nextDouble() * 360, pitch = random.nextDouble() * 168 - 84, roll = random.nextDouble() * 360 - 180;
            Vector3D[] c = craft(heading, pitch, roll);
            Attitude a = Readings.attitude(c[0], c[1], LEVEL);
            assertEquals(heading, a.heading(), 1e-9);
            assertEquals(pitch, a.pitch(), 1e-9);
            assertEquals(roll, a.roll(), 1e-9);
        }
    }

    @Test
    void theFourWinds() {
        assertEquals(0, Readings.attitude(NORTH, UP, LEVEL).heading(), 1e-9);
        assertEquals(90, Readings.attitude(Vector3D.PLUS_I, UP, LEVEL).heading(), 1e-9);
        assertEquals(180, Readings.attitude(Vector3D.PLUS_K, UP, LEVEL).heading(), 1e-9);
        assertEquals(270, Readings.attitude(Vector3D.MINUS_I, UP, LEVEL).heading(), 1e-9);
    }

    @Test
    void straightUpHeadingAndRollStay() {
        Vector3D[] steep = craft(200, 86, -70), justUnder = craft(200, 83, -70);
        Attitude last = new Attitude(33, 80, 12), held = Readings.attitude(steep[0], steep[1], last);
        assertEquals(86, held.pitch(), 1e-9);
        assertEquals(33, held.heading());
        assertEquals(12, held.roll());
        assertEquals(200, Readings.attitude(justUnder[0], justUnder[1], last).heading(), 1e-9);
        assertEquals(90, Readings.attitude(new Vector3D(0, 1 + 1e-15, 0), NORTH, last).pitch(), 1e-6, "rounding past 1");
    }

    @Test
    void theStallSpeedCarriesTheWeight() { // the manual's example: 440 pN on 26 m2 with a greatest lift of 1.66
        double v = Readings.stallSpeed(440, 26, 1.66);
        assertEquals(10.1, v, 0.05);
        assertEquals(440, 0.5 * Glide.DENSITY_PER_PRESSURE * v * v * 26 * 1.66, 1e-9);
        // high up the wing stalls faster, but the dial, which goes by the air's pressure, shows the same
        double there = v / Math.sqrt(0.6);
        assertEquals(v, Readings.throughTheAir(new Vector3D(there, 0, 0), Vector3D.ZERO, 0.6).getNorm(), 1e-9);
    }

    @Test
    void motionOutOfPlaces() { // a level turn to the right, 15 m/s, 24 degrees a second, seen every twentieth of a second and once two apart
        double rate = Math.toRadians(24), v = 15, r = v / rate;
        Place[] p = new Place[3];
        double[] times = {0, 0.05, 0.15};
        for (int i = 0; i < 3; i++) {
            double h = rate * times[i];
            p[i] = place(times[i], new Vector3D(r * (1 - Math.cos(h)), 2 * times[i], -r * Math.sin(h)), UP, -Math.toDegrees(h));
        }
        Motion m = Readings.motion(p[0], p[1], p[2]);
        assertEquals(15, Math.hypot(m.velocity().getX(), m.velocity().getZ()), 0.01);
        assertEquals(2, m.velocity().getY(), 1e-9);
        assertEquals(24, Readings.turn(m.spin()), 1e-9);
        assertEquals(v * rate, m.acceleration().getNorm(), 0.02);
        assertTrue(m.acceleration().getX() > 0, "toward the middle of the turn, east");
        // the same turn with the other sign of the quaternion
        Place other = new Place(p[2].time(), p[2].at(), -p[2].x(), -p[2].y(), -p[2].z(), -p[2].w());
        assertEquals(24, Readings.turn(Readings.motion(p[0], p[1], other).spin()), 1e-9);
        // about an axis of its own
        Vector3D axis = new Vector3D(1, 2, -2).normalize();
        Vector3D spin = Readings.motion(place(-1, Vector3D.ZERO, axis, 0), place(0, Vector3D.ZERO, axis, 40), place(0.05, Vector3D.ZERO, axis, 46)).spin();
        assertEquals(0, spin.subtract(new Vector3D(Math.toRadians(120), axis)).getNorm(), 1e-9);
        assertEquals(Vector3D.ZERO, Readings.motion(p[0], p[1], new Place(1, p[1].at(), p[1].x(), p[1].y(), p[1].z(), p[1].w())).spin());
    }

    /** A console 6 m out on a craft that turns fast: on the spot its middle stands still, else it goes the middle's way. */
    @Test
    void theMiddleGoesItsOwnWay() {
        for (Vector3D way : new Vector3D[] {Vector3D.ZERO, new Vector3D(3, -1, 2)}) {
            Place[] p = new Place[3];
            Vector3D[] arm = new Vector3D[3];
            for (int i = 0; i < 3; i++) {
                double h = Math.toRadians(120) * 0.05 * i;
                arm[i] = new Vector3D(6 * Math.cos(h), 2, 6 * Math.sin(h));
                p[i] = place(0.05 * i, arm[i].add(0.05 * i, way), UP, -Math.toDegrees(h));
            }
            Motion m = Readings.motion(p[0], p[1], p[2]);
            assertTrue(m.velocity().subtract(way).getNorm() > 12, "the console itself");
            assertEquals(0, Readings.ofMiddle(m, arm[1], arm[2]).subtract(way).getNorm(), 0.02);
        }
    }

    @Test
    void whatCannotBeIsKnown() {
        Place[] p = new Place[4];
        for (int i = 0; i < 4; i++) {
            p[i] = place(5 + 0.05 * i, new Vector3D(0.75 * i, Vector3D.PLUS_I), UP, 0);
        }
        assertTrue(Readings.motion(p[0], p[1], p[2]).isPossible());
        assertFalse(Readings.motion(p[0], p[1], p[0]).isPossible(), "a tick that came twice");
        Place far = place(p[2].time(), new Vector3D(300, 100, 0), UP, 0);
        assertFalse(Readings.motion(p[0], p[1], far).isPossible(), "put elsewhere");
        assertFalse(Readings.motion(p[1], far, place(p[3].time(), new Vector3D(300.75, 100, 0), UP, 0)).isPossible(), "and the step after");
        assertTrue(Readings.motion(p[0], p[1], place(p[2].time(), p[1].at(), UP, 0)).isPossible(), "into a wall at 15 m/s");
    }

    private static double ball(double roll, Vector3D acceleration) {
        Vector3D[] c = craft(0, 0, roll);
        return Readings.ball(Readings.felt(acceleration, GRAVITY), c[0], c[1], G);
    }

    @Test
    void theBall() {
        double bank = 30;
        Vector3D clean = new Vector3D(G * Math.tan(Math.toRadians(bank)), Vector3D.PLUS_I); // to the right, as fast as this bank turns
        assertEquals(0, ball(0, Vector3D.ZERO), 1e-9, "at rest");
        assertEquals(0, ball(bank, clean), 1e-9, "a clean turn");
        assertEquals(bank, ball(bank, Vector3D.ZERO), 1e-9, "a slip, or parked on a slope: to the low side");
        assertTrue(ball(bank, clean.scalarMultiply(1.5)) < -5, "a skid: to the outside");
        assertEquals(-Math.toDegrees(Math.atan(0.25)), ball(0, new Vector3D(G / 4, Vector3D.PLUS_I)), 1e-9, "turned flat to the right");
        assertEquals(0, ball(0, GRAVITY), 1e-9, "free fall");
        assertEquals(Math.toDegrees(Math.atan(0.1 / 0.3)), ball(0, new Vector3D(-0.1 * G, Vector3D.PLUS_I, 1, GRAVITY)), 1e-9, "falling with a little push from the right");
        assertEquals(0, ball(180, Vector3D.ZERO), 1e-9, "upside down");
        assertTrue(ball(170, Vector3D.ZERO) > 25 && ball(-170, Vector3D.ZERO) < -25, "nearly so: still to the low side");
        assertEquals(0, Readings.ball(new Vector3D(4e-4, Vector3D.PLUS_I), NORTH, UP, 0), 0.03, "no gravity: rounding isn't weight");
    }

    @Test
    void airspeedAsItPresses() {
        Vector3D north = new Vector3D(15, NORTH), toTheSouth = new Vector3D(5, Vector3D.PLUS_K), still = Vector3D.ZERO;
        assertEquals(15, Readings.throughTheAir(north, still, 1).dotProduct(NORTH), 1e-12);
        assertEquals(5, Readings.throughTheAir(still, toTheSouth, 1).dotProduct(NORTH), 1e-12, "parked with the wind on the nose");
        assertEquals(-5, Readings.throughTheAir(still, toTheSouth, 1).dotProduct(Vector3D.PLUS_K), 1e-12, "and from behind");
        assertEquals(0, Readings.throughTheAir(still, toTheSouth, 1).dotProduct(Vector3D.PLUS_I), 1e-12, "and from the side");
        assertEquals(20, Readings.throughTheAir(north, toTheSouth, 1).dotProduct(NORTH), 1e-12);
        assertEquals(10, Readings.throughTheAir(north, toTheSouth, 0.25).dotProduct(NORTH), 1e-12, "in thin air");
        assertEquals(0, Readings.throughTheAir(north, toTheSouth, 0).getNorm(), "no air");
        assertEquals(0, Readings.throughTheAir(north, toTheSouth, -0.01).getNorm());
    }

    /** Ahead and right of the pilot, whichever way the craft looks; climbing isn't drifting, and a bank changes the way but never the speed. */
    @Test
    void theDrift() {
        Random random = new Random(7);
        for (int i = 0; i < 20_000; i++) {
            double heading = random.nextDouble() * 360, pitch = random.nextDouble() * 265 - 85, roll = random.nextDouble() * 160 - 80, ahead = random.nextDouble() * 20 - 10, right = random.nextDouble() * 20 - 10;
            Vector3D way = turned(NORTH, UP, -heading), velocity = new Vector3D(ahead, way, right, way.crossProduct(UP), random.nextDouble() * 20 - 10, UP);
            Vector3D[] level = craft(heading, pitch, 0), banked = craft(heading, pitch, roll);
            Drift d = Readings.drift(velocity, level[0], level[1]); // the nose from 85 degrees down up to the tail and over to 180: always the same
            assertEquals(ahead, d.ahead(), 1e-9);
            assertEquals(right, d.right(), 1e-9);
            if (Math.abs(banked[0].crossProduct(banked[1]).getY()) < 0.99) {
                assertEquals(Math.hypot(ahead, right), Readings.drift(velocity, banked[0], banked[1]).speed(), 1e-9);
            }
        }
    }

    /** With a wing straight up or down no way is ahead, and there is no reading; up to there the speed is whole, and beyond it, upside down, the pilot looks back. */
    @Test
    void noDriftOnEdge() {
        Vector3D velocity = new Vector3D(6, NORTH);
        for (double roll = 0; roll <= 180; roll += 0.5) {
            Vector3D[] c = craft(0, 0, roll);
            double ahead = Readings.drift(velocity, c[0], c[1]).ahead(), wanted = roll <= 84 ? 6 : roll >= 96 ? -6 : Double.NaN;
            assertEquals(wanted, ahead, 1e-9, "at " + roll);
        }
    }

    /** Up a quarter turn and more without a jump; where it goes over to the other side no dial shows anything. */
    @Test
    void theTilt() {
        for (double tilt = -134.9; tilt < 225; tilt += 0.1) {
            assertEquals(tilt, Readings.tilt(3 * Math.sin(Math.toRadians(tilt)), 3 * Math.cos(Math.toRadians(tilt))), 1e-9);
        }
    }
}
