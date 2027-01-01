package io.github.mindbound.createaerospace.airframe;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.Comparator;
import java.util.List;

/**
 * Closes hoops with a skin: used on a body's row it covers all its bare frames, the nearest first, one cover each; sneaking the nearest one only. With none left it closes the
 * holes in the skin, and isn't used up.
 */
public final class AirframeCoverItem extends Item {

    public AirframeCoverItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!AirframeRow.isOfRow(level.getBlockState(pos))) {
            if (context.getPlayer() instanceof ServerPlayer player) {
                tell(player, "where");
            }
            return InteractionResult.FAIL; // not on to the other hand: its wrench would turn the block, or take it out
        }
        if (level.isClientSide || !(context.getPlayer() instanceof ServerPlayer player)) {
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        AirframeBlockEntity first = AirframeRow.at(level, pos);
        if (first == null) {
            tell(player, "none");
            return InteractionResult.FAIL;
        }
        List<AirframeBlockEntity> body = AirframeRow.body(first);
        List<AirframeBlockEntity> bare = body.stream().filter(f -> f.getData().cover() == null && !f.hasKeptData() && level.mayInteract(player, f.getBlockPos()))
                .sorted(Comparator.comparingDouble(f -> f.getBlockPos().distSqr(pos))).toList();
        int put = Math.min(bare.size(), context.isSecondaryUseActive() ? 1 : player.hasInfiniteMaterials() ? Integer.MAX_VALUE : context.getItemInHand().getCount());
        boolean may = body.stream().allMatch(f -> level.mayInteract(player, f.getBlockPos()));
        if (put == 0) {
            if (may && Hull.mend(player.serverLevel(), body)) {
                level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 1, 1);
                tell(player, "mended");
                return InteractionResult.SUCCESS;
            }
            tell(player, "already");
            return InteractionResult.FAIL;
        }
        bare.subList(0, put).forEach(AirframeBlockEntity::cover);
        if (first.isWalled()) {
            if (may) {
                Hull.mend(player.serverLevel(), body); // a frame that was shot away needs a cover: all other holes close, too
            }
            Hull.lay(player.serverLevel(), body); // now, or the skin would show some ticks later
        }
        context.getItemInHand().consume(put, player);
        level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 1, 1);
        if (put < bare.size()) {
            tell(player, "more", bare.size() - put);
        } else {
            tell(player, first.isWalled() ? "done.solid" : "done", Component.keybind("key.create_aerospace.rigging_wheel"));
        }
        return InteractionResult.SUCCESS;
    }

    private static void tell(ServerPlayer player, String key, Object... with) {
        player.displayClientMessage(Component.translatable("create_aerospace.airframe.cover." + key, with), true);
    }
}
