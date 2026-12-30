package io.github.mindbound.createaerospace.cockpit;

import dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlock;
import dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity;
import dev.ryanhcode.offroad.content.components.TireLike;
import dev.ryanhcode.offroad.index.OffroadDataComponents;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlockEntity;
import io.github.mindbound.createaerospace.cell.CellBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * How far a craft can sink straight down before some part of it touches ground, water or a treetop: what a height over ground instrument shows. Of its blocks the lowest and
 * the highest of each column count (upside down it lands on those), and Offroad's wheels where they hang; so does what turns on its swivel bearings, landing gear above all.
 */
public final class Clearance {

    /** What lies so far above a part isn't what that stands on (half a slab, a wheel's give), but over it: a tree, a roof. */
    private static final double OVER = 0.75;
    /** Under a roof the ground is looked for so far down. */
    private static final int DOWN = 64;
    /** Ticks until the blocks are gone through again, and one more for so many parts. */
    private static final int LOOK_AGAIN = 40, PARTS = 50;

    /** A block's box in its craft's plot, or a wheel's hub, which hangs lower the further its spring is out. */
    private record Part(SubLevel of, double x, double y, double z, double halfX, double halfY, double halfZ, @Nullable WheelMountBlockEntity wheel) {}

    private final List<Part> parts = new ArrayList<>();
    private long again = Long.MIN_VALUE;

    /** In blocks, never below 0; not a number where nothing can be said: the ground isn't loaded, there is none, or it is too far down under a roof. */
    public double of(Level level, SubLevel craft, Pose3dc its) {
        if (level.getGameTime() >= again) {
            parts.clear();
            look(level, craft, new HashSet<>());
            again = level.getGameTime() + LOOK_AGAIN + parts.size() / PARTS;
        }
        SubLevel of = null;
        Pose3dc pose = its;
        Vector3d up = new Vector3d(), at = new Vector3d();
        double least = Double.NaN;
        LevelChunk chunk = null;
        for (Part p : parts) {
            if (p.of != of) {
                of = p.of;
                pose = of == craft ? its : of.logicalPose();
                pose.transformNormalInverse(up.set(0, 1, 0)).absolute();
            }
            double low = p.halfX * up.x + p.halfY * up.y + p.halfZ * up.z, hang = 0;
            if (p.wheel != null) {
                if (!(p.wheel.getHeldItem().get(OffroadDataComponents.TIRE) instanceof TireLike tire)) {
                    continue;
                }
                low = tire.radius();
                hang = p.wheel.getLerpedExtension(1);
            }
            pose.transformPosition(at.set(p.x, p.y - hang, p.z));
            int x = Mth.floor(at.x), z = Mth.floor(at.z);
            if (chunk == null || chunk.getPos().x != x >> 4 || chunk.getPos().z != z >> 4) {
                chunk = (LevelChunk) level.getChunkSource().getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false); // null where none is loaded; the client's level itself says all are
            }
            double height = of.isRemoved() || chunk == null ? Double.NaN : over(chunk, x, at.y - low, z, least);
            if (!(height >= least)) {
                least = Double.isNaN(height) ? least : height;
            }
        }
        return Math.max(0, least);
    }

    /** How high a point is over what is under it; not a number: there is nothing, or no less than {@code least}. */
    private static double over(LevelChunk chunk, int x, double y, int z, double least) {
        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
        if (y - top > -OVER) {
            return top == chunk.getMinBuildHeight() ? Double.NaN : y - top;
        }
        int to = Mth.floor(y - (least < DOWN ? least : DOWN));
        BlockPos under = first(chunk, new BlockPos(x, Mth.floor(y), z), Math.max(to, chunk.getMinBuildHeight()), -1, true);
        if (under == null) {
            return Double.NaN;
        }
        VoxelShape shape = chunk.getBlockState(under).getCollisionShape(chunk, under);
        return y - under.getY() - (shape.isEmpty() ? 1 : shape.max(Direction.Axis.Y));
    }

    private void look(Level level, SubLevel craft, Set<SubLevel> seen) {
        if (!seen.add(craft)) {
            return;
        }
        List<SubLevel> hung = new ArrayList<>();
        BoundingBox3ic box = craft.getPlot().getBoundingBox();
        for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                for (int x = Math.max(box.minX(), cx << 4); x <= Math.min(box.maxX(), (cx << 4) + 15); x++) {
                    for (int z = Math.max(box.minZ(), cz << 4); z <= Math.min(box.maxZ(), (cz << 4) + 15); z++) {
                        BlockPos low = first(chunk, new BlockPos(x, box.minY(), z), box.maxY(), 1, false);
                        if (low != null) {
                            BlockPos high = first(chunk, low.atY(box.maxY()), low.getY(), -1, false);
                            if (!low.equals(high)) {
                                add(craft, chunk, high);
                            }
                            add(craft, chunk, low);
                        }
                    }
                }
                for (BlockEntity e : chunk.getBlockEntities().values()) {
                    if (e instanceof WheelMountBlockEntity wheel) {
                        BlockPos hub = wheel.getBlockPos();
                        if (wheel.getClass() == WheelMountBlockEntity.class) { // those of Offroad Step Up have it in their own cell
                            hub = hub.relative(wheel.getBlockState().getValue(WheelMountBlock.HORIZONTAL_FACING));
                        }
                        parts.add(new Part(craft, hub.getX() + 0.5, hub.getY() + 0.5, hub.getZ() + 0.5, 0, 0, 0, wheel));
                    } else if (e instanceof SwivelBearingBlockEntity bearing && bearing.getSubLevelID() != null
                            && SubLevelContainer.getContainer(level).getSubLevel(bearing.getSubLevelID()) instanceof SubLevel out) {
                        hung.add(out);
                    }
                }
            }
        }
        hung.forEach(s -> look(level, s, seen));
    }

    /** The first block of a column that things bump into (or a fluid), from {@code from} up or down to {@code to}. */
    private static @Nullable BlockPos first(LevelChunk chunk, BlockPos from, int to, int way, boolean orFluid) {
        BlockPos.MutableBlockPos at = from.mutable();
        for (int y = from.getY(); way > 0 ? y <= to : y >= to; y += way) {
            if (chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir()) {
                y = way > 0 ? y | 15 : y & ~15;
                continue;
            }
            BlockState state = chunk.getBlockState(at.setY(y));
            if (!shape(state, chunk, at).isEmpty() || orFluid && !state.getFluidState().isEmpty()) {
                return at.immutable();
            }
        }
        return null;
    }

    /** As Sable's engine has it: a hull's cell is a slab to it, whatever its pieces are to people. */
    private static VoxelShape shape(BlockState state, LevelChunk chunk, BlockPos at) {
        return CellBlock.isCell(state) ? CellBlock.slab(state) : state.getCollisionShape(chunk, at);
    }

    private void add(SubLevel craft, LevelChunk chunk, BlockPos at) {
        AABB b = shape(chunk.getBlockState(at), chunk, at).bounds().move(at);
        parts.add(new Part(craft, (b.minX + b.maxX) / 2, (b.minY + b.maxY) / 2, (b.minZ + b.maxZ) / 2, b.getXsize() / 2, b.getYsize() / 2, b.getZsize() / 2, null));
    }
}
