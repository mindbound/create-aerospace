package io.github.mindbound.createaerospace.cockpit;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.behaviour.display.DisplayTarget;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.content.contraptions.ContraptionWorld;
import com.simibubi.create.content.contraptions.StructureTransform;
import dev.mccastle91.createcontrolling.compat.create.WrenchablePanelBlock;
import dev.mccastle91.createcontrolling.compat.create.contraption.ConsoleMovement;
import dev.mccastle91.createcontrolling.compat.create.contraption.ConsoleMovingInteraction;
import dev.mccastle91.createcontrolling.panel.ConsoleShape;
import dev.mccastle91.createcontrolling.panel.ConsoleShapes;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.registry.CCContent;
import dev.mccastle91.createcontrolling.util.BlockSpace;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.world.AuxiliaryLightManager;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Up to four thin consoles of Control Panels in one block, each on another of its sides ({@link #piecesShareFace}): a cockpit's floor, back and sides. The block's state is the first
 * plate's, the others keep theirs in {@link PlateBlockEntity}.
 */
public class PlateBlock extends WrenchablePanelBlock implements TransformableBlock {

    /** Which way the craft's nose is for whoever reads the plate; the same for all plates of a block. */
    public static final DirectionProperty AHEAD = DirectionProperty.create("ahead", Direction.Plane.HORIZONTAL);
    /** How thick a plate is, and how many share a block at most. */
    static final double THICK = 2 / 16.0;
    static final int MOST = 4;

    private static final MapCodec<PlateBlock> CODEC = simpleCodec(PlateBlock::new);

    @SuppressWarnings("this-escape") // the usual default-state call; nothing reads a half-built block
    public PlateBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(MIRRORED, false).setValue(AHEAD, Direction.NORTH));
    }

    /** As Control Panels' consoles, and with a shape looked up each time, or the game takes all of them for one plate on the floor. */
    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.STONE).strength(1.5F).sound(SoundType.NETHERITE_BLOCK).noOcclusion().dynamicShape();
    }

    /** No: or whenever a block is loaded, synced or turned, Control Panels puts all its plates on the first one's side. */
    @Override
    protected boolean piecesShareFace() {
        return false;
    }

    @Override
    protected MapCodec<? extends PanelBlock> codec() {
        return CODEC;
    }

    @Override
    protected BlockEntityType<? extends PanelBlockEntity> blockEntityType() {
        return AerospaceRegistry.COCKPIT_PLATE_ENTITY.get();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACE, FACING, CONNECT_N, CONNECT_S, CONNECT_W, CONNECT_E, MIRRORED, AHEAD); // no diagonals: they only finish the frame where four consoles meet
    }

    /** What Control Panels does for its own consoles by name; that plates go with what they stand on, and with plates they go on into; and that they are put down with the blocks, before what hangs on them. */
    public static void setUp() {
        PlateBlock plate = AerospaceRegistry.COCKPIT_PLATE.get();
        DisplayTarget.BY_BLOCK.register(plate, CCContent.CONSOLE_DISPLAY_TARGET.get());
        MovementBehaviour.REGISTRY.register(plate, new ConsoleMovement());
        MovingInteractionBehaviour.REGISTRY.register(plate, new ConsoleMovingInteraction());
        BlockMovementChecks.registerAttachedCheck((state, level, pos, toward) -> !state.is(plate) ? BlockMovementChecks.CheckResult.PASS : BlockMovementChecks.CheckResult.of(
                level.getBlockEntity(pos) instanceof PlateBlockEntity plates && (plates.has(toward) || level.getBlockEntity(pos.relative(toward)) instanceof PlateBlockEntity next
                        && plates.sides().stream().anyMatch(s -> s.getAxis() != toward.getAxis() && next.has(s)))));
        BlockMovementChecks.registerBrittleCheck(state -> state.is(plate) ? BlockMovementChecks.CheckResult.FAIL : BlockMovementChecks.CheckResult.PASS);
    }

    // ---- which side a plate is on ------------------------------------------------------------------------------------

    /** The side of the block a plate lies against. */
    static Direction side(BlockState plate) {
        return switch (plate.getValue(FACE)) {
            case FLOOR -> Direction.DOWN;
            case CEILING -> Direction.UP;
            case WALL -> plate.getValue(FACING).getOpposite();
        };
    }

    /** A plate against a side; one that lies is read by someone who looks ahead. */
    static BlockState on(BlockState like, Direction side, Direction ahead) {
        return (switch (side) {
            case DOWN -> like.setValue(FACE, AttachFace.FLOOR).setValue(FACING, ahead);
            case UP -> like.setValue(FACE, AttachFace.CEILING).setValue(FACING, ahead);
            default -> like.setValue(FACE, AttachFace.WALL).setValue(FACING, side.getOpposite());
        }).setValue(AHEAD, ahead);
    }

    /** How deep in the block a place lies, seen from one of its sides: 0 there, 1 on the opposite one. */
    static double depth(Vec3 inBlock, Direction side) {
        return 0.5 - (inBlock.x - 0.5) * side.getStepX() - (inBlock.y - 0.5) * side.getStepY() - (inBlock.z - 0.5) * side.getStepZ();
    }

    // ---- placing -----------------------------------------------------------------------------------------------------

    /** Which plate of its block one is, as a pilot sees it. */
    public static String name(BlockState plate) {
        Direction side = side(plate), ahead = plate.getValue(AHEAD);
        return side == Direction.DOWN ? "floor" : side == Direction.UP ? "ceiling" : side == ahead ? "front" : side == ahead.getClockWise() ? "right" : side == ahead.getCounterClockWise() ? "left" : "back";
    }

    /** Where a plate goes. @param covers whether a part lies where it meets another one, so that it can't */
    public record Place(BlockPos pos, BlockState state, boolean covers) {}

    /**
     * Where a click with a plate in hand puts it, null: nowhere. From inside a block with plates, on the edge nearest to the click of the plate that was hit; over a plate's outer rim, on with
     * it in the next block; else against what was clicked, into a block that may hold plates already. What is outlined and what the server does both come from here.
     */
    public static @Nullable Place at(BlockPlaceContext click) {
        Level level = click.getLevel();
        BlockPos cell = click.getClickedPos();
        if (hit(click) instanceof PlateBlockEntity plates && !isOuter(inside(click, plates), click.getClickedFace())) {
            return in(plates, plates.edgeAt(inside(click, plates)), click.getItemInHand());
        }
        BlockState state = AerospaceRegistry.COCKPIT_PLATE.get().getStateForPlacement(click);
        if (state == null) {
            return null;
        }
        return level.getBlockEntity(cell) instanceof PlateBlockEntity plates ? in(plates, side(state), click.getItemInHand()) : click.canPlace() && isFree(level, cell, state) ? new Place(cell, state, false) : null;
    }

    private static @Nullable Place in(PlateBlockEntity plates, Direction side, ItemStack stack) {
        if (plates.has(side) || plates.consoles().size() == MOST) {
            return null;
        }
        BlockState first = plates.getBlockState(), state = on(AerospaceRegistry.COCKPIT_PLATE.get().defaultBlockState().setValue(MIRRORED, first.getValue(MIRRORED)), side, first.getValue(AHEAD));
        return isFree(Objects.requireNonNull(plates.getLevel()), plates.getBlockPos(), state) ? new Place(plates.getBlockPos(), state, plates.covers(state, stack)) : null;
    }

    /** Whether nobody stands where a plate would be. */
    private static boolean isFree(Level level, BlockPos pos, BlockState plate) {
        return level.isUnobstructed(null, alone(plate).move(pos.getX(), pos.getY(), pos.getZ()));
    }

    /** The plates that were clicked, if any. */
    static @Nullable PlateBlockEntity hit(BlockPlaceContext click) {
        BlockPos pos = click.replacingClickedOnBlock() ? click.getClickedPos() : click.getClickedPos().relative(click.getClickedFace().getOpposite());
        return click.getLevel().getBlockEntity(pos) instanceof PlateBlockEntity plates ? plates : null;
    }

    private static Vec3 inside(BlockPlaceContext click, PlateBlockEntity plates) {
        return BlockSpace.point(click.getLevel(), plates.getBlockPos(), click.getClickLocation()).subtract(Vec3.atLowerCornerOf(plates.getBlockPos()));
    }

    private static boolean isOuter(Vec3 inBlock, Direction face) {
        return depth(inBlock, face) < 1.0E-4;
    }

    /** Against what was clicked, as a console: one on a wall says that ahead is into the wall. Over a plate's rim: as that plate stands. */
    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) {
            return null;
        }
        if (hit(context) instanceof PlateBlockEntity plates && plates.rimAt(inside(context, plates), context.getClickedFace()) instanceof BlockState plate) {
            return on(state, side(plate), plate.getValue(AHEAD));
        }
        return state.setValue(AHEAD, state.getValue(FACE) == AttachFace.WALL ? state.getValue(FACING).getOpposite() : state.getValue(FACING));
    }

    /** A plate beside one that isn't the first of its block isn't told by it that they join. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) {
            refreshConnections(level, pos);
        }
    }

    /** With a plate in hand no part takes the click: the item does. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return stack.getItem() instanceof PlateItem ? ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION : super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    // ---- shape -------------------------------------------------------------------------------------------------------

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return level instanceof ContraptionWorld || level.getBlockEntity(pos) instanceof PanelBlockEntity ? super.getShape(state, level, pos, context) : alone(state);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // Sable asks about a state at this very constant, in the real level: looked up there, the chunk at the world's origin would be loaded.
        // shortcut: on Create's contraptions only the first plate is solid, as they ask by the state; the others' are in the contraption's own data, once someone misses them
        return pos != BlockPos.ZERO && !(level instanceof ContraptionWorld) && level.getBlockEntity(pos) instanceof PanelBlockEntity ? super.getCollisionShape(state, level, pos, context) : alone(state);
    }

    // Asked by the state alone, as Sable's engine does, a console says it lies on the floor.
    public static VoxelShape alone(BlockState state) {
        return ConsoleShapes.collision(state, ConsoleShape.FLAT);
    }

    // ---- light, from Panel Lights

    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return true;
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        AuxiliaryLightManager lights = level.getAuxLightManager(pos);
        return lights == null ? 0 : lights.getLightAt(pos);
    }

    /** Consoles are tilted so; plates stay flat, and as they were put. Create's own answer would turn the first one. */
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.FAIL;
    }

    // ---- turning -----------------------------------------------------------------------------------------------------

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return super.rotate(state, rotation).setValue(AHEAD, rotation.rotate(state.getValue(AHEAD)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return super.mirror(state, mirror).setValue(AHEAD, mirror.mirror(state.getValue(AHEAD)));
    }

    /**
     * As Create turns blocks, about a level axis too: a plate goes with its side of the block and lies there as one that is put there would, as consoles know no other ways. Where the nose
     * comes to point down or up, ahead stays where it was: so all plates of a block agree, and turned back they are as before.
     */
    @Override
    public BlockState transform(BlockState state, StructureTransform transform) {
        if (transform.mirror != null) {
            state = mirror(state, transform.mirror);
        }
        if (transform.rotationAxis == null) {
            return state;
        }
        Direction nose = transform.rotateFacing(state.getValue(AHEAD));
        return on(state, transform.rotateFacing(side(state)), nose.getAxis().isHorizontal() ? nose : state.getValue(AHEAD));
    }
}
