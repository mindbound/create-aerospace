package io.github.mindbound.createaerospace.wire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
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

/** Draws hooks and devices. The models stand in the middle of a block on its floor, a device's pointing at +x. */
final class FittingsRenderer implements BlockEntityRenderer<FittingsBlockEntity> {

    private static final ModelResourceLocation HOOK = model("hook"), SERVO = model("servo"), RED = model("servo_red"), BLUE = model("servo_blue"), HEAD = model("servo_head"), WHEEL = model("servo_wheel"),
            FOOT = model("control_stick_foot"), STICK = model("control_stick"), PLATE = model("rudder_pedals_plate"), PEDALS = model("rudder_pedals");
    static final List<ModelResourceLocation> MODELS = List.of(HOOK, SERVO, RED, BLUE, HEAD, WHEEL, FOOT, STICK, PLATE, PEDALS);
    /** How far the head turns at a full pull. */
    private static final float MOST = 60;
    /** How far the stick leans and the pedals' bar turns, and how high above the face the stick does. */
    private static final float LEAN = 20, BAR = 14, PIVOT = 1.5f / 16;

    private static ModelResourceLocation model(String name) {
        return ModelResourceLocation.standalone(CreateAerospace.id("block/" + name));
    }

    @Override
    public void render(FittingsBlockEntity f, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        AeroPanelFrame.Axes axes = f.axes();
        for (int tile = 0; tile < FittingsBlockEntity.SIDE * FittingsBlockEntity.SIDE; tile++) {
            if (f.isHook(tile) && WirePicking.isDrawn(f.getBlockPos(), tile, f.isHidden(tile))) {
                outline(f, tile, pose, buffers);
                pose.pushPose();
                stand(pose, AeroPanelFrame.position(axes, 2 * (tile % FittingsBlockEntity.SIDE) + 1, 2 * (tile / FittingsBlockEntity.SIDE) + 1, 0), axes.facing(), axes.u());
                draw(HOOK, f, pose, buffers, light, overlay);
                pose.popPose();
            }
        }
        if (f.has(Device.STICK)) {
            pose.pushPose();
            stand(pose, f.foot(Device.STICK), axes.facing(), f.ahead(Wires.ROLL));
            draw(FOOT, f, pose, buffers, light, overlay);
            pose.translate(0.5, PIVOT, 0.5);
            pose.mulPose(Axis.ZP.rotationDegrees(LEAN * f.lean(Wires.PITCH, partialTick)));
            pose.mulPose(Axis.XP.rotationDegrees(LEAN * f.lean(Wires.ROLL, partialTick)));
            pose.translate(-0.5, -PIVOT, -0.5);
            draw(STICK, f, pose, buffers, light, overlay);
            pose.popPose();
        }
        if (f.has(Device.PEDALS)) {
            pose.pushPose();
            stand(pose, f.foot(Device.PEDALS), axes.facing(), f.ahead(Wires.YAW));
            draw(PLATE, f, pose, buffers, light, overlay);
            turn(pose, BAR * f.lean(Wires.YAW, partialTick));
            draw(PEDALS, f, pose, buffers, light, overlay);
            pose.popPose();
        }
        if (f.has(Device.SERVO) && WirePicking.isDrawn(f.getBlockPos(), Wires.SERVO, f.isHidden(Wires.SERVO))) {
            outline(f, Wires.SERVO, pose, buffers);
            servo(f, axes, partialTick, pose, buffers, light, overlay);
        }
    }

    // One that is hidden by itself, seen only because all are shown now.
    private static void outline(FittingsBlockEntity f, int part, PoseStack pose, MultiBufferSource buffers) {
        if (f.isHidden(part)) {
            LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), f.box(part), 1, 1, 1, 0.7f);
        }
    }

    private static void servo(FittingsBlockEntity f, AeroPanelFrame.Axes axes, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        pose.pushPose();
        Vector3f z = stand(pose, f.foot(Device.SERVO), axes.facing(), f.ahead(Wires.SERVO));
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

    // Puts a model on a place on the face, its up along the face's, its +x along a way; where its +z then points.
    private static Vector3f stand(PoseStack pose, Vec3 at, Direction up, Direction way) {
        Vector3f x = way.step(), y = up.step(), z = new Vector3f(x).cross(y);
        pose.translate(at.x, at.y, at.z);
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
