package io.github.mindbound.createaerospace.cockpit;

import dev.mccastle91.createcontrolling.item.ConsoleBlockItem;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.util.McCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/** A cockpit plate: the first one of a block brings the block, the next ones go into it. */
public final class PlateItem extends ConsoleBlockItem {

    public PlateItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        BlockPlaceContext click = new BlockPlaceContext(context);
        PlateBlock.Place place = PlateBlock.at(click);
        if (place == null) {
            return InteractionResult.FAIL;
        }
        Level level = context.getLevel();
        if (context.getHand() == InteractionHand.OFF_HAND && (PlateBlock.hit(click) != null || level.getBlockEntity(place.pos()) instanceof PlateBlockEntity)) {
            return InteractionResult.FAIL; // the outline goes by the main hand
        }
        if (!(level.getBlockEntity(place.pos()) instanceof PlateBlockEntity plates)) {
            return super.useOn(context);
        }
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.FAIL;
        }
        ItemStack stack = context.getItemInHand();
        BlockPos pos = place.pos();
        if (place.covers()) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("create_aerospace.plate.covers"), true);
            }
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        // from here on as Control Panels adds a half console (PanelBlock.addPiece)
        if (EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, pos), click.getClickedFace())) {
            return InteractionResult.FAIL;
        }
        boolean noting = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            PanelBlockEntity plate = plates.addPiece(place.state());
            if (plate == null) {
                return InteractionResult.FAIL;
            }
            CompoundTag design = McCompat.blockEntityData(stack);
            if (design != null) {
                plate.loadDesign(design, level.registryAccess());
            }
            plate.markLayoutChanged();
            PanelBlock.refreshConnections(level, pos);
        } finally {
            level.captureBlockSnapshots = noting;
        }
        SoundType sound = place.state().getSoundType(level, pos, player);
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8F);
        level.gameEvent(player, GameEvent.BLOCK_PLACE, pos);
        stack.consume(1, player);
        return InteractionResult.CONSUME;
    }
}
