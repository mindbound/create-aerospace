package io.github.mindbound.createaerospace.airframe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.TickTask;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * A spacer or a frame. On the side of a row's spacer a frame changes places with it, and sneaking a spacer does so on the side of a frame: with air in the row, even for a
 * moment, a craft falls in two. Anywhere else they are put down as any block.
 */
public final class AirframeItem extends BlockItem {

    public AirframeItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        BlockState there = level.getBlockState(pos);
        if (player == null || !AirframeRow.isOfRow(there) || context.isSecondaryUseActive() == getBlock() instanceof AirframeBlock) {
            return super.useOn(context);
        }
        Direction look = context.getHorizontalDirection();
        Direction.Axis axis = AirframeRow.axis(level, pos, look.getAxis());
        if (there.is(getBlock()) && !AirframeRow.isFrame(there) || context.getClickedFace().getAxis() == axis) {
            return super.useOn(context); // on the row's end it goes on with the row
        }
        if (there.is(getBlock())) {
            return InteractionResult.FAIL; // the key still down after a swap: the next click would put a frame beside this one
        }
        if (!level.mayInteract(player, pos)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide) {
            List<ItemStack> back = Block.getDrops(there, (ServerLevel) level, pos, level.getBlockEntity(pos));
            BlockState now = getBlock() instanceof AirframeBlock b ? b.inRow(level, pos, look) : getBlock().defaultBlockState();
            level.setBlock(pos, now, Block.UPDATE_ALL);
            updateCustomBlockEntityTag(level, player, pos, context.getItemInHand()); // picked with its data in creative
            if (level.getBlockEntity(pos) instanceof AirframeBlockEntity f) {
                f.placed();
            }
            level.playSound(null, pos, now.getSoundType(level, pos, player).getPlaceSound(), SoundSource.BLOCKS, 1, 0.8F);
            context.getItemInHand().consume(1, player);
            if (!player.hasInfiniteMaterials()) {
                // once it stands: a claim's veto comes after this method, puts the block back and this item, but not that one
                level.getServer().tell(new TickTask(0, () -> {
                    if (level.getBlockState(pos).is(getBlock())) {
                        back.forEach(player.getInventory()::placeItemBackInInventory);
                    }
                }));
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
