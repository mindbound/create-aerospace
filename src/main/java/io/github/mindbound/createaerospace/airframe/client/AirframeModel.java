package io.github.mindbound.createaerospace.airframe.client;

import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.pipeline.QuadBakingVertexConsumer;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * A frame as it stands in a body: the plain cube of its model file, and round it, as block quads that belong to none of its sides, its hoop and its half of the bars to
 * the next hoops.
 */
public final class AirframeModel extends BakedModelWrapper<BakedModel> {

    /** A hoop's thickness and that of a bar, and how far under the skin the hoop lies. */
    private static final double HOOP = 0.125, BAR = 0.125, UNDER = 0.008;

    private final TextureAtlasSprite wood;

    public AirframeModel(BakedModel original, TextureAtlasSprite wood) {
        super(original);
        this.wood = wood;
    }

    /** Quads without ambient occlusion in a model that has it are shaded twice on Sable's crafts; and smooth lighting goes wrong outside the cell. */
    @Override
    public @NotNull TriState useAmbientOcclusion(@NotNull BlockState state, @NotNull ModelData data, @NotNull RenderType type) {
        return TriState.FALSE;
    }

    @Override
    public @NotNull ChunkRenderTypeSet getRenderTypes(@NotNull BlockState state, @NotNull RandomSource rand, @NotNull ModelData data) {
        return ChunkRenderTypeSet.of(RenderType.solid());
    }

    private record Made(AirframeModel by, List<BakedQuad> quads) {}

    @Override
    public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, @NotNull RandomSource rand, @NotNull ModelData data, @Nullable RenderType type) {
        Look.Drawn drawn = data.get(AirframeBlockEntity.LOOK);
        if (drawn == null || side != null || type == null) { // no look: in hand; no type: the cracks while it is broken
            return super.getQuads(state, side, rand, data, type);
        }
        if (drawn.quads instanceof Made made && made.by == this) { // by another model: the textures were loaded anew
            return made.quads;
        }
        List<BakedQuad> quads = new Painter(drawn.look).draw();
        drawn.quads = new Made(this, quads);
        return quads;
    }

    private final class Painter {
        private final Look look;
        private final AirframeData data;
        private final double plane;
        private final Vector3d u, up, v;
        private final List<BakedQuad> out = new ArrayList<>();

        Painter(Look look) {
            this.look = look;
            data = look.data();
            plane = look.plane();
            u = vector(look.axes().u());
            up = vector(look.axes().facing());
            v = vector(look.axes().v());
        }

        private static Vector3d vector(Direction d) {
            return new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ());
        }

        List<BakedQuad> draw() {
            Outline hoop = data.hoop();
            boolean alone = look.one().distance() == 0 && look.other().distance() == 0, middle = look.one().distance() > 0 && look.other().distance() > 0;
            if (alone) {
                ring(hoop, hoop, -HOOP / 2, HOOP / 2, HOOP, true);
            }
            for (boolean one : new boolean[] {true, false}) {
                Look.Side s = look.side(one);
                if (s.distance() > 0) {
                    double far = look.plane(one);
                    ring(hoop, s.hoop(), plane, far, middle ? HOOP / 2 : HOOP, !middle); // half of it along each bay, so that it lies under the skin however steep that is
                    bars(hoop, s.hoop(), far, 0.5);
                } else if (data.end(one) instanceof AirframeData.End e) {
                    double far = plane + (one ? 1 : -1) * e.length() / 16.0;
                    ring(e.outline(), hoop, far, plane, Math.min(HOOP, e.length() / 16.0), true);
                    bars(hoop, e.outline(), far, 1);
                }
            }
            return List.copyOf(out);
        }

        /** The hoop of outline {@code at} at z, {@code thick} blocks of the way to another outline; {@code whole}: with a face on both sides, not only on the far one. */
        private void ring(Outline at, Outline to, double z, double toZ, double thick, boolean whole) {
            double t = thick / Math.abs(toZ - z), z1 = z + (toZ - z) * t;
            List<double[]> outer = at.points(UNDER), inner = at.points(UNDER + HOOP), outer1 = between(outer, to.points(UNDER), t), inner1 = between(inner, to.points(UNDER + HOOP), t);
            for (int k = 0; k < outer.size(); k++) {
                int m = (k + 1) % outer.size();
                double[] a = outer.get(k), b = outer.get(m), c = inner.get(k), d = inner.get(m), a1 = outer1.get(k), b1 = outer1.get(m), c1 = inner1.get(k), d1 = inner1.get(m);
                Vector3d middle = new Vector3d((a[0] + b[0] + c[0] + d[0]) / 4, (a[1] + b[1] + c[1] + d[1]) / 4, (z + z1) / 2);
                put(Sheet.strip(a, b, z, a1, b1, z1), wood, middle);
                put(Sheet.strip(c, d, z, c1, d1, z1), wood, middle);
                put(Sheet.ring(a1, b1, c1, d1, z1), wood, middle);
                if (whole) {
                    put(Sheet.ring(a, b, c, d, z), wood, middle);
                }
            }
        }

        private static List<double[]> between(List<double[]> a, List<double[]> b, double t) {
            List<double[]> out = new ArrayList<>();
            for (int k = 0; k < a.size(); k++) {
                out.add(new double[] {a.get(k)[0] + (b.get(k)[0] - a.get(k)[0]) * t, a.get(k)[1] + (b.get(k)[1] - a.get(k)[1]) * t});
            }
            return out;
        }

        /** The long bars from this hoop to another, the first {@code share} of them. Both halves of one count their grain from the same end. */
        private void bars(Outline from, Outline to, double far, double share) {
            List<double[]> a = from.points(UNDER + HOOP / 2), b = to.points(UNDER + HOOP / 2);
            boolean back = look.axes().v().getAxisDirection() == Direction.AxisDirection.POSITIVE != far > plane;
            for (int k : Outline.BARS) {
                Vector3d p = new Vector3d(a.get(k)[0], a.get(k)[1], plane), q = new Vector3d(b.get(k)[0], b.get(k)[1], far), middle = new Vector3d(p).lerp(q, share / 2);
                for (Sheet s : back ? Sheet.bar(q, p, BAR, 1 - share, 1) : Sheet.bar(p, q, BAR, 0, share)) {
                    put(s, wood, middle);
                }
            }
        }

        /** Seen from outside; {@code inside}: a place behind it. */
        private void put(@Nullable Sheet s, TextureAtlasSprite sprite, Vector3d inside) {
            if (s == null) {
                return;
            }
            double[] first = s.polygon().getFirst();
            Vector3d n = new Vector3d(s.eu()).cross(s.ev()).normalize();
            if (new Vector3d(s.at(first[0], first[1])).sub(inside).dot(n) < 0) {
                n.negate();
            }
            n = turn(n);
            float in = sprite.uvShrinkRatio(); // or the next texture in the atlas shows at a tile's corner
            for (Sheet.Tile tile : s.tiles()) {
                List<double[]> p = tile.polygon();
                Vector3d[] at = p.stream().map(q -> place(s.at(q[0], q[1]))).toArray(Vector3d[]::new);
                Vector3d area = new Vector3d();
                for (int i = 1; i + 1 < at.length; i++) {
                    area.add(new Vector3d(at[i]).sub(at[0]).cross(new Vector3d(at[i + 1]).sub(at[0])));
                }
                boolean back = area.dot(n) < 0; // counterclockwise seen from where the normal points
                for (int i = 1; i + 1 < at.length; i += 2) {
                    int[] four = {0, i, i + 1, Math.min(i + 2, at.length - 1)};
                    QuadBakingVertexConsumer c = new QuadBakingVertexConsumer();
                    c.setSprite(sprite);
                    c.setDirection(Direction.getNearest(n.x, n.y, n.z));
                    c.setShade(true);
                    c.setHasAmbientOcclusion(false);
                    for (int j = 0; j < 4; j++) {
                        int k = four[back ? 3 - j : j];
                        double[] q = p.get(k);
                        float tu = (float) (0.5 + (Math.clamp(q[0] - tile.u(), 0, 1) - 0.5) * (1 - in)), tv = (float) (0.5 + (0.5 - Math.clamp(q[1] - tile.v(), 0, 1)) * (1 - in));
                        c.addVertex((float) at[k].x, (float) at[k].y, (float) at[k].z).setColor(-1).setUv(sprite.getU(tu), sprite.getV(tv)).setLight(light(s.at(q[0], q[1]).z))
                                .setNormal((float) n.x, (float) n.y, (float) n.z);
                    }
                    out.add(c.bakeQuad());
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
            return turn(new Vector3d(p.x + y / 1024, y + p.x / 1024, p.z + y / 1024)).add(0.5, 0.5, 0.5);
        }
    }
}
