package io.github.mindbound.createaerospace.wing;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The aero panels that make up a craft's lifting surfaces, copied out of the level so the aerodynamics can be built on
 * another thread: on a Sable craft every panel on its plot, on the ground every panel in a box around a point (wing
 * halves across a fuselage and a tail joined only by the fuselage count too). Gather on the level's own thread.
 */
public final class WingPanels {

    private WingPanels() {}

    /** At most this many panels; a bigger craft is cut short (and flagged). */
    public static final int PANEL_LIMIT = 1024;
    /** On the ground: how far across and up or down from the point panels count. */
    public static final int GROUND_REACH = 16, GROUND_HEIGHT = 8;

    /** One panel: its position relative to the snapshot's origin, its grid's axes and its data (design and offsets). */
    public record Panel(BlockPos rel, AeroPanelFrame.Axes axes, AeroPanelData data) {}

    /**
     * @param origin    the position every {@code rel} is relative to (plot coordinates on a craft run to millions, so
     *                  everything downstream works near zero)
     * @param craft     the craft's id, or null on the ground
     * @param keptData  panels left out because they hold data from a newer Aerospace
     * @param truncated true if there were more than {@link #PANEL_LIMIT} panels
     */
    public record Snapshot(BlockPos origin, @Nullable java.util.UUID craft, List<Panel> panels, int keptData,
                           boolean truncated) {
        public boolean onCraft() {
            return craft != null;
        }
    }

    /** The panels of the craft holding {@code at}, or on the ground those around it. */
    public static Snapshot gather(Level level, BlockPos at) {
        SubLevel craft = Sable.HELPER.getContaining(level, at);
        List<AeroPanelBlockEntity> found = new ArrayList<>();
        if (craft != null) {
            for (PlotChunkHolder holder : craft.getPlot().getLoadedChunks()) {
                LevelChunk chunk = holder.getChunk();
                if (chunk != null) {
                    collect(chunk, found);
                }
            }
        } else {
            for (int cx = (at.getX() - GROUND_REACH) >> 4; cx <= (at.getX() + GROUND_REACH) >> 4; cx++) {
                for (int cz = (at.getZ() - GROUND_REACH) >> 4; cz <= (at.getZ() + GROUND_REACH) >> 4; cz++) {
                    if (level.hasChunk(cx, cz)) {
                        for (BlockEntity be : level.getChunk(cx, cz).getBlockEntities().values()) {
                            if (be instanceof AeroPanelBlockEntity panel && isInGroundBox(at, be.getBlockPos())) {
                                found.add(panel);
                            }
                        }
                    }
                }
            }
        }
        // nearest first, so a craft cut short keeps what lies around the point; ties in a fixed order
        found.sort(Comparator.<AeroPanelBlockEntity>comparingLong(be -> be.getBlockPos().distManhattan(at))
                .thenComparingLong(be -> be.getBlockPos().asLong()));
        List<Panel> panels = new ArrayList<>();
        int kept = 0;
        boolean truncated = false;
        for (AeroPanelBlockEntity be : found) {
            if (be.isRemoved()) {
                continue;
            }
            if (be.hasKeptData()) {
                kept++;
                continue;
            }
            if (panels.size() >= PANEL_LIMIT) {
                truncated = true;
                break;
            }
            panels.add(new Panel(be.getBlockPos().subtract(at), AeroPanelFrame.axes(be.getBlockState()), be.getData()));
        }
        return new Snapshot(at.immutable(), craft == null ? null : craft.getUniqueId(), List.copyOf(panels), kept, truncated);
    }

    private static void collect(LevelChunk chunk, List<AeroPanelBlockEntity> out) {
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            if (be instanceof AeroPanelBlockEntity panel) {
                out.add(panel);
            }
        }
    }

    /** True if {@code p} lies in the box a ground gather around {@code at} reads. */
    public static boolean isInGroundBox(BlockPos at, BlockPos p) {
        return Math.abs(p.getX() - at.getX()) <= GROUND_REACH && Math.abs(p.getZ() - at.getZ()) <= GROUND_REACH
                && Math.abs(p.getY() - at.getY()) <= GROUND_HEIGHT;
    }
}
