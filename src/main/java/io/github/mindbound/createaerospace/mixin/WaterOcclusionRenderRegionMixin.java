package io.github.mindbound.createaerospace.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.ryanhcode.sable.render.region.SimpleCulledRenderRegion;
import dev.ryanhcode.sable.render.region.SimpleCulledRenderRegionBuilder;
import dev.ryanhcode.sable.render.water_occlusion.WaterOcclusionRenderRegion;
import io.github.mindbound.createaerospace.cell.client.DryRoom;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A dry room ends at the skin of a hull, not at the next block. */
@Mixin(value = WaterOcclusionRenderRegion.class, remap = false)
abstract class WaterOcclusionRenderRegionMixin {

    @ModifyReturnValue(method = "createMeshBuilder", at = @At("RETURN"))
    private SimpleCulledRenderRegionBuilder createAerospace$alongTheSkin(SimpleCulledRenderRegionBuilder cells, int gridSize) {
        return new DryRoom(gridSize, BlockPos.containing(((SimpleCulledRenderRegion) (Object) this).getOrigin()));
    }
}
