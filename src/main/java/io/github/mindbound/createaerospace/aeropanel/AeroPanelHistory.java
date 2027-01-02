package io.github.mindbound.createaerospace.aeropanel;

import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.Cover;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Undo and redo of aero panel edits, and of an airframe's pulled hoops, per player, kept on the server in memory: at most {@link #STEPS} steps each
 * way, gone when the player logs out or the server stops (also when single player switches worlds). A step lists the
 * panels an edit changed, with their block state and their data before and after; every edit of one drag carries the
 * same stroke id and becomes one step (up to {@link #STEP_PANELS} panels).
 *
 * <p>Undo puts back the "before" data of each panel that still has the step's block state and "after" data, and
 * leaves any other panel as it is (someone or something changed or turned it since, or the caller may not change
 * it), saying how many. Then each panel it put back gives its shared points to neighbours outside the step (a panel
 * placed since, one left as it is), so the wing stays closed; a neighbour this would fold over, draw apart or that the
 * caller may not change is left alone. Redo works the same way round. A step is only undone in its own dimension.
 * A step of hoops holds frames in place of panels and goes by the same rules, but for shared points: they have none.
 * Paint goes by the panel of a cover, not by the frame, and a frame that came into one of its bays since, copying the paint, follows, or that bay would be left half painted.
 */
public final class AeroPanelHistory {

    public static final int STEPS = 32;
    /** Most panels one step holds; a stroke touching more goes on in a new step. */
    public static final int STEP_PANELS = 4096;
    /** Stroke id 0: an edit that never joins another (commands). */
    public static final int NO_STROKE = 0;
    /** Whose history the server console's commands use. */
    public static final UUID CONSOLE = new UUID(0, 0);

    private static final Map<UUID, AeroPanelHistory> HISTORIES = new ConcurrentHashMap<>();

    private final Deque<Step> undo = new ArrayDeque<>();
    private final Deque<Step> redo = new ArrayDeque<>();

    private record Entry(BlockState state, AeroPanelData before, AeroPanelData[] after) {
        AeroPanelData at(boolean end) {
            return end ? after[0] : before;
        }
    }

    /** A frame's part of a step; before and after are the same for one that a click on its bay left as it was. */
    public record Hoop(BlockState state, AirframeData before, AirframeData after) {}

    private record Step(ResourceKey<Level> dimension, int stroke, Map<BlockPos, Entry> panels, Map<BlockPos, Hoop> hoops) {
        Step(ResourceKey<Level> dimension, int stroke) {
            this(dimension, stroke, new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        int size() {
            return panels.size() + hoops.size();
        }
    }

    /** What an undo or redo did. */
    public record Outcome(boolean hadStep, int restored, int skipped, int joined, boolean hoops) {
        public String describe(boolean redo) {
            String verb = redo ? "Redid" : "Undid", one = hoops ? " frame" : " panel";
            if (!hadStep) {
                return redo ? "Nothing to redo" : "Nothing to undo";
            }
            String text = verb + (hoops ? " an airframe edit (" : " an aero panel edit (") + restored + one + (restored == 1 ? ")" : "s)");
            if (skipped > 0) {
                text += "; " + skipped + one + (skipped == 1 ? " was" : "s were") + " changed since and left as they are";
            }
            if (joined > 0) {
                text += "; " + joined + (joined == 1 ? " neighbor follows" : " neighbors follow") + (hoops ? " in shared bays" : " at shared points");
            }
            return text;
        }
    }

    public static AeroPanelHistory of(UUID player) {
        return HISTORIES.computeIfAbsent(player, id -> new AeroPanelHistory());
    }

    public static void forget(UUID player) {
        HISTORIES.remove(player);
    }

    public static void forgetAll() {
        HISTORIES.clear();
    }

    /** Records a batch's changes: a new step, or part of the last one when it carries the same stroke id. */
    public synchronized void record(ResourceKey<Level> dimension, int stroke, List<AeroPanelEdits.Change> changes) {
        if (changes.isEmpty()) {
            return;
        }
        Step last = undo.peekLast();
        Step step;
        if (stroke != NO_STROKE && redo.isEmpty() && last != null && last.stroke() == stroke
                && last.dimension().equals(dimension) && last.hoops().isEmpty() && last.panels().size() + changes.size() <= STEP_PANELS
                && continues(last, changes)) {
            step = last;
        } else {
            step = push(new Step(dimension, stroke));
        }
        redo.clear();
        for (AeroPanelEdits.Change change : changes) {
            Entry entry = step.panels().get(change.pos());
            if (entry == null) {
                step.panels().put(change.pos().immutable(), new Entry(change.state(), change.before(), new AeroPanelData[] {change.after()}));
            } else {
                entry.after()[0] = change.after();
            }
        }
    }

    private Step push(Step step) {
        undo.addLast(step);
        while (undo.size() > STEPS) {
            undo.removeFirst();
        }
        return step;
    }

    /** Records what one payload pulled. */
    public synchronized void recordHoops(ResourceKey<Level> dimension, int stroke, Map<BlockPos, Hoop> changes) {
        if (changes.isEmpty()) {
            return;
        }
        Step last = undo.peekLast();
        boolean goesOn = stroke != NO_STROKE && redo.isEmpty() && last != null && last.panels().isEmpty() && last.stroke() == stroke && last.dimension().equals(dimension) && changes.entrySet().stream().allMatch(
                e -> !(last.hoops().get(e.getKey()) instanceof Hoop h) || e.getValue().before().isAsLeft(h.after()) && Objects.equals(e.getValue().before().cover(), h.after().cover()) && sameFrame(e.getValue().state(), h.state()));
        Step step = goesOn ? last : push(new Step(dimension, stroke));
        redo.clear();
        changes.forEach((pos, h) -> step.hoops().merge(pos.immutable(), h, (first, now) -> new Hoop(first.state(), first.before(), now.after())));
        if (step.hoops().values().stream().allMatch(h -> h.before().set() == h.after().set() && h.after().isAsLeft(h.before()) && Objects.equals(h.before().cover(), h.after().cover()))) { // pulled there and back
            undo.removeLast();
        }
    }

    // A batch continues a step only if every panel it changes that the step holds was where the step left it (no
    // one else changed it in between, nothing turned or replaced it).
    private static boolean continues(Step step, List<AeroPanelEdits.Change> changes) {
        for (AeroPanelEdits.Change change : changes) {
            Entry entry = step.panels().get(change.pos());
            if (entry != null && (!change.before().equals(entry.after()[0]) || !sameFrame(change.state(), entry.state()))) {
                return false;
            }
        }
        return true;
    }

    // a flap that went out or came in since has changed the panel's state, not the panel
    private static boolean sameFrame(BlockState now, BlockState then) {
        return now.is(then.getBlock()) && AeroPanelNetwork.frameOf(now) == AeroPanelNetwork.frameOf(then);
    }

    public synchronized Outcome undo(MinecraftServer server) {
        return move(server, undo, redo, false, null, pos -> true);
    }

    public synchronized Outcome redo(MinecraftServer server) {
        return move(server, redo, undo, true, null, pos -> true);
    }

    /**
     * Undo for a player: only a step made in {@code dimension}, and only panels {@code allowed} lets them change
     * (the others count as left alone).
     */
    public synchronized Outcome undo(MinecraftServer server, ResourceKey<Level> dimension, Predicate<BlockPos> allowed) {
        return move(server, undo, redo, false, dimension, allowed);
    }

    public synchronized Outcome redo(MinecraftServer server, ResourceKey<Level> dimension, Predicate<BlockPos> allowed) {
        return move(server, redo, undo, true, dimension, allowed);
    }

    /** How many panels the next undo (or redo) would touch, 0 if there is none. */
    public synchronized int nextSize(boolean redoing) {
        Step step = (redoing ? redo : undo).peekLast();
        return step == null ? 0 : step.size();
    }

    public synchronized int undoSteps() {
        return undo.size();
    }

    public synchronized int redoSteps() {
        return redo.size();
    }

    private static Outcome move(MinecraftServer server, Deque<Step> from, Deque<Step> to, boolean forward,
                                @Nullable ResourceKey<Level> onlyIn, Predicate<BlockPos> allowed) {
        Step last = from.peekLast();
        if (last == null || (onlyIn != null && !last.dimension().equals(onlyIn))) {
            return new Outcome(false, 0, 0, 0, false);
        }
        Step step = from.pollLast();
        to.addLast(step);
        while (to.size() > STEPS) {
            to.removeFirst();
        }
        ServerLevel level = server.getLevel(step.dimension());
        int restored = 0;
        int skipped = 0;
        Set<BlockPos> put = new HashSet<>();
        boolean hinges = true; // all of them or none, or part of a flap would be left
        for (Map.Entry<BlockPos, Entry> e : step.panels().entrySet()) {
            AeroPanelHinge expected = e.getValue().at(!forward).hinge(), target = e.getValue().at(forward).hinge();
            if (!Objects.equals(expected, target)) {
                hinges &= level != null && level.isLoaded(e.getKey()) && (level.getBlockEntity(e.getKey()) instanceof AeroPanelBlockEntity panel
                        ? sameFrame(panel.getBlockState(), e.getValue().state()) && !panel.hasKeptData() && Objects.equals(panel.getData().hinge(), expected) && allowed.test(e.getKey())
                        : target == null); // a panel that is gone has no hinge to lose
            }
        }
        for (Map.Entry<BlockPos, Entry> e : step.panels().entrySet()) {
            BlockPos pos = e.getKey();
            Entry entry = e.getValue();
            AeroPanelData expected = entry.at(!forward), target = entry.at(forward);
            boolean shaped = !expected.isShapedAs(target), hinged = !Objects.equals(expected.hinge(), target.hinge());
            // a step of the one kind can be undone whatever has become of the other
            if (level != null && level.isLoaded(pos) && sameFrame(level.getBlockState(pos), entry.state())
                    && level.getBlockEntity(pos) instanceof AeroPanelBlockEntity panel && !panel.hasKeptData()
                    && (!shaped || panel.getData().isShapedAs(expected)) && (!hinged || hinges) && allowed.test(pos)) {
                panel.setData((shaped ? target : panel.getData()).withHinge(hinged ? target.hinge() : panel.getData().hinge()));
                if (shaped) {
                    put.add(pos);
                }
                restored++;
            } else {
                skipped++;
            }
        }
        Map<AirframeBlockEntity, Cover> repainted = new LinkedHashMap<>(); // with the covers they had
        Set<BlockPos> left = new HashSet<>();
        for (Map.Entry<BlockPos, Hoop> e : step.hoops().entrySet()) {
            BlockPos pos = e.getKey();
            Hoop h = e.getValue();
            AirframeData expected = forward ? h.before() : h.after(), target = forward ? h.after() : h.before();
            if (expected.equals(target)) {
                continue;
            }
            // a pull can be undone whatever has become of the cover, and paint whatever of the hoop
            boolean painted = !Objects.equals(expected.cover(), target.cover()), pulled = !expected.withCover(null).equals(target.withCover(null)), done = false;
            if (level != null && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof AirframeBlockEntity frame && sameFrame(frame.getBlockState(), h.state()) && !frame.hasKeptData()
                    && (!pulled || frame.getData().isAsLeft(expected)) && allowed.test(pos)) {
                Cover was = frame.getData().cover(), cover = painted && was != null ? was.repainted(expected.cover(), target.cover()) : was;
                done = !painted || !Objects.equals(cover, was);
                if (done) {
                    AirframeData now = frame.getData(), back = !pulled ? now : target.set() || now.set() ? target : target.withHoop(now.hoop().withSill(target.hoop().sill()), false); // one that goes by what stands there keeps its size
                    frame.setData(back.withCover(cover));
                }
                if (done && painted) {
                    repainted.put(frame, was);
                }
            }
            if (done) {
                restored++;
            } else {
                left.add(pos);
            }
        }
        Set<BlockPos> followed = new HashSet<>();
        Predicate<BlockPos> isNew = pos -> !(step.hoops().get(pos) instanceof Hoop h && sameFrame(level.getBlockState(pos), h.state()));
        repainted.forEach((frame, was) -> frame.passOn(was, isNew.and(allowed), followed));
        left.removeAll(followed);
        skipped += left.size();
        int joined = level == null ? 0 : joinNeighbours(level, put, allowed) + followed.size();
        return new Outcome(true, restored, skipped, joined, !step.hoops().isEmpty());
    }

    /** Gives the put-back panels' shared points to neighbours outside that set; returns how many changed. */
    private static int joinNeighbours(ServerLevel level, Set<BlockPos> put, Predicate<BlockPos> allowed) {
        Set<BlockPos> changed = new HashSet<>();
        for (BlockPos pos : put) {
            BlockState state = level.getBlockState(pos);
            AeroPanelData data = ((AeroPanelBlockEntity) level.getBlockEntity(pos)).getData();
            AeroPanelFrame.Axes axes = AeroPanelFrame.axes(state);
            for (int j = 0; j < AeroPanelShape.GRID; j++) {
                for (int i = 0; i < AeroPanelShape.GRID; i++) {
                    if (!AeroPanelSharing.isOnEdge(i, j)) {
                        continue;
                    }
                    AeroPanelSharing.PointValues values = AeroPanelSharing.read(data, axes, i, j);
                    for (AeroPanelSharing.Holder h : AeroPanelSharing.holders(level, pos, state, i, j).holders()) {
                        if (put.contains(h.pos()) || !(level.getBlockEntity(h.pos()) instanceof AeroPanelBlockEntity other)
                                || other.hasKeptData() || !allowed.test(h.pos())
                                || AeroPanelSharing.read(other.getData(), h.axes(), h.i(), h.j()).equals(values)) {
                            continue;
                        }
                        AeroPanelData joined = AeroPanelSharing.write(other.getData(), h.axes(), h.i(), h.j(), values);
                        AeroPanelShape now = joined.shape();
                        boolean folds = !now.isPlanformValid() && other.getShape().isPlanformValid();
                        boolean narrows = now.areExtentsHeld() && !other.getShape().areExtentsHeld();
                        if (!folds && !narrows) {
                            other.setData(joined);
                            changed.add(h.pos());
                        }
                    }
                }
            }
        }
        return changed.size();
    }
}
