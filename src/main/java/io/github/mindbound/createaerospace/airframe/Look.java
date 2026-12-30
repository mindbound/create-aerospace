package io.github.mindbound.createaerospace.airframe;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * All a frame draws, looked up along its row: the same look, the same quads.
 *
 * @param one    the side its v axis points to
 * @param walled whether its skin is laid in cells, which draw it
 * @param solid  then it is drawn as thick pieces, with neither hoops nor bars, in place of thin sheets on them
 */
public record Look(AeroPanelFrame.Axes axes, AirframeData data, Side one, Side other, int light, boolean walled, boolean solid) {

    /**
     * One side of a frame.
     *
     * @param distance to the next frame, in blocks; 0: there is none, the body ends here
     * @param hoop     the next frame's
     * @param last     whether the body ends at that frame: then its hoop stands at the outer face of its cell
     * @param light    there
     */
    public record Side(int distance, @Nullable Outline hoop, boolean last, int light) {
        static final Side NONE = new Side(0, null, false, 0);
    }

    /** A look on its way to the model, which leaves the quads made from it here: they go when it goes. */
    public static final class Drawn {
        public final Look look;
        /** The model's own: its quads, and which model made them. */
        public volatile @Nullable Object quads;

        Drawn(Look look) {
            this.look = look;
        }
    }

    private static final double OUT = 0.15; // a hoop's bar is thinner

    public Side side(boolean one) {
        return one ? this.one : other;
    }

    /** Where this frame's hoop stands along v, from the middle of its cell: in a body's first and last frame at the outer face, else there. */
    public double plane() {
        return one.distance > 0 == other.distance > 0 ? 0 : one.distance > 0 ? -0.5 : 0.5;
    }

    /** Where the hoop at the other end of a bay stands. */
    public double plane(boolean one) {
        Side s = side(one);
        return (one ? 1 : -1) * (s.distance + (s.last ? 0.5 : 0));
    }

    public static Look of(AirframeBlockEntity frame) {
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(frame.getBlockState());
        return new Look(axes, frame.shown(), side(frame, true), side(frame, false), light(frame), frame.isWalled(), frame.isSolid());
    }

    private static Side side(AirframeBlockEntity frame, boolean one) {
        Level level = frame.getLevel();
        AirframeRow.Next n = AirframeRow.next(level, frame.getBlockPos(), frame.getBlockState(), one);
        if (!n.isBay()) {
            return Side.NONE;
        }
        AirframeBlockEntity f = n.frame();
        boolean on = AeroPanelFrame.axes(f.getBlockState()).v() == AeroPanelFrame.axes(frame.getBlockState()).v() ? one : !one; // it may look the other way
        return new Side(n.distance(), f.shown().hoop(), !AirframeRow.next(level, f.getBlockPos(), f.getBlockState(), on).isBay(), light(f));
    }

    // The brightest light around a frame's cell and right outside its hoop's sides, packed: what it draws lies outside its own cell, where the game asks nobody.
    private static int light(AirframeBlockEntity frame) {
        Level level = frame.getLevel();
        List<BlockPos> round = new ArrayList<>();
        for (Direction d : Direction.values()) {
            round.add(frame.getBlockPos().relative(d));
        }
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(frame.getBlockState());
        Outline o = frame.shown().hoop();
        int aside = Mth.floor(o.width() / 32.0 + 0.5 + OUT), top = Mth.floor(o.top() / 16.0 + OUT), bottom = Mth.floor(o.bottom() / 16.0 - OUT), middle = Mth.floor((o.top() + o.bottom()) / 32.0);
        for (int[] at : new int[][] {{aside, middle}, {-aside, middle}, {0, top}, {0, bottom}}) {
            round.add(frame.getBlockPos().relative(axes.u(), at[0]).relative(axes.facing(), at[1]));
        }
        int block = 0, sky = 0;
        for (BlockPos p : round) {
            block = Math.max(block, level.getBrightness(LightLayer.BLOCK, p));
            sky = Math.max(sky, level.getBrightness(LightLayer.SKY, p));
        }
        return block << 4 | sky << 20;
    }
}
