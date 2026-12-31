package io.github.mindbound.createaerospace.airframe;

import net.minecraft.core.Direction;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/** Where a frame's skin lies, in the body's own axes ({@link Sheet}): what is drawn, and what the crosshair finds. */
public final class Skins {

    private Skins() {}

    /** So far outside its outline the skin lies, and the hoop inside: neither flickers through the other, nor through a block of the row that is as large. */
    public static final double OFF = 0.01;
    /** A hoop's thickness. */
    public static final double HOOP = 0.125;

    /**
     * A flat piece of skin.
     *
     * @param strip between which points of the outlines it runs ({@link Outline#points}); -1: it is a cap
     * @param sheet seen from outside its texture is upright and not mirrored
     */
    public record Piece(boolean one, Cover.Place place, int strip, Sheet sheet) {}

    /** Which way each edge of an outline goes, the same in all of them. */
    private static final List<double[]> WAYS = new ArrayList<>();

    static {
        List<double[]> p = new Outline(64, 64, 16, 16, 0).points(0);
        for (int k = 0; k < p.size(); k++) {
            double[] a = p.get(k), b = p.get((k + 1) % p.size());
            WAYS.add(new double[] {b[0] - a[0], b[1] - a[1]});
        }
    }

    /** Whether the body's axes, to the right, up and along the row, are turned inside out in the world, as a mirrored frame's are. */
    public static boolean isMirrored(Look look) {
        return !look.axes().u().getNormal().cross(look.axes().facing().getNormal()).equals(look.axes().v().getNormal());
    }

    /** The outline a side's skin goes to: the next hoop's, or the end's; the hoop's own if there is neither. */
    public static Outline farOutline(Look look, boolean one) {
        return look.side(one).distance() > 0 ? look.side(one).hoop() : look.data().end(one) instanceof AirframeData.End e ? e.outline() : look.data().hoop();
    }

    /** Where the skin begins at this frame, along the row as {@link Look#plane}: where its body ends, a little before the hoop. */
    private static double near(Look look) {
        return look.plane() + look.outward() * OFF;
    }

    /** Where it goes to on a side. */
    private static double far(Look look, boolean one) {
        int out = one ? 1 : -1;
        return look.side(one).distance() > 0 ? look.plane(one) + (look.side(one).last() ? out * OFF : 0) : look.data().end(one) instanceof AirframeData.End e ? look.plane() + out * (e.length() / 16.0 + OFF) : near(look);
    }

    /** All pieces of the frame's own skin, open ones too: half of each bay, the whole of each end. */
    public static List<Piece> of(Look look) {
        List<Piece> out = new ArrayList<>();
        for (boolean one : new boolean[] {true, false}) {
            Outline hoop = look.data().hoop(), far = farOutline(look, one);
            double z = near(look), toZ = far(look, one);
            boolean bay = look.side(one).distance() > 0;
            List<double[]> a = hoop.points(-OFF), b = far.points(-OFF);
            for (int k = 0; k < a.size() && z != toZ; k++) {
                Sheet s = strip(look, a, b, k, z, toZ);
                if (s != null) {
                    double half = s.length() / 2;
                    out.add(new Piece(one, Cover.at(k, hoop, far), k, !bay ? s : s.cutAlong(startsAt(look, k) == toZ > z ? 0 : half, startsAt(look, k) == toZ > z ? half : s.length())));
                }
            }
            if (!bay) {
                int away = one ? 1 : -1;
                // a lone frame's caps close the two sides of its hoop
                double at = toZ + away * (look.side(!one).distance() == 0 && z == toZ ? HOOP / 2 + OFF : 0), way = isMirrored(look) ? -away : away;
                out.add(new Piece(one, Cover.Place.CAP, -1, Sheet.of(new Vector3d(-way / 2, 0, at), new Vector3d(way, 0, 0), new Vector3d(0, 1, 0), b.stream().map(p -> new Vector3d(p[0], p[1], at)).toList())));
            }
        }
        return out;
    }

    // The texture's up: up, or on a level strip the world's positive way across, for two frames may see left and right differently.
    private static boolean goesUp(Look look, int k) {
        double[] way = WAYS.get(k);
        return Math.abs(way[1]) > 1e-9 ? way[1] > 0 : way[0] > 0 == (look.axes().u().getAxisDirection() == Direction.AxisDirection.POSITIVE);
    }

    // The texture starts at that end of a strip from which it isn't mirrored, seen from outside: true: where v comes from
    private static boolean startsAt(Look look, int k) {
        return goesUp(look, k) != isMirrored(look); // the outline goes round clockwise
    }

    private static @Nullable Sheet strip(Look look, List<double[]> a, List<double[]> b, int k, double za, double zb) {
        int m = (k + 1) % a.size();
        // the two halves of a side lie on one texture, that of the whole side
        int from = k == 6 || k == 13 ? k - 1 : k, until = k == 5 || k == 12 ? (k + 2) % a.size() : m, low = goesUp(look, k) ? from : until, high = low == from ? until : from;
        Sheet s = startsAt(look, k) == zb > za ? Sheet.strip(a.get(low), a.get(high), za, b.get(low), b.get(high), zb) : Sheet.strip(b.get(low), b.get(high), zb, a.get(low), a.get(high), za);
        return s == null || !isThere(a, b, k) ? null
                : s.with(List.of(at(a.get(k), za), at(a.get(m), za), at(b.get(m), zb), at(b.get(k), zb)));
    }

    /** The outline that a skin has the share {@code t} of the way from one to another. */
    public static List<double[]> between(List<double[]> a, List<double[]> b, double t) {
        List<double[]> out = new ArrayList<>();
        for (int k = 0; k < a.size(); k++) {
            double[] p = a.get(k), q = b.get(k);
            out.add(new double[] {p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t});
        }
        return out;
    }

    /** Whether the strip after point k has any width between two outlines: that at the top of a round body has none. */
    public static boolean isThere(List<double[]> a, List<double[]> b, int k) {
        int m = (k + 1) % a.size();
        return Math.max(Math.abs(a.get(k)[0] - a.get(m)[0]) + Math.abs(a.get(k)[1] - a.get(m)[1]), Math.abs(b.get(k)[0] - b.get(m)[0]) + Math.abs(b.get(k)[1] - b.get(m)[1])) >= 1e-6;
    }

    private static Vector3d at(double[] p, double z) {
        return new Vector3d(p[0], p[1], z);
    }
}
