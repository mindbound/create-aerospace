package io.github.mindbound.createaerospace.rigging;

import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.foundation.blockEntity.IMultiBlockEntityContainer;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dev.simulated_team.simulated.content.blocks.rope.RopeStrandHolderBehavior;
import dev.simulated_team.simulated.content.blocks.rope.strand.server.RopeAttachmentPoint;
import dev.simulated_team.simulated.content.blocks.spring.SpringBlockEntity;
import io.github.mindbound.createaerospace.compat.StepUpHoses;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Which blocks are one thing to whoever looks at them, and are hidden together: a door, a tank, a belt, and the ends of a hose or a rope, as only one of them draws it, which one being the other
 * mod's own business. Of the mods it doesn't know each end is clicked by itself. On the server, which alone knows all of them.
 */
public final class Partners {

    private Partners() {}

    /** That block and all that go with it, as far as they are loaded. */
    public static Set<BlockPos> of(Level level, BlockPos first) {
        Set<BlockPos> all = new LinkedHashSet<>(List.of(first));
        Deque<BlockPos> next = new ArrayDeque<>(all);
        while (!next.isEmpty()) {
            for (BlockPos pos : beside(level, next.poll())) {
                if (level.isLoaded(pos) && all.add(pos)) {
                    next.add(pos);
                }
            }
        }
        return all;
    }

    private static List<BlockPos> beside(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockEntity be = level.getBlockEntity(pos);
        List<BlockPos> out = new ArrayList<>();
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            BlockPos half = pos.relative(state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? Direction.UP : Direction.DOWN);
            if (level.getBlockState(half).is(state.getBlock())) {
                out.add(half);
            }
        }
        if (state.getBlock() instanceof BedBlock) {
            out.add(pos.relative(BedBlock.getConnectedDirection(state)));
        }
        if (be instanceof IMultiBlockEntityContainer part) {
            Stream.of(Direction.values()).map(pos::relative).filter(p -> level.getBlockEntity(p) instanceof IMultiBlockEntityContainer other && Objects.equals(other.getController(), part.getController())).forEach(out::add);
        }
        if (be instanceof BeltBlockEntity belt) {
            out.addAll(BeltBlock.getBeltChain(level, belt.getController()));
        }
        if (be instanceof SpringBlockEntity spring && spring.getPairedSpring() instanceof SpringBlockEntity other) {
            out.add(other.getBlockPos());
        }
        if (BlockEntityBehaviour.get(be, RopeStrandHolderBehavior.TYPE) instanceof RopeStrandHolderBehavior rope && rope.getAttachedStrand() != null) {
            Stream.of(RopeAttachmentPoint.values()).map(rope.getAttachedStrand()::getAttachment).filter(Objects::nonNull).forEach(a -> out.add(a.blockAttachment()));
        }
        String mod = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace();
        try {
            if (be != null && mod.equals("roboleg")) {
                StepUpHoses.add(be, out);
            } else if (be != null && mod.equals("vsfluidlink") && be.getClass().getMethod("getTargetPos").invoke(be) instanceof BlockPos other) { // VS Sable Hose Connectors: eight of them, with nothing in common but this
                out.add(other);
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            // that mod has changed: each end goes by itself
        }
        return out;
    }
}
