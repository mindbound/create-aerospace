package io.github.mindbound.createaerospace.aero;

import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The drag of blocks and bodies, worked out by hand beside it. x runs along the craft, its nose at the lower end. */
class BodyDragTest {

    /** On a square metre along the way, and what a front and a rear make of one square to it. */
    private static final double RUB = 0.00326 * 1.25, BOTH = 0.9;

    private static BodyDrag.Box box(double x0, double y0, double z0, double x1, double y1, double z1) {
        return new BodyDrag.Box(new Vector3D(x0, y0, z0), new Vector3D(x1, y1, z1), false);
    }

    private static BodyDrag.Box free(BodyDrag.Box b) {
        return new BodyDrag.Box(b.min(), b.max(), true);
    }

    private static List<BodyDrag.Box> blocks(int x, int y, int z, Predicate<int[]> there) {
        List<BodyDrag.Box> out = new ArrayList<>();
        for (int i = 0; i < x; i++) {
            for (int j = 0; j < y; j++) {
                for (int k = 0; k < z; k++) {
                    if (there.test(new int[] {i, j, k})) {
                        out.add(box(i, j, k, i + 1, j + 1, k + 1));
                    }
                }
            }
        }
        return out;
    }

    private static double area(List<BodyDrag.Box> boxes) {
        double area = BodyDrag.of(boxes, List.of(), Vector3D.PLUS_I).area();
        for (Vector3D wake : new Vector3D[] {Vector3D.MINUS_I, Vector3D.PLUS_K, Vector3D.MINUS_K}) { // turned with the air it is the same
            List<BodyDrag.Box> turned = boxes.stream().map(b -> {
                Vector3D p = turn(b.min(), wake), q = turn(b.max(), wake);
                return new BodyDrag.Box(new Vector3D(Math.min(p.getX(), q.getX()), p.getY(), Math.min(p.getZ(), q.getZ())), new Vector3D(Math.max(p.getX(), q.getX()), q.getY(), Math.max(p.getZ(), q.getZ())), b.free());
            }).toList();
            assertEquals(area, BodyDrag.of(turned, List.of(), wake).area(), 1e-9, "along " + wake);
        }
        return area;
    }

    private static Vector3D turn(Vector3D p, Vector3D wake) {
        return new Vector3D(p.getX(), wake, p.getY(), Vector3D.PLUS_J, p.getZ(), wake.crossProduct(Vector3D.PLUS_J));
    }

    // ---- blocks ----------------------------------------------------------------------------------------------------

    @Test
    void aBeamIsAFrontARearAndItsSides() {
        assertEquals(BOTH + 4 * RUB, area(blocks(1, 1, 1, c -> true)), 1e-9);
        assertEquals(BOTH + 18 * 4 * RUB, area(blocks(18, 1, 1, c -> true)), 1e-9);
        assertEquals(9 * BOTH + 16 * 12 * RUB, area(blocks(16, 3, 3, c -> true)), 1e-9);
        assertEquals(BOTH / 2 + 3 * RUB, area(List.of(box(0, 0, 0, 1, 0.5, 1))), 1e-9, "a slab");
        assertSame(BodyDrag.NONE, BodyDrag.of(List.of(), List.of(), Vector3D.PLUS_I));
    }

    @Test
    void whatIsInsideDoesntCount() {
        double full = area(blocks(16, 3, 3, c -> true));
        Predicate<int[]> hollow = c -> c[1] != 1 || c[2] != 1 || c[0] == 0 || c[0] == 15;
        assertEquals(full, area(blocks(16, 3, 3, hollow)), 1e-9);
        double window = area(blocks(16, 3, 3, c -> hollow.test(c) && !(c[0] == 6 && c[1] == 1 && c[2] == 2)));
        double roofless = area(blocks(16, 3, 3, c -> hollow.test(c) && !(c[0] > 0 && c[0] < 15 && c[1] == 2 && c[2] == 1)));
        assertTrue(full < window && window < full + 0.3 && window < roofless && roofless < full + BOTH * 2, full + ", a window " + window + ", no roof " + roofless);
        // what has no drag itself is a roof all the same
        List<BodyDrag.Box> covered = blocks(16, 3, 3, c -> hollow.test(c) && !(c[0] > 0 && c[0] < 15 && c[1] == 2 && c[2] == 1));
        blocks(16, 3, 3, c -> c[0] > 0 && c[0] < 15 && c[1] == 2 && c[2] == 1).forEach(b -> covered.add(free(b)));
        assertEquals(full, area(covered), 0.1, "a roof of wool");
    }

    @Test
    void gapsCountByTheirLength() {
        double one = BOTH + 8 * RUB;
        assertEquals(one + BOTH / 2, area(blocks(3, 1, 1, c -> c[0] != 1)), 1e-9, "a gap as long as the block ahead is wide");
        assertEquals(one + BOTH * 0.8, area(blocks(6, 1, 1, c -> c[0] == 0 || c[0] == 5)), 1e-9);
        assertEquals(9 * BOTH * (1 + 3 / 6.0) + 24 * RUB, area(blocks(5, 3, 3, c -> c[0] == 0 || c[0] == 4)), 1e-9, "the wake of a wide wall is longer");
        assertEquals(3 * BOTH * (1 + 3 / 4.0) + 16 * RUB, area(blocks(5, 1, 3, c -> c[0] == 0 || c[0] == 4)), 1e-9, "that of a wide and low one isn't");
        double dotted = area(blocks(17, 1, 1, c -> c[0] % 2 == 0));
        assertEquals(BOTH * 5 + 36 * RUB, dotted, 1e-9);
        // nothing thin beside a gap or in it closes it
        List<BodyDrag.Box> chain = blocks(17, 1, 1, c -> c[0] % 2 == 0), beside = blocks(17, 1, 1, c -> c[0] % 2 == 0), carpet = blocks(17, 1, 1, c -> c[0] % 2 == 0);
        for (int k = 0; k < 17; k++) {
            chain.add(box(k, 1, 6.5 / 16, k + 1, 1 + 3 / 16.0, 9.5 / 16));
            beside.add(box(k, 6.5 / 16, 1, k + 1, 9.5 / 16, 1 + 3 / 16.0));
            if (k % 2 == 1) {
                carpet.add(box(k, 0, 0, k + 1, 1 / 16.0, 1));
            }
        }
        assertTrue(area(chain) > dotted && area(beside) > dotted && area(carpet) > 0.95 * dotted, dotted + ", with a chain " + area(chain) + ", with carpets " + area(carpet));
        List<BodyDrag.Box> stairs = new ArrayList<>();
        for (int k = 0; k < 16; k++) {
            stairs.add(box(k, 0, 0, k + 1, 0.5, 1));
            stairs.add(box(k, 0.5, 0, k + 0.5, 1, 1));
        }
        assertEquals(area(blocks(16, 1, 1, c -> true)), area(stairs), 0.04, "stairs, notch after notch");
    }

    @Test
    void thinThingsAreAsWideAsTheyAre() {
        assertEquals(BOTH * 2 / 16 + RUB * (2 + 2 * 2 / 16.0), area(List.of(box(0, 0, 7 / 16.0, 1, 1, 9 / 16.0))), 1e-9, "a pane along the flight");
        assertEquals(BOTH, area(List.of(box(7 / 16.0, 0, 0, 9 / 16.0, 1, 1))), 0.01, "a pane across it");
        assertEquals(BOTH * 3 / 16, area(List.of(box(0, 0, 0, 1, 1, 3 / 16.0))), 0.02, "a trapdoor");
        double[] post = {6 / 16.0, 9 / 16.0}, chain = {6.5 / 16, 9.5 / 16}; // a chain's edges lie between the pixels, where the rays are
        assertEquals(area(List.of(box(post[0], post[0], 0, post[1], post[1], 1))), area(List.of(box(chain[0], chain[0], 0, chain[1], chain[1], 1))), 1e-9, "hanging");
        assertEquals(area(List.of(box(0, post[0], post[0], 1, post[1], post[1]))), area(List.of(box(0, chain[0], chain[0], 1, chain[1], chain[1]))), 1e-9, "along the flight");
    }

    @Test
    void freeThingsHideNothing() {
        List<BodyDrag.Box> beam = blocks(4, 1, 1, c -> true);
        double alone = area(beam);
        beam.add(free(box(-1, 0, 0, 0, 1, 1)));
        beam.add(free(box(4, 0, 0, 5, 1, 1)));
        assertEquals(alone, area(beam), 1e-9);
        assertSame(BodyDrag.NONE, BodyDrag.of(List.of(free(box(0, 0, 0, 1, 1, 1))), List.of(), Vector3D.PLUS_I));
        // half a gap shut by one of them: only the rays that meet it feel it, whichever half comes first
        List<BodyDrag.Box> two = List.of(box(0, 0, 0, 1, 1, 1), box(3, 0, 0, 4, 1, 1));
        double[] shut = new double[4];
        for (int k = 0; k < 4; k++) {
            List<BodyDrag.Box> with = new ArrayList<>(two);
            if (k > 0) {
                with.add(free(box(1, k == 2 ? 0.5 : 0, 0, 3, k == 1 ? 0.5 : 1, 1)));
            }
            shut[k] = area(with);
        }
        assertEquals(shut[1], shut[2], 1e-9);
        assertEquals((shut[0] + shut[3]) / 2, shut[1], 1e-9);
    }

    /** What stands out to a side pulls there, whatever its place along the flight. */
    @Test
    void itActsWhereItsPartsStand() {
        List<BodyDrag.Box> beam = blocks(10, 1, 1, c -> true);
        Vector3D middle = new Vector3D(5, 0.5, 0.5);
        assertEquals(0, BodyDrag.of(beam, List.of(), Vector3D.PLUS_I).arm(middle, Vector3D.PLUS_I).getNorm(), 1e-9);
        beam.add(box(2, -3, 0, 3, -2, 1)); // a wheel, three blocks under it and ahead of its middle
        BodyDrag b = BodyDrag.of(beam, List.of(), Vector3D.PLUS_I);
        Vector3D arm = b.arm(middle, Vector3D.PLUS_I);
        double share = (BOTH + 3 * RUB) / b.area(); // its top, close under the beam, rubs nothing
        assertEquals(0, arm.distance(new Vector3D(0, -3 * share, 0)), 1e-9, "at " + arm);
        assertEquals(0, b.arm(middle.add(new Vector3D(7, 0, 0)), Vector3D.PLUS_I).distance(arm), 1e-12);
    }

    // ---- bodies ----------------------------------------------------------------------------------------------------

    private static List<Vector3D> square(double x, double w) {
        return List.of(new Vector3D(x, -w / 2, -w / 2), new Vector3D(x, w / 2, -w / 2), new Vector3D(x, w / 2, w / 2), new Vector3D(x, -w / 2, w / 2));
    }

    /** A square body: a place along x and a width, and so on. */
    private static List<BodyDrag.Hull> body(IntPredicate covered, Set<Integer> open, double... at) {
        List<BodyDrag.Hull> out = new ArrayList<>();
        for (int k = 0; k + 3 < at.length; k += 2) {
            out.add(BodyDrag.Hull.between(square(at[k], at[k + 1]), square(at[k + 2], at[k + 3]), Vector3D.PLUS_I, covered.test(k / 2), open, 0));
        }
        return out;
    }

    private static double area(List<BodyDrag.Hull> body, List<BodyDrag.Box> inside) {
        return BodyDrag.of(inside, body, Vector3D.PLUS_I).area();
    }

    private static final double[] SLIM = {0, 0.25, 3, 1.5, 10, 1.5, 17, 1.5, 20, 0.25};

    @Test
    void aSkinWithAPointHasLittleDrag() {
        double covered = area(body(k -> true, Set.of(), SLIM), List.of()), bare = area(body(k -> false, Set.of(), SLIM), List.of());
        double sides = 14 * 6 + 2 * 4 * (1.5 + 0.25) / 2 * Math.hypot(3, 0.625), tips = 0.25 * 0.25 * BOTH;
        assertEquals(sides * RUB + tips, covered, 1e-6);
        assertEquals(sides * RUB + 1.5 * 1.5 * BOTH, bare, 1e-6, "bare hoops drag as if they were filled");
        assertEquals(0, BodyDrag.of(List.of(), body(k -> true, Set.of(), SLIM), Vector3D.PLUS_I).at().distance(new Vector3D(10, 0, 0)), 1e-9);
        assertEquals(9 * BOTH + 16 * 12 * RUB, area(body(k -> true, Set.of(), 0, 3, 16, 3), List.of()), 1e-6, "a box is a box");
        // a side an odd number of pixels from the middle lies on rays: they belong to the bay as little as to the point before it
        double[] wide = new double[3];
        for (int k = 0; k < 3; k++) {
            wide[k] = area(body(i -> true, Set.of(), 0, 0.25, 3, 1.5 + k / 16.0, 10, 1.5 + k / 16.0, 17, 1.5 + k / 16.0, 20, 0.25), List.of());
        }
        assertEquals((wide[0] + wide[2]) / 2, wide[1], 0.02, "25 pixels, between 24 and 26");
        // what is inside makes no difference; what looks out does
        List<BodyDrag.Box> row = new ArrayList<>();
        for (int x = 0; x < 20; x++) {
            row.add(box(x, -0.5, -0.5, x + 1, 0.5, 0.5));
        }
        assertEquals(covered, area(body(k -> true, Set.of(), SLIM), row.subList(4, 16)), 0.02);
        assertTrue(area(body(k -> true, Set.of(), SLIM), row) > covered + 0.8, "the row's blunt ends stand out of the points");
    }

    /** A blunt nose has all of its front, a steep tail all of its rear, though one as steep ahead still helps. */
    @Test
    void slopesCountByTheirAngle() {
        double[] noses = new double[4], tails = new double[4];
        double[] lengths = {8, 3, 1.5, 0.5};
        for (int k = 0; k < 4; k++) {
            double n = lengths[k];
            noses[k] = area(body(i -> true, Set.of(), 0, 0.25, n, 3, 20, 3), List.of()) - RUB * (4 * 1.625 * Math.hypot(n, 1.375) + 12 * (20 - n)) - 0.2 * 9;
            tails[k] = area(body(i -> true, Set.of(), 0, 3, 20 - n, 3, 20, 0.25), List.of()) - RUB * (4 * 1.625 * Math.hypot(n, 1.375) + 12 * (20 - n)) - 0.7 * 9;
        }
        double[] at = {9.75, 24.62, 42.51, 70.02};
        for (int k = 0; k < 4; k++) {
            double s = Math.pow(Math.sin(Math.toRadians(at[k])), 2), fair = Math.pow(Math.sin(Math.toRadians(20)), 2), slant = 9 - 0.0625;
            assertEquals(0.7 * (0.0625 + slant * Math.max(0, (s - fair) / (1 - fair))), noses[k], 0.01, "a nose at " + at[k]);
            assertEquals(0.2 * (0.0625 + slant * Math.clamp((at[k] - 15) / 15, 0, 1)), tails[k], 0.01, "a tail at " + at[k]);
        }
    }

    /** All the ways to cover four pieces: one more never makes it worse, and none is worse than bare hoops. */
    @Test
    void aFurtherCoverNeverHurts() {
        double[] got = new double[16];
        for (int m = 0; m < 16; m++) {
            int mask = m;
            got[m] = area(body(k -> (mask >> k & 1) != 0, Set.of(), SLIM), List.of());
        }
        for (int m = 0; m < 16; m++) {
            for (int k = 0; k < 4; k++) {
                assertTrue(got[m | 1 << k] <= got[m] + 1e-9, "covering " + k + " after " + Integer.toBinaryString(m) + ": " + got[m] + " to " + got[m | 1 << k]);
            }
        }
        assertTrue(got[0b1001] > got[15] + 1, "two covers, at the ends, are as good as all");
    }

    @Test
    void openPiecesAreBlunt() {
        double[] flat = {0, 1.5, 4, 1.5}, nose = {0, 0.5, 4, 1.5};
        assertEquals(area(body(k -> true, Set.of(), flat), List.of()), area(body(k -> true, Set.of(1), flat), List.of()), 1e-9, "a side the air runs along");
        double closed = area(body(k -> true, Set.of(), nose), List.of()), open = area(body(k -> true, Set.of(1), nose), List.of());
        assertEquals(0.7 * (1.5 * 1.5 - 0.25) / 4, open - closed, 0.03, "a windshield left out");
        double[] tail = {0, 1.5, 4, 0.5};
        assertEquals(0.2 * (1.5 * 1.5 - 0.25) / 4, area(body(k -> true, Set.of(1), tail), List.of()) - area(body(k -> true, Set.of(), tail), List.of()), 0.02, "a rear window left out");
        for (double[] end : List.of(nose, tail)) { // rays along the edges between two sides count alike whichever side it is
            for (int side = 0; side < 4; side++) {
                assertEquals(area(body(k -> true, Set.of(1), end), List.of()), area(body(k -> true, Set.of(side), end), List.of()), 1e-9, "side " + side);
            }
        }
        // the ends of an opening cost on a row along the flight only
        List<BodyDrag.Hull> cut = List.of(BodyDrag.Hull.between(square(0, 1.5), square(4, 1.5), Vector3D.PLUS_I, true, Set.of(), 2));
        assertEquals(area(body(k -> true, Set.of(), flat), List.of()) + 2 * 0.125, area(cut, List.of()), 1e-9);
        assertEquals(BodyDrag.of(List.of(), body(k -> true, Set.of(), flat), Vector3D.PLUS_K).area(), BodyDrag.of(List.of(), cut, Vector3D.PLUS_K).area(), 1e-9);
        assertEquals(4 * 1.5 * BOTH + RUB * 24, BodyDrag.of(List.of(), cut, Vector3D.PLUS_K).area(), 0.01, "across the flight");
    }

    /** Blocks that stand out of a skin have their own drag, and one before a flat nose hides its share of that. */
    @Test
    void anEngineBeforeItsNose() {
        double body = area(body(k -> true, Set.of(), 0, 3, 16, 3), List.of());
        assertEquals(body + 4 * RUB, area(body(k -> true, Set.of(), 0, 3, 16, 3), List.of(box(-1, -0.5, -0.5, 0, 0.5, 0.5))), 0.01);
        assertEquals(body + BOTH + 3 * RUB, area(body(k -> true, Set.of(), 0, 3, 16, 3), List.of(box(8, 1.5, -0.5, 9, 2.5, 0.5))), 0.01, "a wheel under its skin");
        double[] wide = {0, 4, 10, 4}; // it closes the gap between two blocks on it from below, as other blocks would
        assertEquals(area(body(k -> true, Set.of(), wide), List.of()) + BOTH * (1 + 3 / 7.0) + 6 * RUB,
                area(body(k -> true, Set.of(), wide), List.of(box(4, 2, 0, 5, 3, 1), box(6, 2, 0, 7, 3, 1))), 1e-6, "two blocks on it");
    }

    @Test
    void largeCraftsTakeNoTime() {
        double[] many = new double[130];
        for (int k = 0; k < 65; k++) {
            many[2 * k] = 2 * k;
            many[2 * k + 1] = 6 + k % 2;
        }
        List<BodyDrag.Box> blocks = blocks(100, 24, 24, c -> c[1] % 23 == 0 || c[2] % 23 == 0 || c[0] % 99 == 0);
        for (int x = 3; x < 99; x += 3) { // chests in all of its hold: every line has all of its rays, and a gap after each of them
            for (int y = 1; y < 23; y++) {
                for (int z = 1; z < 23; z++) {
                    blocks.add(box(x + 1 / 16.0, y + 1 / 16.0, z, x + 15 / 16.0, y + 15 / 16.0, z + 14 / 16.0));
                }
            }
        }
        ThreadMXBean clock = ManagementFactory.getThreadMXBean(); // this thread's own time: a busy machine isn't a slow method
        long from = clock.getCurrentThreadCpuTime();
        BodyDrag.of(blocks, List.of(), Vector3D.PLUS_I);
        BodyDrag.of(List.of(), body(k -> true, Set.of(), many), Vector3D.PLUS_I);
        double ms = (clock.getCurrentThreadCpuTime() - from) / 1e6;
        assertTrue(ms < 3000, ms + " ms");
    }
}
