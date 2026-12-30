package io.github.mindbound.createaerospace.cell;

import dev.ryanhcode.sable.util.BoundedBitVolume3i;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Station;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Bodies that are dry up to their skin. Other mods tell Sable the dry cells of a craft, whole ones only, but the skin of a hull runs through its cells: whoever stands at the wall of a wide
 * cabin would be in the water there.
 */
public final class DryHulls {

    private DryHulls() {}

    /**
     * One of them; all places are counted from the region's origin.
     *
     * @param room   its whole cells
     * @param inside whether a point lies within its skin
     */
    public record Dry(List<Station> body, Set<BlockPos> room, Predicate<Vector3d> inside) {}

    /** Those that a region of dry cells fills. A ship without a hull is asked only which of its block entities are cells: other mods make its region anew at every change aboard. */
    public static List<Dry> of(Level level, BlockPos origin, Set<BlockPos> dry) {
        List<Dry> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        BlockPos far = new BlockPos(dry.stream().mapToInt(BlockPos::getX).max().orElse(0), 0, dry.stream().mapToInt(BlockPos::getZ).max().orElse(0));
        for (CellBlockEntity c : Hull.around(level, origin, origin.offset(far))) {
            for (BlockPos o : CellBlock.owners(level, c.getBlockPos())) {
                if (!seen.contains(o) && level.getBlockEntity(o) instanceof AirframeBlockEntity frame) {
                    List<AirframeBlockEntity> frames = AirframeRow.body(frame);
                    Set<BlockPos> mine = new HashSet<>();
                    frames.forEach(f -> mine.add(f.getBlockPos()));
                    seen.addAll(mine);
                    List<Station> body = frames.stream().map(f -> new Station(f.getBlockPos().subtract(origin), Look.of(f))).toList();
                    Set<BlockPos> room = Hull.room(body);
                    if (body.stream().allMatch(s -> s.look().data().cover() != null) && isWhole(level, origin, room, dry, mine)) {
                        out.add(new Dry(body, room, Hull.inside(body)));
                    }
                }
            }
        }
        return out;
    }

    public static Set<BlockPos> cells(BoundedBitVolume3i volume) {
        BlockPos origin = volume.getMinBlockPos();
        Set<BlockPos> out = new HashSet<>();
        BlockPos.betweenClosed(origin, volume.getMaxBlockPos()).forEach(p -> {
            if (volume.getOccupied(p.getX(), p.getY(), p.getZ())) {
                out.add(p.subtract(origin));
            }
        });
        return out;
    }

    // As high as any of it is dry all of it has to be: behind a bulkhead, or a hatch in the floor, a part may be flooded. What is open over that has to be reached from it, or it is a room of its own
    // over a closed deck, and flooded. And nothing dry may go on through an open panel, which the skin would part from the room.
    private static boolean isWhole(Level level, BlockPos origin, Set<BlockPos> room, Set<BlockPos> dry, Set<BlockPos> mine) {
        Set<BlockPos> open = room.stream().filter(p -> !dry.contains(p) && level.getBlockState(p.offset(origin)).getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()).collect(Collectors.toSet());
        Deque<BlockPos> next = new ArrayDeque<>(room.stream().filter(dry::contains).toList());
        int top = next.stream().mapToInt(BlockPos::getY).max().orElse(Integer.MAX_VALUE);
        if (next.isEmpty() || open.stream().anyMatch(p -> p.getY() <= top)) {
            return false;
        }
        while (!next.isEmpty()) {
            Direction.stream().map(next.poll()::relative).filter(open::remove).forEach(next::add);
        }
        return open.isEmpty()
                && dry.stream().noneMatch(p -> !room.contains(p) && !isOf(level, p.offset(origin), mine) && Direction.stream().map(d -> p.relative(d).offset(origin)).anyMatch(n -> isOf(level, n, mine) && isOpen(level.getBlockState(n))));
    }

    /** Whether a cell holds skin of one of these frames. */
    public static boolean isOf(Level level, BlockPos pos, Set<BlockPos> frames) {
        return CellBlock.owners(level, pos).stream().anyMatch(frames::contains);
    }

    private static boolean isOpen(BlockState state) {
        return CellBlock.isCell(state) && state.getValue(CellBlock.DEPTH) == 0;
    }
}
