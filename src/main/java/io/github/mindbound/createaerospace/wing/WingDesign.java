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
 * <p>A design can also carry a section, the same along the span, and the wing's incidence (degrees, nose up positive)
 * about the section's quarter chord; with no section the panels keep their heights, and the incidence is 0.
 *
 * <p>Values are held to 1/8192 block, the panels' own step (the section to its own, the incidence to 1/1024 degree),
 * so a design reads back exactly as it was written, on every side.
 */
public record WingDesign(List<Station> stations, @Nullable Airfoil section, double incidence) {

    /** The saved form's version; later tabs add to it (a section has its own) without changing this one's. */
    public static final int VERSION = 1;
    /** The section's saved form's version. */
    public static final int SECTION_VERSION = 1;
    /** The most incidence either way, in degrees. */
    public static final double MAX_INCIDENCE = 10;
    public static final int MIN_STATIONS = 2, MAX_STATIONS = 17;
    /** No value further than this from the anchor, in blocks. */
    public static final double LIMIT = 64;
    private static final double STEP = 1.0 / 8192;

    /** One station: its distance from the centreline and its leading and trailing edges (x, downstream). */
    public record Station(double y, double le, double te) {
        public Station {
            y = quantise(y);
            le = quantise(le);
            te = quantise(te);
        }

        public double chord() {
            return te - le;
        }
    }

    public WingDesign {
        stations = List.copyOf(stations);
        String problem = problem(stations);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        if (!Double.isFinite(incidence) || Math.abs(incidence) > MAX_INCIDENCE) {
            throw new IllegalArgumentException("an incidence of " + incidence + " degrees is out of range");
        }
        incidence = section == null ? 0 : Math.round(incidence * 1024) / 1024.0;
    }

    /** A planform with no section: the panels keep their heights. */
    public WingDesign(List<Station> stations) {
        this(stations, null, 0);
    }

    /** This planform with another section (null: none) and incidence, held to +-{@value #MAX_INCIDENCE} degrees. */
    public WingDesign withSection(@Nullable Airfoil section, double incidence) {
        double i = Double.isFinite(incidence) ? Math.max(-MAX_INCIDENCE, Math.min(MAX_INCIDENCE, incidence)) : 0;
        return new WingDesign(stations, section, i);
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
            list.add(st);
        }
        tag.put("Stations", list);
        if (section != null) {
            CompoundTag sec = new CompoundTag();
            sec.putInt("Version", SECTION_VERSION);
            sec.put("Camber", doubles(section.camber()));
            sec.put("Thickness", doubles(section.thickness()));
            sec.putDouble("Nose", section.nose());
            sec.putDouble("Tail", section.tail());
            tag.put("Section", sec);
            if (incidence != 0) {
                tag.putDouble("Incidence", incidence);
            }
        }
        return tag;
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
            stations.add(new Station(st.getDouble("Y"), st.getDouble("LE"), st.getDouble("TE")));
        }
        if (problem(stations) != null) {
            return null;
        }
        if (!tag.contains("Section")) {
            return new WingDesign(stations);
        }
        if (!tag.contains("Section", Tag.TAG_COMPOUND)) {
            return null;
        }
        CompoundTag sec = tag.getCompound("Section");
        double[] camber = doubles(sec, "Camber"), thickness = doubles(sec, "Thickness");
        if (sec.getInt("Version") != SECTION_VERSION || camber == null || thickness == null
                || !sec.contains("Nose", Tag.TAG_DOUBLE) || !sec.contains("Tail", Tag.TAG_DOUBLE)) {
            return null;
        }
        Airfoil section = Airfoil.tryOf(camber, thickness, sec.getDouble("Nose"), sec.getDouble("Tail"));
        double incidence = tag.getDouble("Incidence");
        if (section == null || !Double.isFinite(incidence) || Math.abs(incidence) > MAX_INCIDENCE) {
            return null;
        }
        return new WingDesign(stations, section, incidence);
    }

    // ---- presets -----------------------------------------------------------------------------------------------------

    public enum Preset { RECTANGULAR, TAPERED, DELTA, ELLIPTIC }

    /** The narrowest chord a preset gives a tip: the panels' smallest. */
    static final double TIP = 1.0 / 16;

    /**
     * A preset on this design's root (its leading edge and chord) and half span: rectangular; tapered to half the
     * root chord with the quarter-chord line straight across; a delta, its trailing edge straight and its tip
     * {@value #TIP} block; elliptic, the chord sqrt(1 - (y / s)^2) of the root's (at least {@value #TIP}) on 8 segments
     * closer together toward the tip, the quarter-chord line straight.
     */
    public @Nullable WingDesign preset(Preset preset) {
        Station root = stations.getFirst();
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
        return problem(out) == null ? new WingDesign(out, section, incidence) : null; // a root at the limit can't take a wider chord
    }

    /** A straight segment from {@code root} to {@code tip} (a design measured from a wing as built). */
    public static WingDesign of(double halfSpan, double rootLe, double rootTe, double tipLe, double tipTe) {
        return new WingDesign(List.of(new Station(0, rootLe, Math.max(rootTe, rootLe)),
                new Station(Math.max(halfSpan, STEP), tipLe, Math.max(tipTe, tipLe))));
    }

    // ---- editing -----------------------------------------------------------------------------------------------------

    /** The design with station {@code k} replaced (the caller keeps y between its neighbours). */
    public @Nullable WingDesign with(int k, Station station) {
        List<Station> out = new ArrayList<>(stations);
        out.set(k, station);
        return problem(out) == null ? new WingDesign(out, section, incidence) : null;
    }

    /** Segment {@code k} (stations k and k + 1) split in two at its middle, the shape unchanged; null if full. */
    public @Nullable WingDesign split(int k) {
        if (stations.size() >= MAX_STATIONS || k < 0 || k >= stations.size() - 1) {
            return null;
        }
        Station a = stations.get(k), b = stations.get(k + 1);
        List<Station> out = new ArrayList<>(stations);
        out.add(k + 1, new Station(0.5 * (a.y() + b.y()), 0.5 * (a.le() + b.le()), 0.5 * (a.te() + b.te())));
        return problem(out) == null ? new WingDesign(out, section, incidence) : null;
    }

    /**
     * Segment {@code k} joined with its outboard neighbour (the station between them goes); the tip segment with its
     * inboard one, so the span stays. Null with one segment left.
     */
    public @Nullable WingDesign merge(int k) {
        if (stations.size() <= MIN_STATIONS || k < 0 || k >= stations.size() - 1) {
            return null;
        }
        List<Station> out = new ArrayList<>(stations);
        out.remove(k == stations.size() - 2 ? k : k + 1);
        return new WingDesign(out, section, incidence);
    }
}
