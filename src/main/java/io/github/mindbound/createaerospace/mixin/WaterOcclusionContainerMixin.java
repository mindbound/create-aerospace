package io.github.mindbound.createaerospace.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.water_occlusion.WaterOcclusionContainer;
import dev.ryanhcode.sable.sublevel.water_occlusion.WaterOcclusionRegion;
import io.github.mindbound.createaerospace.cell.DryHulls;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Between the dry cells and the skin of a hull one is in the dry too: on the server, or one drowns there, and on the client, or water is drawn. */
@Mixin(value = WaterOcclusionContainer.class, remap = false)
abstract class WaterOcclusionContainerMixin {
    @Shadow
    @Final
    private Level level;
    @Shadow
    @Final
    protected Set<? extends WaterOcclusionRegion> regions;
    /** A region never changes: whoever keeps it makes another. */
    @Unique
    private final Map<WaterOcclusionRegion, List<DryHulls.Dry>> createAerospace$hulls = new WeakHashMap<>();

    @ModifyReturnValue(method = "isOccluded", at = @At("RETURN"))
    private boolean createAerospace$upToTheSkin(boolean dry, Vec3 at) {
        return dry || createAerospace$find(at) != null;
    }

    @ModifyReturnValue(method = "getOccludingRegion", at = @At("RETURN"))
    private WaterOcclusionRegion createAerospace$upToTheSkin(WaterOcclusionRegion region, Vec3 at) {
        return region != null ? region : createAerospace$find(at);
    }

    @Unique
    private @Nullable WaterOcclusionRegion createAerospace$find(Vec3 at) {
        for (WaterOcclusionRegion r : regions) {
            BlockPos origin = r.getVolume().getMinBlockPos();
            List<DryHulls.Dry> hulls = createAerospace$hulls.computeIfAbsent(r, k -> DryHulls.of(level, origin, DryHulls.cells(k.getVolume())));
            if (!hulls.isEmpty()) {
                SubLevel craft = Sable.HELPER.getContaining(level, origin);
                Vec3 p = craft == null ? at : craft.logicalPose().transformPositionInverse(at);
                Vector3d in = new Vector3d(p.x - origin.getX(), p.y - origin.getY(), p.z - origin.getZ());
                if (hulls.stream().anyMatch(h -> h.inside().test(in))) {
                    return r;
                }
            }
        }
        return null;
    }
}
