package io.github.mindbound.createaerospace.aeropanel.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Draws the shaping mode's grid points: a small square facing the camera at each point of the group's visible
 * surface (each shared point once), lighter for edge points (which can also move in the plane), highlighted under the
 * crosshair and while dragged. On a Sable craft the points are taken from the craft's plot space to the world with its
 * render pose for this frame, as Sable does for Create's outlines. Depth-tested, so the panels hide points behind them.
 */
public final class AeroPanelMarkers {

    private AeroPanelMarkers() {}

    private static final float SIZE = 0.022f;

    /** Frames drawn and nanoseconds spent drawing markers, for the dev timing. */
    static long frames;
    static long nanos;

    static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !AeroPanelShapingMode.isOn()) {
            return;
        }
        long start = System.nanoTime();
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        LocalPlayer player = minecraft.player;
        if (level == null || player == null) {
            return;
        }
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3[] ray = AeroPanelShapingMode.ray(player, partialTick);
        boolean upper = AeroPanelShapingMode.upperSide(level, ray[0]);
        AeroPanelShapingMode.Drag drag = AeroPanelShapingMode.drag();
        AeroPanelShapingMode.Marker hovered = drag == null ? AeroPanelShapingMode.pick(level, player, partialTick) : null;
        Pose3dc pose = AeroPanelShapingMode.pose();
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        Vector3f left = new Vector3f(camera.getLeftVector()).mul(SIZE);
        Vector3f up = new Vector3f(camera.getUpVector()).mul(SIZE);
        PoseStack poseStack = event.getPoseStack();
        Matrix4f matrix = poseStack.last().pose();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(RenderType.debugQuads());
        for (AeroPanelShapingMode.Marker marker : AeroPanelShapingMode.markers()) {
            Vec3 p = AeroPanelShapingMode.position(level, marker, upper);
            if (p == null) {
                continue;
            }
            if (pose != null) {
                p = pose.transformPosition(p);
            }
            p = p.add(cam.subtract(p).normalize().scale(0.08)); // toward the camera, clear of the surface and of a hinge's bar
            boolean dragged = drag != null && drag.marker.equals(marker);
            boolean hover = marker.equals(hovered);
            float scale = dragged || hover ? 1.8f : 1f;
            int argb = dragged ? 0xFF40FF60 : hover ? 0xFFFFE040 : marker.edgeU() || marker.edgeV() ? 0xE060E0FF : 0xD0FFFFFF;
            quad(consumer, matrix, (float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z), left, up, scale, argb);
        }
        buffers.endBatch(RenderType.debugQuads());
        nanos += System.nanoTime() - start;
        frames++;
    }

    /** A square facing the camera; {@code left} and {@code up}: half its sides. */
    public static void quad(VertexConsumer consumer, Matrix4f matrix, float x, float y, float z, Vector3f left, Vector3f up,
                             float scale, int argb) {
        float lx = left.x * scale, ly = left.y * scale, lz = left.z * scale;
        float ux = up.x * scale, uy = up.y * scale, uz = up.z * scale;
        consumer.addVertex(matrix, x - lx - ux, y - ly - uy, z - lz - uz).setColor(argb);
        consumer.addVertex(matrix, x - lx + ux, y - ly + uy, z - lz + uz).setColor(argb);
        consumer.addVertex(matrix, x + lx + ux, y + ly + uy, z + lz + uz).setColor(argb);
        consumer.addVertex(matrix, x + lx - ux, y + ly - uy, z + lz - uz).setColor(argb);
    }
}
