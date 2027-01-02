package io.github.mindbound.createaerospace.mixin.hiding;

import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNodeConnection;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Electro Energetics' wires are no blocks: one goes with what it hangs on, at either end. Asked only where they are drawn. */
@Mixin(value = InWorldNodeConnection.class, remap = false)
abstract class InWorldNodeConnectionMixin {

    @Shadow
    public abstract InWorldNode node1();

    @Shadow
    public abstract InWorldNode node2();

    @ModifyReturnValue(method = "isFullyLoaded", at = @At("RETURN"))
    private boolean createAerospace$notHidden(boolean loaded, Level level) {
        return loaded && !HiddenPartsClient.isHidden(level, node1().sourcePos()) && !HiddenPartsClient.isHidden(level, node2().sourcePos());
    }
}
