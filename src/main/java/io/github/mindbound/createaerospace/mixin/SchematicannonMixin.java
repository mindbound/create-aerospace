package io.github.mindbound.createaerospace.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity;
import io.github.mindbound.createaerospace.cell.CellBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A schematicannon leaves blocks that hold data alone. A body it prints lays its hull as soon as its frames stand, and the wing or the chest that is to go through that hull comes later. */
@Mixin(SchematicannonBlockEntity.class)
abstract class SchematicannonMixin {

    @WrapOperation(method = "shouldPlace", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;hasBlockEntity()Z"))
    private boolean createAerospace$hullsMakeRoom(BlockState there, Operation<Boolean> original, @Local(argsOnly = true, ordinal = 0) BlockState state) {
        return original.call(there) && (!CellBlock.isCell(there) || CellBlock.isCell(state));
    }
}
