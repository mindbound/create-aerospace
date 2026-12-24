package io.github.mindbound.createaerospace.wire;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.wing.WingHinges;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a wire runs, for who draws it, picks it and asks whether it is in reach: its places from the bearing or spool that keeps it, and at each how far its
 * red strand lies beside its middle, the blue one as far on the other side. On a servo's wire the red strand is the one that a signal into the red side
 * pulls, on a stick's the one that leaning to the red side or pulling back does, on the pedals' the foot on the red side: it goes onto each part on the side that turns it the way the pull does. Between two flaps it only shows which way they go together.
 * Between two spools it is the one that runs away from the keeper while that turns about its FACING, and at the other end it runs onto the drum on the side that turns it the way the wire does.
 */
public record WirePath(List<Vec3> places, List<Vec3> red, boolean isCut) {

    /** How far from the middle the strands take hold: at a hub, on the pedals' bar, at a hook, and at a bearing as a part of half the wing's thickness (inside its skin). */
    private static final double HUB = 1.5 / 16, BAR = 4 / 16.0, HOOK = 1 / 32.0, SKIN = 0.6;
    /** The same at a spool: on its drum. */
    public static final double DRUM = 4.5 / 16;

    public static WirePath of(Level level, WireKeeper keeper, Wires.Wire wire) {
        List<Wires.Spot> spots = Wires.spots(keeper, wire);
        List<Vec3> at = spots.stream().map(s -> Wires.placeOrCell(level, s)).toList(), red = new ArrayList<>();
        int last = at.size() - 1;
        boolean between = !wire.end().isSource(), away = Wires.place(level, spots.get(last)) != null && level.getBlockEntity(spots.get(last).pos()) instanceof SpoolBlockEntity far
                ? Wires.alike(keeper.axes().facing(), far.axes().facing(), wire.away()) : wire.away();
        for (int k = 0; k <= last; k++) {
            Vec3 in = k == 0 ? Vec3.ZERO : at.get(k).subtract(at.get(k - 1)).normalize(), out = k == last ? in : at.get(k + 1).subtract(at.get(k)).normalize();
            red.add(k == 0 ? end(level, spots.get(k), out, between || away, null) : k == last ? end(level, spots.get(k), in, away, k == 1 ? null : red.get(k - 1)) : over(in, out, red.get(k - 1)));
        }
        return new WirePath(at, red, Wires.isCut(level, keeper, wire));
    }

    private static Vec3 vector(Direction d) {
        return Vec3.atLowerCornerOf(d.getNormal());
    }

    // The pulled strand moves along d; w is the axis the part turns about with it, and w x (d x w) = d. before: on which side it comes from a hook
    private static Vec3 end(Level level, Wires.Spot s, Vec3 d, boolean away, @Nullable Vec3 before) {
        Vec3 w, other;
        double r;
        if (Wires.place(level, s) == null) {
            return Vec3.ZERO;
        } else if (level.getBlockEntity(s.pos()) instanceof FittingsBlockEntity f) {
            other = vector(f.pointer(s.part()));
            w = other.cross(vector(f.swing(s.part())));
            r = s.part() == Wires.YAW ? BAR : HUB;
        } else if (level.getBlockEntity(s.pos()) instanceof SpoolBlockEntity spool) {
            other = vector(spool.axes().facing().getAxis() == Direction.Axis.Y ? Direction.EAST : Direction.UP); // on a leg along both shafts the two ends must agree
            w = vector(away ? spool.axes().facing() : spool.axes().facing().getOpposite());
            r = DRUM;
        } else {
            AeroPanelBlockEntity panel = (AeroPanelBlockEntity) level.getBlockEntity(s.pos());
            WingHinges.Collar collar = panel.collar();
            other = vector(collar.flow().getOpposite());
            w = vector(collar.flow()).cross(vector(away ? panel.axes().facing().getOpposite() : panel.axes().facing())); // the trailing edge goes there
            r = SKIN * collar.half();
        }
        Vec3 side = d.cross(w);
        if (side.length() < 0.1) { // a leg along the axis: as it comes, or as one from ahead
            side = before == null ? other.cross(w) : before.subtract(d.scale(before.dot(d)));
        }
        return side.normalize().scale(r);
    }

    // Round a hook the strands lie side by side across the bend, each on the side it came on.
    private static Vec3 over(Vec3 in, Vec3 out, Vec3 before) {
        Vec3 side = in.cross(out);
        if (side.length() < 0.05) {
            side = before.subtract(out.scale(before.dot(out)));
        }
        return side.normalize().scale(side.dot(before) < 0 ? -HOOK : HOOK);
    }

    /** How far a place is from the wire. */
    public double distance(Vec3 from) {
        double nearest = from.distanceTo(places.getFirst());
        for (int k = 0; k + 1 < places.size(); k++) {
            Vec3 a = places.get(k), d = places.get(k + 1).subtract(a);
            double s = d.lengthSqr() == 0 ? 0 : Math.clamp(from.subtract(a).dot(d) / d.lengthSqr(), 0, 1);
            nearest = Math.min(nearest, from.distanceTo(a.add(d.scale(s))));
        }
        return nearest;
    }

    /** Where a line of sight (unit) passes a leg nearest: how far beside it, and how far away. */
    public static double[] pass(Vec3 eye, Vec3 look, Vec3 a, Vec3 b) {
        Vec3 d = b.subtract(a), r = eye.subtract(a);
        double k = look.dot(d), c = d.lengthSqr(), f = d.dot(r), e = look.dot(r), q = c - k * k;
        double s = q <= 1e-9 * c ? 0 : Math.clamp((f - e * k) / q, 0, 1), t = s * k - e;
        if (t < 0) { // behind the eye
            t = 0;
            s = c == 0 ? 0 : Math.clamp(f / c, 0, 1);
        }
        return new double[] {eye.add(look.scale(t)).distanceTo(a.add(d.scale(s))), t};
    }
}
