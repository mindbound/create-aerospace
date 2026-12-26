package io.github.mindbound.createaerospace.compat;

import dev.mccastle91.createcontrolling.compat.drivebysable.CableConsole;
import edn.lakeopossmc.drivebysable.cable.CableNetworkManager;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** The cockpit plate with Drive-By-Sable installed: its cables reach the parts of a block's first plate, as they do on Control Panels' own consoles. */
public final class CablePlateBlock extends PlateBlock implements CableConsole {

    private CablePlateBlock(Properties properties) {
        super(properties);
    }

    // not a constructor call where the block is registered: that would load this class, and with it the other mod's, also without it
    public static PlateBlock make() {
        return new CablePlateBlock(defaultProperties());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            CableNetworkManager.get(level).clearSourceSignals(level, pos);
        }
    }
}
