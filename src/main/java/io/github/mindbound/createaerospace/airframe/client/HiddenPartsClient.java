package io.github.mindbound.createaerospace.airframe.client;

import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import io.github.mindbound.createaerospace.aeropanel.client.SubLevelRemesh;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.compat.EnergeticsWires;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Which blocks aren't drawn in the client's level: what all its frames keep in mind, put together. Whoever draws blocks finds air in their place, by the mixins that ask here.
 */
public final class HiddenPartsClient {

    private HiddenPartsClient() {}

    /** Never changed once it is here: meshes and visuals are made on other threads, and ask for every block. */
    private record Hidden(@Nullable Level level, Long2ObjectMap<Block> blocks) {
        boolean isHere(@Nullable Level level, long pos, BlockState state) {
            return !blocks.isEmpty() && blocks.get(pos) == state.getBlock() && level == this.level;
        }
    }

    private static final Map<AirframeBlockEntity, Map<BlockPos, Block>> TOLD = new HashMap<>(); // by frame, what it last told
    private static volatile Hidden hidden = new Hidden(null, Long2ObjectMaps.emptyMap());
    private static boolean wiresAgain;

    // ---- asked while things are drawn, on any thread -----------------------------------------------------------------

    /** What is drawn in place of a block: nothing if it is hidden, but for the water it stands in. */
    public static BlockState drawn(@Nullable Level level, long pos, BlockState state) {
        return hidden.isHere(level, pos, state) ? state.getFluidState().createLegacyBlock() : state;
    }

    /** The same for its block entity, or a pipe beside a valve asks air which way it lies. */
    public static @Nullable BlockEntity drawn(@Nullable Level level, @Nullable BlockEntity be) {
        return be != null && hidden.isHere(level, be.getBlockPos().asLong(), be.getBlockState()) ? null : be;
    }

    public static boolean isHidden(@Nullable Level level, BlockPos pos) {
        Hidden now = hidden;
        return level != null && level == now.level && !now.blocks.isEmpty() && now.isHere(level, pos.asLong(), level.getBlockState(pos));
    }

    /** The light at a place. Inside of a casing it is dark, and the faces beside it, which show once it is hidden, would be black: they get what comes in round it. */
    public static int light(int light, BlockPos pos) {
        Hidden now = hidden;
        Long2ObjectMap<Block> all = now.blocks;
        if (now.level == null || all.isEmpty() || !all.containsKey(pos.asLong())) {
            return light;
        }
        int sky = light >> 20, block = light >> 4 & 15;
        for (Direction d : Direction.values()) {
            BlockPos beside = pos.relative(d);
            for (int k = 0; k < 2 && all.containsKey(beside.asLong()); k++) { // shortcut: a lump of more than three hidden casings each way is dark in the middle
                beside = beside.relative(d);
            }
            sky = Math.max(sky, now.level.getBrightness(LightLayer.SKY, beside)); // the level itself: what Sodium makes its meshes from ends two blocks past the section
            block = Math.max(block, now.level.getBrightness(LightLayer.BLOCK, beside));
        }
        return sky << 20 | block << 4;
    }

    // ---- told by the frames --------------------------------------------------------------------------------------------

    /** The places of all that is hidden, and of what a schematic has yet to bring. */
    public static List<BlockPos> places() {
        return hidden.blocks.keySet().longStream().mapToObj(BlockPos::of).toList();
    }

    /** What is hidden there, or will be. */
    public static @Nullable Block at(BlockPos pos) {
        return hidden.blocks.get(pos.asLong());
    }

    /** A frame's hidden parts as they are now. Where something has changed it is drawn anew; {@code again}: everywhere. */
    public static void tell(AirframeBlockEntity frame, boolean again) {
        if (SubLevelRemesh.isDrawn(frame.getLevel())) { // not a schematic's or a contraption's, which have places of their own
            tell(frame, frame.hiddenPlaces(), again);
        }
    }

    /** A frame isn't there any more. */
    public static void gone(AirframeBlockEntity frame) {
        tell(frame, Map.of(), false);
    }

    private static void tell(AirframeBlockEntity frame, Map<BlockPos, Block> to, boolean again) {
        Map<BlockPos, Block> was = TOLD.getOrDefault(frame, Map.of());
        if (was.equals(to) && !again) {
            return;
        }
        Level level = frame.getLevel();
        TOLD.put(frame, to);
        join(level);
        Stream.concat(was.keySet().stream(), to.keySet().stream()).distinct().filter(p -> again || was.get(p) != to.get(p)).forEach(p -> {
            BlockState state = level.getBlockState(p);
            if (!isHidden(level, p)) {
                wiresAgain = true;
            } else if (level.getBlockEntity(p) instanceof BlockEntity be && VisualizationManager.get(level) instanceof VisualizationManager visuals) {
                visuals.blockEntities().queueRemove(be); // it was made as the block entity came, before the frame's word
            }
            level.sendBlockUpdated(p, state, state, Block.UPDATE_IMMEDIATE);
            Minecraft.getInstance().levelRenderer.setBlocksDirty(p.getX() - 3, p.getY() - 3, p.getZ() - 3, p.getX() + 3, p.getY() + 3, p.getZ() + 3); // as far as light comes in through hidden ones
        });
    }

    /** A frame's chunk goes: nobody looks there. */
    public static void forget(AirframeBlockEntity frame) {
        if (TOLD.remove(frame) != null) {
            join(frame.getLevel());
        }
    }

    /** The client's level goes. */
    static void forgetAll() {
        TOLD.clear();
        join(null);
    }

    private static void join(@Nullable Level level) {
        TOLD.values().removeIf(Map::isEmpty);
        Long2ObjectMap<Block> all = new Long2ObjectOpenHashMap<>();
        TOLD.values().forEach(one -> one.forEach((pos, block) -> all.put(pos.asLong(), block)));
        hidden = new Hidden(level, all);
    }

    /** Electro Energetics builds a wire anew only if asked to, and then all of them: once a tick at most. */
    static void onClientTick() {
        if (wiresAgain && ModList.get().isLoaded("electroenergetics")) {
            EnergeticsWires.drawAgain();
        }
        wiresAgain = false;
    }
}
