package io.github.mindbound.createaerospace.cell.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ryanhcode.sable.render.region.SimpleCulledRenderRegionBuilder;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.cell.DryHulls;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Where Sable draws no water: the room of a hull is taken out along its skin ({@link DryHulls}), all else by whole cells. */
public final class DryRoom extends SimpleCulledRenderRegionBuilder {

    private final BlockPos origin;
    private final Set<BlockPos> dry = new HashSet<>();
    private List<DryHulls.Dry> hulls = List.of();

    public DryRoom(int gridSize, BlockPos origin) {
        super(gridSize);
        this.origin = origin;
    }

    @Override
    public void add(int x, int y, int z) {
        dry.add(new BlockPos(x, y, z));
    }

    // shortcut: a pull aboard that changes no cell's state isn't seen until the next region is made
    @Override
    public void buildNoGreedy() {
        Level level = Minecraft.getInstance().level;
        hulls = DryHulls.of(level, origin, dry);
        Set<BlockPos> room = new HashSet<>(), frames = new HashSet<>();
        hulls.forEach(h -> {
            room.addAll(h.room());
            h.body().forEach(s -> frames.add(s.at().offset(origin)));
        });
        // a cell of the skin itself can be dry to another mod: its inner part is in the room, its outer in the water
        dry.stream().filter(p -> !room.contains(p) && (frames.isEmpty() || !DryHulls.isOf(level, p.offset(origin), frames))).forEach(p -> super.add(p.getX(), p.getY(), p.getZ()));
        super.buildNoGreedy();
    }

    @Override
    public void render(Matrix4f matrix, VertexConsumer consumer) {
        super.render(matrix, consumer);
        hulls.forEach(h -> h.body().forEach(s -> Hull.panels(s, (at, panel, part) -> draw(matrix, consumer, at, part))));
    }

    private static void draw(Matrix4f matrix, VertexConsumer consumer, BlockPos at, Sheet part) {
        List<Vector3d> c = part.corners();
        for (int k = 1; k + 1 < c.size(); k++) { // a fan of triangles, each a quad with one corner twice
            for (Vector3d v : List.of(c.getFirst(), c.get(k), c.get(k + 1), c.get(k + 1))) {
                consumer.addVertex(matrix, (float) (at.getX() + v.x), (float) (at.getY() + v.y), (float) (at.getZ() + v.z));
            }
        }
    }
}
