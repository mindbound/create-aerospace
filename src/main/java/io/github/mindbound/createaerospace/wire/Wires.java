package io.github.mindbound.createaerospace.wire;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BinaryOperator;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Control wires: the pull of a servo, a control stick or rudder pedals led over hooks to the wire bearing on a flap's hinge, and from there on to further flaps; and the same wire
 * between two spools, which carries Create's rotation ({@link SpoolNet}). A wire is kept by the panel whose bearing it runs to or by a spool ({@link WireKeeper}; between two that could by
 * the one clicked first), as steps along its own axes, so it goes with its craft however that is turned. A wire that has lost one of its parts is cut: it stays, pulls nothing, and works again with the part back.
 */
public final class Wires {

    private Wires() {}

    /** Hooks between a wire's ends, wires kept by one bearing, and blocks from one part to the next, at most. */
    public static final int HOOKS = 16, WIRES = 8, LEG = 32;

    /**
     * {@link Spot#part}: a hook is the tile it is on (0 to 15); a block has one servo, a panel one bearing; a stick pulls for roll and for pitch, pedals for
     * yaw; a spool is a block of its own. Saved with every wire. {@link #READ} is on no wire: the mark that a click on a block leaves for the dial that is to read it.
     */
    public static final int NONE = -1, SERVO = 16, BEARING = 17, ROLL = 18, PITCH = 19, YAW = 20, SPOOL = 21, READ = 22;

    /** A part that wires run to: its block, or the steps to that along a keeper's u, v and FACING; and which part there. */
    public record Spot(BlockPos pos, int part) {
        static final StreamCodec<ByteBuf, Spot> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_LONG.map(BlockPos::of, BlockPos::asLong), Spot::pos,
                ByteBufCodecs.VAR_INT, Spot::part, Spot::new);

        boolean isEnd() {
            return part >= SERVO;
        }

        /** Whether it pulls the wires that run to it: a servo, or what a pilot moves. */
        public boolean isSource() {
            return part == SERVO || isPilots();
        }

        /** A stick's roll or pitch, or the pedals. */
        public boolean isPilots() {
            return part >= ROLL && part <= YAW;
        }
    }

    /**
     * @param end    a source ({@link Spot#isSource}), another panel's bearing or another spool
     * @param hooks  what it is led over, from its keeper on
     * @param away   a pull on the red strand turns the flap here away from its panels' FACING; between two bearings: both turn away together. Told by the
     *               FACINGs, as those are mirrored with the craft: a mirrored rudder then turns the mirrored way. Between two spools: it isn't crossed ({@link #alike})
     * @param hidden hidden by itself, {@code stowed}: with its whole network. Either way it is drawn only for who looks for it; told apart, so that a network comes back as it was
     */
    public record Wire(Spot end, List<Spot> hooks, boolean away, boolean hidden, boolean stowed) {
        public boolean isShown() {
            return !hidden && !stowed;
        }

        CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            int[] n = new int[4 + 4 * hooks.size()];
            for (int k = 0; k <= hooks.size(); k++) {
                Spot s = k == 0 ? end : hooks.get(k - 1);
                n[4 * k] = s.pos.getX();
                n[4 * k + 1] = s.pos.getY();
                n[4 * k + 2] = s.pos.getZ();
                n[4 * k + 3] = s.part;
            }
            tag.putIntArray("Spots", n);
            tag.putBoolean("Away", away);
            tag.putBoolean("Hidden", hidden);
            tag.putBoolean("Stowed", stowed);
            return tag;
        }

        /** Null if it isn't one. */
        static @Nullable Wire read(CompoundTag tag) {
            int[] n = tag.getIntArray("Spots");
            if (n.length < 4 || n.length % 4 != 0 || n.length > 4 + 4 * HOOKS) {
                return null;
            }
            List<Spot> spots = new ArrayList<>();
            for (int k = 0; k < n.length; k += 4) {
                Spot s = new Spot(new BlockPos(n[k], n[k + 1], n[k + 2]), n[k + 3]);
                int most = (HOOKS + 1) * (LEG + 2);
                if (Math.max(Math.max(Math.abs((long) n[k]), Math.abs((long) n[k + 1])), Math.abs((long) n[k + 2])) > most
                        || (k == 0 ? s.part < SERVO || s.part > SPOOL : s.part < 0 || s.part >= SERVO)) {
                    return null;
                }
                spots.add(s);
            }
            return new Wire(spots.getFirst(), List.copyOf(spots.subList(1, spots.size())), tag.getBoolean("Away"), tag.getBoolean("Hidden"), tag.getBoolean("Stowed"));
        }

        Wire going(boolean away) {
            return new Wire(end, hooks, away, hidden, stowed);
        }

        public Wire marked(boolean hidden, boolean stowed) {
            return new Wire(end, hooks, away, hidden, stowed);
        }

        /** The same with every place told another way. */
        Wire with(UnaryOperator<Spot> how) {
            return new Wire(how.apply(end), hooks.stream().map(how).toList(), away, hidden, stowed);
        }
    }

    /** What a keeper keeps. */
    public static List<Wire> read(ListTag tags) {
        List<Wire> wires = new ArrayList<>();
        for (int k = 0; k < Math.min(tags.size(), WIRES); k++) {
            if (Wire.read(tags.getCompound(k)) instanceof Wire w) {
                wires.add(w);
            }
        }
        return List.copyOf(wires);
    }

    public static ListTag write(List<Wire> wires) {
        ListTag tags = new ListTag();
        wires.forEach(w -> tags.add(w.write()));
        return tags;
    }

    // ---- where the parts are --------------------------------------------------------------------------------------

    private static int stamp;

    /** Moves whenever, on a server, something that wires run to is set, changed, loaded or gone. */
    public static int stamp() {
        return stamp;
    }

    public static void changed() {
        stamp++;
    }

    private static final Set<WireKeeper> SHOWN = Collections.newSetFromMap(new WeakHashMap<>());

    /** A client's panel that has a bearing now, or a spool with a wire: the renderer's list. */
    public static void show(WireKeeper keeper) {
        SHOWN.add(keeper);
    }

    /** The panels with a bearing and the spools with a wire in a client's level. */
    public static List<WireKeeper> shown(Level level) {
        SHOWN.removeIf(p -> p.isRemoved() || !p.keeps());
        return SHOWN.stream().filter(p -> p.getLevel() == level).toList(); // not a schematic's or a contraption's
    }

    private static @Nullable BlockEntity at(Level level, BlockPos pos) {
        return level.isLoaded(pos) ? level.getBlockEntity(pos) : null; // asked alone it would load the chunk
    }

    /** Where a part takes hold of a wire, between its strands; null: it isn't there. */
    public static @Nullable Vec3 place(Level level, Spot s) {
        return switch (at(level, s.pos)) {
            case AeroPanelBlockEntity panel when s.part == BEARING && panel.hasBearing() -> panel.collar().at();
            case SpoolBlockEntity x when s.part == SPOOL -> Vec3.atCenterOf(s.pos);
            case KineticBlockEntity x when s.part == READ -> Vec3.atCenterOf(s.pos);
            case null, default -> s.part != BEARING && s.part != READ && Controls.at(level, s.pos) instanceof Controls c && c.place(s.part) instanceof Vec3 in ? in.add(Vec3.atLowerCornerOf(s.pos)) : null;
        };
    }

    /** The same, or where a part that is gone about was. */
    public static Vec3 placeOrCell(Level level, Spot s) {
        return place(level, s) instanceof Vec3 at ? at : Vec3.atCenterOf(s.pos);
    }

    /** The parts a wire runs over, from the one that keeps it. */
    public static List<Spot> spots(WireKeeper keeper, Wire wire) {
        List<Spot> spots = new ArrayList<>();
        spots.add(keeper.spot());
        wire.hooks.forEach(h -> spots.add(keeper.fromHere(h)));
        spots.add(keeper.fromHere(wire.end));
        return spots;
    }

    /** Whether one of its parts is gone. In a chunk that isn't loaded a part may well be there, but a craft's are loaded all at once: there it was left behind. */
    public static boolean isCut(Level level, WireKeeper keeper, Wire wire) {
        boolean aboard = Sable.HELPER.getContaining(level, keeper.getBlockPos()) != null;
        return spots(keeper, wire).stream().anyMatch(s -> level.isLoaded(s.pos) ? place(level, s) == null : aboard);
    }

    private static List<BlockPos> bearings(Level level, BlockPos pos) {
        WingHinges.Hinge h = WingHinges.at(level, pos);
        return (h == null ? List.<BlockPos>of() : h.box().cells()).stream().filter(c -> at(level, c) instanceof AeroPanelBlockEntity p && p.hasBearing()).toList();
    }

    /** The bearing nearest to {@code pos} on the flap with the panel there. Null: none, or no flap. */
    public static @Nullable BlockPos bearingOf(Level level, BlockPos pos) {
        return bearings(level, pos).stream().min(Comparator.comparingInt(c -> c.distManhattan(pos))).orElse(null);
    }

    // All bearings of one flap are one to the wires: it turns as a whole.
    private static BlockPos flap(Level level, BlockPos bearing) {
        WingHinges.Hinge h = WingHinges.at(level, bearing);
        return h == null ? bearing : h.first();
    }

    /** Whether away from its panels' FACING is where a plain wire's red strand pulls a flap: a wing's trailing edge up, a fin's to the left. */
    public static boolean isPlainAway(Level level, BlockPos bearing) {
        WingHinges.Hinge h = WingHinges.at(level, bearing);
        return h == null || h.awayIsDown() == (h.facing().getAxis() != Direction.Axis.Y);
    }

    /**
     * Whether two spools turn the same way, each about its own FACING. A plain wire turns parallel shafts alike as one looks at them, like an open belt; between shafts that aren't it
     * goes by the FACINGs, and so stays what it is when both are turned or mirrored together.
     */
    static boolean alike(Direction a, Direction b, boolean plain) {
        return plain == (a != b.getOpposite());
    }

    /** Whether a wire is crossed: its red strand pulls the other way than a plain one's, or one flap goes up as the other goes down. */
    public static boolean isCrossed(Level level, WireKeeper keeper, Wire wire) {
        Spot end = keeper.fromHere(wire.end);
        return wire.away != plain(level, keeper.getBlockPos(), end);
    }

    private static boolean plain(Level level, BlockPos bearing, Spot end) {
        return end.isPilots() ? follows(level, bearing, end) : isPlainAway(level, bearing) == (end.part == SERVO || isPlainAway(level, end.pos)); // between spools always true
    }

    // Which way a red pull of the pilot's is to turn a flap for the craft to do what the hand or the foot means: leaning to the red side raises the flaps on that
    // side of the stick and lowers the others; pulling back raises those behind the middle of the craft's level panels and lowers those ahead of it; a fin's turn
    // to the red side behind it and away from it ahead, and so does a V-tail's half. shortcut: that middle is near the center of mass on ordinary crafts, and on the ground it is of what
    // stands within 16 blocks of the pilot, another craft too; ask Sable for the center of mass if crafts with their weight at one end are wired wrong
    private static boolean follows(Level level, BlockPos bearing, Spot end) {
        WingHinges.Hinge h = WingHinges.at(level, bearing);
        if (h == null || !(Controls.at(level, end.pos) instanceof Controls c) || !c.has(FittingsBlockEntity.Device.of(end.part)) || end.part == PITCH && h.facing().getAxis() != Direction.Axis.Y) {
            return isPlainAway(level, bearing);
        }
        List<WingPanels.Panel> flat = WingPanels.gather(level, end.pos).panels().stream().filter(p -> p.axes().facing().getAxis() == Direction.Axis.Y).toList();
        Vec3 by = Vec3.atLowerCornerOf(bearing.subtract(end.pos)), middle = flat.stream().map(p -> Vec3.atLowerCornerOf(p.rel())).reduce(Vec3.ZERO, Vec3::add).scale(1.0 / Math.max(1, flat.size()));
        Direction red = c.red(FittingsBlockEntity.Device.of(end.part)), to;
        boolean behind = by.subtract(middle).dot(Vec3.atLowerCornerOf(c.ahead(end.part).getNormal())) <= 0;
        if (h.facing().getAxis() == Direction.Axis.Y) {
            boolean up = end.part == PITCH ? behind : by.dot(Vec3.atLowerCornerOf(red.getNormal())) >= 0;
            if (end.part == YAW && h.axis() != null) { // a V-tail: each half is a fin too, and its trailing edge goes to a side as it is lowered
                double side = h.axis().crossProduct(WingAssembly.vector(h.flow())).dotProduct(WingAssembly.vector(red));
                up = Math.abs(side) > 0.2 ? side > 0 != behind : up; // tilted by more than 11 degrees; the dihedral of an ordinary wing isn't meant
            }
            to = up ? Direction.UP : Direction.DOWN;
        } else {
            to = behind ? red : red.getOpposite();
        }
        return h.facing() == to.getOpposite();
    }

    // Whether it is known now which way a pilot's wire is to turn the flap there. The pedals' goes by the flap's tilt, which one with a panel missing doesn't tell.
    private static boolean canJudge(Level level, BlockPos bearing, int part) {
        return WingHinges.at(level, bearing) instanceof WingHinges.Hinge h && (part != YAW || h.axis() != null);
    }

    // The wires of a stick or pedals there, as far as it is known which way they are to pull.
    private static List<Kept> pilots(Level level, BlockPos pos, FittingsBlockEntity.Device d) {
        List<Kept> there = new ArrayList<>();
        for (AeroPanelBlockEntity p : WingPanels.near(level, pos, AeroPanelBlockEntity.class)) {
            p.wires().stream().filter(w -> p.fromHere(w.end).pos.equals(pos) && FittingsBlockEntity.Device.of(w.end.part) == d && canJudge(level, p.getBlockPos(), w.end.part)).map(w -> new Kept(p, w)).forEach(there::add);
        }
        return there;
    }

    /** A stick or pedals have come to a console that stands: their wires pull as plain ones do there. */
    static void judge(Level level, BlockPos pos, FittingsBlockEntity.Device d) {
        pilots(level, pos, d).forEach(k -> k.keeper.replaceWire(k.wire, k.wire.going(plain(level, k.keeper.getBlockPos(), k.keeper.fromHere(k.wire.end)))));
    }

    /** Puts on or turns a device. A stick's or pedals' wires then pull the way they are to again: a wire keeps how it turns its flap, not where the pilot's right is. */
    static boolean placed(Level level, BlockPos pos, FittingsBlockEntity.Device d, BooleanSupplier how) {
        List<Kept> there = d == FittingsBlockEntity.Device.SERVO ? List.of() : pilots(level, pos, d), crossed = new ArrayList<>();
        there.stream().filter(k -> place(level, k.keeper.fromHere(k.wire.end)) != null && isCrossed(level, k.keeper, k.wire)).forEach(crossed::add);
        if (!how.getAsBoolean()) {
            return false;
        }
        there.forEach(k -> k.keeper.replaceWire(k.wire, k.wire.going(plain(level, k.keeper.getBlockPos(), k.keeper.fromHere(k.wire.end)) != crossed.contains(k))));
        return true;
    }

    // ---- what pulls what ------------------------------------------------------------------------------------------

    /** What pulls, and which way that turns a flap: 1 away from the panels' FACING, -1 toward it, 0 neither. */
    public record Pull(Spot source, int way) {}

    /** How far they turn a flap away from its panels' FACING, all together at most one full pull; {@code held}: with no signal to any of them and no pilot. */
    public static double away(Level level, List<Pull> pulls, boolean held) {
        double away = 0;
        for (Pull p : pulls) {
            away += Controls.at(level, p.source.pos) instanceof Controls c ? p.way * (held ? c.held(p.source.part) : c.pull(p.source.part)) : 0;
        }
        return Math.clamp(away, -15, 15);
    }

    private record Link(Spot to, int way) {}

    /** A wire's end as the net knows it: any bearing of a flap is the one at its first panel. */
    private static Spot node(Level level, Spot end) {
        return end.part == BEARING ? new Spot(flap(level, end.pos), BEARING) : end;
    }

    /**
     * What pulls each flap, by the place of its first panel, among a craft's panels. A source that reaches one several ways pulls it once, by the way
     * with the fewest wires; not at all if two such ways would turn it against each other.
     */
    public static Map<BlockPos, List<Pull>> net(Level level, Collection<AeroPanelBlockEntity> panels) {
        Map<Spot, List<Link>> links = new HashMap<>();
        for (AeroPanelBlockEntity p : panels) {
            for (Wire w : p.wires()) {
                if (spots(p, w).stream().allMatch(s -> place(level, s) != null)) {
                    Spot here = node(level, new Spot(p.getBlockPos(), BEARING)), there = node(level, p.fromHere(w.end));
                    links.computeIfAbsent(here, k -> new ArrayList<>()).add(new Link(there, w.away ? 1 : -1));
                    if (!there.isSource()) {
                        links.computeIfAbsent(there, k -> new ArrayList<>()).add(new Link(here, w.away ? 1 : -1));
                    }
                }
            }
        }
        Map<BlockPos, List<Pull>> net = new HashMap<>();
        for (Spot flap : links.keySet()) {
            List<Pull> pulls = new ArrayList<>();
            Set<Spot> seen = new HashSet<>();
            Map<Spot, Integer> at = Map.of(flap, 1); // the flaps so many wires away, and which way they turn with this one
            while (!at.isEmpty()) {
                seen.addAll(at.keySet());
                Map<Spot, Integer> next = new HashMap<>(), sources = new HashMap<>();
                at.forEach((from, way) -> {
                    for (Link l : links.getOrDefault(from, List.of())) {
                        if (!seen.contains(l.to)) {
                            (l.to.isSource() ? sources : next).merge(l.to, way * l.way, (a, b) -> a.equals(b) ? a : 0);
                        }
                    }
                });
                sources.forEach((source, way) -> pulls.add(new Pull(source, way)));
                seen.addAll(sources.keySet());
                at = next;
            }
            net.put(flap.pos, pulls);
        }
        return net;
    }

    // ---- networks --------------------------------------------------------------------------------------------------

    /** What a network is called by: the pilot's before a servo, and where nothing pulls the first flap or spool; then by its place, or it would change from one look to the next. */
    public static final Comparator<Spot> FIRST = Comparator.comparing((Spot s) -> !s.isPilots()).thenComparing(s -> !s.isSource()).thenComparing(Spot::part).thenComparing(Spot::pos);

    /** @param own its network, {@code line} that of the flaps or spools it is joined to: another one's if several pull the same flap */
    private record Net(Spot own, Spot line) {}

    /**
     * The network of each wire. A wire to something that pulls is that one's: a stick and a servo for trim on one elevator are two networks. One that goes on from flap to flap belongs to the
     * first that pulls them, and those between spools to the first spool of their line. Cut wires count: their network is still to be told.
     */
    public static Map<Kept, Spot> networks(Level level, Collection<? extends WireKeeper> keepers) {
        Map<Kept, Spot> own = new HashMap<>();
        nets(level, keepers).forEach((k, net) -> own.put(k, net.own));
        return own;
    }

    private static Map<Kept, Net> nets(Level level, Collection<? extends WireKeeper> keepers) {
        Map<Kept, Spot> here = new HashMap<>(), there = new HashMap<>();
        Map<Spot, Spot> first = new HashMap<>(); // of a flap or a spool, the first that is joined to it
        for (WireKeeper keeper : keepers) {
            for (Wire w : keeper.wires()) {
                Kept k = new Kept(keeper, w);
                Spot from = node(level, keeper.spot()), end = keeper.fromHere(w.end), to = at(level, end.pos) == null ? end : node(level, end); // asked for a flap that isn't loaded it would load the chunk
                here.put(k, from);
                there.put(k, to);
                first.merge(from, to.isSource() ? to : from, BinaryOperator.minBy(FIRST));
                if (!to.isSource()) {
                    first.merge(to, to, BinaryOperator.minBy(FIRST));
                }
            }
        }
        for (boolean more = true; more; ) {
            more = false;
            for (Map.Entry<Kept, Spot> e : there.entrySet()) {
                if (!e.getValue().isSource()) {
                    Spot a = here.get(e.getKey()), b = e.getValue(), least = BinaryOperator.minBy(FIRST).apply(first.get(a), first.get(b));
                    more |= !least.equals(first.put(a, least)) | !least.equals(first.put(b, least));
                }
            }
        }
        Map<Kept, Net> nets = new HashMap<>();
        there.forEach((k, to) -> nets.put(k, new Net(to.isSource() ? to : first.get(here.get(k)), first.get(here.get(k)))));
        return nets;
    }

    /**
     * Any of them put away: all come back, each as it was. Else all are put away, or shown if each of them is hidden by itself. Only those a player may change count, or one that stays as it is
     * would turn each click the same way.
     */
    private static void toggleNetwork(Kept clicked, Predicate<BlockPos> mayChange) {
        Level level = clicked.keeper.getLevel();
        // shortcut: on the ground a craft parked within some 64 blocks is looked through, too; its wires are never of this network
        List<WireKeeper> near = WingPanels.near(level, clicked.keeper.getBlockPos(), WireKeeper.class);
        Map<Kept, Net> nets = nets(level, near);
        Spot net = nets.get(clicked).own;
        List<Kept> all = nets.keySet().stream().filter(k -> nets.get(k).own.equals(net) && mayChange.test(k.keeper.getBlockPos())).toList();
        Set<Spot> lines = all.stream().map(k -> nets.get(k).line).collect(Collectors.toSet());
        boolean back = all.stream().anyMatch(k -> k.wire.stowed), away = !back && all.stream().anyMatch(k -> k.wire.isShown());
        for (WireKeeper keeper : near) {
            List<Wire> now = keeper.wires().stream().map(w -> {
                Net n = nets.get(new Kept(keeper, w));
                // from flap to flap they may have been put away as another network's, which has come to pull them or no longer does
                return n.own.equals(net) ? w.marked(w.hidden && (back || away), away) : back && n.own.equals(n.line) && lines.contains(n.line) && !w.end.isSource() ? w.marked(w.hidden, false) : w;
            }).toList();
            if (!now.equals(keeper.wires()) && mayChange.test(keeper.getBlockPos())) {
                keeper.setWires(now);
            }
        }
    }

    // ---- putting on -----------------------------------------------------------------------------------------------

    /** The parts clicked so far with a wire in hand. */
    public record Laying(ResourceKey<Level> dimension, List<Spot> spots) {
        public static final StreamCodec<ByteBuf, Laying> STREAM_CODEC = StreamCodec.composite(ResourceKey.streamCodec(Registries.DIMENSION), Laying::dimension,
                Spot.STREAM_CODEC.apply(ByteBufCodecs.list(HOOKS + 1)), Laying::spots, Laying::new);

        /** Whether it is no wire yet but a block marked for a dial. */
        public boolean isMark() {
            return spots.size() == 1 && spots.getFirst().part == READ;
        }

        /** Whether all of them are still there and on the craft (or all on the ground) of {@code pos}. */
        public boolean goesOnTo(Level level, BlockPos pos) {
            SubLevel craft = Sable.HELPER.getContaining(level, pos);
            return level.dimension() == dimension && spots.stream().allMatch(s -> canBeWired(level, s) && Sable.HELPER.getContaining(level, s.pos) == craft);
        }
    }

    /** A click with a wire or a wire bearing on an aero panel. */
    public static ItemInteractionResult clickPanel(ItemStack stack, Level level, Player player, InteractionHand hand, BlockPos pos) {
        if (!stack.is(AerospaceRegistry.WIRE_BEARING)) {
            BlockPos bearing = bearingOf(level, pos);
            if (bearing == null && player.getOffhandItem().is(AerospaceRegistry.WIRE_BEARING)) {
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION; // the other hand puts one there
            }
            return click(stack, level, player, hand, bearing != null ? new Spot(bearing, BEARING) : new Spot(pos, NONE));
        }
        if (!player.mayBuild()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            String refusal = putBearing(level, player, pos);
            if (refusal == null) {
                stack.consume(1, player);
                level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 1, 1);
            }
            tell(player, refusal == null ? "bearing.done" : refusal);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    // Null, or why not.
    private static @Nullable String putBearing(Level level, Player player, BlockPos pos) {
        WingHinges.Hinge h = WingHinges.at(level, pos);
        if (h == null || h.point() == null) {
            return h == null ? "bearing.no_flap" : "bearing.not_whole";
        }
        if (bearingOf(level, pos) != null) {
            return "bearing.has_one";
        }
        if (!(level.getBlockEntity(pos) instanceof AeroPanelBlockEntity panel) || !level.mayInteract(player, pos)) {
            return "not_allowed";
        }
        panel.setBearing();
        return null;
    }

    /** A click with a wire on a part. One end is a flap's bearing, the other a source or another bearing, or both are spools; those between are hooks. Sneaking it takes the last one back. */
    static ItemInteractionResult click(ItemStack stack, Level level, Player player, InteractionHand hand, Spot spot) {
        if (!stack.is(AerospaceRegistry.CONTROL_WIRE) || !player.mayBuild()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (player.isSecondaryUseActive()) { // reaches here from a flap that is out
            stack.use(level, player, hand);
        } else if (!level.isClientSide && lay(stack, level, player, spot) instanceof String what) {
            tell(player, what);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    // A bearing on no flap can't: which way a plain wire would turn it isn't known.
    private static boolean canBeWired(Level level, Spot s) {
        return place(level, s) != null && (s.part != BEARING || WingHinges.at(level, s.pos) != null);
    }

    // What to tell the player; null: nothing.
    private static @Nullable String lay(ItemStack stack, Level level, Player player, Spot spot) {
        Laying laying = stack.get(AerospaceRegistry.LAYING) instanceof Laying begun && !begun.isMark() ? begun : null;
        if (!canBeWired(level, spot)) {
            return !(level.getBlockEntity(spot.pos) instanceof AeroPanelBlockEntity) ? "nothing_there" : laying != null && laying.spots.getFirst().part == SPOOL ? "spool_to_spool" : WingHinges.at(level, spot.pos) == null ? "bearing.no_flap" : "no_bearing";
        }
        boolean goesOn = laying != null && laying.goesOnTo(level, spot.pos);
        List<Spot> spots = goesOn ? laying.spots : List.of();
        if (spots.isEmpty()) {
            if (!spot.isEnd()) {
                return laying == null ? "start_at_an_end" : "not_from_there";
            }
        } else if (spots.contains(spot)) {
            return null; // a slow click counts again
        } else if (spot.isEnd() && (spot.part == SPOOL) != (spots.getFirst().part == SPOOL)) {
            return "spool_to_spool";
        } else if (spot.isSource() && spots.getFirst().isSource()) {
            return "two_sources";
        } else if (place(level, spots.getLast()).distanceTo(place(level, spot)) > LEG) {
            return "too_long";
        } else if (spot.isEnd()) {
            return finish(stack, level, player, spots, spot);
        } else if (spots.size() > HOOKS) {
            return "too_many_hooks";
        }
        List<Spot> now = new ArrayList<>(spots);
        now.add(spot);
        stack.set(AerospaceRegistry.LAYING, new Laying(level.dimension(), List.copyOf(now)));
        level.playSound(null, spot.pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.6f, 1.2f);
        return !spots.isEmpty() ? "over_hook" : spot.isPilots() || spot.part == SPOOL ? "started." + name(spot) : laying != null ? "started_anew" : "started";
    }

    /** What a wire's far end is, as the texts name it. */
    public static String name(Spot end) {
        return switch (end.part) {
            case BEARING -> "bearings";
            case ROLL -> "roll";
            case PITCH -> "pitch";
            case YAW -> "yaw";
            case SPOOL -> "spool";
            default -> "servo";
        };
    }

    private static String finish(ItemStack stack, Level level, Player player, List<Spot> spots, Spot last) {
        Spot first = spots.getFirst();
        if (first.part == BEARING && last.part == BEARING && flap(level, first.pos).equals(flap(level, last.pos))) {
            return "same_flap";
        }
        boolean on = !first.isSource(); // the one that keeps it is the first
        Spot here = on ? first : last, end = on ? last : first;
        WireKeeper keeper = (WireKeeper) level.getBlockEntity(here.pos);
        List<Kept> there = new ArrayList<>(between(level, first, last));
        there.addAll(between(level, last, first));
        if (!level.mayInteract(player, here.pos) || !level.mayInteract(player, end.pos) || there.stream().anyMatch(k -> !level.mayInteract(player, k.keeper.getBlockPos()))) {
            return "not_allowed";
        }
        Kept whole = there.stream().filter(k -> !isCut(level, k.keeper, k.wire)).findFirst().orElse(null);
        if (whole != null) { // laid again: crossed, or uncrossed; all of them one way, or two bearings of a flap would pull against each other
            there.forEach(k -> k.keeper.replaceWire(k.wire, k.wire.going(!whole.wire.away)));
            stack.remove(AerospaceRegistry.LAYING);
            level.playSound(null, last.pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.8f, 0.8f);
            return isCrossed(level, whole.keeper, whole.wire.going(!whole.wire.away)) ? "crossed" : "uncrossed";
        }
        // laid again a cut one takes the new way, and pulls as it did: this keeper's own first, or it would keep two to one end
        Spot to = keeper.toHere(end);
        Kept cut = there.stream().min(Comparator.comparing(k -> k.keeper != keeper || !k.wire.end.equals(to))).orElse(null);
        if (keeper.wires().size() - (cut != null && cut.keeper == keeper ? 1 : 0) >= WIRES) {
            return here.part == SPOOL ? "full.spool" : "full";
        }
        if (cut == null && end.isPilots() && !canJudge(level, here.pos, end.part)) {
            return "bearing.not_whole";
        }
        if (cut != null) { // the others may be mended by a hook put back: all one way, as above
            there.stream().filter(k -> k != cut).forEach(k -> k.keeper.replaceWire(k.wire, k.wire.going(cut.wire.away)));
            cut.keeper.replaceWire(cut.wire, null);
        }
        List<Spot> hooks = spots.subList(1, spots.size());
        List<Wire> wires = new ArrayList<>(keeper.wires());
        wires.add(new Wire(to, (on ? hooks : hooks.reversed()).stream().map(keeper::toHere).toList(), cut == null ? plain(level, here.pos, end) : cut.wire.away, cut != null && cut.wire.hidden, cut != null && cut.wire.stowed));
        keeper.setWires(wires);
        stack.remove(AerospaceRegistry.LAYING);
        if (cut == null) {
            stack.consume(1, player);
        }
        level.playSound(null, last.pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 0.8f, 1);
        return cut != null ? "mended" : end.isPilots() || end.part == SPOOL ? "done." + name(end) : "done";
    }

    /** A wire and the one that keeps it. */
    public record Kept(WireKeeper keeper, Wire wire) {}

    // The wires that one end keeps to the other: a spool, or a flap, whichever of its bearings and to whichever of the other's.
    private static List<Kept> between(Level level, Spot one, Spot other) {
        List<Kept> found = new ArrayList<>();
        for (BlockPos c : one.part == BEARING ? bearings(level, one.pos) : one.part == SPOOL ? List.of(one.pos) : List.<BlockPos>of()) {
            WireKeeper keeper = (WireKeeper) level.getBlockEntity(c);
            for (Wire w : keeper.wires()) {
                Spot end = keeper.fromHere(w.end);
                if (end.part == other.part && (end.pos.equals(other.pos) || end.part == BEARING && flap(level, end.pos).equals(flap(level, other.pos)))) {
                    found.add(new Kept(keeper, w));
                }
            }
        }
        return found;
    }

    static void tell(Player player, String what) {
        player.displayClientMessage(Component.translatable("create_aerospace.wire." + what), true);
    }

    // ---- by what is lit under the crosshair --------------------------------------------------------------------------

    /** What can be done to a wire or a bearing that needn't be in sight. */
    public enum Change {
        /** A wire is hidden, or shown if it isn't drawn. */
        HIDE,
        TAKE,
        /** The same for all wires of its network: put away together they come back as each of them was. */
        NETWORK,
        /** A hook or a servo is hidden or shown, or a block of any other mod that an airframe is near. */
        PART;

        static final StreamCodec<ByteBuf, Change> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(i -> values()[Math.floorMod(i, values().length)], Change::ordinal);
    }

    /** Changes the wire kept to {@code end} (steps), or a panel's bearing (null: with all the wires it keeps). What comes off; null: there is no such thing. {@code mayChange}: which others, too. */
    static @Nullable List<ItemStack> change(WireKeeper keeper, @Nullable Spot end, Change what, Predicate<BlockPos> mayChange) {
        if (end == null) {
            if (!(keeper instanceof AeroPanelBlockEntity panel) || !panel.hasBearing() || what != Change.TAKE) {
                return null;
            }
            List<ItemStack> parts = panel.wireParts();
            panel.clearWireParts();
            return parts;
        }
        Wire wire = keeper.wires().stream().filter(w -> w.end.equals(end)).findFirst().orElse(null);
        if (wire == null || what == Change.PART) {
            return null;
        }
        if (what == Change.NETWORK) {
            toggleNetwork(new Kept(keeper, wire), mayChange);
            return List.of();
        }
        keeper.replaceWire(wire, what == Change.TAKE ? null : wire.marked(wire.isShown(), false));
        return what == Change.TAKE ? List.of(new ItemStack(AerospaceRegistry.CONTROL_WIRE.get())) : List.of();
    }
}
