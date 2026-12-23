package io.github.mindbound.createaerospace.aeropanel;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AeroPanelHingeBarTest {

    private static final AeroPanelShape POINTED = AeroPanelShape.of((i, j) -> 0.5 + (i == 0 ? 0 : 0.05), (i, j) -> 0.5 - (i == 0 ? 0 : 0.05));

    /** Every edge with a point pushed up. */
    private static final AeroPanelShape BENT = AeroPanelShape.of((i, j) -> i % 8 == 0 && j == 1 || j % 8 == 0 && i == 2 ? 0.7 : 0.5625, (i, j) -> i % 8 == 0 && j == 1 || j % 8 == 0 && i == 2 ? 0.575 : 0.4375);

    @Test
    void aStraightEdgeTakesOneRunAndStandsJustOut() {
        for (int front = 0; front < 4; front++) {
            List<AeroPanelHingeBar.Face> faces = AeroPanelHingeBar.faces(AeroPanelShape.DEFAULT, front);
            assertEquals(8 + 6, faces.size());
            double top = faces.stream().flatMap(f -> Arrays.stream(f.corners())).mapToDouble(c -> c[1]).max().orElseThrow();
            assertEquals(9 / 16.0 + 1 / 64.0, top, 1e-9);
            int across = front < 2 ? 0 : 2;
            var along = faces.stream().filter(f -> f.side() < 0).flatMap(f -> Arrays.stream(f.corners())).mapToDouble(c -> c[2 - across]).summaryStatistics();
            assertTrue(along.getMin() < -1 / 300.0 && along.getMax() > 1 + 1 / 300.0, "an end level with the panel's side flickers: " + along);
            double edge = front % 2 == 0 ? 0 : 1;
            for (AeroPanelHingeBar.Face f : faces) {
                if (f.side() >= 0) { // the middle of each side is the radius away from the hinge line
                    double u = 0, h = 0;
                    for (double[] c : f.corners()) {
                        u += c[across] / 4;
                        h += c[1] / 4;
                    }
                    assertEquals(5 / 64.0, Math.hypot(u - edge, h - 0.5), 1e-9, "front " + front + " side " + f.side());
                }
            }
        }
    }

    @Test
    void itClosesShowsItsOutsideAndCoversTheEdgeWhateverTheShape() {
        for (AeroPanelShape shape : List.of(AeroPanelShape.DEFAULT, AeroPanelTestShapes.CAMBER_TWIST, AeroPanelTestShapes.WAVE, AeroPanelTestShapes.TALL, POINTED, BENT)) {
            for (int front = 0; front < 4; front++) {
                Map<String, Integer> edges = new HashMap<>();
                double volume = 0;
                for (AeroPanelHingeBar.Face f : AeroPanelHingeBar.faces(shape, front)) {
                    for (int c = 0; c < 4; c++) {
                        String a = name(f.corners()[c]), b = name(f.corners()[(c + 1) % 4]);
                        edges.merge(a.compareTo(b) < 0 ? a + b : b + a, a.compareTo(b) < 0 ? 1 : 100, Integer::sum);
                    }
                    volume += volume(f.corners()[0], f.corners()[1], f.corners()[2]) + volume(f.corners()[0], f.corners()[2], f.corners()[3]);
                }
                // each edge once either way: no holes, and every face seen from the same side, which is the outside
                assertTrue(edges.values().stream().allMatch(n -> n == 101), "a hole in it, or a face inside out, front " + front);
                assertTrue(volume > 0, "inside out, front " + front);
                for (int k = 0; k <= 8; k++) { // the wing's surfaces at the edge lie inside
                    double[] p = AeroPanelHingeBar.point(shape, front, k);
                    int i = front == 0 ? 0 : front == 1 ? 8 : k, j = front == 2 ? 0 : front == 3 ? 8 : k;
                    assertTrue(p[3] >= shape.upper(i, j) - p[1] + 1 / 64.0 - 1e-9 && p[3] >= p[1] - shape.lower(i, j) + 1 / 64.0 - 1e-9 && p[3] >= 1 / 32.0);
                }
            }
        }
        assertEquals(1 / 32.0, AeroPanelHingeBar.point(POINTED, 0, 3)[3], 1e-9);
        assertTrue(AeroPanelHingeBar.faces(AeroPanelTestShapes.CAMBER_TWIST, 2).size() > 14, "a curved edge is followed");
    }

    private static double volume(double[] a, double[] b, double[] c) {
        return (a[0] * (b[1] * c[2] - b[2] * c[1]) + a[1] * (b[2] * c[0] - b[0] * c[2]) + a[2] * (b[0] * c[1] - b[1] * c[0])) / 6;
    }

    private static String name(double[] p) {
        return String.format("(%.6f %.6f %.6f)", p[0], p[1], p[2]);
    }
}
