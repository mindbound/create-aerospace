package io.github.mindbound.createaerospace.compat;

import com.enzonic.aeronauticswinds.WindsSim;
import com.enzonic.aeronauticswinds.config.WindsConfig;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import io.github.mindbound.createaerospace.CreateAerospace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Tells Sable of Create: Atmospherics' wind, which that mod doesn't do itself. Sable hands it to whoever asks how the air moves:
 * our wings, other mods' airspeed gauges and autopilots. Loaded only with Atmospherics.
 */
public final class AtmosphericsWind {

    /** The wind changes little over this many blocks, and in every step our wings ask for each of theirs, and Wind Tunnel for every sail. */
    private static final int CELL = 4;
    // a level's own thread asks for it: the client's and the server's are two levels
    private static final Map<Level, Tick> READ = Collections.synchronizedMap(new WeakHashMap<>());
    private static boolean broken;

    /** What was read in this tick. */
    private static final class Tick {
        private final Map<BlockPos, Vector3dc> winds = new HashMap<>();
        private long time;

        Vector3dc at(Level level, Vector3dc p) {
            if (level.getGameTime() != time) {
                time = level.getGameTime();
                winds.clear();
            }
            return winds.computeIfAbsent(BlockPos.containing(p.x() / CELL, p.y() / CELL, p.z() / CELL), c -> WindsSim.forLevel(level)
                    .sampleWind(level, (c.getX() + 0.5) * CELL, (c.getY() + 0.5) * CELL, (c.getZ() + 0.5) * CELL));
        }
    }

    private AtmosphericsWind() {}

    public static void register() {
        SubLevelHelper.registerWindProvider(AtmosphericsWind::at);
    }

    /** m/s along the world's axes; {@code pos} in the world or in a craft's plot. */
    private static @Nullable Vector3dc at(Vector3dc pos, Level level) {
        try {
            if (broken || !WindsConfig.COMMON.enableWindOnContraptions.get()) {
                return null;
            }
            Vector3d p = Sable.HELPER.projectOutOfSubLevel(level, new Vector3d(pos));
            // shortcut: under any roof (or water) the air is still, open walls or not; ask for the sides too if hangars need it
            if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(p.x), (int) Math.floor(p.z)) > p.y) {
                return null;
            }
            return READ.computeIfAbsent(level, l -> new Tick()).at(level, p);
        } catch (LinkageError changed) { // a newer Atmospherics: no wind rather than no game
            broken = true;
            CreateAerospace.LOGGER.error("Create: Atmospherics changed, its wind no longer reaches Sable", changed);
            return null;
        }
    }
}
