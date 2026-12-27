package io.github.mindbound.createaerospace.gametest;

import dev.mccastle91.createcontrolling.link.CCLink;
import dev.mccastle91.createcontrolling.link.LinkPort;
import dev.mccastle91.createcontrolling.item.PanelBlueprintItem;
import dev.mccastle91.createcontrolling.panel.FrequencyPair;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.PanelLayout;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElements;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.Blueprints;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static io.github.mindbound.createaerospace.gametest.PanelControlsGameTests.edit;
import static io.github.mindbound.createaerospace.gametest.PanelControlsGameTests.look;
import static io.github.mindbound.createaerospace.gametest.PanelControlsGameTests.set;

/** The consoles drawn beforehand: what is on each, and that a player at the seat's place fills a cockpit with them. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BlueprintGameTests {

    private static final int SIX = 0, LARGE_HORIZON = 1, HOVER = 2, CONTROLS = 3, ENGINE = 4;

    private BlueprintGameTests() {}

    // ---- what is on them ---------------------------------------------------------------------------------------------

    /** Written out here once more under each one's name: part, place, width, and an i for an inverted one. Nothing overlaps, every part answers to itself, and none has a frequency yet. */
    @GameTest(template = "empty")
    public static void blueprintsHoldTheirParts(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        List<String> expected = List.of(
                "six: airspeed 2 1 4, attitude 6 1 4, altimeter 10 1 4, turn_and_slip 2 5 4, heading 6 5 4, vertical_speed 10 5 4",
                "large_horizon: airspeed 1 1 4, attitude 5 1 6, altimeter 11 1 4, turn_and_slip 1 5 4, heading 5 7 6, vertical_speed 11 5 4",
                "hover: hover 2 1 6, engine_gauge 8 1 6, height_over_ground 4 7 4, vertical_speed 8 7 4",
                "controls: rudder_pedals 3 2.5 10, control_stick 6 8 4",
                "engine: toggle_switch 7 5 2 i, t_lever 6 9 4 i");
        List<ItemStack> drawn = Blueprints.all(registries);
        assertTrue(helper, drawn.size() == expected.size(), drawn.size() + " of them");
        for (int k = 0; k < drawn.size(); k++) {
            PanelLayout layout = PanelBlueprintItem.design(drawn.get(k), registries);
            String name = drawn.get(k).getHoverName().getContents() instanceof TranslatableContents t ? t.getKey() : "";
            assertTrue(helper, Language.getInstance().has(name), "no words for " + name);
            String got = name.substring(name.lastIndexOf('.') + 1) + ": " + layout.elements().stream().map(BlueprintGameTests::told).collect(Collectors.joining(", "));
            assertTrue(helper, got.equals(expected.get(k)), "no. " + k + " holds " + got);
            assertTrue(helper, layout.elements().stream().map(PanelElement::id).distinct().count() == layout.elementCount(), "two parts of no. " + k + " have one id");
            for (PanelElement e : layout.elements()) {
                assertTrue(helper, layout.isAreaFree(0, e.x(), e.y(), e.width(), e.depth(), e.reach(), e.id(), false), told(e) + " lies over another part of no. " + k);
                assertTrue(helper, e.frequency().isEmpty(), told(e) + " has a frequency");
            }
        }
        helper.succeed();
    }

    private static String told(PanelElement e) {
        String id = e.type().id();
        return id.substring(id.indexOf(':') + 1) + " " + number(e.x()) + " " + number(e.y()) + " " + number(e.width()) + (e.inverted() ? " i" : "");
    }

    private static String number(float f) {
        return f == Math.round(f) ? String.valueOf(Math.round(f)) : String.valueOf(f);
    }

    // ---- put on ------------------------------------------------------------------------------------------------------

    /** From where the seat will be, sneaking: each plate of a block gets its own and the others keep theirs, whichever way the cockpit looks. */
    @GameTest(template = "panel_field")
    public static void aCockpitIsFilledFromItsSeat(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(12, 2, 12));
        List<ItemStack> drawn = Blueprints.all(level.registryAccess());
        for (Direction ahead : Direction.Plane.HORIZONTAL) {
            PlateBlockEntity block = (PlateBlockEntity) set(level, pos, PlateGameTests.state(Direction.DOWN, ahead));
            for (Direction side : List.of(ahead, ahead.getCounterClockWise(), ahead.getClockWise())) {
                block.addPiece(PlateGameTests.state(side, ahead));
            }
            PanelBlock.refreshConnections(level, pos);
            WireGameTests.Clicker player = pilot(level, pos, ahead);
            int[] parts = new int[4];
            for (int k = 0; k < 4; k++) {
                ItemStack blueprint = drawn.get(new int[] {CONTROLS, SIX, ENGINE, ENGINE}[k]);
                parts[k] = new int[] {2, 6, 2, 2}[k];
                paste(player, block.consoles().get(k), blueprint);
                int[] now = block.consoles().stream().mapToInt(c -> c.getLayout().elementCount()).toArray();
                assertTrue(helper, player.told.endsWith("blueprint_pasted") && Arrays.equals(now, parts), "ahead " + ahead + ", plate " + k + ": " + player.told + ", now " + Arrays.toString(now));
            }
            // the same drawing on two plates of a block: each lever is one of its own
            assertTrue(helper, block.consoles().stream().flatMap(c -> c.getLayout().elements().stream()).map(PanelElement::id).distinct().count() == 12, "two parts of a block have one id");
            block.serverTick();
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            PanelElement stick = List.copyOf(block.getLayout().elements()).getLast();
            BlockHitResult hit = look(player, block, stick, 0.5, 3, 1.9);
            player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
            Controls controls = Controls.at(level, pos);
            assertTrue(helper, controls != null && player.getUUID().equals(controls.pilot(Device.STICK)) && player.getUUID().equals(controls.pilot(Device.PEDALS)), "ahead " + ahead + ": stick and pedals can't be taken: " + player.told);
            controls.letGo(Device.STICK);
            controls.letGo(Device.PEDALS);
        }
        level.removeBlock(pos, false);
        helper.succeed();
    }

    /** All go on a whole console of Control Panels, too, the wide one also on a plate that has none at its sides. */
    @GameTest(template = "panel_field")
    public static void otherConsolesTakeThem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(12, 2, 12));
        List<ItemStack> drawn = Blueprints.all(level.registryAccess());
        for (BlockState state : List.of(InstrumentGameTests.console(AttachFace.WALL, Direction.SOUTH), InstrumentGameTests.console(AttachFace.FLOOR, Direction.NORTH), PlateGameTests.state(Direction.NORTH, Direction.NORTH))) {
            for (int k : new int[] {SIX, LARGE_HORIZON, HOVER, CONTROLS, ENGINE}) {
                PanelBlockEntity c = set(level, pos, state);
                WireGameTests.Clicker player = pilot(level, pos, Direction.NORTH);
                paste(player, c, drawn.get(k));
                assertTrue(helper, player.told.endsWith("blueprint_pasted") && c.getLayout().elementCount() == PanelBlueprintItem.partCount(drawn.get(k)), "no. " + k + " on " + state + ": " + player.told);
            }
        }
        level.removeBlock(pos, false);
        helper.succeed();
    }

    /** Switch and lever on one frequency, as an Analog Transmission has them: down as they come all is stopped, and with the switch up the lever sets the speed, up for full. */
    @GameTest(template = "panel_field")
    public static void theSwitchStopsAndTheLeverSets(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(12, 2, 12));
        PanelBlockEntity c = set(level, pos, PlateGameTests.state(Direction.WEST, Direction.NORTH));
        WireGameTests.Clicker player = pilot(level, pos, Direction.NORTH);
        paste(player, c, Blueprints.all(level.registryAccess()).get(ENGINE));
        int[] got = {-1};
        LinkPort engine = CCLink.PLATFORM.createPort(level, () -> pos.offset(3, 0, 3), FrequencyPair.of(new ItemStack(Items.LEVER), ItemStack.EMPTY), true, () -> 0, heard -> got[0] = heard, () -> true);
        List<PanelElement> parts = List.copyOf(c.getLayout().elements());
        assertTrue(helper, got[0] <= 0, "it sends before it has a frequency: " + got[0]);
        for (PanelElement e : parts) {
            assertTrue(helper, edit(c, "set_frequency", "Id", e.id(), "Slot", 0, "Item", Items.LEVER), "no frequency for " + told(e));
        }
        PanelElement lever = parts.stream().filter(e -> e.type() == PanelElements.T_LEVER).findFirst().orElseThrow();
        for (int[] at : new int[][] {{0, 0, 15}, {0, 15, 15}, {1, 15, 0}, {1, 14, 1}, {1, 0, 15}}) { // the switch, the lever, what the engine's link gets
            PanelElement toggle = c.getLayout().elements().stream().filter(e -> e.type() == PanelElements.TOGGLE_SWITCH).findFirst().orElseThrow();
            if (toggle.outputStrength() == 0 != (at[0] == 1)) {
                player.setShiftKeyDown(false);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.gameMode.useItemOn(player, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, look(player, c, toggle, 1, 1.5, 0.5));
            }
            c.setAnalogValue(lever.id(), at[1]);
            for (int tick = 0; tick < 16; tick++) { // a lever's new place is sent once it has rested there
                c.serverTick();
            }
            assertTrue(helper, got[0] == at[2], "the switch at " + at[0] + ", the lever at " + at[1] + ": " + got[0]);
        }
        engine.remove();
        level.removeBlock(pos, false);
        helper.succeed();
    }

    // Stands where the seat will be, right behind the block, and sneaks.
    private static WireGameTests.Clicker pilot(ServerLevel level, BlockPos pos, Direction ahead) {
        WireGameTests.Clicker player = new WireGameTests.Clicker(level, pos.relative(ahead, -1));
        player.setGameMode(GameType.CREATIVE);
        player.setShiftKeyDown(true);
        return player;
    }

    // At the middle of a plate, over what is on it already.
    private static void paste(WireGameTests.Clicker player, PanelBlockEntity console, ItemStack blueprint) {
        ServerLevel level = player.serverLevel();
        player.setItemInHand(InteractionHand.MAIN_HAND, blueprint);
        player.told = "";
        Vec3 eye = player.getEyePosition(), at = Vec3.atLowerCornerOf(console.getBlockPos()).add(PanelFaceGeometry.of(console.getBlockState(), console.shape()).point(8, 8, 0));
        BlockHitResult hit = level.clip(new ClipContext(eye, at.add(at.subtract(eye).scale(0.2)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        player.gameMode.useItemOn(player, level, blueprint, InteractionHand.MAIN_HAND, hit);
    }

    private static void assertTrue(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }
}
