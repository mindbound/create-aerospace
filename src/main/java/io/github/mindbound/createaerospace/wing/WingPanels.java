package io.github.mindbound.createaerospace.wing;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    /**
     * On the ground: how much further across panels beyond the box are looked for, so a wing or fin the box cuts
     * (at a fuselage gap, a dihedral step, or a span longer than the box) is known to go on. Another craft's wing
     * parked in line within it counts too, as it does within the box.
     */
    public static final int BEYOND_REACH = 16;

    /** One panel: its position relative to the snapshot's origin, its grid's axes and its data (design and offsets). */
    public record Panel(BlockPos rel, AeroPanelFrame.Axes axes, AeroPanelData data) {}

    /**
     * What fills a cell next to a panel, in its plane, that holds no panel of the snapshot: as the edit service judges
     * a cell an edge may reach into ({@code AeroPanelEdits}): free (air, anything replaceable, outside the build
     * height, an empty part of a craft's plot), blocked, or a panel the snapshot leaves out (newer data, beyond its
     * reach), which no design may move points of: lying flat, or standing upright.
     */
    public enum Cell {
        FREE, BLOCKED, FOREIGN, FOREIGN_UPRIGHT;

        public boolean isPanel() {
            return this == FOREIGN || this == FOREIGN_UPRIGHT;
        }
    }

    /**
     * @param origin    the position every {@code rel} is relative to (plot coordinates on a craft run to millions, so
     *                  everything downstream works near zero)
     * @param craft     the craft's id, or null on the ground
     * @param keptData  panels left out because they hold data from a newer Aerospace
     * @param truncated true if there were more than {@link #PANEL_LIMIT} panels
     * @param cells     every cell next to a panel in its plane (edges and corners) that holds no panel of the
     *                  snapshot, by its position relative to the origin; a cell not listed counts as free; also
     *                  every panel left out: holding newer data, or on the ground beyond the box
     *                  (up to {@link #BEYOND_REACH} further across, one layer further up or down)
     * @param out       the panels whose flap is out
     * @param held      by a flap's first panel, what its servos pull with no signal ({@link Wires#away}), where that isn't 0
     */
    public record Snapshot(BlockPos origin, @Nullable java.util.UUID craft, List<Panel> panels, int keptData,
                           boolean truncated, Map<BlockPos, Cell> cells, Set<BlockPos> out, Map<BlockPos, Double> held) {
        public Snapshot(BlockPos origin, @Nullable java.util.UUID craft, List<Panel> panels, int keptData, boolean truncated, Map<BlockPos, Cell> cells) {
            this(origin, craft, panels, keptData, truncated, cells, Set.of(), Map.of());
        }

        public boolean onCraft() {
            return craft != null;
        }

        /** Whether the other is of the same panels, whatever servos hold: what a design is laid on is the same then. */
        public boolean isSameWing(@Nullable Snapshot o) {
            return o != null && new Snapshot(origin, craft, panels, keptData, truncated, cells, out, o.held).equals(o);
        }

        /** A snapshot made of panels alone (tests): no neighbours, nothing left out. */
        public static Snapshot of(List<Panel> panels) {
            return new Snapshot(BlockPos.ZERO, null, List.copyOf(panels), 0, false, Map.of());
        }

        public Cell cell(BlockPos rel) {
            return cells.getOrDefault(rel, Cell.FREE);
        }
    }

    /** The panels of the craft holding {@code at}, or on the ground those around it. */
    public static Snapshot gather(Level level, BlockPos at) {
        SubLevel craft = Sable.HELPER.getContaining(level, at);
        List<AeroPanelBlockEntity> found = new ArrayList<>();
        Map<BlockPos, Cell> beyond = new HashMap<>(); // panels left out, relative
        if (craft != null) {
            for (PlotChunkHolder holder : craft.getPlot().getLoadedChunks()) {
                LevelChunk chunk = holder.getChunk();
                if (chunk != null) {
                    collect(chunk, AeroPanelBlockEntity.class, found);
                }
            }
        } else {
            int far = GROUND_REACH + BEYOND_REACH;
            for (int cx = (at.getX() - far) >> 4; cx <= (at.getX() + far) >> 4; cx++) {
                for (int cz = (at.getZ() - far) >> 4; cz <= (at.getZ() + far) >> 4; cz++) {
                    if (level.hasChunk(cx, cz)) {
                        for (BlockEntity be : level.getChunk(cx, cz).getBlockEntities().values()) {
                            if (!(be instanceof AeroPanelBlockEntity panel) || be.isRemoved()) {
                                continue;
                            }
                            BlockPos p = be.getBlockPos();
                            if (isInGroundBox(at, p)) {
                                found.add(panel);
                            } else if (Math.abs(p.getX() - at.getX()) <= far && Math.abs(p.getZ() - at.getZ()) <= far
                                    && Math.abs(p.getY() - at.getY()) <= GROUND_HEIGHT + 1) {
                                beyond.put(p.subtract(at), foreign(be.getBlockState()));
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
        Set<BlockPos> out = new HashSet<>();
        int kept = 0;
        boolean truncated = false;
        for (AeroPanelBlockEntity be : found) {
            if (be.isRemoved()) {
                continue;
            }
            if (be.hasKeptData()) {
                kept++;
                beyond.put(be.getBlockPos().subtract(at), foreign(be.getBlockState()));
                continue;
            }
            if (panels.size() >= PANEL_LIMIT) {
                truncated = true;
                break;
            }
            panels.add(new Panel(be.getBlockPos().subtract(at), AeroPanelFrame.axes(be.getBlockState()), be.getData()));
            if (be.getBlockState().getValue(AeroPanelBlock.PART) == AeroPanelBlock.Part.OUT) {
                out.add(panels.getLast().rel());
            }
        }
        Map<BlockPos, Cell> cells = new HashMap<>(cells(level, at, panels));
        cells.putAll(beyond);
        Map<BlockPos, Double> held = new HashMap<>();
        Wires.net(level, found).forEach((flap, pulls) -> held.put(flap.subtract(at), Wires.away(level, pulls, true)));
        held.values().removeIf(h -> h == 0);
        return new Snapshot(at.immutable(), craft == null ? null : craft.getUniqueId(), List.copyOf(panels), kept, truncated,
                Map.copyOf(cells), Set.copyOf(out), Map.copyOf(held));
    }

    /** Every block entity of a kind (panels, whatever keeps wires) of the craft holding {@code at}, or on the ground those in the chunks within some 64 blocks of it. */
    public static <T> List<T> near(Level level, BlockPos at, Class<T> kind) {
        SubLevel craft = Sable.HELPER.getContaining(level, at);
        List<T> found = craft != null ? entities(craft, kind) : new ArrayList<>();
        for (int cx = (at.getX() >> 4) - 4; craft == null && cx <= (at.getX() >> 4) + 4; cx++) {
            for (int cz = (at.getZ() >> 4) - 4; cz <= (at.getZ() >> 4) + 4; cz++) {
                if (level.hasChunk(cx, cz)) {
                    collect(level.getChunk(cx, cz), kind, found);
                }
            }
        }
        return found;
    }

    static List<AeroPanelBlockEntity> entities(SubLevel craft) {
        return entities(craft, AeroPanelBlockEntity.class);
    }

    private static <T> List<T> entities(SubLevel craft, Class<T> kind) {
        List<T> found = new ArrayList<>();
        for (PlotChunkHolder holder : craft.getPlot().getLoadedChunks()) {
            if (holder.getChunk() != null) {
                collect(holder.getChunk(), kind, found);
            }
        }
        return found;
    }

    /** Every panel of a craft that this version can read, relative to {@code origin}: what its wings are made of. */
    static List<Panel> onCraft(SubLevel craft, BlockPos origin) {
        List<Panel> panels = new ArrayList<>();
        for (AeroPanelBlockEntity be : entities(craft)) {
            if (!be.isRemoved() && !be.hasKeptData()) {
                panels.add(new Panel(be.getBlockPos().subtract(origin), AeroPanelFrame.axes(be.getBlockState()), be.getData()));
            }
        }
        return panels;
    }

    private static Cell foreign(BlockState state) {
        return AeroPanelFrame.axes(state).facing().getAxis() == Direction.Axis.Y ? Cell.FOREIGN : Cell.FOREIGN_UPRIGHT;
    }

    // The cells round every panel in its plane that hold no panel of the snapshot.
    private static Map<BlockPos, Cell> cells(Level level, BlockPos at, List<Panel> panels) {
        Set<BlockPos> taken = new HashSet<>();
        for (Panel p : panels) {
            taken.add(p.rel());
        }
        Map<BlockPos, Cell> cells = new HashMap<>();
        for (Panel p : panels) {
            Direction.Axis facing = p.axes().facing().getAxis();
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    BlockPos rel = switch (facing) {
                        case X -> p.rel().offset(0, a, b);
                        case Y -> p.rel().offset(a, 0, b);
                        case Z -> p.rel().offset(a, b, 0);
                    };
                    if (!taken.contains(rel) && !cells.containsKey(rel)) {
                        cells.put(rel.immutable(), cell(level, rel.offset(at)));
                    }
                }
            }
        }
        return Map.copyOf(cells);
    }

    private static Cell cell(Level level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return Cell.FREE;
        }
        if (!level.isLoaded(pos)) {
            return AeroPanelSharing.isEmptyPlot(level, pos) ? Cell.FREE : Cell.BLOCKED;
        }
        BlockState state = level.getBlockState(pos);
        if (AeroPanelSharing.isPanel(state)) {
            return foreign(state);
        }
        return AeroPanelSharing.isFree(state) ? Cell.FREE : Cell.BLOCKED;
    }

    private static <T> void collect(LevelChunk chunk, Class<T> kind, List<T> out) {
        chunk.getBlockEntities().values().stream().filter(kind::isInstance).map(kind::cast).forEach(out::add);
    }

    /** True if {@code p} lies in the box a ground gather around {@code at} reads. */
    public static boolean isInGroundBox(BlockPos at, BlockPos p) {
        return Math.abs(p.getX() - at.getX()) <= GROUND_REACH && Math.abs(p.getZ() - at.getZ()) <= GROUND_REACH
                && Math.abs(p.getY() - at.getY()) <= GROUND_HEIGHT;
    }
}
