package io.github.mindbound.createaerospace.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.PanelLayout;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlock;
import dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlockEntity;
import dev.simulated_team.simulated.index.SimBlocks;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.cockpit.Link;
import io.github.mindbound.createaerospace.cockpit.Link.Reading;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import io.github.mindbound.createaerospace.wire.Wires;
import io.github.mindbound.createaerospace.wire.Wires.Laying;
import io.github.mindbound.createaerospace.wire.Wires.Spot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static io.github.mindbound.createaerospace.gametest.PanelControlsGameTests.edit;
import static io.github.mindbound.createaerospace.gametest.PanelControlsGameTests.look;
import static io.github.mindbound.createaerospace.gametest.PanelControlsGameTests.set;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;

/** Dials that read a block: linked to it with a control wire, on every console and through all that moves or copies both, and what they read there. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LinkGameTests {

    private static final String FIELD = "panel_field";
    private static final JsonObject WORDS = JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(CreateAerospace.class.getResourceAsStream("/assets/create_aerospace/lang/en_us.json")), StandardCharsets.UTF_8)).getAsJsonObject();

    private LinkGameTests() {}

    // ----

    /** Every console there is, each so that its reader looks this way: on the floor, before a wall, overhead, and our plate on each side of its block. */
    private static List<BlockState> consoles(Direction ahead) {
        List<BlockState> all = new ArrayList<>(PanelControlsGameTests.consoles(ahead));
        for (Direction side : Direction.values()) {
            all.add(PlateGameTests.state(side, ahead));
        }
        BlockState panel = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_controlling:control_panel")).defaultBlockState();
        all.add(panel.setValue(PanelBlock.FACE, AttachFace.WALL).setValue(PanelBlock.FACING, ahead.getOpposite()));
        all.add(panel.setValue(PanelBlock.FACE, AttachFace.CEILING).setValue(PanelBlock.FACING, ahead));
        return all;
    }

    private static @Nullable InstrumentPart put(PanelBlockEntity c, Instrument i, float x, float y) {
        int had = c.getLayout().elementCount();
        return !edit(c, "add", "Type", i.type().id(), "X", x, "Y", y) || c.getLayout().elementCount() == had ? null : (InstrumentPart) List.copyOf(c.getLayout().elements()).getLast();
    }

    private static KineticBlockEntity turning(ServerLevel level, BlockPos pos, BlockState state, float speed) {
        level.setBlock(pos, state, 2);
        KineticBlockEntity k = (KineticBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos), state.toString());
        k.setSpeed(speed);
        return k;
    }

    private static Clicker withWire(ServerLevel level, BlockPos at) {
        return new Clicker(level, at).holds(AerospaceRegistry.CONTROL_WIRE.get(), 1);
    }

    /** What a click with what is in the main hand is answered with; every answer there is has its words. */
    private static String click(GameTestHelper helper, Clicker player, BlockPos on) {
        return checked(helper, player.click(on, Direction.UP, Vec3.atCenterOf(on), false));
    }

    private static String click(GameTestHelper helper, Clicker player, PanelBlockEntity c, InstrumentPart part) {
        BlockHitResult hit = look(player, c, part, part.width() / 2, part.depth() / 2, 0.5);
        assertTrue(helper, hit.getBlockPos().equals(c.getBlockPos()), c.getBlockState() + ": the dial isn't under the crosshair, but " + hit.getBlockPos());
        player.told = "";
        player.gameMode.useItemOn(player, player.serverLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        return checked(helper, player.told);
    }

    private static String checked(GameTestHelper helper, String told) {
        assertTrue(helper, told.isEmpty() || WORDS.has("create_aerospace." + told), "no words for " + told);
        return told;
    }

    private static @Nullable Laying begun(Clicker player) {
        return player.getMainHandItem().get(AerospaceRegistry.LAYING);
    }

    private static Reading read(PanelBlockEntity c, InstrumentPart part) {
        return Link.read(c.getLevel(), c, part, SubLevel::logicalPose);
    }

    private static void reads(GameTestHelper helper, String what, PanelBlockEntity c, InstrumentPart part, double value, @Nullable String why) {
        Reading r = read(c, part);
        assertTrue(helper, (Double.isNaN(value) ? Double.isNaN(r.value()) : Math.abs(r.value() - value) < 1e-3) && Objects.equals(r.why(), why), what + ": " + r + ", not " + value + ", " + why);
        assertTrue(helper, why == null || WORDS.has("create_aerospace.instrument.says." + why), "no words for " + why);
    }

    private static InstrumentPart dial(PanelBlockEntity c) {
        return c.getLayout().elements().stream().filter(InstrumentPart.class::isInstance).map(InstrumentPart.class::cast).findFirst().orElseThrow();
    }

    private static void assertTrue(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }

    // ----

    /** On every console, every way round: two clicks, the wire is left, and the dial reads the same block in every turned copy of the two, and in every mirrored one of those that know that they are. */
    @GameTest(template = FIELD)
    public static void aWireLinksADial(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(5, 2, 5)), to = helper.absolutePos(new BlockPos(16, 1, 16));
        int mirrored = 0;
        for (Direction ahead : Direction.Plane.HORIZONTAL) {
            for (BlockState state : consoles(ahead)) {
                BlockPos engine = pos.relative(ahead, 3).relative(ahead.getClockWise(), 2).above();
                turning(level, engine, AllBlocks.SHAFT.getDefaultState(), -96);
                PanelBlockEntity c = set(level, pos, state);
                InstrumentPart part = put(c, Instrument.ENGINE_GAUGE, 6, 6);
                assertTrue(helper, part != null, "no room for a dial on " + state);
                reads(helper, state + ", not linked", c, part, Double.NaN, "not_linked.engine_gauge");
                Clicker player = withWire(level, pos.above());
                String first = click(helper, player, engine), second = click(helper, player, c, part);
                assertTrue(helper, first.equals("link.marked") && second.equals("link.done") && player.left() == 1 && begun(player) == null, state + ": " + first + ", " + second + ", left " + player.getMainHandItem());
                assertTrue(helper, dial(c).link().equals(new Link(3, 2, 1)), state + ": linked by " + dial(c).link());
                reads(helper, state.toString(), c, dial(c), 96, null);
                StructureTemplate copy = new StructureTemplate();
                BlockPos corner = pos.offset(-4, -1, -4);
                copy.fillFromWorld(level, corner, new BlockPos(9, 4, 9), false, Blocks.AIR);
                boolean knows = state.hasProperty(PanelBlock.MIRRORED) && !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().contains("corner");
                for (Mirror mirror : knows ? Mirror.values() : new Mirror[] {Mirror.NONE}) {
                    for (Rotation rotation : Rotation.values()) {
                        StructurePlaceSettings how = new StructurePlaceSettings().setMirror(mirror).setRotation(rotation).setRotationPivot(new BlockPos(4, 0, 4));
                        copy.placeInWorld(level, to.offset(-4, 0, -4), to, how, level.random, 2);
                        BlockPos there = to.offset(-4, 0, -4).offset(StructureTemplate.calculateRelativePosition(how, pos.subtract(corner))), its = to.offset(-4, 0, -4).offset(StructureTemplate.calculateRelativePosition(how, engine.subtract(corner)));
                        PanelBlockEntity far = (PanelBlockEntity) level.getBlockEntity(there);
                        ((KineticBlockEntity) level.getBlockEntity(its)).setSpeed(-48); // Create lets copies start from rest
                        Reading r = read(far, dial(far));
                        assertTrue(helper, r.value() == 48 && its.equals(r.at()), state + " " + mirror + " " + rotation + ": reads " + r + ", its block is at " + its);
                        Link seen = Link.seen(far, dial(far), its);
                        assertTrue(helper, seen.equals(new Link(3, mirror == Mirror.NONE ? 2 : -2, 1)), state + " " + mirror + " " + rotation + ": seen at " + seen);
                        level.removeBlock(there, false);
                        level.removeBlock(its, false);
                        mirrored += mirror == Mirror.NONE ? 0 : 1;
                    }
                }
                level.removeBlock(pos, false);
                level.removeBlock(engine, false);
            }
        }
        assertTrue(helper, mirrored > 8 * 6 * 4, "mirrored " + mirrored); // the plates at least
        helper.succeed();
    }

    /** A block of consoles whose first one is taken off is turned as the next one: the steps go by the console that has the dial. Two half ones, back to back, look opposite ways. */
    @GameTest(template = FIELD)
    public static void theStepsGoByTheDialsOwnConsole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(12, 2, 12)), engine = pos.offset(-3, 1, 2);
        turning(level, engine, AllBlocks.SHAFT.getDefaultState(), 32);
        int back = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState half = block instanceof PanelBlock ? block.defaultBlockState() : null;
            if (half == null || !half.hasProperty(PanelBlock.HALF) || PanelBlock.cabinetOf(half) != null) {
                continue;
            }
            half = half.setValue(PanelBlock.FACE, AttachFace.FLOOR).setValue(PanelBlock.HALF, Half.BOTTOM);
            PanelBlockEntity first = set(level, pos, half.setValue(PanelBlock.FACING, Direction.NORTH));
            PanelBlockEntity second = first.addPiece(half.setValue(PanelBlock.FACING, Direction.SOUTH));
            assertTrue(helper, second != null, "no second " + half);
            back += check(helper, first, second, engine);
        }
        PanelBlockEntity floor = set(level, pos, PlateGameTests.state(Direction.DOWN, Direction.EAST));
        back += check(helper, floor, floor.addPiece(PlateGameTests.state(Direction.SOUTH, Direction.EAST)), engine);
        assertTrue(helper, back >= 2, "tried " + back);
        level.removeBlock(pos, false);
        helper.succeed();
    }

    private static int check(GameTestHelper helper, PanelBlockEntity first, PanelBlockEntity second, BlockPos engine) {
        InstrumentPart part = InstrumentPart.class.cast(Instrument.ENGINE_GAUGE.type().create());
        part.setPos(6, 2);
        assertTrue(helper, second.getLayout().addElement(part), "no room on " + second.getBlockState());
        first.markLayoutChanged();
        ServerLevel level = helper.getLevel();
        BlockPos pos = first.getBlockPos();
        Clicker player = withWire(level, pos.above());
        click(helper, player, engine);
        String told = click(helper, player, second, part);
        assertTrue(helper, told.equals("link.done"), second.getBlockState() + ": " + told);
        reads(helper, "both", second, dial(second), 32, null);
        PanelBlock.takePiece(level, pos, first);
        PanelBlockEntity left = (PanelBlockEntity) level.getBlockEntity(pos);
        assertTrue(helper, left != null && left.consoles().size() == 1, "the first wasn't taken off");
        reads(helper, "the first gone, " + left.getBlockState(), left, dial(left), 32, null);
        return 1;
    }

    /** Before the second face of a corner console one looks another way: which bearings are aside goes by that, and so do the words for where the block is. */
    @GameTest(template = FIELD)
    public static void aCornersSecondFaceHasItsOwnAhead(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(12, 2, 12));
        for (String corner : List.of("outer_corner_panel", "inner_corner_panel")) {
            for (AttachFace face : new AttachFace[] {AttachFace.FLOOR, AttachFace.CEILING}) {
                PanelBlockEntity c = set(level, pos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_controlling:" + corner)).defaultBlockState().setValue(PanelBlock.FACE, face).setValue(PanelBlock.FACING, Direction.NORTH));
                assertTrue(helper, edit(c, "add", "Type", Instrument.TILT.type().id(), "X", 6f, "Y", 6f, "Side", 1) && dial(c).side() == 1, "no dial on the second face of " + c.getBlockState());
                Direction ahead = face == AttachFace.FLOOR ? Direction.WEST : Direction.EAST; // a quarter turn from the first one's, as InstrumentGameTests#theNoseIsAhead asks of Control Panels itself
                BlockPos aside = pos.relative(ahead, 4).relative(ahead.getClockWise(), 3).above();
                for (Direction out : Direction.Plane.HORIZONTAL) {
                    level.setBlock(aside, SimBlocks.SWIVEL_BEARING.getDefaultState().setValue(SwivelBearingBlock.FACING, out), 2);
                    Clicker player = withWire(level, pos.above());
                    player.getMainHandItem().set(AerospaceRegistry.LAYING, new Laying(level.dimension(), List.of(new Spot(aside, Wires.READ))));
                    String told = click(helper, player, c, dial(c));
                    assertTrue(helper, told.equals("link.done"), c.getBlockState() + ": " + told);
                    reads(helper, c.getBlockState() + ", a bearing facing " + out, c, dial(c), Double.NaN, out.getAxis() == ahead.getAxis() ? "not_aside" : "holds_nothing");
                    assertTrue(helper, Link.seen(c, dial(c), aside).equals(new Link(4, 3, 1)), c.getBlockState() + ": seen at " + Link.seen(c, dial(c), aside));
                }
                level.removeBlock(pos, false);
                level.removeBlock(aside, false);
            }
        }
        helper.succeed();
    }

    /** What can't be read or linked says why, and the wire keeps what it had; a mark is no beginning of a wire. */
    @GameTest(template = FIELD)
    public static void whatCantBeLinkedSaysWhy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(6, 2, 6)), shaft = pos.east(3), other = pos.east(5), spool = pos.south(4), servo = pos.south(6), hook = pos.south(8), odd = pos.west(4);
        PanelBlockEntity c = set(level, pos, PlateGameTests.state(Direction.DOWN, Direction.NORTH));
        for (Instrument i : List.of(Instrument.TILT, Instrument.ENGINE_GAUGE, Instrument.AIRSPEED)) {
            assertTrue(helper, put(c, i, 1.5f + 4.5f * (i == Instrument.TILT ? 0 : i == Instrument.ENGINE_GAUGE ? 1 : 2), 6) != null, "no room for " + i);
        }
        List<InstrumentPart> dials = c.getLayout().elements().stream().map(InstrumentPart.class::cast).toList();
        InstrumentPart tilt = dials.get(0), rpm = dials.get(1), air = dials.get(2);
        turning(level, shaft, AllBlocks.SHAFT.getDefaultState(), 64);
        turning(level, other, AllBlocks.COGWHEEL.getDefaultState(), 16);
        turning(level, spool, AerospaceRegistry.SPOOL.get().defaultBlockState(), 24);
        level.setBlock(servo.below(), Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(hook.below(), Blocks.STONE.defaultBlockState(), 2);
        Clicker builder = new Clicker(level, servo.above(2));
        builder.holds(AerospaceRegistry.SERVO.get(), 1).click(servo.below(), Direction.UP, Vec3.atCenterOf(servo.below()).add(0, 0.5, 0), false);
        builder.holds(AerospaceRegistry.WIRE_HOOK.get(), 1).click(hook.below(), Direction.UP, Vec3.atCenterOf(hook.below()).add(0, 0.5, 0), false);
        Spot at = new Spot(servo, Wires.SERVO);
        int tile = java.util.stream.IntStream.range(0, 16).filter(t -> Wires.place(level, new Spot(hook, t)) != null).findFirst().orElseThrow();

        Clicker player = withWire(level, pos.above());
        assertTrue(helper, click(helper, player, c, rpm).equals("link.first.engine_gauge") && click(helper, player, c, tilt).equals("link.first.tilt") && begun(player) == null, "without a mark: " + player.told);
        for (BlockState two : List.of(AllBlocks.CLUTCH.getDefaultState(), AllBlocks.GEARSHIFT.getDefaultState(), AllBlocks.ROTATION_SPEED_CONTROLLER.getDefaultState(), SimBlocks.ANALOG_TRANSMISSION.getDefaultState(), SimBlocks.TORSION_SPRING.getDefaultState())) {
            turning(level, odd, two, 8);
            assertTrue(helper, click(helper, player, odd).equals("link.two_speeds") && begun(player) == null, two + ": " + player.told);
        }
        level.removeBlock(odd, false);
        assertTrue(helper, click(helper, player, other).equals("link.marked") && click(helper, player, shaft).equals("link.marked") && begun(player).spots().equals(List.of(new Spot(shaft, Wires.READ))), "the later mark counts: " + begun(player));
        assertTrue(helper, Vec3.atCenterOf(shaft).equals(Wires.place(level, new Spot(shaft, Wires.READ))) && Wires.place(level, new Spot(servo.below(), Wires.READ)) == null, "a mark is drawn at " + Wires.place(level, new Spot(shaft, Wires.READ)));
        assertTrue(helper, click(helper, player, c, tilt).equals("link.no_bearing") && begun(player) != null, "a shaft on the tilt dial: " + player.told);
        assertTrue(helper, click(helper, player, c, air).isEmpty() && begun(player) != null, "an airspeed dial took it: " + player.told);
        // whoever may not build does nothing, whoever may not change it here is told
        player.getAbilities().mayBuild = false;
        assertTrue(helper, click(helper, player, c, rpm).isEmpty(), "linked by one who may not build");
        player.getAbilities().mayBuild = true;
        double size = level.getWorldBorder().getSize();
        level.getWorldBorder().setSize(1);
        String told = click(helper, player, c, rpm);
        level.getWorldBorder().setSize(size);
        assertTrue(helper, told.equals("wire.not_allowed") && rpm.link() == null, "beyond the border: " + told);
        // sneaking it lets go of the mark
        assertTrue(helper, checked(helper, player.click(shaft, Direction.UP, Vec3.atCenterOf(shaft), true)).equals("wire.forgotten") && begun(player) == null, "sneaking: " + player.told);
        click(helper, player, shaft);
        level.removeBlock(shaft, false);
        assertTrue(helper, click(helper, player, c, rpm).equals("link.clicked_is_gone"), "its block is gone: " + player.told);
        turning(level, shaft, AllBlocks.SHAFT.getDefaultState(), 64);
        player.getMainHandItem().set(AerospaceRegistry.LAYING, new Laying(Level.NETHER, List.of(new Spot(shaft, Wires.READ))));
        assertTrue(helper, click(helper, player, c, rpm).equals("link.clicked_is_gone"), "a mark from another world: " + player.told);
        BlockPos far = pos.east(579);
        turning(level, far, AllBlocks.SHAFT.getDefaultState(), 8);
        player.getMainHandItem().set(AerospaceRegistry.LAYING, new Laying(level.dimension(), List.of(new Spot(far, Wires.READ))));
        assertTrue(helper, click(helper, player, c, rpm).equals("link.too_far") && rpm.link() == null, "579 blocks: " + player.told);
        level.removeBlock(far, false);

        // a wire that is begun isn't lost over it, a mark is
        player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1).click(at);
        assertTrue(helper, click(helper, player, c, rpm).equals("link.first.engine_gauge") && begun(player).spots().equals(List.of(at)), "a wire begun at a servo is no mark: " + player.told);
        for (Spot begins : List.of(at, new Spot(spool, Wires.SPOOL))) {
            player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1);
            assertTrue(helper, checked(helper, player.click(begins)).startsWith("wire.started") && click(helper, player, shaft).equals("link.wire_begun") && begun(player).spots().equals(List.of(begins)), "a wire begun at " + begins + ": " + player.told);
            assertTrue(helper, checked(helper, player.click(new Spot(hook, tile))).equals("wire.over_hook") && click(helper, player, shaft).equals("link.wire_begun") && begun(player).spots().size() == 2, "led on: " + player.told);
            assertTrue(helper, click(helper, player, c, rpm).equals("link.first.engine_gauge") && begun(player).spots().size() == 2 && rpm.link() == null, "one led over a hook is no mark: " + player.told);
        }
        player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1);
        click(helper, player, shaft);
        assertTrue(helper, checked(helper, player.click(new Spot(hook, tile))).equals("wire.start_at_an_end") && begun(player).isMark(), "a mark, then a hook: " + player.told);
        assertTrue(helper, checked(helper, player.click(at)).equals("wire.started") && begun(player).spots().equals(List.of(at)), "a mark, then a servo: " + player.told);
        // one begun at a spool is a mark too: the click there can't know what is to come
        player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1).click(new Spot(spool, Wires.SPOOL));
        assertTrue(helper, click(helper, player, c, rpm).equals("link.done") && begun(player) == null && player.left() == 1, "a spool: " + player.told);
        reads(helper, "the spool", c, dials(c, Instrument.ENGINE_GAUGE), 24, null);
        click(helper, player, other);
        click(helper, player, c, dials(c, Instrument.ENGINE_GAUGE));
        reads(helper, "linked anew", c, dials(c, Instrument.ENGINE_GAUGE), 16, null);
        // no others than players, and who only looks on
        player.setGameMode(GameType.SPECTATOR);
        assertTrue(helper, click(helper, player, shaft).isEmpty() && begun(player) == null, "marked by a spectator");
        helper.succeed();
    }

    private static InstrumentPart dials(PanelBlockEntity c, Instrument i) {
        return c.getLayout().elements().stream().map(InstrumentPart.class::cast).filter(p -> p.instrument == i).findFirst().orElseThrow();
    }

    /** With a hook in the other hand a click on a gearbox puts the hook there, as on any block, and a spool goes on the end of a shaft; and the wire is as it was. */
    @GameTest(template = FIELD)
    public static void theOtherHandPutsItsHookOnAGearbox(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos gearbox = helper.absolutePos(new BlockPos(6, 2, 6));
        turning(level, gearbox, AllBlocks.GEARBOX.getDefaultState(), 16);
        Clicker player = withWire(level, gearbox.above(2));
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(AerospaceRegistry.WIRE_HOOK.get()));
        player.both(gearbox, Vec3.atCenterOf(gearbox).add(0, 0.5, 0));
        assertTrue(helper, level.getBlockState(gearbox.above()).is(AerospaceRegistry.FITTINGS) && player.getOffhandItem().isEmpty() && begun(player) == null, "not put: " + level.getBlockState(gearbox.above()) + ", " + player.told);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        level.removeBlock(gearbox.above(), false);
        player.both(gearbox, Vec3.atCenterOf(gearbox).add(0, 0.5, 0));
        assertTrue(helper, player.told.equals("link.marked"), "with the other hand empty: " + player.told);
        player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1).setItemInHand(InteractionHand.OFF_HAND, new ItemStack(AerospaceRegistry.SPOOL_ITEM.get()));
        turning(level, gearbox, AllBlocks.SHAFT.getDefaultState(), 16); // upright
        player.both(gearbox, Vec3.atCenterOf(gearbox).add(0, 0.5, 0));
        assertTrue(helper, level.getBlockState(gearbox.above()).is(AerospaceRegistry.SPOOL) && begun(player) == null, "no spool on the shaft: " + level.getBlockState(gearbox.above()) + ", " + player.told);
        helper.succeed();
    }

    /** A click for a dial, or for a block that one can read, ends there. With the wire in the other hand it isn't one, nor where another mod forbids the use of blocks. */
    @GameTest(template = FIELD)
    public static void aClickForADialEndsThere(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(6, 2, 6)), shaft = pos.east(3);
        PanelBlockEntity c = set(level, pos, PlateGameTests.state(Direction.DOWN, Direction.NORTH));
        InstrumentPart part = put(c, Instrument.ENGINE_GAUGE, 6, 6);
        turning(level, shaft, AllBlocks.SHAFT.getDefaultState(), 64);
        Clicker player = withWire(level, pos.above());
        BlockHitResult first = new BlockHitResult(Vec3.atCenterOf(shaft), Direction.UP, shaft, false), second = look(player, c, part, 2, 2, 0.5);
        player.setItemInHand(InteractionHand.OFF_HAND, player.getMainHandItem().copy());
        for (BlockHitResult hit : List.of(first, second)) {
            for (InteractionHand hand : InteractionHand.values()) {
                RightClickBlock forbidden = new RightClickBlock(player, hand, hit.getBlockPos(), hit), event = new RightClickBlock(player, hand, hit.getBlockPos(), hit);
                forbidden.setUseBlock(TriState.FALSE);
                Link.onRightClick(forbidden);
                assertTrue(helper, !forbidden.isCanceled() && (hit == second || hand == InteractionHand.OFF_HAND || begun(player) == null) && part.link() == null, "took a click where blocks can't be used");
                level.getChunkAt(pos).setUnsaved(false);
                Link.onRightClick(event);
                assertTrue(helper, event.isCanceled() == (hand == InteractionHand.MAIN_HAND) && (!event.isCanceled() || event.getCancellationResult().consumesAction()), "the click with the " + hand + " on " + hit.getBlockPos());
                assertTrue(helper, player.getOffhandItem().get(AerospaceRegistry.LAYING) == null, "the wire in the other hand has a mark");
                if (part.link() != null) {
                    assertTrue(helper, level.getChunkAt(pos).isUnsaved(), "nobody was told of the link");
                    helper.succeed();
                    return;
                }
            }
        }
        helper.fail("not linked: " + player.told);
    }

    /** Settings, link and red line through the saved form; steps no wire could go are none, and a dial that reads no block keeps none. */
    @GameTest(template = FIELD)
    public static void linksAreSaved(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        for (Instrument i : Instrument.values()) {
            for (int[] steps : new int[][] {{3, -2, 578}, {0, -578, 1}, {579, 0, 0}, {0, -579, 0}, {0, 0, 579}, {-579, 0, 0}, {Integer.MIN_VALUE, 0, 0}, {1, 2}, {1, 2, 3, 4}}) {
                InstrumentPart part = InstrumentPart.class.cast(i.type().create());
                part.setPos(1, 1);
                PanelLayout layout = new PanelLayout();
                layout.addElement(part);
                CompoundTag tag = layout.save(registries);
                into(tag.getList(PanelLayout.TAG_ELEMENTS, 10).getCompound(0), steps);
                InstrumentPart back = InstrumentPart.class.cast(List.copyOf(PanelLayout.load(tag, registries).elements()).getFirst());
                Link wanted = i.readsBlock() && steps.length == 3 && Math.max(Math.abs((long) steps[0]), Math.max(Math.abs(steps[1]), Math.abs(steps[2]))) <= 578 ? new Link(steps[0], steps[1], steps[2]) : null;
                assertTrue(helper, back.redLine() == Math.clamp(8 * steps[0], 0, 256), i + ": a red line at " + 8 * steps[0] + " came back as " + back.redLine());
                assertTrue(helper, Objects.equals(back.link(), wanted), i + ": " + java.util.Arrays.toString(steps) + " came back as " + back.link());
                PanelLayout again = new PanelLayout();
                again.addElement(back);
                assertTrue(helper, Objects.equals(InstrumentPart.class.cast(List.copyOf(PanelLayout.load(again.save(registries), registries).elements()).getFirst()).link(), wanted), i + " lost its link");
            }
        }
        helper.succeed();
    }

    // Beside the size, wherever a part's own settings are saved.
    private static void into(CompoundTag tag, int[] steps) {
        if (tag.contains("Size")) {
            tag.putIntArray("Reads", steps);
            tag.putInt("RedLine", 8 * steps[0]);
        }
        for (String k : List.copyOf(tag.getAllKeys())) {
            if (tag.get(k) instanceof CompoundTag inner) {
                into(inner, steps);
            }
        }
    }

    // ---- on crafts ---------------------------------------------------------------------------------------------------

    /** An overstressed shaft, one that is gone, that has become a clutch, and that is another craft now. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void anEngineGaugeReadsItsBlock(GameTestHelper helper) {
        fly(helper, sky -> {
            List<BlockPos> all = box(-3, 3, 0, 0, 0, 0);
            all.forEach(p -> sky.level.setBlock(p, Blocks.STONE.defaultBlockState(), 2));
            BlockPos console = HOME.above(), shaft = HOME.offset(3, 1, 0);
            PanelBlockEntity c = set(sky.level, console, PlateGameTests.state(Direction.DOWN, Direction.WEST));
            InstrumentPart part = put(c, Instrument.ENGINE_GAUGE, 6, 6);
            turning(sky.level, shaft, AllBlocks.SHAFT.getDefaultState(), 40);
            Clicker player = withWire(sky.level, console.above());
            click(helper, player, shaft);
            sky.check(click(helper, player, c, part).equals("link.done"), "not linked: %s", player.told);
            KineticBlockEntity k = (KineticBlockEntity) sky.level.getBlockEntity(shaft);
            reads(helper, "on the ground", c, dial(c), 40, null);
            k.updateFromNetwork(8, 16, 2);
            reads(helper, "overstressed", c, dial(c), 0, "overstressed");
            k.updateFromNetwork(16, 8, 2);
            reads(helper, "no more", c, dial(c), 40, null);

            all.addAll(List.of(console, shaft));
            ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(sky.level, HOME, all, BoundingBox3i.from(all));
            c = sky.level.getBlockEntity(sky.origin(craft).above()) instanceof PanelBlockEntity x ? x : null;
            sky.check(c != null, "no console aboard");
            BlockPos aboard = Objects.requireNonNull(dial(c).link()).at(c.getBlockState(), c.getBlockPos());
            ((KineticBlockEntity) Objects.requireNonNull(sky.level.getBlockEntity(aboard))).setSpeed(-24);
            reads(helper, "aboard", c, dial(c), 24, null);
            turning(sky.level, aboard, AllBlocks.CLUTCH.getDefaultState(), 24);
            reads(helper, "a clutch in its place", c, dial(c), Double.NaN, "gone");
            sky.level.setBlock(aboard, Blocks.STONE.defaultBlockState(), 2);
            reads(helper, "a stone in its place", c, dial(c), Double.NaN, "gone");
            turning(sky.level, aboard, AllBlocks.SHAFT.getDefaultState(), 12);
            reads(helper, "put back", c, dial(c), 12, null);

            // a block on the ground, or on another craft, isn't this craft's
            turning(sky.level, HOME.above(3), AllBlocks.SHAFT.getDefaultState(), 40);
            click(helper, player, HOME.above(3));
            PanelFaceGeometry face = PanelFaceGeometry.of(c.getBlockState(), c.shape());
            Vec3 at = Vec3.atLowerCornerOf(c.getBlockPos()).add(face.point(dial(c).x() + 2, dial(c).y() + 2, 0.5)), eye = craft.logicalPose().transformPosition(at.add(0, 1.5, 0));
            player.moveTo(eye.x, eye.y - player.getEyeHeight(), eye.z);
            sky.check(checked(helper, player.click(c.getBlockPos(), Direction.UP, at, false)).equals("link.another_craft"), "linked to a block on the ground: %s", player.told);
            player.getMainHandItem().set(AerospaceRegistry.LAYING, new Laying(sky.level.dimension(), List.of(new Spot(aboard, Wires.READ))));
            sky.check(checked(helper, player.click(c.getBlockPos(), Direction.UP, at, false)).equals("link.done"), "not linked aboard: %s", player.told);
        });
    }

    /**
     * Two engines on swivel bearings, one on each side of a craft, turned from below ahead to past up, the craft itself every way: both read alike, built pointing ahead or up, and after a landing on another
     * heading with the engines out. A bearing with a console's wire clicked on it keeps what it holds.
     */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void aTiltDialReadsBothEngines(GameTestHelper helper) {
        fly(helper, sky -> {
            for (Direction ahead : List.of(Direction.WEST, Direction.NORTH)) {
                Direction right = ahead.getClockWise();
                List<BlockPos> all = new ArrayList<>();
                for (int i = -2; i <= 2; i++) {
                    all.add(HOME.relative(ahead, i));
                    all.add(HOME.above().relative(ahead, i));
                }
                all.forEach(p -> sky.level.setBlock(p, Blocks.STONE.defaultBlockState(), 2));
                PanelBlockEntity c = set(sky.level, HOME.above(2), PlateGameTests.state(Direction.DOWN, ahead));
                put(c, Instrument.TILT, 1, 6);
                put(c, Instrument.TILT, 10, 6);
                Clicker player = withWire(sky.level, HOME.above(3));
                for (int side : new int[] {1, -1}) {
                    BlockPos at = HOME.relative(right, side);
                    Direction out = side > 0 ? right : right.getOpposite();
                    InstrumentPart part = (InstrumentPart) List.copyOf(c.getLayout().elements()).get(side > 0 ? 0 : 1);
                    sky.level.setBlock(at.relative(out), Blocks.STONE.defaultBlockState(), 2);
                    sky.level.setBlock(at, SimBlocks.SWIVEL_BEARING.getDefaultState().setValue(SwivelBearingBlock.FACING, out), 2);
                    all.add(at);
                    sky.check(click(helper, player, at).equals("link.marked") && click(helper, player, c, part).equals("link.done"), "a bearing: %s", player.told);
                    reads(helper, "not assembled", c, engineDial(c, side), Double.NaN, "holds_nothing");
                    ((SwivelBearingBlockEntity) Objects.requireNonNull(sky.level.getBlockEntity(at))).assemble();
                    player.both(at, Vec3.atCenterOf(at).add(0, 0.5, 0)); // on its number box, the other hand empty
                    sky.level.getBlockEntity(at, SimBlocks.SWIVEL_BEARING.get().getBlockEntityType()).orElseThrow().tick();
                    sky.check(((SwivelBearingBlockEntity) sky.level.getBlockEntity(at)).isAssembled() && player.told.equals("link.marked"), "a wire's click let go of the engine: %s", player.told);
                    checked(helper, player.told);
                    // one that has let go may still name what it held, on a client: there another's engine can stand by now
                    BlockState holds = sky.level.getBlockState(at);
                    sky.level.setBlock(at, holds.setValue(SwivelBearingBlock.ASSEMBLED, false), 2 | 16);
                    sky.check(((SwivelBearingBlockEntity) sky.level.getBlockEntity(at)).getPlatePos() != null, "it names none");
                    reads(helper, "let go", c, engineDial(c, side), Double.NaN, "holds_nothing");
                    sky.level.setBlock(at, holds, 2 | 16);
                    BlockPos plate = ((SwivelBearingBlockEntity) sky.level.getBlockEntity(at)).getPlatePos();
                    sky.check(click(helper, player, plate).equals("link.marked") && click(helper, player, c, engineDial(c, side)).equals("link.another_craft"), "the part that turns: %s", player.told);
                    player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1);
                }
                all.add(HOME.above(2));
                ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(sky.level, HOME, all, BoundingBox3i.from(all));
                tilts(helper, sky, craft, ahead, Rotation.NONE);
                BlockPos origin = sky.origin(craft);
                for (Rotation landed : new Rotation[] {Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180}) {
                    SimAssemblyHelper.disassembleSubLevel(sky.level, craft, origin, HOME, landed, false);
                    List<BlockPos> there = all.stream().map(p -> HOME.offset(p.subtract(HOME).rotate(landed))).toList();
                    craft = SubLevelAssemblyHelper.assembleBlocks(sky.level, HOME, there, BoundingBox3i.from(there));
                    tilts(helper, sky, craft, landed.rotate(ahead), landed);
                    // and back as it was, for the next
                    SimAssemblyHelper.disassembleSubLevel(sky.level, craft, sky.origin(craft), HOME, inverse(landed), false);
                    craft = SubLevelAssemblyHelper.assembleBlocks(sky.level, HOME, all, BoundingBox3i.from(all));
                    origin = sky.origin(craft);
                }
                sky.clear();
                all.forEach(p -> sky.level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16));
            }
        });
    }

    private static Rotation inverse(Rotation r) {
        return r == Rotation.CLOCKWISE_90 ? Rotation.COUNTERCLOCKWISE_90 : r;
    }

    private static InstrumentPart engineDial(PanelBlockEntity c, int side) {
        return (InstrumentPart) List.copyOf(c.getLayout().elements()).get(side > 0 ? 0 : 1);
    }

    private static void tilts(GameTestHelper helper, WingForcesGameTests.Sky sky, ServerSubLevel craft, Direction ahead, Rotation since) {
        PanelBlockEntity c = (PanelBlockEntity) Objects.requireNonNull(sky.level.getBlockEntity(sky.origin(craft).above(2)), "no console aboard");
        Direction right = ahead.getClockWise();
        for (int side : new int[] {1, -1}) {
            InstrumentPart part = engineDial(c, side);
            BlockPos at = part.link().at(c.getBlockState(), c.getBlockPos());
            sky.check(at.equals(sky.origin(craft).relative(right, side)), "ahead %s: linked to %s", ahead, at);
            SubLevel engine = Objects.requireNonNull(sky.container.getSubLevel(((SwivelBearingBlockEntity) sky.level.getBlockEntity(at)).getSubLevelID()), "no engine");
            for (double[] attitude : new double[][] {{0, 0, 0}, {200, 30, -40}, {75, 88, 10}, {310, -60, 170}}) {
                Quaterniond turn = new Quaterniond().rotateY(Math.toRadians(-attitude[0])).rotateAxis(Math.toRadians(attitude[1]), right.getStepX(), 0, right.getStepZ()).rotateAxis(Math.toRadians(attitude[2]), ahead.getStepX(), 0, ahead.getStepZ());
                for (double tilt : new double[] {-130, -20, 0, 47, 90, 100, 179, 190, 224}) {
                    // the engine turned up about the axis to the right, and before that by what the craft has turned since it was put out
                    Quaterniond its = new Quaterniond(turn).rotateAxis(Math.toRadians(tilt), right.getStepX(), 0, right.getStepZ()).rotateY(-Math.PI / 2 * since.ordinal());
                    Map<SubLevel, Pose3d> poses = new HashMap<>();
                    poses.put(craft, new Pose3d(craft.logicalPose()));
                    poses.put(engine, new Pose3d(engine.logicalPose()));
                    poses.get(craft).orientation().set(turn);
                    poses.get(engine).orientation().set(its);
                    for (boolean up : new boolean[] {false, true}) {
                        part.setOption("built", up ? 1 : 0);
                        Reading r = Link.read(sky.level, c, part, poses::get);
                        double wanted = up ? tilt + 90 : tilt;
                        wanted = wanted >= 225 ? wanted - 360 : wanted;
                        sky.check(r.why() == null && Math.abs(r.value() - wanted) < 1e-3 && at.equals(r.at()), "ahead %s, landed %s, side %d, engine at %.0f, built %s: %s, not %.0f", ahead, since, side, tilt, up ? "up" : "ahead", r, wanted);
                    }
                    part.setOption("built", 0);
                }
            }
            Map<SubLevel, Pose3d> level = Map.of(craft, new Pose3d(craft.logicalPose()), engine, new Pose3d(engine.logicalPose()));
            level.get(craft).orientation().identity();
            level.get(engine).orientation().identity().rotateAxis(Math.toRadians(30), right.getStepX(), 0, right.getStepZ()).rotateY(-Math.PI / 2 * since.ordinal());
            for (int nose = 0; nose < 4; nose++) { // to one who looks aside its bearing faces ahead or astern; to one who looks back up is down
                part.setOption("nose", nose);
                Reading r = Link.read(sky.level, c, part, level::get);
                sky.check(nose % 2 == 1 ? "not_aside".equals(r.why()) && Double.isNaN(r.value()) : r.why() == null && Math.abs(r.value() - (nose == 0 ? 30 : -30)) < 1e-3, "nose %d: %s", nose, r);
            }
            checked(helper, "instrument.says.not_aside");
            part.setOption("nose", 0);
        }
    }
}
