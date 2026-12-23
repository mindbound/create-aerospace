package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static io.github.mindbound.createaerospace.aero.TestWings.PLAIN;
import static io.github.mindbound.createaerospace.aero.TestWings.flat;
import static io.github.mindbound.createaerospace.aero.TestWings.system;
import static io.github.mindbound.createaerospace.aero.TestWings.uniformStations;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Turned flaps: {@link Section#flapped} and {@link LiftingSystem#with}. */
class FlapTest {

    @Test
    void aFlapAgainstTn796() {
        // NACA TN 796 (Ames and Sears, 1941), figs. 1 and 2, a sealed plain flap on a NACA 0009, read by eye:
        // flap share of the chord, d alpha_L0 / d delta, d cm / d delta per degree
        for (double[] d : new double[][] {{0.125, 0.34, -0.0079}, {0.25, 0.51, -0.0096}, {1 / 3.0, 0.61, -0.0092}, {0.375, 0.65, -0.0089}, {0.5, 0.76, -0.0074}}) {
            Section s = PLAIN.flapped(d[0], Math.toRadians(10));
            assertEquals(d[1], -s.zeroLiftAngle() / Math.toRadians(10), 0.02, "effect of " + d[0]);
            assertEquals(d[2], s.zeroLiftMoment() / 10, 0.0008, "moment of " + d[0]);
        }
    }

    @Test
    void maximumLiftAndDragOfAFlap() {
        // DATCOM as Scholz gives it (figs. 8.11 to 8.13, plain flap, by eye): a quarter of the chord at 20 degrees, about +0.5
        Section s = PLAIN.flapped(0.25, Math.toRadians(20));
        assertEquals(PLAIN.maxLift() + 0.5, s.maxLift(), 0.05);
        assertTrue(s.stallAngle() < PLAIN.stallAngle() - Math.toRadians(2), "a flap down stalls the section earlier");
        assertTrue(s.lift(0) > 0.8 && s.lift(0) < 1.15, "lift at no angle " + s.lift(0));
        // Young's plain flap: 1.7 x 0.25^1.38 x sin^2(20 degrees)
        assertEquals(PLAIN.minDrag() + 0.0294, s.minDrag(), 0.0003);
        Section half = PLAIN.flapped(0.5, Math.toRadians(20)); // the same with 0.5^1.38; 1.1 times the lift of a quarter
        assertEquals(PLAIN.minDrag() + 0.0764, half.minDrag(), 0.0005);
        assertEquals(1.1 * (s.maxLift() - PLAIN.maxLift()), half.maxLift() - PLAIN.maxLift(), 1e-9);
    }

    @Test
    void moreAngleNeverGivesLess() {
        double before = 0;
        for (int deg = 1; deg <= 90; deg++) {
            double now = -PLAIN.flapped(0.25, Math.toRadians(deg)).zeroLiftAngle();
            assertTrue(now > before, "at " + deg);
            before = now;
        }
    }

    @Test
    void upIsDownUpsideDown() {
        Section down = PLAIN.flapped(0.3, Math.toRadians(25)), up = PLAIN.flapped(0.3, Math.toRadians(-25));
        for (int deg = -180; deg <= 180; deg += 5) {
            double a = Math.toRadians(deg);
            assertEquals(down.lift(a), -up.lift(-a), 1e-12, "lift at " + deg);
            assertEquals(down.drag(a), up.drag(-a), 1e-12, "drag at " + deg);
            assertEquals(down.moment(a), -up.moment(-a), 1e-12, "moment at " + deg);
        }
    }

    @Test
    void aWholeSectionTurnedIsTheSectionAtThatAngle() {
        Section cambered = new Section(6, Math.toRadians(-2), -0.05, 1.4, -1, 0.01, 0.01, 0.2, 1.3, 0.12, 0.02);
        Section turned = cambered.flapped(1, Math.toRadians(12));
        for (int deg = -180; deg <= 180; deg += 5) {
            double[] was = new double[3], is = new double[3];
            cambered.coefficients(Math.toRadians(deg + 12), was);
            turned.coefficients(Math.toRadians(deg), is);
            // the flat plate's part of lift and drag, too: both are about the air, not the chord
            for (int k = 0; k < 3; k++) {
                assertEquals(was[k], is[k], 1e-9, k + " at " + deg);
            }
        }
    }

    @Test
    void pastTheStallAFlappedSectionIsAPlateFromNoseToTail() {
        // half the chord turned by 40 degrees tilts that line by 20
        Section s = PLAIN.flapped(0.5, Math.toRadians(40));
        assertEquals(Math.toRadians(20), s.tilt(), 1e-12);
        assertEquals(0, s.lift(Math.toRadians(70)), 1e-9, "broadside to the air at 70");
        assertEquals(PLAIN.normalForce(), s.drag(Math.toRadians(70)), 1e-9);
    }

    @Test
    void flapsAtHomeChangeNothing() {
        assertSame(PLAIN, PLAIN.flapped(0.25, 0));
        LiftingSystem wing = system(flat(uniformStations(8, 32), y -> 2, 0, PLAIN));
        assertEquals(lift(wing, 5), lift(wing.with(new Section[32]), 5), 0);
    }

    @Test
    void turnedInFlightAgreesWithAWingBuiltTurned() {
        // 24 x 4, an aileron a quarter of the chord deep and 4 wide at each tip, one down and one up
        List<Strip> strips = flat(uniformStations(24, 192), y -> 4, 0, PLAIN);
        for (double[] c : new double[][] {{10, 0.015}, {20, 0.035}}) {
            Section[] turned = new Section[strips.size()];
            List<Strip> built = new ArrayList<>(strips);
            for (int i = 0; i < turned.length; i++) {
                double y = strips.get(i).quarterChord().getY();
                if (Math.abs(y) > 8) {
                    turned[i] = strips.get(i).section().flapped(0.25, Math.toRadians(y > 0 ? c[0] : -c[0]));
                    built.set(i, strips.get(i).withSection(turned[i]));
                }
            }
            double roll = roll(system(strips).with(turned), 5), right = roll(system(built), 5);
            assertTrue(right > 0, "the side with the flap down lifts more: " + right);
            assertEquals(right, roll, c[1] * right, "at " + c[0]);
        }
    }

    @Test
    void theLinearCirculationFollowsTheFlaps() {
        LiftingSystem wing = system(flat(uniformStations(8, 32), y -> 2, 0, PLAIN));
        Section[] all = new Section[32];
        Arrays.fill(all, PLAIN.flapped(1, Math.toRadians(4)));
        double[] turned = wing.with(all).circulation(air(32, 0)), pitched = wing.circulation(air(32, 4));
        for (int i = 0; i < 32; i++) {
            assertEquals(pitched[i], turned[i], 1e-9 + 0.005 * Math.abs(pitched[i]));
        }
    }

    private static Vector3D[] air(int n, double deg) {
        Vector3D[] air = new Vector3D[n];
        Arrays.fill(air, new Vector3D(10 * Math.cos(Math.toRadians(deg)), 0, 10 * Math.sin(Math.toRadians(deg))));
        return air;
    }

    private static LiftingSystem.StripLoad[] loads(LiftingSystem wing, double deg) {
        double[] rho = new double[wing.size()];
        Arrays.fill(rho, 0.2);
        return wing.loads(air(wing.size(), deg), rho);
    }

    private static double lift(LiftingSystem wing, double deg) {
        return Arrays.stream(loads(wing, deg)).mapToDouble(l -> l.force().getZ()).sum();
    }

    private static double roll(LiftingSystem wing, double deg) {
        return Arrays.stream(loads(wing, deg)).mapToDouble(l -> l.point().getY() * l.force().getZ()).sum();
    }

    @Test
    void theLimitsOfABluntSectionStay() {
        Section plain = new Section(PLAIN.liftSlope(), 0, 0, 0.8, -0.8, PLAIN.minDrag(), PLAIN.dragRise(), 0, PLAIN.normalForce(), PLAIN.thickness(), 0);
        assertEquals(0.2, plain.flapped(0.5, Math.toRadians(-45)).maxLift(), 1e-12);
        assertEquals(-0.2, plain.flapped(0.5, Math.toRadians(45)).minLift(), 1e-12);
    }

    @Test
    void aHingeBehindTheSectionTurnsNothingOfIt() {
        assertSame(PLAIN, PLAIN.flapped(0, 0.3));
        assertSame(PLAIN, PLAIN.flapped(-0.1, 0.3));
    }
}
