package io.github.mindbound.createaerospace;

import com.mojang.logging.LogUtils;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelCommands;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelClient;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.HiddenParts;
import io.github.mindbound.createaerospace.airframe.client.AirframeClient;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.SkinGuard;
import io.github.mindbound.createaerospace.cell.client.CellClient;
import io.github.mindbound.createaerospace.cockpit.FlightReadings;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.cockpit.Link;
import io.github.mindbound.createaerospace.cockpit.PanelLight;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import io.github.mindbound.createaerospace.cockpit.StallWatch;
import io.github.mindbound.createaerospace.cockpit.client.CockpitClient;
import io.github.mindbound.createaerospace.compat.AtmosphericsWind;
import io.github.mindbound.createaerospace.compat.ComputerPeripheral;
import io.github.mindbound.createaerospace.compat.ComputerPorts;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.diagram.client.WingDiagramClient;
import io.github.mindbound.createaerospace.wing.WingFlaps;
import io.github.mindbound.createaerospace.wing.WingForces;
import io.github.mindbound.createaerospace.rigging.client.Rigging;
import io.github.mindbound.createaerospace.wire.ConsoleControls;
import io.github.mindbound.createaerospace.wire.PilotPart;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.client.WireClient;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Create: Aerospace, advanced aircraft and spacecraft mechanics for Create Aeronautics.
 * Hard dependencies: Create, Sable, the Create Aeronautics bundle (Aeronautics, Simulated), Create: Copycats+ and GuideME.
 */
@Mod(CreateAerospace.MOD_ID)
public final class CreateAerospace {

    public static final String MOD_ID = "create_aerospace";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** The mods Aerospace can't run without, as their mod IDs. */
    public static final List<String> HARD_DEPENDENCIES = List.of("create", "sable", "aeronautics", "simulated", "copycats", "guideme", "create_controlling");

    private final ModContainer container;

    public CreateAerospace(IEventBus modBus, ModContainer container) {
        this.container = container;
        modBus.addListener(this::commonSetup);
        AerospaceRegistry.register(modBus);
        modBus.addListener(AeroPanelNetwork::register);
        modBus.addListener(WingDiagramNetwork::register);
        modBus.addListener(WireNetwork::register);
        modBus.addListener(AirframeNetwork::register);
        modBus.addListener(StallWatch::register);
        NeoForge.EVENT_BUS.addListener(WingFlaps::onLevelTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, WingFlaps::onRightClick); // before Create's, for other mods' wrenches
        NeoForge.EVENT_BUS.addListener(WingFlaps::onPrePhysicsTick); // before the wings': they fly on the flaps as turned
        NeoForge.EVENT_BUS.addListener(WingForces::onPrePhysicsTick);
        NeoForge.EVENT_BUS.addListener(InstrumentPart::onRightClick);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, Link::onRightClick); // before Create's number boxes
        NeoForge.EVENT_BUS.addListener(PilotPart::onRightClick);
        NeoForge.EVENT_BUS.addListener(ConsoleControls::onPlace);
        NeoForge.EVENT_BUS.addListener(HiddenParts::onPlace);
        NeoForge.EVENT_BUS.addListener(ConsoleControls::onLevelTick);
        NeoForge.EVENT_BUS.addListener(ConsoleControls::onServerStopped);
        NeoForge.EVENT_BUS.addListener(WingDiagramNetwork::onLogout);
        NeoForge.EVENT_BUS.addListener(AeroPanelCommands::register);
        NeoForge.EVENT_BUS.addListener(AeroPanelNetwork::onLogout);
        NeoForge.EVENT_BUS.addListener(AeroPanelNetwork::onServerStopped);
        NeoForge.EVENT_BUS.addListener(WingFlaps::onServerStopped);
        NeoForge.EVENT_BUS.addListener((EntityTickEvent.Post e) -> SkinGuard.tick(e));
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post e) -> SkinGuard.tick(e));
        NeoForge.EVENT_BUS.addListener(FlightReadings::onServerStopped);
        if (ModList.get().isLoaded("gadgetsngizmos") && ModList.get().isLoaded("computercraft")) {
            modBus.addListener((RegisterCapabilitiesEvent event) -> joins(() -> ComputerPeripheral.register(event)));
        }
        if (FMLEnvironment.dist.isClient()) {
            AeroPanelClient.init(modBus);
            WingDiagramClient.init(modBus);
            WireClient.init(modBus);
            AirframeClient.init(modBus);
            CellClient.init(modBus);
            CockpitClient.init(modBus);
            Rigging.init(modBus);
        }
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(Instrument::register);
        event.enqueueWork(PanelLight::register);
        event.enqueueWork(PilotPart::register);
        // hooks and servos go with the block they stand on, on contraptions and crafts
        event.enqueueWork(() -> BlockMovementChecks.registerAttachedCheck((state, level, pos, toward) -> !state.is(AerospaceRegistry.FITTINGS)
                ? BlockMovementChecks.CheckResult.PASS : BlockMovementChecks.CheckResult.of(toward == state.getValue(AeroPanelBlock.FACING).getOpposite())));
        event.enqueueWork(PlateBlock::setUp);
        event.enqueueWork(CellBlock::setUp);
        if (ModList.get().isLoaded("aeronauticswinds")) {
            event.enqueueWork(AtmosphericsWind::register);
        }
        if (ModList.get().isLoaded("gadgetsngizmos")) {
            event.enqueueWork(() -> joins(ComputerPorts::register));
        }
        // One line in the log with the versions Aerospace runs against, for reading crash reports and logs.
        String deps = HARD_DEPENDENCIES.stream()
                .map(id -> id + " " + ModList.get().getModContainerById(id)
                        .map(c -> c.getModInfo().getVersion().toString()).orElse("missing"))
                .collect(Collectors.joining(", "));
        LOGGER.info("Create: Aerospace {} with {}", container.getModInfo().getVersion(), deps);
    }

    /** For mods whose next version may lack what we call: the game starts without them then. */
    private static void joins(Runnable with) {
        try {
            with.run();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("Computers can't read Create: Aerospace's blocks", e);
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
