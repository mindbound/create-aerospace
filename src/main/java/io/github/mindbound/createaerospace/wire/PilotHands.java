package io.github.mindbound.createaerospace.wire;

/** How far a pilot's hand and feet have moved a stick and pedals. Plain Java, for the unit tests. */
public final class PilotHands {

    /** What is the middle of the stick still, of the whole way. */
    private static final double MIDDLE = 0.1;
    /** What the pedals do of their way in a tick, pushed and let go. */
    private static final float PUSH = 1 / 10f, BACK = 1 / 7f;

    /** How far from straight ahead, up or down, the view stays when the look key comes up, and how far to a side it may be for that, in degrees: beyond it the pilot only looked at something. */
    private static final double TILT = 25, ASIDE = 30;

    private double x, y; // the stick to the right and back, -1 to 1
    private float pedals; // the right one ahead, -1 to 1
    private double tilt;

    /** The hand goes so far to the right and toward the pilot, in whole ways of the stick. */
    public void move(double right, double back) {
        x = Math.clamp(x + right, -1, 1);
        y = Math.clamp(y + back, -1, 1);
    }

    /** The stick in the middle. */
    public void center() {
        x = y = 0;
    }

    /** A tick with these feet pushing; with none or both the pedals come back. */
    public void push(boolean left, boolean right) {
        float to = left == right ? 0 : right ? 1 : -1, step = to == 0 ? BACK : PUSH;
        pedals += Math.clamp(to - pedals, -step, step);
    }

    /** The feet off, at once. */
    public void rest() {
        pedals = 0;
    }

    /** The look key came up with the view this far below straight ahead and this far to a side, in degrees. */
    public void looked(double below, double aside) {
        if (Math.abs(below) <= TILT && Math.abs(aside) <= ASIDE) {
            tilt = below;
        }
    }

    /** How far below straight ahead the view is held, in degrees. */
    public double tilt() {
        return tilt;
    }

    /** Where the hand is, the middle not taken out. */
    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    /** What the craft is told: 0 in the middle, and from its edge on from 0 to the whole. */
    public float roll() {
        return value(x);
    }

    public float pitch() {
        return value(y);
    }

    public float yaw() {
        return pedals;
    }

    private static float value(double moved) {
        return Math.abs(moved) < MIDDLE ? 0 : (float) ((moved - Math.copySign(MIDDLE, moved)) / (1 - MIDDLE));
    }
}
