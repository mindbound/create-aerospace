package io.github.mindbound.createaerospace.wire;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Which spools of a level are wired to which. Create asks this and nothing else about them, so a link counts for both of its ends or for neither: with one end's word changed
 * before the other's, the two would be driven against each other for a moment, and Create breaks a block then.
 */
final class SpoolNet {

    private static final Map<Level, SpoolNet> NETS = Collections.synchronizedMap(new WeakHashMap<>());

    private final Set<SpoolBlockEntity> spools = Collections.newSetFromMap(new WeakHashMap<>()); // strong ones would hold the level
    private Map<BlockPos, Map<BlockPos, Integer>> links = Map.of();
    /** Parts of its wires in chunks that aren't loaded: they count as there until those are. */
    private final Set<BlockPos> unseen = new HashSet<>();
    private int stamp = -1;
    private long looked = -1; // the time of the last look

    static void add(SpoolBlockEntity spool, ServerLevel level) {
        NETS.computeIfAbsent(level, l -> new SpoolNet()).spools.add(spool);
    }

    /** The spools wired to the one there, and how fast each turns for its speed: 1 or -1. */
    static Map<BlockPos, Integer> links(@Nullable Level level, BlockPos spool) {
        SpoolNet net = NETS.get(level);
        return net == null ? Map.of() : net.links.getOrDefault(spool, Map.of());
    }

    /**
     * Brings the links up to date; whatever turned over one that is gone lets go. Once a tick, with the first spool that ticks: all that came together in the last one are looked at
     * together, or one of them would be joined, with the speed it was saved with, before the one that turned it is asked.
     */
    static void update(ServerLevel level) {
        SpoolNet net = NETS.get(level);
        if (net == null || net.looked == level.getGameTime()) {
            return;
        }
        net.looked = level.getGameTime();
        if (net.stamp != Wires.stamp() || net.unseen.stream().anyMatch(level::isLoaded)) {
            net.stamp = Wires.stamp(); // first: a block that breaks or loads on the way moves it again
            net.relink(level);
        }
    }

    private void relink(ServerLevel level) {
        List<SpoolBlockEntity> here = spools.stream().filter(SpoolBlockEntity::isSettled).toList(); // looking at the wires can load others
        Map<BlockPos, Map<BlockPos, Integer>> before = links, now = new HashMap<>(), both = new HashMap<>();
        unseen.clear();
        for (SpoolBlockEntity s : here) {
            for (Wires.Wire w : s.wires()) {
                BlockPos a = s.getBlockPos(), b = s.fromHere(w.end()).pos();
                if (w.end().part() != Wires.SPOOL || Wires.isCut(level, s, w)) {
                    continue;
                }
                Wires.spots(s, w).stream().map(Wires.Spot::pos).filter(p -> !level.isLoaded(p)).forEach(unseen::add);
                if (level.isLoaded(b) && level.getBlockEntity(b) instanceof SpoolBlockEntity far && far.isSettled()) {
                    Direction af = s.axes().facing(), bf = far.axes().facing(); // Create counts speeds about the positive direction of an axis
                    link(now, a, b, (Wires.alike(af, bf, w.away()) ? 1 : -1) * af.getAxisDirection().getStep() * bf.getAxisDirection().getStep());
                }
            }
        }
        now.forEach((a, ends) -> ends.forEach((b, ratio) -> {
            if (ratio.equals(before.getOrDefault(a, Map.of()).get(b))) {
                link(both, a, b, ratio);
            }
        }));
        for (SpoolBlockEntity s : here) { // what turns it over a wire already, though the two have only just come back
            if (s.source != null && now.getOrDefault(s.getBlockPos(), Map.of()).get(s.source) instanceof Integer ratio && !isLetGo(level, s, now)) {
                link(both, s.getBlockPos(), s.source, ratio);
            }
        }
        links = both; // no speed spreads over what comes or goes while the others let go
        boolean again = false;
        for (SpoolBlockEntity s : here) {
            if (isLetGo(level, s, now)) {
                s.letGo(s.getTheoreticalSpeed());
                again = true;
            }
        }
        if (again) { // the rest a tick later, as Create's gearshift does: an engine that was let go starts again first, or it would be turned backward by what is new
            stamp = -1;
            return;
        }
        links = now;
        for (SpoolBlockEntity s : here) {
            if (!Objects.equals(before.get(s.getBlockPos()), now.get(s.getBlockPos()))) {
                s.updateSpeed = true;
            }
        }
    }

    private static void link(Map<BlockPos, Map<BlockPos, Integer>> links, BlockPos a, BlockPos b, int ratio) {
        links.computeIfAbsent(a, k -> new HashMap<>()).put(b, ratio);
        links.computeIfAbsent(b, k -> new HashMap<>()).put(a, ratio);
    }

    // Whether what turns it isn't joined to it, or not in the way it turns: a wire is gone or was crossed, or the engine is another or turns otherwise since one of them was out of the loaded
    // range. Create sees to what is on its shaft, and leaves alone what it can't see.
    private static boolean isLetGo(ServerLevel level, SpoolBlockEntity s, Map<BlockPos, Map<BlockPos, Integer>> now) {
        BlockPos from = s.source, at = s.getBlockPos();
        if (from == null || s.isRemoved() || !level.isLoaded(from)) {
            return false;
        }
        if (!(level.getBlockEntity(from) instanceof SpoolBlockEntity by)) {
            return !s.isAlongShaft(from);
        }
        return by.isSettled() && !(s.isAlongShaft(from) && by.isAlongShaft(at)) // one across its end isn't on its shaft
                && !(now.getOrDefault(at, Map.of()).get(from) instanceof Integer ratio && s.getTheoreticalSpeed() == ratio * by.getTheoreticalSpeed() && Objects.equals(s.network, by.network));
    }
}
