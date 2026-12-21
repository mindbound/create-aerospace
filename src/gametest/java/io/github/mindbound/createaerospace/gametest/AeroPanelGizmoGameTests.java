package io.github.mindbound.createaerospace.gametest;

import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelGizmo;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Random;

/** The pure maths of dragging points by hand: ray to axis, picking, snapping. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AeroPanelGizmoGameTests {

    private AeroPanelGizmoGameTests() {}

    @GameTest(template = "empty")
    public static void rayToAxis(GameTestHelper helper) {
        Vec3 point = new Vec3(0, 0, 0);
        Vec3 up = new Vec3(0, 1, 0);
        // looking from 5 blocks away straight at the axis 0.6 up: s = 0.6
        double s = AeroPanelGizmo.closestOnAxis(point, up, new Vec3(0, 0.6, -5), new Vec3(0, 0, 1));
        helper.assertTrue(Math.abs(s - 0.6) < 1e-9, "level view at height 0.6 gives 0.6, got " + s);
        // looking down at 45 degrees from (0, 3, -3): the ray crosses x = 0 at y = 0 -> s = 0
        double down = AeroPanelGizmo.closestOnAxis(point, up, new Vec3(0, 3, -3), new Vec3(0, -1, 1));
        helper.assertTrue(Math.abs(down) < 1e-9, "a ray through the axis point gives 0, got " + down);
        // a ray passing beside the axis: the closest point of the axis is where the ray's height is at closest approach
        double beside = AeroPanelGizmo.closestOnAxis(point, up, new Vec3(1, 0.25, -4), new Vec3(0, 0, 1));
        helper.assertTrue(Math.abs(beside - 0.25) < 1e-9, "a ray beside the axis at height 0.25 gives 0.25, got " + beside);
        helper.assertTrue(Double.isNaN(AeroPanelGizmo.closestOnAxis(point, up, new Vec3(0, 5, 0), new Vec3(0, -1, 0))),
                "a ray along the axis gives no answer");
        helper.assertTrue(Double.isNaN(AeroPanelGizmo.closestOnAxis(point, up, new Vec3(0, 0.6, -5), new Vec3(0, 0, -1))),
                "an axis behind the eye gives no answer");
        // random lines: the answer is where the distance between the lines is least
        Random random = new Random(1);
        for (int k = 0; k < 500; k++) {
            Vec3 p = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
            Vec3 axis = new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize();
            Vec3 eye = p.add(new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(4));
            Vec3 look = p.subtract(eye).add(new Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).scale(0.3)).normalize();
            double best = AeroPanelGizmo.closestOnAxis(p, axis, eye, look);
            if (Double.isNaN(best)) {
                continue;
            }
            double d0 = distanceToRay(p.add(axis.scale(best)), eye, look);
            for (double ds : new double[] {-0.01, 0.01}) {
                helper.assertTrue(distanceToRay(p.add(axis.scale(best + ds)), eye, look) >= d0 - 1e-9,
                        "the answer is the closest place on the axis (case " + k + ")");
            }
        }
        helper.succeed();
    }

    static double distanceToRay(Vec3 q, Vec3 eye, Vec3 look) {
        Vec3 dir = look.normalize();
        Vec3 w = q.subtract(eye);
        return w.subtract(dir.scale(w.dot(dir))).length();
    }

    @GameTest(template = "empty")
    public static void pickingAndSnapping(GameTestHelper helper) {
        Vec3 eye = new Vec3(0, 0, 0);
        Vec3 look = new Vec3(0, 0, 1);
        List<Vec3> points = List.of(new Vec3(0.3, 0, 4), new Vec3(0.05, 0, 4), new Vec3(0, 0, 9), new Vec3(0, 0.02, 2));
        int picked = AeroPanelGizmo.pick(points, eye, look, AeroPanelGizmo.PICK_ANGLE, 6);
        helper.assertTrue(picked == 3, "the point nearest the ray by angle, within reach, is picked: " + picked);
        helper.assertTrue(AeroPanelGizmo.pick(List.of(new Vec3(1, 0, 2)), eye, look, AeroPanelGizmo.PICK_ANGLE, 6) == -1,
                "a point 26 degrees off the ray isn't picked");
        helper.assertTrue(AeroPanelGizmo.pick(List.of(new Vec3(0, 0, 9)), eye, look, AeroPanelGizmo.PICK_ANGLE, 6) == -1,
                "a point out of reach isn't picked");
        helper.assertTrue(AeroPanelGizmo.pick(List.of(new Vec3(0, 0, 5), new Vec3(0, 0, 3)), eye, look, AeroPanelGizmo.PICK_ANGLE, 6) == 1,
                "of two points on the ray, the nearer is picked");
        helper.assertTrue(AeroPanelGizmo.snap(0.53, AeroPanelGizmo.COARSE_STEP) == 0.5 && AeroPanelGizmo.snap(0.535, AeroPanelGizmo.COARSE_STEP) == 0.5625,
                "coarse snap is to the pixel");
        helper.assertTrue(Math.abs(AeroPanelGizmo.snap(0.5371, AeroPanelGizmo.FINE_STEP) - 69 / 128.0) < 1e-12, "fine snap is to 1/128");
        helper.succeed();
    }
}
