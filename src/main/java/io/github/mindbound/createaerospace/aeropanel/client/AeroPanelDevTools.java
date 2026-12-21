package io.github.mindbound.createaerospace.aeropanel.client;

import com.copycatsplus.copycats.foundation.copycat.model.CopycatModelCore;
import com.copycatsplus.copycats.foundation.copycat.model.neoforge.CopycatModelNeoForge;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelTestShapes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dev tools for the aero panel spike, on the client:
 * <ul>
 *   <li>{@code /aerospace_client panel timing} times one panel's model build (all render types and sides, as a
 *   chunk re-mesh asks for it) for each test shape and prints it in chat; with
 *   {@code -Dcreate_aerospace.panelTiming=true} the client logs it once the title screen is up and quits.</li>
 *   <li>{@code /aerospace_client panel normals face|source} switches the panels' vertex normals and re-meshes, to
 *   compare their shading ({@link AeroPanelModel.Normals}).</li>
 * </ul>
 */
public final class AeroPanelDevTools {

    private static final String UNATTENDED = "create_aerospace.panelTiming";
    private static final int WARM_UP = 500;
    private static final int RUNS = 5000;
    private static boolean unattendedDone;

    private AeroPanelDevTools() {}

    static void registerCommand(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("aerospace_client")
                .then(Commands.literal("panel")
                        .then(Commands.literal("timing").executes(context -> {
                            for (String line : time()) {
                                context.getSource().sendSuccess(() -> Component.literal(line), false);
                            }
                            return 1;
                        }))
                        .then(Commands.literal("normals")
                                .then(normalsMode(AeroPanelModel.Normals.FACE))
                                .then(normalsMode(AeroPanelModel.Normals.SOURCE)))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> normalsMode(AeroPanelModel.Normals mode) {
        return Commands.literal(mode.name().toLowerCase(Locale.ROOT)).executes(context -> {
            AeroPanelModel.normals = mode;
            Minecraft.getInstance().levelRenderer.allChanged();
            context.getSource().sendSuccess(() -> Component.literal("Aero panel normals: " + mode.name().toLowerCase(Locale.ROOT)), false);
            return 1;
        });
    }

    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (unattendedDone || !Boolean.getBoolean(UNATTENDED)
                || minecraft.getOverlay() != null || !(minecraft.screen instanceof TitleScreen)) {
            return;
        }
        unattendedDone = true;
        for (String line : time()) {
            CreateAerospace.LOGGER.info("[aero panel timing] {}", line);
        }
        minecraft.stop();
    }

    public static List<String> time() {
        Minecraft minecraft = Minecraft.getInstance();
        BlockState material = Blocks.OAK_PLANKS.defaultBlockState();
        RandomSource random = RandomSource.create(42);
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "material %s, %d builds each after %d warm-up", material, RUNS, WARM_UP));
        BlockState up = AerospaceRegistry.AERO_PANEL.get().defaultBlockState();
        BlockState north = up.setValue(AeroPanelBlock.FACING, Direction.NORTH);
        for (BlockState state : List.of(up, north, north.setValue(AeroPanelBlock.ROLL, 1).setValue(AeroPanelBlock.MIRRORED, true))) {
            String frame = state.getValue(AeroPanelBlock.FACING) + " roll " + state.getValue(AeroPanelBlock.ROLL)
                    + (state.getValue(AeroPanelBlock.MIRRORED) ? " mirrored" : "");
            BakedModel model = minecraft.getBlockRenderer().getBlockModel(state);
            for (Map.Entry<String, AeroPanelShape> entry : AeroPanelTestShapes.BY_NAME.entrySet()) {
                int quads = 0;
                for (int n = 0; n < WARM_UP; n++) {
                    quads = build(model, state, material, entry.getValue(), random);
                }
                long start = System.nanoTime();
                for (int n = 0; n < RUNS; n++) {
                    build(model, state, material, entry.getValue(), random);
                }
                double micros = (System.nanoTime() - start) / 1000.0 / RUNS;
                lines.add(String.format(Locale.ROOT, "%s, %s: %d quads, %.1f us per build (%s)",
                        entry.getKey(), frame, quads, micros, model.getClass().getSimpleName()));
            }
        }
        return lines;
    }

    // One build as the chunk mesher asks for it. Fresh model data each time: Copycats+ caches by data identity.
    private static int build(BakedModel model, BlockState state, BlockState material, AeroPanelShape shape, RandomSource random) {
        ModelData data = ModelData.builder()
                .with(CopycatModelNeoForge.MATERIALS_PROPERTY, Map.of(CopycatModelCore.MATERIAL_KEY, material))
                .with(AeroPanelBlockEntity.SHAPE_PROPERTY, shape)
                .build();
        int quads = 0;
        for (RenderType type : model.getRenderTypes(state, random, data)) {
            quads += model.getQuads(state, null, random, data, type).size();
            for (Direction side : Direction.values()) {
                quads += model.getQuads(state, side, random, data, type).size();
            }
        }
        return quads;
    }
}
