package io.github.mindbound.createaerospace.rigging;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NumbersTest {

    @Test
    void whatIsShownCanBeTypedAgain() {
        for (int n = -160; n <= 160; n++) {
            assertEquals(n, Numbers.pixels(Numbers.text(n)), Numbers.text(n));
        }
        assertEquals("1.56", Numbers.text(25));
        assertEquals("-0.19", Numbers.text(-3));
    }

    @Test
    void aNumberMayBeHalfTyped() {
        for (String s : new String[] {"", "-", ".", "-."}) {
            assertTrue(Numbers.isBegun(s), s);
            assertNull(Numbers.pixels(s), s);
        }
        assertEquals(-16, Numbers.pixels("-1."));
        assertEquals(8, Numbers.pixels(".5"));
        assertEquals(160, Numbers.pixels("999999"));
        for (String s : new String[] {"1-", "1.2.3", "e", "1 ", "NaN"}) {
            assertFalse(Numbers.isBegun(s), s);
            assertNull(Numbers.pixels(s), s);
        }
    }

    @Test
    void scrollingStopsAtWholeSteps() {
        assertEquals(26, Numbers.scrolled(25, 1, 1));
        assertEquals(22, Numbers.scrolled(25, -3, 1));
        assertEquals(28, Numbers.scrolled(25, 1, 4));
        assertEquals(24, Numbers.scrolled(25, -1, 4));
        assertEquals(20, Numbers.scrolled(24, -1, 4));
        assertEquals(0, Numbers.scrolled(-3, 1, 4));
        assertEquals(-8, Numbers.scrolled(-3, -2, 4));
    }
}
