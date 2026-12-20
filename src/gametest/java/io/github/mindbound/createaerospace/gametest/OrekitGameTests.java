package io.github.mindbound.createaerospace.gametest;

import io.github.mindbound.createaerospace.CreateAerospace;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.orekit.frames.Frame;
import org.orekit.orbits.KeplerianOrbit;
import org.orekit.orbits.PositionAngleType;
import org.orekit.propagation.analytical.KeplerianPropagator;
import org.orekit.time.AbsoluteDate;

/**
 * Orekit and Hipparchus load inside the game and work without the orekit-data files: only the root frame, an
 * arbitrary epoch and a made-up central body, the way Aerospace means to use them.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class OrekitGameTests {

    private OrekitGameTests() {}

    /** Radius of the test body, m. */
    private static final double BODY_RADIUS = 600_000.0;
    /** Surface gravity of the test body, m/s^2. */
    private static final double SURFACE_GRAVITY = 9.81;

    @GameTest(template = "empty")
    public static void keplerOrbitClosesAfterOnePeriod(GameTestHelper helper) {
        double mu = SURFACE_GRAVITY * BODY_RADIUS * BODY_RADIUS; // mu = g R^2, m^3/s^2
        Frame frame = Frame.getRoot();
        AbsoluteDate epoch = AbsoluteDate.ARBITRARY_EPOCH;
        KeplerianOrbit orbit = new KeplerianOrbit(BODY_RADIUS + 20_000.0, 0.01, Math.toRadians(5.0), 0.0, 0.0, 0.0,
                PositionAngleType.MEAN, frame, epoch, mu);

        KeplerianPropagator propagator = new KeplerianPropagator(orbit);
        Vector3D start = orbit.getPosition();
        Vector3D end = propagator.propagate(epoch.shiftedBy(orbit.getKeplerianPeriod())).getPosition();

        double error = Vector3D.distance(start, end);
        helper.assertTrue(error < 1.0e-3, "after one period the craft is " + error + " m from where it started");
        helper.succeed();
    }
}
