package io.github.mindbound.createaerospace.aeropanel.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Dev tool: times one chunk section's re-mesh the way vanilla builds it (region copy, compile, upload), which is
 * also how Sable builds its crafts' sections, with or without Sodium. Sodium builds world sections its own way, so
 * for a section in the world this measures vanilla's cost. Render thread only; uses its own buffers.
 */
public final class SectionRemeshTimer {

    /** Medians (and the compile's 95th percentile) in microseconds, and what the section holds. */
    public record Stats(int runs, double regionMicros, double compileMicros, double compileP95Micros, double uploadMicros,
                        int layers, long vertexBytes) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d runs: region copy %.0f us, compile %.0f us (p95 %.0f), upload %.0f us; %d layers, %d vertex bytes",
                    runs, regionMicros, compileMicros, compileP95Micros, uploadMicros, layers, vertexBytes);
        }
    }

    private SectionRemeshTimer() {}

    public static Stats time(SectionPos pos, int runs, int warmUp) {
        RenderSystem.assertOnRenderThread();
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        SectionCompiler compiler = new SectionCompiler(minecraft.getBlockRenderer(), minecraft.getBlockEntityRenderDispatcher());
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        VertexSorting sorting = VertexSorting.byDistance((float) (camera.x - pos.minBlockX()),
                (float) (camera.y - pos.minBlockY()), (float) (camera.z - pos.minBlockZ()));
        List<AddSectionGeometryEvent.AdditionalSectionRenderer> extra = ClientHooks.gatherAdditionalRenderers(pos.origin(), level);
        long[] region = new long[runs];
        long[] compile = new long[runs];
        long[] upload = new long[runs];
        int layers = 0;
        long bytes = 0;
        try (SectionBufferBuilderPack pack = new SectionBufferBuilderPack();
             VertexBuffer scratch = new VertexBuffer(VertexBuffer.Usage.STATIC)) {
            for (int n = -warmUp; n < runs; n++) {
                long t0 = System.nanoTime();
                RenderChunkRegion chunkRegion = new RenderRegionCache().createRegion(level, pos, false); // a fresh copy, the worst case
                long t1 = System.nanoTime();
                SectionCompiler.Results results = compiler.compile(pos, chunkRegion, sorting, pack, extra);
                long t2 = System.nanoTime();
                int l = 0;
                long b = 0;
                for (MeshData mesh : results.renderedLayers.values()) {
                    l++;
                    b += mesh.vertexBuffer().remaining();
                    scratch.bind();
                    scratch.upload(mesh); // closes the mesh
                }
                VertexBuffer.unbind();
                long t3 = System.nanoTime();
                results.release();
                pack.discardAll();
                if (n >= 0) {
                    region[n] = t1 - t0;
                    compile[n] = t2 - t1;
                    upload[n] = t3 - t2;
                    layers = l;
                    bytes = b;
                }
            }
        }
        Arrays.sort(region);
        Arrays.sort(compile);
        Arrays.sort(upload);
        return new Stats(runs, region[runs / 2] / 1e3, compile[runs / 2] / 1e3, compile[Math.min(runs - 1, runs * 95 / 100)] / 1e3,
                upload[runs / 2] / 1e3, layers, bytes);
    }
}
