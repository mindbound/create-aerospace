package io.github.mindbound.createaerospace.wing;

import io.github.mindbound.createaerospace.aero.Airfoil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A wing's designed planform: half of it, mirrored about the wing's centreline, as stations from the root (y = 0) to
 * the tip, each with its leading and trailing edge; straight between stations, so each pair of stations is one
 * trapezoid segment. Coordinates in blocks (1 block = 1 m) in the wing's frame: y across the span from the centreline
 * (horizontal distance), x along the flight, downstream, from the wing's root leading edge as built (see
 * {@link WingDesignSampler}: both come from the panels, so nothing in the design ties it to the world).
 *
 * <p>A design can also carry a section and what is laid with it: the wing's incidence (degrees, nose up positive) about
 * the section's quarter chord; each segment's dihedral (kept on its outer station), each station's twist against the
 * root and, for a station that has one, its own section, blended along the span between; and whether the dihedral is
 * one line through steps built in blocks ({@code smooth}) or goes on top of them. With no section the panels keep
 * their heights, and a design holds none of these.
 *
 * <p>A fin's design has a {@code side}: 1 for one that stands on its root, y up from the root's end, -1 for one that hangs
 * from it, y down; a wing's is 0, both halves. The design keeps it, as what touches the fin changes (the ground under a
 * parked craft's ventral fin). It is read with the fin lying on its left side, so its section's upper surface is the fin's right one, the
 * incidence turns its nose to the right, and dihedral leans its tip to the right.
 *
 * <p>Values are held to 1/8192 block, the panels' own step (the section to its own, the incidence to 1/1024 degree),
 * so a design reads back exactly as it was written, on every side.
 */
public record WingDesign(List<Station> stations, @Nullable Airfoil section, double incidence, boolean smooth, int side) {

    /** The saved form's version; later tabs add to it (a section has its own) without changing this one's. */
    public static final int VERSION = 1;
    /** The section's saved form's version. */
    public static final int SECTION_VERSION = 1;
    /** The most incidence either way, in degrees. */
    public static final double MAX_INCIDENCE = 10;
    /** The most dihedral of a segment and twist of a station either way, in degrees. */
    public static final double MAX_DIHEDRAL = 45, MAX_TWIST = 10;
    public static final int MIN_STATIONS = 2, MAX_STATIONS = 33;
    /** No value further than this from the anchor, in blocks. */
    public static final double LIMIT = 64;
    private static final double STEP = 1.0 / 8192;
    /** How far apart two stations stand at a step in the planform (a column deeper than its neighbour), and at least. */
    public static final double STEP_GAP = 1.0 / 64;

    /**
     * One station: its distance from the centreline and its leading and trailing edges (x, downstream); the dihedral of
     * the segment inboard of it (degrees, tip up positive), its twist against the root (degrees, nose up positive) and
     * its own section (null: blended from its neighbours'). The root has none of the last three.
     */
    public record Station(double y, double le, double te, double dihedral, double twist, @Nullable Airfoil section) {
        public Station {
            y = quantise(y);
            le = quantise(le);
            te = quantise(te);
            dihedral = degrees(dihedral);
            twist = degrees(twist);
        }

        public Station(double y, double le, double te) {
            this(y, le, te, 0, 0, null);
        }

        public double chord() {
            return te - le;
        }
    }

    public WingDesign {
        stations = section != null ? List.copyOf(stations)
                : stations.stream().map(s -> new Station(s.y(), s.le(), s.te())).toList();
        smooth &= section != null;
        String problem = problem(stations);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        if (!Double.isFinite(incidence) || Math.abs(incidence) > MAX_INCIDENCE) {
            throw new IllegalArgumentException("an incidence of " + incidence + " degrees is out of range");
        }
        incidence = section == null ? 0 : degrees(incidence);
        side = Integer.signum(side);
    }

    /** A planform with no section: the panels keep their heights. */
    public WingDesign(List<Station> stations) {
        this(stations, null, 0);
    }

    /** A planform with one section all along it, at one incidence. */
    public WingDesign(List<Station> stations, @Nullable Airfoil section, double incidence) {
        this(stations, section, incidence, false);
    }

    /** A wing's design, not a fin's. */
    public WingDesign(List<Station> stations, @Nullable Airfoil section, double incidence, boolean smooth) {
        this(stations, section, incidence, smooth, 0);
    }

    /** This design with another root section (null: none) and incidence, held to +-{@value #MAX_INCIDENCE} degrees. */
    public WingDesign withSection(@Nullable Airfoil section, double incidence) {
        return new WingDesign(stations, section, held(incidence, MAX_INCIDENCE), smooth, side);
    }

    public WingDesign withSmooth(boolean smooth) {
        return new WingDesign(stations, section, incidence, smooth, side);
    }

    /** This design for a fin standing on its root (1) or hanging from it (-1), or for a wing (0). */
    public WingDesign withSide(int side) {
        return new WingDesign(stations, section, incidence, smooth, side);
    }

    /** The design of the craft's mirror image: a fin's right and left change places, a wing's design stays as it is. */
    public WingDesign mirrored() {
        return !upright() ? this : new WingDesign(stations.stream().map(s -> new Station(s.y(), s.le(), s.te(), -s.dihedral(), -s.twist(),
                s.section() == null ? null : s.section().inverted())).toList(), section == null ? null : section.inverted(), -incidence,
                smooth, side);
    }

    /** Whether this is a fin's design. */
    public boolean upright() {
        return side != 0;
    }

    // This design with other stations, or null if they don't make one.
    private @Nullable WingDesign copy(List<Station> out) {
        return problem(out) == null ? new WingDesign(out, section, incidence, smooth, side) : null;
    }

    private static double held(double v, double limit) {
        return Double.isFinite(v) ? Math.max(-limit, Math.min(limit, v)) : 0;
    }

    private static double degrees(double v) {
        return Double.isFinite(v) ? Math.round(v * 1024) / 1024.0 : v;
    }

    /** The mean chord: the half wing's area over its half span. */
    public double meanChord() {
        double area = 0;
        for (int k = 1; k < stations.size(); k++) {
            Station a = stations.get(k - 1), b = stations.get(k);
            area += (b.y() - a.y()) * (a.chord() + b.chord()) / 2;
        }
        return area / halfSpan();
    }

    private static double quantise(double v) {
        return Double.isFinite(v) ? Math.round(v / STEP) * STEP : v;
    }

    /** Null if the stations make a design, otherwise why not. */
    static @Nullable String problem(List<Station> stations) {
        if (stations.size() < MIN_STATIONS || stations.size() > MAX_STATIONS) {
            return "a design has " + MIN_STATIONS + " to " + MAX_STATIONS + " stations, not " + stations.size();
        }
        for (int k = 0; k < stations.size(); k++) {
            Station s = stations.get(k);
            for (double v : new double[] {s.y(), s.le(), s.te()}) {
                if (!Double.isFinite(v) || Math.abs(v) > LIMIT) {
                    return "station " + k + " has a value out of range";
                }
            }
            if (!(Math.abs(s.dihedral()) <= MAX_DIHEDRAL && Math.abs(s.twist()) <= MAX_TWIST)) {
                return "station " + k + " has a dihedral or twist out of range";
            }
            if (k == 0 && (s.dihedral() != 0 || s.twist() != 0 || s.section() != null)) {
                return "the root has no dihedral, twist or section of its own";
            }
            if (k == 0 ? s.y() != 0 : s.y() <= stations.get(k - 1).y()) {
                return "stations must run from the root (y = 0) outward";
            }
            if (s.te() < s.le()) {
                return "station " + k + " ends before it starts";
            }
        }
        return null;
    }

    public double halfSpan() {
        return stations.getLast().y();
    }

    /** {leading edge, trailing edge} at {@code y} from the centreline, held to the root and tip. */
    public double[] at(double y) {
        y = Math.max(0, Math.min(halfSpan(), Math.abs(y)));
        for (int k = 1; k < stations.size(); k++) {
            Station a = stations.get(k - 1), b = stations.get(k);
            if (y <= b.y()) {
                double t = (y - a.y()) / (b.y() - a.y());
                return new double[] {a.le() + t * (b.le() - a.le()), a.te() + t * (b.te() - a.te())};
            }
        }
        Station tip = stations.getLast();
        return new double[] {tip.le(), tip.te()};
    }

    /** The same, but at a chord step's line as they are inboard of the step ({@code way} -1) or outboard of it (1). */
    double[] at(double y, int way) {
        for (int k = 2; k < stations.size(); k++) {
            if (isGap(k) && Math.abs(y) >= stations.get(k - 1).y() - STEP && Math.abs(y) <= stations.get(k).y() + STEP) {
                int j = way < 0 ? pastGaps(k) : k;
                while (way > 0 && isGap(j + 1)) {
                    j++;
                }
                return new double[] {stations.get(j).le(), stations.get(j).te()};
            }
        }
        return at(y);
    }

    // ---- along the span (y from the centreline, either half) -------------------------------------------------------------
    // StrictMath, so the client's preview and the server's Apply agree bit for bit

    private double slope(int k) {
        return StrictMath.tan(Math.toRadians(stations.get(k).dihedral()));
    }

    // The segment holding y, as its outer station: the first one at the root, the last one past the tip.
    private int segment(double y) {
        int k = 1;
        while (k < stations.size() - 1 && y > stations.get(k).y()) {
            k++;
        }
        return k;
    }

    /** How far the dihedral has lifted the wing at {@code y}, in blocks; past the tip the tip's slope goes on. */
    public double rise(double y) {
        y = Math.abs(y);
        int last = segment(y);
        double h = (y - stations.get(last - 1).y()) * slope(last);
        for (int k = 1; k < last; k++) {
            h += (stations.get(k).y() - stations.get(k - 1).y()) * slope(k);
        }
        return h;
    }

    /** The dihedral's slope at {@code y}, outward (a station's is its inner segment's). */
    public double slopeAt(double y) {
        return slope(segment(Math.abs(y)));
    }

    /** The section's angle at {@code y}: the incidence and the twist, straight between stations, in degrees. */
    public double angleAt(double y) {
        y = Math.min(Math.abs(y), halfSpan());
        int k = segment(y);
        Station a = stations.get(k - 1), b = stations.get(k);
        return incidence + a.twist() + (b.twist() - a.twist()) * (y - a.y()) / (b.y() - a.y());
    }

    /** The section at {@code y}: blended between the nearest stations that have their own; null without a section. */
    public @Nullable Airfoil sectionAt(double y) {
        y = Math.abs(y);
        Airfoil a = section, b = null;
        double from = 0, to = 0;
        for (Station s : stations) {
            if (s.section() != null) {
                if (s.y() >= y) {
                    b = s.section();
                    to = s.y();
                    break;
                }
                a = s.section();
                from = s.y();
            }
        }
        return b == null ? a : Airfoil.blend(a, b, (y - from) / (to - from));
    }

    // ---- saving ------------------------------------------------------------------------------------------------------

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", VERSION);
        ListTag list = new ListTag();
        for (Station s : stations) {
            CompoundTag st = new CompoundTag();
            st.putDouble("Y", s.y());
            st.putDouble("LE", s.le());
            st.putDouble("TE", s.te());
            if (s.dihedral() != 0) {
                st.putDouble("Dihedral", s.dihedral());
            }
            if (s.twist() != 0) {
                st.putDouble("Twist", s.twist());
            }
            if (s.section() != null) {
                st.put("Section", write(s.section()));
            }
            list.add(st);
        }
        tag.put("Stations", list);
        if (side != 0) {
            tag.putInt("Side", side);
        }
        if (section != null) {
            tag.put("Section", write(section));
            if (incidence != 0) {
                tag.putDouble("Incidence", incidence);
            }
            if (smooth) {
                tag.putBoolean("Smooth", true);
            }
        }
        return tag;
    }

    private static CompoundTag write(Airfoil section) {
        CompoundTag sec = new CompoundTag();
        sec.putInt("Version", SECTION_VERSION);
        sec.put("Camber", doubles(section.camber()));
        sec.put("Thickness", doubles(section.thickness()));
        sec.putDouble("Nose", section.nose());
        sec.putDouble("Tail", section.tail());
        return sec;
    }

    // The section saved in a design's or a station's compound, or null if what is there doesn't make one.
    private static @Nullable Airfoil readSection(CompoundTag tag) {
        CompoundTag sec = tag.getCompound("Section");
        double[] camber = doubles(sec, "Camber"), thickness = doubles(sec, "Thickness");
        return sec.getInt("Version") != SECTION_VERSION || camber == null || thickness == null
                || !sec.contains("Nose", Tag.TAG_DOUBLE) || !sec.contains("Tail", Tag.TAG_DOUBLE)
                ? null : Airfoil.tryOf(camber, thickness, sec.getDouble("Nose"), sec.getDouble("Tail"));
    }

    private static ListTag doubles(double[] values) {
        ListTag list = new ListTag();
        for (double v : values) {
            list.add(DoubleTag.valueOf(v));
        }
        return list;
    }

    private static double @Nullable [] doubles(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_LIST)) {
            return null;
        }
        ListTag list = tag.getList(key, Tag.TAG_DOUBLE);
        if (list.size() != Airfoil.STATIONS) {
            return null;
        }
        double[] out = new double[list.size()];
        for (int k = 0; k < out.length; k++) {
            out[k] = list.getDouble(k);
        }
        return out;
    }

    /**
     * The design saved in {@code tag}, or null if there is none or it doesn't make a design (a newer one included); a
     * section that doesn't make one makes the whole design null, never a planform alone (which Apply would lay with
     * the panels' heights kept).
     */
    public static @Nullable WingDesign read(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains("Stations", Tag.TAG_LIST) || tag.getInt("Version") > VERSION) {
            return null;
        }
        ListTag list = tag.getList("Stations", Tag.TAG_COMPOUND);
        if (list.size() < MIN_STATIONS || list.size() > MAX_STATIONS) {
            return null;
        }
        List<Station> stations = new ArrayList<>();
        for (int k = 0; k < list.size(); k++) {
            CompoundTag st = list.getCompound(k);
            Airfoil own = st.contains("Section") ? readSection(st) : null;
            if (st.contains("Section") && (own == null || !tag.contains("Section"))) {
                return null;
            }
            stations.add(new Station(st.getDouble("Y"), st.getDouble("LE"), st.getDouble("TE"), st.getDouble("Dihedral"),
                    st.getDouble("Twist"), own));
        }
        if (problem(stations) != null) {
            return null;
        }
        int side = tag.getInt("Side");
        if (!tag.contains("Section")) {
            return new WingDesign(stations).withSide(side);
        }
        Airfoil section = readSection(tag);
        double incidence = tag.getDouble("Incidence");
        if (section == null || !Double.isFinite(incidence) || Math.abs(incidence) > MAX_INCIDENCE) {
            return null;
        }
        return new WingDesign(stations, section, incidence, tag.getBoolean("Smooth"), side);
    }

    // ---- presets -----------------------------------------------------------------------------------------------------

    public enum Preset { RECTANGULAR, TAPERED, DELTA, ELLIPTIC }

    /** The narrowest chord a preset gives a tip: the panels' smallest. */
    static final double TIP = 1.0 / 16;

    /**
     * A preset on this design's root (its leading edge and chord; a fin's longest chord, as its root row is often only the
     * end of a rudder) and half span: rectangular; tapered to half the
     * root chord with the quarter-chord line straight across; a delta, its trailing edge straight and its tip
     * {@value #TIP} block; elliptic, the chord sqrt(1 - (y / s)^2) of the root's (at least {@value #TIP}) on 8 segments
     * closer together toward the tip, the quarter-chord line straight. What isn't planform stays ({@link #respanned}).
     */
    public @Nullable WingDesign preset(Preset preset) {
        Station root = side == 0 ? stations.getFirst() : java.util.stream.IntStream.range(0, stations.size())
                .filter(k -> !(isGap(k) && isGap(k + 1))) // not a swept step's own line, whose chord spans both its rows
                .mapToObj(stations::get).max(java.util.Comparator.comparingDouble(Station::chord)).orElseThrow();
        double c0 = Math.max(root.chord(), TIP), s = halfSpan(), le0 = root.le(), q = le0 + 0.25 * c0;
        List<Station> out = new ArrayList<>();
        switch (preset) {
            case RECTANGULAR -> {
                out.add(new Station(0, le0, le0 + c0));
                out.add(new Station(s, le0, le0 + c0));
            }
            case TAPERED -> {
                double ct = Math.max(0.5 * c0, TIP);
                out.add(new Station(0, le0, le0 + c0));
                out.add(new Station(s, q - 0.25 * ct, q + 0.75 * ct));
            }
            case DELTA -> {
                out.add(new Station(0, le0, le0 + c0));
                out.add(new Station(s, le0 + c0 - TIP, le0 + c0));
            }
            case ELLIPTIC -> {
                int n = 8;
                for (int k = 0; k <= n; k++) {
                    double y = s * Math.sin(Math.PI / 2 * k / n);
                    double c = Math.max(c0 * Math.sqrt(Math.max(0, 1 - (y / s) * (y / s))), TIP);
                    out.add(new Station(y, q - 0.25 * c, q + 0.75 * c));
                }
            }
        }
        return respanned(out); // null for a root at the limit, which can't take a wider chord
    }

    /**
     * This design on another planform's stations: each keeps the height, the twist and the section angle this one has at
     * its y; a station's own section stays where the new ones have a station at its y, and the tip takes over the outermost
     * one where they haven't.
     */
    public @Nullable WingDesign respanned(List<Station> planform) {
        List<Station> out = new ArrayList<>();
        Station last = stations.stream().filter(s -> s.section() != null).reduce((a, b) -> b).orElse(null);
        Airfoil tip = last == null || last != stations.getLast() && planform.stream().anyMatch(s -> s.y() == last.y()) ? null : last.section();
        for (Station s : planform) {
            Airfoil own = s.y() == planform.getLast().y() ? tip : null;
            for (Station was : stations) {
                own = was.section() != null && was.y() == s.y() ? was.section() : own;
            }
            double in = out.isEmpty() ? 0 : out.getLast().y();
            out.add(out.isEmpty() ? s : new Station(s.y(), s.le(), s.te(),
                    Math.toDegrees(StrictMath.atan((rise(s.y()) - rise(in)) / (s.y() - in))), angleAt(s.y()) - incidence, own));
        }
        return copy(out);
    }

    /** A straight segment from {@code root} to {@code tip} (a design measured from a wing as built). */
    public static WingDesign of(double halfSpan, double rootLe, double rootTe, double tipLe, double tipTe) {
        return new WingDesign(List.of(new Station(0, rootLe, Math.max(rootTe, rootLe)),
                new Station(Math.max(halfSpan, STEP), tipLe, Math.max(tipTe, tipLe))));
    }

    // ---- editing -----------------------------------------------------------------------------------------------------

    /** The design with station {@code k} moved (the caller keeps y between its neighbours). */
    public @Nullable WingDesign withEdges(int k, double y, double le, double te) {
        Station s = stations.get(k);
        return with(k, new Station(y, le, te, s.dihedral(), s.twist(), s.section()));
    }

    private @Nullable WingDesign with(int k, Station station) {
        List<Station> out = new ArrayList<>(stations);
        out.set(k, station);
        return copy(out);
    }

    /** Station {@code k}'s own section, null to blend it again; the root's is the design's. */
    public @Nullable WingDesign withStationSection(int k, @Nullable Airfoil own) {
        Station s = stations.get(k);
        return k == 0 ? withSection(own, incidence) : with(k, new Station(s.y(), s.le(), s.te(), s.dihedral(), s.twist(), own));
    }

    /**
     * The dihedral of the segment inboard of station {@code k}, held to the limit; with it, unless {@code alone}, the
     * segments further in that make one straight line with it. The ones further out keep their angles. The gap at a chord
     * step always bends with the segment inboard of it.
     */
    public @Nullable WingDesign withDihedral(int k, double degrees, boolean alone) {
        List<Station> out = new ArrayList<>(stations);
        int last = k;
        while (isGap(last + 1)) {
            last++;
        }
        for (int j = runStart(k, alone); j <= last; j++) {
            Station s = stations.get(j);
            out.set(j, new Station(s.y(), s.le(), s.te(), held(degrees, MAX_DIHEDRAL), s.twist(), s.section()));
        }
        return copy(out);
    }

    /** The dihedral {@link #withDihedral} changes at station {@code k}: past the gap at a chord step, which may have another. */
    public double dihedralAt(int k) {
        return stations.get(pastGaps(k)).dihedral();
    }

    /** The dihedral {@link #withDihedral} takes to put station {@code k} at a height ({@link #rise}), in degrees. */
    public double dihedralTo(int k, double height, boolean alone) {
        double in = stations.get(runStart(k, alone) - 1).y();
        return Math.toDegrees(StrictMath.atan((height - rise(in)) / (stations.get(k).y() - in)));
    }

    /** Every segment's dihedral changed by some degrees, each held to the limit. */
    public @Nullable WingDesign withDihedralChanged(double by) {
        List<Station> out = new ArrayList<>(stations);
        for (int j = 1; j < out.size(); j++) {
            Station s = stations.get(j);
            out.set(j, new Station(s.y(), s.le(), s.te(), held(s.dihedral() + by, MAX_DIHEDRAL), s.twist(), s.section()));
        }
        return copy(out);
    }

    // The first of the segments up to station k that make one straight line with its own.
    private int runStart(int k, boolean alone) {
        int j = pastGaps(k), in = pastGaps(j - 1);
        while (!alone && in >= 1 && stations.get(in).dihedral() == stations.get(j).dihedral()) {
            j = in;
            in = pastGaps(j - 1);
        }
        return j;
    }

    // Whether segment k is only the gap between the two stations of a chord step.
    private boolean isGap(int k) {
        return k > 1 && k < stations.size() && stations.get(k).y() - stations.get(k - 1).y() <= STEP_GAP;
    }

    private int pastGaps(int k) {
        while (isGap(k)) {
            k--;
        }
        return k;
    }

    /**
     * The section's angle at station {@code k}, held to the limits: the incidence at the root (every twist stays), else
     * the station's twist and, unless {@code alone}, that of the stations further in on one straight line to it. The two
     * stations of a chord step turn as one.
     */
    public @Nullable WingDesign withAngle(int k, double degrees, boolean alone) {
        if (k == 0) {
            return withSection(section, degrees);
        }
        int in = pastGaps(k), from = in - 1, last = k;
        while (!alone && from >= 1 && inLine(from - 1, in)) {
            from--;
        }
        while (isGap(last + 1)) {
            last++;
        }
        double twist = held(degrees - incidence, MAX_TWIST);
        List<Station> out = new ArrayList<>(stations);
        for (int j = from + 1; j <= last; j++) {
            Station s = stations.get(j);
            double own = j > k ? twist : straight(from, k, j, stations.get(from).twist(), twist);
            out.set(j, new Station(s.y(), s.le(), s.te(), s.dihedral(), own, s.section()));
        }
        return copy(out);
    }

    // Whether every station between a and b has the twist of the straight line between them (saved values are rounded).
    private boolean inLine(int a, int b) {
        for (int j = a + 1; j < b; j++) {
            if (Math.abs(stations.get(j).twist() - straight(a, b, j, stations.get(a).twist(), stations.get(b).twist())) > 1.0 / 512) {
                return false;
            }
        }
        return true;
    }

    // The value at station j on the straight line from va at station a to vb at station b.
    private double straight(int a, int b, int j, double va, double vb) {
        double ya = stations.get(a).y();
        return j == b ? vb : va + (vb - va) * (stations.get(j).y() - ya) / (stations.get(b).y() - ya);
    }

    /**
     * The station of this design where station {@code k} of {@code was} stood: the same one while there are as many, else
     * the root's and the tip's stay theirs and the others' is the nearest.
     */
    public int stationNear(WingDesign was, int k) {
        if (stations.size() == was.stations().size()) {
            return k;
        }
        if (k <= 0 || k >= was.stations().size() - 1) {
            return k <= 0 ? 0 : stations.size() - 1;
        }
        double y = was.stations().get(k).y();
        int best = 0;
        for (int j = 1; j < stations.size(); j++) {
            best = Math.abs(stations.get(j).y() - y) < Math.abs(stations.get(best).y() - y) ? j : best;
        }
        return best;
    }

    /** Segment {@code k} (stations k and k + 1) split in two at its middle, the shape unchanged; null if full. */
    public @Nullable WingDesign split(int k) {
        if (stations.size() >= MAX_STATIONS || k < 0 || k >= stations.size() - 1) {
            return null;
        }
        Station a = stations.get(k), b = stations.get(k + 1);
        List<Station> out = new ArrayList<>(stations);
        out.add(k + 1, new Station(0.5 * (a.y() + b.y()), 0.5 * (a.le() + b.le()), 0.5 * (a.te() + b.te()), b.dihedral(),
                0.5 * (a.twist() + b.twist()), null));
        return copy(out);
    }

    /**
     * Segment {@code k} joined with its outboard neighbour (the station between them goes); the tip segment with its
     * inboard one, so the span stays, and so does the height further out. Null with one segment left.
     */
    public @Nullable WingDesign merge(int k) {
        if (stations.size() <= MIN_STATIONS || k < 0 || k >= stations.size() - 1) {
            return null;
        }
        int gone = k == stations.size() - 2 ? k : k + 1;
        List<Station> out = new ArrayList<>(stations);
        out.remove(gone);
        Station s = out.get(gone);
        double in = stations.get(gone - 1).y();
        out.set(gone, new Station(s.y(), s.le(), s.te(), Math.toDegrees(StrictMath.atan((rise(s.y()) - rise(in)) / (s.y() - in))),
                s.twist(), s.section()));
        return copy(out);
    }
}
