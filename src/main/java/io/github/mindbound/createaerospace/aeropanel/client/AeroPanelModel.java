package io.github.mindbound.createaerospace.aeropanel.client;

import com.copycatsplus.copycats.foundation.copycat.model.assembly.neoforge.CopycatRenderContextNeoForge.CopycatBakedQuad;
import com.copycatsplus.copycats.foundation.copycat.model.neoforge.CopycatModelNeoForge;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHinge;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHingeBar;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * The aero panel's model: Copycats+'s copycat model with the panel's shape added to the model data and handed to
 * {@link AeroPanelModelCore}, the way Copycats+'s copycat fluid pipe passes its pipe data.
 */
public class AeroPanelModel extends CopycatModelNeoForge {

    /**
     * Which vertex normals the panel's quads carry. Copycats+ keeps the source face's (axis-aligned) normal; Sodium's
     * smooth lighting shades tilted quads from the vertex normals, so FACE writes each quad's real normal. Vanilla
     * and NeoForge's default renderer shade by the quad's nearest axis either way. SOURCE is there to compare
     * ({@code /aerospace_client panel normals}).
     */
    public enum Normals { FACE, SOURCE }

    public static volatile Normals normals = Normals.FACE;

    private final TextureAtlasSprite hinge;

    public AeroPanelModel(BakedModel originalModel, TextureAtlasSprite hinge) {
        super(originalModel, new AeroPanelModelCore(), false);
        this.hinge = hinge;
    }

    @Override
    public ModelData.Builder gatherModelData(ModelData.Builder builder, BlockAndTintGetter world, BlockPos pos,
                                             BlockState state, ModelData blockEntityData) {
        super.gatherModelData(builder, world, pos, state, blockEntityData);
        AeroPanelShape shape = blockEntityData.get(AeroPanelBlockEntity.SHAPE_PROPERTY);
        if (shape == null && world.getBlockEntity(pos) instanceof AeroPanelBlockEntity panel) {
            shape = panel.getShape();
        }
        AeroPanelHinge hinge = blockEntityData.get(AeroPanelBlockEntity.HINGE_PROPERTY);
        return (shape == null ? builder : builder.with(AeroPanelBlockEntity.SHAPE_PROPERTY, shape)).with(AeroPanelBlockEntity.HINGE_PROPERTY, hinge);
    }

    private static boolean hasBar(ModelData data) {
        AeroPanelHinge hinge = data.get(AeroPanelBlockEntity.HINGE_PROPERTY);
        return hinge != null && hinge.bar();
    }

    // The bar is solid metal, whatever the wing is made of (glass has no solid layer of its own).
    @Override
    public @NotNull ChunkRenderTypeSet getRenderTypes(@NotNull BlockState state, @NotNull RandomSource rand, @NotNull ModelData data) {
        ChunkRenderTypeSet types = super.getRenderTypes(state, rand, data);
        return hasBar(data) ? ChunkRenderTypeSet.union(types, ChunkRenderTypeSet.of(RenderType.solid())) : types;
    }

    @Override
    public @NotNull List<BakedQuad> getQuads(BlockState state, Direction side, @NotNull RandomSource rand, @NotNull ModelData data, RenderType renderType) {
        List<BakedQuad> quads = super.getQuads(state, side, rand, data, renderType);
        if (side != null || !hasBar(data) || renderType != null && renderType != RenderType.solid()) {
            return quads;
        }
        List<BakedQuad> all = new ArrayList<>(quads);
        AeroPanelShape shape = data.get(AeroPanelBlockEntity.SHAPE_PROPERTY);
        bar(all, AeroPanelFrame.axes(state), shape != null ? shape : AeroPanelShape.DEFAULT, data.get(AeroPanelBlockEntity.HINGE_PROPERTY).front());
        return all;
    }

    // The hinge's quads: no tint, and no smooth lighting, as they lie half outside the cell.
    private void bar(List<BakedQuad> out, AeroPanelFrame.Axes axes, AeroPanelShape shape, int front) {
        boolean turned = !axes.u().getNormal().cross(axes.facing().getNormal()).equals(axes.v().getNormal()); // a mirrored panel's go round the other way
        for (AeroPanelHingeBar.Face face : AeroPanelHingeBar.faces(shape, front)) {
            Vec3[] p = new Vec3[4];
            for (int c = 0; c < 4; c++) {
                double[] q = face.corners()[c];
                p[c] = AeroPanelFrame.position(axes, q[0] * AeroPanelShape.CELLS, q[2] * AeroPanelShape.CELLS, q[1]);
            }
            int[] vertices = new int[4 * STRIDE];
            for (int c = 0; c < 4; c++) {
                int from = turned ? 3 - c : c, at = c * STRIDE;
                vertices[at] = Float.floatToRawIntBits((float) p[from].x);
                vertices[at + 1] = Float.floatToRawIntBits((float) p[from].y);
                vertices[at + 2] = Float.floatToRawIntBits((float) p[from].z);
                vertices[at + 3] = -1;
                // two pixels of the texture round each side, a block's length along it
                float u = (float) face.along()[from], v = face.side() < 0 ? (from % 3 == 0 ? 0 : 2 / 16F) : (2 * face.side() + (from % 3 == 0 ? 0 : 2)) / 16F;
                if (face.side() < 0) {
                    u = from < 2 ? 1 / 16F : 3 / 16F; // the ends: a plain spot
                }
                vertices[at + 4] = Float.floatToRawIntBits(hinge.getU(u));
                vertices[at + 5] = Float.floatToRawIntBits(hinge.getV(v));
            }
            writeFaceNormal(vertices);
            Vec3 normal = new Vec3(x(vertices, 2) - x(vertices, 0), y(vertices, 2) - y(vertices, 0), z(vertices, 2) - z(vertices, 0))
                    .cross(new Vec3(x(vertices, 3) - x(vertices, 1), y(vertices, 3) - y(vertices, 1), z(vertices, 3) - z(vertices, 1)));
            out.add(new BakedQuad(vertices, -1, Direction.getNearest(normal.x, normal.y, normal.z), hinge, true, false));
        }
    }

    @Override
    protected void prepareModelCore(@NotNull BlockState state, @NotNull RandomSource rand, @NotNull ModelData data) {
        super.prepareModelCore(state, rand, data);
        AeroPanelShape shape = data.get(AeroPanelBlockEntity.SHAPE_PROPERTY);
        ((AeroPanelModelCore) core).setData(shape != null ? shape : AeroPanelShape.DEFAULT);
    }

    // Vanilla's smooth lighting (also used for Sable sub-levels under Sodium) weights its corner samples by the quad's
    // position in the cell; outside the cell the weights extrapolate, and light and colour can wrap around.
    @Override
    public @NotNull TriState useAmbientOcclusion(@NotNull BlockState state, @NotNull ModelData data, @NotNull RenderType renderType) {
        AeroPanelShape shape = data.get(AeroPanelBlockEntity.SHAPE_PROPERTY);
        return shape != null && !shape.isInsideCell() ? TriState.FALSE : super.useAmbientOcclusion(state, data, renderType);
    }

    // Copycats+ caches this list for repeated calls with the same data, so the normals are written once per build.
    @Override
    protected List<CopycatBakedQuad> getQuads(BlockState state, @NotNull RandomSource rand, @NotNull ModelData data,
                                              RenderType renderType) {
        List<CopycatBakedQuad> quads = super.getQuads(state, rand, data, renderType);
        if (normals == Normals.FACE) {
            for (CopycatBakedQuad quad : quads) {
                writeFaceNormal(quad.getVertices());
            }
        }
        return quads;
    }

    private static final int STRIDE = 8; // ints per vertex in DefaultVertexFormat.BLOCK
    private static final int NORMAL = 7; // the packed normal's int within a vertex

    // The quad's geometric normal from its diagonals (as vanilla and Sodium compute it), packed as vanilla packs it.
    private static void writeFaceNormal(int[] vertices) {
        float ax = x(vertices, 2) - x(vertices, 0), ay = y(vertices, 2) - y(vertices, 0), az = z(vertices, 2) - z(vertices, 0);
        float bx = x(vertices, 3) - x(vertices, 1), by = y(vertices, 3) - y(vertices, 1), bz = z(vertices, 3) - z(vertices, 1);
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length == 0) {
            return;
        }
        int packed = ((int) (nx / length * 127) & 0xFF) | (((int) (ny / length * 127) & 0xFF) << 8)
                | (((int) (nz / length * 127) & 0xFF) << 16);
        for (int i = 0; i < 4; i++) {
            vertices[i * STRIDE + NORMAL] = packed;
        }
    }

    private static float x(int[] vertices, int i) {
        return Float.intBitsToFloat(vertices[i * STRIDE]);
    }

    private static float y(int[] vertices, int i) {
        return Float.intBitsToFloat(vertices[i * STRIDE + 1]);
    }

    private static float z(int[] vertices, int i) {
        return Float.intBitsToFloat(vertices[i * STRIDE + 2]);
    }
}
