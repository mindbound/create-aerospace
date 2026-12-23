package io.github.mindbound.createaerospace.wing;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Dev tools for flaps (operators only), until hinges are set in the wing design diagram and wires turn them. Each works on the
 * block looked at, or on a position (a craft's blocks have theirs far out, in its plot):
 * <ul>
 *   <li>{@code /aerospace flap pick}: a corner of the flap to be, or a flap that is out;</li>
 *   <li>{@code /aerospace flap out <degrees>}: the panels from there to this one become a flap that turns so far each way;</li>
 *   <li>{@code /aerospace flap down} and {@code up}: the redstone signal here turns the picked flap;</li>
 *   <li>{@code /aerospace flap in}: the picked flap becomes part of the wing again.</li>
 * </ul>
 */
public final class WingFlapCommands {

    private WingFlapCommands() {}

    private static final Map<UUID, BlockPos> PICKED = new HashMap<>();
    private static final double REACH = 20;

    private interface At {
        @Nullable String run(CommandContext<CommandSourceStack> context, @Nullable BlockPos picked, BlockPos at);
    }

    public static LiteralArgumentBuilder<CommandSourceStack> flap() {
        return Commands.literal("flap")
                .then(at(Commands.literal("pick"), "Picked", (c, picked, at) -> null))
                .then(Commands.literal("out").then(at(Commands.argument("degrees", IntegerArgumentType.integer(1, 45)), "The flap is out",
                        (c, picked, at) -> picked == null ? "Pick its first corner before" : WingFlaps.putOut(c.getSource().getLevel(), picked, at,
                                IntegerArgumentType.getInteger(c, "degrees")))))
                .then(at(Commands.literal("down"), "A signal here turns the flap down", (c, picked, at) -> wire(c, picked, at, true)))
                .then(at(Commands.literal("up"), "A signal here turns the flap up", (c, picked, at) -> wire(c, picked, at, false)))
                .then(Commands.literal("in").executes(c -> {
                    BlockPos picked = PICKED.get(owner(c));
                    boolean in = picked != null && WingFlaps.bringIn(c.getSource().getLevel(), picked);
                    return tell(c, in ? null : "Pick the flap before", "The flap is in");
                }));
    }

    private static @Nullable String wire(CommandContext<CommandSourceStack> c, @Nullable BlockPos picked, BlockPos at, boolean down) {
        return picked == null ? "Pick the flap before" : WingFlaps.wire(c.getSource().getLevel(), picked, at, down);
    }

    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T at(T command, String done, At run) {
        return command.executes(c -> {
            Entity by = c.getSource().getEntityOrException();
            HitResult hit = by.pick(REACH, 1, false);
            return hit.getType() == HitResult.Type.BLOCK ? run(c, ((BlockHitResult) hit).getBlockPos(), done, run) : tell(c, "Look at a block", done);
        }).then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> run(c, BlockPosArgument.getLoadedBlockPos(c, "pos"), done, run)));
    }

    private static int run(CommandContext<CommandSourceStack> c, BlockPos hit, String done, At run) {
        BlockPos master = AeroPanelBlock.master(c.getSource().getLevel(), hit), at = master == null ? hit : master;
        String refusal = run.run(c, PICKED.get(owner(c)), at);
        if (refusal == null && c.getNodes().get(2).getNode().getName().equals("pick")) {
            PICKED.put(owner(c), at);
        }
        return tell(c, refusal, done + " (" + at.toShortString() + ")");
    }

    private static UUID owner(CommandContext<CommandSourceStack> c) {
        return c.getSource().getEntity() == null ? new UUID(0, 0) : c.getSource().getEntity().getUUID();
    }

    private static int tell(CommandContext<CommandSourceStack> c, @Nullable String refusal, String done) {
        if (refusal != null) {
            c.getSource().sendFailure(Component.literal(refusal));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal(done), false);
        return 1;
    }
}
