package io.github.mindbound.createaerospace.diagram;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.mindbound.createaerospace.wing.WingForces;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;

import java.util.List;

/** The wing design diagram as an item: used on a block face, it hangs there as a {@link WingDiagramEntity}. */
public class WingDiagramItem extends Item {

    public WingDiagramItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Direction face = context.getClickedFace();
        BlockPos pos = context.getClickedPos().relative(face);
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();
        if (player != null && !player.mayUseItemAt(pos, face, stack)) {
            return InteractionResult.FAIL;
        }
        Level level = context.getLevel();
        // on a floor or ceiling the sheet's top points away from whoever hangs it
        WingDiagramEntity diagram = new WingDiagramEntity(level, pos, face, context.getHorizontalDirection());
        if (!diagram.survives()) {
            return InteractionResult.CONSUME;
        }
        if (!level.isClientSide) {
            // what a dropped sheet held; the craft's flight and where it hangs now win
            CustomData held = stack.getOrDefault(DataComponents.ENTITY_DATA, CustomData.EMPTY);
            if (!held.isEmpty()) {
                EntityType.updateCustomEntityTag(level, player, diagram, held);
            }
            // a craft has one flight direction: a new diagram takes the one already set there
            List<WingDiagramEntity> peers = WingDiagramEntity.peers(level, pos);
            if (!peers.isEmpty()) {
                diagram.setTurns(peers.get(0).turns());
            } else if (Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel craft && WingForces.turnsFor(craft) instanceof Integer turns) {
                diagram.setTurns(turns);
            }
            diagram.playPlacementSound();
            level.gameEvent(player, GameEvent.ENTITY_PLACE, diagram.position());
            level.addFreshEntity(diagram);
            // once it counts among the craft's sheets, whose turns the surfaces are read with
            if (held.isEmpty()) {
                diagram.showSupport();
            } else {
                int[] was = held.copyTag().getIntArray("Support");
                diagram.moveFrom(was.length == 3 ? new BlockPos(was[0], was[1], was[2]) : pos.relative(face.getOpposite()));
            }
        }
        stack.consume(1, player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        if (stack.has(DataComponents.ENTITY_DATA)) {
            lines.add(Component.translatable("item.create_aerospace.wing_diagram.holds").withStyle(ChatFormatting.GRAY));
        }
    }
}
