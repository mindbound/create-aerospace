package io.github.mindbound.createaerospace.mixin;

import dev.mccastle91.createcontrolling.panel.PanelBlock;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Whenever a block of several consoles is loaded, synced or turned, Control Panels turns the others with the first one and then puts them on its side of the block. Our plates keep theirs.
 * Required: without it a cockpit's plates would all lie on the floor and be saved so. To go once https://github.com/mccastle91/create-control-panels/issues/25 is in.
 */
@Mixin(PanelBlock.class)
abstract class PanelBlockMixin {

    @Inject(method = "carried", at = @At("HEAD"), cancellable = true)
    private static void createAerospace$platesKeepTheirSide(BlockState piece, BlockState before, BlockState after, CallbackInfoReturnable<BlockState> result) {
        if (!(after.getBlock() instanceof PlateBlock plate)) {
            return;
        }
        if (before.getValue(PanelBlock.MIRRORED) != after.getValue(PanelBlock.MIRRORED)) {
            piece = piece.mirror(Mirror.LEFT_RIGHT);
            before = before.mirror(Mirror.LEFT_RIGHT);
        }
        for (Rotation turn : Rotation.values()) {
            if (turn.rotate(before.getValue(PanelBlock.FACING)) == after.getValue(PanelBlock.FACING)) {
                piece = plate.rotate(piece, turn);
            }
        }
        result.setReturnValue(piece);
    }
}
