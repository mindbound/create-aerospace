package io.github.mindbound.createaerospace.aeropanel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;

/**
 * An aero panel's part in a flap, as set in the wing design diagram: the way to the flap's first panel, and on that one the flap itself. All along the panel's own
 * grid axes, which the block state turns and mirrors, so a flap goes with its panels wherever they go. Whether such a
 * group of panels makes a flap that can turn is {@code WingHinges}' to say. Immutable.
 *
 * @param du    blocks from here to the flap's first panel along u
 * @param dv    the same along v; both 0: this is the first one
 * @param front the side of the panel the air comes from: 0 and 1 the low and high end of u, 2 and 3 those of v
 * @param bar   whether the hinge line runs along that side, and is drawn there
 * @param flap  on the first panel what the whole flap has, on the others null
 */
public record AeroPanelHinge(int du, int dv, int front, boolean bar, @Nullable Flap flap) {

    /** Blocks along each side of a flap, at most. */
    public static final int REACH = 64;
    /** Tenths of a degree, either way. */
    public static final int MOST = 450;

    /**
     * @param allMoving it stands alone and turns as a whole, about a quarter of its chord
     * @param neutral   where it stands with no signal, tenths of a degree, positive: the trailing edge away from the panel's FACING
     * @param away      how far that way it goes at most
     * @param toward    how far the other way (positive too)
     */
    public record Flap(int uLow, int uHigh, int vLow, int vHigh, boolean allMoving, int neutral, int away, int toward) {
        boolean isValid() {
            return uLow <= 0 && uHigh >= 0 && vLow <= 0 && vHigh >= 0 && uLow > -REACH && uHigh < REACH && vLow > -REACH && vHigh < REACH
                    && away <= MOST && toward <= MOST && neutral <= away && neutral >= -toward && away >= -MOST && toward >= -MOST;
        }
    }

    public boolean isFirst() {
        return flap != null;
    }

    /** The flap's first panel, for this one's place and axes. */
    public BlockPos first(BlockPos pos, AeroPanelFrame.Axes axes) {
        return pos.relative(axes.u(), du).relative(axes.v(), dv);
    }

    /** The way to the side the air comes from. */
    public Direction ahead(AeroPanelFrame.Axes axes) {
        Direction along = front < 2 ? axes.u() : axes.v();
        return front % 2 == 0 ? along.getOpposite() : along;
    }

    /** The {@link #front} of a panel with these axes for air that comes from there; -1 if it doesn't come along the panel. */
    public static int frontOf(AeroPanelFrame.Axes axes, Direction ahead) {
        return ahead == axes.u().getOpposite() ? 0 : ahead == axes.u() ? 1 : ahead == axes.v().getOpposite() ? 2 : ahead == axes.v() ? 3 : -1;
    }

    // the saved form: four numbers, on the first panel the flap's eight behind them
    int[] encode() {
        return flap == null ? new int[] {du, dv, front, bar ? 1 : 0}
                : new int[] {du, dv, front, bar ? 1 : 0, flap.uLow, flap.uHigh, flap.vLow, flap.vHigh, flap.allMoving ? 1 : 0, flap.neutral, flap.away, flap.toward};
    }

    /** Null if these numbers aren't a hinge's. */
    static @Nullable AeroPanelHinge decode(int[] n) {
        if (n.length != 4 && n.length != 12 || Math.abs((long) n[0]) >= REACH || Math.abs((long) n[1]) >= REACH || n[2] < 0 || n[2] > 3) {
            return null;
        }
        Flap flap = n.length == 4 ? null : new Flap(n[4], n[5], n[6], n[7], n[8] != 0, n[9], n[10], n[11]);
        return (flap == null) == (n[0] == 0 && n[1] == 0) || flap != null && !flap.isValid() ? null : new AeroPanelHinge(n[0], n[1], n[2], n[3] != 0, flap);
    }
}
