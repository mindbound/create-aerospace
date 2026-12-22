package io.github.mindbound.createaerospace.diagram;

import com.simibubi.create.api.schematic.requirement.SpecialEntityItemRequirement;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.diagram.client.WingDiagramClient;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The wing design diagram as it hangs: a one-block sheet on any face of a block, on the ground or on a Sable craft.
 * Using it opens the diagram's screen for the craft it hangs on. It keeps the craft's flight direction as quarter
 * turns from the direction the panels give ({@link io.github.mindbound.createaerospace.wing.WingAssembly#defaultWake}):
 * every diagram on one craft holds the same turns (the lowest id wins if they ever disagree), and as the panels turn
 * with the craft, rotations need nothing; a mirror swaps a quarter turn left for one right.
 *
 * <p>Pattern after Simulated's contraption diagram and Create's blueprint (both MIT), written anew.
 */
public final class WingDiagramEntity extends HangingEntity implements SpecialEntityItemRequirement {

    /**
     * The saved format's version (2: a design; 3: the surface it shows and the designs of others shown before; 4: a
     * design's section and incidence, which a version 3 reader would drop; 5: its dihedral, twist and station
     * sections); data from a newer one is kept and written back unchanged.
     */
    public static final int VERSION = 5;
    /** At most this many other surfaces' designs are kept on a sheet. */
    static final int OTHER_DESIGNS = 8;

    private static final EntityDataAccessor<Byte> TURNS = SynchedEntityData.defineId(WingDiagramEntity.class, EntityDataSerializers.BYTE);
    /** The design, as its saved compound (empty: none), so every viewer has it. */
    private static final EntityDataAccessor<CompoundTag> DESIGN = SynchedEntityData.defineId(WingDiagramEntity.class, EntityDataSerializers.COMPOUND_TAG);
    /** The surface shown: a panel of it, relative to the block the sheet hangs on (empty: that block's wing, or the main one). */
    private static final EntityDataAccessor<Optional<BlockPos>> SURFACE = SynchedEntityData.defineId(WingDiagramEntity.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);

    /** Floor and ceiling sheets: the way the sheet's top points. Wall sheets: UP. */
    private Direction orientation = Direction.UP;
    /** A newer Aerospace's data, kept as it was (on the server). */
    private @Nullable CompoundTag kept;
    /** On the client: the server holds a newer Aerospace's data for this diagram. */
    private boolean readOnly;
    /** The rotation {@link #rotate} last applied this tick, for a mirror that follows it (see {@link #mirror}). */
    private Rotation lastRotation = Rotation.NONE;
    /** On the server: the designs of surfaces shown before, newest last (a null surface: the default one). */
    private final List<OtherDesign> others = new ArrayList<>();

    /** A design kept for a surface the sheet showed before. */
    record OtherDesign(@Nullable BlockPos surface, CompoundTag design) {}

    public WingDiagramEntity(EntityType<? extends WingDiagramEntity> type, Level level) {
        super(type, level);
    }

    public WingDiagramEntity(Level level, BlockPos pos, Direction facing, Direction orientation) {
        super(AerospaceRegistry.WING_DIAGRAM_ENTITY.get(), level, pos);
        setFacing(facing, orientation);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(TURNS, (byte) 0);
        builder.define(DESIGN, new CompoundTag());
        builder.define(SURFACE, Optional.empty());
    }

    // ---- facing --------------------------------------------------------------------------------------------------

    /** Hangs the sheet facing {@code facing} (any of six), its top toward {@code orientation} on floors and ceilings. */
    void setFacing(Direction facing, Direction orientation) {
        this.direction = facing;
        if (facing.getAxis().isHorizontal()) {
            this.orientation = Direction.UP;
            setXRot(0);
            setYRot(facing.get2DDataValue() * 90);
        } else {
            this.orientation = orientation.getAxis().isHorizontal() ? orientation : Direction.NORTH;
            setXRot(-90 * facing.getAxisDirection().getStep());
            setYRot(this.orientation.toYRot());
        }
        xRotO = getXRot();
        yRotO = getYRot();
        recalculateBoundingBox();
    }

    public Direction orientation() {
        return orientation;
    }

    @Override
    protected AABB calculateBoundingBox(BlockPos pos, Direction facing) {
        Vec3 centre = Vec3.atCenterOf(pos).relative(facing, -0.46875);
        Direction.Axis axis = facing.getAxis();
        return AABB.ofSize(centre, axis == Direction.Axis.X ? 0.0625 : 1, axis == Direction.Axis.Y ? 0.0625 : 1,
                axis == Direction.Axis.Z ? 0.0625 : 1);
    }

    // Rotations and mirrors of every kind (structures, schematics, Simulated's disassembly). The turns follow the
    // panels by themselves, except that a mirror turns left into right.
    @Override
    public float rotate(Rotation rotation) {
        lastRotation = lastRotation.getRotated(rotation);
        setFacing(rotation.rotate(direction), rotation.rotate(orientation));
        turnSurfaces(p -> p.rotate(rotation));
        return getYRot();
    }

    // Structure placement (vanilla's, and Create's schematics through it) turns an entity's own state by rotating and
    // then mirroring, but places blocks and positions mirrored first, then rotated; with a quarter turn the two
    // disagree and the sheet would face away from its support. So a mirror right after a rotation (in the same tick)
    // is applied before it: undo the rotation, mirror, rotate again.
    @Override
    public float mirror(Mirror mirror) {
        if (mirror != Mirror.NONE) {
            setTurns(-turns());
        }
        Rotation back = inverse(lastRotation);
        Direction facing = lastRotation.rotate(mirror.mirror(back.rotate(direction)));
        Direction orient = lastRotation.rotate(mirror.mirror(back.rotate(orientation)));
        setFacing(facing, orient);
        Rotation again = lastRotation;
        turnSurfaces(p -> mirrored(p.rotate(back), mirror).rotate(again));
        return getYRot();
    }

    // A block's offset mirrored as structure placement mirrors blocks (about the plane through the sheet's block).
    private static BlockPos mirrored(BlockPos p, Mirror mirror) {
        return switch (mirror) {
            case LEFT_RIGHT -> new BlockPos(p.getX(), p.getY(), -p.getZ());
            case FRONT_BACK -> new BlockPos(-p.getX(), p.getY(), p.getZ());
            default -> p;
        };
    }

    // The surface offsets turn with the sheet: they point from its block to a panel, both turned alike (in a newer
    // Aerospace's data too, which writes them the same way).
    private void turnSurfaces(java.util.function.UnaryOperator<BlockPos> turn) {
        entityData.get(SURFACE).ifPresent(p -> entityData.set(SURFACE, Optional.of(turn.apply(p))));
        others.replaceAll(o -> new OtherDesign(o.surface() == null ? null : turn.apply(o.surface()), o.design()));
        if (kept != null) {
            turnSaved(kept, turn);
            ListTag list = kept.getList("Others", Tag.TAG_COMPOUND);
            for (int k = 0; k < list.size(); k++) {
                turnSaved(list.getCompound(k), turn);
            }
        }
    }

    private static void turnSaved(CompoundTag tag, java.util.function.UnaryOperator<BlockPos> turn) {
        int[] v = tag.getIntArray("Surface");
        if (v.length == 3) {
            BlockPos p = turn.apply(new BlockPos(v[0], v[1], v[2]));
            tag.putIntArray("Surface", new int[] {p.getX(), p.getY(), p.getZ()});
        }
    }

    private static Rotation inverse(Rotation r) {
        return switch (r) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> r;
        };
    }

    @Override
    public void tick() {
        lastRotation = Rotation.NONE;
        super.tick();
    }

    // ---- the flight direction --------------------------------------------------------------------------------------

    /** Quarter turns, clockwise seen from above, from the panels' own flight direction to the craft's (0 to 3). */
    public int turns() {
        return entityData.get(TURNS) & 3;
    }

    public void setTurns(int turns) {
        entityData.set(TURNS, (byte) Math.floorMod(turns, 4));
    }

    /** The wing design this sheet holds, or null. */
    public @Nullable WingDesign design() {
        return WingDesign.read(entityData.get(DESIGN));
    }

    public void setDesign(@Nullable WingDesign design) {
        entityData.set(DESIGN, design == null ? new CompoundTag() : design.write());
    }

    /** The surface shown: a panel of it, relative to the block the sheet hangs on; null for the default. */
    public @Nullable BlockPos surface() {
        return entityData.get(SURFACE).orElse(null);
    }

    /**
     * Shows another surface (null: the default): the design shown so far is kept for its surface, and the design kept
     * for the new one, if any, comes back; {@code sameSurface} tells whether two offsets pick one surface now (two
     * panels of one tailplane do).
     */
    public void selectSurface(@Nullable BlockPos surface, java.util.function.BiPredicate<BlockPos, BlockPos> sameSurface) {
        BlockPos was = surface();
        if (sameSurface.test(was, surface)) {
            return;
        }
        CompoundTag current = entityData.get(DESIGN);
        others.removeIf(o -> sameSurface.test(o.surface(), was));
        if (!current.isEmpty()) {
            others.add(new OtherDesign(was, current.copy()));
        }
        CompoundTag back = new CompoundTag();
        for (int k = 0; k < others.size(); k++) {
            if (sameSurface.test(others.get(k).surface(), surface)) {
                back = others.remove(k).design();
                break;
            }
        }
        while (others.size() > OTHER_DESIGNS) {
            others.removeFirst();
        }
        entityData.set(DESIGN, back);
        entityData.set(SURFACE, Optional.ofNullable(surface).map(BlockPos::immutable));
    }

    /**
     * Keeps a design for a surface the sheet doesn't show now (a save made for the surface shown before another
     * player switched it), in place of any kept for that surface.
     */
    public void keepDesign(@Nullable BlockPos surface, WingDesign design, java.util.function.BiPredicate<BlockPos, BlockPos> sameSurface) {
        others.removeIf(o -> sameSurface.test(o.surface(), surface));
        others.add(new OtherDesign(surface, design.write()));
        while (others.size() > OTHER_DESIGNS) {
            others.removeFirst();
        }
    }

    /** True if this diagram holds data from a newer Aerospace (it is then read only); known on both sides. */
    public boolean hasKeptData() {
        return kept != null || readOnly;
    }

    /** Every wing diagram on the same craft (on the ground: within the box the wing is gathered from), this one too. */
    public List<WingDiagramEntity> peers() {
        return peers(level(), getPos());
    }

    /** The wing diagrams on the craft holding {@code pos}, or on the ground those around it, lowest id first. */
    public static List<WingDiagramEntity> peers(Level level, BlockPos pos) {
        SubLevel craft = Sable.HELPER.getContaining(level, pos);
        AABB box;
        if (craft != null) {
            BoundingBox3ic b = craft.getPlot().getBoundingBox();
            box = b.maxX() < b.minX() ? new AABB(pos) : new AABB(b.minX(), b.minY(), b.minZ(), b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1).inflate(1);
        } else {
            box = new AABB(pos).inflate(WingPanels.GROUND_REACH, WingPanels.GROUND_HEIGHT, WingPanels.GROUND_REACH);
        }
        return level.getEntitiesOfClass(WingDiagramEntity.class, box, e -> !e.isRemoved()
                        && (craft != null ? Sable.HELPER.getContaining(e) == craft : WingPanels.isInGroundBox(pos, e.getPos())))
                .stream().sorted(Comparator.comparing(Entity::getUUID)).toList();
    }

    /** The craft's turns: those of its lowest-id diagram, or 0 with none. */
    public static int craftTurns(Level level, BlockPos pos) {
        List<WingDiagramEntity> peers = peers(level, pos);
        return peers.isEmpty() ? 0 : peers.get(0).turns();
    }

    // ---- saving and syncing ----------------------------------------------------------------------------------------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        // newer data is written back as it came, except for what keeps its meaning in every version and may have
        // changed since (a rotated or mirrored copy, the craft's turns)
        CompoundTag diagram = kept != null ? kept.copy() : new CompoundTag();
        if (kept == null) {
            diagram.putInt("Version", VERSION);
        }
        diagram.putByte("Facing", (byte) direction.get3DDataValue());
        diagram.putByte("Orientation", (byte) orientation.get3DDataValue());
        diagram.putByte("Turns", (byte) turns());
        if (kept == null) {
            WingDesign design = design();
            if (design != null) {
                diagram.put("Design", design.write());
            }
            BlockPos surface = surface();
            if (surface != null) {
                diagram.putIntArray("Surface", new int[] {surface.getX(), surface.getY(), surface.getZ()});
            }
            ListTag list = new ListTag();
            for (OtherDesign o : others) {
                CompoundTag entry = new CompoundTag();
                if (o.surface() != null) {
                    entry.putIntArray("Surface", new int[] {o.surface().getX(), o.surface().getY(), o.surface().getZ()});
                }
                entry.put("Design", o.design().copy());
                list.add(entry);
            }
            if (!list.isEmpty()) {
                diagram.put("Others", list);
            }
        }
        tag.put("Diagram", diagram);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        CompoundTag diagram = tag.getCompound("Diagram");
        kept = diagram.getInt("Version") > VERSION ? diagram.copy() : null;
        // Facing, Orientation and Turns keep their meaning in every version
        Direction facing = diagram.contains("Facing") ? Direction.from3DDataValue(diagram.getByte("Facing")) : Direction.SOUTH;
        Direction orient = diagram.contains("Orientation") ? Direction.from3DDataValue(diagram.getByte("Orientation")) : Direction.NORTH;
        setTurns(diagram.getByte("Turns"));
        // version 1 had no design; a design that doesn't read (or a newer one's) is left out
        setDesign(kept == null ? WingDesign.read(diagram.getCompound("Design")) : null);
        // version 2 had no surface: its design was the main wing's, whatever the sheet hangs on
        BlockPos surface = kept == null ? offset(diagram) : null;
        if (kept == null && diagram.getInt("Version") < 3 && design() != null) {
            surface = WingAssembly.MAIN;
        }
        entityData.set(SURFACE, Optional.ofNullable(surface));
        others.clear();
        if (kept == null) {
            ListTag list = diagram.getList("Others", Tag.TAG_COMPOUND);
            for (int k = 0; k < list.size() && others.size() < OTHER_DESIGNS; k++) {
                CompoundTag entry = list.getCompound(k);
                WingDesign d = WingDesign.read(entry.getCompound("Design"));
                if (d != null) {
                    others.add(new OtherDesign(offset(entry), d.write()));
                }
            }
        }
        setFacing(facing, orient);
    }

    // A saved surface offset, or null (none, or not three numbers, or further than any snapshot reaches; or the
    // main wing's marker).
    private static @Nullable BlockPos offset(CompoundTag tag) {
        int[] v = tag.getIntArray("Surface");
        if (v.length != 3) {
            return null;
        }
        BlockPos p = new BlockPos(v[0], v[1], v[2]);
        if (p.equals(WingAssembly.MAIN) || p.equals(WingAssembly.OLD_MAIN)) {
            return WingAssembly.MAIN;
        }
        return Math.abs(v[0]) > 4096 || Math.abs(v[1]) > 4096 || Math.abs(v[2]) > 4096 ? null : p;
    }

    // The facing, orientation and the read-only flag travel in the spawn packet's data (as an item frame's facing
    // does); the turns are synced data.
    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity entity) {
        int orient = orientation.getAxis().isHorizontal() ? orientation.get2DDataValue() : 0;
        return new ClientboundAddEntityPacket(this, direction.get3DDataValue() + 6 * orient + (hasKeptData() ? 24 : 0), getPos());
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        int data = Math.floorMod(packet.getData(), 48);
        readOnly = data >= 24;
        setFacing(Direction.from3DDataValue(data % 6), Direction.from2DDataValue(data % 24 / 6));
    }

    // ---- using, dropping -------------------------------------------------------------------------------------------

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (level().isClientSide) {
            WingDiagramClient.open(this);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public void dropItem(@Nullable Entity breaker) {
        if (level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) {
            playSound(SoundEvents.PAINTING_BREAK, 1.0F, 1.0F);
            if (breaker instanceof Player player && player.hasInfiniteMaterials()) {
                return;
            }
            spawnAtLocation(AerospaceRegistry.WING_DIAGRAM.get());
        }
    }

    @Override
    public void playPlacementSound() {
        playSound(SoundEvents.PAINTING_PLACE, 1.0F, 1.0F);
    }

    @Override
    public ItemStack getPickResult() {
        return new ItemStack(AerospaceRegistry.WING_DIAGRAM.get());
    }

    /** Create's schematicannon prints the diagram for one diagram item. */
    @Override
    public ItemRequirement getRequiredItems() {
        return new ItemRequirement(ItemRequirement.ItemUseType.CONSUME, AerospaceRegistry.WING_DIAGRAM.get());
    }

    // A sheet on a ceiling would take its light inside the ceiling block with any eye height (the type sets 0); its
    // light comes from where it hangs.
    @Override
    public Vec3 getLightProbePosition(float partialTick) {
        return position();
    }
}
