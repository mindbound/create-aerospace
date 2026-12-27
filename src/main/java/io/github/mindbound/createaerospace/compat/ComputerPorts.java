package io.github.mindbound.createaerospace.compat;

import com.rieno.gadgetsandgizmos.lib.compat.controlling.ControlPanelDataAdapter;
import com.rieno.gadgetsandgizmos.lib.graph.GraphValue;
import com.rieno.gadgetsandgizmos.lib.probe.BlockEntityDataAdapter;
import com.rieno.gadgetsandgizmos.lib.probe.BlockEntityDataAdapterRegistry;
import com.rieno.gadgetsandgizmos.lib.probe.BlockEntityDataPort;
import com.rieno.gadgetsandgizmos.lib.probe.BlockEntityDataPort.Access;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.FlightReadings;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.wire.ConsoleControls;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.Wires;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * What Gadgets & Gizmos' computers read of our blocks and set on them, in their graphs and (through {@link ComputerPeripheral} if CC: Tweaked is there) their scripts. Which ports a
 * block has must follow from what a client knows of it: their editor asks there, and cuts the wires to those it doesn't find. Loaded only with that mod.
 */
public final class ComputerPorts {

    /** Over that of Gadgets & Gizmos' own for consoles (300), which has the first plate of a block: or its part "Gear left" would hide the "Gear" on the left plate. */
    private static final int PRIORITY = 400;
    /** Our stick and pedals among a console's parts: what they send there is always 0. */
    private static final List<String> SILENT = List.of("console_create_aerospace_control_stick", "console_create_aerospace_rudder_pedals");
    private static boolean broken;

    private ComputerPorts() {}

    /** One value of one block. A port that can't be read is one that a graph sends every time: they leave out what a port says already. */
    private record Port(String type, @Nullable Supplier<@Nullable GraphValue> read, @Nullable Predicate<GraphValue> write) {

        BlockEntityDataPort as(String id) {
            return new BlockEntityDataPort(id, type, read == null ? Access.WRITE : write == null ? Access.READ : Access.READ_WRITE, List.of());
        }
    }

    public static void register() {
        BlockEntityDataAdapterRegistry.register(PRIORITY, new Adapter<>(FittingsBlockEntity.class, (b, id) -> fittings(b)));
        ControlPanelDataAdapter console = new ControlPanelDataAdapter();
        BlockEntityDataAdapterRegistry.register(PRIORITY, new Adapter<>(PlateBlockEntity.class, (b, id) -> plate(b, console, id)));
    }

    // ---- the ports --------------------------------------------------------------------------------------------------

    private static Map<String, Port> fittings(FittingsBlockEntity b) {
        Map<String, Port> all = new LinkedHashMap<>();
        if (b.has(Device.SERVO)) {
            all.put("pull", share(() -> b.pull() / 15));
            all.put("command", new Port("number", null, v -> {
                b.compute(15 * v.asNumber());
                return true;
            }));
            all.put("trim", share(() -> b.held() / 15)); // to read only: at each Save a graph sends 0 to all it is wired to
        }
        controls(b, all);
        return all;
    }

    /** All of them, or only as many as it takes to find one: going through the parts of all plates costs five times the rest. */
    private static Map<String, Port> plate(PlateBlockEntity b, ControlPanelDataAdapter console, @Nullable String wanted) {
        Map<String, Port> all = new LinkedHashMap<>();
        all.put("flight_valid", flag(() -> FlightReadings.craft(b) != null)); // in a graph what can't be read is 0
        all.put("flight_height_valid", flag(() -> FlightReadings.read(b, "height_over_ground") != null));
        FlightReadings.NAMES.forEach(name -> all.put("flight_" + name, new Port("number", () -> flight(b, name), null)));
        all.put("readings", new Port("map", () -> { // a script waits a tick for each call: here is all in one
            Map<String, Object> now = new LinkedHashMap<>();
            FlightReadings.NAMES.forEach(name -> {
                if (flight(b, name) instanceof GraphValue v) {
                    now.put(name, v.value());
                }
            });
            return GraphValue.map(now);
        }, null));
        controls(ConsoleControls.of(b), all);
        if (wanted == null || wanted.startsWith("console_")) { // the first plate's Gadgets & Gizmos has by itself, without its side; which one is the first changes when that one is taken off
            for (PanelBlockEntity c : b.consoles()) {
                console.ports(c).stream().filter(p -> !p.id().equals("components") && SILENT.stream().noneMatch(p.id()::startsWith)).forEach(p ->
                        all.put(p.id() + "_" + PlateBlock.name(c.getBlockState()), new Port(p.type(),
                                p.access().canRead() ? () -> console.read(c, p.id()) : null, p.access().canWrite() ? v -> console.write(c, p.id(), v) : null)));
            }
        }
        return all;
    }

    private static @Nullable GraphValue flight(PlateBlockEntity b, String name) {
        return rounded(FlightReadings.read(b, name), name.equals("lift_share") ? 1000 : 100);
    }

    private static void controls(Controls c, Map<String, Port> all) {
        if (c.has(Device.STICK)) {
            all.put("stick_held", flag(() -> c.pilot(Device.STICK) != null));
            all.put("stick_right", share(() -> (double) c.moved(Wires.ROLL)));
            all.put("stick_back", share(() -> (double) c.moved(Wires.PITCH)));
        }
        if (c.has(Device.PEDALS)) {
            all.put("pedals_held", flag(() -> c.pilot(Device.PEDALS) != null));
            all.put("pedals_right", share(() -> (double) c.moved(Wires.YAW)));
        }
    }

    /** From -1 to 1. */
    private static Port share(Supplier<Double> of) {
        return new Port("number", () -> rounded(of.get(), 1000), null);
    }

    private static Port flag(Supplier<Boolean> of) {
        return new Port("boolean", () -> GraphValue.bool(of.get()), null);
    }

    // or On Value Change would fire at every last digit
    private static @Nullable GraphValue rounded(@Nullable Double v, double parts) {
        return v == null ? null : GraphValue.number(Math.round(v * parts) / parts);
    }

    // ---- handed over ------------------------------------------------------------------------------------------------

    private record Adapter<T extends BlockEntity>(Class<T> targetType, BiFunction<T, @Nullable String, Map<String, Port>> all) implements BlockEntityDataAdapter<T> {

        @Override
        public List<BlockEntityDataPort> ports(T target) {
            return safely(() -> all.apply(target, null).entrySet().stream().map(e -> e.getValue().as(e.getKey())).toList(), List.of());
        }

        @Override
        public @Nullable BlockEntityDataPort port(T target, String id) {
            return safely(() -> all.apply(target, id).get(id) instanceof Port p ? p.as(id) : null, null);
        }

        @Override
        public long schemaRevision(T target) {
            return safely(() -> (long) ports(target).stream().map(p -> p.id() + p.type() + p.access()).toList().hashCode(), 0L);
        }

        @Override
        public @Nullable GraphValue read(T target, String id) {
            return safely(() -> all.apply(target, id).get(id) instanceof Port p && p.read != null ? p.read.get() : null, null);
        }

        @Override
        public boolean write(T target, String id, GraphValue value) {
            return target.getLevel() != null && !target.getLevel().isClientSide && safely(() -> all.apply(target, id).get(id) instanceof Port p && p.write != null && p.write.test(value), false);
        }
    }

    // They catch nothing where they ask for ports: thrown on, an exception stops the server. And their library changes every few days.
    static <R> R safely(Supplier<R> what, R otherwise) {
        try {
            return what.get();
        } catch (RuntimeException | LinkageError e) {
            if (!broken) {
                broken = true;
                CreateAerospace.LOGGER.error("Gadgets & Gizmos' computers can't read one of our blocks", e);
            }
            return otherwise;
        }
    }
}
