package io.github.mindbound.createaerospace.cell;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.entity.EntitySubLevelUtil;
import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import dev.ryanhcode.sable.api.math.OrientedBoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.LivingEntityMovementExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.IntStream;

/**
 * Keeps mobs, players and items on their side of a closed skin aboard. Sable pushes them out of whatever they overlap, in as many steps as their own motion asks for, however fast a wall comes at them:
 * in a tumble a plate of the skin can be past somebody's middle at the next step, and then it pushes them out on the far side.
 */
public final class SkinGuard {

    private SkinGuard() {}

    /** Whoever goes further than this in a tick, in blocks aboard, was put there: an ender pearl, a command. */
    private static final double FAR = 4;
    /** So far from the skin somebody's middle is put back: past the plate that is met there, or that would push it out again. */
    private static final double CLEAR = 0.15;
    /** So near it, on its way there, it counts as through: nobody is as thin, and a rounding could take it to the other side. */
    private static final double NEAR = 0.05;
    /** As the skin stands a hundredth of a block outside of its hoops, two pieces that meet at an edge can stand as far apart. */
    private static final double GAP = 0.011;
    /** Whoever doesn't fit in there is put in the nearest place where they do, so far from it at most. */
    private static final double ROOM = 1.5, WIDE = 3; // with 1 people in a low cabin that banks got out; with 1.5 alone a pig in a narrow tail was held there for good
    private static final List<Vec3> ROUND = round(ROOM), ROUND_WIDE = round(WIDE);

    /** Who fitted nowhere, and until which of their ticks it isn't tried again: a search in vain takes some milliseconds. */
    private static final int PAUSE = 10;
    private static final Map<Entity, Integer> CRAMPED = Collections.synchronizedMap(new WeakHashMap<>());

    private static List<Vec3> round(double reach) {
        int far = (int) (reach * 4), n = 2 * far + 1;
        return IntStream.range(0, n * n * n).mapToObj(i -> new Vec3(i % n - far, i / n % n - far, i / n / n - far).scale(0.25)).filter(v -> v.length() <= reach).sorted(Comparator.comparingDouble(Vec3::lengthSqr)).toList();
    }

    public static void tick(EntityTickEvent.Post event) {
        Entity e = event.getEntity();
        // what a player steers is moved by that player's client, and the server takes that back as soon as a craft carries it along: such a boat stays in none, whatever its walls are
        if (!e.level().isClientSide && !(e.getControllingPassenger() instanceof Player) && (e instanceof LivingEntity && !(e instanceof Player || e instanceof Vex) || e instanceof ItemEntity || e instanceof VehicleEntity)) {
            guard(e);
        }
    }

    /** A server leaves its players' motion to their clients, and those tell it where they are right after this. */
    public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity().isLocalPlayer()) {
            guard(event.getEntity());
        }
    }

    private static void guard(Entity e) {
        // an item is without physics as long as something overlaps it, a boat too, and would slide out; players in boots that turn them with the craft: their middle is elsewhere, and in a tumble nothing squeezes them
        if (e.noPhysics && !(e instanceof ItemEntity) || e.isPassenger() || e instanceof Player && EntitySubLevelUtil.hasCustomEntityOrientation(e)) {
            return;
        }
        Vec3 middle = new Vec3(0, e.getBbHeight() / 2, 0), was = new Vec3(e.xo, e.yo, e.zo).add(middle), is = e.position().add(middle);
        for (SubLevel craft : Sable.HELPER.getAllIntersecting(e.level(), new BoundingBox3d(new AABB(was, is)))) {
            Vec3 from = craft.lastPose().transformPositionInverse(was), to = craft.logicalPose().transformPositionInverse(is);
            // where the world has no room for them, on the ground under a craft that comes down, they go where Sable has them: put back all the same they would sink into it
            if (from.distanceToSqr(to) < FAR * FAR && kept(e.level(), from, to) instanceof Vec3 back && room(e, craft, back) instanceof Vec3 there) {
                e.setPos(craft.logicalPose().transformPosition(there).subtract(middle));
                e.setDeltaMovement(Sable.HELPER.getTrackingSubLevel(e) == craft ? Vec3.ZERO : still(e, craft, there));
                return;
            }
        }
    }

    /** At rest at a place aboard, for whom Sable doesn't carry along: with no speed in the world a wall that flies on would run into them again. What it adds by itself to people who came off a craft isn't wanted twice. */
    private static Vec3 still(Entity e, SubLevel craft, Vec3 at) {
        Vec3 way = craft.logicalPose().transformPosition(at).subtract(craft.lastPose().transformPosition(at));
        return e instanceof LivingEntityMovementExtension l ? way.subtract(l.sable$getInheritedVelocity().x, l.sable$getInheritedVelocity().y, l.sable$getInheritedVelocity().z) : way;
    }

    /** Where somebody is put who is to be at a place aboard; null: nowhere, the world is in the way. A boat isn't: whoever weren't put back for that would be lost. */
    private static @Nullable Vec3 room(Entity e, SubLevel craft, Vec3 at) {
        int wait = CRAMPED.getOrDefault(e, 0) - e.tickCount;
        if (wait <= 0 || wait > PAUSE) { // more: another's, who had the same number
            Vec3 there = roomy(e, craft, at, false);
            if (there != null || (there = roomy(e, craft, at, true)) != null) {
                return there;
            }
            CRAMPED.put(e, e.tickCount + PAUSE);
        }
        return e.level().noBlockCollision(e, standing(e, craft.logicalPose().transformPosition(at), e.getBbHeight())) ? at : null; // too big for the cabin: better stuck in its wall than out of it
    }

    /** The nearest place aboard, on the same side of the skin, where a body fits, both between what is aboard and in the world; in a cabin too low for it, where its lower half does, or a quarter: Sable has them stand like that, too. */
    private static @Nullable Vec3 roomy(Entity e, SubLevel craft, Vec3 at, boolean far) {
        Level level = e.level();
        LevelReusedVectors sink = new LevelReusedVectors();
        Quaterniond upright = craft.logicalPose().orientation().conjugate(new Quaterniond()); // in the world
        double wide = e.getBbWidth() - 0.05, tall = e.getBbHeight() - 0.05, reach = Math.sqrt(2 * wide * wide + tall * tall) / 2 + (far ? WIDE : ROOM);
        List<AABB> aboard = new ArrayList<>();
        level.getBlockCollisions(e, AABB.ofSize(at, 2 * reach, 2 * reach, 2 * reach)).forEach(s -> aboard.addAll(s.toAabbs()));
        List<OrientedBoundingBox3d> boxes = aboard.stream().map(b -> new OrientedBoundingBox3d(b.getCenter().x, b.getCenter().y, b.getCenter().z, b.getXsize(), b.getYsize(), b.getZsize(), new Quaterniond(), sink)).toList();
        for (double high : new double[] {tall, tall / 2, tall / 4}) {
            Vector3d down = upright.transform(new Vector3d(0, (high - tall) / 2, 0));
            Vector3d x = upright.transform(new Vector3d(wide, 0, 0)).absolute(), y = upright.transform(new Vector3d(0, high, 0)).absolute(), size = upright.transform(new Vector3d(0, 0, wide)).absolute().add(x).add(y); // of the box around it aboard
            for (Vec3 off : far ? ROUND_WIDE : ROUND) {
                Vec3 p = at.add(off), middle = p.add(down.x, down.y, down.z);
                OrientedBoundingBox3d body = new OrientedBoundingBox3d(middle.x, middle.y, middle.z, wide, high, wide, upright, sink);
                AABB near = AABB.ofSize(middle, size.x, size.y, size.z);
                if (IntStream.range(0, boxes.size()).noneMatch(i -> aboard.get(i).intersects(near) && OrientedBoundingBox3d.sat(body, boxes.get(i)).lengthSquared() > 0)
                        && level.noBlockCollision(e, standing(e, craft.logicalPose().transformPosition(p), high)) && !isParted(level, at, off) && (high == tall || !isParted(level, p, middle.subtract(p)))) { // nor may what fits stand on the other side
                    return p;
                }
            }
        }
        return null;
    }

    /** Whether closed skin lies on a way, or two pieces of it meet there: a way through the crack between them once let somebody out. */
    public static boolean isParted(Level level, Vec3 from, Vec3 way) {
        return before(level, from, way, GAP) != null;
    }

    /** Not a hair smaller than it is: with its feet in a block of the world a body falls right through it. */
    private static AABB standing(Entity e, Vec3 middle, double high) {
        double half = e.getBbWidth() / 2, feet = middle.y - e.getBbHeight() / 2;
        return new AABB(middle.x - half, feet, middle.z - half, middle.x + half, feet + high, middle.z + half);
    }

    /**
     * Where somebody whose middle went from one place to another, in a level's own coordinates, has to stay; null: no closed skin lies between. By the skin itself and not by what is met of it: between those plates
     * there are gaps.
     */
    public static @Nullable Vec3 kept(Level level, Vec3 from, Vec3 to) {
        double length = to.distanceTo(from);
        Vec3 back = length < 1e-4 ? null : before(level, from, to.subtract(from).scale(1 + NEAR / length), GAP);
        return back == null || before(level, from, back.subtract(from), 0) != null ? null : back; // it only went by an edge outside, where the piece round the corner looks away
    }

    /** Before the first piece of closed skin on a way; {@code beside}: also by one that it passes so near. */
    private static @Nullable Vec3 before(Level level, Vec3 from, Vec3 way, double beside) {
        Vec3 out = null;
        double first = 1;
        AABB near = new AABB(from, from.add(way)).inflate(1); // a piece may be kept in the next cell
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(near.minX, near.minY, near.minZ), BlockPos.containing(near.maxX, near.maxY, near.maxZ))) {
            if (!CellBlock.isCell(level.getBlockState(p)) || !(level.getBlockEntity(p) instanceof CellBlockEntity c) || !(c.pieces() instanceof Pieces pieces)) {
                continue;
            }
            Vector3d eye = new Vector3d(from.x - p.getX(), from.y - p.getY(), from.z - p.getZ()), step = new Vector3d(way.x, way.y, way.z);
            for (Pieces.Skin k : pieces.skins()) {
                double t = k.isSkin() && k.met() ? k.sheet().meet(eye, step, beside) : Double.NaN;
                if (t <= first) {
                    first = t;
                    Vector3d n = k.outside();
                    double off = new Vector3d(eye).sub(k.sheet().o()).dot(n), more = Math.copySign(Math.max(0, CLEAR - Math.abs(off)), off);
                    out = from.add(n.x * more, n.y * more, n.z * more);
                }
            }
        }
        return out;
    }
}
