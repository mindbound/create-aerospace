package io.github.mindbound.createaerospace.wing;

import dev.ryanhcode.sable.api.block.BlockSubLevelLiftProvider;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.physics.floating_block.FloatingBlockMaterial;
import dev.ryanhcode.sable.api.physics.mass.MassTracker;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Skins;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import org.hipparchus.geometry.euclidean.threed.Vector3D;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** All of a craft that isn't wing, as the air meets it: its blocks, and the bodies its airframes make. Places count from its plot's centre block. */
record CraftBody(List<BodyDrag.Box> boxes, List<BodyDrag.Hull> hulls) {

    /** What has no drag of its own here: aero panels and propellers, whose own force has it in. */
    private static final TagKey<Block> FREE = TagKey.create(Registries.BLOCK, CreateAerospace.id("no_body_drag"));

    /** Another one whenever the craft's body may have changed. */
    // shortcut: blocks are watched by the mass, its centre and its inertia: one swapped for another shape of the same weight that leaves all three as they were, to the last digit, waits for the next change
    record Stamp(double mass, @Nullable Vector3dc centre, Matrix3dc inertia, List<Object> bodies) {
        static Stamp of(ServerSubLevel craft) {
            List<Object> bodies = new ArrayList<>();
            for (AirframeBlockEntity f : all(craft, AirframeBlockEntity.class)) {
                bodies.add(List.of(f.getBlockPos(), f.getBlockState(), f.getData()));
            }
            for (PlateBlockEntity p : all(craft, PlateBlockEntity.class)) {
                bodies.add(List.of(p.getBlockPos(), p.sides())); // a block weighs the same with one plate and with four
            }
            MassTracker of = craft.getSelfMassTracker();
            Vector3dc c = of.getCenterOfMass();
            return new Stamp(of.getMass(), c == null ? null : new Vector3d(c), new Matrix3d(of.getInertiaTensor()), bodies); // Sable changes its own in place
        }
    }

    private static <T extends BlockEntity> List<T> all(ServerSubLevel craft, Class<T> kind) {
        List<T> found = new ArrayList<>();
        for (PlotChunkHolder holder : craft.getPlot().getLoadedChunks()) {
            if (holder.getChunk() != null) {
                for (BlockEntity be : holder.getChunk().getBlockEntities().values()) {
                    if (kind.isInstance(be) && !be.isRemoved()) {
                        found.add(kind.cast(be));
                    }
                }
            }
        }
        return found;
    }

    static CraftBody of(ServerSubLevel craft, BlockPos origin) {
        List<BodyDrag.Hull> hulls = new ArrayList<>();
        Set<BlockPos> hidden = new HashSet<>(); // blocks of a row that aren't seen outside the skin
        for (AirframeBlockEntity f : all(craft, AirframeBlockEntity.class)) {
            Look look = Look.of(f);
            collect(look, WingAssembly.middle(f.getBlockPos().subtract(origin)), hulls);
            hidden.addAll(f.spacersInSkin());
            if (!look.showsCube()) {
                hidden.add(f.getBlockPos());
            }
        }
        List<BodyDrag.Box> boxes = new ArrayList<>();
        for (PlotChunkHolder holder : craft.getPlot().getLoadedChunks()) {
            if (holder.getChunk() != null) {
                collect(craft.getLevel(), holder.getChunk(), origin, hidden, boxes);
            }
        }
        return new CraftBody(boxes, hulls);
    }

    private static void collect(Level level, LevelChunk chunk, BlockPos origin, Set<BlockPos> hidden, List<BodyDrag.Box> out) {
        for (int k = 0; k < chunk.getSectionsCount(); k++) {
            LevelChunkSection section = chunk.getSection(k);
            if (section.hasOnlyAir()) {
                continue;
            }
            BlockPos corner = SectionPos.of(chunk.getPos(), chunk.getSectionYFromSectionIndex(k)).origin();
            for (int i = 0; i < 4096; i++) {
                BlockState state = section.getBlockState(i & 15, i >> 8, i >> 4 & 15);
                if (!state.isAir() && !CellBlock.isCell(state)) { // the frames that laid it speak for a hull
                    boolean free = isFree(state);
                    BlockPos pos = corner.offset(i & 15, i >> 8, i >> 4 & 15), p = pos.subtract(origin);
                    if (hidden.contains(pos)) {
                        continue;
                    }
                    for (AABB b : state.getCollisionShape(level, pos).toAabbs()) {
                        // a fence stops one who jumps, half a block over what there is of it
                        out.add(new BodyDrag.Box(new Vector3D(p.getX() + Math.max(0, b.minX), p.getY() + Math.max(0, b.minY), p.getZ() + Math.max(0, b.minZ)),
                                new Vector3D(p.getX() + Math.min(1, b.maxX), p.getY() + Math.min(1, b.maxY), p.getZ() + Math.min(1, b.maxZ)), free));
                    }
                }
            }
        }
    }

    /** Whether a block has no drag here: also what Sable drags itself, sails, wool and envelopes. */
    static boolean isFree(BlockState state) {
        return state.is(FREE) || state.getBlock() instanceof BlockSubLevelLiftProvider
                || PhysicsBlockPropertyHelper.getFloatingMaterial(state) instanceof FloatingBlockMaterial m && m.liftStrength() == 0;
    }

    // The halves of a frame's bays, and its ends.
    private static void collect(Look look, Vector3D middle, List<BodyDrag.Hull> out) {
        Vector3D right = WingAssembly.vector(look.axes().u()), up = WingAssembly.vector(look.axes().facing()), along = WingAssembly.vector(look.axes().v());
        AirframeData data = look.data();
        if (look.one().distance() == 0 && look.other().distance() == 0 && data.cover() != null && data.end(true) == null && data.end(false) == null) { // a lone hoop, closed
            List<Vector3D> near = data.hoop().points(0).stream().map(p -> new Vector3D(1, middle, p[0], right, p[1] - 0.5, up, -Skins.HOOP / 2, along)).toList();
            out.add(BodyDrag.Hull.between(near, near.stream().map(p -> p.add(Skins.HOOP, along)).toList(), along, true, Set.of(), 0));
        }
        for (boolean one : new boolean[] {true, false}) {
            boolean bay = look.side(one).distance() > 0;
            AirframeData.End end = data.end(one);
            if (!bay && end == null) {
                continue;
            }
            Outline hoop = data.hoop(), far = Skins.farOutline(look, one);
            double from = look.plane(), to = bay ? (from + look.plane(one)) / 2 : from + (one ? 1 : -1) * end.length() / 16.0;
            List<double[]> a = hoop.points(0), b = far.points(0);
            List<Vector3D> near = new ArrayList<>(), there = new ArrayList<>();
            for (int k = 0; k < a.size(); k++) {
                double share = bay ? 0.5 : 1, x = a.get(k)[0], y = a.get(k)[1];
                near.add(new Vector3D(1, middle, x, right, y - 0.5, up, from, along));
                there.add(new Vector3D(1, middle, x + (b.get(k)[0] - x) * share, right, y + (b.get(k)[1] - y) * share - 0.5, up, to, along));
            }
            Set<Integer> open = new HashSet<>();
            double edges = 0; // how wide the places are where an opening starts or stops
            for (int k = 0; k < a.size() && data.cover() != null; k++) {
                int m = (k + 1) % a.size();
                double width = near.get(k).distance(near.get(m));
                if (isOpen(look, one, k)) {
                    open.add(k);
                    edges += (isOpen(look, !one, k) ? 0 : width) + (bay ? 0 : width); // an end's tip may have no width
                }
            }
            out.add(BodyDrag.Hull.between(near, there, to > from ? along : along.negate(), data.cover() != null, open, edges));
        }
    }

    private static boolean isOpen(Look look, boolean one, int strip) {
        return (look.side(one).distance() > 0 || look.data().end(one) != null) && look.data().cover().side(one).at(Cover.at(strip, look.data().hoop(), Skins.farOutline(look, one))).open();
    }
}
