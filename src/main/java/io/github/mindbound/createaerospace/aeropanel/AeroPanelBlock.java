package io.github.mindbound.createaerospace.aeropanel;

import com.copycatsplus.copycats.foundation.copycat.CCCopycatBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.CCWaterloggedCopycatBlock;
import com.simibubi.create.content.contraptions.StructureTransform;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;

/**
 * The aero panel: a copycat plate whose surface follows a 9 x 9 grid of heights kept in its block entity
 * ({@link AeroPanelShape}). FACING is the way its top surface points (the clicked face when placed); ROLL and
 * MIRRORED turn the grid in its plane ({@link AeroPanelFrame}), so the grid turns with the block whatever turns it.
 * It collides as a 2-pixel band across the middle of the cell, never hides a neighbour's faces and never connects
 * textures.
 */
public class AeroPanelBlock extends CCWaterloggedCopycatBlock {

    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    /** Quarter turns of the grid about FACING (u toward v). */
    public static final IntegerProperty ROLL = IntegerProperty.create("roll", 0, 3);
    /** The grid's u axis reversed. */
    public static final BooleanProperty MIRRORED = BooleanProperty.create("mirrored");

    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Direction.class);

    static {
        for (Direction facing : Direction.values()) {
            SHAPES.put(facing, switch (facing.getAxis()) {
                case X -> Block.box(7, 0, 0, 9, 16, 16);
                case Y -> Block.box(0, 7, 0, 16, 9, 16);
                case Z -> Block.box(0, 0, 7, 16, 16, 9);
            });
        }
    }

    @SuppressWarnings("this-escape") // the usual default-state call; nothing reads a half-built block
    public AeroPanelBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP).setValue(ROLL, 0).setValue(MIRRORED, false));
    }

    /** The properties Copycats+ Additions gives its copycats. */
    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.METAL).strength(1.0F, 6.0F).sound(SoundType.NETHERITE_BLOCK)
                .noOcclusion().forceSolidOn();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(FACING, ROLL, MIRRORED));
    }

    // On a floor or ceiling the chord (u, leading edge at i = 0) runs along the player's look, leading edge ahead.
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getClickedFace();
        int roll = facing.getAxis().isVertical()
                ? AeroPanelFrame.rollFor(facing, context.getHorizontalDirection().getOpposite()) : 0;
        return super.getStateForPlacement(context).setValue(FACING, facing).setValue(ROLL, Math.max(roll, 0));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        // Spike: a panel placed by a player gets the test wing section, until panels can be shaped. Not when the
        // shape came with it: Create's schematic printer (placer null) and items carrying block entity data load it
        // before this runs.
        if (placer != null && !level.isClientSide
                && !stack.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY).contains(AeroPanelShapeNbt.TAG)
                && level.getBlockEntity(pos) instanceof AeroPanelBlockEntity panel) {
            panel.setShape(AeroPanelTestShapes.CAMBER_TWIST);
        }
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }

    // Copycats+ asks this instead of BlockState.canOcclude() when a neighbour decides whether to draw a face.
    @Override
    public boolean canOcclude(BlockGetter level, BlockState state, BlockPos pos) {
        return false;
    }

    @Override
    public boolean canConnectTexturesToward(BlockAndTintGetter reader, BlockPos fromPos, BlockPos toPos, BlockState fromState) {
        return false;
    }

    @Override
    public boolean canToggleCT(BlockState state, BlockAndTintGetter level, BlockPos pos) {
        return false;
    }

    // Copycats+ gives copycats their material as appearance, which lets neighbouring copycats connect textures to it.
    @Override
    public BlockState getAppearance(BlockState state, BlockAndTintGetter level, BlockPos pos, Direction side,
                                    @Nullable BlockState queryState, @Nullable BlockPos queryPos) {
        return state;
    }

    // Rotations and mirrors of every kind arrive here (Copycats+ routes Block.rotate and mirror to it too).
    // Not StructureTransform.apply(BlockState): that calls back into this method.
    @Override
    public BlockState transform(BlockState state, StructureTransform transform) {
        return AeroPanelFrame.transform(state, transform);
    }

    @Override
    public BlockEntityType<? extends CCCopycatBlockEntity> getBlockEntityType() {
        return AerospaceRegistry.AERO_PANEL_ENTITY.get();
    }
}
