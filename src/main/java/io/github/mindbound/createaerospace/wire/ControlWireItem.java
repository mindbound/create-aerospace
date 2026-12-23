package io.github.mindbound.createaerospace.wire;

import io.github.mindbound.createaerospace.AerospaceRegistry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** A control wire, laid part by part ({@link Wires#click}); sneaking, a click anywhere takes back the last part clicked. */
public final class ControlWireItem extends Item {

    public ControlWireItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        return context.getPlayer() == null ? InteractionResult.PASS : use(context.getLevel(), context.getPlayer(), context.getHand()).getResult();
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.isSecondaryUseActive() || !stack.has(AerospaceRegistry.LAYING)) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.isClientSide) {
            Wires.Laying laying = stack.get(AerospaceRegistry.LAYING);
            if (laying.spots().size() == 1) {
                stack.remove(AerospaceRegistry.LAYING);
            } else {
                stack.set(AerospaceRegistry.LAYING, new Wires.Laying(laying.dimension(), laying.spots().subList(0, laying.spots().size() - 1)));
            }
            Wires.tell(player, laying.spots().size() == 1 ? "forgotten" : "taken_back");
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }
}
