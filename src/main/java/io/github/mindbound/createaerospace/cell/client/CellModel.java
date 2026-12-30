package io.github.mindbound.createaerospace.cell.client;

import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cell.Pieces;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** A cell as its pieces look: the skin from outside and inside, and a wooden post to each thing that stands or hangs against it. Without pieces the canvas cube of its model file. */
public final class CellModel extends BakedModelWrapper<BakedModel> {

    /** Half a post's width. */
    private static final double POST = 3 / 16.0;

    private final TextureAtlasSprite wood, canvas;

    public CellModel(BakedModel original, TextureAtlasSprite wood, TextureAtlasSprite canvas) {
        super(original);
        this.wood = wood;
        this.canvas = canvas;
    }

    @Override
    public @NotNull TriState useAmbientOcclusion(@NotNull BlockState state, @NotNull ModelData data, @NotNull RenderType type) {
        return TriState.FALSE;
    }

    /** Looks for what stands against the skin: the game draws a section anew when a block in it or beside it has changed. */
    @Override
    public @NotNull ModelData getModelData(@NotNull BlockAndTintGetter level, @NotNull BlockPos pos, @NotNull BlockState state, @NotNull ModelData data) {
        CellBlockEntity.Drawn drawn = data.get(CellBlockEntity.DRAWN);
        if (drawn == null) {
            return data;
        }
        Direction out = state.getValue(AeroPanelBlock.FACING);
        int posts = (stands(level, pos, out) ? 1 : 0) | (stands(level, pos, out.getOpposite()) ? 2 : 0);
        return posts == drawn.posts ? data : ModelData.of(CellBlockEntity.DRAWN, new CellBlockEntity.Drawn(drawn.pieces, posts));
    }

    private static boolean stands(BlockAndTintGetter level, BlockPos pos, Direction side) {
        BlockPos there = pos.relative(side);
        BlockState s = level.getBlockState(there);
        if (s.isAir() || CellBlock.isCell(s) || s.canBeReplaced()) {
            return false;
        }
        VoxelShape shape = s.getShape(level, there);
        if (shape.isEmpty() || shape.max(side.getAxis()) - shape.min(side.getAxis()) > 0.25 && Block.isFaceFull(shape, side.getOpposite())) {
            return false; // a block that stands by itself: the ground under a parked craft, a floor beside its wall; a thin plate hangs
        }
        Direction.Axis axis = side.getAxis();
        boolean up = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        Vec3 middle = new Vec3(0.5, 0.5, 0.5).with(axis, up ? 0 : 1); // of its face, where a post ends
        return shape.toAabbs().stream().anyMatch(b -> b.inflate(1e-3).contains(middle));
    }

    private record Made(CellModel by, Map<RenderType, List<BakedQuad>> quads, ChunkRenderTypeSet types) {}

    @Override
    public @NotNull ChunkRenderTypeSet getRenderTypes(@NotNull BlockState state, @NotNull RandomSource rand, @NotNull ModelData data) {
        return data.get(CellBlockEntity.DRAWN) instanceof CellBlockEntity.Drawn drawn ? made(drawn, state).types : super.getRenderTypes(state, rand, data);
    }

    @Override
    public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, @NotNull RandomSource rand, @NotNull ModelData data, @Nullable RenderType type) {
        CellBlockEntity.Drawn drawn = data.get(CellBlockEntity.DRAWN);
        if (drawn == null || state == null) {
            return super.getQuads(state, side, rand, data, type);
        }
        if (side != null) {
            return List.of();
        }
        Made made = made(drawn, state);
        return type != null ? made.quads.getOrDefault(type, List.of()) : made.quads.values().stream().flatMap(List::stream).toList(); // no type: the cracks while it is broken
    }

    @Override
    public @NotNull TextureAtlasSprite getParticleIcon(@NotNull ModelData data) {
        return data.get(CellBlockEntity.DRAWN) instanceof CellBlockEntity.Drawn d && d.pieces.main() instanceof Block b
                ? Minecraft.getInstance().getBlockRenderer().getBlockModel(b.defaultBlockState()).getParticleIcon(ModelData.EMPTY) : super.getParticleIcon(data);
    }

    private Made made(CellBlockEntity.Drawn drawn, BlockState state) {
        if (drawn.quads instanceof Made made && made.by == this) { // by another model: the textures were loaded anew
            return made;
        }
        SheetPainter painter = new SheetPainter(canvas, p -> p, p -> p, p -> 0);
        List<Block> materials = materials(drawn.pieces);
        for (Pieces.Skin s : drawn.pieces.skins()) {
            int tint = (s.material() == null ? 0 : 1 + materials.indexOf(s.material())) * SheetPainter.TINTS;
            if (s.seen() && s.solid()) {
                painter.slab(s.sheet(), s.outside(), s.material(), tint, s.joined());
            } else if (s.seen()) {
                painter.skin(s.sheet(), s.outside(), s.material(), tint);
            }
        }
        Direction out = state.getValue(AeroPanelBlock.FACING);
        for (int k = 0; k < 2; k++) {
            if ((drawn.posts & 1 << k) != 0) {
                post(painter, drawn.pieces, out, k == 0);
            }
        }
        painter.out.replaceAll((type, quads) -> List.copyOf(quads));
        Made made = new Made(this, Map.copyOf(painter.out), painter.out.isEmpty() ? ChunkRenderTypeSet.of(RenderType.solid()) : ChunkRenderTypeSet.of(painter.out.keySet()));
        drawn.quads = made;
        return made;
    }

    // From the skin in the middle of the cell to its outer or inner side.
    private void post(SheetPainter painter, Pieces pieces, Direction out, boolean outer) {
        Vector3d n = new Vector3d(out.getStepX(), out.getStepY(), out.getStepZ());
        Vector3d x = new Vector3d(Math.abs(n.y) > 0.5 ? new Vector3d(1, 0, 0) : new Vector3d(0, 1, 0)), y = new Vector3d(n).cross(x), low = new Vector3d(0.5, 0.5, 0.5).sub(new Vector3d(n).mul(0.5));
        double depth = depth(pieces, new Vector3d(low).fma(2.5, n), n);
        for (int k = 0; k < 4; k++) { // the lowest of its corners, or it sticks out of a slope
            double d = depth(pieces, new Vector3d(low).fma(2.5, n).fma((k & 1) == 0 ? -POST : POST, x).fma((k & 2) == 0 ? -POST : POST, y), n);
            depth = Double.isNaN(d) ? depth : Math.min(depth, d);
        }
        double from = outer ? depth : 0, to = outer ? 1 : depth;
        if (!(to - from > 0.03)) { // NaN, too: no skin in the middle
            return;
        }
        for (Vector3d[] s : new Vector3d[][] {{x, y}, {y, x}, {new Vector3d(x).negate(), y}, {new Vector3d(y).negate(), x}}) {
            List<Vector3d> corners = new ArrayList<>();
            for (double[] c : new double[][] {{-POST, from}, {POST, from}, {POST, to}, {-POST, to}}) {
                corners.add(new Vector3d(low).add(new Vector3d(s[0]).mul(POST)).add(new Vector3d(s[1]).mul(c[0])).add(new Vector3d(n).mul(c[1])));
            }
            painter.put(Sheet.of(new Vector3d(low).add(new Vector3d(s[0]).mul(POST)).sub(new Vector3d(s[1]).mul(0.5)), s[1], n, corners), s[0], SheetPainter.plain(wood), 0, 1, 0);
        }
        Vector3d end = new Vector3d(low).fma(outer ? 1 : 0, n); // seen past a thing that is thinner than the post
        painter.put(Sheet.of(new Vector3d(end).fma(-0.5, x).fma(-0.5, y), x, y, List.of(new Vector3d(end).fma(-POST, x).fma(-POST, y), new Vector3d(end).fma(POST, x).fma(-POST, y), new Vector3d(end).fma(POST, x).fma(POST, y), new Vector3d(end).fma(-POST, x).fma(POST, y))),
                outer ? n : new Vector3d(n).negate(), SheetPainter.plain(wood), 0, 1, 0);
    }

    // How high over the cell's inner side the skin lies below this place, 2.5 over it; NaN: there is none.
    private static double depth(Pieces pieces, Vector3d eye, Vector3d n) {
        return pieces.skins().stream().filter(s -> s.seen() && s.isSkin()).mapToDouble(s -> 2.5 - s.sheet().meet(eye, new Vector3d(n).negate())).filter(d -> !Double.isNaN(d)).max().orElse(Double.NaN);
    }

    private static List<Block> materials(Pieces pieces) {
        return pieces.skins().stream().map(Pieces.Skin::material).flatMap(Stream::ofNullable).distinct().toList();
    }

    /** The color of a piece's material, whose own index is in the lowest digits of {@code index}; 0: that of the cell's particles. */
    static int color(BlockColors colors, @Nullable BlockAndTintGetter level, @Nullable BlockPos pos, int index) {
        if (level == null || pos == null || !(level.getBlockEntity(pos) instanceof CellBlockEntity c) || !(c.pieces() instanceof Pieces pieces)) {
            return -1;
        }
        if (index == 0) {
            return pieces.main() instanceof Block b && b != Blocks.GRASS_BLOCK && !(b instanceof CellBlock) ? colors.getColor(b.defaultBlockState(), level, pos, 0) : -1; // grass throws up dirt
        }
        if (index < SheetPainter.TINTS) {
            return -1;
        }
        List<Block> materials = materials(pieces);
        int k = index / SheetPainter.TINTS - 1;
        return k >= materials.size() ? -1 : colors.getColor(materials.get(k).defaultBlockState(), level, pos, index % SheetPainter.TINTS);
    }
}
