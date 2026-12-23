package io.github.mindbound.createaerospace.aeropanel;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.mindbound.createaerospace.wing.WingFlapCommands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.UUID;

/**
 * Dev tools for aero panels (operators only), so shaping can be tried and tested without the wrench:
 * <ul>
 *   <li>{@code /aerospace panel shape <pos> <shape>}: one of the {@link AeroPanelTestShapes} as the design, hand
 *       edits cleared;</li>
 *   <li>{@code /aerospace panel height <pos> <i> <j> upper|lower|both <blocks>}: a point's shown height (both: the
 *       upper one, the lower moving with it);</li>
 *   <li>{@code /aerospace panel edge <pos> <i> <j> u|v <blocks>}: an edge point's in-plane offset;</li>
 *   <li>{@code /aerospace panel clear <pos>} and {@code cleargroup <pos>}: hand edits off one panel or its group;</li>
 *   <li>{@code /aerospace panel undo} and {@code redo}: the source's edit history ({@link AeroPanelHistory});</li>
 *   <li>{@code /aerospace panel check <pos>}: whether the group's shared points agree.</li>
 * </ul>
 * Edits go through {@link AeroPanelEdits}, as the wrench's do.
 */
public final class AeroPanelCommands {

    private AeroPanelCommands() {}

    private static final List<String> SURFACES = List.of("upper", "lower", "both");
    private static final List<String> AXES = List.of("u", "v");

    public static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> panel = Commands.literal("panel")
                .then(Commands.literal("shape").then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .then(Commands.argument("shape", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(AeroPanelTestShapes.BY_NAME.keySet(), b))
                                .executes(AeroPanelCommands::setShape))))
                .then(Commands.literal("height").then(point(Commands.argument("surface", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(SURFACES, b))
                        .then(Commands.argument("blocks", DoubleArgumentType.doubleArg(-2, 2))
                                .executes(AeroPanelCommands::setHeight)))))
                .then(Commands.literal("edge").then(point(Commands.argument("axis", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(AXES, b))
                        .then(Commands.argument("blocks", DoubleArgumentType.doubleArg(-2, 2))
                                .executes(AeroPanelCommands::setEdge)))))
                .then(Commands.literal("clear").then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(c -> edit(c, new AeroPanelEdits.ClearPanel(BlockPosArgument.getLoadedBlockPos(c, "pos"))))))
                .then(Commands.literal("cleargroup").then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(c -> edit(c, new AeroPanelEdits.ClearGroup(BlockPosArgument.getLoadedBlockPos(c, "pos"))))))
                .then(Commands.literal("undo").executes(c -> undo(c, false)))
                .then(Commands.literal("redo").executes(c -> undo(c, true)))
                .then(Commands.literal("check").then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(AeroPanelCommands::check)));
        event.getDispatcher().register(Commands.literal("aerospace").requires(source -> source.hasPermission(2)).then(panel).then(WingFlapCommands.flap()));
    }

    /** {@code <pos> <i> <j>} followed by {@code tail}. */
    private static ArgumentBuilder<CommandSourceStack, ?> point(ArgumentBuilder<CommandSourceStack, ?> tail) {
        return Commands.argument("pos", BlockPosArgument.blockPos())
                .then(Commands.argument("i", IntegerArgumentType.integer(0, AeroPanelShape.CELLS))
                        .then(Commands.argument("j", IntegerArgumentType.integer(0, AeroPanelShape.CELLS)).then(tail)));
    }

    private static UUID historyOwner(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer player ? player.getUUID() : AeroPanelHistory.CONSOLE;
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
        return edit(context, new AeroPanelEdits.SetDesign(pos, AeroPanelLayer.heightsOf(shape)));
    }

    private static int setHeight(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String surface = StringArgumentType.getString(context, "surface");
        if (!SURFACES.contains(surface)) {
            context.getSource().sendFailure(Component.literal("Surface is one of " + String.join(", ", SURFACES)));
            return 0;
        }
        return edit(context, new AeroPanelEdits.SetHeight(BlockPosArgument.getLoadedBlockPos(context, "pos"),
                IntegerArgumentType.getInteger(context, "i"), IntegerArgumentType.getInteger(context, "j"),
                surface.equals("lower") ? AeroPanelEdits.Surface.LOWER : AeroPanelEdits.Surface.UPPER,
                surface.equals("both"), DoubleArgumentType.getDouble(context, "blocks")));
    }

    private static int setEdge(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String axis = StringArgumentType.getString(context, "axis");
        if (!AXES.contains(axis)) {
            context.getSource().sendFailure(Component.literal("Axis is u or v"));
            return 0;
        }
        return edit(context, new AeroPanelEdits.SetEdge(BlockPosArgument.getLoadedBlockPos(context, "pos"),
                IntegerArgumentType.getInteger(context, "i"), IntegerArgumentType.getInteger(context, "j"),
                axis.equals("u") ? AeroPanelEdits.EdgeAxis.U : AeroPanelEdits.EdgeAxis.V,
                DoubleArgumentType.getDouble(context, "blocks")));
    }

    private static int edit(CommandContext<CommandSourceStack> context, AeroPanelEdits.Op op) {
        CommandSourceStack source = context.getSource();
        AeroPanelEdits.Result result = AeroPanelEdits.apply(source.getLevel(), List.of(op));
        AeroPanelHistory.of(historyOwner(source)).record(source.getLevel().dimension(), AeroPanelHistory.NO_STROKE, result.changes());
        if (!result.refused().isEmpty()) {
            source.sendFailure(Component.literal("Refused: " + String.join("; ", result.refused())));
            return 0;
        }
        String held = result.clamped() > 0 ? ", held to a limit" : "";
        source.sendSuccess(() -> Component.literal("Aero panel edit at " + op.pos().toShortString() + ": "
                + result.changes().size() + " panels changed" + held), true);
        return result.changes().size();
    }

    private static int undo(CommandContext<CommandSourceStack> context, boolean redo) {
        CommandSourceStack source = context.getSource();
        AeroPanelHistory history = AeroPanelHistory.of(historyOwner(source));
        AeroPanelHistory.Outcome outcome = redo ? history.redo(source.getServer()) : history.undo(source.getServer());
        source.sendSuccess(() -> Component.literal(outcome.describe(redo)), false);
        return outcome.restored();
    }

    private static int check(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
        List<BlockPos> group = AeroPanelSharing.group(source.getLevel(), pos, AeroPanelSharing.GROUP_LIMIT);
        if (group.isEmpty()) {
            source.sendFailure(Component.literal("No aero panel at " + pos.toShortString()));
            return 0;
        }
        List<AeroPanelSharing.Mismatch> mismatches = AeroPanelSharing.mismatches(source.getLevel(), group);
        source.sendSuccess(() -> Component.literal(group.size() + " panels; "
                + (mismatches.isEmpty() ? "every shared point agrees" : mismatches.size() + " shared points disagree, first "
                + mismatches.getFirst())), false);
        return mismatches.size();
    }
}
