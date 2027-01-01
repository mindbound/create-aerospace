package io.github.mindbound.createaerospace.rigging;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WheelLayoutTest {

    private static int at(WheelLayout w, double degrees) {
        return w.toward(80 * Math.sin(Math.toRadians(degrees)), -80 * Math.cos(Math.toRadians(degrees)));
    }

    @Test
    void everyWayLeadsToTheSectorThatLiesThere() {
        WheelLayout w = new WheelLayout(2, 4, 4);
        for (int k = 0; k < 10; k++) {
            assertEquals(k, at(w, w.start(k) + 0.1));
            assertEquals(k, at(w, w.end(k) - 0.1));
        }
        assertEquals(357.5, w.end(9), 1e-9, "all the way round");
        assertEquals(5, w.start(2) - w.end(1), 1e-9, "a gap between two groups");
        assertEquals(0, w.start(1) - w.end(0), 1e-9, "none within one");
        // in a gap the nearer one
        assertEquals(9, at(w, -0.1));
        assertEquals(0, at(w, 0.1));
        assertEquals(1, at(w, w.end(1) + 2.4));
        assertEquals(2, at(w, w.end(1) + 2.6));
    }
}
