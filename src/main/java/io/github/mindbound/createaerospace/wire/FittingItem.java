package io.github.mindbound.createaerospace.wire;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemNameBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** A servo or a wire hook: put on a face at the tile under the click. The first one there brings the {@link FittingsBlock} with it. */
public final class FittingItem extends ItemNameBlockItem {

    private final boolean servo;

    public FittingItem(Block block, boolean servo, Properties properties) {
        super(block, properties);
        this.servo = servo;
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        InteractionResult result = super.place(context);
        if (result.consumesAction() && context.getLevel().getBlockEntity(context.getClickedPos()) instanceof FittingsBlockEntity f) {
            Vec3 in = context.getClickLocation().subtract(Vec3.atLowerCornerOf(context.getClickedPos()));
            put(f, FittingsBlockEntity.tileAt(f.axes(), in), context);
        }
        return result;
    }

    // A servo points up a wall, on a floor or a ceiling the way the player looks: its two sides then lie level, where dust and repeaters can stand.
    boolean put(FittingsBlockEntity f, int tile, UseOnContext context) {
        AeroPanelFrame.Axes axes = f.axes();
        Direction way = axes.facing().getAxis() != Direction.Axis.Y ? Direction.UP : context.getHorizontalDirection(); // as seen on its craft
        return servo ? f.addServo(tile, FittingsBlockEntity.turnOf(axes, way)) : f.addHook(tile);
    }
}
