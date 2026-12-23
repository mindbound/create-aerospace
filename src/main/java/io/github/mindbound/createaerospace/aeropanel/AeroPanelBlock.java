package io.github.mindbound.createaerospace.aeropanel;

import com.copycatsplus.copycats.foundation.copycat.CCCopycatBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.CCWaterloggedCopycatBlock;
import com.simibubi.create.content.contraptions.StructureTransform;
import dev.ryanhcode.sable.api.block.BlockSubLevelAssemblyListener;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The aero panel: a copycat plate whose surface follows a 9 x 9 grid of heights kept in its block entity
 * ({@link AeroPanelShape}). FACING is the way its top surface points (the clicked face when placed); ROLL and
 * MIRRORED turn the grid in its plane ({@link AeroPanelFrame}), so the grid turns with the block whatever turns it.
 * Panels beside each other in one plane share their edge points ({@link AeroPanelSharing}).
 * It collides as a 2-pixel band across the middle of the cell, never hides a neighbour's faces and never connects
 * textures.
 */
public class AeroPanelBlock extends CCWaterloggedCopycatBlock implements BlockSubLevelAssemblyListener {

    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    /** Quarter turns of the grid about FACING (u toward v). */
    public static final IntegerProperty ROLL = IntegerProperty.create("roll", 0, 3);
    /** The grid's u axis reversed. */
    public static final BooleanProperty MIRRORED = BooleanProperty.create("mirrored");
    /** What a flap makes of the panel ({@link WingFlaps}, which alone sets it). */
    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    /**
     * A panel is at home, or its flap is out: then it keeps its cell, data and material but is neither seen nor touched,
     * and what turns is a craft made of copies of such panels, its skin. A skin holds nothing: it can be thrown away.
     */
    public enum Part implements StringRepresentable {
        HOME, OUT, SKIN;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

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
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP).setValue(ROLL, 0).setValue(MIRRORED, false)
                .setValue(PART, Part.HOME));
    }

    /** The properties Copycats+ Additions gives its copycats. */
    public static Properties defaultProperties() {
        return Properties.of().mapColor(MapColor.METAL).strength(1.0F, 6.0F).sound(SoundType.NETHERITE_BLOCK)
                .noOcclusion().forceSolidOn();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder.add(FACING, ROLL, MIRRORED, PART));
    }

    // Placed against the side of another panel (a face in its plane), a panel continues it: the same FACING, roll and
    // mirror, so the two share their edge. Otherwise FACING is the clicked face, and on a floor or ceiling the chord
    // (u, leading edge at i = 0) runs along the player's look, leading edge ahead.
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        BlockState placed = super.getStateForPlacement(context);
        BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(face.getOpposite()));
        if (against.getBlock() instanceof AeroPanelBlock && face.getAxis() != against.getValue(FACING).getAxis()) {
            return placed.setValue(FACING, against.getValue(FACING)).setValue(ROLL, against.getValue(ROLL))
                    .setValue(MIRRORED, against.getValue(MIRRORED));
        }
        int roll = face.getAxis().isVertical() ? AeroPanelFrame.rollFor(face, context.getHorizontalDirection().getOpposite()) : 0;
        return placed.setValue(FACING, face).setValue(ROLL, Math.max(roll, 0));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        // A panel a player places starts flat and takes the points it shares from its neighbours, so a wing stays
        // closed. Not when the shape came with it: Create's schematic printer (placer null) and items carrying block
        // entity data load it before this runs.
        if (placer != null && !level.isClientSide
                && !stack.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY).contains(AeroPanelShapeNbt.TAG)
                && level.getBlockEntity(pos) instanceof AeroPanelBlockEntity panel) {
            AeroPanelData adopted = AeroPanelSharing.adopt(level, pos, state, new HashMap<>());
            if (!adopted.equals(panel.getData())) {
                panel.setData(adopted);
            }
            // Neighbours reaching into this cell from two sides can leave it folded or too narrow; then the shared
            // points' in-plane offsets go back to the cell's edges, in this panel and in every neighbour sharing them.
            AeroPanelShape shape = adopted.shape();
            if (level instanceof ServerLevel server && (!shape.isPlanformValid() || shape.areExtentsHeld())) {
                AeroPanelEdits.apply(server, retract(pos, adopted));
            }
        }
    }

    /** Edits that take every in-plane offset on the panel's edges back to the cell's edges. */
    private static List<AeroPanelEdits.Op> retract(BlockPos pos, AeroPanelData data) {
        List<AeroPanelEdits.Op> ops = new ArrayList<>();
        AeroPanelShape shape = data.shape();
        for (int j = 0; j <= AeroPanelShape.CELLS; j++) {
            for (int i = 0; i <= AeroPanelShape.CELLS; i++) {
                if (AeroPanelLayer.edgeUIndex(i, j) >= 0 && shape.edgeURaw(i, j) != 0) {
                    ops.add(new AeroPanelEdits.SetEdge(pos, i, j, AeroPanelEdits.EdgeAxis.U, 0));
                }
                if (AeroPanelLayer.edgeVIndex(i, j) >= 0 && shape.edgeVRaw(i, j) != 0) {
                    ops.add(new AeroPanelEdits.SetEdge(pos, i, j, AeroPanelEdits.EdgeAxis.V, 0));
                }
            }
        }
        return ops;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(PART) == Part.OUT ? Shapes.empty() : SHAPES.get(state.getValue(FACING)); // no shape, no mass to Sable
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(PART) == Part.OUT ? RenderShape.INVISIBLE : super.getRenderShape(state);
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

    // A plain wrench click is the shaping mode's (the client takes it before it is sent); should one reach the block
    // anyway, it does nothing, so the material stays. Copycats+ would take the material back here.
    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.SUCCESS;
    }

    // Sneak + wrench still picks the panel up and gives its material back, as on every copycat.
    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        super.onWrenched(state, context);
        return super.onSneakWrenched(state, context);
    }

    // Rotations and mirrors of every kind arrive here (Copycats+ routes Block.rotate and mirror to it too).
    // Not StructureTransform.apply(BlockState): that calls back into this method.
    @Override
    public BlockState transform(BlockState state, StructureTransform transform) {
        return AeroPanelFrame.transform(state.getValue(PART) == Part.OUT ? state.setValue(PART, Part.HOME) : state, transform); // moved, it leaves its flap
    }

    // ---- flaps ---------------------------------------------------------------------------------------------------

    // Set by anyone but a flap's keeper (a command, a snapshot put back, a craft pasted): there is no flap it is part of.
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel server && !WingFlaps.isSetting()) {
            switch (state.getValue(PART)) {
                case OUT -> {
                    if (!oldState.is(this) || oldState.getValue(PART) != Part.OUT) { // not water let in, say
                        level.setBlock(pos, state.setValue(PART, Part.HOME), WingFlaps.QUIETLY);
                    }
                }
                case SKIN -> WingFlaps.stray(server, pos);
                case HOME -> {}
            }
        }
    }

    // Sable moves blocks without telling them by onPlace.
    @Override
    public void afterMove(ServerLevel from, ServerLevel to, BlockState state, BlockPos oldPos, BlockPos newPos) {
        switch (state.getValue(PART)) {
            case OUT -> {
                WingFlaps.leave(from, oldPos);
                // it weighs nothing: left there until the last block that does has gone, Sable would break it, and it would drop
                from.getChunkAt(oldPos).setBlockState(oldPos, Blocks.AIR.defaultBlockState(), true);
            }
            case SKIN -> WingFlaps.stray(to, newPos);
            case HOME -> {}
        }
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        BlockPos master = level.isClientSide ? null : master(level, pos);
        if (master != null) {
            level.getBlockState(master).getBlock().playerWillDestroy(level, master, level.getBlockState(master), player); // a creative one gets no material back
            level.destroyBlock(master, !player.isCreative(), player);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    // Whatever breaks a skin breaks the panel it is a copy of; not when Sable moves it elsewhere.
    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        BlockPos master = level.isClientSide || isMoving || newState.is(this) || WingFlaps.isSetting() ? null : master(level, pos);
        super.onRemove(state, level, pos, newState, isMoving);
        if (master != null) {
            level.destroyBlock(master, true);
        }
    }

    /** The panel a skin at {@code pos} is a copy of; null for any other block. */
    public static @Nullable BlockPos master(Level level, BlockPos pos) {
        BlockPos master = level.getBlockEntity(pos) instanceof AeroPanelBlockEntity skin ? skin.master() : null;
        BlockState state = master == null ? null : level.getBlockState(master);
        return state != null && state.is(AerospaceRegistry.AERO_PANEL) && state.getValue(PART) == Part.OUT ? master : null;
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        if (state.getValue(PART) == Part.SKIN) {
            return List.of();
        }
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof AeroPanelBlockEntity panel) {
            drops.addAll(panel.wireParts());
        }
        return drops;
    }

    // Taken here, not by the items: of a click on a flap that is out nothing else reaches its panel (WingFlaps.onRightClick).
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return stack.is(AerospaceRegistry.WIRE_BEARING) || stack.is(AerospaceRegistry.CONTROL_WIRE) ? Wires.clickPanel(stack, level, player, hand, pos)
                : super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    public BlockEntityType<? extends CCCopycatBlockEntity> getBlockEntityType() {
        return AerospaceRegistry.AERO_PANEL_ENTITY.get();
    }
}
