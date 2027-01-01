package io.github.mindbound.createaerospace.cell;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.api.schematic.requirement.SpecialBlockItemRequirement;
import com.simibubi.create.content.contraptions.ContraptionWorld;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.block.BlockSubLevelAssemblyListener;
import dev.simulated_team.simulated.index.SimBlockMovementChecks;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeItem;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.world.AuxiliaryLightManager;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * A cell of a hull: a block with flat pieces of skin in it ({@link CellBlockEntity}). FACING points out of the hull, and DEPTH says how far out the skin lies: from the cell's
 * inner side to there the block is solid to whoever goes by the state alone, as Sable's engine and Create's contraptions do, and to everybody until the pieces have come.
 * People and rays meet the pieces themselves. What a block can only answer once, how hard it is or how slippery, is the answer of the material that most of its skin shows.
 */
public class CellBlock extends BaseEntityBlock implements TransformableBlock, BlockSubLevelAssemblyListener, LiquidBlockContainer, SpecialBlockItemRequirement {

    private static final MapCodec<CellBlock> CODEC = simpleCodec(CellBlock::new);
    /** A DEPTH: closed skin past an edge of the hull. The hull is closed without it, so it weighs nothing and Sable's engine finds nothing there; but rain stops at it. */
    public static final int SKIN_ONLY = 9;
    /** The DEPTH of a floor over the place where the ground was: as thin as a cell may be. */
    public static final int FLOOR = 2;
    /** Steps of two pixels; 0: nothing is there, most of its skin is open panels. Or {@link #SKIN_ONLY}. */
    public static final IntegerProperty DEPTH = IntegerProperty.create("depth", 0, SKIN_ONLY);
    private static final VoxelShape[][] SLABS = new VoxelShape[6][SKIN_ONLY + 1], FACES = new VoxelShape[6][3];
    /** Where a mob's body is as it walks through the middle of a cell, over what it can step onto. */
    private static final VoxelShape WALKER = box(3, 9, 3, 13, 16, 13);

    static {
        for (Direction out : Direction.values()) {
            for (int depth = 0; depth <= SKIN_ONLY; depth++) {
                SLABS[out.ordinal()][depth] = depth == 0 || depth == SKIN_ONLY ? Shapes.empty() : slab(out, 0, Math.min(depth / 8.0, 0.995)); // never a whole cube: the game and Sable treat those otherwise
            }
            FACES[out.ordinal()][0] = Shapes.empty();
            FACES[out.ordinal()][1] = Shapes.or(slab(out, 0, 1 / 16.0), slab(out, 15 / 16.0, 1));
            FACES[out.ordinal()][2] = Shapes.or(FACES[out.ordinal()][1], slab(Direction.UP, 15 / 16.0, 1));
        }
    }

    private static VoxelShape slab(Direction out, double from, double to) {
        boolean positive = out.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        double a = positive ? from : 1 - to, b = positive ? to : 1 - from;
        return switch (out.getAxis()) {
            case X -> Shapes.create(a, 0, 0, b, 1, 1);
            case Y -> Shapes.create(0, a, 0, 1, b, 1);
            case Z -> Shapes.create(0, 0, a, 1, 1, b);
        };
    }

    @SuppressWarnings("this-escape") // the usual default-state call; nothing reads a half-built block
    public CellBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(AeroPanelBlock.FACING, Direction.UP).setValue(AeroPanelBlock.ROLL, 0).setValue(AeroPanelBlock.MIRRORED, false).setValue(DEPTH, 8));
    }

    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.WOOL).strength(0.8F).sound(SoundType.WOOL).noOcclusion().dynamicShape().forceSolidOn().noLootTable().pushReaction(PushReaction.BLOCK)
                .isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false).isValidSpawn((s, l, p, t) -> false);
    }

    /** Create stops at blocks that pistons can't push. */
    public static void setUp() {
        BlockMovementChecks.registerMovementAllowedCheck((state, level, pos) -> isCell(state) ? BlockMovementChecks.CheckResult.SUCCESS : BlockMovementChecks.CheckResult.PASS);
        SimBlockMovementChecks.registerAdditionalBlocks(CellBlock::along);
        NeoForge.EVENT_BUS.addListener((BlockEvent.BreakEvent event) -> { // in the middle of a wide opening no cell beside it hears of it
            if (event.getLevel() instanceof ServerLevel level && !isCell(event.getState()) && Sable.HELPER.getContaining(level, event.getPos()) != null) {
                Hull.around(level, event.getPos(), event.getPos()).stream().flatMap(c -> owners(level, c.getBlockPos()).stream()).distinct().forEach(o -> Hull.refill(level, o, event.getPos(), false));
            }
        });
        Hull.setUp();
    }

    /**
     * The side of a cell that a click on it is for. A slope is met in steps: a click at the side of a step is meant for the skin, or it would put a block into the next cell of the
     * hull and a lever where nothing holds it.
     *
     * @param from the way from what was hit to the eye
     */
    public static Direction side(Level level, BlockPos pos, Direction hit, Vec3 from) {
        Direction out = level.getBlockState(pos).getValue(AeroPanelBlock.FACING), side = from.dot(Vec3.atLowerCornerOf(out.getNormal())) > 0 ? out : out.getOpposite();
        return isCell(level.getBlockState(pos.relative(side))) ? hit : side; // an edge of the hull, seen from beside it
    }

    /** Whether it is a block one can bump into. */
    private static boolean isBody(ItemStack stack) {
        return stack.getItem() instanceof BlockItem b && !b.getBlock().defaultBlockState().getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    /**
     * What has to come along with a block whatever is between them: a frame's cells, and with a cell its frames, if none of them has come yet: where a bearing or another body parts them, the cells
     * they share go with the first. The sides of a hull touch along edges only, which Create doesn't look over.
     */
    public static List<BlockPos> along(BlockState state, Level level, BlockPos pos, Set<BlockPos> visited) {
        List<BlockPos> out = isCell(state) ? owners(level, pos) : AirframeRow.isFrame(state) && level instanceof ServerLevel server ? Hull.laidBy(server, pos) : List.of();
        return isCell(state) && out.stream().anyMatch(visited::contains) ? List.of() : out.stream().filter(p -> !visited.contains(p)).toList();
    }

    /** The frames whose skin a cell holds. */
    public static List<BlockPos> owners(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof CellBlockEntity c && c.pieces() instanceof Pieces p
                ? p.skins().stream().map(k -> pos.offset(k.owner())).distinct().filter(o -> level.getBlockEntity(o) instanceof AirframeBlockEntity).toList() : List.of();
    }

    public static boolean isCell(BlockState state) {
        return state.is(AerospaceRegistry.CELL);
    }

    @Override
    protected MapCodec<CellBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AeroPanelBlock.FACING, AeroPanelBlock.ROLL, AeroPanelBlock.MIRRORED, DEPTH);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CellBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    // ---- what it is to whom ------------------------------------------------------------------------------------------

    /** Solid by the state alone, for those who don't ask about a place. */
    public static VoxelShape slab(BlockState state) {
        return SLABS[state.getValue(AeroPanelBlock.FACING).ordinal()][state.getValue(DEPTH)];
    }

    private static VoxelShape shape(BlockState state, BlockGetter level, BlockPos pos, boolean aimed) {
        // Sable asks about a state at this very constant, in the real level: looked up there, the chunk at the world's origin would be loaded.
        // Create: Atmospherics looks in the chunk for the holes that water comes in by: to it a cell of open panels is one, whatever a neighbor's skin has in it
        return pos != BlockPos.ZERO && !(level instanceof ContraptionWorld) && !(level instanceof LevelChunk) && level.getBlockEntity(pos) instanceof CellBlockEntity c && c.pieces() instanceof Pieces p ? aimed ? p.aimed() : p.shape() : slab(state);
    }

    /** The crosshair of someone with a wrench, the Rigging Tool, a cover, a frame or a spacer in the main hand goes through: that hand is for the row, engines and wires inside. */
    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return context instanceof EntityCollisionContext c && c.getEntity() instanceof Player p && isForTheRow(p.getMainHandItem()) ? Shapes.empty() : shape(state, level, pos, true);
    }

    private static boolean isForTheRow(ItemStack stack) {
        return stack.is(Tags.Items.TOOLS_WRENCH) || RiggingTool.isTool(stack) || stack.is(AerospaceRegistry.AIRFRAME_COVER) || stack.getItem() instanceof AirframeItem;
    }

    /** An open panel's cell makes room for any block; a closed one for what belongs in a hull: a row that goes on, and a wing's root. */
    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
        return (isFloor(state, context.getLevel(), context.getClickedPos()) ? isBody(context.getItemInHand()) : state.getValue(DEPTH) == 0) || context.getItemInHand().getItem() instanceof AirframeItem || context.getItemInHand().is(AerospaceRegistry.AERO_PANEL_ITEM);
    }

    /** A bucket asks this first. */
    @Override
    protected boolean canBeReplaced(BlockState state, Fluid fluid) {
        return false;
    }

    /** Whether it closes a hull that was built right on the ground, in the lowest of the room, or would but for an open side: a seat still goes in there, but no lever, or the hull would be open. */
    private static boolean isFloor(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(AeroPanelBlock.FACING) == Direction.UP && state.getValue(DEPTH) <= FLOOR && level.getBlockEntity(pos) instanceof CellBlockEntity c && c.pieces() instanceof Pieces p && p.isUnder();
    }

    /** A block that stood in the hull's place is gone: the skin closes there, or was shot open. */
    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moved) {
        super.neighborChanged(state, level, pos, block, from, moved);
        if (level instanceof ServerLevel server && level.getBlockState(from).canBeReplaced()) {
            List<Pieces.Skin> behind = level.getBlockEntity(pos) instanceof CellBlockEntity c && c.pieces() instanceof Pieces p ? p.skins().stream().filter(Pieces.Skin::isTaken).toList() : List.of();
            if (!behind.isEmpty() || !(block instanceof CellBlock) && level.getBlockState(from).isAir() && Sable.HELPER.getContaining(level, from) != null) {
                boolean shot = behind.stream().anyMatch(k -> pos.offset(k.at()).equals(from)) && Hull.isShot(server, from); // redstone dust close by tells of any air beside it
                owners(level, pos).forEach(o -> Hull.refill(server, o, from, shot));
            }
        }
    }

    /** What stands open lets a piston's door through, and the cell is back once that has gone; closed skin stops it. */
    @Override
    public @Nullable PushReaction getPistonPushReaction(BlockState state) {
        return state.getValue(DEPTH) == 0 ? PushReaction.DESTROY : null;
    }

    /** Water stops at an open doorway, too, or it would wash the cell away. */
    @Override
    public boolean canPlaceLiquid(@Nullable Player player, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        return false;
    }

    @Override
    public boolean placeLiquid(LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        return false;
    }

    /** A blow makes a hole that stays: the cell is there for nobody then. */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest, FluidState fluid) {
        if (owners(level, pos).isEmpty()) {
            return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        }
        if (level instanceof ServerLevel server) {
            Hull.cut(server, pos);
        }
        return false;
    }

    /** There is no such item: a hull is made of covers. */
    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return AerospaceRegistry.AIRFRAME_COVER.toStack();
    }

    /** Those covers are what a schematic asks for. */
    @Override
    public ItemRequirement getRequiredItems(BlockState state, @Nullable BlockEntity entity) {
        return ItemRequirement.NONE;
    }

    /** Sable sets a landing craft's blocks over whatever is there: what stands in a doorway or a hole comes back, and a cell that has lost all its skin doesn't land. */
    @Override
    public void beforeMove(ServerLevel from, ServerLevel to, BlockState state, BlockPos old, BlockPos pos) {
        under = null;
        if (slab(state).isEmpty() && !to.isEmptyBlock(pos)) { // nothing kept the craft from lying there
            BlockEntity there = to.getBlockEntity(pos);
            under = new Under(to.getBlockState(pos), there == null ? null : there.saveWithFullMetadata(to.registryAccess()));
            Clearable.tryClear(there); // or it drops what it holds
        }
    }

    @Override
    public void afterMove(ServerLevel from, ServerLevel to, BlockState state, BlockPos old, BlockPos pos) {
        Under was = under;
        under = null;
        boolean empty = from.getBlockEntity(old) instanceof CellBlockEntity c && c.pieces() != null && owners(from, old).isEmpty() && Sable.HELPER.getContaining(to, pos) == null;
        if (empty || was != null && !was.state.canBeReplaced()) {
            // not the level's own way: Sable has it note down what is set, and that would be taken for the work of the next player who puts a block
            to.getChunkAt(pos).setBlockState(pos, was == null ? Blocks.AIR.defaultBlockState() : was.state, false);
            if (was != null && was.data != null && to.getBlockEntity(pos) instanceof BlockEntity there) {
                there.loadWithComponents(was.data, to.registryAccess());
            }
        }
    }

    private record Under(BlockState state, @Nullable CompoundTag data) {}

    private static @Nullable Under under; // while one block is moved, on the server's thread

    /** With another block in its place, or gone with a craft that its body isn't part of, the body lays its skin anew. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        if ((moved || !now.isAir()) && !isCell(now) && level instanceof ServerLevel) {
            owners(level, pos).forEach(p -> Hull.layAnew(level, p));
        }
        if ((!moved || Sable.HELPER.getContaining(level, pos) != null) && (now.isAir() || !now.getFluidState().isEmpty()) && level instanceof ServerLevel server) { // what falls off a craft is moved to one of its own
            Hull.lost(server, pos, state.getValue(DEPTH));
        }
        super.onRemove(state, level, pos, now, moved);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape(state, level, pos, false);
    }

    /** Things hang and stand on it inside and outside, all over. */
    @Override
    protected VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
        int depth = state.getValue(DEPTH);
        return FACES[state.getValue(AeroPanelBlock.FACING).ordinal()][depth == SKIN_ONLY ? 2 : Mth.sign(depth)]; // an edge of the hull is under a door in an opening, too, whichever way it faces
    }

    // light: by the state, as the light's own thread has no block entities

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1;
    }

    @Override
    protected boolean isCollisionShapeFullBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return false;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return state.getValue(DEPTH) == 0;
    }

    /** At the edge of a doorway some of the skin is closed: a mob doesn't try there. */
    @Override
    public @Nullable PathType getBlockPathType(BlockState state, BlockGetter level, BlockPos pos, @Nullable Mob mob) {
        return state.getValue(DEPTH) == 0 && Shapes.joinIsNotEmpty(shape(state, level, pos, false), WALKER, BooleanOp.AND) ? PathType.BLOCKED : super.getBlockPathType(state, level, pos, mob);
    }

    // ---- its material ------------------------------------------------------------------------------------------------

    // as Copycats+ hands a copycat's through. Weight isn't among it, there or here: Sable knows only a block's state
    private static @Nullable BlockState material(BlockGetter level, BlockPos pos) {
        return pos != BlockPos.ZERO && !(level instanceof ContraptionWorld) && level.getBlockEntity(pos) instanceof CellBlockEntity c && c.pieces() instanceof Pieces p && p.main() instanceof Block b && !(b instanceof CellBlock) ? b.defaultBlockState() : null; // itself: only a doctored save says so
    }

    @Override
    public SoundType getSoundType(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
        return material(level, pos) instanceof BlockState m ? m.getSoundType(level, pos, entity) : super.getSoundType(state, level, pos, entity);
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return material(level, pos) instanceof BlockState m ? m.getDestroyProgress(player, level, pos) : super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    public boolean canHarvestBlock(BlockState state, BlockGetter level, BlockPos pos, Player player) {
        return material(level, pos) instanceof BlockState m ? m.canHarvestBlock(level, pos, player) : super.canHarvestBlock(state, level, pos, player);
    }

    @Override
    public float getExplosionResistance(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        return material(level, pos) instanceof BlockState m ? m.getExplosionResistance(level, pos, explosion) : super.getExplosionResistance(state, level, pos, explosion);
    }

    @Override
    public float getFriction(BlockState state, LevelReader level, BlockPos pos, @Nullable Entity entity) {
        return material(level, pos) instanceof BlockState m ? m.getFriction(level, pos, entity) : super.getFriction(state, level, pos, entity);
    }

    @Override
    public MapColor getMapColor(BlockState state, BlockGetter level, BlockPos pos, MapColor color) {
        return material(level, pos) instanceof BlockState m ? m.getMapColor(level, pos) : super.getMapColor(state, level, pos, color);
    }

    @Override
    public float getEnchantPowerBonus(BlockState state, LevelReader level, BlockPos pos) {
        return material(level, pos) instanceof BlockState m ? m.getEnchantPowerBonus(level, pos) : super.getEnchantPowerBonus(state, level, pos);
    }

    @Override
    public boolean canEntityDestroy(BlockState state, BlockGetter level, BlockPos pos, Entity entity) {
        return material(level, pos) instanceof BlockState m ? m.canEntityDestroy(level, pos, entity) : super.canEntityDestroy(state, level, pos, entity);
    }

    @Override
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, float distance) {
        if (material(level, pos) instanceof BlockState m) {
            m.getBlock().fallOn(level, m, pos, entity, distance);
        } else {
            super.fallOn(level, state, pos, entity, distance);
        }
    }

    /** The dust of a fall is sent without a place, so the material sends its own. */
    @Override
    public boolean addLandingEffects(BlockState state, ServerLevel level, BlockPos pos, BlockState same, LivingEntity entity, int count) {
        if (material(level, pos) instanceof BlockState m) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, m), entity.getX(), entity.getY(), entity.getZ(), count, 0, 0, 0, 0.15);
            return true;
        }
        return false;
    }

    @Override
    public boolean hasDynamicLightEmission(BlockState state) {
        return true;
    }

    /** Kept beside the chunk ({@link CellBlockEntity}), as a cockpit plate's: the light's own thread has no block entities. */
    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        return level.getAuxLightManager(pos) instanceof AuxiliaryLightManager lights ? lights.getLightAt(pos) : 0;
    }

    // ---- turned ------------------------------------------------------------------------------------------------------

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
}
