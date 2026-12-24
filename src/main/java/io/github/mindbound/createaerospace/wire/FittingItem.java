package io.github.mindbound.createaerospace.wire;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemNameBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A hook or a device: put on a face at the tile under the click. The first one there brings the {@link FittingsBlock} with it. */
public final class FittingItem extends ItemNameBlockItem {

    private final FittingsBlockEntity.@Nullable Device device;

    /** @param device null: a hook */
    public FittingItem(Block block, FittingsBlockEntity.@Nullable Device device, Properties properties) {
        super(block, properties);
        this.device = device;
    }

    /** A stick and pedals stand on a floor only. */
    private boolean mayBeOn(Direction face) {
        return device == null || device == FittingsBlockEntity.Device.SERVO || face == Direction.UP;
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        if (!mayBeOn(context.getClickedFace())) {
            tell(context, "floor");
            return InteractionResult.FAIL;
        }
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
        if (mayBeOn(axes.facing()) && (device == null ? f.addHook(tile)
                : Wires.placed(context.getLevel(), f.getBlockPos(), device, () -> f.add(device, tile, FittingsBlockEntity.turnOf(axes, way))))) {
            return true;
        }
        tell(context, !mayBeOn(axes.facing()) ? "floor" : device != null && f.has(device) ? "one" : "no_room");
        return false;
    }

    private static void tell(UseOnContext context, String what) {
        if (context.getPlayer() instanceof Player player && !context.getLevel().isClientSide) {
            player.displayClientMessage(Component.translatable("create_aerospace.fittings." + what), true);
        }
    }
}
