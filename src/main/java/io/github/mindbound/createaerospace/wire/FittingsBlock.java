package io.github.mindbound.createaerospace.wire;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.api.schematic.requirement.SpecialBlockItemRequirement;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Small parts of a wire drive on a block's face, up to 16 to a face ({@link FittingsBlockEntity}): hooks that lead control wires around corners, and what
 * pulls them: a servo, a control stick, rudder pedals. The state has the aero panel's own frame ({@link AeroPanelFrame}), so whatever turns or mirrors the block turns the
 * parts and leaves its data alone.
 *
 * <p>It collides as a plate one pixel thick, which isn't drawn: a block that nothing can touch has no mass to Sable, which then drops a second copy
 * of it when a craft is taken apart, and Create's contraptions leave it behind.
 */
public class FittingsBlock extends BaseEntityBlock implements IWrenchable, TransformableBlock, SpecialBlockItemRequirement {

    private static final MapCodec<FittingsBlock> CODEC = simpleCodec(FittingsBlock::new);
    private static final Map<Direction, VoxelShape> PLATES = new EnumMap<>(Direction.class);

    static {
        PLATES.put(Direction.UP, Block.box(0, 0, 0, 16, 1, 16));
        PLATES.put(Direction.DOWN, Block.box(0, 15, 0, 16, 16, 16));
        PLATES.put(Direction.SOUTH, Block.box(0, 0, 0, 16, 16, 1));
        PLATES.put(Direction.NORTH, Block.box(0, 0, 15, 16, 16, 16));
        PLATES.put(Direction.EAST, Block.box(0, 0, 0, 1, 16, 16));
        PLATES.put(Direction.WEST, Block.box(15, 0, 0, 16, 16, 16));
    }

    @SuppressWarnings("this-escape") // the usual default-state call; nothing reads a half-built block
    public FittingsBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AeroPanelBlock.FACING, Direction.UP).setValue(AeroPanelBlock.ROLL, 0).setValue(AeroPanelBlock.MIRRORED, false));
    }

    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.METAL).strength(0.5F).sound(SoundType.NETHERITE_BLOCK).noOcclusion()
                .forceSolidOn(); // or water washes it away
    }

    @Override
    protected MapCodec<FittingsBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AeroPanelBlock.FACING, AeroPanelBlock.ROLL, AeroPanelBlock.MIRRORED);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FittingsBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, AerospaceRegistry.FITTINGS_ENTITY.get(), level.isClientSide ? (l, p, s, f) -> f.clientTick() : (l, p, s, f) -> f.serverTick());
    }

    private static @Nullable FittingsBlockEntity at(BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof FittingsBlockEntity f ? f : null;
    }

    // ---- where it stands -------------------------------------------------------------------------------------------

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(AeroPanelBlock.FACING, context.getClickedFace());
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction facing = state.getValue(AeroPanelBlock.FACING);
        BlockPos under = pos.relative(facing.getOpposite());
        return level.getBlockState(under).isFaceSturdy(level, under, facing);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction from, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        return from == state.getValue(AeroPanelBlock.FACING).getOpposite() && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return PLATES.get(state.getValue(AeroPanelBlock.FACING));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape plate = PLATES.get(state.getValue(AeroPanelBlock.FACING));
        FittingsBlockEntity f = at(level, pos);
        return f == null ? plate : f.shape(plate);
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

    // Dust runs to the servo's two sides.
    @Override
    public boolean canConnectRedstone(BlockState state, BlockGetter level, BlockPos pos, @Nullable Direction toward) {
        FittingsBlockEntity f = at(level, pos);
        return f != null && f.has(Device.SERVO) && toward != null && toward.getAxis() == f.red().getAxis();
    }

    // ---- clicks ----------------------------------------------------------------------------------------------------

    /** The tile a click hits: a part's, or one of the plate's. */
    public static int tileAt(BlockState state, BlockHitResult hit) {
        Vec3 in = hit.getLocation().subtract(Vec3.atLowerCornerOf(hit.getBlockPos()))
                .subtract(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(1e-3)); // on a part's side: into the part
        return FittingsBlockEntity.tileAt(AeroPanelFrame.axes(state), in);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        FittingsBlockEntity f = at(level, pos);
        if (f == null) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        int tile = tileAt(state, hit);
        if (stack.getItem() instanceof FittingItem item) {
            if (!player.mayBuild()) {
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            }
            int beside = FittingsBlockEntity.turnOf(f.axes(), hit.getDirection());
            if (f.partAt(tile) != Wires.NONE && beside >= 0) { // on a part's side: next to it
                tile = FittingsBlockEntity.step(tile, beside);
            }
            if (!level.isClientSide) {
                if (item.put(f, tile, new UseOnContext(player, hand, hit))) {
                    level.playSound(null, pos, soundType.getPlaceSound(), SoundSource.BLOCKS, 1, 1);
                    stack.consume(1, player);
                }
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (f.partAt(tile) == Wires.NONE && player.getOffhandItem().getItem() instanceof FittingItem) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION; // the other hand puts its part there
        }
        return Wires.click(stack, level, player, hand, new Wires.Spot(pos, f.partAt(tile)));
    }

    /** Whether the player's click there changes how the servo works. With a wire part or a wrench in the other hand the click is that one's. */
    public static boolean isSwitched(Level level, Player player, BlockHitResult hit) {
        FittingsBlockEntity f = at(level, hit.getBlockPos());
        return f != null && f.partAt(tileAt(f.getBlockState(), hit)) == Wires.SERVO && player.mayBuild() && player.getMainHandItem().isEmpty()
                && !isForWiresBeside(player.getOffhandItem());
    }

    /** The same of the off hand: there the Rigging Tool is for a body's skin. */
    private static boolean isForWiresBeside(ItemStack stack) {
        return isForWires(stack) && !RiggingTool.isTool(stack);
    }

    static boolean isForWires(ItemStack stack) {
        return stack.getItem() instanceof FittingItem || stack.getItem() instanceof ControlWireItem || stack.is(AerospaceRegistry.WIRE_BEARING) || isForTurning(stack);
    }

    /** A wrench, or the Rigging Tool: no part of a wire drive. */
    static boolean isForTurning(ItemStack stack) {
        return stack.is(Tags.Items.TOOLS_WRENCH) || RiggingTool.isTool(stack);
    }

    /** A click on the stick or the pedals takes the controls, whatever else is in hand; an empty hand's on the servo, as on a comparator, sets whether it holds. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (at(level, pos) instanceof FittingsBlockEntity f && Device.of(f.partAt(tileAt(state, hit))) instanceof Device d && d != Device.SERVO
                && !isForWires(player.getMainHandItem()) && !isForWiresBeside(player.getOffhandItem()) && !player.isSecondaryUseActive() && !player.isFakePlayer()) {
            if (!level.isClientSide && f.takeControls(d, player) instanceof String why) {
                player.displayClientMessage(Component.translatable("create_aerospace." + why), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!isSwitched(level, player, hit)) {
            return InteractionResult.PASS;
        }
        if (at(level, pos) instanceof FittingsBlockEntity f && !level.isClientSide) {
            double held = f.held();
            f.setHolding(!f.isHolding());
            level.playSound(null, pos, SoundEvents.COMPARATOR_CLICK, SoundSource.BLOCKS, 0.3F, f.isHolding() ? 0.55F : 0.5F);
            player.displayClientMessage(Component.translatable("create_aerospace.servo." + (f.isHolding() ? "holding" : held == 0 ? "centering" : held > 0 ? "centering.red" : "centering.blue"),
                    String.format(Locale.ROOT, "%.1f", Math.abs(held))), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** A wrench turns a device. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        FittingsBlockEntity f = at(level, context.getClickedPos());
        if (f == null || !(Device.of(f.partAt(tileAt(state, hit(context)))) instanceof Device d)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && Wires.placed(level, context.getClickedPos(), d, () -> f.turnOn(d))) {
            IWrenchable.playRotateSound(level, context.getClickedPos());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Sneaking it takes the part looked at. */
    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        FittingsBlockEntity f = at(level, pos);
        Player player = context.getPlayer();
        int tile = tileAt(state, hit(context));
        if (f == null || player == null || f.partAt(tile) == Wires.NONE) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            takePart(level, f, tile, player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Into the player's hands, unless somebody else's claim forbids it. */
    static void takePart(Level level, FittingsBlockEntity f, int tile, Player player) {
        BlockPos pos = f.getBlockPos();
        if (!NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, f.getBlockState(), player)).isCanceled()) {
            ItemStack part = f.take(tile);
            if (!player.isCreative()) {
                player.getInventory().placeItemBackInInventory(part);
            }
            if (f.isEmpty()) {
                level.removeBlock(pos, false);
            }
            IWrenchable.playRemoveSound(level, pos);
        }
    }

    /**
     * A blow takes the part looked at, where there is none nothing; the last one goes with the block. A machine's takes all of it, and so does
     * whatever else breaks it. The server looks along its own view of the player, a tick old or (from a seat on a turned craft) quite another: then only a last part goes.
     */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
        FittingsBlockEntity f = at(level, pos);
        int tile = player.pick(player.blockInteractionRange() + 1, 1, false) instanceof BlockHitResult hit && hit.getBlockPos().equals(pos) ? tileAt(state, hit) : -1;
        if (f == null || f.isEmpty() || player.isFakePlayer() || f.isLast() && (tile < 0 || f.partAt(tile) != Wires.NONE)) {
            return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        }
        if (!level.isClientSide && f.partAt(tile) != Wires.NONE) {
            ItemStack part = f.take(tile);
            if (!player.isCreative()) {
                popResource(level, pos, part);
            }
            level.playSound(null, pos, soundType.getBreakSound(), SoundSource.BLOCKS, 1, 1);
        }
        return false;
    }

    private static BlockHitResult hit(UseOnContext context) {
        return new BlockHitResult(context.getClickLocation(), context.getClickedFace(), context.getClickedPos(), context.isInside());
    }

    // ---- items -----------------------------------------------------------------------------------------------------

    // Everything comes out here and nowhere else (not in onRemove): moved by Sable or a contraption it takes its parts along.
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof FittingsBlockEntity f ? f.parts() : List.of();
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        FittingsBlockEntity f = at(level, pos);
        return f != null && target instanceof BlockHitResult hit && Device.of(f.partAt(tileAt(state, hit))) instanceof Device d ? d.item() : new ItemStack(AerospaceRegistry.WIRE_HOOK.get());
    }

    @Override
    public ItemRequirement getRequiredItems(BlockState state, @Nullable BlockEntity entity) {
        return ItemRequirement.NONE; // the block entity asks for its parts
    }
}
