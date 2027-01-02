package io.github.mindbound.createaerospace.mixin.hiding;

import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.fluids.pipes.StraightPipeBlockEntity;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Create: Pipes n Physics draws what runs in glass pipes by itself. */
@Pseudo
@Mixin(targets = "de.devin.pipesnphysics.client.render.PipeFluidRenderer", remap = false)
abstract class PipeFluidRendererMixin {

    @Inject(method = "renderCell", at = @At("HEAD"), cancellable = true)
    private static void createAerospace$notHidden(CallbackInfoReturnable<Boolean> drawn, @Local(argsOnly = true) StraightPipeBlockEntity pipe) {
        if (HiddenPartsClient.isHidden(pipe.getLevel(), pipe.getBlockPos())) {
            drawn.setReturnValue(false);
        }
    }
}
