package io.github.mindbound.createaerospace.cell;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.airframe.Sheet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

/** What is in a cell: flat pieces of skin, along the level's axes, 0 to 1 in the cell, and often beyond it. Never changed, only replaced: mesh workers read it. */
public final class Pieces {

    /**
     * A flat piece.
     *
     * @param sheet    outside is where eu x ev points
     * @param material the block whose side it shows, null: canvas
     * @param owner    steps from the cell to the block that laid it
     * @param solid    it is drawn as thick as people meet it, and not as a sheet
     * @param joined   then a bit for each side, from a corner to the next one, at which another such piece goes on: nobody sees that side
     */
    public record Skin(Sheet sheet, @Nullable Block material, BlockPos owner, Kind kind, boolean solid, int joined) {

        public Skin(Sheet sheet, @Nullable Block material, BlockPos owner, Kind kind, boolean solid) {
            this(sheet, material, owner, kind, solid, 0);
        }

        public boolean seen() {
            return kind != Kind.MET && kind != Kind.OPEN && kind != Kind.FELT;
        }

        /** Whether bodies meet it. */
        boolean met() {
            return kind != Kind.OPEN;
        }

        /** Whether it is of the skin itself, and not of what is inside. */
        public boolean isSkin() {
            return kind != Kind.FLOOR;
        }

        /** Whether another block stands in its place. */
        public boolean isTaken() {
            return kind == Kind.SHOWN || kind == Kind.FELT;
        }

        /** The block its middle lies in, counted from the cell. */
        public BlockPos at() {
            Vector3d middle = new Vector3d();
            Pieces.middle(sheet, middle);
            return BlockPos.containing(middle.x, middle.y, middle.z);
        }

        public Vector3d outside() {
            return new Vector3d(sheet.eu()).cross(sheet.ev());
        }
    }

    /**
     * MET only: another cell draws it. OPEN: neither drawn nor met, but its cell stays, so that a craft can close it in flight. SHOWN and FELT: seen and met as the first two, but
     * another block stands in its place, and the crosshair goes through to that. FLOOR: planks to walk on, at the height blocks stand at. The order is that of the save.
     */
    public enum Kind { MET, SEEN, OPEN, SHOWN, FELT, FLOOR }

    /** Most pieces of a cell, and corners of a piece. */
    public static final int MOST = 1023, CORNERS = 31;
    /** How far over its cell a piece may reach: as far as a frame's own model does. */
    public static final double BEYOND = 9;
    private static final double NEAR = 1e-5;
    /** What is met of a piece: columns so many pixels wide, plates so thick. */
    private static final int COLUMN = 4, PLATE = 2;

    private final List<Skin> skins;
    private volatile @Nullable VoxelShape shape, aimed;
    private volatile @Nullable Optional<Block> main;

    public Pieces(List<Skin> skins) {
        this.skins = List.copyOf(skins);
    }

    public List<Skin> skins() {
        return skins;
    }

    public boolean isEmpty() {
        return skins.isEmpty();
    }

    /** The material that most of the closed skin in it shows, of two that show alike the first, or a client whose numbers are rounded would take the other; null: canvas. What another cell draws counts only where this one draws none. */
    public @Nullable Block main() {
        Optional<Block> m = main;
        if (m == null) {
            boolean drawn = skins.stream().anyMatch(k -> k.isSkin() && k.seen());
            Map<Optional<Block>, Double> areas = new LinkedHashMap<>();
            for (Skin k : skins) {
                if (k.isSkin() && (drawn ? k.seen() : k.met())) {
                    areas.merge(Optional.ofNullable(k.material), middle(k.sheet, new Vector3d()), Double::sum);
                }
            }
            main = m = areas.entrySet().stream().reduce((a, b) -> b.getValue() > a.getValue() + 1e-4 ? b : a).map(Map.Entry::getKey).orElse(Optional.empty());
        }
        return m.orElse(null);
    }

    /** Whether it draws skin that lies in the cell below. */
    boolean isUnder() {
        return skins.stream().anyMatch(k -> k.isSkin() && k.seen() && k.outside().y < 0 && height(k.sheet) < 0);
    }

    /** That of a piece's middle. */
    public static double height(Sheet s) {
        Vector3d middle = new Vector3d();
        middle(s, middle);
        return middle.y;
    }

    /** That of the brightest material it draws. */
    int light() {
        return skins.stream().filter(k -> k.isSkin() && k.seen() && k.material != null).mapToInt(k -> k.material.defaultBlockState().getLightEmission()).max().orElse(0);
    }

    /** Whether these are the same pieces in the same order, as well as they are kept when saved. */
    public boolean isLike(List<Skin> others) {
        if (skins.size() != others.size()) {
            return false;
        }
        for (int i = 0; i < skins.size(); i++) {
            Skin a = skins.get(i), b = others.get(i);
            if (a.material != b.material || a.kind != b.kind || a.solid != b.solid || a.joined != b.joined || !a.owner.equals(b.owner) || !isLike(a.sheet, b.sheet)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isLike(Sheet a, Sheet b) {
        if (a.polygon().size() != b.polygon().size() || !a.o().equals(b.o(), NEAR) || !a.eu().equals(b.eu(), NEAR) || !a.ev().equals(b.ev(), NEAR)) {
            return false;
        }
        for (int i = 0; i < a.polygon().size(); i++) {
            double[] p = a.polygon().get(i), q = b.polygon().get(i);
            if (Math.abs(p[0] - q[0]) > NEAR || Math.abs(p[1] - q[1]) > NEAR) {
                return false;
            }
        }
        return true;
    }

    // ---- met ---------------------------------------------------------------------------------------------------------

    /**
     * What bodies meet: plates right inside of each piece, in columns, so that a slope has steps, each as thick as the step to the next. It reaches over the cell where a piece does. A plate stays in the
     * cell its piece lies in: a ray asks each cell it comes to, and would meet one that stands out of its cell from the side.
     */
    public VoxelShape shape() {
        VoxelShape s = shape;
        return s != null ? s : (shape = shape(skins.stream().filter(Skin::met).toList()));
    }

    /** What the crosshair meets. */
    public VoxelShape aimed() {
        VoxelShape s = aimed;
        return s != null ? s : (aimed = skins.stream().noneMatch(Skin::isTaken) ? shape() : shape(skins.stream().filter(k -> k.met() && !k.isTaken()).toList()));
    }

    private static VoxelShape shape(List<Skin> met) {
        Deque<VoxelShape> all = new ArrayDeque<>();
        met.forEach(k -> plates(k, all));
        while (all.size() > 1) { // two and two: one after the other each would be joined with all before it
            all.addLast(Shapes.joinUnoptimized(all.removeFirst(), all.removeFirst(), BooleanOp.OR));
        }
        return all.isEmpty() ? Shapes.empty() : all.getFirst().optimize();
    }

    private static void plates(Skin skin, Deque<VoxelShape> out) {
        Vector3d n = skin.outside();
        int a = n.maxComponent(), b = (a + 1) % 3, c = (a + 2) % 3;
        double[] low = new double[3], high = new double[3];
        bounds(skin.sheet, low, high);
        double step = COLUMN / 16.0, cell = Math.floor((low[a] + high[a]) / 2) * 16, thick = Math.max(PLATE, Math.ceil(COLUMN * (Math.abs(n.get(b)) + Math.abs(n.get(c))) / Math.abs(n.get(a)) - 1e-6) + 1);
        for (int i = Mth.floor(low[b] / step + 1e-6); i * step < high[b] - 1e-6; i++) {
            Sheet row = between(skin.sheet, b, i * step, (i + 1) * step);
            for (int j = Mth.floor(low[c] / step + 1e-6); row != null && j * step < high[c] - 1e-6; j++) {
                Sheet s = between(row, c, j * step, (j + 1) * step);
                if (s == null) {
                    continue;
                }
                Vector3d middle = new Vector3d();
                if (middle(s, middle) < 1e-5) { // a sliver
                    continue;
                }
                double[] from = new double[3], to = new double[3];
                bounds(s, from, to);
                double at = Math.round(middle.get(a) * 16);
                boolean up = n.get(a) > 0;
                from[a] = (up ? Math.max(at - thick, cell) : Math.min(at, cell + 15)) / 16;
                to[a] = (up ? Math.max(at, cell + 1) : Math.min(at + thick, cell + 16)) / 16;
                for (int k : new int[] {b, c}) {
                    from[k] = Math.floor(from[k] * 16 + 1e-3) / 16;
                    to[k] = Math.ceil(to[k] * 16 - 1e-3) / 16;
                }
                out.add(Shapes.create(from[0], from[1], from[2], to[0], to[1], to[2]));
            }
        }
    }

    private static @Nullable Sheet between(Sheet s, int axis, double from, double to) {
        Sheet over = s.part(axis, from, 1);
        return over == null ? null : over.part(axis, to, -1);
    }

    private static void bounds(Sheet s, double[] low, double[] high) {
        for (int k = 0; k < 3; k++) {
            low[k] = Double.MAX_VALUE;
            high[k] = -Double.MAX_VALUE;
        }
        for (double[] p : s.polygon()) {
            Vector3d q = s.at(p[0], p[1]);
            for (int k = 0; k < 3; k++) {
                low[k] = Math.min(low[k], q.get(k));
                high[k] = Math.max(high[k], q.get(k));
            }
        }
    }

    /** A piece's area; its middle goes into {@code middle}. */
    public static double middle(Sheet s, Vector3d middle) {
        List<double[]> p = s.polygon();
        double[] a = p.getFirst();
        double sum = 0, u = 0, v = 0;
        for (int i = 1; i + 1 < p.size(); i++) {
            double[] b = p.get(i), c = p.get(i + 1);
            double area = ((b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])) / 2;
            sum += area;
            u += area * (a[0] + b[0] + c[0]) / 3;
            v += area * (a[1] + b[1] + c[1]) / 3;
        }
        middle.set(sum == 0 ? s.at(a[0], a[1]) : s.at(u / sum, v / sum));
        return Math.abs(sum);
    }

    // ---- turned ------------------------------------------------------------------------------------------------------

    /** As they lie once the block has been turned from the one frame to the other. */
    Pieces turned(AeroPanelFrame.Axes from, AeroPanelFrame.Axes to) {
        if (from.equals(to)) {
            return this;
        }
        UnaryOperator<Vector3d> turn = turn(from, to);
        boolean mirrored = turn.apply(new Vector3d(1, 0, 0)).cross(turn.apply(new Vector3d(0, 1, 0))).dot(turn.apply(new Vector3d(0, 0, 1))) < 0;
        return new Pieces(skins.stream().map(k -> {
            Sheet s = k.sheet;
            Vector3d o = turn.apply(new Vector3d(s.o()).sub(0.5, 0.5, 0.5)).add(0.5, 0.5, 0.5), eu = turn.apply(s.eu()), w = turn.apply(new Vector3d(k.owner.getX(), k.owner.getY(), k.owner.getZ()));
            // inside out in a mirror: u the other way round, and the picture reads right there, too
            Sheet t = new Sheet(o, mirrored ? eu.negate() : eu, turn.apply(s.ev()), mirrored ? s.polygon().stream().map(p -> new double[] {-p[0], p[1]}).toList() : s.polygon());
            return new Skin(t, k.material, new BlockPos((int) Math.round(w.x), (int) Math.round(w.y), (int) Math.round(w.z)), k.kind, k.solid, k.joined);
        }).toList());
    }

    /** What takes a direction in a block that stands in the one frame to where it points once the block stands in the other. */
    private static UnaryOperator<Vector3d> turn(AeroPanelFrame.Axes from, AeroPanelFrame.Axes to) {
        Vector3d[] was = {vector(from.u()), vector(from.facing()), vector(from.v())}, is = {vector(to.u()), vector(to.facing()), vector(to.v())};
        return p -> new Vector3d(is[0]).mul(p.dot(was[0])).add(new Vector3d(is[1]).mul(p.dot(was[1]))).add(new Vector3d(is[2]).mul(p.dot(was[2])));
    }

    private static Vector3d vector(Direction d) {
        return new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    // ---- saved -------------------------------------------------------------------------------------------------------

    static final int VERSION = 1;

    /** Reals are kept as 32-bit floats, some 1e-7 of a block fine; blocks by name, owners once each. */
    CompoundTag save(AeroPanelFrame.Axes frame) {
        ListTag blocks = new ListTag();
        List<Block> materials = new ArrayList<>();
        List<BlockPos> owners = new ArrayList<>();
        List<Integer> out = new ArrayList<>();
        for (Skin k : skins) {
            if (k.material != null && !materials.contains(k.material)) {
                materials.add(k.material);
                blocks.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(k.material).toString()));
            }
            if (!owners.contains(k.owner)) {
                owners.add(k.owner);
            }
            Sheet s = k.sheet;
            out.add(s.polygon().size() | k.kind.ordinal() << 5 | (k.material == null ? 0 : 1 + materials.indexOf(k.material)) << 8 | owners.indexOf(k.owner) << 16 | (k.solid ? 1 << 31 : 0));
            for (Vector3d w : new Vector3d[] {s.o(), s.eu(), s.ev()}) {
                out.add(bits(w.x));
                out.add(bits(w.y));
                out.add(bits(w.z));
            }
            for (double[] p : s.polygon()) {
                out.add(bits(p[0]));
                out.add(bits(p[1]));
            }
            if (k.solid) {
                out.add(k.joined);
            }
        }
        CompoundTag t = new CompoundTag();
        t.putInt("Version", VERSION);
        t.putIntArray("Turn", new int[] {frame.u().ordinal(), frame.facing().ordinal(), frame.v().ordinal()});
        t.put("Blocks", blocks);
        t.putIntArray("Owners", owners.stream().flatMapToInt(p -> IntStream.of(p.getX(), p.getY(), p.getZ())).toArray());
        t.putIntArray("Skins", out.stream().mapToInt(Integer::intValue).toArray());
        return t;
    }

    private static int bits(double d) {
        return Float.floatToRawIntBits((float) d);
    }

    /** Read from a tag, for a block that stands in {@code frame} now. Null: it is a newer Aerospace's, or isn't sound. Never throws: an uploaded schematic comes this way. */
    static @Nullable Pieces load(CompoundTag t, AeroPanelFrame.Axes frame) {
        int[] owners = t.getIntArray("Owners"), in = t.getIntArray("Skins");
        ListTag names = t.getList("Blocks", Tag.TAG_STRING);
        AeroPanelFrame.Axes was = frame(t);
        if (t.getInt("Version") != VERSION || was == null || owners.length % 3 != 0) {
            return null;
        }
        List<@Nullable Block> blocks = new ArrayList<>();
        blocks.add(null);
        for (int i = 0; i < names.size(); i++) {
            ResourceLocation id = ResourceLocation.tryParse(names.getString(i));
            Block b = id == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(id);
            blocks.add(b == Blocks.AIR ? null : b); // its mod is gone: canvas
        }
        List<Skin> out = new ArrayList<>();
        for (int i = 0; i < in.length; ) {
            int head = in[i++], corners = head & 31, kind = head >> 5 & 7, material = head >> 8 & 255, owner = head >>> 16 & 0x7FFF;
            if (corners < 3 || kind >= Kind.values().length || in.length - i < 9 + 2 * corners + (head < 0 ? 1 : 0) || material >= blocks.size() || owner >= owners.length / 3 || out.size() == MOST) {
                return null;
            }
            Vector3d[] w = new Vector3d[3];
            for (int k = 0; k < 3; k++) {
                w[k] = new Vector3d(real(in[i++]), real(in[i++]), real(in[i++]));
            }
            List<double[]> polygon = new ArrayList<>();
            for (int k = 0; k < corners; k++) {
                polygon.add(new double[] {real(in[i++]), real(in[i++])});
            }
            Sheet s = new Sheet(w[0], w[1], w[2], polygon);
            if (!isSound(s)) {
                return null;
            }
            out.add(new Skin(s, blocks.get(material), new BlockPos(owners[3 * owner], owners[3 * owner + 1], owners[3 * owner + 2]), Kind.values()[kind], head < 0, head < 0 ? in[i++] : 0));
        }
        return new Pieces(out).turned(was, frame);
    }

    /** The frame its block stood in when a tag was written; null: none. */
    private static AeroPanelFrame.@Nullable Axes frame(CompoundTag t) {
        int[] turn = t.getIntArray("Turn");
        if (turn.length != 3) {
            return null;
        }
        for (int d : turn) {
            if (d < 0 || d > 5) {
                return null;
            }
        }
        Direction u = Direction.values()[turn[0]], facing = Direction.values()[turn[1]], v = Direction.values()[turn[2]];
        return u.getAxis() == facing.getAxis() || v.getAxis() == facing.getAxis() || u.getAxis() == v.getAxis() ? null : new AeroPanelFrame.Axes(facing, u, v);
    }

    private static double real(int bits) {
        return Float.intBitsToFloat(bits);
    }

    // what isn't a number fails every comparison
    private static boolean isSound(Sheet s) {
        if (!(Math.abs(s.eu().lengthSquared() - 1) < 1e-3) || !(Math.abs(s.ev().lengthSquared() - 1) < 1e-3) || !(Math.abs(s.eu().dot(s.ev())) < 1e-3) || !(s.o().lengthSquared() < 1e6)) {
            return false;
        }
        for (double[] p : s.polygon()) {
            Vector3d q = s.at(p[0], p[1]).sub(0.5, 0.5, 0.5).absolute();
            if (!(q.get(q.maxComponent()) < 0.5 + BEYOND)) {
                return false;
            }
        }
        return true;
    }
}
