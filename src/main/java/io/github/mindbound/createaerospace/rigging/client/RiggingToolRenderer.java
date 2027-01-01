package io.github.mindbound.createaerospace.rigging.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueHandler;
import com.simibubi.create.foundation.item.render.CustomRenderedItemModel;
import com.simibubi.create.foundation.item.render.CustomRenderedItemModelRenderer;
import com.simibubi.create.foundation.item.render.PartialItemModelRenderer;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import io.github.mindbound.createaerospace.CreateAerospace;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** The Rigging Tool with its gear turning in the fork, in step with the one on Create's wrench: half a degree a tick, faster for a moment after a value was set. */
final class RiggingToolRenderer extends CustomRenderedItemModelRenderer {

    private static final PartialModel GEAR = PartialModel.of(CreateAerospace.id("item/rigging_tool/gear"));
    /** How far the gear's middle lies over the model's. */
    private static final float UP = 11 / 16F;

    @Override
    protected void render(ItemStack stack, CustomRenderedItemModel model, PartialItemModelRenderer renderer, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffer, int light, int overlay) {
        renderer.render(model.getOriginalModel(), light);
        pose.translate(0, UP, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(ScrollValueHandler.getScroll(AnimationTickHolder.getPartialTicks())));
        pose.translate(0, -UP, 0);
        renderer.render(GEAR.get(), light);
    }
}
