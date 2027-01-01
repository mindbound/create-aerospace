package io.github.mindbound.createaerospace.rigging;

/** Where the sectors of a round menu lie: clockwise from the top, in degrees, all of one size, the groups a little apart. Plain Java. */
public final class WheelLayout {

    /** Between two groups. */
    private static final double APART = 5;

    private final double[] starts;
    private final double step;

    /** @param groups how many sectors each group has */
    public WheelLayout(int... groups) {
        int n = 0;
        for (int g : groups) {
            n += g;
        }
        starts = new double[n];
        step = (360 - APART * groups.length) / n;
        double a = APART / 2;
        int k = 0;
        for (int g : groups) {
            for (int i = 0; i < g; i++, a += step) {
                starts[k++] = a;
            }
            a += APART;
        }
    }

    public double start(int sector) {
        return starts[sector];
    }

    public double end(int sector) {
        return starts[sector] + step;
    }

    /** The sector that lies this way from the middle, x to the right and y down: the nearest one between two groups, too. */
    public int toward(double x, double y) {
        double a = Math.toDegrees(Math.atan2(x, -y));
        int best = 0;
        double least = 360;
        for (int k = 0; k < starts.length; k++) {
            double off = Math.abs(Math.IEEEremainder(a - starts[k] - step / 2, 360));
            if (off < least) {
                least = off;
                best = k;
            }
        }
        return best;
    }
}
