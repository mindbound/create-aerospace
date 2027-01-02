package io.github.mindbound.createaerospace.airframe;

import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.ryanhcode.sable.Sable;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.rigging.Partners;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

/**
 * What a frame keeps in mind of the blocks near it that aren't drawn: links, levers, engines, of any mod. Each is a step along the frame's own axes, so they go along
 * wherever it goes, and the block that is hidden there: whatever else comes to that place is seen. Hidden is how it looks and nothing else.
 */
public final class HiddenParts {

    /** What is never hidden: what bodies and wings are made of, which are drawn far past their own place, and what has a way of its own to be hidden. */
    public static final TagKey<Block> ALWAYS_DRAWN = TagKey.create(Registries.BLOCK, CreateAerospace.id("always_drawn"));
    /** How far from a frame a part may be, in blocks along each axis, and how many one frame keeps. */
    public static final int FAR = 8, MANY = 256;
    static final String PARTS = "Parts", AWAITED = "AwaitedParts";

    private final AirframeBlockEntity frame;
    private final Map<BlockPos, Block> marks = new HashMap<>();
    private final Set<BlockPos> awaited = new HashSet<>(); // of a schematic: these may be printed later than the frame

    HiddenParts(AirframeBlockEntity frame) {
        this.frame = frame;
    }

    /** Whether the block there can be hidden, which takes a frame near it that has room for one more. */
    public static boolean canHide(Level level, BlockPos pos) {
        return isPart(level.getBlockState(pos)) && keeper(level, pos, null) != null;
    }

    /** What the frames near a place keep hidden there, also if it isn't there yet; null: nothing. */
    public static @Nullable Block marked(Level level, BlockPos pos) {
        return around(level, pos).stream().map(f -> f.parts.marks.get(f.step(pos))).filter(Objects::nonNull).findFirst().orElse(null);
    }

    public static boolean isHidden(Level level, BlockPos pos) {
        return marked(level, pos) == level.getBlockState(pos).getBlock();
    }

    /** Whether it is anything a click could hide. Consoles aren't: their switches work with any tool in hand. */
    public static boolean isPart(BlockState state) {
        return !state.isAir() && !(state.getBlock() instanceof LiquidBlock || state.getBlock() instanceof PanelBlock) && !state.is(ALWAYS_DRAWN);
    }

    private static List<AirframeBlockEntity> around(Level level, BlockPos pos) {
        return Hull.around(level, pos, pos, FAR, AirframeBlockEntity.class).stream().filter(f -> isNear(f.step(pos))).toList();
    }

    private static boolean isNear(BlockPos step) {
        return Math.max(Math.abs(step.getX()), Math.max(Math.abs(step.getY()), Math.abs(step.getZ()))) <= FAR;
    }

    // shortcut: the nearest one, also if it is of another body that is parked beside; go by whose skin is round the part should that come up
    private static @Nullable AirframeBlockEntity keeper(Level level, BlockPos pos, @Nullable AirframeBlockEntity but) {
        return around(level, pos).stream().filter(f -> f != but && f.parts.marks.size() < MANY)
                .min(Comparator.<AirframeBlockEntity>comparingDouble(f -> f.getBlockPos().distSqr(pos)).thenComparing(BlockEntity::getBlockPos)).orElse(null);
    }

    /** Hides the block there with all that belongs to it, as far as it is of the same craft, or shows it again. False: it can't be. {@code mayChange}: which others, too. */
    public static boolean toggle(ServerLevel level, BlockPos pos, Predicate<BlockPos> mayChange) {
        boolean shows = marked(level, pos) != null;
        if (!shows && !canHide(level, pos)) {
            return false;
        }
        for (BlockPos part : Partners.of(level, pos)) {
            if (!part.equals(pos) && (!mayChange.test(part) || Sable.HELPER.getContaining(level, part) != Sable.HELPER.getContaining(level, pos))) {
                continue;
            }
            if (shows) {
                show(level, part);
            } else if (isPart(level.getBlockState(part)) && keeper(level, part, null) instanceof AirframeBlockEntity f) {
                f.parts.keep(f.step(part), level.getBlockState(part).getBlock(), false);
            }
        }
        return true;
    }

    private static void show(Level level, BlockPos pos) {
        around(level, pos).forEach(f -> f.parts.forget(f.step(pos)));
    }

    /** What somebody puts down by hand is seen, also where a schematic had one like it hidden. */
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            (event instanceof BlockEvent.EntityMultiPlaceEvent many ? many.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot())).stream()
                    .filter(was -> marked(level, was.getPos()) instanceof Block b && !was.getState().is(b)) // a wrench that turns it comes by here, too
                    .forEach(was -> show(level, was.getPos()));
        }
    }

    private void keep(BlockPos step, Block block, boolean waits) {
        marks.put(step, block);
        if (waits) {
            awaited.add(step);
        }
        frame.partsChanged();
    }

    private void forget(BlockPos step) {
        awaited.remove(step);
        if (marks.remove(step) != null) {
            frame.partsChanged();
        }
    }

    /** Forgets what isn't there any more, or the next block of its kind in that place would be one nobody sees. */
    void look(Level level) {
        List.copyOf(marks.keySet()).forEach(step -> {
            BlockPos pos = frame.place(step);
            if (!AeroPanelSharing.isKnown(level, pos)) {
                return;
            }
            BlockState there = level.getBlockState(pos);
            if (!there.is(marks.get(step)) && !there.is(Blocks.MOVING_PISTON)) { // as which a piston that draws in stands there for a moment
                if (!awaited.contains(step)) {
                    forget(step);
                }
            } else if (awaited.remove(step)) {
                frame.setChanged();
            }
        });
    }

    /** Its frame is taken away: others near it keep its parts in mind, and look for themselves which still stand. */
    void handOver(ServerLevel level) {
        marks.forEach((step, block) -> {
            BlockPos pos = frame.place(step);
            if (keeper(level, pos, frame) instanceof AirframeBlockEntity f) {
                f.parts.keep(f.step(pos), block, awaited.contains(step));
            }
        });
    }

    /** The places of all of them, and what is hidden there. */
    Map<BlockPos, Block> places() {
        return marks.entrySet().stream().collect(Collectors.toMap(e -> frame.place(e.getKey()), Map.Entry::getValue));
    }

    /** @param printed for a schematic, whose blocks come one after the other */
    void write(CompoundTag tag, boolean printed) {
        if (marks.isEmpty()) {
            return;
        }
        CompoundTag parts = new CompoundTag();
        marks.keySet().stream().collect(Collectors.groupingBy(marks::get)).forEach((block, steps) -> parts.putLongArray(BuiltInRegistries.BLOCK.getKey(block).toString(), longs(steps)));
        tag.put(PARTS, parts);
        tag.putLongArray(AWAITED, longs(printed ? marks.keySet() : awaited));
    }

    private static long[] longs(Collection<BlockPos> steps) {
        return steps.stream().mapToLong(BlockPos::asLong).toArray();
    }

    /** A schematic may come from anybody: only what could have been hidden by a click is taken. */
    void read(CompoundTag tag) {
        marks.clear();
        awaited.clear();
        CompoundTag parts = tag.getCompound(PARTS);
        for (String id : parts.getAllKeys()) {
            BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(id)).filter(b -> isPart(b.defaultBlockState())) // or its mod is gone
                    .ifPresent(block -> LongStream.of(parts.getLongArray(id)).mapToObj(BlockPos::of).filter(HiddenParts::isNear).limit(MANY - marks.size()).forEach(step -> marks.put(step, block)));
        }
        LongStream.of(tag.getLongArray(AWAITED)).mapToObj(BlockPos::of).filter(marks::containsKey).forEach(awaited::add);
    }

    /** A schematic printed over its frame. */
    void copy(HiddenParts other) {
        marks.clear();
        marks.putAll(other.marks);
        awaited.clear();
        awaited.addAll(other.awaited);
    }
}
