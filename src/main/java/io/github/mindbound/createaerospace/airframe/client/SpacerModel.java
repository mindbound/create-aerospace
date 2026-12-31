package io.github.mindbound.createaerospace.airframe.client;

import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** A spacer, not drawn where it would come through the skin of its body. */
final class SpacerModel extends BakedModelWrapper<BakedModel> {

    private static final ModelProperty<Boolean> HIDDEN = new ModelProperty<>();

    SpacerModel(BakedModel original) {
        super(original);
    }

    @Override
    public @NotNull ModelData getModelData(@NotNull BlockAndTintGetter level, @NotNull BlockPos pos, @NotNull BlockState state, @NotNull ModelData data) {
        ModelData all = super.getModelData(level, pos, state, data);
        boolean hidden = levelOf(level, pos) instanceof Level own && !(own instanceof ClientLevel) ? AirframeRow.isHidden(own, pos) : AirframeBlockEntity.isHidden(pos);
        return hidden ? all.derive().with(HIDDEN, true).build() : all;
    }

    // A schematic and a contraption are levels of their own, which can be asked along the row; Create wraps the latter for its meshes, so the frames tell. A mesh of the client's level is made from too few blocks round its section for that.
    private static @Nullable Level levelOf(BlockAndTintGetter level, BlockPos pos) {
        if (level instanceof Level l) {
            return l;
        }
        for (Direction d : Direction.values()) {
            for (int n = 1; n < AirframeRow.REACH; n++) {
                if (level.getBlockEntity(pos.relative(d, n)) instanceof AirframeBlockEntity f) {
                    return f.getLevel();
                }
            }
        }
        return null;
    }

    @Override
    public @NotNull List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, @NotNull RandomSource rand, @NotNull ModelData data, @Nullable RenderType type) {
        return data.has(HIDDEN) && type != null ? List.of() : super.getQuads(state, side, rand, data, type); // no type: the cracks while it is broken
    }
}
