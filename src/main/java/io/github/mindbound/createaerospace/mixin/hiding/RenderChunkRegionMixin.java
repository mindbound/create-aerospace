package io.github.mindbound.createaerospace.mixin.hiding;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** What the game's own meshes are made from: with Sodium those of crafts only. A hidden part isn't in them, so its block entity isn't drawn either. */
@Mixin(RenderChunkRegion.class)
abstract class RenderChunkRegionMixin {

    @Shadow
    @Final
    protected Level level;

    @ModifyReturnValue(method = "getBlockState", at = @At("RETURN"))
    private BlockState createAerospace$withoutHidden(BlockState state, BlockPos pos) {
        return HiddenPartsClient.drawn(level, pos.asLong(), state);
    }

    @ModifyReturnValue(method = "getBlockEntity", at = @At("RETURN"))
    private @Nullable BlockEntity createAerospace$withoutHidden(@Nullable BlockEntity be) {
        return HiddenPartsClient.drawn(level, be);
    }
}
