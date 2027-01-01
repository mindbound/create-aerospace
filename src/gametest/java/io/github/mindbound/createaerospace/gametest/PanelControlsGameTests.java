package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import dev.mccastle91.createcontrolling.compat.create.contraption.MovingConsole;
import dev.mccastle91.createcontrolling.link.CCLink;
import dev.mccastle91.createcontrolling.link.LinkPort;
import dev.mccastle91.createcontrolling.panel.ConsolePicker;
import dev.mccastle91.createcontrolling.panel.CostPayer;
import dev.mccastle91.createcontrolling.panel.FrequencyPair;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelEditOps;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import dev.mccastle91.createcontrolling.panel.element.PanelElements;
import dev.mccastle91.createcontrolling.registry.CCContent;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.cockpit.Blueprints;
import io.github.mindbound.createaerospace.cockpit.PlateBlock;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.gametest.PilotGameTests.Flap;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingHinges.Angles;
import io.github.mindbound.createaerospace.wing.WingHinges.Box;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.github.mindbound.createaerospace.wire.ConsoleControls;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.PilotPart;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.WireNetwork.Steer;
import io.github.mindbound.createaerospace.wire.WirePath;
import io.github.mindbound.createaerospace.wire.Wires;
import io.github.mindbound.createaerospace.wire.Wires.Spot;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.fittings;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.panel;

/** The stick and the pedals as parts of a console: taken, wired and flown as the ones that stand alone, and their Redstone Links. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PanelControlsGameTests {

    private static final String FIELD = "panel_field";

    private PanelControlsGameTests() {}

    // ---- consoles ----------------------------------------------------------------------------------------------------

    /** Every console of Control Panels that stands open on a floor, and our plate; each looks this way. */
    static List<BlockState> consoles(Direction ahead) {
        List<BlockState> all = new ArrayList<>(List.of(PlateGameTests.state(Direction.DOWN, ahead)));
        BuiltInRegistries.BLOCK.entrySet().stream().filter(e -> e.getKey().location().getNamespace().equals("create_controlling") && e.getValue() instanceof PanelBlock && PanelBlock.cabinetOf(e.getValue().defaultBlockState()) == null)
                .map(e -> e.getValue().defaultBlockState().setValue(PanelBlock.FACE, AttachFace.FLOOR).setValue(PanelBlock.FACING, ahead)).forEach(all::add);
        return all;
    }

    static PanelBlockEntity set(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(pos, state, 3);
        return (PanelBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
    }

    static boolean edit(PanelBlockEntity c, String op, Object... more) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Op", op);
        for (int i = 0; i < more.length; i += 2) {
            switch (more[i + 1]) {
                case UUID id -> tag.putUUID((String) more[i], id);
                case Integer n -> tag.putInt((String) more[i], n);
                case Float f -> tag.putFloat((String) more[i], f);
                case Item item -> tag.put((String) more[i], new ItemStack(item).save(c.getLevel().registryAccess()));
                default -> tag.putString((String) more[i], more[i + 1].toString());
            }
        }
        return PanelEditOps.apply(c, tag, c.getLevel().registryAccess(), CostPayer.FREE, null);
    }

    /** As the designer adds it: at this place or the nearest free one. */
    private static @Nullable PilotPart put(PanelBlockEntity c, Device d, float x, float y) {
        int had = c.getLayout().elementCount();
        return !edit(c, "add", "Type", PilotPart.kind(d).id(), "X", x, "Y", y) || c.getLayout().elementCount() == had ? null : (PilotPart) List.copyOf(c.getLayout().elements()).getLast();
    }

    private static PanelBlockEntity cockpit(ServerLevel level, BlockPos pos, Direction ahead) {
        PanelBlockEntity c = set(level, pos, PlateGameTests.state(Direction.DOWN, ahead));
        if (put(c, Device.PEDALS, 3, 2) == null || put(c, Device.STICK, 6, 8) == null) {
            throw new IllegalStateException("no room on a plate");
        }
        tick(c);
        return c;
    }

    /** The console's own tick and the level's after it, which in a test that goes on within one tick of the game don't come by themselves. */
    private static void tick(PanelBlockEntity c) {
        c.serverTick();
        ConsoleControls.onLevelTick(new LevelTickEvent.Post(() -> true, c.getLevel()));
    }

    private static PilotPart part(PanelBlockEntity c, Device d) {
        return c.getLayout().elements().stream().filter(e -> e instanceof PilotPart p && p.device == d).map(PilotPart.class::cast).findFirst().orElseThrow();
    }

    /** What the crosshair of a player is on who looks at this place of a part, from above it and a little toward its reader. */
    static BlockHitResult look(Clicker player, PanelBlockEntity c, PanelElement e, double x, double y, double lift) {
        PanelFaceGeometry face = PanelFaceGeometry.of(c.getBlockState(), c.shape(), e.side());
        Vec3 at = Vec3.atLowerCornerOf(c.getBlockPos()).add(face.point(e.x() + x, e.y() + y, lift)), eye = at.add(face.normal().scale(1.5)).add(face.v().scale(0.4));
        player.moveTo(eye.x, eye.y - player.getEyeHeight(), eye.z);
        return player.serverLevel().clip(new ClipContext(eye, at.add(at.subtract(eye)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    private static InteractionResult click(Clicker player, BlockHitResult hit, InteractionHand hand) {
        player.told = "";
        return player.gameMode.useItemOn(player, player.serverLevel(), player.getItemInHand(hand), hand, hit);
    }

    private static String click(Clicker player, PanelBlockEntity c, Device d) {
        click(player, look(player, c, part(c, d), d == Device.STICK ? 0.5 : 5, d == Device.STICK ? 3 : 1.5, 1.9), InteractionHand.MAIN_HAND);
        return player.told;
    }

    private static Controls controls(PanelBlockEntity c) {
        return Objects.requireNonNull(Controls.at(c.getLevel(), c.getBlockPos()));
    }

    private static void assertTrue(GameTestHelper helper, boolean ok, String message) {
        if (!ok) {
            helper.fail(message);
        }
    }

    // ---- taken in hand -----------------------------------------------------------------------------------------------

    /** On every console, every way round: a click on it takes it, a wire holds on it, and ahead is where the console's reader looks. */
    @GameTest(template = FIELD)
    public static void everyFloorConsoleTakesAStick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(12, 3, 12));
        int both = 0;
        for (Direction ahead : Direction.Plane.HORIZONTAL) {
            for (BlockState state : consoles(ahead)) {
                PanelBlockEntity c = set(level, pos, state);
                assertTrue(helper, Controls.at(level, pos) == null, state + " without a stick has controls");
                PilotPart stick = put(c, Device.STICK, 6, 8), pedals = put(c, Device.PEDALS, 3, 2);
                assertTrue(helper, stick != null, "no room for a stick on " + state);
                tick(c);
                Controls k = controls(c);
                PanelFaceGeometry face = PanelFaceGeometry.of(state, c.shape(), stick.side());
                Direction looks = Direction.getNearest(face.v().x, 0, face.v().z).getOpposite();
                assertTrue(helper, k.ahead(Wires.ROLL) == looks && k.red(Device.STICK) == looks.getClockWise() && k.up() == Direction.UP && !k.isMirrored(Device.STICK), state + ": ahead is " + k.ahead(Wires.ROLL) + ", not " + looks);
                for (double[] at : new double[][] {{0.5, 3, 2}, {0.5, 1, 2}, {2, 2, 7.9}}) { // its foot's halves, its top
                    Clicker player = new Clicker(level, pos);
                    BlockHitResult hit = look(player, c, stick, at[0], at[1], at[2]);
                    assertTrue(helper, hit.getBlockPos().equals(pos), state + " isn't under the crosshair at " + Arrays.toString(at) + ": " + hit.getBlockPos());
                    InteractionResult result = click(player, hit, InteractionHand.MAIN_HAND);
                    assertTrue(helper, result.consumesAction() && player.getUUID().equals(k.pilot(Device.STICK)) && player.told.isEmpty(), state + " at " + Arrays.toString(at) + ": " + result + ", " + player.told);
                    assertTrue(helper, player.heard.getFirst().equals(new WireNetwork.Hold(pos, true, true)), "told " + player.heard);
                    if (pedals != null) {
                        assertTrue(helper, player.getUUID().equals(k.pilot(Device.PEDALS)), state + ": the pedals didn't come along");
                        k.letGo(Device.PEDALS);
                        click(player, look(player, c, pedals, 9, 1.5, 4.9), InteractionHand.MAIN_HAND);
                        assertTrue(helper, player.getUUID().equals(k.pilot(Device.PEDALS)), state + ": a click on the pedals: " + player.told);
                        k.letGo(Device.PEDALS);
                    }
                    k.letGo(Device.STICK);
                }
                Clicker player = new Clicker(level, pos);
                for (int part : new int[] {Wires.ROLL, Wires.PITCH, Wires.YAW}) {
                    PilotPart p = part == Wires.YAW ? pedals : stick;
                    if (p != null) { // where the wire holds there is the part, and its half of it
                        Vec3 at = Wires.place(level, new Spot(pos, part));
                        Vec3 n = face.normal();
                        player.moveTo(at.x + n.x, at.y + n.y - player.getEyeHeight(), at.z + n.z);
                        ConsolePicker.Aimed aimed = PanelBlock.aim(level, pos, player, new BlockHitResult(at, Direction.UP, pos, false), e -> true).orElse(null);
                        float y = aimed == null ? -1 : aimed.pick().localY();
                        assertTrue(helper, aimed != null && aimed.pick().element() == p && (part == Wires.YAW || y < 2 == (part == Wires.PITCH)), state + ": a wire of " + part + " holds at " + at + ", there is " + aimed);
                    }
                }
                both += pedals == null ? 0 : 1;
            }
        }
        assertTrue(helper, both >= 8, "pedals had room on " + both);
        // in a cabinet it would stick out of the doors
        PanelBlockEntity cabinet = set(level, pos, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_controlling:surface_cabinet")).defaultBlockState().setValue(PanelBlock.FACE, AttachFace.FLOOR).setValue(PanelBlock.OPEN, true));
        put(cabinet, Device.STICK, 6, 8);
        tick(cabinet);
        assertTrue(helper, cabinet.getLayout().elementCount() == 1 && Controls.at(level, pos) == null, "in a cabinet: " + cabinet.getLayout().elementCount() + " parts, " + Controls.at(level, pos));
        level.removeBlock(pos, false);
        helper.succeed();
    }

    /** On a plate the whole stick is under the crosshair, and beside its shaft one looks past it at the block behind; what stands before it is clicked first. */
    @GameTest(template = FIELD)
    public static void theCrosshairMeetsTheWholeStick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(6, 3, 6));
        for (Direction ahead : Direction.Plane.HORIZONTAL) {
            PanelBlockEntity c = cockpit(level, pos, ahead);
            Controls k = controls(c);
            Clicker one = new Clicker(level, pos);
            BlockPos behind = pos.relative(ahead);
            level.setBlock(behind, Blocks.STONE.defaultBlockState(), 2);
            assertTrue(helper, level(one, c, 8, 7).getBlockPos().equals(pos), "the grip isn't under the crosshair, ahead " + ahead);
            assertTrue(helper, level(one, c, 6.5, 7).getBlockPos().equals(behind), "one can't look past the shaft, ahead " + ahead); // over its foot: 4 wide, the shaft 2
            click(one, level(one, c, 8, 7), InteractionHand.MAIN_HAND);
            assertTrue(helper, one.getUUID().equals(k.pilot(Device.STICK)), "a click on the grip, ahead " + ahead + ": " + one.told);
            k.letGo(Device.STICK);
            k.letGo(Device.PEDALS);
            level.setBlock(behind, Blocks.AIR.defaultBlockState(), 2);
            PanelElement lever = PanelElements.T_LEVER.create();
            assertTrue(helper, edit(c, "move", "Id", part(c, Device.STICK).id(), "X", 6f, "Y", 6f), "not moved");
            lever.setPos(6, 11);
            c.getLayout().addElement(lever);
            c.markLayoutChanged();
            tick(c);
            click(one, level(one, c, 8, 1.5), InteractionHand.MAIN_HAND);
            assertTrue(helper, k.pilot(Device.STICK) == null, "taken through a lever before it, ahead " + ahead);
        }
        level.removeBlock(pos, false);
        helper.succeed();
    }

    // What one looks at who looks level over a plate, the way its reader does, this far from its left side and so high over it, in pixels.
    private static BlockHitResult level(Clicker player, PanelBlockEntity c, double x, double lift) {
        PanelFaceGeometry face = PanelFaceGeometry.of(c.getBlockState(), c.shape());
        Vec3 corner = Vec3.atLowerCornerOf(c.getBlockPos()), eye = corner.add(face.point(x, 40, lift));
        player.moveTo(eye.x, eye.y - player.getEyeHeight(), eye.z);
        return player.serverLevel().clip(new ClipContext(eye, corner.add(face.point(x, -10, lift)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    /** With a wire or a tool for it in hand nobody takes it, nor off the floor, nor a second one, nor another's; the pedals beside it come along whatever they stand on. */
    @GameTest(template = FIELD)
    public static void onePilotHasTheConsolesStick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(6, 3, 6));
        PanelBlockEntity c = cockpit(level, pos, Direction.WEST);
        Controls k = controls(c);
        Clicker one = new Clicker(level, pos), two = new Clicker(level, pos);
        for (Item item : List.of(AerospaceRegistry.WIRE_HOOK.get(), AerospaceRegistry.WIRE_BEARING.get(), AerospaceRegistry.SERVO.get())) {
            for (InteractionHand hand : InteractionHand.values()) {
                one.setItemInHand(hand, new ItemStack(item));
                click(one, c, Device.STICK);
                assertTrue(helper, k.pilot(Device.STICK) == null, "taken with " + item + " in " + hand);
                one.setItemInHand(hand, ItemStack.EMPTY);
            }
        }
        one.setShiftKeyDown(true);
        click(one, c, Device.STICK);
        one.setShiftKeyDown(false);
        one.setGameMode(GameType.SPECTATOR);
        click(one, c, Device.STICK);
        one.setGameMode(GameType.SURVIVAL);
        assertTrue(helper, k.pilot(Device.STICK) == null, "taken by one who sneaks or only looks on");
        one.holds(AerospaceRegistry.COCKPIT_PLATE_ITEM.get(), 1);
        click(one, c, Device.STICK);
        assertTrue(helper, k.pilot(Device.STICK) == null, "taken with a plate in hand");
        for (PanelBlockEntity q : List.copyOf(c.consoles())) {
            if (q != c) {
                PanelBlock.takePiece(level, pos, q);
            }
        }
        // a machine's click, one whose item has the block's use forbidden (Create's display links), a blueprint
        FakePlayer machine = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "aerospace_test"));
        BlockHitResult foot = look(one, c, part(c, Device.STICK), 0.5, 3, 1.9);
        machine.moveTo(one.getX(), one.getY(), one.getZ());
        machine.gameMode.useItemOn(machine, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, foot);
        assertTrue(helper, k.pilot(Device.STICK) == null, "taken by a machine");
        PlayerInteractEvent.RightClickBlock forbidden = new PlayerInteractEvent.RightClickBlock(one, InteractionHand.MAIN_HAND, pos, foot);
        forbidden.setUseBlock(TriState.FALSE);
        PilotPart.onRightClick(forbidden);
        assertTrue(helper, !forbidden.isCanceled() && k.pilot(Device.STICK) == null, "taken with the block's use forbidden");
        one.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CCContent.PANEL_BLUEPRINT.get()));
        assertTrue(helper, click(one, c, Device.STICK).endsWith("blueprint_copied") && k.pilot(Device.STICK) == null, "a blueprint on the stick: " + one.told);
        one.holds(Items.BREAD, 1);
        assertTrue(helper, click(one, c, Device.STICK).isEmpty() && one.getUUID().equals(k.pilot(Device.STICK)) && one.getUUID().equals(k.pilot(Device.PEDALS)), "with bread in hand: " + one.told);
        assertTrue(helper, click(two, c, Device.PEDALS).endsWith("controls.others") && one.getUUID().equals(k.pilot(Device.PEDALS)), "another one's: " + two.told);
        assertTrue(helper, WireNetwork.steer(one, new Steer(pos, true, true, 0.5f, -0.25f)) && WireNetwork.steer(one, new Steer(pos, false, true, -1, 0)) && !WireNetwork.steer(two, new Steer(pos, true, true, 1, 1))
                && k.pull(Wires.ROLL) == 7.5 && k.pull(Wires.PITCH) == -3.75 && k.pull(Wires.YAW) == -15, "steered: " + k.pull(Wires.ROLL) + ", " + k.pull(Wires.PITCH) + ", " + k.pull(Wires.YAW));
        assertTrue(helper, k.steer(Device.STICK, one, 0.4f, 0) && !k.steer(Device.STICK, one, 0.4f, 0) && k.steer(Device.STICK, one, 0.5f, -0.25f), "steered to where it is it moves");
        // the parts made anew, as Control Panels does whenever something of the console is set: it stays in hand
        CompoundTag design = c.saveWithoutMetadata(level.registryAccess());
        PilotPart was = part(c, Device.STICK);
        c.loadWithComponents(design, level.registryAccess());
        tick(c);
        assertTrue(helper, part(c, Device.STICK) != was && one.getUUID().equals(k.pilot(Device.STICK)) && k.pull(Wires.ROLL) == 7.5 && controls(c) == k, "made anew: " + k.pilot(Device.STICK) + ", " + k.pull(Wires.ROLL));
        assertTrue(helper, click(one, c, Device.STICK).isEmpty() && k.pull(Wires.ROLL) == 7.5, "clicked again: " + one.told);
        assertTrue(helper, WireNetwork.steer(one, new Steer(pos, true, false, 0, 0)) && k.pilot(Device.STICK) == null && k.pull(Wires.ROLL) == 0 && k.pull(Wires.YAW) == -15, "let go");
        k.letGo(Device.PEDALS);

        // a second one, one on the back plate; then the first is gone, and the second is the one
        PilotPart second = put(c, Device.STICK, 0, 8);
        BlockHitResult hit = look(one, c, second, 0.5, 3, 1.9);
        click(one, hit, InteractionHand.MAIN_HAND);
        assertTrue(helper, one.told.endsWith("controls.panel_first") && k.pilot(Device.STICK) == null, "a second stick: " + one.told);
        PanelBlockEntity back = Objects.requireNonNull(((PlateBlockEntity) c).addPiece(PlateGameTests.state(Direction.WEST, Direction.WEST)));
        PilotPart wall = put(back, Device.STICK, 6, 0);
        click(one, look(one, back, wall, 0.5, 3, 1.9), InteractionHand.MAIN_HAND);
        assertTrue(helper, one.told.endsWith("controls.panel_floor") && k.pilot(Device.STICK) == null, "a stick on a wall: " + one.told);
        one.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1);
        click(one, look(one, back, wall, 0.5, 3, 1.9), InteractionHand.MAIN_HAND);
        assertTrue(helper, one.told.endsWith("controls.panel_floor"), "a wire on it: " + one.told);
        one.holds(Items.AIR, 0);
        assertTrue(helper, edit(c, "delete", "Id", part(c, Device.STICK).id()), "not deleted");
        tick(c);
        click(one, look(one, c, second, 0.5, 3, 1.9), InteractionHand.MAIN_HAND);
        assertTrue(helper, one.told.isEmpty() && one.getUUID().equals(k.pilot(Device.STICK)), "the second one, alone: " + one.told);
        k.letGo(Device.STICK);
        k.letGo(Device.PEDALS);

        // Control Panels' own ways to a part, past the click: nothing
        CompoundTag op = new CompoundTag();
        op.putString("Op", "click");
        op.putUUID("Id", second.id());
        assertTrue(helper, !PanelEditOps.apply(c, op, level.registryAccess(), CostPayer.FREE, two) && !c.clickElement(second.id(), 0, 1, 1, false, two) && k.pilot(Device.STICK) == null, "taken by an edit");
        // it costs a stick, and gives one back
        two.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(AerospaceRegistry.CONTROL_STICK.get(), 2));
        CompoundTag add = new CompoundTag(), delete = new CompoundTag();
        add.putString("Op", "add");
        add.putString("Type", PilotPart.kind(Device.STICK).id());
        assertTrue(helper, PanelEditOps.apply(c, add, level.registryAccess(), CostPayer.of(two), two) && two.has(AerospaceRegistry.CONTROL_STICK.get()) == 1, "it costs " + (2 - two.has(AerospaceRegistry.CONTROL_STICK.get())));
        delete.putString("Op", "delete");
        delete.putUUID("Id", List.copyOf(c.getLayout().elements()).getLast().id());
        assertTrue(helper, PanelEditOps.apply(c, delete, level.registryAccess(), CostPayer.of(two), two) && two.has(AerospaceRegistry.CONTROL_STICK.get()) == 2, "deleted, there are " + two.has(AerospaceRegistry.CONTROL_STICK.get()));
        two.holds(Items.AIR, 0);

        // a wrench in the other hand, on a console that a click with it tilts
        BlockPos beside = pos.offset(0, 0, 4);
        PanelBlockEntity console = set(level, beside, consoles(Direction.NORTH).stream().filter(q -> !(q.getBlock() instanceof PlateBlock)).findFirst().orElseThrow());
        put(console, Device.STICK, 6, 8);
        tick(console);
        Object shape = console.shape();
        for (ItemStack in : List.of(AllItems.WRENCH.asStack(), AerospaceRegistry.RIGGING_TOOL.toStack())) {
            two.setItemInHand(InteractionHand.OFF_HAND, in);
            assertTrue(helper, click(two, look(two, console, part(console, Device.STICK), 0.5, 3, 1.9), InteractionHand.MAIN_HAND).consumesAction() && two.getUUID().equals(controls(console).pilot(Device.STICK)) && console.shape().equals(shape), "with " + in + " in the other hand: " + two.told);
            controls(console).letGo(Device.STICK);
        }
        two.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        two.setItemInHand(InteractionHand.MAIN_HAND, AerospaceRegistry.RIGGING_TOOL.toStack());
        click(two, look(two, console, part(console, Device.STICK), 0.5, 3, 1.9), InteractionHand.MAIN_HAND);
        assertTrue(helper, controls(console).pilot(Device.STICK) == null, "taken with the tool in hand");
        two.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.removeBlock(beside, false);
        two.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);

        // across holders, both ways
        BlockPos near = pos.offset(2, 0, 0);
        level.setBlock(near.below(), Blocks.STONE.defaultBlockState(), 2);
        FittingsBlockEntity f = fittings(level, near);
        f.add(Device.PEDALS, 1, 0);
        assertTrue(helper, edit(c, "delete", "Id", part(c, Device.PEDALS).id()), "not deleted");
        tick(c);
        click(one, look(one, c, second, 0.5, 3, 1.9), InteractionHand.MAIN_HAND);
        assertTrue(helper, one.getUUID().equals(k.pilot(Device.STICK)) && one.getUUID().equals(f.pilot(Device.PEDALS)), "pedals that stand alone: " + f.pilot(Device.PEDALS));
        k.letGo(Device.STICK);
        f.letGo(Device.PEDALS);
        one.click(new Spot(near, Wires.YAW));
        assertTrue(helper, one.getUUID().equals(k.pilot(Device.STICK)) && one.getUUID().equals(f.pilot(Device.PEDALS)), "a console's stick with them: " + k.pilot(Device.STICK));
        helper.succeed();
    }

    /** Deleted, its plate or its block gone, its pilot far off: let go of, and nothing is pulled any more. */
    @GameTest(template = FIELD)
    public static void whatIsGoneIsLetGo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(6, 3, 6));
        for (int why = 0; why < 4; why++) {
            // the back plate first: taken off, the floor's stays the same holder's
            PlateBlockEntity block = (PlateBlockEntity) set(level, pos, PlateGameTests.state(Direction.WEST, Direction.WEST));
            PanelBlockEntity floor = Objects.requireNonNull(block.addPiece(PlateGameTests.state(Direction.DOWN, Direction.WEST)));
            PilotPart stick = Objects.requireNonNull(put(floor, Device.STICK, 6, 8));
            tick(block);
            Clicker one = new Clicker(level, pos);
            click(one, floor, Device.STICK);
            Controls k = controls(block);
            assertTrue(helper, one.getUUID().equals(k.pilot(Device.STICK)) && k.steer(Device.STICK, one, 1, 1), "case " + why + " doesn't begin: " + one.told);
            switch (why) {
                case 0 -> assertTrue(helper, edit(floor, "delete", "Id", stick.id()), "not deleted");
                case 1 -> PanelBlock.takePiece(level, pos, floor);
                case 2 -> one.moveTo(pos.getX() + 12, pos.getY(), pos.getZ());
                default -> {
                    PanelBlock.takePiece(level, pos, block); // the first plate; the stick's is the first now
                    PanelBlockEntity left = (PanelBlockEntity) Objects.requireNonNull(level.getBlockEntity(pos));
                    tick(left);
                    Controls now = controls(left);
                    assertTrue(helper, one.getUUID().equals(now.pilot(Device.STICK)) && now.pull(Wires.ROLL) == 15, "another plate taken off, the stick is " + now.pilot(Device.STICK) + "'s");
                    level.removeBlock(pos, false);
                    assertTrue(helper, Controls.at(level, pos) == null && !WireNetwork.steer(one, new Steer(pos, true, true, 1, 1)) && one.heard.getLast().equals(new WireNetwork.Hold(pos, true, false)), "its block gone: " + one.heard);
                    continue;
                }
            }
            int stamp = Wires.stamp();
            tick(block);
            assertTrue(helper, why == 2 || Wires.stamp() != stamp, "case " + why + ": the flaps don't hear of it");
            assertTrue(helper, k.pilot(Device.STICK) == null && k.pull(Wires.ROLL) == 0 && one.heard.getLast().equals(new WireNetwork.Hold(pos, true, false)), "case " + why + ": " + k.pilot(Device.STICK) + ", " + one.heard);
        }
        helper.succeed();
    }

    // ---- wires -------------------------------------------------------------------------------------------------------

    /** Wired by clicks on the parts and on the flaps the craft does as the pilot does, whichever way it points and mirrored too; saved with it, and with a stick put on anew. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void theCraftDoesWhatTheConsoleDoes(GameTestHelper helper) {
        fly(helper, sky -> {
            try {
                asTheConsoleDoes(sky);
            } finally {
                PilotGameTests.clear(sky.level);
            }
        });
    }

    private static void asTheConsoleDoes(WingForcesGameTests.Sky sky) {
        ServerLevel level = sky.level;
        BlockPos stick = new BlockPos(0, 2, 5), on = HOME.offset(stick);
        box(0, 1, 0, 0, 4, 8).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
        box(6, 7, 0, 0, 0, 12).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
        box(14, 15, 0, 0, 4, 8).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
        box(14, 15, 1, 2, 6, 6).forEach(q -> level.setBlock(q, frame(Direction.NORTH, 0, false), 2));
        box(2, 3, 1, 2, 6, 6).forEach(q -> level.setBlock(q, frame(Direction.NORTH, 0, false), 2));
        level.setBlock(on.below(), Blocks.STONE.defaultBlockState(), 2);
        PanelBlockEntity built = cockpit(level, on, Direction.WEST), c = built;
        Clicker player = new Clicker(level, on.above());
        Map<String, Flap> flaps = PilotGameTests.flaps();
        int[] k = {0};
        flaps.forEach((name, flap) -> {
            WingPanels.Snapshot s = WingPanels.gather(level, HOME);
            WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(flap.box()), new Angles(0, 200, 200));
            sky.check(plan.refusal() == null && WingHinges.set(level, s, HOME, plan, q -> true).refused().isEmpty(), "no %s: %s", name, plan.refusal());
            panel(level, HOME.offset(flap.bearing())).setBearing();
            // the wire in the one hand and in the other by turns
            InteractionHand hand = k[0]++ % 2 == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            player.setItemInHand(hand, new ItemStack(AerospaceRegistry.CONTROL_WIRE.get()));
            boolean yaw = flap.part() == Wires.YAW;
            BlockHitResult hit = look(player, built, part(built, yaw ? Device.PEDALS : Device.STICK), yaw ? 5 : 0.5, yaw ? 1.5 : flap.part() == Wires.PITCH ? 1 : 3, 1.9);
            if (hand == InteractionHand.OFF_HAND) {
                sky.check(click(player, hit, InteractionHand.MAIN_HAND) == InteractionResult.PASS, "%s: the empty hand's click isn't passed on", name);
            }
            click(player, hit, hand);
            sky.check(player.told.endsWith(flap.part() == Wires.ROLL ? "started.roll" : flap.part() == Wires.PITCH ? "started.pitch" : "started.yaw") && controls(built).pilot(Device.STICK) == null, "%s begun: %s", name, player.told);
            BlockPos b = HOME.offset(flap.bearing());
            click(player, new BlockHitResult(Vec3.atCenterOf(b), Direction.UP, b, false), hand);
            sky.check(player.told.endsWith(flap.part() == Wires.ROLL ? "wire.done.roll" : flap.part() == Wires.PITCH ? "wire.done.pitch" : "wire.done.yaw"), "%s wired: %s", name, player.told);
        });
        // on the stick itself: which of the two is meant isn't told by it
        player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1);
        click(player, look(player, c, part(c, Device.STICK), 2, 2, 7.9), InteractionHand.MAIN_HAND);
        sky.check(player.told.endsWith("controls.panel_foot"), "a wire on the stick itself: %s", player.told);
        PilotGameTests.Pilot pilot = new PilotGameTests.Pilot(sky, player, stick, flaps);
        StructurePlaceSettings asBuilt = new StructurePlaceSettings();
        pilot.flies("as built", asBuilt, 1);
        StructureTemplate craft = new StructureTemplate();
        craft.fillFromWorld(level, HOME, new BlockPos(16, 3, 13), false, Blocks.AIR);

        // a crossed one stays crossed through whatever makes the block anew, until its stick is put on anew
        BlockPos tail = HOME.offset(flaps.get("elevator").bearing());
        AeroPanelBlockEntity p = panel(level, tail);
        Wires.Wire plain = p.wires().getFirst();
        p.replaceWire(plain, new Wires.Wire(plain.end(), plain.hooks(), !plain.away(), plain.hidden(), false));
        c.loadWithComponents(c.saveWithoutMetadata(level.registryAccess()), level.registryAccess());
        tick(c);
        ((PlateBlockEntity) c).addPiece(PlateGameTests.state(Direction.WEST, Direction.WEST));
        tick(c);
        PanelBlock.takePiece(level, on, c.piece(2));
        tick(c);
        CompoundTag tag = c.saveWithFullMetadata(level.registryAccess());
        BlockState state = level.getBlockState(on);
        level.setBlock(on, Blocks.AIR.defaultBlockState(), 2 | 16);
        level.setBlock(on, state, 2 | 16);
        c = (PanelBlockEntity) Objects.requireNonNull(level.getBlockEntity(on));
        c.loadWithComponents(tag, level.registryAccess());
        tick(c);
        tick(c);
        sky.check(controls(c).has(Device.STICK) && Wires.isCrossed(level, p, p.wires().getFirst()), "the crossed wire is plain");
        player.setGameMode(GameType.CREATIVE);
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, Blueprints.all(level.registryAccess()).get(3));
        click(player, c, Device.STICK);
        player.setShiftKeyDown(false);
        player.setGameMode(GameType.SURVIVAL);
        tick(c);
        tick(c);
        sky.check(player.told.endsWith("blueprint_pasted") && Wires.isCrossed(level, p, p.wires().getFirst()), "the stick drawn over again, its crossed wire is plain: %s", player.told);
        // turned by hand to look the other way: the stick put on again, its wires pull as they should there
        sky.check(edit(c, "delete", "Id", part(c, Device.STICK).id()), "not deleted");
        tick(c);
        sky.check(put(c, Device.STICK, 6, 8) != null, "no room");
        tick(c);
        sky.check(!Wires.isCrossed(level, p, p.wires().getFirst()), "put on anew its crossed wire is still crossed");
        pilot.flies("put on anew", asBuilt, 1);

        // broken and put down again the other way round, its parts still on it: what was ahead is behind
        for (Direction looks : List.of(Direction.EAST, Direction.WEST)) {
            level.destroyBlock(on, true);
            ItemEntity dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(2), e -> e.getItem().is(AerospaceRegistry.COCKPIT_PLATE_ITEM)).getFirst();
            player.setItemInHand(InteractionHand.MAIN_HAND, dropped.getItem().copy());
            dropped.discard();
            player.moveTo(on.getX() + 0.5, on.getY(), on.getZ() + 0.5, looks.toYRot(), 40);
            BlockHitResult ground = new BlockHitResult(Vec3.atBottomCenterOf(on), Direction.UP, on.below(), false);
            sky.check(click(player, ground, InteractionHand.MAIN_HAND).consumesAction() && level.getBlockEntity(on) instanceof PanelBlockEntity, "not put down");
            c = (PanelBlockEntity) level.getBlockEntity(on);
            tick(c);
            sky.check(controls(c).ahead(Wires.ROLL) == looks, "put down it looks %s", controls(c).ahead(Wires.ROLL));
            pilot.flies("put down looking " + looks, asBuilt, looks == Direction.WEST ? 1 : -1);
        }
        // crossed by hand it stays so, also when another plate is put into its block; a wire whose flap isn't whole keeps its way whatever happens
        plain = p.wires().getFirst();
        p.replaceWire(plain, new Wires.Wire(plain.end(), plain.hooks(), !plain.away(), plain.hidden(), false));
        tick(c);
        tick(c);
        sky.check(Wires.isCrossed(level, p, p.wires().getFirst()), "crossed by hand it is plain again");
        player.holds(AerospaceRegistry.COCKPIT_PLATE_ITEM.get(), 1);
        click(player, new BlockHitResult(Vec3.atLowerCornerOf(on).add(0.05, 0.125, 0.5), Direction.UP, on, false), InteractionHand.MAIN_HAND);
        sky.check(c.consoles().size() == 2, "no second plate");
        tick(c);
        sky.check(Wires.isCrossed(level, p, p.wires().getFirst()), "with another plate put into its block it is plain again");
        AeroPanelBlockEntity loose = panel(level, HOME.offset(7, 0, 3));
        loose.setBearing();
        for (boolean away : new boolean[] {true, false}) {
            loose.setWires(List.of(new Wires.Wire(loose.toHere(new Spot(on, Wires.ROLL)), List.of(), away, false, false)));
            sky.check(edit(c, "delete", "Id", part(c, Device.STICK).id()), "not deleted");
            tick(c);
            sky.check(put(c, Device.STICK, 6, 8) != null, "no room");
            tick(c);
            sky.check(loose.wires().getFirst().away() == away, "a wire to what is no flap is turned round");
        }

        // every way a craft can stand, and its mirror image
        for (Mirror mirror : List.of(Mirror.NONE, Mirror.LEFT_RIGHT, Mirror.FRONT_BACK)) {
            for (Rotation rotation : Rotation.values()) {
                PilotGameTests.clear(level);
                StructurePlaceSettings turned = new StructurePlaceSettings().setMirror(mirror).setRotation(rotation).setKnownShape(true);
                craft.placeInWorld(level, HOME, HOME, turned, RandomSource.create(1), 2);
                PanelBlockEntity there = (PanelBlockEntity) level.getBlockEntity(HOME.offset(StructureTemplate.calculateRelativePosition(turned, stick)));
                tick(there);
                tick(there);
                pilot.flies(mirror + " " + rotation, turned, 1);
            }
        }
    }

    /** The stick leans to the side of the strand that is pulled, or back, and the bar's end on that side goes ahead: on flat consoles and on slopes, and on what is mirrored. */
    @GameTest(template = FIELD)
    public static void theRedStrandLeansTheStick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(16, 4, 10), on = helper.absolutePos(base);
        WireGameTests.wing(helper, base, 6, new Box(new BlockPos(1, 0, 0), new BlockPos(1, 0, 2)));
        AeroPanelBlockEntity a = panel(level, on.offset(1, 0, 1));
        a.setBearing();
        BlockPos pos = on.offset(-6, 0, 0);
        for (Direction ahead : Direction.Plane.HORIZONTAL) {
            List<BlockState> all = new ArrayList<>(consoles(ahead));
            all.add(PlateGameTests.state(Direction.DOWN, ahead).setValue(PanelBlock.MIRRORED, true));
            for (BlockState state : all) {
                PanelBlockEntity c = set(level, pos, state);
                PilotPart stick = Objects.requireNonNull(put(c, Device.STICK, 6, 8)), pedals = put(c, Device.PEDALS, 3, 2);
                boolean mirrored = state.hasProperty(PanelBlock.MIRRORED) && state.getValue(PanelBlock.MIRRORED);
                for (int part = Wires.ROLL; part <= Wires.YAW; part++) {
                    PilotPart p = part == Wires.YAW ? pedals : stick;
                    if (p == null) {
                        continue;
                    }
                    PanelFaceGeometry face = PanelFaceGeometry.of(state, c.shape(), p.side());
                    Vec3 back = face.v(), right = back.cross(face.normal()).scale(-1), red = right.scale(mirrored ? -1 : 1); // the reader's right
                    Vec3 pointer = part == Wires.YAW ? red : face.normal(), swings = part == Wires.ROLL ? red : part == Wires.PITCH ? back : back.scale(-1);
                    WirePath path = WirePath.of(level, a, new Wires.Wire(a.toHere(new Spot(pos, part)), List.of(), false, false, false));
                    int last = path.places().size() - 1;
                    Vec3 in = path.places().get(last).subtract(path.places().get(last - 1)).normalize(), strand = path.red().getLast();
                    double swing = strand.cross(in).normalize().cross(pointer).dot(swings);
                    boolean aside = Math.abs(in.dot(pointer.cross(swings))) > 0.97; // it comes along the axis: nothing is pulled aside there
                    assertTrue(helper, Math.abs(strand.dot(in)) < 1e-6 && (aside || swing > 0), state + ", part " + part + ": it swings by " + swing);
                }
            }
        }
        // where a hook was there is a console now: none of its parts is that hook
        Spot hook = new Spot(pos, 5);
        assertTrue(helper, Wires.place(level, new Spot(pos, Wires.ROLL)) != null && Wires.place(level, hook) == null && Wires.place(level, new Spot(pos, Wires.SERVO)) == null && Wires.place(level, new Spot(pos, Wires.SPOOL)) == null
                && Wires.isCut(level, a, new Wires.Wire(a.toHere(new Spot(pos, Wires.ROLL)), List.of(a.toHere(hook)), false, false, false)), "a wire holds on a console as on a hook");
        level.removeBlock(pos, false);
        helper.succeed();
    }

    // ---- links -------------------------------------------------------------------------------------------------------

    /** Six links, set two at a time and saved; while a pilot has the stick or the pedals each sends how far they are moved its way, nothing otherwise. */
    @GameTest(template = FIELD)
    public static void linksSendWhatThePilotDoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(6, 3, 6)), other = pos.offset(5, 0, 5);
        PanelBlockEntity c = cockpit(level, pos, Direction.NORTH);
        List<Item> items = List.of(Items.APPLE, Items.BOOK, Items.CLAY_BALL, Items.DIAMOND, Items.EGG, Items.FEATHER); // the stick's left, right, back, forward, the pedals' left, right
        int[] got = new int[items.size() + 1];
        List<LinkPort> ports = new ArrayList<>();
        for (int k = 0; k < got.length; k++) {
            int at = k;
            FrequencyPair on = FrequencyPair.of(new ItemStack(k < items.size() ? items.get(k) : Items.GLASS), new ItemStack(Items.GOLD_INGOT));
            ports.add(CCLink.PLATFORM.createPort(level, () -> other, on, true, () -> 0, heard -> got[at] = heard, () -> true));
        }
        PilotPart stick = part(c, Device.STICK), pedals = part(c, Device.PEDALS);
        assertTrue(helper, stick.isTransmitter() && !stick.isReceiver() && stick.transmittedStrength() == 0 && stick.linkName(0).endsWith("link.left") && stick.linkName(1).endsWith("link.right"), "it shows " + stick.linkName(0) + ", " + stick.linkName(1));
        assertTrue(helper, stick.extraLinkSends(0) && pedals.extraLinkSends(0), "Control Panels listens on their second link");
        for (int k = 0; k < items.size(); k++) {
            PilotPart p = k < 4 ? stick : pedals;
            if (k == 2) {
                assertTrue(helper, edit(c, "set_option", "Id", stick.id(), "Key", "shows", "Value", 1) && stick.linkName(0).endsWith("link.back") && stick.linkName(1).endsWith("link.forward") && stick.frequency().isEmpty(), "it still shows " + stick.linkName(0));
            }
            assertTrue(helper, edit(c, "set_frequency", "Id", p.id(), "Slot", 2 * (k % 2), "Item", items.get(k)) && edit(c, "set_frequency", "Id", p.id(), "Slot", 2 * (k % 2) + 1, "Item", Items.GOLD_INGOT), "no " + items.get(k));
        }
        assertTrue(helper, !stick.setOption("shows", 1) && !stick.setOption("shows", 7) && !pedals.setOption("shows", 1) && pedals.options().isEmpty() && pedals.linkName(0).endsWith("link.left"), "options that aren't there");
        CompoundTag saved = stick.save(level.registryAccess());
        for (String key : List.of("Left", "Right", "Back", "Forward", "ShowsPitch")) {
            assertTrue(helper, saved.contains(key), key + " isn't in " + saved);
        }
        PilotPart copy = PilotPart.kind(Device.STICK).create();
        copy.load(saved, level.registryAccess());
        assertTrue(helper, copy.save(level.registryAccess()).equals(saved), "read as " + copy.save(level.registryAccess()) + ", saved as " + saved);

        CompoundTag nonsense = saved.copy();
        for (String key : List.of("Left", "Right", "Back", "Forward", "ShowsPitch")) {
            nonsense.putInt(key, 99);
        }
        copy.load(nonsense, level.registryAccess());
        assertTrue(helper, copy.frequency().isEmpty() && copy.inputFrequency(0).isEmpty() && copy.linkName(0).startsWith("create_aerospace."), "nonsense is read as " + copy.save(level.registryAccess()));

        class Now {
            void is(String when, int... expected) {
                assertTrue(helper, Arrays.equals(got, 0, expected.length, expected, 0, expected.length) && Arrays.stream(got).skip(expected.length).allMatch(s -> s == 0), when + ": " + Arrays.toString(got));
            }
        }
        Now now = new Now();
        Controls k = controls(c);
        Clicker one = new Clicker(level, pos);
        tick(c);
        now.is("nobody there");
        assertTrue(helper, k.take(Device.STICK, one) && k.take(Device.PEDALS, one), "not taken");
        k.steer(Device.STICK, one, 0.6f, 0.4f);
        k.steer(Device.PEDALS, one, -0.8f, 0);
        tick(c);
        now.is("right and back, left pedal", 0, 9, 6, 0, 12, 0);
        k.steer(Device.STICK, one, -1, -0.03f); // half a step isn't one
        k.steer(Device.PEDALS, one, 0.04f, 0);
        tick(c);
        now.is("left", 15, 0, 0, 0, 0, 1);
        k.steer(Device.STICK, one, -1, -0.2f);
        tick(c);
        now.is("left and forward", 15, 0, 0, 3, 0, 1);
        // another frequency in flight: the old one is let go of
        assertTrue(helper, edit(c, "set_frequency", "Id", stick.id(), "Slot", 2, "Item", Items.GLASS), "not set");
        tick(c);
        now.is("on another one", 15, 0, 0, 0, 0, 1, 3);
        k.letGo(Device.STICK);
        tick(c);
        now.is("the stick let go", 0, 0, 0, 0, 0, 1);
        k.take(Device.STICK, one);
        k.steer(Device.STICK, one, 1, 0);
        tick(c);
        now.is("taken again", 0, 15, 0, 0, 0, 1);
        one.setHealth(0);
        ConsoleControls.onLevelTick(new LevelTickEvent.Post(() -> true, level)); // the level's tick alone, as in a chunk that has none
        now.is("its pilot dead");
        assertTrue(helper, !WingForcesGameTests.field(ConsoleControls.class, "HELD", f -> (Set<?>) f.get(null)).contains(k), "it is kept though nobody has it");
        // the block gone while it sends: it gets no tick any more
        Clicker two = new Clicker(level, pos);
        k.take(Device.STICK, two);
        k.steer(Device.STICK, two, 1, 0);
        tick(c);
        now.is("another pilot", 0, 15);
        level.removeBlock(pos, false);
        helper.runAfterDelay(2, () -> {
            now.is("the block gone");
            ports.forEach(LinkPort::remove);
            helper.succeed();
        });
    }

    // ---- what the clients are told -----------------------------------------------------------------------------------

    /** Whoever has the chunk is told when it moves and once a second, and the consoles aren't sent for it. */
    @GameTest(template = FIELD)
    public static void theClientsSeeItMove(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(6, 3, 6));
        PanelBlockEntity c = cockpit(level, pos, Direction.NORTH);
        Controls k = controls(c);
        Clicker one = new Clicker(level, pos), sees = new Clicker(level, pos);
        List<WireNetwork.Told> told = new ArrayList<>();
        int[] blocks = {0};
        sees.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), sees, CommonListenerCookie.createInitial(sees.getGameProfile(), false)) {
            @Override
            public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
                if (packet instanceof ClientboundCustomPayloadPacket p && p.payload() instanceof WireNetwork.Told t && t.at().equals(pos)) {
                    told.add(t);
                } else if (packet instanceof ClientboundBlockEntityDataPacket p && p.getPos().equals(pos)) {
                    blocks[0]++;
                }
            }
        };
        sees.setChunkTrackingView(ChunkTrackingView.of(new ChunkPos(pos), 2));
        Object players = WingForcesGameTests.field(net.minecraft.server.level.ChunkMap.class, "playerMap", f -> f.get(level.getChunkSource().chunkMap));
        call(players, "addPlayer", sees, false);
        tick(c);
        assertTrue(helper, told.isEmpty(), "told of nothing: " + told);
        k.take(Device.STICK, one);
        k.steer(Device.STICK, one, 0.5f, -0.25f);
        tick(c);
        WireNetwork.Told right = new WireNetwork.Told(pos, Optional.of(one.getUUID()), 0.5f, -0.25f, Optional.empty(), 0);
        assertTrue(helper, told.equals(List.of(right)), "told " + told);
        ByteBuf buf = Unpooled.buffer();
        WireNetwork.Told.STREAM_CODEC.encode(buf, right);
        assertTrue(helper, WireNetwork.Told.STREAM_CODEC.decode(buf).equals(right) && !buf.isReadable(), "it isn't read as it is written");
        // what a client does with it
        PanelBlockEntity seen = cockpit(level, pos.offset(4, 0, 0), Direction.NORTH);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        call(controls(seen), "told", new WireNetwork.Told(seen.getBlockPos(), Optional.of(a), 0.5f, -0.25f, Optional.of(b), 1));
        Controls there = controls(seen);
        assertTrue(helper, a.equals(there.pilot(Device.STICK)) && b.equals(there.pilot(Device.PEDALS)) && there.pull(Wires.ROLL) == 7.5 && there.pull(Wires.PITCH) == -3.75 && there.pull(Wires.YAW) == 15,
                "a client that is told so has " + there.pull(Wires.ROLL) + ", " + there.pull(Wires.PITCH) + ", " + there.pull(Wires.YAW));
        level.removeBlock(seen.getBlockPos(), false);
        // the game's own ticks from here: still for a while, then steered in each
        helper.runAfterDelay(2, () -> {
            told.clear();
            blocks[0] = 0;
        });
        for (int i = 11; i <= 20; i++) { // to where it is; or after two silent seconds it goes back to the middle
            helper.runAfterDelay(i, () -> k.steer(Device.STICK, one, 0.5f, -0.25f));
        }
        helper.runAfterDelay(43, () -> {
            assertTrue(helper, told.size() >= 2 && told.size() <= 3 && told.stream().allMatch(t -> t.equals(right)), "in two seconds told " + told);
            told.clear();
        });
        for (int i = 0; i < 10; i++) {
            float x = i / 10f;
            helper.runAfterDelay(44 + i, () -> k.steer(Device.STICK, one, x, 0));
        }
        helper.runAfterDelay(56, () -> {
            assertTrue(helper, told.size() >= 10 && told.size() <= 12 && told.getLast().roll() == 0.9f, "steered in ten ticks, told " + told);
            assertTrue(helper, blocks[0] == 0, "the consoles were sent " + blocks[0] + " times");
            told.clear();
            k.letGo(Device.STICK);
            c.markLayoutChanged(); // and this is heard of
        });
        helper.runAfterDelay(59, () -> {
            assertTrue(helper, told.equals(List.of(new WireNetwork.Told(pos, Optional.empty(), 0, 0, Optional.empty(), 0))) && blocks[0] > 0, "let go: " + told + ", the consoles sent " + blocks[0] + " times");
            call(players, "removePlayer", sees);
            helper.succeed();
        });
    }

    private static void call(Object on, String name, Object... with) {
        try {
            Method m = Arrays.stream(on.getClass().getDeclaredMethods()).filter(q -> q.getName().equals(name) && q.getParameterCount() == with.length).findFirst().orElseThrow();
            m.setAccessible(true);
            m.invoke(on, with);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- moved about -------------------------------------------------------------------------------------------------

    /** On Create's contraptions it is taken along and does nothing; put down again it works. */
    @GameTest(template = FIELD)
    public static void aBearingsStickDoesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(12, 90, 12)), on = base.above();
        level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP), 3);
        PanelBlockEntity c = cockpit(level, on, Direction.NORTH);
        UUID id = part(c, Device.STICK).id();
        Clicker player = new Clicker(level, on.south());
        MechanicalBearingBlockEntity bearing = PlateGameTests.assemble(helper, level, base);
        var moved = bearing.getMovedContraption();
        BlockPos local = moved.getContraption().getBlocks().keySet().iterator().next();
        for (int zone = 0; zone < 3; zone++) {
            MovingConsole.click(player, moved.getId(), local, id, zone, 1, 1, false);
        }
        MovingConsole riding = MovingConsole.at(moved, local);
        level.setBlock(local, PlateGameTests.state(Direction.DOWN, Direction.NORTH), 2); // a console in the world at the place it has within the contraption
        assertTrue(helper, ConsoleControls.on(riding.console()) == null, "aboard it is taken for the one that stands there");
        level.setBlock(local, Blocks.AIR.defaultBlockState(), 2);
        assertTrue(helper, player.heard.isEmpty() && player.told.isEmpty() && riding.console().getLayout().elementById(id).isPresent(), "aboard: " + player.heard + ", " + player.told);
        moved.setAngle(90);
        bearing.disassemble();
        c = (PanelBlockEntity) Objects.requireNonNull(level.getBlockEntity(on));
        tick(c);
        click(player, c, Device.STICK);
        assertTrue(helper, player.getUUID().equals(controls(c).pilot(Device.STICK)) && controls(c).ahead(Wires.ROLL).getAxis() == Direction.Axis.X, "put down: " + player.told + ", ahead " + controls(c).ahead(Wires.ROLL));
        PlateGameTests.clear(level, base);
        helper.succeed();
    }

    /** In flight the pilot keeps the stick of a console, by wires a flap goes as far as the stick does, by a link a receiver hears of it; with the pilot gone all goes back. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void theConsoleSteersInFlight(GameTestHelper helper) {
        fly(helper, sky -> {
            WingFlapGameTests.Rig r = new WingFlapGameTests.Rig(sky, sky.glider()).out(new BlockPos(1, 0, 10), new BlockPos(1, 0, 12), 20).out(new BlockPos(9, 1, 6), new BlockPos(9, 2, 6), 10);
            BlockPos left = new BlockPos(1, 0, 11), fin = new BlockPos(9, 1, 6), on = r.at(-5, 0, 6);
            PanelBlockEntity c = cockpit(sky.level, on, Direction.WEST);
            Controls k = controls(c);
            for (BlockPos b : List.of(left, fin)) {
                AeroPanelBlockEntity p = panel(sky.level, r.at(b));
                p.setBearing();
                p.setWires(List.of(new Wires.Wire(p.toHere(new Spot(on, b == left ? Wires.ROLL : Wires.YAW)), List.of(), true, false, false)));
            }
            sky.check(edit(c, "set_frequency", "Id", part(c, Device.STICK).id(), "Slot", 2, "Item", Items.APPLE), "no link");
            int[] got = {0};
            LinkPort port = CCLink.PLATFORM.createPort(sky.level, () -> r.at(0, 1, 6), FrequencyPair.of(new ItemStack(Items.APPLE), ItemStack.EMPTY), true, () -> 0, heard -> got[0] = heard, () -> true);
            Clicker pilot = new Clicker(sky.level, on);
            class Now {
                // sits this far from the stick, in the world, while the craft goes on
                void is(String when, double off, double aileron, double rudder, int link, boolean has) {
                    for (int i = 0; i < 12; i++) {
                        r.tick();
                        Vector3d at = r.c.logicalPose().transformPosition(new Vector3d(on.getX() + 1.5 + off, on.getY(), on.getZ() + 0.5));
                        pilot.moveTo(at.x, at.y, at.z);
                        tick(c);
                    }
                    sky.check(pilot.getUUID().equals(k.pilot(Device.STICK)) == has && pilot.getUUID().equals(k.pilot(Device.PEDALS)) == has, "%s: the pilot is %s", when, k.pilot(Device.STICK));
                    sky.check(Math.abs(r.turned(left) - aileron) < 0.5 && Math.abs(r.turned(fin) - rudder) < 0.5 && got[0] == link, "%s: turned by %.2f and %.2f, the link says %d", when, r.turned(left), r.turned(fin), got[0]);
                }
            }
            Now now = new Now();
            sky.check(k.take(Device.STICK, pilot) && k.take(Device.PEDALS, pilot), "not taken");
            k.steer(Device.STICK, pilot, 0.5f, 0);
            k.steer(Device.PEDALS, pilot, 1, 0);
            now.is("steered", 0, 10, 10, 8, true);
            PanelElement lever = PanelElements.TOGGLE_SWITCH.create(); // something else of the console changes under it
            lever.setPos(1, 12);
            c.getLayout().addElement(lever);
            c.markLayoutChanged();
            now.is("with a switch put on", 0, 10, 10, 8, true);
            // a blueprint on the plate ahead, clicked from the seat
            PanelBlockEntity front = Objects.requireNonNull(((PlateBlockEntity) c).addPiece(PlateGameTests.state(Direction.WEST, Direction.WEST)));
            pilot.setGameMode(GameType.CREATIVE);
            pilot.setShiftKeyDown(true);
            pilot.setItemInHand(InteractionHand.MAIN_HAND, Blueprints.all(sky.level.registryAccess()).getFirst());
            click(pilot, new BlockHitResult(Vec3.atLowerCornerOf(on).add(PanelFaceGeometry.of(front.getBlockState(), front.shape()).point(8, 8, 0)), Direction.EAST, on, false), InteractionHand.MAIN_HAND);
            sky.check(front.getLayout().elementCount() == 6 && c.getLayout().elementCount() == 3, "pasted in flight: %s, %d and %d parts", pilot.told, front.getLayout().elementCount(), c.getLayout().elementCount());
            now.is("with six dials", 0, 10, 10, 8, true);
            now.is("gone", 12, 0, 0, 0, false);
            port.remove();
        });
    }
}
