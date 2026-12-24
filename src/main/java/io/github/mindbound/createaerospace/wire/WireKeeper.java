package io.github.mindbound.createaerospace.wire;

import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** A block entity that keeps the wires which begin at it: an aero panel with a wire bearing, or a spool. It keeps a wire's parts as steps along its own axes, so they go with it however it is turned. */
public interface WireKeeper {

    BlockPos getBlockPos();

    @Nullable
    Level getLevel();

    boolean isRemoved();

    AeroPanelFrame.Axes axes();

    /** The end that its wires begin at. */
    Wires.Spot spot();

    /** Whether there is anything to draw at it: a bearing, or a wire. */
    boolean keeps();

    List<Wires.Wire> wires();

    void setWires(List<Wires.Wire> wires);

    /** What it keeps has changed, or it has just come: who carries something over wires looks again, and a client draws it. */
    default void tellWires() {
        Level level = getLevel();
        if (level != null && !level.isClientSide) {
            Wires.changed();
        } else if (level != null && keeps()) {
            Wires.show(this);
        }
    }

    /** @param now null: it is taken off */
    default void replaceWire(Wires.Wire wire, Wires.@Nullable Wire now) {
        List<Wires.Wire> all = new ArrayList<>(wires());
        int k = all.indexOf(wire);
        if (now == null) {
            all.remove(k);
        } else {
            all.set(k, now);
        }
        setWires(all);
    }

    /** A part's place from steps along its axes, and back. */
    default Wires.Spot fromHere(Wires.Spot steps) {
        AeroPanelFrame.Axes axes = axes();
        BlockPos by = steps.pos();
        return new Wires.Spot(getBlockPos().relative(axes.u(), by.getX()).relative(axes.v(), by.getY()).relative(axes.facing(), by.getZ()), steps.part());
    }

    default Wires.Spot toHere(Wires.Spot spot) {
        AeroPanelFrame.Axes axes = axes();
        BlockPos by = spot.pos().subtract(getBlockPos());
        return new Wires.Spot(new BlockPos(along(by, axes.u()), along(by, axes.v()), along(by, axes.facing())), spot.part());
    }

    private static int along(BlockPos by, Direction way) {
        return by.getX() * way.getStepX() + by.getY() * way.getStepY() + by.getZ() * way.getStepZ();
    }
}
