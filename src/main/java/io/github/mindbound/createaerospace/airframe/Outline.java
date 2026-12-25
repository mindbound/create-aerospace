package io.github.mindbound.createaerospace.airframe;

import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A body's cross-section at one of its frames, a rounded rectangle about the row of blocks, the same on the left and on the right. All in whole pixels.
 *
 * @param upper  the radius of the upper corners, as chosen: what is drawn is at most half of the shorter side
 * @param lower  the radius of the lower corners
 * @param bottom how high its lowest line lies over the row's own bottom
 */
public record Outline(int width, int height, int upper, int lower, int bottom) {

    /** Its least and most width and height. */
    public static final int LEAST = 4, MOST = 114;
    /** How far it reaches: 7.5 blocks below and above the row's cell. */
    public static final int LOWEST = -120, HIGHEST = 136;
    /** Round the row alone. */
    public static final Outline ROW = new Outline(24, 24, 6, 6, -4);
    /** What stands inside keeps this far from it: the hoop is 2 pixels thick, and a corner of 6 takes a little more. */
    private static final int MARGIN = 4;
    /** Flat pieces to a corner. The same for every outline, or the strips between two of them wouldn't be flat. */
    private static final int CHORDS = 2;
    /** The points of {@link #points} a long bar runs from: the middle of each corner. */
    public static final int[] BARS = {1, 4, 8, 11};
    private static final double SLANT = Math.sqrt(2) - 1;

    /** The numbers that can be pulled; {@link #LENGTH} is an end's. */
    public enum Grip { WIDTH, TOP, BOTTOM, UPPER, LOWER, LENGTH }

    public int top() {
        return bottom + height;
    }

    public int of(Grip grip) {
        return switch (grip) {
            case WIDTH -> width;
            case TOP -> top();
            case BOTTOM -> bottom;
            case UPPER -> Math.min(upper, round());
            case LOWER -> Math.min(lower, round());
            case LENGTH -> 0;
        };
    }

    private int round() {
        return Math.min(width, height) / 2;
    }

    /** With one number changed as far as it goes. A hoop, unlike an end, keeps 4 pixels of its row's cell: its frame is drawn inside it. */
    public Outline with(Grip grip, int value, boolean hoop) {
        return switch (grip) {
            case WIDTH -> new Outline(Mth.clamp(value, LEAST, MOST), height, upper, lower, bottom);
            case TOP -> new Outline(width, Mth.clamp(value, Math.max(bottom + LEAST, hoop ? LEAST : LOWEST), Math.min(HIGHEST, bottom + MOST)) - bottom, upper, lower, bottom);
            case BOTTOM -> {
                int to = Mth.clamp(value, Math.max(LOWEST, top() - MOST), Math.min(top(), hoop ? 16 : HIGHEST) - LEAST);
                yield new Outline(width, top() - to, upper, lower, to);
            }
            case UPPER -> new Outline(width, height, Mth.clamp(value, 0, round()), lower, bottom);
            case LOWER -> new Outline(width, height, upper, Mth.clamp(value, 0, round()), bottom);
            case LENGTH -> this;
        };
    }

    /** Half as large about the same middle. */
    public Outline half() {
        int h = Math.max(LEAST, height / 2);
        return new Outline(Math.max(LEAST, width / 2), h, upper / 2, lower / 2, bottom + (height - h) / 2);
    }

    /** Made larger where it must be to hold things that reach {@code aside} blocks to either side and {@code up} blocks over the row's bottom. */
    public Outline holding(double aside, double up) {
        int w = Math.max(width, Math.min(MOST, 2 * (Mth.ceil(aside * 16 - 1e-4) + MARGIN)));
        int high = Math.max(top(), Math.min(Math.min(bottom, -MARGIN) + MOST, Mth.ceil(up * 16 - 1e-4) + MARGIN)), low = Math.max(Math.min(bottom, -MARGIN), high - MOST);
        return new Outline(w, high - low, upper, lower, low);
    }

    /** The outline a straight skin has the share {@code t} of the way to another one. */
    public Outline toward(Outline to, double t) {
        int low = lerp(bottom, to.bottom, t);
        return new Outline(lerp(width, to.width, t), lerp(top(), to.top(), t) - low, lerp(upper, to.upper, t), lerp(lower, to.lower, t), low);
    }

    private static int lerp(int a, int b, double t) {
        return (int) Math.round(a + (b - a) * t);
    }

    /** Round it once, in blocks. */
    public double girth() {
        List<double[]> p = points(0);
        double sum = 0;
        for (int k = 0; k < p.size(); k++) {
            double[] a = p.get(k), b = p.get((k + 1) % p.size());
            sum += Math.hypot(a[0] - b[0], a[1] - b[1]);
        }
        return sum;
    }

    /**
     * Its fourteen corners in blocks, x to the right of the row's middle and y up from its bottom, clockwise from the left: point k of one outline belongs to
     * point k of any other, and the edge between k and k + 1 points the same way in all of them. {@code inset}: so much smaller all round.
     */
    public List<double[]> points(double inset) {
        double w = Math.max(0, width / 32.0 - inset), middle = (bottom + height / 2.0) / 16, h = Math.max(0, height / 32.0 - inset), most = Math.min(w, h);
        double ru = Mth.clamp(upper / 16.0 - inset, 0, most), rl = Mth.clamp(lower / 16.0 - inset, 0, most), low = middle - h, high = middle + h;
        double[][] corners = {{-w + ru, high - ru, ru, 180}, {w - ru, high - ru, ru, 90}, {w - rl, low + rl, rl, 0}, {-w + rl, low + rl, rl, -90}};
        List<double[]> out = new ArrayList<>();
        for (double[] c : corners) {
            for (int i = 0; i <= CHORDS; i++) {
                double a = Math.toRadians(c[3] - 90.0 * i / CHORDS);
                out.add(new double[] {c[0] + c[2] * Math.cos(a), c[1] + c[2] * Math.sin(a)});
            }
        }
        double waist = (low + rl + high - ru) / 2; // a side has two halves: a cover's windows go in the upper one
        out.add(4 * (CHORDS + 1), new double[] {-w, waist});
        out.add(2 * (CHORDS + 1), new double[] {w, waist});
        return out;
    }

    /** Where a number is pulled, x and y as in {@link #points}; {@code right}: on the right side where there is one on each. */
    public double[] place(Grip grip, boolean right) {
        double side = right ? 1 : -1, w = width / 32.0, low = bottom / 16.0, high = top() / 16.0, off = 1 - Math.sqrt(0.5);
        double ru = of(Grip.UPPER) / 16.0 * off, rl = of(Grip.LOWER) / 16.0 * off;
        return switch (grip) {
            case WIDTH -> new double[] {side * w, (low + high) / 2};
            case TOP -> new double[] {0, high};
            case BOTTOM -> new double[] {0, low};
            case UPPER -> new double[] {side * (w - ru), high - ru};
            case LOWER -> new double[] {side * (w - rl), low + rl};
            case LENGTH -> new double[] {0, (low + high) / 2};
        };
    }

    /** The way it is pulled there: x and y, a unit long; none for an end's length, which runs along the row. */
    public static double[] way(Grip grip, boolean right) {
        double side = right ? 1 : -1, d = Math.sqrt(0.5);
        return switch (grip) {
            case WIDTH -> new double[] {side, 0};
            case TOP, BOTTOM -> new double[] {0, 1};
            case UPPER -> new double[] {-side * d, -d};
            case LOWER -> new double[] {-side * d, d};
            case LENGTH -> new double[] {0, 0};
        };
    }

    /** How much a number grows for a block of pull. */
    public static double gain(Grip grip) {
        return switch (grip) {
            case WIDTH -> 32;
            case TOP, BOTTOM, LENGTH -> 16;
            case UPPER, LOWER -> 16 / SLANT;
        };
    }

    int[] save() {
        return new int[] {width, height, upper, lower, bottom};
    }

    /** Null: not one of ours. */
    static @Nullable Outline load(int[] n, boolean hoop) {
        if (n.length != 5) {
            return null;
        }
        Outline o = new Outline(n[0], n[1], n[2], n[3], n[4]);
        boolean ok = in(o.width, LEAST, MOST) && in(o.height, LEAST, MOST) && in(o.upper, 0, MOST / 2) && in(o.lower, 0, MOST / 2) && in(o.bottom, LOWEST, HIGHEST - o.height);
        return ok && (!hoop || o.bottom <= 16 - LEAST && o.top() >= LEAST) ? o : null;
    }

    private static boolean in(int n, int least, int most) {
        return n >= least && n <= most;
    }
}
