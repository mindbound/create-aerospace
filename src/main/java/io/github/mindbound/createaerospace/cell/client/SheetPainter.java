package io.github.mindbound.createaerospace.cell.client;

import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.cell.Pieces;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.pipeline.QuadBakingVertexConsumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

/** Makes block quads of flat pieces ({@link Sheet}), in the look of a block or in plain canvas. */
public final class SheetPainter {

    /** A material may tint in this many colors. */
    public static final int TINTS = 8;
    /** The side of its block that a skin shows, of whatever panel: north is where a furnace has its front. */
    private static final Direction SHOWN = Direction.EAST;
    /** A skin's inner side is a little darker. */
    private static final float INSIDE = 0.8f;
    /** A solid piece's. */
    private static final double THICK = 2 / 16.0;

    /** One layer of a material: a sprite laid over the whole panel. {@code tint}: which color of the material's own, -1: none. */
    public record Layer(TextureAtlasSprite sprite, RenderType type, int tint, boolean shade) {}

    private final TextureAtlasSprite canvas;
    private final UnaryOperator<Vector3d> turn, place;
    private final ToIntFunction<Vector3d> light;
    private final Map<Block, List<Layer>> materials = new HashMap<>();
    /** What has been made. */
    public final Map<RenderType, List<BakedQuad>> out = new HashMap<>();

    /**
     * @param turn  takes a direction of the pieces' axes to the block's
     * @param place takes a place there to one in the block, whose cell is 0 to 1
     * @param light what a place there has of it at least, packed
     */
    public SheetPainter(TextureAtlasSprite canvas, UnaryOperator<Vector3d> turn, UnaryOperator<Vector3d> place, ToIntFunction<Vector3d> light) {
        this.canvas = canvas;
        this.turn = turn;
        this.place = place;
        this.light = light;
    }

    public static List<Layer> plain(TextureAtlasSprite sprite) {
        return List.of(new Layer(sprite, RenderType.solid(), -1, true));
    }

    // shortcut: every quad is taken for a whole sprite the right way up, as those of full blocks are but for a few; crop and turn by the quad's own uv if one looks wrong
    private static List<Layer> layers(Block block) {
        BlockState material = block.defaultBlockState();
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(material);
        RandomSource rand = RandomSource.create(42);
        List<Layer> out = new ArrayList<>();
        ChunkRenderTypeSet types = model.getRenderTypes(material, rand, ModelData.EMPTY);
        boolean glass = Cover.isGlass(block);
        for (RenderType type : types) {
            for (BakedQuad q : model.getQuads(material, SHOWN, rand, ModelData.EMPTY, type)) {
                out.add(new Layer(q.getSprite(), type, Math.min(q.getTintIndex(), TINTS - 1), !glass && q.isShade()));
            }
        }
        return out.isEmpty() ? List.of(new Layer(model.getParticleIcon(ModelData.EMPTY), types.isEmpty() ? RenderType.solid() : types.iterator().next(), -1, !glass)) : out;
    }

    /** A piece of skin, seen from both sides. {@code outside}: that way; {@code tint}: what its layers' own colors count from. */
    public void skin(Sheet s, Vector3d outside, @Nullable Block material, int tint) {
        boolean glass = Cover.isGlass(material);
        List<Layer> layers = material == null ? plain(canvas) : materials.computeIfAbsent(material, SheetPainter::layers);
        for (boolean inside : new boolean[] {false, true}) {
            put(s, inside ? new Vector3d(outside).negate() : outside, layers, tint, inside && !glass ? INSIDE : 1, glass ? 1 / 16.0 : 0); // glass without the edge of its block
        }
    }

    /** A piece of skin as a solid piece: its inner side as deep as people meet it, and sides where it ends. {@code joined}: the sides that nobody sees, by bits. */
    public void slab(Sheet s, Vector3d outside, @Nullable Block material, int tint, int joined) {
        boolean glass = Cover.isGlass(material);
        double edge = glass ? 1 / 16.0 : 0;
        List<Layer> layers = material == null ? plain(canvas) : materials.computeIfAbsent(material, SheetPainter::layers);
        Vector3d n = new Vector3d(outside).normalize(), in = new Vector3d(n).negate(), middle = new Vector3d();
        Pieces.middle(s, middle);
        put(s, n, layers, tint, 1, edge);
        put(new Sheet(new Vector3d(s.o()).fma(THICK, in), s.eu(), s.ev(), s.polygon()), in, layers, tint, glass ? 1 : INSIDE, edge);
        List<Vector3d> at = s.polygon().stream().map(p -> s.at(p[0], p[1])).toList();
        boolean clear = glass || layers.stream().anyMatch(l -> l.type == RenderType.translucent());
        for (int i = 0; !clear && i < at.size(); i++) {
            Vector3d a = at.get(i), b = at.get((i + 1) % at.size()), along = new Vector3d(b).sub(a);
            if ((joined & 1 << i) == 0 && along.length() > 1e-4) {
                Vector3d away = new Vector3d(along.normalize()).cross(n);
                if (away.dot(new Vector3d(a).sub(middle)) < 0) {
                    away.negate();
                }
                a = new Vector3d(a).fma(-0.01, away); // or it would flicker in the plane of a piece that stands square to this one
                b = new Vector3d(b).fma(-0.01, away);
                put(Sheet.of(a, along, in, List.of(a, b, new Vector3d(b).fma(THICK, in), new Vector3d(a).fma(THICK, in))), away, layers, tint, 1, 0);
            }
        }
    }

    /** One side of a piece. {@code edge}: so much of the texture is left out all round. */
    public void put(Sheet s, Vector3d normal, List<Layer> layers, int tint, float bright, double edge) {
        Vector3d n = turn.apply(normal).normalize();
        for (Sheet.Tile tile : s.tiles(edge)) {
            List<double[]> p = tile.polygon();
            Vector3d[] at = p.stream().map(q -> place.apply(s.at(q[0], q[1]))).toArray(Vector3d[]::new);
            Vector3d area = new Vector3d();
            for (int i = 1; i + 1 < at.length; i++) {
                area.add(new Vector3d(at[i]).sub(at[0]).cross(new Vector3d(at[i + 1]).sub(at[0])));
            }
            boolean back = area.dot(n) < 0; // counterclockwise seen from where the normal points
            at[0].fma(1e-4, n); // no face quite flat: one in the side of its cell the game lights from the next cell, black if that is a block, and a piece can reach far past that block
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
                                .setLight(light.applyAsInt(s.at(q[0], q[1]))).setNormal((float) n.x, (float) n.y, (float) n.z);
                    }
                    out.computeIfAbsent(layer.type, t -> new ArrayList<>()).add(c.bakeQuad());
                }
            }
        }
    }
}
