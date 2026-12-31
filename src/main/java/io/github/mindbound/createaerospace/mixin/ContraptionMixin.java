package io.github.mindbound.createaerospace.mixin;

import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.cell.CellBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Queue;
import java.util.Set;

/** A body's hull goes along with its frames on Create's contraptions. Simulated has a list for such blocks, Create asks only whether two neighbors hold together, and the sides of a hull touch along edges. */
@Mixin(Contraption.class)
abstract class ContraptionMixin {

    @Shadow
    public BlockPos anchor;
    @Shadow
    protected Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks;

    @Inject(method = "moveBlock", at = @At("HEAD"))
    private void createAerospace$takeTheHullAlong(Level level, Direction forced, Queue<BlockPos> frontier, Set<BlockPos> visited, CallbackInfoReturnable<Boolean> result) {
        BlockPos pos = frontier.peek();
        if (pos != null) {
            CellBlock.along(level.getBlockState(pos), level, pos, visited).forEach(frontier::add); // Create's queue drops what it has already, but not with addAll
        }
    }

    /** The poles of a piston and the barrel of a cannon never go through the method above. */
    @Inject(method = "removeBlocksFromWorld", at = @At("HEAD"))
    private void createAerospace$taken(Level level, BlockPos offset, CallbackInfo ci) {
        if (level instanceof ServerLevel server) {
            blocks.keySet().forEach(p -> Hull.taken(server, p.offset(anchor).offset(offset)));
        }
    }

    @Inject(method = "addBlocksToWorld", at = @At("HEAD"))
    private void createAerospace$landing(Level level, StructureTransform transform, CallbackInfo ci) {
        if (level instanceof ServerLevel server) {
            Hull.landing(server, true);
        }
    }

    @Inject(method = "addBlocksToWorld", at = @At("RETURN"))
    private void createAerospace$landed(Level level, StructureTransform transform, CallbackInfo ci) {
        if (level instanceof ServerLevel server) {
            Hull.landing(server, false);
        }
    }
}
