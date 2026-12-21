package io.github.mindbound.createaerospace.diagram.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

/** The hanging sheet: a one-block square on the face it hangs on, the drawing in front and plain paper behind. */
public class WingDiagramRenderer extends EntityRenderer<WingDiagramEntity> {

    static final ResourceLocation FRONT = CreateAerospace.id("textures/entity/wing_diagram_front.png");
    static final ResourceLocation BACK = CreateAerospace.id("textures/entity/wing_diagram_back.png");
    /** The back sits this far behind the front, just off the block it hangs on. */
    private static final float THICKNESS = 0.025F;

    public WingDiagramRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(WingDiagramEntity diagram, float yaw, float partialTick, PoseStack poseStack, MultiBufferSource buffers,
                       int light) {
        Direction facing = diagram.getDirection();
        Vector3f n = facing.step();
        // a floor sheet's top points away from whoever hung it; under a ceiling the same reads upside down, so turned
        Direction top = facing.getAxis().isHorizontal() ? Direction.UP
                : facing == Direction.UP ? diagram.orientation() : diagram.orientation().getOpposite();
        Vector3f up = top.step();
        Vector3f right = new Vector3f(up).cross(n);
        PoseStack.Pose pose = poseStack.last();
        // front: counter-clockwise seen from the front, the texture's top along up
        sheet(buffers.getBuffer(RenderType.entityCutout(FRONT)), pose, n, right, up, 0, light, false);
        sheet(buffers.getBuffer(RenderType.entityCutout(BACK)), pose, n, right, up, -THICKNESS, light, true);
        super.render(diagram, yaw, partialTick, poseStack, buffers, light);
    }

    private static void sheet(VertexConsumer out, PoseStack.Pose pose, Vector3f n, Vector3f right, Vector3f up, float along,
                              int light, boolean back) {
        float[][] corners = {{-0.5F, -0.5F, 0, 1}, {0.5F, -0.5F, 1, 1}, {0.5F, 0.5F, 1, 0}, {-0.5F, 0.5F, 0, 0}};
        for (int k = 0; k < 4; k++) {
            float[] c = corners[back ? 3 - k : k];
            float x = right.x * c[0] + up.x * c[1] + n.x * along;
            float y = right.y * c[0] + up.y * c[1] + n.y * along;
            float z = right.z * c[0] + up.z * c[1] + n.z * along;
            float u = back ? 1 - c[2] : c[2];
            out.addVertex(pose, x, y, z).setColor(-1).setUv(u, c[3]).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light).setNormal(pose, back ? -n.x : n.x, back ? -n.y : n.y, back ? -n.z : n.z);
        }
    }

    @Override
    public ResourceLocation getTextureLocation(WingDiagramEntity diagram) {
        return FRONT;
    }
}
