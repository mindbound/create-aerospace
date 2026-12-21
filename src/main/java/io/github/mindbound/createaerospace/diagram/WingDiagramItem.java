package io.github.mindbound.createaerospace.diagram;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
            // a craft has one flight direction: a new diagram takes the one already set there
            List<WingDiagramEntity> peers = WingDiagramEntity.peers(level, pos);
            if (!peers.isEmpty()) {
                diagram.setTurns(peers.get(0).turns());
            }
            diagram.playPlacementSound();
            level.gameEvent(player, GameEvent.ENTITY_PLACE, diagram.position());
            level.addFreshEntity(diagram);
        }
        stack.consume(1, player);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
