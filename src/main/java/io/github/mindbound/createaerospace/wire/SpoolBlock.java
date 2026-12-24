package io.github.mindbound.createaerospace.wire;

import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.kinetics.base.KineticBlock;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A drum on a shaft: a wire between two of them carries Create's rotation ({@link SpoolBlockEntity}). The shaft lies along FACING; the state has the aero panel's own frame
 * ({@link AeroPanelFrame}), so whatever turns or mirrors the block turns the wires it keeps and leaves its data alone.
 */
public class SpoolBlock extends KineticBlock implements IBE<SpoolBlockEntity>, TransformableBlock {

    private static final Map<Direction.Axis, VoxelShape> SHAPES = new EnumMap<>(Map.of(
            Direction.Axis.X, Shapes.or(Block.box(4, 2, 2, 12, 14, 14), Block.box(0, 6, 6, 16, 10, 10)),
            Direction.Axis.Y, Shapes.or(Block.box(2, 4, 2, 14, 12, 14), Block.box(6, 0, 6, 10, 16, 10)),
            Direction.Axis.Z, Shapes.or(Block.box(2, 2, 4, 14, 14, 12), Block.box(6, 6, 0, 10, 10, 16))));

    @SuppressWarnings("this-escape") // the usual default-state call; nothing reads a half-built block
    public SpoolBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AeroPanelBlock.FACING, Direction.UP).setValue(AeroPanelBlock.ROLL, 0).setValue(AeroPanelBlock.MIRRORED, false));
    }

    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.METAL).strength(1.5F, 6).sound(SoundType.NETHERITE_BLOCK).noOcclusion();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AeroPanelBlock.FACING, AeroPanelBlock.ROLL, AeroPanelBlock.MIRRORED);
    }

    @Override
    public Class<SpoolBlockEntity> getBlockEntityClass() {
        return SpoolBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends SpoolBlockEntity> getBlockEntityType() {
        return AerospaceRegistry.SPOOL_ENTITY.get();
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(getRotationAxis(state));
    }

    // ---- its shaft -------------------------------------------------------------------------------------------------

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(AeroPanelBlock.FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        return face.getAxis() == getRotationAxis(state);
    }

    private BlockState along(Direction.Axis axis) {
        return defaultBlockState().setValue(AeroPanelBlock.FACING, Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE));
    }

    /** As Create's shafts: in line with one beside it, else the way the player looks. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction.Axis beside = RotatedPillarKineticBlock.getPreferredAxis(context);
        return along(beside == null ? context.getNearestLookingDirection().getAxis() : context.isSecondaryUseActive() ? context.getClickedFace().getAxis() : beside);
    }

    // Not StructureTransform.apply(BlockState): that calls back into this method.
    @Override
    public BlockState transform(BlockState state, StructureTransform transform) {
        return AeroPanelFrame.transform(state, transform);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return transform(state, new StructureTransform(BlockPos.ZERO, Direction.Axis.Y, rotation, Mirror.NONE));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return transform(state, new StructureTransform(BlockPos.ZERO, null, Rotation.NONE, mirror));
    }

    // ---- clicks ----------------------------------------------------------------------------------------------------

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return Wires.click(stack, level, player, hand, new Wires.Spot(pos, Wires.SPOOL));
    }

    /** A quarter turn about the face's axis; its wires stay, plain or crossed as they are. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Direction.Axis about = context.getClickedFace().getAxis(), was = getRotationAxis(state);
        if (about == was || !(getBlockEntity(context.getLevel(), context.getClickedPos()) instanceof SpoolBlockEntity spool)) {
            return InteractionResult.PASS;
        }
        if (!context.getLevel().isClientSide) {
            for (Direction.Axis axis : Direction.Axis.VALUES) {
                if (axis != about && axis != was) {
                    spool.turnTo(along(axis));
                }
            }
            IWrenchable.playRotateSound(context.getLevel(), context.getClickedPos());
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    // The wires come out here and nowhere else (not in onRemove): moved by Sable or a contraption it takes them along.
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(List.of(new ItemStack(this)));
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof SpoolBlockEntity spool) {
            drops.addAll(spool.wireParts());
        }
        return drops;
    }
}
