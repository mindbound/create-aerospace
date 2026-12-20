package io.github.mindbound.createaerospace.aeropanel;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Dev tool for the aero panel spike (operators only): {@code /aerospace panel shape <pos> <shape>} gives the panel
 * at a position one of the {@link AeroPanelTestShapes}. Goes away once panels can be shaped with the wrench.
 */
public final class AeroPanelCommands {

    private AeroPanelCommands() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("aerospace")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("panel")
                        .then(Commands.literal("shape")
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .then(Commands.argument("shape", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        AeroPanelTestShapes.BY_NAME.keySet(), builder))
                                                .executes(AeroPanelCommands::setShape))))));
    }

    private static int setShape(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
        String name = StringArgumentType.getString(context, "shape");
        AeroPanelShape shape = AeroPanelTestShapes.BY_NAME.get(name);
        if (shape == null) {
            context.getSource().sendFailure(Component.literal(
                    "No test shape " + name + "; one of " + String.join(", ", AeroPanelTestShapes.BY_NAME.keySet())));
            return 0;
        }
        if (!(context.getSource().getLevel().getBlockEntity(pos) instanceof AeroPanelBlockEntity panel)) {
            context.getSource().sendFailure(Component.literal("No aero panel at " + pos.toShortString()));
            return 0;
        }
        panel.setShape(shape);
        context.getSource().sendSuccess(() -> Component.literal("Aero panel at " + pos.toShortString() + ": " + name), true);
        return 1;
    }
}
