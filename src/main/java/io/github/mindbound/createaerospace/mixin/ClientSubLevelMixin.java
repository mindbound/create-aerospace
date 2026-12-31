package io.github.mindbound.createaerospace.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sable takes a craft's daylight halfway up its box. The cells of a torn hull that are there for nobody have no collider and sink into the ground with a wreck,
 * and where the middle of its box lies under the ground, too, the wreck was black: then it is what comes in from above that counts.
 */
@Mixin(value = ClientSubLevel.class, remap = false)
abstract class ClientSubLevelMixin {

    @ModifyReturnValue(method = "computeSubLevelSkyLight", at = @At("RETURN"))
    private int createAerospace$fromAbove(int light) {
        ClientSubLevel craft = (ClientSubLevel) (Object) this;
        BoundingBox3dc box = craft.boundingBox();
        return light > 0 ? light : craft.getLevel().getBrightness(LightLayer.SKY, BlockPos.containing((box.minX() + box.maxX()) / 2, box.maxY(), (box.minZ() + box.maxZ()) / 2));
    }
}
