package io.github.mindbound.createaerospace.mixin.hiding;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** What Sodium's meshes are made from: the ground's. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.world.LevelSlice", remap = false)
abstract class LevelSliceMixin {

    @Shadow
    @Final
    private ClientLevel level;

    @ModifyReturnValue(method = "getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
    private BlockState createAerospace$withoutHidden(BlockState state, int x, int y, int z) {
        return HiddenPartsClient.drawn(level, BlockPos.asLong(x, y, z), state);
    }

    @ModifyReturnValue(method = "getBlockEntity(III)Lnet/minecraft/world/level/block/entity/BlockEntity;", at = @At("RETURN"))
    private @Nullable BlockEntity createAerospace$withoutHidden(@Nullable BlockEntity be) {
        return HiddenPartsClient.drawn(level, be);
    }
}
