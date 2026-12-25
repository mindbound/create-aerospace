package io.github.mindbound.createaerospace.airframe.client;

import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.airframe.Skins;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.pipeline.QuadBakingVertexConsumer;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A frame as it stands in a body: the plain cube of its model file, and round it, as block quads that belong to none of its sides, its hoop, its half of the bars to the
 * next hoops, and with a cover its skin.
 */
public final class AirframeModel extends BakedModelWrapper<BakedModel> {

    /** A hoop's thickness, that of a bar, and of one along the edge of a window or an opening; a sill's is another, or it flickers where it meets the one above it. */
    private static final double HOOP = Skins.HOOP, BAR = 0.125, RIM = 0.1, SILL = 0.09;
    /** A material may tint in this many colors. */
    private static final int TINTS = 8;
    /** The side of its block that a skin shows, of whatever panel: north is where a furnace has its front. */
    private static final Direction SHOWN = Direction.EAST;
    private static final float INSIDE = 0.8f;

    private final TextureAtlasSprite wood, canvas;

    public AirframeModel(BakedModel original, TextureAtlasSprite wood, TextureAtlasSprite canvas) {
        super(original);
        this.wood = wood;
        this.canvas = canvas;
    }

    /** Quads without ambient occlusion in a model that has it are shaded twice on Sable's crafts; and smooth lighting goes wrong outside the cell. */
    @Override
    public @NotNull TriState useAmbientOcclusion(@NotNull BlockState state, @NotNull ModelData data, @NotNull RenderType type) {
        return TriState.FALSE;
    }

    @Override
    public @NotNull ChunkRenderTypeSet getRenderTypes(@NotNull BlockState state, @NotNull RandomSource rand, @NotNull ModelData data) {
        return data.get(AirframeBlockEntity.LOOK) instanceof Look.Drawn drawn ? made(drawn).types : ChunkRenderTypeSet.of(RenderType.solid());
    }

    private record Made(AirframeModel by, Map<RenderType, List<BakedQuad>> quads, ChunkRenderTypeSet types) {}

    @Override
    public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, @NotNull RandomSource rand, @NotNull ModelData data, @Nullable RenderType type) {
        Look.Drawn drawn = data.get(AirframeBlockEntity.LOOK);
        if (drawn == null || type == null) { // no look: in hand; no type: the cracks while it is broken
            return super.getQuads(state, side, rand, data, type);
        }
        return side == null ? made(drawn).quads.getOrDefault(type, List.of()) : type == RenderType.solid() ? super.getQuads(state, side, rand, data, type) : List.of();
    }

    private Made made(Look.Drawn drawn) {
        if (drawn.quads instanceof Made made && made.by == this) { // by another model: the textures were loaded anew
            return made;
        }
        Map<RenderType, List<BakedQuad>> quads = new Painter(drawn.look).draw();
        quads.computeIfAbsent(RenderType.solid(), t -> List.of()); // the cube's
        Made made = new Made(this, quads, ChunkRenderTypeSet.of(quads.keySet()));
        drawn.quads = made;
        return made;
    }

    /** One layer of a material: a sprite laid over the whole panel. {@code tint}: which color of the material's own, -1: none. */
    private record Layer(TextureAtlasSprite sprite, RenderType type, int tint, boolean shade) {}

    private static boolean isGlass(@Nullable Block material) {
        return material != null && material.defaultBlockState().is(Tags.Blocks.GLASS_BLOCKS);
    }

    // shortcut: every quad is taken for a whole sprite the right way up, as those of full blocks are but for a few; crop and turn by the quad's own uv if one looks wrong
    private List<Layer> layers(@Nullable Block block) {
        if (block == null) {
            return List.of(new Layer(canvas, RenderType.solid(), -1, true));
        }
        BlockState material = block.defaultBlockState();
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(material);
        RandomSource rand = RandomSource.create(42);
        List<Layer> out = new ArrayList<>();
        ChunkRenderTypeSet types = model.getRenderTypes(material, rand, ModelData.EMPTY);
        boolean glass = isGlass(block);
        for (RenderType type : types) {
            for (BakedQuad q : model.getQuads(material, SHOWN, rand, ModelData.EMPTY, type)) {
                out.add(new Layer(q.getSprite(), type, Math.min(q.getTintIndex(), TINTS - 1), !glass && q.isShade()));
            }
        }
        return out.isEmpty() ? List.of(new Layer(model.getParticleIcon(ModelData.EMPTY), types.isEmpty() ? RenderType.solid() : types.iterator().next(), -1, !glass)) : out;
    }

    /** The color of a panel's material, whose own index is in the lowest digits of {@code index}. */
    static int color(BlockColors colors, @Nullable BlockAndTintGetter level, @Nullable BlockPos pos, int index) {
        if (index < TINTS || level == null || pos == null || !(level.getBlockEntity(pos) instanceof AirframeBlockEntity f) || !(f.shown().cover() instanceof Cover cover)) {
            return -1;
        }
        int panel = index / TINTS - 1, places = Cover.Place.values().length;
        Block material = cover.side(panel < places).at(Cover.Place.values()[panel % places]).material();
        return material == null ? -1 : colors.getColor(material.defaultBlockState(), level, pos, index % TINTS);
    }

    private enum Kind { NONE, SKIN, GLASS, OPEN }

    private static final int STRIPS = 14;

    private final class Painter {
        private final Look look;
        private final AirframeData data;
        private final @Nullable Cover cover;
        private final double plane;
        private final Vector3d u, up, v;
        private final Kind[] one = new Kind[STRIPS], other = new Kind[STRIPS]; // of each strip of a side; null: it has no width
        private final List<Layer> frame = List.of(new Layer(wood, RenderType.solid(), -1, true));
        private final Map<Block, List<Layer>> materials = new HashMap<>();
        private final Map<RenderType, List<BakedQuad>> out = new HashMap<>();

        Painter(Look look) {
            this.look = look;
            data = look.data();
            cover = data.cover();
            plane = look.plane();
            u = vector(look.axes().u());
            up = vector(look.axes().facing());
            v = vector(look.axes().v());
            for (boolean one : new boolean[] {true, false}) {
                Outline far = Skins.farOutline(look, one);
                List<double[]> a = data.hoop().points(0), b = far.points(0);
                for (int k = 0; k < STRIPS; k++) {
                    kinds(one)[k] = isCap(one) ? kind(one, Cover.Place.CAP) : Skins.isThere(a, b, k) ? kind(one, Cover.at(k, data.hoop(), far)) : null;
                }
            }
        }

        private static Vector3d vector(Direction d) {
            return new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ());
        }

        Map<RenderType, List<BakedQuad>> draw() {
            Outline hoop = data.hoop();
            boolean alone = look.one().distance() == 0 && look.other().distance() == 0, middle = look.one().distance() > 0 && look.other().distance() > 0;
            for (boolean one : new boolean[] {true, false}) {
                Look.Side s = look.side(one);
                if (alone) { // a half on each side, as in a bay
                    int out = one ? 1 : -1;
                    AirframeData.End e = data.end(one);
                    double long1 = e == null ? HOOP / 2 : e.length() / 16.0;
                    ring(hoop, e == null ? hoop : e.outline(), 0, out * long1, Math.min(HOOP / 2, long1), false, one, false);
                }
                if (s.distance() > 0) {
                    double far = look.plane(one);
                    ring(hoop, s.hoop(), plane, far, middle ? HOOP / 2 : HOOP, !middle, one, false); // half of it along each bay, so that it lies under the skin however steep that is
                    bars(hoop, s.hoop(), far, 0.5, one);
                } else if (data.end(one) instanceof AirframeData.End e) {
                    double far = plane + (one ? 1 : -1) * e.length() / 16.0;
                    ring(e.outline(), hoop, far, plane, Math.min(HOOP, e.length() / 16.0), true, one, true);
                    bars(hoop, e.outline(), far, 1, one);
                }
            }
            if (cover != null) {
                skin(cover);
            }
            out.replaceAll((type, quads) -> List.copyOf(quads));
            return out;
        }

        private Kind kind(boolean one, Cover.Place place) {
            Cover.Panel p = cover == null ? null : cover.side(one).at(place);
            return p == null ? Kind.NONE : p.open() ? Kind.OPEN : isGlass(p.material()) ? Kind.GLASS : Kind.SKIN;
        }

        private boolean isCap(boolean one) {
            return look.side(one).distance() == 0 && data.end(one) == null;
        }

        /** What the strip after point k is made of on a side, or the cap that is right there. For one without any width, as at the top of a round body, the next that has some, {@code way} on. */
        private Kind kind(boolean one, int k, int way) {
            int n = Math.floorMod(k, STRIPS);
            while (kinds(one)[n] == null) {
                n = Math.floorMod(n + way, STRIPS);
            }
            return kinds(one)[n];
        }

        private Kind[] kinds(boolean one) {
            return one ? this.one : other;
        }

        /** Whether what the skin is made of changes at point k: a window or an opening ends there. */
        private boolean isRim(boolean one, int k) {
            return kind(one, k - 1, -1) != kind(one, k, 1);
        }

        /**
         * The hoop of outline {@code at} at z, {@code thick} blocks of the way to another outline; {@code whole}: with a face on both sides, not only on the far one. None of it
         * stands between two openings: the one on side {@code one}, and beyond it the cap of an {@code end}, or the other side's.
         */
        private void ring(Outline at, Outline to, double z, double toZ, double thick, boolean whole, boolean one, boolean end) {
            double t = thick / Math.abs(toZ - z), z1 = z + (toZ - z) * t;
            List<double[]> outer = at.points(Skins.OFF), inner = at.points(Skins.OFF + HOOP), outer1 = between(outer, to.points(Skins.OFF), t), inner1 = between(inner, to.points(Skins.OFF + HOOP), t);
            for (int k = 0; k < outer.size(); k++) {
                if (kinds(one)[k] == null || isGone(one, k, 1, end)) {
                    continue;
                }
                int m = (k + 1) % outer.size();
                double[] a = outer.get(k), b = outer.get(m), c = inner.get(k), d = inner.get(m), a1 = outer1.get(k), b1 = outer1.get(m), c1 = inner1.get(k), d1 = inner1.get(m);
                Vector3d middle = new Vector3d((a[0] + b[0] + c[0] + d[0]) / 4, (a[1] + b[1] + c[1] + d[1]) / 4, (z + z1) / 2);
                if (kind(one, k, 1) != Kind.SKIN || isCap(one)) { // under the skin nobody sees it, and from far away it would flicker through
                    wood(Sheet.strip(a, b, z, a1, b1, z1), middle);
                }
                wood(Sheet.strip(c, d, z, c1, d1, z1), middle);
                wood(Sheet.ring(a1, b1, c1, d1, z1), middle);
                if (whole) {
                    wood(Sheet.ring(a, b, c, d, z), middle);
                }
                if (isGone(one, k - 1, -1, end)) {
                    wood(Sheet.strip(a, c, z, a1, c1, z1), middle);
                }
                if (isGone(one, k + 1, 1, end)) {
                    wood(Sheet.strip(b, d, z, b1, d1, z1), middle);
                }
            }
        }

        private boolean isGone(boolean one, int k, int way, boolean end) {
            return kind(one, k, way) == Kind.OPEN && (end ? kind(one, Cover.Place.CAP) : kind(!one, k, way)) == Kind.OPEN;
        }

        private static List<double[]> between(List<double[]> a, List<double[]> b, double t) {
            List<double[]> out = new ArrayList<>();
            for (int k = 0; k < a.size(); k++) {
                out.add(new double[] {a.get(k)[0] + (b.get(k)[0] - a.get(k)[0]) * t, a.get(k)[1] + (b.get(k)[1] - a.get(k)[1]) * t});
            }
            return out;
        }

        /**
         * The long bars from this hoop to another, the first {@code share} of them: at the corners, under the skin, and in it wherever a window or an opening ends. Both halves
         * of one count their grain from the same end.
         */
        private void bars(Outline from, Outline to, double far, double share, boolean one) {
            boolean back = look.axes().v().getAxisDirection() == Direction.AxisDirection.POSITIVE != far > plane;
            for (int k = 0; k < STRIPS; k++) {
                int n = k;
                Kind after = kind(one, k, 1);
                boolean rim = isRim(one, k);
                if (rim ? kinds(one)[Math.floorMod(k - 1, STRIPS)] == null : after == Kind.OPEN || Arrays.stream(Outline.BARS).noneMatch(b -> b == n)) {
                    continue; // of points in one place the first has the rim
                }
                double[] a = from.points(0).get(k), b = to.points(0).get(k);
                double steep = Math.hypot(1, Math.hypot(b[0] - a[0], b[1] - a[1]) / Math.abs(far - plane)), thick = !rim ? BAR : k == 6 || k == 13 ? SILL : RIM;
                if (!rim) { // its edge just under the skin's
                    double under = Skins.OFF + BAR * Math.sqrt(0.5) * steep;
                    if (after == Kind.SKIN && under > Math.min(0.4, Math.min(Math.min(from.width(), from.height()), Math.min(to.width(), to.height())) / 32.0)) {
                        continue; // no room for it: under a skin as flat as a lid, or in a tip smaller than itself
                    }
                    under = Math.min(0.4, under);
                    a = from.points(under).get(k);
                    b = to.points(under).get(k);
                }
                Vector3d p = new Vector3d(a[0], a[1], plane), q = new Vector3d(b[0], b[1], far);
                // its ends lie in the hoops; a rim, half of it outside them, goes on with that of the next bay
                double way = Math.signum(far - plane) * 0.02, start = rim && isRim(!one, k) ? plane : plane + way, stop = share < 1 ? plane + (far - plane) * share : far - way;
                Vector3d middle = new Vector3d(p).lerp(q, ((start + stop) / 2 - plane) / (far - plane));
                for (Sheet s : back ? Sheet.bar(q, p, thick, start, stop) : Sheet.bar(p, q, thick, start, stop)) {
                    wood(s, middle);
                }
            }
        }

        private void skin(Cover cover) {
            for (Skins.Piece p : Skins.of(look)) {
                Cover.Panel panel = cover.side(p.one()).at(p.place());
                if (panel.open()) {
                    continue;
                }
                boolean glass = isGlass(panel.material());
                Vector3d n = new Vector3d(p.sheet().eu()).cross(p.sheet().ev()).mul(Skins.isMirrored(look) ? -1 : 1);
                int tint = (1 + (p.one() ? 0 : Cover.Place.values().length) + p.place().ordinal()) * TINTS; // 0: the game asks for it when the frame splinters
                List<Layer> layers = panel.material() == null ? layers(null) : materials.computeIfAbsent(panel.material(), AirframeModel.this::layers);
                for (boolean inside : new boolean[] {false, true}) {
                    put(p.sheet(), inside ? new Vector3d(n).negate() : n, layers, tint, inside && !glass ? INSIDE : 1, glass ? 1 / 16.0 : 0); // glass without the edge of its block
                }
            }
        }

        /** Seen from outside; {@code inside}: a place behind it. */
        private void wood(@Nullable Sheet s, Vector3d inside) {
            if (s != null) {
                double[] first = s.polygon().getFirst();
                Vector3d n = new Vector3d(s.eu()).cross(s.ev());
                put(s, new Vector3d(s.at(first[0], first[1])).sub(inside).dot(n) < 0 ? n.negate() : n, frame, 0, 1, 0);
            }
        }

        private void put(Sheet s, Vector3d normal, List<Layer> layers, int tint, float bright, double edge) {
            Vector3d n = turn(normal).normalize();
            for (Sheet.Tile tile : s.tiles(edge)) {
                List<double[]> p = tile.polygon();
                Vector3d[] at = p.stream().map(q -> place(s.at(q[0], q[1]))).toArray(Vector3d[]::new);
                Vector3d area = new Vector3d();
                for (int i = 1; i + 1 < at.length; i++) {
                    area.add(new Vector3d(at[i]).sub(at[0]).cross(new Vector3d(at[i + 1]).sub(at[0])));
                }
                boolean back = area.dot(n) < 0; // counterclockwise seen from where the normal points
                for (Layer layer : layers) {
                    TextureAtlasSprite sprite = layer.sprite;
                    float in = sprite.uvShrinkRatio(); // or the next texture in the atlas shows at a tile's corner
                    for (int i = 1; i + 1 < at.length; i += 2) {
                        int[] four = {0, i, i + 1, Math.min(i + 2, at.length - 1)};
                        QuadBakingVertexConsumer c = new QuadBakingVertexConsumer();
                        c.setSprite(sprite);
                        c.setDirection(Direction.getNearest(n.x, n.y, n.z));
                        c.setShade(layer.shade);
                        c.setTintIndex(layer.tint < 0 ? -1 : tint + layer.tint);
                        c.setHasAmbientOcclusion(false);
                        for (int j = 0; j < 4; j++) {
                            int k = four[back ? 3 - j : j];
                            double[] q = p.get(k);
                            float tu = (float) (0.5 + (Math.clamp(q[0] - tile.u(), 0, 1) - 0.5) * (1 - in)), tv = (float) (0.5 + (0.5 - Math.clamp(q[1] - tile.v(), 0, 1)) * (1 - in));
                            c.addVertex((float) at[k].x, (float) at[k].y, (float) at[k].z).setColor(bright, bright, bright, 1).setUv(sprite.getU(tu), sprite.getV(tv))
                                    .setLight(light(s.at(q[0], q[1]).z)).setNormal((float) n.x, (float) n.y, (float) n.z);
                        }
                        out.computeIfAbsent(layer.type, t -> new ArrayList<>()).add(c.bakeQuad());
                    }
                }
            }
        }

        /** Between two hoops the light goes over from the one's to the other's. */
        private int light(double z) {
            Look.Side s = look.side(z > plane);
            if (s.distance() == 0) {
                return look.light();
            }
            double t = Math.clamp((z - plane) / (look.plane(z > plane) - plane), 0, 1);
            return mix(look.light() & 0xFFFF, s.light() & 0xFFFF, t) | mix(look.light() >>> 16, s.light() >>> 16, t) << 16;
        }

        private static int mix(int a, int b, double t) {
            return (int) Math.round(a + (b - a) * t);
        }

        private Vector3d turn(Vector3d p) {
            return new Vector3d(u).mul(p.x).add(new Vector3d(up).mul(p.y)).add(new Vector3d(v).mul(p.z));
        }

        // no face quite flat: a flat one the game lights from the cell beside the row
        private Vector3d place(Vector3d p) {
            double y = p.y - 0.5;
            int right = look.axes().u().getAxisDirection().getStep(), along = look.axes().v().getAxisDirection().getStep(); // the same way for both frames of a bay
            return turn(new Vector3d(p.x + right * y / 1024, y + right * p.x / 1024, p.z + along * y / 1024)).add(0.5, 0.5, 0.5);
        }
    }
}
