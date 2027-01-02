package io.github.mindbound.createaerospace.compat;

import dev.moddew.roboleg.CableEntity;
import dev.moddew.roboleg.FluidHoseEntity;
import dev.moddew.roboleg.HoseClampEntity;
import dev.moddew.roboleg.ItemHoseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/** Create: Step Up's hoses and cables, which go from clamp to clamp, each length of them drawn by the one it was pulled from. Loaded only with that mod. */
public final class StepUpHoses {

    private StepUpHoses() {}

    /** Adds the next ones along the line. */
    public static void add(BlockEntity node, List<BlockPos> out) {
        int ports = node instanceof HoseClampEntity clamp ? clamp.portCount() : node instanceof CableEntity cable ? cable.portCount() : 1;
        for (int port = 0; port < ports; port++) {
            Object next = node instanceof HoseClampEntity clamp ? clamp.partnerNode(port) : node instanceof FluidHoseEntity hose ? hose.partnerNode(port)
                    : node instanceof ItemHoseEntity hose ? hose.partnerNode(port) : node instanceof CableEntity cable ? cable.partner(port) : null;
            if (next instanceof BlockEntity other) {
                out.add(other.getBlockPos());
            }
        }
    }
}
