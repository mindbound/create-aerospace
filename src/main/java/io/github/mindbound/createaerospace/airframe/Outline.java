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
 * @param sill   how high over the row's bottom its straight sides part into an upper and a lower half, as chosen: what is drawn stays on the straight side
 */
public record Outline(int width, int height, int upper, int lower, int bottom, int sill) {

    /** Its least and most width and height. */
    public static final int LEAST = 4, MOST = 114;
    /** How far it reaches: 7.5 blocks below and above the row's cell. */
    public static final int LOWEST = -120, HIGHEST = 136;
    /** Round the row alone. */
    public static final Outline ROW = new Outline(24, 24, 6, 6, -4);
    /** Right over a floor that lies on the row: from there on up a side can be a window or a door. */
    private static final int SILL = 17;
    /** What stands inside keeps this far from it: the hoop is 2 pixels thick, and a corner of 6 takes a little more. */
    private static final int MARGIN = 4;
    /** Flat pieces to a corner. The same for every outline, or the strips between two of them wouldn't be flat. */
    private static final int CHORDS = 2;
    /** The points of {@link #points} a long bar runs from: the middle of each corner. */
    public static final int[] BARS = {1, 4, 8, 11};
    private static final double SLANT = Math.sqrt(2) - 1;

    /** The numbers that can be pulled; {@link #LENGTH} is an end's, and at a hoop how far along the row it stands. */
    public enum Grip {
        WIDTH, TOP, BOTTOM, UPPER, LOWER, SILL, LENGTH;

        /** A number as players read it: the top and the sill over the row, the bottom under it. */
        public int told(int n) {
            return this == TOP || this == SILL ? n - 16 : this == BOTTOM ? -n : n;
        }

        /** The number that reads so. */
        public int meant(int told) {
            return this == TOP || this == SILL ? told + 16 : this == BOTTOM ? -told : told;
        }
    }

    public Outline(int width, int height, int upper, int lower, int bottom) {
        this(width, height, upper, lower, bottom, SILL);
    }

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
            case SILL -> Mth.clamp(sill, bottom + of(Grip.LOWER), top() - of(Grip.UPPER));
            case LENGTH -> 0;
        };
    }

    /** How high the straight sides are, and how much of that is over the sill or under it. */
    int side() {
        return half(true) + half(false);
    }

    int half(boolean upper) {
        return upper ? top() - of(Grip.UPPER) - of(Grip.SILL) : of(Grip.SILL) - of(Grip.LOWER) - bottom;
    }

    public Outline withSill(int to) {
        return new Outline(width, height, upper, lower, bottom, to);
    }

    /** Round the row alone, with this one's sill. */
    Outline row() {
        return new Outline(ROW.width, ROW.height, ROW.upper, ROW.lower, ROW.bottom, sill);
    }

    private int round() {
        return Math.min(width, height) / 2;
    }

    /** With one number changed as far as it goes. A hoop, unlike an end, keeps 4 pixels of its row's cell: it goes round its frame, or through it where that isn't drawn. */
    public Outline with(Grip grip, int value, boolean hoop) {
        Outline to = switch (grip) {
            case WIDTH -> new Outline(Mth.clamp(value, LEAST, MOST), height, upper, lower, bottom, sill);
            case TOP -> new Outline(width, Mth.clamp(value, Math.max(bottom + LEAST, hoop ? LEAST : LOWEST), Math.min(HIGHEST, bottom + MOST)) - bottom, upper, lower, bottom, sill);
            case BOTTOM -> {
                int low = Mth.clamp(value, Math.max(LOWEST, top() - MOST), Math.min(top(), hoop ? 16 : HIGHEST) - LEAST);
                yield new Outline(width, top() - low, upper, lower, low, sill);
            }
            case UPPER -> new Outline(width, height, Mth.clamp(value, 0, round()), lower, bottom, sill);
            case LOWER -> new Outline(width, height, upper, Mth.clamp(value, 0, round()), bottom, sill);
            case SILL -> new Outline(width, height, upper, lower, bottom, Mth.clamp(value, bottom + of(Grip.LOWER), top() - of(Grip.UPPER)));
            case LENGTH -> this;
        };
        return to.of(grip) == of(grip) ? this : to; // a sill or a corner chosen beyond what fits now is kept for when it does
    }

    /** Half as large about the same middle. */
    public Outline half() {
        int h = Math.max(LEAST, height / 2);
        return new Outline(Math.max(LEAST, width / 2), h, upper / 2, lower / 2, bottom + (height - h) / 2, sill);
    }

    /** Made larger where it must be to hold things that reach {@code aside} blocks to either side and {@code up} blocks over the row's bottom. */
    public Outline holding(double aside, double up) {
        int w = Math.max(width, Math.min(MOST, 2 * (Mth.ceil(aside * 16 - 1e-4) + MARGIN)));
        int high = Math.max(top(), Math.min(Math.min(bottom, -MARGIN) + MOST, Mth.ceil(up * 16 - 1e-4) + MARGIN)), low = Math.max(Math.min(bottom, -MARGIN), high - MOST);
        return new Outline(w, high - low, upper, lower, low, sill);
    }

    /** The outline a straight skin has the share {@code t} of the way to another one. */
    public Outline toward(Outline to, double t) {
        int low = lerp(bottom, to.bottom, t);
        return new Outline(lerp(width, to.width, t), lerp(top(), to.top(), t) - low, lerp(upper, to.upper, t), lerp(lower, to.lower, t), low, lerp(sill, to.sill, t));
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
     * point k of any other, and the edge between k and k + 1 points the same way in all of them. {@code inset}: so much smaller all round, or larger if it is negative.
     */
    public List<double[]> points(double inset) {
        double w = Math.max(0, width / 32.0 - inset), middle = (bottom + height / 2.0) / 16, h = Math.max(0, height / 32.0 - inset), most = Math.min(w, h);
        double ru = upper == 0 ? 0 : Mth.clamp(upper / 16.0 - inset, 0, most), rl = lower == 0 ? 0 : Mth.clamp(lower / 16.0 - inset, 0, most), low = middle - h, high = middle + h;
        double[][] corners = {{-w + ru, high - ru, ru, 180}, {w - ru, high - ru, ru, 90}, {w - rl, low + rl, rl, 0}, {-w + rl, low + rl, rl, -90}};
        List<double[]> out = new ArrayList<>();
        for (double[] c : corners) {
            for (int i = 0; i <= CHORDS; i++) {
                double a = Math.toRadians(c[3] - 90.0 * i / CHORDS);
                out.add(new double[] {c[0] + c[2] * Math.cos(a), c[1] + c[2] * Math.sin(a)});
            }
        }
        double waist = Mth.clamp(sill / 16.0, low + rl, high - ru);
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
            case SILL -> new double[] {side * w, of(Grip.SILL) / 16.0};
            case LENGTH -> new double[] {0, (low + high) / 2};
        };
    }

    /** The way it is pulled there: x and y, a unit long; none for an end's length, which runs along the row. */
    public static double[] way(Grip grip, boolean right) {
        double side = right ? 1 : -1, d = Math.sqrt(0.5);
        return switch (grip) {
            case WIDTH -> new double[] {side, 0};
            case TOP, BOTTOM, SILL -> new double[] {0, 1};
            case UPPER -> new double[] {-side * d, -d};
            case LOWER -> new double[] {-side * d, d};
            case LENGTH -> new double[] {0, 0};
        };
    }

    /** How much a number grows for a block of pull. */
    public static double gain(Grip grip) {
        return switch (grip) {
            case WIDTH -> 32;
            case TOP, BOTTOM, SILL, LENGTH -> 16;
            case UPPER, LOWER -> 16 / SLANT;
        };
    }

    int[] save() {
        return new int[] {width, height, upper, lower, bottom, sill};
    }

    /** Null: not one of ours. */
    static @Nullable Outline load(int[] n, boolean hoop) {
        if (n.length != 5 && n.length != 6) { // 5: the first version's
            return null;
        }
        Outline o = new Outline(n[0], n[1], n[2], n[3], n[4], n.length == 5 ? SILL : n[5]);
        boolean ok = in(o.width, LEAST, MOST) && in(o.height, LEAST, MOST) && in(o.upper, 0, MOST / 2) && in(o.lower, 0, MOST / 2) && in(o.bottom, LOWEST, HIGHEST - o.height) && in(o.sill, LOWEST, HIGHEST);
        return ok && (!hoop || o.bottom <= 16 - LEAST && o.top() >= LEAST) ? o : null;
    }

    private static boolean in(int n, int least, int most) {
        return n >= least && n <= most;
    }
}
