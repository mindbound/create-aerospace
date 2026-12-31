package io.github.mindbound.createaerospace.aeropanel.client;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Re-meshes the chunk section of an aero panel that loads on a Sable sub-level, one client tick later: a sub-level's
 * sections can be meshed before their block entities' data arrives, which leaves copycats drawn without their shape
 * or material (the same fix Copycats+ Additions makes for its copycats).
 */
public final class SubLevelRemesh {

    private static final LongOpenHashSet PENDING = new LongOpenHashSet();

    private SubLevelRemesh() {}

    /** Whether this is the client's own level, and its own thread. */
    public static boolean isDrawn(Level level) {
        return Minecraft.getInstance().isSameThread() && level == Minecraft.getInstance().level;
    }

    public static void onPanelLoaded(Level level, BlockPos pos) {
        if (!isDrawn(level)) {
            return;
        }
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        int x = SectionPos.blockToSectionCoord(pos.getX());
        int z = SectionPos.blockToSectionCoord(pos.getZ());
        if (container != null && container.getPlot(x, z) != null) {
            PENDING.add(SectionPos.asLong(x, SectionPos.blockToSectionCoord(pos.getY()), z));
        }
    }

    static void onClientTick(ClientTickEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        for (LongIterator it = PENDING.iterator(); it.hasNext(); ) {
            long section = it.nextLong();
            minecraft.levelRenderer.setSectionDirty(SectionPos.x(section), SectionPos.y(section), SectionPos.z(section));
        }
        PENDING.clear();
    }
}
