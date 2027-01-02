package io.github.mindbound.createaerospace.mixin.hiding;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.engine_room.flywheel.impl.visualization.storage.BlockEntityStorage;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Flywheel draws shafts, cogs and much else apart from the meshes. */
@Mixin(value = BlockEntityStorage.class, remap = false)
abstract class BlockEntityStorageMixin {

    @ModifyReturnValue(method = "willAccept(Lnet/minecraft/world/level/block/entity/BlockEntity;)Z", at = @At("RETURN"))
    private boolean createAerospace$notHidden(boolean accepts, BlockEntity be) {
        return accepts && !HiddenPartsClient.isHidden(be.getLevel(), be.getBlockPos());
    }
}
