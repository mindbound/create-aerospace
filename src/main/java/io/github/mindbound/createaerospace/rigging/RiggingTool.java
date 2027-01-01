package io.github.mindbound.createaerospace.rigging;

import io.github.mindbound.createaerospace.AerospaceRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** The tool for shapes, skins and wires. In the main hand it does what its wheel says, which only the client knows; in the off hand it paints a skin with what the main hand holds. */
public final class RiggingTool extends Item {

    public RiggingTool(Properties properties) {
        super(properties);
    }

    public static boolean isTool(ItemStack stack) {
        return stack.is(AerospaceRegistry.RIGGING_TOOL);
    }

    /** Whether it is in either hand. */
    public static boolean isHeld(Player player) {
        return player.isHolding(RiggingTool::isTool);
    }

    /** What the hand without the tool holds; with it in neither or both the main one's. */
    public static ItemStack other(Player player) {
        return isTool(player.getMainHandItem()) && !isTool(player.getOffhandItem()) ? player.getOffhandItem() : player.getMainHandItem();
    }

    /** It breaks nothing by a stray click, also in creative. */
    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }
}
