package io.github.mindbound.createaerospace.cockpit;

import dev.mccastle91.createcontrolling.api.ConsoleApi;
import dev.mccastle91.createcontrolling.panel.element.PanelElementType;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart.Face;
import net.minecraft.util.Mth;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The flight instruments, parts of Control Panels' consoles. Their names are saved with every console (Control Panels drops a part it doesn't know): final.
 * What a hand's angle means here and what is painted on the faces ({@code textures/block/instrument}) go together, and a game test holds them to it.
 */
public enum Instrument {
    AIRSPEED(true, 40, 20, 40, 80), // meters a second
    ATTITUDE(true, 0),
    ALTIMETER(false, 0),
    TURN_AND_SLIP(true, 36, 36, 90), // degrees a second
    HEADING(true, 0),
    VERTICAL_SPEED(false, 5, 5, 10), // meters a second
    LIFT_GAUGE(false, 0), // the share of the lift its wing can give, 1: it stalls
    HEIGHT_OVER_GROUND(false, 0); // blocks

    /** How far a hand goes past the end of its scale, in degrees: it is seen to stand at the stop. */
    private static final double STOP = 4;
    /** From this many times the stall speed on a craft flies safely: a turn banked by 45 degrees doesn't stall it. */
    private static final double SAFE = 1.2;

    /** Whether it has to know which way the nose is. */
    public final boolean needsNose;
    /** The end of the scale a new one has, and all there are; none for those with one scale. */
    public final int usualScale;
    public final List<Integer> scales;
    private PanelElementType<InstrumentPart> type;

    Instrument(boolean needsNose, int usualScale, Integer... scales) {
        this.needsNose = needsNose;
        this.usualScale = usualScale;
        this.scales = List.of(scales);
    }

    public PanelElementType<InstrumentPart> type() {
        return type;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Where its hand stands, in degrees from the top, clockwise. Of those with a hand only. */
    public double angle(double value, int scale) {
        return switch (this) {
            case AIRSPEED -> Mth.clamp(-135 + 270 * value / scale, -135 - STOP, 135 + STOP);
            case VERTICAL_SPEED -> Mth.clamp(-90 + 150 * value / scale, -240 - STOP, 60 + STOP);
            case TURN_AND_SLIP -> Mth.clamp(60 * value / scale, -60 - STOP, 60 + STOP);
            case ALTIMETER -> 3.6 * Mth.positiveModulo(value, 100);
            case LIFT_GAUGE -> Mth.clamp(-120 + 240 * value / 1.1, -120, 120 + STOP);
            case HEIGHT_OVER_GROUND -> Mth.clamp(value < 10 ? -135 + 13.5 * value : (value - 10) * 135 / 40, -135, 135 + STOP); // the first ten take half of it
            default -> throw new IllegalStateException(this + " has no hand");
        };
    }

    /** On an airspeed dial, where the red bar at the stall speed stands and where the green arc begins, which runs to the scale's end; not a number: not on this scale. */
    public static double[] stall(double speed, int scale) {
        return new double[] {speed > 0 && speed <= scale ? AIRSPEED.angle(speed, scale) : Double.NaN, speed > 0 && SAFE * speed < scale ? AIRSPEED.angle(SAFE * speed, scale) : Double.NaN};
    }

    /** The name of its face's picture. The turn's marks stand for thirds of its scale, whatever that is. */
    public String picture(int scale, boolean large, Face face) {
        return id() + (this == AIRSPEED || this == VERTICAL_SPEED ? "_" + scale : "") + kind(large, face);
    }

    public static String kind(boolean large, Face face) {
        return (large ? "_large_" : "_small_") + face.name().toLowerCase(Locale.ROOT);
    }

    /** In common setup's queue: Control Panels keeps the parts in a map that mods made side by side would spoil for each other. */
    public static void register() {
        Arrays.stream(values()).forEach(i -> {
            i.type = ConsoleApi.registerComponent(CreateAerospace.MOD_ID + ":" + i.id(), t -> new InstrumentPart(t, i), InstrumentPart.SMALL, InstrumentPart.SMALL, InstrumentPart.HEIGHT);
            ConsoleApi.setCost(i.type, "create:speedometer", 1);
        });
        ConsoleApi.setTicksInWorld(AIRSPEED.type);
        ConsoleApi.setTicksInWorld(LIFT_GAUGE.type);
    }
}
