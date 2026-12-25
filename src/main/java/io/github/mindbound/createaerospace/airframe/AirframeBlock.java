package io.github.mindbound.createaerospace.airframe;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

/**
 * An airframe's frame: one block of the row that holds a body together, which draws a hoop round the body ({@link AirframeBlockEntity}). The state has the aero panel's
 * own frame ({@link AeroPanelFrame}), so whatever turns or mirrors the block turns the hoop and leaves its data alone: FACING is the body's up, v runs along the row,
 * u across it.
 */
public class AirframeBlock extends BaseEntityBlock implements IWrenchable, TransformableBlock {

    private static final MapCodec<AirframeBlock> CODEC = simpleCodec(AirframeBlock::new);
    /** What the hoop weighs, in steps: Sable goes by the state alone. */
    public static final IntegerProperty WEIGHT = IntegerProperty.create("weight", 0, 15);
    /** The first step's weight in kpg, and how much more the next one is; as in data/create_aerospace/physics_block_properties/airframe.json. */
    public static final double LIGHTEST = 0.2, STEP = 1.28;
    /** What a block of hoop weighs. */
    private static final double PER_BLOCK = 0.02;

    @SuppressWarnings("this-escape") // the usual default-state call; nothing reads a half-built block
    public AirframeBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AeroPanelBlock.FACING, Direction.UP).setValue(AeroPanelBlock.ROLL, 0).setValue(AeroPanelBlock.MIRRORED, false).setValue(WEIGHT, weight(AirframeData.DEFAULT, false, false)));
    }

    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.WOOD).strength(1.5F, 3.0F).sound(SoundType.WOOD).ignitedByLava();
    }

    /** One can see through a spacer. */
    public static Properties spacerProperties() {
        return defaultProperties().noOcclusion().isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false);
    }

    /** The step nearest to what a frame with this data weighs; an end sleeps while there is a bay on its side. */
    static int weight(AirframeData data, boolean bay, boolean otherBay) {
        double girth = data.hoop().girth() + (!bay && data.end(true) instanceof AirframeData.End e ? e.outline().girth() : 0) + (!otherBay && data.end(false) instanceof AirframeData.End e ? e.outline().girth() : 0);
        return Mth.clamp((int) Math.round(Math.log((LIGHTEST + PER_BLOCK * girth) / LIGHTEST) / Math.log(STEP)), 0, 15);
    }

    @Override
    protected MapCodec<AirframeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AeroPanelBlock.FACING, AeroPanelBlock.ROLL, AeroPanelBlock.MIRRORED, WEIGHT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AirframeBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, AerospaceRegistry.AIRFRAME_ENTITY.get(), level.isClientSide ? (l, p, s, f) -> f.clientTick() : (l, p, s, f) -> f.serverTick());
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    // ---- which way it stands -----------------------------------------------------------------------------------------

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return inRow(context.getLevel(), context.getClickedPos(), context.getHorizontalDirection());
    }

    /** As the nearest frame in line stands; else along the row there, upright rows with their top side to who builds them. */
    BlockState inRow(Level level, BlockPos pos, Direction look) {
        BlockState there = level.getBlockState(pos), like = AirframeRow.isFrame(there) ? there : AirframeRow.nearest(level, pos);
        if (like != null) {
            return like.setValue(WEIGHT, defaultBlockState().getValue(WEIGHT));
        }
        Direction.Axis axis = AirframeRow.axis(level, pos, look.getAxis());
        Direction up = axis.isVertical() ? look.getOpposite() : Direction.UP;
        Direction across = Direction.get(Direction.AxisDirection.POSITIVE, axis.isVertical() ? look.getClockWise().getAxis() : axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
        return defaultBlockState().setValue(AeroPanelBlock.FACING, up).setValue(AeroPanelBlock.ROLL, AeroPanelFrame.rollFor(up, across));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (placer != null && level.getBlockEntity(pos) instanceof AirframeBlockEntity f && !level.isClientSide) { // null: Create's printer, whose data is there already
            f.placed();
        }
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

    /** The wrench pulls hoops: the client takes that click. Sneaking picks the frame up, as with any of Create's blocks. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.SUCCESS;
    }
}
