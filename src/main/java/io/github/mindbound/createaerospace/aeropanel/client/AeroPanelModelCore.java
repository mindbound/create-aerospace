package io.github.mindbound.createaerospace.aeropanel.client;

import com.copycatsplus.copycats.foundation.copycat.model.CopycatModelCore;
import com.copycatsplus.copycats.foundation.copycat.model.assembly.AssemblyTransform;
import com.copycatsplus.copycats.foundation.copycat.model.assembly.CopycatRenderContext;
import com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableQuad;
import com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableVec3;
import com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableVertex;
import com.copycatsplus.copycats.foundation.copycat.model.assembly.quad.QuadTransform;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;

import static com.copycatsplus.copycats.foundation.copycat.model.assembly.CopycatRenderContext.aabb;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.CopycatRenderContext.cull;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.CopycatRenderContext.vec3;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableCullFace.DOWN;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableCullFace.EAST;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableCullFace.NORTH;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableCullFace.SOUTH;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableCullFace.UP;
import static com.copycatsplus.copycats.foundation.copycat.model.assembly.MutableCullFace.WEST;

/**
 * Builds an aero panel from the copied material. Each non-empty grid cell (2 x 2 pixels) takes two slices of the
 * material: its top slice (with the top face) as the cell's upper half and its bottom slice (with the bottom face)
 * as the lower half, side faces only on the panel's edge. {@link Deform} then moves every vertex to its grid point's
 * place in the plane (edges can move in-plane) and onto the shape's upper surface, lower surface or the middle
 * between them. The texture coordinates stay, so the material stretches with the shape, as on Copycats+'s slopes.
 * Written once in the UP-facing frame; the assembly transform turns it to the panel's FACING, roll and mirror.
 */
public class AeroPanelModelCore extends CopycatModelCore.WithData<AeroPanelShape> {

    @Override
    public void emitCopycatQuads(String key, BlockState state, CopycatRenderContext context, BlockState material) {
        AeroPanelShape shape = getData() != null ? getData() : AeroPanelShape.DEFAULT;
        AssemblyTransform frame = AeroPanelFrame.assembly(state);
        QuadTransform deform = new Deform(shape);
        int last = AeroPanelShape.CELLS - 1;
        for (int cj = 0; cj <= last; cj++) {
            for (int ci = 0; ci <= last; ci++) {
                if (shape.isCellEmpty(ci, cj)) {
                    continue;
                }
                int inner = (ci > 0 ? WEST : 0) | (ci < last ? EAST : 0) | (cj > 0 ? NORTH : 0) | (cj < last ? SOUTH : 0);
                int x = 2 * ci;
                int z = 2 * cj;
                context.assemblePiece(frame, vec3(x, 8, z), aabb(2, 1, 2).move(x, 15, z), cull(DOWN | inner), deform);
                context.assemblePiece(frame, vec3(x, 7, z), aabb(2, 1, 2).move(x, 0, z), cull(UP | inner), deform);
            }
        }
    }

    /**
     * Moves each vertex of a piece (in the UP-facing frame, where the pieces sit at y = 7, 8 and 9 pixels on grid
     * nodes, u along x and v along z) to the shape: x and z to its grid point's place in the plane, 9 px to the
     * upper surface, 7 px to the lower one, 8 px halfway.
     */
    private record Deform(AeroPanelShape shape) implements QuadTransform {

        @Override
        public boolean transformQuad(MutableQuad quad, TextureAtlasSprite sprite) {
            for (MutableVertex vertex : quad.vertices) {
                MutableVec3 p = vertex.xyz;
                int i = gridIndex(p.x);
                int j = gridIndex(p.z);
                double upper = shape.upper(i, j);
                double lower = shape.lower(i, j);
                double pixels = p.y * 16;
                p.y = pixels > 8.5 ? upper : pixels < 7.5 ? lower : (upper + lower) / 2;
                p.x = shape.u(i, j);
                p.z = shape.v(i, j);
            }
            // Deformed faces can leave the cell and don't lie on its faces, so nothing may cull them.
            quad.cullFace = null;
            quad.disableFinalAutoCull = true;
            return !isDegenerate(quad);
        }

        private static int gridIndex(double coordinate) {
            return Mth.clamp((int) Math.round(coordinate * AeroPanelShape.CELLS), 0, AeroPanelShape.CELLS);
        }

        // A side face where both corners have zero thickness has no area.
        private static boolean isDegenerate(MutableQuad quad) {
            MutableVec3 a = quad.vertices.get(0).xyz;
            MutableVec3 b = quad.vertices.get(1).xyz;
            MutableVec3 c = quad.vertices.get(2).xyz;
            MutableVec3 d = quad.vertices.get(3).xyz;
            double ux = c.x - a.x, uy = c.y - a.y, uz = c.z - a.z;
            double vx = d.x - b.x, vy = d.y - b.y, vz = d.z - b.z;
            double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            return nx * nx + ny * ny + nz * nz < 1e-12;
        }
    }
}
