package io.github.mindbound.createaerospace.wing;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis;
import dev.ryanhcode.sable.api.physics.constraint.FreeConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.GenericConstraintHandle;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.network.packets.tcp.ClientboundFreezePlayerPacket;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.util.SableMathUtils;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.LiftingSystem;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock.Part;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.wing.WingHinges.Hinge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Stream;

/**
 * One craft's flaps: parts of its wings that turn on a hinge, by redstone. Which panels make one is kept on them ({@link WingHinges});
 * on an assembled craft every flap that can turn goes out by itself.
 *
 * <p>A flap's panels stay where they are in the craft, unseen ({@link Part#OUT}), so its wing, designs and sheets go on as if the
 * flap were at home, and a craft taken apart or saved has all of them. What is seen and walked on is the flap's body, a small
 * craft of its own made of copies ({@link Part#SKIN}), held by a joint whose hold this class turns. The body holds
 * nothing of worth and is made anew whenever anything is odd about it. All of the flap's air force goes to the craft
 * ({@link #turned}): pushed on the body itself it would give half the lift.
 */
public final class WingFlaps {

    // by the craft. A flap leads back to its craft, so nothing here goes by itself. Server thread only, all of this
    private static final Map<ServerSubLevel, WingFlaps> CRAFTS = new HashMap<>();
    // copies that got away from their body (Sable split or moved it, a schematic was pasted), to be cleared away
    private static final Map<ServerLevel, Set<BlockPos>> STRAYS = new WeakHashMap<>();
    private static boolean setting;
    /** To the clients, but without a word to the neighbours: nothing beside a panel changes when it goes out or comes in. */
    public static final int QUIETLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final String BODY = "create_aerospace:flap";
    /** How fast a flap turns, rad/s. */
    private static final double RATE = Math.toRadians(60);
    /** A body further than this (blocks) from where it hangs didn't come along when its craft was put elsewhere. */
    private static final double ASTRAY = 0.5;
    /** How far from a flap what turns it may be. */
    private static final double LEVER_REACH = 128;
    /** Ticks until a flap that had to stay home is tried again. */
    private static final int TRY_AGAIN = 20;

    private final List<Flap> flaps = new ArrayList<>(); // those that are out
    private List<Hinge> home = List.of(); // those that could be
    private @Nullable List<WingPanels.Panel> seen; // the panels they were found among, and the way the craft flew
    private @Nullable Direction way;
    private int wait;
    private final List<Apart> apart = new ArrayList<>();
    private List<SubLevel> joined = List.of(); // the crafts on this one's bearings, or that hold it on theirs
    private int stamp; // another number whenever a flap has turned, gone out or come in

    private WingFlaps() {}

    private static final class Flap {
        Hinge hinge; // places from the plot's centre block
        final List<BlockPos> cells;
        double angle, wanted;
        boolean leaves;
        @Nullable ServerSubLevel body;
        @Nullable GenericConstraintHandle joint;
        MassData[] jointed = {};

        Flap(Hinge hinge) {
            this.hinge = hinge;
            cells = hinge.box().cells();
            angle = wanted = hinge.neutral();
        }

        /** The body's place of a cell. */
        BlockPos skin(ServerSubLevel body, BlockPos rel) {
            return rel.subtract(hinge.box().from()).offset(body.getPlot().getCenterBlock());
        }

        Quaterniond turn() {
            return new Quaterniond().rotateAxis(angle, hinge.axis().getX(), hinge.axis().getY(), hinge.axis().getZ());
        }

        Vector3d onCraft(ServerSubLevel craft) {
            return new Vector3d(hinge.point().getX(), hinge.point().getY(), hinge.point().getZ()).add(corner(craft));
        }

        Vector3d onBody() {
            return onCraft(body).sub(hinge.box().from().getX(), hinge.box().from().getY(), hinge.box().from().getZ());
        }

        void unhinge() {
            if (joint != null) {
                joint.remove();
                joint = null;
            }
        }

        /** Where the body belongs in the world. */
        Pose3d place(ServerSubLevel craft) {
            Vector3dc centre = body.getMassTracker().getCenterOfMass();
            Quaterniond turn = turn();
            Pose3d pose = new Pose3d();
            pose.position().set(craft.logicalPose().transformPosition(turn.transform(centre.sub(onBody(), new Vector3d())).add(onCraft(craft))));
            pose.orientation().set(craft.logicalPose().orientation()).mul(turn);
            return pose;
        }
    }

    /** A flap's body and another, or a craft on a bearing, that don't push each other though they may cross: a joint that holds nothing. */
    private record Apart(ServerSubLevel a, ServerSubLevel b, PhysicsConstraintHandle joint) {}

    private static Vector3d corner(ServerSubLevel s) {
        BlockPos o = s.getPlot().getCenterBlock();
        return new Vector3d(o.getX(), o.getY(), o.getZ());
    }

    // ---- what others ask -------------------------------------------------------------------------------------------

    /** Whether a block is being set by a flap's keeper. */
    public static boolean isSetting() {
        return setting;
    }

    public static boolean isFlap(SubLevel s) {
        return s instanceof ServerSubLevel server && server.getUserDataTag() != null && server.getUserDataTag().hasUUID(BODY);
    }

    /** The craft a flap's body belongs to; null for any other, or when it is gone. */
    public static @Nullable ServerSubLevel craftOf(SubLevel body) {
        return isFlap(body) && SubLevelContainer.getContainer(body.getLevel()).getSubLevel(((ServerSubLevel) body).getUserDataTag().getUUID(BODY))
                instanceof ServerSubLevel craft && !craft.isRemoved() ? craft : null;
    }

    static int stamp(ServerSubLevel craft) {
        WingFlaps k = CRAFTS.get(craft);
        return k == null ? 0 : k.stamp;
    }

    private @Nullable Flap at(@Nullable Object rel) {
        for (Flap f : flaps) {
            if (f.hinge.holds(rel)) {
                return f;
            }
        }
        return null;
    }

    /** The craft's wing with its flaps as they are turned now. */
    static LiftingSystem turned(ServerSubLevel craft, LiftingSystem wing) {
        WingFlaps k = CRAFTS.get(craft);
        if (k == null || k.flaps.isEmpty()) {
            return wing;
        }
        Map<Hinge, Double> angles = new IdentityHashMap<>();
        k.flaps.forEach(f -> angles.put(f.hinge, f.angle));
        return WingHinges.turned(wing, List.copyOf(angles.keySet()), angles::get);
    }

    /** Mass, centre of mass (plot coordinates) and inertia about it. */
    public record Whole(double mass, Vector3dc centre, Matrix3dc inertia) {}

    /** A craft with its flaps, as they are at home. Null while Sable has no mass for it. */
    public static @Nullable Whole whole(ServerSubLevel craft) {
        MassData own = craft.getMassTracker();
        if (own.isInvalid()) {
            return null;
        }
        WingFlaps k = CRAFTS.get(craft);
        List<Flap> out = k == null ? List.of() : k.flaps.stream().filter(f -> f.body != null && !f.body.isRemoved() && !f.body.getMassTracker().isInvalid()).toList();
        double mass = own.getMass();
        Vector3d centre = own.getCenterOfMass().mul(mass, new Vector3d());
        List<Vector3d> centres = new ArrayList<>();
        for (Flap f : out) {
            MassData m = f.body.getMassTracker();
            centres.add(new Vector3d(m.getCenterOfMass()).sub(corner(f.body)).add(f.hinge.box().from().getX(), f.hinge.box().from().getY(), f.hinge.box().from().getZ()).add(corner(craft)));
            mass += m.getMass();
            centre.fma(m.getMass(), centres.getLast());
        }
        centre.div(mass);
        Matrix3d inertia = SableMathUtils.fmaInertiaTensor(own.getCenterOfMass().sub(centre, new Vector3d()), own.getMass(), new Matrix3d(own.getInertiaTensor()));
        for (int i = 0; i < centres.size(); i++) {
            MassData m = out.get(i).body.getMassTracker();
            inertia.add(m.getInertiaTensor());
            SableMathUtils.fmaInertiaTensor(centres.get(i).sub(centre), m.getMass(), inertia);
        }
        return new Whole(mass, centre, inertia);
    }

    // ---- told by the panels ----------------------------------------------------------------------------------------

    /** A copy that isn't where its flap's keeper put it. */
    public static void stray(ServerLevel level, BlockPos pos) {
        STRAYS.computeIfAbsent(level, l -> new HashSet<>()).add(pos.immutable());
    }

    /**
     * A flap's panel was moved away from the craft at {@code pos}, and stands at its new place at once: the body goes before
     * the next physics step, or the two would throw each other off.
     */
    public static void leave(ServerLevel level, BlockPos pos) {
        if (Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel craft && CRAFTS.get(craft) instanceof WingFlaps k
                && k.at(pos.subtract(craft.getPlot().getCenterBlock())) instanceof Flap f && f.body != null && !f.body.isRemoved()) {
            f.body.markRemoved();
        }
    }

    /** A click on a copy is one on its panel. Nothing else is done with it: what is put on a flap's body would go with it. */
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        BlockState state = level.getBlockState(event.getPos());
        if (!state.is(AerospaceRegistry.AERO_PANEL) || state.getValue(AeroPanelBlock.PART) != Part.SKIN) {
            return;
        }
        InteractionResult result = InteractionResult.FAIL;
        BlockPos master = AeroPanelBlock.master(level, event.getPos());
        if (master != null) {
            ItemInteractionResult used = level.getBlockState(master).useItemOn(event.getItemStack(), level, event.getEntity(), event.getHand(),
                    event.getHitVec().withPosition(master));
            result = used.consumesAction() ? used.result() : result;
        }
        event.setCanceled(true);
        event.setCancellationResult(result);
    }

    // ---- found, put out and wired -------------------------------------------------------------------------------------

    /** Finds the craft's flaps anew when its panels or its flight have changed. */
    private void look(ServerLevel level, ServerSubLevel craft, List<WingPanels.Panel> panels, @Nullable Direction wake) {
        boolean first = seen == null;
        seen = panels;
        way = wake;
        wait = 0;
        BlockPos origin = craft.getPlot().getCenterBlock();
        home = new ArrayList<>(WingHinges.find(panels, wake).stream().filter(h -> h.fault() == null).toList());
        for (Flap f : flaps) {
            Hinge now = home.stream().filter(h -> h.box().equals(f.hinge.box()) && h.facing() == f.hinge.facing()).findFirst().orElse(null);
            f.leaves |= now == null; // changed or gone: with this very tick
            if (now != null) {
                home.remove(now);
                if (now.point().distance(f.hinge.point()) > 1e-6 || now.axis().distance(f.hinge.axis()) > 1e-6) {
                    f.unhinge();
                }
                f.hinge = now;
            }
        }
        if (first) { // loaded with the world: what was out is out, whatever it weighs
            for (Hinge h : List.copyOf(home)) {
                if (h.box().cells().stream().allMatch(c -> part(level, c.offset(origin)) == Part.OUT)) {
                    home.remove(h);
                    Flap f = new Flap(h);
                    flaps.add(f);
                    f.angle = f.wanted = wanted(level, craft, h);
                }
            }
        }
        List<BlockPos> lost = new ArrayList<>(); // of no flap any more, if they are out
        for (PlotChunkHolder holder : craft.getPlot().getLoadedChunks()) {
            for (BlockEntity be : holder.getChunk() == null ? List.<BlockEntity>of() : holder.getChunk().getBlockEntities().values()) {
                if (be instanceof AeroPanelBlockEntity && at(be.getBlockPos().subtract(origin)) == null) {
                    lost.add(be.getBlockPos());
                }
            }
        }
        lost.forEach(p -> home(level, p));
    }

    /** Puts a flap out if it can go; its body is made at once after. */
    private boolean goOut(ServerLevel level, ServerSubLevel craft, Hinge h) {
        BlockPos origin = craft.getPlot().getCenterBlock();
        List<BlockPos> cells = h.box().cells();
        double mass = 0;
        for (BlockPos c : cells) { // the list of panels is as old as the last physics step
            BlockPos p = c.offset(origin);
            if (part(level, p) != Part.HOME || level.getBlockState(p).getValue(AeroPanelBlock.FACING) != h.facing()) {
                return false;
            }
            mass += PhysicsBlockPropertyHelper.getMass(level, p, level.getBlockState(p));
        }
        double others = mass / cells.size() * flaps.stream().mapToInt(o -> o.cells.size()).sum(); // out, they weigh nothing on the craft
        if (craft.getMassTracker().isInvalid() || craft.getMassTracker().getMass() - mass < mass + others // a joint shakes what it holds a heavier thing on
                || WingHinges.isHungOn(level, origin, h)) {
            return false;
        }
        for (BlockPos c : cells) {
            set(level, c.offset(origin), level.getBlockState(c.offset(origin)).setValue(AeroPanelBlock.PART, Part.OUT));
        }
        flaps.add(new Flap(h));
        return true;
    }

    /**
     * The redstone signal at {@code by} turns the flap with the panel at {@code pos} down (a fin's: to the left), or up; on a craft or
     * before it is one. Returns why not, or null.
     */
    public static @Nullable String wire(ServerLevel level, BlockPos pos, BlockPos by, boolean down) {
        BlockPos master = AeroPanelBlock.master(level, pos);
        AeroPanelBlockEntity first = WingHinges.firstPanel(level, master == null ? pos : master);
        if (first == null) {
            return "There is no flap";
        }
        if (Sable.HELPER.getContaining(level, by) != Sable.HELPER.getContaining(level, first.getBlockPos()) || !by.closerThan(first.getBlockPos(), LEVER_REACH)) {
            return "That block isn't on the flap's craft";
        }
        Hinge h = WingHinges.find(List.of(panel(level, first.getBlockPos(), BlockPos.ZERO)), null).getFirst();
        first.setLever(down == h.awayIsDown(), by);
        return null;
    }

    // ---- every tick ------------------------------------------------------------------------------------------------

    /** Before Sable's own tick. */
    public static void onLevelTick(LevelTickEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level) {
            tick(level);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        CRAFTS.clear();
    }

    public static void tick(ServerLevel level) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null || !level.tickRateManager().runsNormally()) {
            return;
        }
        CRAFTS.keySet().removeIf(SubLevel::isRemoved);
        Set<BlockPos> strays = STRAYS.remove(level);
        for (BlockPos p : strays == null ? Set.<BlockPos>of() : strays) {
            if (level.isLoaded(p) && part(level, p) == Part.SKIN) {
                set(level, p, Blocks.AIR.defaultBlockState());
            }
        }
        boolean read = false;
        for (ServerSubLevel craft : List.copyOf(container.getAllSubLevels())) {
            if (craft.isRemoved()) {
                continue;
            }
            if (isFlap(craft)) {
                if (!(craftOf(craft) instanceof ServerSubLevel holder) || !(CRAFTS.get(holder) instanceof WingFlaps k)
                        || k.flaps.stream().noneMatch(f -> f.body == craft)) {
                    if (craftOf(craft) instanceof ServerSubLevel its) {
                        handOver(level, craft, its);
                    }
                    remove(level, craft); // loaded with the world, or its craft is gone
                }
                continue;
            }
            WingFlaps k = CRAFTS.get(craft);
            if (k == null) {
                CRAFTS.put(craft, k = new WingFlaps());
            }
            List<WingPanels.Panel> panels = WingForces.panelsOf(craft);
            if (panels != null && (panels != k.seen || WingForces.wakeOf(craft) != k.way)) {
                k.look(level, craft, panels, WingForces.wakeOf(craft));
            }
            for (Flap f : List.copyOf(k.flaps)) {
                try {
                    if (f.leaves) {
                        k.comeIn(level, craft, f);
                    } else if (!k.keep(level, craft, f)) {
                        k.comeIn(level, craft, f);
                        k.home.add(f.hinge); // put back whole, it goes out again
                        k.wait = TRY_AGAIN;
                    }
                } catch (RuntimeException e) { // let through, it would stop the game
                    CreateAerospace.LOGGER.error("Craft {} loses a flap", craft.getUniqueId(), e);
                    f.leaves = true;
                }
            }
            if (!k.home.isEmpty() && --k.wait < 0) {
                k.wait = TRY_AGAIN;
                for (Hinge h : List.copyOf(k.home)) {
                    try {
                        if (k.goOut(level, craft, h)) {
                            k.home.remove(h);
                            k.keep(level, craft, k.flaps.getLast());
                        }
                    } catch (RuntimeException e) {
                        CreateAerospace.LOGGER.error("Craft {} loses a flap", craft.getUniqueId(), e);
                        k.home.remove(h); // until its panels change
                        k.flaps.stream().filter(f -> f.hinge == h).forEach(f -> f.leaves = true);
                    }
                }
            }
            k.joined = k.flaps.isEmpty() ? List.of() : SubLevelHelper.getConnectedChain(craft).stream().filter(s -> s != craft).toList();
            read |= !k.flaps.isEmpty();
        }
        if (read) {
            forgetChunks(level); // Sable may give a body's place to something else within this tick
        }
    }

    // Sable holds a player who left the world on a craft to that until it is there again. A flap's body won't be: the craft it hung on is.
    private static void handOver(ServerLevel level, ServerSubLevel body, ServerSubLevel craft) {
        for (ServerPlayer p : level.players()) {
            if (body.getUniqueId().equals(((PlayerFreezeExtension) p).sable$getFrozenToSubLevel()) || Sable.HELPER.getTrackingSubLevel(p) == body) {
                Vector3d at = craft.logicalPose().transformPositionInverse(new Vector3d(p.getX(), p.getY(), p.getZ()));
                ((PlayerFreezeExtension) p).sable$freezeTo(craft.getUniqueId(), at);
                p.connection.send(new ClientboundCustomPayloadPacket(new ClientboundFreezePlayerPacket(craft.getUniqueId(), at)));
            }
        }
    }

    private static double wanted(ServerLevel level, ServerSubLevel craft, Hinge h) {
        AeroPanelBlockEntity first = panel(level, h.first().offset(craft.getPlot().getCenterBlock()));
        return h.angle(signal(level, craft, first.lever(h.awayIsDown())) - signal(level, craft, first.lever(!h.awayIsDown())));
    }

    /** Sees to a flap's body and reads its signals. False: it isn't whole any more. */
    private boolean keep(ServerLevel level, ServerSubLevel craft, Flap f) {
        BlockPos origin = craft.getPlot().getCenterBlock();
        if (f.cells.stream().anyMatch(c -> part(level, c.offset(origin)) != Part.OUT)) {
            return false;
        }
        f.wanted = wanted(level, craft, f.hinge);
        if (f.body == null || f.body.isRemoved() || f.cells.stream().anyMatch(c -> part(level, f.skin(f.body, c)) != Part.SKIN)) {
            if (f.body != null) {
                remove(level, f.body);
            }
            f.body = null;
            make(level, craft, f);
            return true;
        }
        for (BlockPos c : f.cells) {
            AeroPanelBlockEntity master = panel(level, c.offset(origin)), skin = panel(level, f.skin(f.body, c));
            if (!skin.isCopyOf(master)) {
                skin.copy(master);
            }
        }
        return true;
    }

    private static void make(ServerLevel level, ServerSubLevel craft, Flap f) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        BlockPos origin = craft.getPlot().getCenterBlock();
        ServerSubLevel body = (ServerSubLevel) container.allocateNewSubLevel(new Pose3d(craft.logicalPose()));
        CompoundTag tag = new CompoundTag();
        tag.putUUID(BODY, craft.getUniqueId());
        body.setUserDataTag(tag);
        f.body = body;
        LevelPlot plot = body.getPlot();
        for (BlockPos c : f.cells) {
            ChunkPos chunk = new ChunkPos(f.skin(body, c));
            if (plot.getChunkHolder(plot.toLocal(chunk)) == null) {
                plot.newEmptyChunk(chunk);
            }
        }
        forgetChunks(level);
        empty(level, f.cells.stream().map(c -> f.skin(body, c)));
        for (BlockPos c : f.cells) {
            BlockState master = level.getBlockState(c.offset(origin));
            BlockPos at = f.skin(body, c);
            set(level, at, AerospaceRegistry.AERO_PANEL.get().defaultBlockState().setValue(AeroPanelBlock.PART, Part.SKIN)
                    .setValue(AeroPanelBlock.FACING, master.getValue(AeroPanelBlock.FACING)).setValue(AeroPanelBlock.ROLL, master.getValue(AeroPanelBlock.ROLL))
                    .setValue(AeroPanelBlock.MIRRORED, master.getValue(AeroPanelBlock.MIRRORED)));
            panel(level, at).copy(panel(level, c.offset(origin)));
        }
        put(craft, f);
        // the client draws a new craft as if it came off this one
        Pose3d before = new Pose3d(body.logicalPose());
        before.position().set(craft.logicalPose().transformPositionInverse(new Vector3d(body.logicalPose().position())));
        body.setSplitFrom(craft, before);
        body.updateLastPose();
    }

    // Puts the body where it hangs, moving with the craft.
    private static void put(ServerSubLevel craft, Flap f) {
        PhysicsPipeline pipeline = SubLevelContainer.getContainer(craft.getLevel()).physicsSystem().getPipeline();
        Pose3d pose = f.place(craft);
        f.body.logicalPose().position().set(pose.position());
        f.body.logicalPose().orientation().set(pose.orientation());
        pipeline.teleport(f.body, pose.position(), pose.orientation());
        Vector3d spin = pipeline.getAngularVelocity(craft, new Vector3d());
        Vector3d v = spin.cross(pose.position().sub(craft.logicalPose().position(), new Vector3d()), new Vector3d()).add(pipeline.getLinearVelocity(craft, new Vector3d()));
        pipeline.addLinearAndAngularVelocity(f.body, v.sub(pipeline.getLinearVelocity(f.body, new Vector3d())), spin.sub(pipeline.getAngularVelocity(f.body, new Vector3d())));
    }

    private void comeIn(ServerLevel level, ServerSubLevel craft, Flap f) {
        flaps.remove(f); // first: if the rest fails it isn't tried again, and the panels show again when one of the craft's changes
        stamp++;
        BlockPos origin = craft.getPlot().getCenterBlock();
        f.cells.forEach(c -> home(level, c.offset(origin)));
        if (f.body != null) {
            remove(level, f.body);
        }
    }

    // The one way a body goes. What someone got onto it nevertheless drops.
    private static void remove(ServerLevel level, ServerSubLevel body) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container.getSubLevel(body.getUniqueId()) != body) {
            return;
        }
        BoundingBox3ic b = body.getPlot().getBoundingBox();
        List<BlockPos> cells = BlockPos.betweenClosedStream(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())
                .filter(p -> !level.getBlockState(p).isAir()).map(BlockPos::immutable).toList();
        for (BlockPos p : cells) {
            if (part(level, p) == Part.SKIN) {
                set(level, p, Blocks.AIR.defaultBlockState());
            } else {
                level.destroyBlock(p, true);
            }
        }
        empty(level, cells.stream());
        container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        forgetChunks(level);
    }

    // Sable's engine keeps what stood in a plot for a while after its craft is gone, and its pipeline remembers its last chunk by place:
    // the next craft there would get the old blocks, or have none that anything can touch. Told that the sections are empty, both forget.
    private static void empty(ServerLevel level, Stream<BlockPos> cells) {
        PhysicsPipeline pipeline = SubLevelContainer.getContainer(level).physicsSystem().getPipeline();
        cells.map(SectionPos::of).distinct().forEach(s -> pipeline.handleChunkSectionAddition(
                level.getChunk(s.x(), s.z()).getSection(level.getSectionIndexFromSectionY(s.y())), s.x(), s.y(), s.z(), false));
    }

    // Vanilla remembers its last four chunks by place, a removed craft's too, and the next craft may get that place.
    private static void forgetChunks(ServerLevel level) {
        for (int i = 0; i < 8; i++) {
            level.getChunkSource().getChunk(-1_000_000 - i, -1_000_000, ChunkStatus.FULL, false); // far from everything, not loaded by it
        }
    }

    private static int signal(ServerLevel level, ServerSubLevel craft, @Nullable BlockPos at) {
        if (at == null || Sable.HELPER.getContaining(level, at) != craft) { // left behind, or on another craft's plot
            return 0;
        }
        BlockState state = level.getBlockState(at);
        if (!state.isSignalSource()) {
            return level.getBestNeighborSignal(at);
        }
        int own = 0; // a lever's or a wire's own, not that of the lever or the stronger wire beside it
        for (Direction d : Direction.values()) {
            own = Math.max(own, state.getSignal(level, at, d));
        }
        return own;
    }

    private static @Nullable Part part(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.is(AerospaceRegistry.AERO_PANEL) ? state.getValue(AeroPanelBlock.PART) : null;
    }

    private static AeroPanelBlockEntity panel(Level level, BlockPos pos) {
        return (AeroPanelBlockEntity) level.getBlockEntity(pos);
    }

    private static WingPanels.Panel panel(Level level, BlockPos origin, BlockPos rel) {
        return new WingPanels.Panel(rel, AeroPanelFrame.axes(level.getBlockState(rel.offset(origin))), panel(level, rel.offset(origin)).getData());
    }

    private static void home(ServerLevel level, BlockPos pos) {
        if (part(level, pos) == Part.OUT) {
            set(level, pos, level.getBlockState(pos).setValue(AeroPanelBlock.PART, Part.HOME));
        }
    }

    private static void set(ServerLevel level, BlockPos pos, BlockState state) {
        setting = true;
        try {
            level.setBlock(pos, state, QUIETLY);
        } finally {
            setting = false;
        }
    }

    // ---- every physics step ---------------------------------------------------------------------------------------

    /** Turns the flaps; before {@link WingForces#onPrePhysicsTick}, which gives the craft their lift. */
    public static void onPrePhysicsTick(ForgeSablePrePhysicsTickEvent event) {
        PhysicsPipeline pipeline = event.getPhysicsSystem().getPipeline();
        for (ServerSubLevel craft : SubLevelContainer.getContainer(event.getPhysicsSystem().getLevel()).getAllSubLevels()) {
            WingFlaps k = CRAFTS.get(craft);
            if (k == null || craft.isRemoved() || craft.getMassTracker().isInvalid()) {
                continue;
            }
            for (Flap f : k.flaps) {
                try {
                    k.turn(pipeline, craft, f, event.getTimeStep());
                } catch (RuntimeException e) {
                    CreateAerospace.LOGGER.error("Craft {} loses a flap", craft.getUniqueId(), e);
                    f.leaves = true; // it comes in with the next tick
                }
            }
            k.keepApart(pipeline);
        }
    }

    private void turn(PhysicsPipeline pipeline, ServerSubLevel craft, Flap f, double dt) {
        if (f.leaves || f.body == null || f.body.isRemoved() || f.body.getMassTracker().isInvalid()) {
            return;
        }
        double step = Math.max(-RATE * dt, Math.min(RATE * dt, f.wanted - f.angle));
        f.angle = Math.abs(f.wanted - f.angle) <= RATE * dt ? f.wanted : f.angle + step;
        if (f.body.logicalPose().transformPosition(f.onBody()).distance(craft.logicalPose().transformPosition(f.onCraft(craft))) > ASTRAY) {
            put(craft, f);
        }
        // a joint whose bodies went or were made anew (Sable takes one out and puts it back when it has lost its numbers) stops
        // the whole game when it is turned: none but one made for these very bodies is touched
        MassData[] now = {craft.getMassTracker(), f.body.getMassTracker()};
        boolean sound = f.joint != null && f.jointed[0] == now[0] && f.jointed[1] == now[1] && f.joint.isValid();
        if (!sound) {
            f.unhinge();
            f.joint = pipeline.addConstraint(craft, f.body, new GenericConstraintConfiguration(f.onCraft(craft), f.onBody(),
                    f.turn(), new Quaterniond(), EnumSet.allOf(ConstraintJointAxis.class)));
            f.joint.setContactsEnabled(false);
            f.jointed = now;
        } else if (step != 0) {
            f.joint.setFrame1(f.onCraft(craft), f.turn());
        }
        if (step != 0 || !sound) {
            stamp++;
            pipeline.wakeUp(f.body); // and with it the craft it hangs on
        }
    }

    private List<ServerSubLevel> bodies() {
        return flaps.stream().map(f -> f.body).filter(b -> b != null && isSound(b)).toList();
    }

    private static boolean isSound(ServerSubLevel s) {
        return !s.isRemoved() && !s.getMassTracker().isInvalid();
    }

    // A bearing lets its two crafts pass through each other; so do their flaps, which were parts of them.
    // shortcut: every two of them, near each other or not; ask for their boxes when crafts have dozens
    private void keepApart(PhysicsPipeline pipeline) {
        List<ServerSubLevel> own = bodies(), all = new ArrayList<>(own);
        for (SubLevel s : joined) {
            if (s instanceof ServerSubLevel c && isSound(c)) {
                all.add(c);
                all.addAll(CRAFTS.get(c) instanceof WingFlaps k ? k.bodies() : List.of());
            }
        }
        apart.removeIf(p -> {
            boolean over = !p.joint.isValid() || !own.contains(p.a) || !all.contains(p.b);
            if (over) {
                p.joint.remove(); // what has come off its bearing can be hit again
            }
            return over;
        });
        for (int i = 0; i < own.size(); i++) {
            for (int j = i + 1; j < all.size(); j++) {
                ServerSubLevel a = own.get(i), b = all.get(j);
                if (apart.stream().noneMatch(p -> p.a == a && p.b == b)) {
                    PhysicsConstraintHandle joint = pipeline.addConstraint(a, b, new FreeConstraintConfiguration(
                            new Vector3d(a.getMassTracker().getCenterOfMass()), new Vector3d(b.getMassTracker().getCenterOfMass()), new Quaterniond()));
                    joint.setContactsEnabled(false);
                    apart.add(new Apart(a, b, joint));
                }
            }
        }
    }
}
