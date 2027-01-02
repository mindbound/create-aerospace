package io.github.mindbound.createaerospace.mixin.hiding;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Beside a hidden casing the next block's side shows, and it was lit by the dark inside of the casing. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {

    @ModifyReturnValue(method = "getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I", at = @At("RETURN"))
    private static int createAerospace$besideHidden(int light, BlockAndTintGetter level, BlockState state, BlockPos pos) {
        return HiddenPartsClient.light(light, pos);
    }
}
