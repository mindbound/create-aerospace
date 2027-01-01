package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aero.Airfoil;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingHinges.Angles;
import io.github.mindbound.createaerospace.wing.WingHinges.Box;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.github.mindbound.createaerospace.wire.Controls;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.WireNetwork.Steer;
import io.github.mindbound.createaerospace.wire.Wires;
import io.github.mindbound.createaerospace.wire.Wires.Spot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.fittings;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.panel;
import static io.github.mindbound.createaerospace.gametest.WireGameTests.ticks;

/** The control stick and the rudder pedals: where they stand, who has them, and that the craft does what the pilot does. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PilotGameTests {

    private PilotGameTests() {}

    private static final String FIELD = "panel_field";

    private static Vec3 way(Direction d) {
        return Vec3.atLowerCornerOf(d.getNormal());
    }

    // The middle of a tile's top, by how far it is to the south and to the east.
    private static Vec3 tile(BlockPos on, int east, int south) {
        return Vec3.atLowerCornerOf(on).add(east / 4.0 + 0.125, 1 / 16.0, south / 4.0 + 0.125);
    }

    /** On a floor, one of each to a face, pointing where the player looks; each is one part to a wrench, a blow, a schematic and a save. */
    @GameTest(template = FIELD)
    public static void aStickAndPedalsStandOnAFloor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos stone = helper.absolutePos(new BlockPos(6, 3, 6)), on = stone.above();
        level.setBlock(stone, Blocks.STONE.defaultBlockState(), 2);
        Item stick = AerospaceRegistry.CONTROL_STICK.get(), pedals = AerospaceRegistry.RUDDER_PEDALS.get(), hook = AerospaceRegistry.WIRE_HOOK.get(), servo = AerospaceRegistry.SERVO.get();
        Clicker player = new Clicker(level, on.above());
        for (Item item : List.of(stick, pedals)) {
            for (Direction face : Direction.values()) {
                if (face != Direction.UP) {
                    String told = player.holds(item, 3).click(stone, face, Vec3.atCenterOf(stone).relative(face, 0.5), false);
                    assertTrue(helper, told.endsWith("fittings.floor") && player.left() == 3 && level.getBlockState(stone.relative(face)).isAir(), item + " on the " + face + " side: " + told + ", left " + player.left());
                }
            }
        }
        player.holds(hook, 1).click(stone, Direction.NORTH, Vec3.atCenterOf(stone).relative(Direction.NORTH, 0.5), false);
        for (double corner : new double[] {0.3, -0.3}) {
            assertTrue(helper, player.holds(stick, 2).click(stone.north(), Direction.NORTH, Vec3.atCenterOf(stone).relative(Direction.NORTH, 0.5625).add(corner, corner, 0), false).endsWith("fittings.floor") && player.left() == 2,
                    "beside a hook on a wall: " + player.told);
        }

        // looks west: the pedals in the row ahead, the stick in the middle of what is left, a servo and hooks around it
        player.holds(pedals, 2).click(stone, Direction.UP, tile(on, 0, 2).subtract(0, 1 / 16.0, 0), false);
        FittingsBlockEntity f = (FittingsBlockEntity) level.getBlockEntity(on);
        assertTrue(helper, player.left() == 1 && f.has(Device.PEDALS) && f.ahead(Wires.YAW) == Direction.WEST && f.red(Device.PEDALS) == Direction.NORTH, "the pedals point " + f.ahead(Wires.YAW));
        assertTrue(helper, player.click(on, Direction.UP, tile(on, 3, 3), false).endsWith("fittings.one") && player.left() == 1, "two pedals: " + player.told);
        player.holds(stick, 2).click(on, Direction.UP, tile(on, 1, 1), false);
        assertTrue(helper, player.left() == 1 && f.has(Device.STICK) && f.ahead(Wires.ROLL) == Direction.WEST, "no stick: " + player.told);
        assertTrue(helper, f.foot(Device.STICK).distanceTo(new Vec3(0.5, 0, 0.5)) < 1e-6 && f.foot(Device.PEDALS).distanceTo(new Vec3(0.125, 0, 0.5)) < 1e-6, "they stand at " + f.foot(Device.STICK) + " and " + f.foot(Device.PEDALS));
        assertTrue(helper, player.click(on, Direction.UP, tile(on, 3, 0), false).endsWith("fittings.one") && player.left() == 1, "two sticks: " + player.told);
        StringBuilder parts = new StringBuilder();
        for (int south = 0; south < 4; south++) {
            for (int east = 0; east < 4; east++) {
                parts.append(f.partAt(FittingsBlockEntity.tileAt(f.axes(), tile(on, east, south).subtract(Vec3.atLowerCornerOf(on))))).append(' ');
            }
        }
        // ahead of the middle of the stick pitch, behind it roll
        assertTrue(helper, parts.toString().equals("20 -1 -1 -1 20 19 18 -1 20 19 18 -1 20 -1 -1 -1 "), "from north to south, west to east: " + parts);
        assertTrue(helper, f.box(Wires.PITCH).getCenter().distanceTo(new Vec3(0.375, 1.5 / 16, 0.5)) < 1e-6 && f.box(Wires.YAW).getCenter().distanceTo(new Vec3(0.125, 3.5 / 16, 0.5)) < 1e-6,
                "pitch " + f.box(Wires.PITCH) + ", yaw " + f.box(Wires.YAW));
        assertTrue(helper, level.getBlockState(on).getShape(level, on).max(Direction.Axis.Y) > 0.8 && level.getBlockState(on).getCollisionShape(level, on).max(Direction.Axis.Y) < 0.1, "the post isn't there, or is in the way");
        player.holds(servo, 1).click(on, Direction.UP, tile(on, 2, 0), false);
        player.holds(hook, 5);
        for (int[] t : new int[][] {{3, 1}, {3, 2}, {1, 3}}) {
            player.click(on, Direction.UP, tile(on, t[0], t[1]), false);
        }
        assertTrue(helper, player.left() == 2 && f.has(Device.SERVO), "beside them: " + player.told + ", left " + player.left());
        assertTrue(helper, f.parts().stream().map(ItemStack::getItem).toList().equals(List.of(servo, stick, pedals, hook)) && f.parts().getLast().getCount() == 3, "parts " + f.parts());
        assertTrue(helper, ItemRequirement.of(level.getBlockState(on), f).getRequiredItems().size() == 4, "a schematicannon asks for " + ItemRequirement.of(level.getBlockState(on), f).getRequiredItems());

        // saved, and what can't be isn't read
        CompoundTag tag = f.saveWithoutMetadata(level.registryAccess());
        FittingsBlockEntity read = new FittingsBlockEntity(on, f.getBlockState());
        read.loadWithComponents(tag, level.registryAccess());
        for (Device d : Device.values()) {
            assertTrue(helper, read.first(d) == f.first(d) && read.turn(d) == f.turn(d) && f.has(d), d + " is read as " + read.first(d) + ", " + read.turn(d));
        }
        record Bad(String key, int place, boolean hooks, boolean stick, boolean pedals) {}
        for (Bad bad : List.of(new Bad("Stick", 3, false, false, true), new Bad("Stick", 12, false, false, true), new Bad("Stick", -2, false, false, true), new Bad("Stick", 69, false, false, true), // over an edge, nonsense
                new Bad("Stick", 8, true, false, true), new Bad("Stick", 4, true, true, false), new Bad("Pedals", 2, false, true, false))) { // on a hook; on the pedals' tiles: the stick is read first; on the servo's
            CompoundTag t = tag.copy();
            t.putInt(bad.key, bad.place);
            t.putInt("Hooks", bad.hooks ? tag.getInt("Hooks") : 0);
            read.loadWithComponents(t, level.registryAccess());
            assertTrue(helper, read.has(Device.STICK) == bad.stick && read.has(Device.PEDALS) == bad.pedals && read.has(Device.SERVO), bad + " is read as " + read.first(Device.STICK) + ", " + read.first(Device.PEDALS));
        }
        for (String old : List.of("Stick", "Pedals", "Servo")) {
            tag.remove(old);
        }
        read.loadWithComponents(tag, level.registryAccess());
        assertTrue(helper, read.parts().size() == 1, "a face of before is read with " + read.parts());

        // a wrench turns it and takes it off alone, and picks it; the block goes with the last part
        ItemStack wrench = AllItems.WRENCH.asStack();
        player.setItemInHand(InteractionHand.MAIN_HAND, wrench);
        player.click(new Spot(on, Wires.PITCH));
        assertTrue(helper, f.ahead(Wires.PITCH) == Direction.NORTH && f.foot(Device.STICK).distanceTo(new Vec3(0.5, 0, 0.5)) < 1e-6 && f.ahead(Wires.YAW) == Direction.WEST, "turned to " + f.ahead(Wires.PITCH));
        player.click(new Spot(on, Wires.YAW));
        assertTrue(helper, f.ahead(Wires.YAW) == Direction.EAST && f.foot(Device.PEDALS).distanceTo(new Vec3(0.125, 0, 0.5)) < 1e-6, "the pedals turned to " + f.ahead(Wires.YAW) + ": beside a stick they only fit where they are");
        BlockHitResult look = new BlockHitResult(f.box(Wires.ROLL).getCenter().add(on.getX(), on.getY() + 0.09, on.getZ()), Direction.UP, on, false);
        assertTrue(helper, level.getBlockState(on).getCloneItemStack(look, level, on, player).is(stick), "picked: " + level.getBlockState(on).getCloneItemStack(look, level, on, player));
        for (Item off : List.of(stick, pedals, servo)) {
            Device d = off == stick ? Device.STICK : off == pedals ? Device.PEDALS : Device.SERVO;
            Vec3 at = f.foot(d).add(on.getX(), on.getY() + 0.1, on.getZ());
            player.click(on, Direction.UP, at, true);
            assertTrue(helper, !f.has(d) && player.has(off) == 1, d + " taken off: " + player.has(off));
        }
        player.holds(stick, 1).click(on, Direction.UP, tile(on, 1, 1), false);
        player.setItemInHand(InteractionHand.MAIN_HAND, wrench);
        for (int[] t : new int[][] {{3, 1}, {3, 2}, {1, 3}}) {
            player.click(on, Direction.UP, tile(on, t[0], t[1]), true);
        }
        assertTrue(helper, f.has(Device.STICK) && level.getBlockEntity(on) == f && f.parts().size() == 1, "the last hook takes the stick with it: " + f.parts());
        level.destroyBlock(on, true);
        assertTrue(helper, WireGameTests.dropped(level, on, stick) == 1, "broken it drops " + WireGameTests.dropped(level, on, stick));
        helper.succeed();
    }

    /** One pilot at a time, by a click with nothing for wires in hand; nobody else steers, and nothing stays deflected without a pilot. */
    @GameTest(template = FIELD)
    public static void onePilotHasTheControls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 3, 6)), near = on.offset(2, 0, 1), far = on.offset(4, 0, 0);
        int west = FittingsBlockEntity.turnOf(fittings(level, on).axes(), Direction.WEST);
        for (BlockPos p : List.of(on, near, far)) {
            level.setBlock(p.below(), Blocks.STONE.defaultBlockState(), 2);
            fittings(level, p).add(Device.PEDALS, 1, west);
        }
        FittingsBlockEntity f = fittings(level, on), g = fittings(level, near), h = fittings(level, far);
        f.add(Device.STICK, 6, west);
        Clicker one = new Clicker(level, on.offset(0, 0, 2)), two = new Clicker(level, on.offset(0, 0, -2));
        Spot stick = new Spot(on, Wires.ROLL);
        // what is for the wires isn't for flying
        for (ItemStack in : List.of(AllItems.WRENCH.asStack(), new ItemStack(AerospaceRegistry.WIRE_HOOK.get()), new ItemStack(AerospaceRegistry.CONTROL_WIRE.get()), new ItemStack(AerospaceRegistry.WIRE_BEARING.get()))) {
            one.setItemInHand(InteractionHand.OFF_HAND, in);
            one.click(stick);
            assertTrue(helper, f.pilot(Device.STICK) == null, "taken with " + in + " in the other hand");
        }
        one.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        for (ItemStack in : List.of(new ItemStack(AerospaceRegistry.WIRE_BEARING.get()), AerospaceRegistry.RIGGING_TOOL.toStack())) {
            one.setItemInHand(InteractionHand.MAIN_HAND, in);
            one.click(stick);
            assertTrue(helper, f.pilot(Device.STICK) == null, "taken with " + in + " in hand");
        }
        one.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        one.click(on, Direction.UP, f.box(Wires.ROLL).getCenter().add(on.getX(), on.getY() + 0.09, on.getZ()), true);
        assertTrue(helper, f.pilot(Device.STICK) == null, "taken by a player who sneaks");
        f.steer(Device.STICK, one, 1, 1);
        assertTrue(helper, f.pull(Wires.ROLL) == 0 && f.pull(Wires.PITCH) == 0, "steered without having it");

        one.setItemInHand(InteractionHand.OFF_HAND, AerospaceRegistry.RIGGING_TOOL.toStack()); // there it is for a skin
        one.holds(Items.BREAD, 1).click(stick);
        one.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        assertTrue(helper, one.getUUID().equals(f.pilot(Device.STICK)) && one.getUUID().equals(f.pilot(Device.PEDALS)) && g.pilot(Device.PEDALS) == null, "it comes with the nearest pedals: " + f.pilot(Device.PEDALS) + ", " + g.pilot(Device.PEDALS));
        assertTrue(helper, one.heard.equals(List.of(new WireNetwork.Hold(on, true, true), new WireNetwork.Hold(on, false, true))), "told on taking: " + one.heard);
        assertTrue(helper, one.click(stick).isEmpty() && one.getUUID().equals(f.pilot(Device.STICK)), "clicked again: " + one.told);
        assertTrue(helper, two.click(stick).endsWith("controls.others") && one.getUUID().equals(f.pilot(Device.STICK)), "another one took it: " + two.told);
        two.click(new Spot(near, Wires.YAW));
        assertTrue(helper, two.getUUID().equals(g.pilot(Device.PEDALS)) && one.getUUID().equals(f.pilot(Device.STICK)), "pedals alone, the stick is another's");
        assertTrue(helper, WireNetwork.steer(one, new Steer(on, true, true, 0.5f, -0.25f)) && f.pull(Wires.ROLL) == 7.5 && f.pull(Wires.PITCH) == -3.75 && f.pull(Wires.YAW) == 0, "steered: " + f.pull(Wires.ROLL) + ", " + f.pull(Wires.PITCH));
        assertTrue(helper, WireNetwork.steer(one, new Steer(on, false, true, -1, 0.5f)) && f.pull(Wires.YAW) == -15 && f.pull(Wires.ROLL) == 7.5 && f.held(Wires.YAW) == 0 && f.held(Wires.ROLL) == 0, "left pedal: " + f.pull(Wires.YAW));
        assertTrue(helper, !WireNetwork.steer(two, new Steer(on, true, true, 1, 1)) && !WireNetwork.steer(two, new Steer(on, true, false, 0, 0)) && !WireNetwork.steer(one, new Steer(near, false, true, 1, 0)) && f.pull(Wires.ROLL) == 7.5
                && g.pull(Wires.YAW) == 0, "one steers for the other: " + f.pull(Wires.ROLL));
        for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY}) {
            f.steer(Device.STICK, one, bad, 0);
            f.steer(Device.STICK, one, 0, bad);
            assertTrue(helper, f.pull(Wires.ROLL) == 7.5 && f.pull(Wires.PITCH) == -3.75, bad + " is taken for " + f.pull(Wires.ROLL));
        }
        f.steer(Device.STICK, one, 40, -40);
        assertTrue(helper, f.pull(Wires.ROLL) == 15 && f.pull(Wires.PITCH) == -15, "too far: " + f.pull(Wires.ROLL) + ", " + f.pull(Wires.PITCH));
        BlockPos nowhere = on.offset(100000, 0, 100000);
        assertTrue(helper, !WireNetwork.steer(one, new Steer(nowhere, true, true, 1, 1)) && !level.isLoaded(nowhere), "a chunk is loaded for it");

        // the clients see it, no save does
        CompoundTag told = f.getUpdateTag(level.registryAccess()), saved = f.saveWithoutMetadata(level.registryAccess());
        FittingsBlockEntity copy = new FittingsBlockEntity(on, f.getBlockState());
        copy.loadWithComponents(told, level.registryAccess());
        assertTrue(helper, one.getUUID().equals(copy.pilot(Device.STICK)) && copy.pull(Wires.ROLL) == 15 && copy.pull(Wires.YAW) == -15, "told: " + told);
        for (int i = 0; i < 4; i++) {
            copy.clientTick();
        }
        assertTrue(helper, copy.lean(Wires.ROLL, 1) == 1 && copy.lean(Wires.PITCH, 1) == -1 && copy.lean(Wires.YAW, 1) == -1, "drawn: " + copy.lean(Wires.ROLL, 1) + ", " + copy.lean(Wires.PITCH, 1) + ", " + copy.lean(Wires.YAW, 1));
        assertTrue(helper, saved.getAllKeys().stream().noneMatch(k -> k.contains("Pilot")), "saved: " + saved);
        copy.loadWithComponents(saved, level.registryAccess());
        assertTrue(helper, copy.pilot(Device.STICK) == null && copy.pull(Wires.ROLL) == 0, "a save brings a pilot");

        // silent for two seconds it goes back; the pilot stays, but another one may have it then
        ticks(f, 2);
        assertTrue(helper, f.pull(Wires.ROLL) == 15 && one.getUUID().equals(f.pilot(Device.STICK)), "let go of at once");
        helper.runAfterDelay(30, () -> {
            assertTrue(helper, f.pull(Wires.ROLL) == 15, "back in the middle after a second and a half");
            f.steer(Device.PEDALS, one, -1, 0); // these are heard of
        });
        helper.runAfterDelay(45, () -> {
            assertTrue(helper, f.pull(Wires.ROLL) == 0 && f.pull(Wires.YAW) == -15 && one.getUUID().equals(f.pilot(Device.STICK)), "after two silent seconds: " + f.pull(Wires.ROLL) + ", " + f.pull(Wires.YAW));
            f.steer(Device.STICK, one, 1, 0);
            assertTrue(helper, f.pull(Wires.ROLL) == 15 && two.click(stick).endsWith("controls.others"), "heard again: " + f.pull(Wires.ROLL) + ", " + two.told);
        });
        helper.runAfterDelay(90, () -> {
            two.click(stick);
            assertTrue(helper, two.getUUID().equals(f.pilot(Device.STICK)) && f.pull(Wires.ROLL) == 0 && !WireNetwork.steer(one, new Steer(on, true, true, 1, 0)), "from a silent one: " + two.told);
            assertTrue(helper, one.heard.stream().filter(q -> q.equals(new WireNetwork.Hold(on, true, false))).count() == 2, "told once as it is taken, once as it goes on steering: " + one.heard);
            // the right mouse button
            assertTrue(helper, WireNetwork.steer(two, new Steer(on, true, true, 1, 0)) && f.pull(Wires.ROLL) == 15 && WireNetwork.steer(two, new Steer(on, true, false, 0, 0)), "not let go");
            assertTrue(helper, f.pilot(Device.STICK) == null && f.pull(Wires.ROLL) == 0 && two.getUUID().equals(f.pilot(Device.PEDALS)) && two.heard.getLast().equals(new WireNetwork.Hold(on, true, false)), "let go: " + two.heard);
            // whoever is gone has let go
            for (int why = 0; why < 5; why++) {
                Clicker who = new Clicker(level, on.offset(0, 0, 2));
                f.letGo(Device.STICK);
                f.letGo(Device.PEDALS);
                who.click(new Spot(on, Wires.YAW));
                f.steer(Device.STICK, who, 1, 1);
                f.steer(Device.PEDALS, who, 1, 1);
                ticks(f, 1);
                assertTrue(helper, f.pull(Wires.PITCH) == 15 && f.pull(Wires.YAW) == 15, "case " + why + " doesn't begin: " + f.pull(Wires.PITCH) + ", " + f.pull(Wires.YAW));
                switch (why) {
                    case 0 -> who.setHealth(0);
                    case 1 -> who.setGameMode(GameType.SPECTATOR);
                    case 2 -> who.moveTo(on.getX() + 9.5, on.getY(), on.getZ() + 0.5);
                    case 3 -> who.discard();
                    default -> {
                        f.take(6);
                        assertTrue(helper, f.pilot(Device.STICK) == null && f.pilot(Device.PEDALS) != null && !WireNetwork.steer(who, new Steer(on, true, true, 1, 1)), "taken off it has a pilot");
                        f.add(Device.STICK, 6, west);
                        assertTrue(helper, f.pilot(Device.STICK) == null && f.pull(Wires.PITCH) == 0, "put on again it has a pilot");
                        f.turnOn(Device.PEDALS);
                    }
                }
                ticks(f, 1);
                assertTrue(helper, f.pilot(Device.STICK) == null && f.pilot(Device.PEDALS) == null && f.pull(Wires.PITCH) == 0 && f.pull(Wires.YAW) == 0, "case " + why + ": " + f.pilot(Device.STICK) + ", " + f.pull(Wires.PITCH) + ", " + f.pull(Wires.YAW));
            }
            // the nearest pedals another's: the next ones; none within three blocks: none
            Clicker who = new Clicker(level, on.offset(0, 0, 2));
            f.take(Device.PEDALS, two);
            g.letGo(Device.PEDALS);
            who.click(stick);
            assertTrue(helper, who.getUUID().equals(g.pilot(Device.PEDALS)) && two.getUUID().equals(f.pilot(Device.PEDALS)) && h.pilot(Device.PEDALS) == null, "the next free ones");
            f.letGo(Device.STICK);
            g.letGo(Device.PEDALS);
            g.take(Device.PEDALS, two);
            who.click(stick);
            assertTrue(helper, who.getUUID().equals(f.pilot(Device.STICK)) && h.pilot(Device.PEDALS) == null, "pedals four blocks away");
            who.click(new Spot(far, Wires.YAW));
            assertTrue(helper, who.getUUID().equals(h.pilot(Device.PEDALS)), "pedals with no stick near");
            // upside down
            level.setBlock(far, h.getBlockState().setValue(AeroPanelBlock.FACING, Direction.DOWN), 2);
            h.letGo(Device.PEDALS);
            assertTrue(helper, who.click(new Spot(far, Wires.YAW)).endsWith("fittings.floor") && h.pilot(Device.PEDALS) == null, "from a ceiling: " + who.told);
            helper.succeed();
        });
    }

    // ---- what the craft does ------------------------------------------------------------------------------------------------

    /** A flap: what pulls it, and how far its trailing edge goes up (a fin's: to the pilot's right) with the stick at 0.6 right and 0.4 back and the right pedal at 0.8. */
    record Flap(Box box, BlockPos bearing, int part, double goes) {}

    static Map<String, Flap> flaps() {
        Map<String, Flap> flaps = new LinkedHashMap<>();
        flaps.put("right aileron", new Flap(new Box(new BlockPos(7, 0, 0), new BlockPos(7, 0, 2)), new BlockPos(7, 0, 1), Wires.ROLL, 0.6));
        flaps.put("left aileron", new Flap(new Box(new BlockPos(7, 0, 10), new BlockPos(7, 0, 12)), new BlockPos(7, 0, 11), Wires.ROLL, -0.6));
        flaps.put("elevator", new Flap(new Box(new BlockPos(15, 0, 4), new BlockPos(15, 0, 8)), new BlockPos(15, 0, 5), Wires.PITCH, 0.4));
        flaps.put("canard", new Flap(new Box(new BlockPos(1, 0, 4), new BlockPos(1, 0, 8)), new BlockPos(1, 0, 5), Wires.PITCH, -0.4)); // behind the stick, ahead of the wings' middle
        flaps.put("rudder", new Flap(new Box(new BlockPos(15, 1, 6), new BlockPos(15, 2, 6)), new BlockPos(15, 1, 6), Wires.YAW, 0.8));
        flaps.put("rudder ahead", new Flap(new Box(new BlockPos(3, 1, 6), new BlockPos(3, 2, 6)), new BlockPos(3, 1, 6), Wires.YAW, -0.8));
        return flaps;
    }

    /** Steers what stands there and looks where each flap goes. */
    record Pilot(WingForcesGameTests.Sky sky, Clicker player, BlockPos stick, Map<String, Flap> flaps) {
        void flies(String when, StructurePlaceSettings turned, double sign) {
            ServerLevel level = sky.level;
            BlockPos at = HOME.offset(StructureTemplate.calculateRelativePosition(turned, stick));
            Controls c = Controls.at(level, at);
            for (Device d : List.of(Device.STICK, Device.PEDALS)) {
                sky.check(c.take(d, player), "%s: no %s", when, d);
            }
            c.steer(Device.STICK, player, 0.6f, 0.4f);
            c.steer(Device.PEDALS, player, 0.8f, 0);
            Vec3 right = way(c.ahead(Wires.ROLL).getClockWise());
            var net = Wires.net(level, WingPanels.near(level, at, AeroPanelBlockEntity.class));
            flaps.forEach((name, flap) -> {
                BlockPos b = HOME.offset(StructureTemplate.calculateRelativePosition(turned, flap.bearing));
                WingHinges.Hinge h = WingHinges.at(level, b);
                var pulls = net.getOrDefault(h.first(), List.of());
                Vec3 edge = way(h.facing()).scale(-Wires.away(level, pulls, false) / 15);
                double goes = h.facing().getAxis() == Direction.Axis.Y ? edge.y : edge.dot(right);
                AeroPanelBlockEntity p = panel(level, b);
                double wanted = flap.part == Wires.ROLL && turned.getMirror() != Mirror.NONE ? -flap.goes : sign * flap.goes; // mirrored the ailerons have changed sides
                sky.check(pulls.size() == 1 && Math.abs(goes - wanted) < 1e-6, "%s: the %s goes %.2f, not %.2f", when, name, goes, wanted);
                sky.check(!Wires.isCrossed(level, p, p.wires().getFirst()), "%s: the %s's wire is crossed", when, name);
                sky.check(Wires.away(level, pulls, true) == 0, "%s: held by nobody", when);
            });
            c.letGo(Device.STICK);
            c.letGo(Device.PEDALS);
        }
    }

    /** Wired by a click on the stick and one on the flap the craft does as the pilot does, whichever way it points and mirrored too, and also after the stick was turned or put on anew. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void theCraftDoesWhatThePilotDoes(GameTestHelper helper) {
        fly(helper, sky -> {
            try {
                asThePilotDoes(sky);
            } finally {
                clear(sky.level);
            }
        });
    }

    private static void asThePilotDoes(WingForcesGameTests.Sky sky) {
        ServerLevel level = sky.level;
        BlockPos stick = new BlockPos(0, 2, 5);
        box(0, 1, 0, 0, 4, 8).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
        box(6, 7, 0, 0, 0, 12).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
        box(14, 15, 0, 0, 4, 8).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
        box(14, 15, 1, 2, 6, 6).forEach(q -> level.setBlock(q, frame(Direction.NORTH, 0, false), 2));
        box(2, 3, 1, 2, 6, 6).forEach(q -> level.setBlock(q, frame(Direction.NORTH, 0, false), 2));
        level.setBlock(HOME.offset(stick).below(), Blocks.STONE.defaultBlockState(), 2);
        FittingsBlockEntity f = fittings(level, HOME.offset(stick));
        f.add(Device.PEDALS, 1, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
        f.add(Device.STICK, 6, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
        Clicker player = new Clicker(level, HOME.offset(stick).above());
        Map<String, Flap> flaps = flaps();
        flaps.forEach((name, flap) -> {
            WingPanels.Snapshot s = WingPanels.gather(level, HOME);
            WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(flap.box), new Angles(0, 200, 200));
            sky.check(plan.refusal() == null && WingHinges.set(level, s, HOME, plan, q -> true).refused().isEmpty(), "no %s: %s", name, plan.refusal());
            panel(level, HOME.offset(flap.bearing)).setBearing();
            player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1).click(new Spot(HOME.offset(stick), flap.part));
            sky.check(player.told.endsWith(flap.part == Wires.ROLL ? "started.roll" : flap.part == Wires.PITCH ? "started.pitch" : "started.yaw"), "%s begun: %s", name, player.told);
            sky.check(player.click(new Spot(HOME.offset(flap.bearing), Wires.NONE)).endsWith(flap.part == Wires.ROLL ? "wire.done.roll" : flap.part == Wires.PITCH ? "wire.done.pitch" : "wire.done.yaw"), "%s wired: %s", name, player.told);
        });
        StructureTemplate craft = new StructureTemplate();
        craft.fillFromWorld(level, HOME, new BlockPos(16, 3, 13), false, Blocks.AIR);
        Pilot pilot = new Pilot(sky, player, stick, flaps);
        StructurePlaceSettings asBuilt = new StructurePlaceSettings();
        pilot.flies("as built", asBuilt, 1);

        // turned by a wrench the pilot sits the other way round: what was ahead is behind
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.click(new Spot(HOME.offset(stick), Wires.ROLL));
        player.click(new Spot(HOME.offset(stick), Wires.ROLL));
        player.click(new Spot(HOME.offset(stick), Wires.YAW)); // along the next edge
        player.click(new Spot(HOME.offset(stick), Wires.YAW));
        sky.check(f.ahead(Wires.ROLL) == Direction.EAST && f.ahead(Wires.YAW) == Direction.EAST, "turned to %s and %s", f.ahead(Wires.ROLL), f.ahead(Wires.YAW));
        pilot.flies("turned about", asBuilt, -1);
        // a crossed one stays crossed, until its stick is put on anew
        AeroPanelBlockEntity tail = panel(level, HOME.offset(flaps.get("elevator").bearing));
        player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1).click(new Spot(HOME.offset(stick), Wires.PITCH));
        sky.check(player.click(new Spot(tail.getBlockPos(), Wires.NONE)).endsWith("wire.crossed"), "laid again: %s", player.told);
        f.turnOn(Device.PEDALS);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.click(new Spot(HOME.offset(stick), Wires.ROLL));
        player.click(new Spot(HOME.offset(stick), Wires.ROLL));
        sky.check(Wires.isCrossed(level, tail, tail.wires().getFirst()), "turned the crossed wire is plain");
        player.click(new Spot(HOME.offset(stick), Wires.ROLL));
        for (Device d : List.of(Device.STICK, Device.PEDALS)) {
            BlockPos on = HOME.offset(stick);
            player.click(on, Direction.UP, f.foot(d).add(on.getX(), on.getY() + 0.1, on.getZ()), true);
        }
        sky.check(level.getBlockState(HOME.offset(stick)).isAir(), "not taken off");
        player.holds(AerospaceRegistry.RUDDER_PEDALS.get(), 1).click(HOME.offset(stick).below(), Direction.UP, tile(HOME.offset(stick), 0, 1).subtract(0, 1 / 16.0, 0), false);
        player.holds(AerospaceRegistry.CONTROL_STICK.get(), 1).click(HOME.offset(stick), Direction.UP, tile(HOME.offset(stick), 1, 1), false);
        f = (FittingsBlockEntity) level.getBlockEntity(HOME.offset(stick));
        sky.check(f.ahead(Wires.ROLL) == Direction.WEST && f.ahead(Wires.YAW) == Direction.WEST, "put on they point %s and %s: %s", f.ahead(Wires.ROLL), f.ahead(Wires.YAW), player.told);
        pilot.flies("put on anew", asBuilt, 1);

        // put on again while the elevator isn't drawn: which way its wire goes can't be judged then, so it stays
        Flap elevator = flaps.get("elevator");
        draw(sky, elevator.box, null);
        BlockPos on = HOME.offset(stick);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.click(on, Direction.UP, f.foot(Device.STICK).add(on.getX(), on.getY() + 0.1, on.getZ()), true);
        player.holds(AerospaceRegistry.CONTROL_STICK.get(), 1).click(on, Direction.UP, tile(on, 1, 1), false);
        draw(sky, elevator.box, new Angles(0, 200, 200));
        pilot.flies("drawn anew", asBuilt, 1);

        // every way a craft can stand, and its mirror image
        for (Mirror mirror : List.of(Mirror.NONE, Mirror.LEFT_RIGHT, Mirror.FRONT_BACK)) {
            for (Rotation rotation : Rotation.values()) {
                clear(level);
                StructurePlaceSettings turned = new StructurePlaceSettings().setMirror(mirror).setRotation(rotation).setKnownShape(true);
                craft.placeInWorld(level, HOME, HOME, turned, RandomSource.create(1), 2);
                pilot.flies(mirror + " " + rotation, turned, 1);
            }
        }

        // a V-tail is a fin too: the right pedal lowers its right half and raises the left one, and rolls with a tail that is only a little bent
        List<Box> halves = List.of(new Box(new BlockPos(14, 0, 5), new BlockPos(15, 0, 5)), new Box(new BlockPos(14, 0, 7), new BlockPos(15, 0, 7))); // the right one, the left one
        for (int degrees : new int[] {6, 25}) {
            clear(level);
            box(6, 7, 0, 0, 0, 12).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
            box(13, 15, 0, 0, 5, 7).forEach(q -> level.setBlock(q, frame(Direction.UP, 0, false), 2));
            WingPanels.Snapshot s = WingPanels.gather(level, HOME);
            WingAssembly.Layout l = WingAssembly.layout(s.panels(), Direction.EAST).showing(s, new BlockPos(13, 0, 5));
            WingDesignSampler.Result bent = WingDesignSampler.sample(s, l, WingDesignSampler.asBuilt(s, l).withSection(Airfoil.naca("0012"), 0).withDihedralChanged(degrees));
            sky.check(bent.refusal() == null, "not bent: %s", bent.refusal());
            for (WingPanels.Panel p : WingDesignSampler.applied(s, bent).panels()) {
                panel(level, HOME.offset(p.rel())).setData(p.data());
            }
            for (int half = 0; half < 2; half++) {
                draw(sky, halves.get(half), new Angles(0, 200, 200));
                BlockPos b = HOME.offset(halves.get(half).from());
                for (int part : new int[] {Wires.ROLL, Wires.PITCH, Wires.YAW}) {
                    level.setBlock(HOME.offset(stick).below(), Blocks.STONE.defaultBlockState(), 2);
                    f = fittings(level, HOME.offset(stick));
                    f.add(Device.PEDALS, 1, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
                    f.add(Device.STICK, 6, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
                    panel(level, b).setBearing();
                    panel(level, b).setWires(List.of());
                    player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1).click(new Spot(HOME.offset(stick), part));
                    sky.check(player.click(new Spot(b, Wires.NONE)).contains("wire.done."), "a V-tail wired: %s", player.told);
                    boolean up = panel(level, b).wires().getFirst().away() == (WingHinges.at(level, b).facing() == Direction.DOWN);
                    double tilt = Math.toDegrees(Math.asin(Math.abs(WingHinges.at(level, b).axis().getY())));
                    sky.check(Math.abs(tilt - degrees) < 1, "bent by %.1f degrees, not %d", tilt, degrees);
                    sky.check(up == (part == Wires.PITCH || (half == 0) == (part == Wires.ROLL || degrees == 6)), "bent by %d degrees, half %d goes %s for part %d", degrees, half, up ? "up" : "down", part);
                }
            }
        }

        // a panel of the left half gone: how it is tilted isn't known. The pedals put on again leave its wire as it was, and a new one waits until it is whole
        BlockPos b = HOME.offset(halves.get(1).from());
        boolean away = panel(level, b).wires().getFirst().away();
        level.removeBlock(HOME.offset(15, 0, 7), false);
        sky.check(WingHinges.at(level, b) != null && WingHinges.at(level, b).axis() == null, "it has a tilt: %s", WingHinges.at(level, b));
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.click(on, Direction.UP, f.foot(Device.PEDALS).add(on.getX(), on.getY() + 0.1, on.getZ()), true);
        sky.check(!f.has(Device.PEDALS), "the pedals are still on");
        player.holds(AerospaceRegistry.RUDDER_PEDALS.get(), 1).click(on, Direction.UP, tile(on, 0, 1), false);
        sky.check(f.has(Device.PEDALS) && panel(level, b).wires().getFirst().away() == away, "with a panel gone its wire was turned around");
        for (int part : new int[] {Wires.YAW, Wires.ROLL}) {
            panel(level, b).setWires(List.of());
            player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 1).click(new Spot(on, part));
            sky.check(player.click(new Spot(b, Wires.NONE)).contains(part == Wires.YAW ? "wire.bearing.not_whole" : "wire.done.") && panel(level, b).wires().isEmpty() == (part == Wires.YAW), "with a panel gone, part %d: %s", part, player.told);
        }
    }

    // A flap drawn on the sheet, or with no angles taken off it.
    private static void draw(WingForcesGameTests.Sky sky, Box box, @Nullable Angles angles) {
        WingPanels.Snapshot s = WingPanels.gather(sky.level, HOME);
        WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(box), angles);
        sky.check(plan.refusal() == null && WingHinges.set(sky.level, s, HOME, plan, q -> true).refused().isEmpty(), "%s not drawn: %s", box, plan.refusal());
    }

    /** Roll, pitch and yaw from one block and a servo beside them pull one flap together, no further than its stop; with nobody there only the servo does. */
    @GameTest(template = FIELD)
    public static void theirPullsAddUp(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(8, 2, 2), at = helper.absolutePos(base), on = at.offset(-4, 0, 2);
        List<AeroPanelBlockEntity> panels = WireGameTests.wing(helper, base, 6, new Box(new BlockPos(1, 0, 0), new BlockPos(1, 0, 2)));
        level.setBlock(on.below(), Blocks.STONE.defaultBlockState(), 2);
        FittingsBlockEntity f = fittings(level, on);
        int west = FittingsBlockEntity.turnOf(f.axes(), Direction.WEST);
        assertTrue(helper, f.add(Device.PEDALS, 0, west) && f.add(Device.STICK, 6, west) && f.add(Device.SERVO, 3, west), "no room");
        WireGameTests.hold(f, 4);
        AeroPanelBlockEntity a = panel(level, at.offset(1, 0, 1));
        a.setBearing();
        a.setWires(List.of(Wires.ROLL, Wires.PITCH, Wires.YAW, Wires.SERVO).stream().map(part -> new Wires.Wire(a.toHere(new Spot(on, part)), List.of(), part != Wires.YAW, false, false)).toList());
        List<Wires.Pull> pulls = Wires.net(level, panels).get(at.offset(1, 0, 0));
        assertTrue(helper, pulls.size() == 4 && pulls.stream().map(Wires.Pull::source).distinct().count() == 4, "pulled by " + pulls);
        Clicker pilot = new Clicker(level, on.above());
        f.take(Device.STICK, pilot);
        f.take(Device.PEDALS, pilot);
        f.steer(Device.STICK, pilot, 0.2f, 0.4f);
        f.steer(Device.PEDALS, pilot, 0.6f, 0);
        assertTrue(helper, Math.abs(Wires.away(level, pulls, false) - (3 + 6 - 9 + 4)) < 1e-5 && Math.abs(Wires.away(level, pulls, true) - 4) < 1e-9, "together " + Wires.away(level, pulls, false) + ", held " + Wires.away(level, pulls, true));
        f.steer(Device.STICK, pilot, 1, 1);
        assertTrue(helper, Wires.away(level, pulls, false) == 15, "past the stop: " + Wires.away(level, pulls, false));
        helper.succeed();
    }

    /** In flight the pilot keeps the stick, a flap goes as far as the stick does, and back with the pilot gone. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void thePilotSteersInFlight(GameTestHelper helper) {
        fly(helper, sky -> {
            WingFlapGameTests.Rig r = new WingFlapGameTests.Rig(sky, sky.glider()).out(new BlockPos(1, 0, 10), new BlockPos(1, 0, 12), 20).out(new BlockPos(9, 1, 6), new BlockPos(9, 2, 6), 10);
            BlockPos left = new BlockPos(1, 0, 11), fin = new BlockPos(9, 1, 6), on = r.at(-5, 0, 6);
            FittingsBlockEntity f = fittings(sky.level, on);
            f.add(Device.PEDALS, 1, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
            f.add(Device.STICK, 6, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
            for (BlockPos b : List.of(left, fin)) {
                AeroPanelBlockEntity p = panel(sky.level, r.at(b));
                p.setBearing();
                p.setWires(List.of(new Wires.Wire(p.toHere(new Spot(on, b == left ? Wires.ROLL : Wires.YAW)), List.of(), true, false, false)));
            }
            Clicker pilot = new Clicker(sky.level, on);
            class Now {
                // sits this far from the stick, in the world, while the craft goes on
                void is(String when, double off, double aileron, double rudder, boolean has) {
                    for (int i = 0; i < 12; i++) {
                        r.tick();
                        Vector3d at = r.c.logicalPose().transformPosition(new Vector3d(on.getX() + 1.5 + off, on.getY(), on.getZ() + 0.5));
                        pilot.moveTo(at.x, at.y, at.z);
                        ticks(f, 1);
                    }
                    sky.check(pilot.getUUID().equals(f.pilot(Device.STICK)) == has && pilot.getUUID().equals(f.pilot(Device.PEDALS)) == has, "%s: the pilot is %s", when, f.pilot(Device.STICK));
                    sky.check(Math.abs(r.turned(left) - aileron) < 0.5 && Math.abs(r.turned(fin) - rudder) < 0.5, "%s: turned by %.2f and %.2f", when, r.turned(left), r.turned(fin));
                }
            }
            Now now = new Now();
            sky.check(f.take(Device.STICK, pilot) && f.take(Device.PEDALS, pilot), "not taken");
            f.steer(Device.STICK, pilot, 0.5f, 0);
            f.steer(Device.PEDALS, pilot, 1, 0);
            now.is("steered", 0, 10, 10, true);
            now.is("gone", 12, 0, 0, false);
        });
    }

    static void clear(ServerLevel level) {
        for (BlockPos q : BlockPos.betweenClosed(HOME.offset(-20, -1, -20), HOME.offset(20, 4, 20))) {
            if (!level.getBlockState(q).isAir()) {
                level.setBlock(q.immutable(), Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }
}
