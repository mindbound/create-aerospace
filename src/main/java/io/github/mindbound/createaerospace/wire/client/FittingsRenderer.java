package io.github.mindbound.createaerospace.wire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/** Draws hooks and the servo. The models stand in the middle of a block on its floor, a servo's pointing at +x. */
final class FittingsRenderer implements BlockEntityRenderer<FittingsBlockEntity> {

    private static final ModelResourceLocation HOOK = model("hook"), SERVO = model("servo"), RED = model("servo_red"), BLUE = model("servo_blue"), HEAD = model("servo_head"), WHEEL = model("servo_wheel");
    static final List<ModelResourceLocation> MODELS = List.of(HOOK, SERVO, RED, BLUE, HEAD, WHEEL);
    /** How far the head turns at a full pull. */
    private static final float MOST = 60;

    private static ModelResourceLocation model(String name) {
        return ModelResourceLocation.standalone(CreateAerospace.id("block/" + name));
    }

    @Override
    public void render(FittingsBlockEntity f, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        AeroPanelFrame.Axes axes = f.axes();
        for (int tile = 0; tile < FittingsBlockEntity.SIDE * FittingsBlockEntity.SIDE; tile++) {
            if (f.isHook(tile)) {
                pose.pushPose();
                stand(pose, f, tile, axes.facing(), axes.u());
                draw(HOOK, f, pose, buffers, light, overlay);
                pose.popPose();
            }
        }
        if (f.servo() < 0) {
            return;
        }
        Direction way = FittingsBlockEntity.direction(axes, f.servoTurn());
        pose.pushPose();
        Vector3f z = stand(pose, f, Wires.SERVO, axes.facing(), way);
        boolean right = z.dot(f.red().step()) > 0; // on a mirrored craft its red side is the left one
        draw(SERVO, f, pose, buffers, light, overlay);
        turn(pose, right ? 0 : 180);
        draw(RED, f, pose, buffers, light, overlay);
        draw(BLUE, f, pose, buffers, light, overlay);
        turn(pose, (right ? 0 : 180) + MOST * f.arm(partialTick) * (right ? -1 : 1));
        draw(HEAD, f, pose, buffers, light, overlay);
        if (f.isHolding()) {
            draw(WHEEL, f, pose, buffers, light, overlay);
        }
        pose.popPose();
    }

    // Puts a model's middle under a part, its up along the face's, its +x along a way; where its +z then points.
    private static Vector3f stand(PoseStack pose, FittingsBlockEntity f, int part, Direction up, Direction way) {
        Vec3 at = f.box(part).getCenter();
        Vector3f x = way.step(), y = up.step(), z = new Vector3f(x).cross(y);
        double down = 1.5 / 16; // half the parts' height
        pose.translate(at.x - y.x * down, at.y - y.y * down, at.z - y.z * down);
        pose.mulPose(new Quaternionf().setFromNormalized(new Matrix3f(x, y, z)));
        pose.translate(-0.5, 0, -0.5);
        return z;
    }

    private static void turn(PoseStack pose, float degrees) {
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(degrees));
        pose.translate(-0.5, 0, -0.5);
    }

    private static void draw(ModelResourceLocation model, FittingsBlockEntity f, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.solidBlockSheet()), f.getBlockState(),
                minecraft.getModelManager().getModel(model), 1, 1, 1, light, overlay, ModelData.EMPTY, null);
    }
}
