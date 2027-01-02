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
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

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
    /** What a block of hoop weighs, and a square block of skin, whatever it is made of. */
    private static final double PER_BLOCK = 0.02, PER_SQUARE = 0.02;

    @SuppressWarnings("this-escape") // the usual default-state call; nothing reads a half-built block
    public AirframeBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AeroPanelBlock.FACING, Direction.UP).setValue(AeroPanelBlock.ROLL, 0).setValue(AeroPanelBlock.MIRRORED, false).setValue(WEIGHT, weight(AirframeData.DEFAULT, 0, null, 0, null)));
    }

    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.WOOD).strength(1.5F, 3.0F).sound(SoundType.WOOD).ignitedByLava().noOcclusion().isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false); // one sees through a spacer, and a frame isn't always drawn
    }

    /** The step nearest to what a frame with this data weighs, its bays so long and to such hoops; null: no bay is there, and the body ends as the data says. */
    static int weight(AirframeData data, int one, @Nullable Outline oneHoop, int other, @Nullable Outline otherHoop) {
        double weight = LIGHTEST + PER_BLOCK * data.hoop().girth() + side(data, true, one, oneHoop) + side(data, false, other, otherHoop);
        return Mth.clamp((int) Math.round(Math.log(weight / LIGHTEST) / Math.log(STEP)), 0, 15);
    }

    private static double side(AirframeData data, boolean one, int bay, @Nullable Outline next) {
        AirframeData.End end = next == null ? data.end(one) : null;
        Outline to = next != null ? next : end != null ? end.outline() : data.hoop();
        double length = next != null ? bay / 2.0 : end != null ? end.length() / 16.0 : 0, cap = next != null ? 0 : to.width() * to.height() / 256.0;
        return (end == null ? 0 : PER_BLOCK * to.girth()) + (data.cover() == null ? 0 : PER_SQUARE * ((data.hoop().girth() + to.girth()) / 2 * length + cap));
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
        if (AirframeRow.at(level, pos) instanceof AirframeBlockEntity f) {
            return f.getBlockState().setValue(WEIGHT, defaultBlockState().getValue(WEIGHT));
        }
        Direction.Axis axis = AirframeRow.axis(level, pos, look.getAxis());
        Direction up = axis.isVertical() ? look.getOpposite() : Direction.UP;
        Direction across = Direction.get(Direction.AxisDirection.POSITIVE, axis.isVertical() ? look.getClockWise().getAxis() : axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
        return defaultBlockState().setValue(AeroPanelBlock.FACING, up).setValue(AeroPanelBlock.ROLL, AeroPanelFrame.rollFor(up, across));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (level.getBlockEntity(pos) instanceof AirframeBlockEntity f && !level.isClientSide) {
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

    /** The wrench pulls hoops: the client takes that click. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.SUCCESS;
    }

    /** Takes a frame's cover off; a bare one is picked up, as any of Create's blocks. */
    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        if (!(level.getBlockEntity(context.getClickedPos()) instanceof AirframeBlockEntity f) || f.getData().cover() == null) {
            return IWrenchable.super.onSneakWrenched(state, context);
        }
        if (level instanceof ServerLevel) {
            f.setData(f.getData().withCover(null));
            if (context.getPlayer() instanceof Player player && !player.hasInfiniteMaterials()) {
                player.getInventory().placeItemBackInInventory(AerospaceRegistry.AIRFRAME_COVER.toStack());
            }
            level.playSound(null, f.getBlockPos(), SoundEvents.WOOL_BREAK, SoundSource.BLOCKS, 1, 1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    // its skin goes once the tick is over: a move takes a frame away before the cells round it, and what hangs on those would drop
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        if (!now.is(this) && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof AirframeBlockEntity f && f.isWalled()) {
            server.getServer().tell(new TickTask(0, () -> Hull.leave(server, pos)));
        }
        if (!moved && now.isAir() && level instanceof ServerLevel server) {
            Hull.gone(server, pos); // behind another block of the row nobody else would notice
        }
        if (!moved && !now.is(this) && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof AirframeBlockEntity f) {
            f.parts.handOver(server);
        }
        super.onRemove(state, level, pos, now, moved);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        if (!drops.isEmpty() && params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof AirframeBlockEntity f && f.isCovered()) { // empty: blown up
            drops.add(AerospaceRegistry.AIRFRAME_COVER.toStack());
        }
        return drops;
    }
}
