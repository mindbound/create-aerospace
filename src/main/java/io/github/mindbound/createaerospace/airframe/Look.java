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
import java.util.Set;
import java.util.stream.Collectors;

/**
 * All a frame draws, looked up along its row: the same look, the same quads.
 *
 * @param one    the side its v axis points to
 * @param walled whether its skin is laid in cells, which draw it
 * @param solid  then it is drawn as thick pieces, with neither hoops nor bars, in place of thin sheets on them
 * @param torn   how far along v places are whose cell was shot away: one sees into the skin there
 */
public record Look(AeroPanelFrame.Axes axes, AirframeData data, Side one, Side other, int light, boolean walled, boolean solid, Set<Integer> torn) {

    /**
     * One side of a frame.
     *
     * @param distance to the next frame, in blocks; 0: there is none, the body ends here
     * @param hoop     the next frame's
     * @param last     whether the body ends at that frame
     * @param light    there
     * @param stands   where that hoop stands, in blocks from the middle of its cell away from this frame
     */
    public record Side(int distance, @Nullable Outline hoop, boolean last, int light, double stands) {
        static final Side NONE = new Side(0, null, false, 0, 0);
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
    /** So far a hoop keeps from the middle between its frame and the next, in pixels. */
    private static final int APART = 2;

    public Side side(boolean one) {
        return one ? this.one : other;
    }

    /** Which way along v the body ends at this frame; 0: it goes on both ways, or is this frame alone. */
    public int outward() {
        return one.distance > 0 == other.distance > 0 ? 0 : one.distance > 0 ? -1 : 1;
    }

    /** Where this frame's hoop stands along v, from the middle of its cell. */
    public double plane() {
        return plane(data, one.distance, other.distance);
    }

    /** Where the hoop at the other end of a bay stands. */
    public double plane(boolean one) {
        Side s = side(one);
        return (one ? 1 : -1) * (s.distance + s.stands);
    }

    /** What a pull along the row to {@code place} makes of the hoop's place: as far as there is room; null: it stands by itself there. */
    @Nullable Integer placed(int place) {
        int to = one.distance == 0 && other.distance == 0 ? 0 : Mth.clamp(place, -room(other.distance), room(one.distance));
        return to == 8 * outward() ? null : to;
    }

    /** Where a frame's hoop stands; {@code one} and {@code other}: how far off the next frames are, 0: there are none. No hoop goes past the middle between its frame and the next: so two never meet, whatever becomes of the other one. */
    static double plane(AirframeData data, int one, int other) {
        return one == 0 && other == 0 ? 0 : data.place() == null ? one == 0 ? 0.5 : other == 0 ? -0.5 : 0 : Mth.clamp(data.place(), -room(other), room(one)) / 16.0;
    }

    private static int room(int distance) {
        return distance == 0 ? AirframeData.FARTHEST : Math.min(AirframeData.FARTHEST, 8 * distance - APART);
    }

    /** How far along v the body goes on a side of the frame: to the next hoop, or to its end. */
    private double until(boolean one) {
        return side(one).distance > 0 ? plane(one) : plane() + (one ? 1 : -1) * (data.end(one) instanceof AirframeData.End e ? e.length() / 16.0 : 0);
    }

    /** Whether the frame's own block is drawn: not where it would come through the skin. One that stands out past the end of its body is, or through a panel that is open or shot away. */
    public boolean showsCube() {
        return until(true) < 0.5 - 1e-6 || until(false) > -0.5 + 1e-6 || isTorn(0) || meets(0, true) != Meets.THROUGH;
    }

    /** The same of a spacer beside the frame, {@code at} blocks along v; {@code there}: the look of the next frame behind it, and where it is from there; null: the body ends on that side. */
    static boolean showsSpacer(Look here, int at, @Nullable Look there, int from) {
        if (here.standsOut(at, there == null) || here.isTorn(at) || there != null && there.standsOut(from, false)) { // both know of the holes between them
            return true;
        }
        Meets a = here.meets(at, false), b = there == null ? Meets.NOTHING : there.meets(from, false);
        return a == Meets.BARE || b == Meets.BARE || a != Meets.THROUGH && b != Meets.THROUGH;
    }

    // whether a block beside the frame begins before the hoop with which the body does or, if it ends on that side, goes on past its end
    private boolean standsOut(int at, boolean end) {
        boolean one = at > 0;
        int out = one ? 1 : -1;
        return out * (until(!one) - at) > -0.5 + 1e-6 || end && out * (until(one) - at) < 0.5 - 1e-6;
    }

    // whether one sees into the skin beside a block of the row
    private boolean isTorn(int at) {
        return torn.stream().anyMatch(z -> Math.abs(z - at) <= 1);
    }

    private enum Meets { NOTHING, BARE, INSIDE, THROUGH }

    /** What of the frame's skin a block of the row meets, {@code at} blocks along v; {@code all}: not only of its own half of a bay. THROUGH: a corner comes through a closed panel. */
    private Meets meets(int at, boolean all) {
        double plane = plane();
        Meets found = Meets.NOTHING;
        for (boolean one : new boolean[] {true, false}) {
            double far = until(one), own = all || side(one).distance == 0 ? far : (plane + far) / 2, from = Math.max(Math.min(plane, own), at - 0.5), to = Math.min(Math.max(plane, own), at + 0.5);
            if (to - from < 1e-6) {
                continue; // nothing of the block is there
            }
            if (data.cover() == null) {
                return Meets.BARE;
            }
            found = Meets.INSIDE;
            Outline end = Skins.farOutline(this, one);
            for (double z : new double[] {from, to}) { // between them the skin is straight
                List<double[]> skin = Skins.between(data.hoop().points(0), end.points(0), (z - plane) / (far - plane));
                for (int k = 0; k < skin.size(); k++) {
                    double[] a = skin.get(k), b = skin.get((k + 1) % skin.size());
                    for (int c = 0; c < 4; c++) {
                        if (Hull.isPast(a, b, (c & 1) - 0.5, c >> 1) && !data.cover().side(one).at(Cover.at(k, data.hoop(), end)).open()) {
                            return Meets.THROUGH;
                        }
                    }
                }
            }
        }
        return found;
    }

    public static Look of(AirframeBlockEntity frame) {
        Side one = side(frame, true), other = side(frame, false);
        return new Look(AeroPanelFrame.axes(frame.getBlockState()), frame.shown(), one, other, light(frame, plane(frame.shown(), one.distance, other.distance)), frame.isWalled(), frame.isSolid(), frame.holes.stream().map(BlockPos::getZ).collect(Collectors.toUnmodifiableSet()));
    }

    private static Side side(AirframeBlockEntity frame, boolean one) {
        AirframeRow.Next n = next(frame, one);
        if (!n.isBay()) {
            return Side.NONE;
        }
        AirframeBlockEntity f = n.frame();
        boolean on = onward(frame, f, one);
        double stands = stands(n, on);
        return new Side(n.distance(), f.shown().hoop(), !next(f, on).isBay(), light(f, on ? stands : -stands), stands);
    }

    /** How far off the next hoop on a side of a frame stands, from the middle of the frame's cell; 0: there is none. */
    static double far(AirframeBlockEntity frame, boolean one) {
        AirframeRow.Next n = next(frame, one);
        return n.isBay() ? n.distance() + stands(n, onward(frame, n.frame(), one)) : 0;
    }

    // as Side.stands; on: which side of the next frame goes on from here
    private static double stands(AirframeRow.Next n, boolean on) {
        AirframeRow.Next beyond = next(n.frame(), on);
        int far = beyond.isBay() ? beyond.distance() : 0;
        return on ? plane(n.frame().shown(), far, n.distance()) : -plane(n.frame().shown(), n.distance(), far);
    }

    // the next frame may look the other way
    private static boolean onward(AirframeBlockEntity frame, AirframeBlockEntity next, boolean one) {
        return AeroPanelFrame.axes(next.getBlockState()).v() == AeroPanelFrame.axes(frame.getBlockState()).v() ? one : !one;
    }

    private static AirframeRow.Next next(AirframeBlockEntity f, boolean one) {
        return AirframeRow.next(f.getLevel(), f.getBlockPos(), f.getBlockState(), one);
    }

    // The brightest light around a frame's cell and right outside its hoop's sides, packed: what it draws lies outside its own cell, where the game asks nobody.
    private static int light(AirframeBlockEntity frame, double plane) {
        Level level = frame.getLevel();
        List<BlockPos> round = new ArrayList<>();
        for (Direction d : Direction.values()) {
            round.add(frame.getBlockPos().relative(d));
        }
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(frame.getBlockState());
        Outline o = frame.shown().hoop();
        int aside = Mth.floor(o.width() / 32.0 + 0.5 + OUT), top = Mth.floor(o.top() / 16.0 + OUT), bottom = Mth.floor(o.bottom() / 16.0 - OUT), middle = Mth.floor((o.top() + o.bottom()) / 32.0);
        for (int[] at : new int[][] {{aside, middle}, {-aside, middle}, {0, top}, {0, bottom}}) {
            round.add(frame.getBlockPos().relative(axes.u(), at[0]).relative(axes.facing(), at[1]).relative(axes.v(), (int) Math.signum(plane) * Mth.ceil(Math.abs(plane) - 0.5)));
        }
        int block = 0, sky = 0;
        for (BlockPos p : round) {
            block = Math.max(block, level.getBrightness(LightLayer.BLOCK, p));
            sky = Math.max(sky, level.getBrightness(LightLayer.SKY, p));
        }
        return block << 4 | sky << 20;
    }
}
