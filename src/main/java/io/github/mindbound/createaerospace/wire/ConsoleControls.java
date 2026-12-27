package io.github.mindbound.createaerospace.wire;

import dev.mccastle91.createcontrolling.link.CCLink;
import dev.mccastle91.createcontrolling.link.LinkPort;
import dev.mccastle91.createcontrolling.panel.FrequencyPair;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The stick and the pedals on a block of consoles: the first of each on a floor there, looked up whenever they are asked for, as the parts are made anew at every sync.
 * Kept with the block's first console, which stays when a plate is taken off; made for each console on the server, so it is there before a stick is put on.
 */
public final class ConsoleControls implements Controls, PanelBlockEntity.Ticked {

    /** Held, or with links that are still open; server thread only. */
    private static final Set<ConsoleControls> HELD = new HashSet<>();

    private final PanelBlockEntity first;
    private final Grips grips = new Grips();
    private final Sender[] senders = new Sender[6]; // server: the stick's left, right, back and forward, the pedals' left and right
    private @Nullable Map<Device, Heading> before; // server: what was there at the last tick
    private boolean putDown; // server: by hand, since then
    private boolean untold;

    private ConsoleControls(PanelBlockEntity first) {
        this.first = first;
    }

    private record Place(PanelBlockEntity console, PilotPart part) {
        PanelFaceGeometry face() {
            return PanelFaceGeometry.of(console.getBlockState(), console.shape(), part.side());
        }
    }

    /** Which way one points and where its red side is. */
    private record Heading(Direction ahead, Direction red) {}

    private static final class Sender {
        final FrequencyPair on;
        LinkPort port;
        int strength;

        Sender(FrequencyPair on, int strength) {
            this.on = on;
            this.strength = strength;
        }
    }

    // ---- where they are --------------------------------------------------------------------------------------------

    /** Of a block with this first console, whether or not there is a stick. */
    public static ConsoleControls of(PanelBlockEntity first) {
        return first.integrationData(ConsoleControls.class, ConsoleControls::new);
    }

    /** Of the block a console stands in, whichever of its consoles it is; null: it stands in none (moved about by Create, shown in a window). */
    public static @Nullable ConsoleControls on(PanelBlockEntity console) {
        return console.getLevel() instanceof Level level && level.isLoaded(console.getBlockPos()) && level.getBlockEntity(console.getBlockPos()) instanceof PanelBlockEntity first
                && first.consoles().contains(console) ? of(first) : null;
    }

    /** A console was laid out. What is on it is looked at in the tick: the first one is loaded before the others. */
    static void laidOut(PanelBlockEntity console) {
        on(console);
    }

    /** A console was put down by hand. A broken one keeps its parts, so a stick may be back, the other way round. */
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level && level.getBlockEntity(event.getPos()) instanceof PanelBlockEntity first && of(first).before == null) { // else one more plate in a block
            of(first).putDown = true;
        }
    }

    private @Nullable Place find(Device d) {
        for (PanelBlockEntity console : first.consoles()) {
            if (canStandOn(console)) {
                for (PanelElement e : console.getLayout().elements()) {
                    if (e instanceof PilotPart part && part.device == d) {
                        return new Place(console, part);
                    }
                }
            }
        }
        return null;
    }

    // Not a cabinet: a stick is higher than its doors.
    private static boolean canStandOn(PanelBlockEntity console) {
        return console.getBlockState().getValue(PanelBlock.FACE) == AttachFace.FLOOR && console.cabinet() == null;
    }

    /** Whether it is the one that counts. */
    public boolean isIt(PilotPart part) {
        return find(part.device) instanceof Place p && p.part == part;
    }

    /** Why a part does nothing; null: it does. */
    @Nullable String whyNot(PilotPart part) {
        return isIt(part) ? null : first.consoles().stream().anyMatch(c -> canStandOn(c) && c.getLayout().elements().contains(part)) ? "controls.panel_first" : "controls.panel_floor";
    }

    // ---- as the wires see them -------------------------------------------------------------------------------------

    @Override
    public @Nullable Level getLevel() {
        return first.getLevel();
    }

    @Override
    public BlockPos getBlockPos() {
        return first.getBlockPos();
    }

    @Override
    public Grips grips() {
        return grips;
    }

    @Override
    public boolean has(Device d) {
        return find(d) != null;
    }

    @Override
    public Direction up() {
        return Direction.UP;
    }

    @Override
    public boolean isMirrored(Device d) {
        return find(d) instanceof Place p && isMirrored(p.console.getBlockState());
    }

    private static boolean isMirrored(BlockState state) {
        return state.hasProperty(PanelBlock.MIRRORED) && state.getValue(PanelBlock.MIRRORED);
    }

    @Override
    public Direction ahead(int part) {
        return find(Device.of(part)) instanceof Place p ? InstrumentPart.Nose.AHEAD.ahead(p.console.getBlockState(), p.part.side()) : Direction.NORTH;
    }

    @Override
    public Direction red(Device d) {
        Direction ahead = ahead(d.part);
        return isMirrored(d) ? ahead.getCounterClockWise() : ahead.getClockWise();
    }

    @Override
    public @Nullable Vec3 place(int part) {
        return find(Device.of(part)) instanceof Place p ? p.face().point(p.part.x() + p.part.width() / 2,
                p.part.y() + p.part.depth() * (part == Wires.PITCH ? 0.25 : part == Wires.ROLL ? 0.75 : 0.5), 1.5) : null;
    }

    @Override
    public Vec3 pointer(int part) {
        return !(find(Device.of(part)) instanceof Place p) ? Vec3.ZERO : part == Wires.YAW ? Vec3.atLowerCornerOf(red(Device.PEDALS).getNormal()) : p.face().normal();
    }

    @Override
    public Vec3 swing(int part) {
        return !(find(Device.of(part)) instanceof Place p) ? Vec3.ZERO : part == Wires.PITCH ? p.face().v() : part == Wires.YAW ? p.face().v().scale(-1) : Vec3.atLowerCornerOf(red(Device.STICK).getNormal());
    }

    // ---- once a tick, on the server --------------------------------------------------------------------------------

    @Override
    public void serverTick() {
        if (!(first.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Map<Device, Heading> was = putDown ? Map.of() : before, now = new EnumMap<>(Device.class);
        for (Device d : new Device[] {Device.STICK, Device.PEDALS}) {
            if (!has(d)) {
                letGo(d);
                continue;
            }
            Heading h = new Heading(ahead(d.part), red(d));
            now.put(d, h);
            if (was != null && !h.equals(was.get(d))) { // put on here, or another one that points elsewhere; what came with a craft or the world has its wires as they are to be
                Wires.judge(level, getBlockPos(), d);
            }
        }
        if (!now.equals(before)) {
            Wires.changed();
        }
        before = now;
        putDown = false;
        checkGrips(level);
        if (!grips.held.isEmpty()) {
            HELD.add(this);
        }
        if (untold || !grips.held.isEmpty() && level.getGameTime() % 20 == 0) { // again for whoever came near since
            untold = false;
            Grip s = grips.held.get(Device.STICK), p = grips.held.get(Device.PEDALS);
            PacketDistributor.sendToPlayersTrackingChunk(level, new ChunkPos(getBlockPos()), new WireNetwork.Told(getBlockPos(), Optional.ofNullable(pilot(Device.STICK)),
                    s == null ? 0 : s.x, s == null ? 0 : s.y, Optional.ofNullable(pilot(Device.PEDALS)), p == null ? 0 : p.x));
        }
    }

    /** Not a sync of the consoles: that sends all of them, up to 20 times a second. */
    @Override
    public void tellGrips() {
        untold = true;
    }

    /** Client: once a tick for each kind. */
    public void ease(Device d) {
        grips.ease(d);
    }

    /** Client. */
    void told(WireNetwork.Told t) {
        grips.told(Device.STICK, t.stick().orElse(null), t.roll(), t.pitch());
        grips.told(Device.PEDALS, t.pedals().orElse(null), t.yaw(), 0);
    }

    // ---- links: only while they are in hand ------------------------------------------------------------------------

    // Whether one is open.
    private boolean send(ServerLevel level) {
        boolean any = false;
        for (int k = 0; k < senders.length; k++) {
            Device d = k < 4 ? Device.STICK : Device.PEDALS;
            Grip g = grips.held.get(d);
            FrequencyPair on = g != null && find(d) instanceof Place p && !p.part.link(k % 4).isEmpty() ? p.part.link(k % 4) : null;
            int strength = g == null ? 0 : Math.round(15 * Math.max(0, switch (k) {
                case 0, 4 -> -g.x;
                case 2 -> g.y;
                case 3 -> -g.y;
                default -> g.x;
            }));
            Sender s = senders[k];
            if (s != null && s.on != on) { // another one is set, or it was read anew
                s.port.remove();
                s = senders[k] = null;
            }
            if (s == null && on != null) {
                Sender made = s = senders[k] = new Sender(on, strength);
                made.port = CCLink.PLATFORM.createPort(level, this::getBlockPos, on, false, () -> made.strength, heard -> {}, () -> !first.isRemoved());
            } else if (s != null && s.strength != strength) {
                s.strength = strength;
                s.port.notifyStrengthChanged();
            }
            any |= s != null;
        }
        return any;
    }

    /** Not in the consoles' own tick: one that is broken, or in a chunk that goes on without ticks, gets none any more, and what it sent would stay on. */
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) { // the client's comes on another thread
            for (ConsoleControls c : List.copyOf(HELD)) {
                if (c.getLevel() == level) {
                    if (c.first.isRemoved()) {
                        c.grips.held.clear();
                    }
                    c.checkGrips(level);
                    if (!c.send(level) && c.grips.held.isEmpty()) {
                        HELD.remove(c);
                    }
                }
            }
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        HELD.clear();
    }
}
