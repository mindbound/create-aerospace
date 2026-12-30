package io.github.mindbound.createaerospace.mixin;

import io.github.mindbound.createaerospace.cell.CellBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rain falls through an open roof, and no picture hangs on an open door: a cell that is there for nobody isn't solid. The game has that as a property of a whole block only. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateMixin {

    @Inject(method = "calculateSolid", at = @At("HEAD"), cancellable = true)
    private void createAerospace$openCellsAreNot(CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof BlockState state && state.getBlock() instanceof CellBlock && state.getValue(CellBlock.DEPTH) == 0) {
            result.setReturnValue(false);
        }
    }
}
