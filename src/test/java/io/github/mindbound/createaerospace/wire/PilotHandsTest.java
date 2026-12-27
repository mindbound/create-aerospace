package io.github.mindbound.createaerospace.wire;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PilotHandsTest {

    @Test
    void theStickStaysWhereItIsMovedAndHasAMiddle() {
        PilotHands h = new PilotHands();
        h.move(0.09, -0.09);
        assertTrue(h.roll() == 0 && h.pitch() == 0 && h.x() == 0.09 && h.y() == -0.09, "the middle is a tenth wide");
        h.move(0.02, 0);
        assertTrue(h.roll() > 0 && h.roll() < 0.02, "it doesn't jump at the edge of the middle: " + h.roll());
        h.move(0.44, 0.09 + 0.55);
        assertEquals(0.5, h.roll(), 1e-6);
        assertEquals(0.5, h.pitch(), 1e-6);
        h.move(5, -5);
        assertTrue(h.roll() == 1 && h.pitch() == -1, h.roll() + ", " + h.pitch());
        h.move(-0.5, 0); // back from the stop at once, however far the hand went past it
        assertEquals(0.4 / 0.9, h.roll(), 1e-6);
        h.push(false, true);
        h.center();
        assertTrue(h.roll() == 0 && h.pitch() == 0 && h.yaw() > 0, "the pedals aren't the hand's");
    }

    @Test
    void theViewStaysAsThePilotLeavesItButNotAfterAGlance() {
        PilotHands h = new PilotHands();
        assertEquals(0, h.tilt());
        h.looked(20, -10);
        assertEquals(20, h.tilt());
        for (double[] glance : new double[][] {{26, 0}, {-26, 0}, {0, 31}, {5, -60}}) {
            h.looked(glance[0], glance[1]);
            assertEquals(20, h.tilt(), "after a glance " + glance[0] + " down and " + glance[1] + " aside");
        }
        h.looked(-25, 30);
        assertEquals(-25, h.tilt());
        h.center();
        h.rest();
        assertEquals(-25, h.tilt(), "it is the head's, not the hand's");
    }

    @Test
    void thePedalsGoWithTheKeysAndComeBack() {
        PilotHands h = new PilotHands();
        for (int i = 0; i < 9; i++) {
            h.push(false, true);
        }
        assertTrue(h.yaw() > 0.85 && h.yaw() < 1, "after 9 ticks " + h.yaw());
        h.push(false, true);
        h.push(false, true);
        assertEquals(1, h.yaw());
        for (int i = 0; i < 6; i++) {
            h.push(true, true); // both: none
        }
        assertTrue(h.yaw() > 0.1 && h.yaw() < 0.2, "let go for 6 ticks " + h.yaw());
        h.push(false, false);
        h.push(false, false);
        assertEquals(0, h.yaw());
        h.push(true, false);
        assertEquals(-0.1f, h.yaw());
        h.rest();
        assertEquals(0, h.yaw());
    }
}
