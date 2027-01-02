package io.github.mindbound.createaerospace.rigging;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** Pixels as the Rigging Tool's panel tells them: in blocks, with two decimals. Plain Java. */
public final class Numbers {

    private Numbers() {}

    /** More blocks than any hoop is large. */
    private static final double MOST = 10;

    public static String text(int pixels) {
        return String.format(Locale.ROOT, "%.2f", pixels / 16.0);
    }

    /** Whether somebody who types a number may have come so far. */
    public static boolean isBegun(String text) {
        return text.matches("-?\\d*\\.?\\d*");
    }

    /** The nearest pixel; null: there is no number in it yet. */
    public static @Nullable Integer pixels(String text) {
        return !isBegun(text) || text.chars().noneMatch(Character::isDigit) ? null : (int) Math.round(Math.clamp(Double.parseDouble(text), -MOST, MOST) * 16);
    }

    /** So many steps on, each to a multiple of {@code step}. */
    public static int scrolled(int from, int notches, int step) {
        return (notches > 0 ? Math.floorDiv(from, step) : Math.ceilDiv(from, step)) * step + notches * step;
    }
}
