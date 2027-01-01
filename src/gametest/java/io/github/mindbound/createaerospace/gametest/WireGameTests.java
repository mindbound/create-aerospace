package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.schematics.SchematicExport;
import com.simibubi.create.content.schematics.SchematicItem;
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity;
import com.simibubi.create.content.schematics.packet.SchematicPlacePacket;
import com.simibubi.create.foundation.utility.CreatePaths;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHingeBar;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelShape;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelSharing;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wing.WingHinges.Angles;
import io.github.mindbound.createaerospace.wing.WingHinges.Box;
import io.github.mindbound.createaerospace.wing.WingPanels;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import io.github.mindbound.createaerospace.wire.WireNetwork;
import io.github.mindbound.createaerospace.wire.WirePath;
import io.github.mindbound.createaerospace.wire.Wires;
import io.github.mindbound.createaerospace.wire.Wires.Spot;
import io.github.mindbound.createaerospace.wire.Wires.Wire;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.RedstoneSide;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.HOME;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.box;
import static io.github.mindbound.createaerospace.gametest.WingForcesGameTests.fly;

/** Servos, hooks, wire bearings and the wires between them, put on, changed and taken off by real clicks. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WireGameTests {

    private WireGameTests() {}

    private static final String FIELD = "panel_field";
    private static final BlockState UP = frame(Direction.UP, 0, false);

    private static BlockPos p(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    /** A player whose clicks go through the game's own code, and who remembers what was said. */
    static final class Clicker extends FakePlayer {
        String told = "";
        Object[] with = {};
        /** Which controls the server says are this player's, or no more. */
        final List<WireNetwork.Hold> heard = new ArrayList<>();

        Clicker(ServerLevel level, BlockPos at) {
            super(level, new GameProfile(UUID.randomUUID(), "aerospace_test"));
            setGameMode(GameType.SURVIVAL);
            moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 90, 0); // looks west
            connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), this, CommonListenerCookie.createInitial(getGameProfile(), false)) {
                @Override
                public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
                    if (packet instanceof ClientboundCustomPayloadPacket p && p.payload() instanceof WireNetwork.Hold hold) {
                        heard.add(hold);
                    }
                }
            };
        }

        @Override
        public boolean isFakePlayer() {
            return false; // for a machine's click see partsGoOnWhereAFaceIsClicked
        }

        @Override
        public void displayClientMessage(Component message, boolean overlay) {
            if (message.getContents() instanceof TranslatableContents t) {
                told = t.getKey().substring(t.getKey().indexOf('.') + 1);
                with = t.getArgs();
            }
        }

        Clicker holds(Item item, int count) {
            setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, count));
            return this;
        }

        int left() {
            return getMainHandItem().getCount();
        }

        /** What the click was answered with. */
        String click(BlockPos on, Direction face, Vec3 at, boolean sneaking) {
            told = "";
            setShiftKeyDown(sneaking);
            gameMode.useItemOn(this, serverLevel(), getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(at, face, on, false));
            setShiftKeyDown(false);
            return told;
        }

        /** A click as the client makes it: the other hand is asked when the first has nothing to do there. */
        void both(BlockPos on, Vec3 at) {
            told = "";
            for (InteractionHand hand : InteractionHand.values()) {
                if (gameMode.useItemOn(this, serverLevel(), getItemInHand(hand), hand, new BlockHitResult(at, Direction.UP, on, false)) != InteractionResult.PASS) {
                    return;
                }
            }
        }

        /** A click on a part from above it. */
        String click(Spot part) {
            if (serverLevel().getBlockEntity(part.pos()) instanceof FittingsBlockEntity f) {
                Direction up = f.axes().facing();
                AABB box = f.box(part.part()).move(part.pos());
                return click(part.pos(), up, box.getCenter().relative(up, 0.09), false);
            }
            return click(part.pos(), Direction.UP, Vec3.atCenterOf(part.pos()), false);
        }

        int has(Item item) {
            return getInventory().countItem(item);
        }
    }

    static FittingsBlockEntity fittings(ServerLevel level, BlockPos pos) {
        return fittings(level, pos, Direction.UP);
    }

    static FittingsBlockEntity fittings(ServerLevel level, BlockPos pos, Direction face) {
        if (!level.getBlockState(pos).is(AerospaceRegistry.FITTINGS)) {
            level.setBlock(pos, AerospaceRegistry.FITTINGS.get().defaultBlockState().setValue(AeroPanelBlock.FACING, face), 3);
        }
        return (FittingsBlockEntity) level.getBlockEntity(pos);
    }

    static Spot servo(ServerLevel level, BlockPos pos) {
        FittingsBlockEntity f = fittings(level, pos);
        f.add(FittingsBlockEntity.Device.SERVO, 5, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
        return new Spot(pos, Wires.SERVO);
    }

    static Spot hook(ServerLevel level, BlockPos pos, int tile) {
        fittings(level, pos).addHook(tile);
        return new Spot(pos, tile);
    }

    static AeroPanelBlockEntity panel(ServerLevel level, BlockPos pos) {
        return (AeroPanelBlockEntity) level.getBlockEntity(pos);
    }

    /** A plain wing two blocks deep, its nose to -x, with these flaps in it. */
    static List<AeroPanelBlockEntity> wing(GameTestHelper helper, BlockPos base, int span, Box... flaps) {
        List<AeroPanelBlockEntity> panels = new ArrayList<>();
        for (int z = 0; z < span; z++) {
            for (int x = 0; x < 2; x++) {
                panels.add(place(helper, base.offset(x, 0, z), UP));
            }
        }
        WingPanels.Snapshot s = base.getY() > 6 ? WingPanels.gather(helper.getLevel(), helper.absolutePos(base)) : WingDiagramGameTests.gatherHere(helper, base); // high up there is no one else's
        WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(flaps), new Angles(0, 300, 300));
        assertTrue(helper, plan.refusal() == null, "refused: " + plan.refusal());
        assertTrue(helper, WingHinges.set(helper.getLevel(), s, helper.absolutePos(base), plan, q -> true).refused().isEmpty(), "not set");
        return panels;
    }

    /** Runs something while a player may change only what lies in a square of {@code size} blocks around {@code middle}. */
    private static <T> T within(ServerLevel level, Vec3 middle, double size, Supplier<T> what) {
        var border = level.getWorldBorder();
        double x = border.getCenterX(), z = border.getCenterZ(), was = border.getSize();
        try {
            border.setCenter(middle.x, middle.z);
            border.setSize(size);
            return what.get();
        } finally {
            border.setCenter(x, z);
            border.setSize(was);
        }
    }

    private static boolean shows(BlockState state, ServerLevel level, BlockPos pos, AABB box) {
        return state.getShape(level, pos).toAabbs().stream().anyMatch(b -> b.contains(box.getCenter()));
    }

    static int dropped(ServerLevel level, BlockPos around, Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(around).inflate(4)).stream().map(ItemEntity::getItem).filter(i -> i.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    // ---- hooks and servos on a face ----------------------------------------------------------------------------------

    /** On every face, where it was clicked; what doesn't fit stays in the hand; each way of taking off gives back what was there, once. */
    @GameTest(template = FIELD)
    public static void partsGoOnWhereAFaceIsClicked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Item hook = AerospaceRegistry.WIRE_HOOK.get(), servo = AerospaceRegistry.SERVO.get();
        for (Direction face : Direction.values()) {
            BlockPos stone = helper.absolutePos(new BlockPos(3 + 6 * (face.ordinal() % 3), 2, 5 + 10 * (face.ordinal() / 3))), on = stone.relative(face);
            level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
            Clicker player = new Clicker(level, stone.above(4)).holds(hook, 20);
            Direction.Axis a = face.getAxis() == Direction.Axis.X ? Direction.Axis.Y : Direction.Axis.X, b = face.getAxis() == Direction.Axis.Z ? Direction.Axis.Y : Direction.Axis.Z;
            // a place on the face, its tiles 0 to 3 along each of its two axes
            Function<double[], Vec3> at = t -> Vec3.atCenterOf(stone).relative(face, 0.5).relative(Direction.fromAxisAndDirection(a, Direction.AxisDirection.POSITIVE), t[0] / 4 - 0.375)
                    .relative(Direction.fromAxisAndDirection(b, Direction.AxisDirection.POSITIVE), t[1] / 4 - 0.375);
            Vec3 low = Vec3.atLowerCornerOf(face.getNormal()).scale(1 / 16.0), high = low.scale(3);
            Vec3 first = at.apply(new double[] {0, 3}), second = at.apply(new double[] {1.4, 0.7});
            player.click(stone, face, first, false);
            FittingsBlockEntity f = (FittingsBlockEntity) level.getBlockEntity(on);
            assertTrue(helper, f != null && player.left() == 19, face + ": the first hook isn't on: " + level.getBlockState(on));
            int one = FittingsBlockEntity.tileAt(f.axes(), first.add(low).subtract(Vec3.atLowerCornerOf(on)));
            assertTrue(helper, shows(level.getBlockState(on), level, on, f.box(one)), face + ": the first hook can't be aimed at");
            player.click(on, face, second.add(low), false);
            int two = FittingsBlockEntity.tileAt(f.axes(), second.add(low).subtract(Vec3.atLowerCornerOf(on)));
            assertTrue(helper, player.left() == 18 && f.isHook(one) && f.isHook(two) && one != two, face + ": on " + one + " and " + two);
            assertTrue(helper, shows(level.getBlockState(on), level, on, f.box(two)), face + ": the second hook can't be aimed at");
            for (Vec3 clicked : List.of(first, second)) {
                assertTrue(helper, f.box(clicked == first ? one : two).move(on).inflate(1e-6).contains(clicked), face + ": " + f.box(two) + " isn't where it was clicked, " + clicked);
            }
            assertTrue(helper, player.click(on, face, first.add(high), false).endsWith("no_room") && player.left() == 18, face + ": two on one tile, " + player.told);
            Direction side = Direction.fromAxisAndDirection(a, Direction.AxisDirection.POSITIVE);
            player.click(on, side, first.add(low.scale(2)).relative(side, 0.125), false); // on the first one's side: beside it
            int beside = FittingsBlockEntity.tileAt(f.axes(), at.apply(new double[] {1, 3}).add(low).subtract(Vec3.atLowerCornerOf(on)));
            assertTrue(helper, player.left() == 17 && f.isHook(beside), face + ": none beside it");
            player.click(on, side.getOpposite(), first.add(low.scale(2)).relative(side, -0.125), false);
            assertTrue(helper, player.left() == 17 && player.told.endsWith("no_room"), face + ": off the face");

            player.holds(servo, 5).click(on, face, at.apply(new double[] {2.5, 2.5}).add(low), false);
            Direction points = FittingsBlockEntity.direction(f.axes(), f.turn(FittingsBlockEntity.Device.SERVO));
            assertTrue(helper, player.left() == 4 && points == (face.getAxis() == Direction.Axis.Y ? Direction.WEST : Direction.UP), face + ": the servo points " + points);
            assertTrue(helper, player.click(on, face, at.apply(new double[] {3, 0}).add(low), false).endsWith("fittings.one") && player.left() == 4, face + ": " + player.told);
            player.setGameMode(GameType.ADVENTURE);
            player.holds(hook, 5).click(on, face, at.apply(new double[] {3, 0}).add(low), false);
            assertTrue(helper, player.left() == 5 && f.parts().stream().mapToInt(ItemStack::getCount).sum() == 4, face + ": put on in adventure mode");
            player.setGameMode(GameType.SURVIVAL);
            BlockState state = level.getBlockState(on);
            for (Direction d : Direction.values()) {
                assertTrue(helper, state.canRedstoneConnectTo(level, on, d) == (d.getAxis() == f.red().getAxis()), face + ": dust from " + d);
                assertTrue(helper, BlockMovementChecks.isBlockAttachedTowards(state, level, on, d) == (d == face.getOpposite()), face + ": it goes along with what is " + d);
            }
            // set down after its wall; washed off by no water; a mass and a place of its own on a craft
            assertTrue(helper, BlockMovementChecks.isBrittle(state) && state.isSolid() && !state.getCollisionShape(level, on).isEmpty(), face + ": moved, in water or on a craft it is lost");
            assertTrue(helper, f.red().getAxis() != points.getAxis() && f.red().getAxis() != face.getAxis(), face + ": red to " + f.red());

            // taken off: by a wrench, by a blow, with the wall
            player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
            Spot pull = new Spot(on, Wires.SERVO);
            player.click(pull);
            Direction turned = FittingsBlockEntity.direction(f.axes(), f.turn(FittingsBlockEntity.Device.SERVO));
            assertTrue(helper, turned != points && f.first(FittingsBlockEntity.Device.SERVO) >= 0, face + ": the wrench doesn't turn it");
            player.click(new Spot(on, two)); // a wrench on a hook does nothing
            assertTrue(helper, FittingsBlockEntity.direction(f.axes(), f.turn(FittingsBlockEntity.Device.SERVO)) == turned && f.isHook(two), face + ": a wrench on a hook turned the servo");
            Consumer<BlockEvent.BreakEvent> no = e -> e.setCanceled(e.isCanceled() || e.getPlayer() == player);
            NeoForge.EVENT_BUS.addListener(BlockEvent.BreakEvent.class, no);
            player.click(on, face, f.box(Wires.SERVO).move(on).getCenter().add(low), true);
            NeoForge.EVENT_BUS.unregister(no);
            assertTrue(helper, f.first(FittingsBlockEntity.Device.SERVO) >= 0 && player.has(servo) == 0, face + ": taken off where another mod forbids it");
            player.click(on, face, f.box(Wires.SERVO).move(on).getCenter().add(low), true);
            assertTrue(helper, f.first(FittingsBlockEntity.Device.SERVO) < 0 && player.has(servo) == 1 && f.isHook(one), face + ": the servo is still on");
            player.click(on, face, at.apply(new double[] {2.5, 2.5}).add(low), true);
            assertTrue(helper, player.has(servo) == 1 && player.has(hook) == 0 && f.isHook(one) && f.isHook(two), face + ": something came off where there is nothing");
            Vec3 stands = first.relative(face, 1.5);
            player.moveTo(stands.x, stands.y - player.getEyeHeight(), stands.z);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, first.add(high));
            player.gameMode.destroyBlock(on);
            assertTrue(helper, !f.isHook(one) && f.isHook(two) && f.isHook(beside) && dropped(level, on, hook) == 1, face + ": a blow took " + dropped(level, on, hook));
            player.lookAt(EntityAnchorArgument.Anchor.EYES, at.apply(new double[] {3, 3}));
            player.gameMode.destroyBlock(on);
            assertTrue(helper, level.getBlockEntity(on) == f && dropped(level, on, hook) == 1, face + ": a blow on the bare plate took something");
            player.lookAt(EntityAnchorArgument.Anchor.EYES, stands.relative(face, 5)); // the server's view of it can be another than the player's
            player.gameMode.destroyBlock(on);
            assertTrue(helper, level.getBlockEntity(on) == f && f.isHook(two) && f.isHook(beside) && dropped(level, on, hook) == 1, face + ": a blow that missed took something");
            f.add(FittingsBlockEntity.Device.SERVO, two < 8 ? 15 : 3, 0);
            level.removeBlock(stone, false);
            assertTrue(helper, level.getBlockState(on).isAir() && dropped(level, on, hook) == 3 && dropped(level, on, servo) == (f.first(FittingsBlockEntity.Device.SERVO) < 0 ? 0 : 1), face + ": without its wall " + level.getBlockState(on) + ", hooks " + dropped(level, on, hook));

            // the last part goes with the block; a creative player keeps what they have
            level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
            player.setGameMode(GameType.CREATIVE);
            player.holds(hook, 1).click(stone, face, first, false);
            assertTrue(helper, player.left() == 1 && level.getBlockEntity(on) instanceof FittingsBlockEntity, face + ": in creative");
            player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
            player.click(on, face, first.add(high), true);
            assertTrue(helper, level.getBlockState(on).isAir() && player.has(hook) == 0 && dropped(level, on, hook) == 3, face + ": the last one leaves " + level.getBlockState(on));
            player.moveTo(stands.x, stands.y - player.getEyeHeight(), stands.z);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, first.add(high));
            for (GameType mode : List.of(GameType.CREATIVE, GameType.SURVIVAL)) {
                int before = dropped(level, on, hook), drops = mode == GameType.SURVIVAL ? 1 : 0;
                fittings(level, on, face).addHook(one = FittingsBlockEntity.tileAt(fittings(level, on, face).axes(), first.add(low).subtract(Vec3.atLowerCornerOf(on))));
                fittings(level, on, face).addHook(15 - one);
                player.setGameMode(mode);
                player.gameMode.destroyBlock(on);
                assertTrue(helper, fittings(level, on, face).parts().getFirst().getCount() == 1 && dropped(level, on, hook) == before + drops, face + ": one of two in " + mode);
                fittings(level, on, face).take(15 - one);
                fittings(level, on, face).addHook(one);
                player.gameMode.destroyBlock(on);
                assertTrue(helper, level.getBlockState(on).isAir() && dropped(level, on, hook) == before + 2 * drops, face + ": the last one in " + mode + " leaves " + level.getBlockState(on));
            }
            // beside the last one nothing; where the server sees no part of the block hit, the last one after all
            fittings(level, on, face).addHook(one);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, fittings(level, on, face).box(15 - one).move(on).getCenter());
            player.gameMode.destroyBlock(on);
            assertTrue(helper, level.getBlockState(on).is(AerospaceRegistry.FITTINGS) && fittings(level, on, face).isHook(one), face + ": a blow beside the last one took it");
            player.lookAt(EntityAnchorArgument.Anchor.EYES, stands.relative(face, 5));
            player.gameMode.destroyBlock(on);
            assertTrue(helper, level.getBlockState(on).isAir(), face + ": the last one stays on a blow the server doesn't see");
            // a machine takes it whole, wherever it hits
            int before = dropped(level, on, hook);
            fittings(level, on, face).addHook(0);
            fittings(level, on, face).addHook(15);
            FakePlayer machine = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "aerospace_machine"));
            machine.moveTo(stands.x, stands.y - machine.getEyeHeight(), stands.z);
            machine.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(stone).relative(face, 0.5));
            machine.gameMode.destroyBlock(on);
            assertTrue(helper, level.getBlockState(on).isAir() && dropped(level, on, hook) == before + 2, face + ": a machine leaves " + level.getBlockState(on));
        }
        helper.succeed();
    }

    /** However the block is turned or mirrored, its parts are where the world's turn puts them, and the servo's red side faces the mirrored way. */
    @GameTest(template = "empty")
    public static void partsTurnWithTheirBlock(GameTestHelper helper) {
        for (Direction face : Direction.values()) {
            for (int roll = 0; roll < 4; roll++) {
                for (boolean mirrored : new boolean[] {false, true}) {
                    BlockState state = AerospaceRegistry.FITTINGS.get().defaultBlockState().setValue(AeroPanelBlock.FACING, face).setValue(AeroPanelBlock.ROLL, roll).setValue(AeroPanelBlock.MIRRORED, mirrored);
                    FittingsBlockEntity was = new FittingsBlockEntity(BlockPos.ZERO, state);
                    was.addHook(1);
                    was.addHook(14);
                    assertTrue(helper, was.add(FittingsBlockEntity.Device.SERVO, 8, 3) && !was.add(FittingsBlockEntity.Device.SERVO, 2, 0) && !was.addHook(8), "what fits");
                    for (Rotation rotation : Rotation.values()) {
                        for (Mirror mirror : Mirror.values()) {
                            BlockState turned = state.mirror(mirror).rotate(helper.getLevel(), BlockPos.ZERO, rotation);
                            FittingsBlockEntity now = new FittingsBlockEntity(BlockPos.ZERO, turned);
                            now.loadWithComponents(was.saveWithoutMetadata(helper.getLevel().registryAccess()), helper.getLevel().registryAccess());
                            for (int part : new int[] {1, 14, Wires.SERVO}) {
                                AABB from = was.box(part), box = now.box(part);
                                Vec3 a = StructureTemplate.transform(new Vec3(from.minX, from.minY, from.minZ), mirror, rotation, BlockPos.ZERO), b = StructureTemplate.transform(new Vec3(from.maxX, from.maxY, from.maxZ), mirror, rotation, BlockPos.ZERO);
                                assertTrue(helper, new AABB(a, b).getCenter().distanceTo(box.getCenter()) < 1e-6 && Math.abs(new AABB(a, b).getXsize() - box.getXsize()) < 1e-6, face + " " + roll + " " + mirrored + " " + rotation + " " + mirror + ": part " + part + " at " + box);
                            }
                            assertTrue(helper, now.red() == rotation.rotate(mirror.mirror(was.red())), face + " " + rotation + " " + mirror + ": red to " + now.red());
                        }
                    }
                }
            }
        }
        helper.succeed();
    }

    /** A servo turns to the next way it has room, about its first tile; one that can't be there isn't read. */
    @GameTest(template = "empty")
    public static void aServoTurnsWhereItFits(GameTestHelper helper) {
        FittingsBlockEntity f = new FittingsBlockEntity(BlockPos.ZERO, AerospaceRegistry.FITTINGS.get().defaultBlockState());
        f.add(FittingsBlockEntity.Device.SERVO, 5, 0);
        f.addHook(FittingsBlockEntity.step(5, 1));
        assertTrue(helper, f.turnOn(FittingsBlockEntity.Device.SERVO) && f.first(FittingsBlockEntity.Device.SERVO) == 5 && f.turn(FittingsBlockEntity.Device.SERVO) == 2, "it turned to " + f.turn(FittingsBlockEntity.Device.SERVO) + ", over a hook");
        f.addHook(FittingsBlockEntity.step(5, 3));
        f.addHook(FittingsBlockEntity.step(5, 0));
        assertTrue(helper, !f.turnOn(FittingsBlockEntity.Device.SERVO) && f.turn(FittingsBlockEntity.Device.SERVO) == 2, "it turned where there is no room, to " + f.turn(FittingsBlockEntity.Device.SERVO));
        CompoundTag tag = f.saveWithoutMetadata(helper.getLevel().registryAccess());
        for (int servo : new int[] {5 | 1 << 4, 3, 5 | 4 << 4, -7, 1 << 20}) { // over a hook, off the face, turned five times, nonsense
            tag.putInt("Servo", servo);
            FittingsBlockEntity read = new FittingsBlockEntity(BlockPos.ZERO, f.getBlockState());
            read.loadWithComponents(tag, helper.getLevel().registryAccess());
            assertTrue(helper, read.first(FittingsBlockEntity.Device.SERVO) < 0 && read.parts().size() == 1, "read as a servo: " + servo);
        }
        helper.succeed();
    }

    /** Red less blue; nothing over, under, before or behind it counts, but the clients are told of it. */
    @GameTest(template = FIELD)
    public static void aServoReadsItsTwoSides(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (Direction face : List.of(Direction.UP, Direction.NORTH)) {
            BlockPos stone = helper.absolutePos(new BlockPos(6, 3, face == Direction.UP ? 6 : 14)), at = stone.relative(face);
            level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(at, AerospaceRegistry.FITTINGS.get().defaultBlockState().setValue(AeroPanelBlock.FACING, face));
            FittingsBlockEntity f = (FittingsBlockEntity) level.getBlockEntity(at);
            BlockPos dust = at.relative(Direction.NORTH);
            if (face == Direction.UP) {
                level.setBlockAndUpdate(dust.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(dust, Blocks.REDSTONE_WIRE.defaultBlockState());
                assertTrue(helper, level.getBlockState(dust).getValue(RedStoneWireBlock.SOUTH) == RedstoneSide.NONE, "dust runs to a bare plate");
            }
            // a lever behind the wall: no signal it could be meant to read
            level.setBlockAndUpdate(stone.relative(face.getOpposite()), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, face == Direction.UP ? AttachFace.CEILING : AttachFace.WALL)
                    .setValue(LeverBlock.FACING, Direction.SOUTH).setValue(LeverBlock.POWERED, true));
            assertTrue(helper, level.getSignal(stone, face.getOpposite()) == 15, face + ": the wall has no signal");
            f.add(FittingsBlockEntity.Device.SERVO, 5, FittingsBlockEntity.turnOf(f.axes(), face == Direction.UP ? Direction.WEST : Direction.UP));
            assertTrue(helper, f.red() == (face == Direction.UP ? Direction.NORTH : Direction.WEST), face + ": seen from above and along its arm red is on the right, not " + f.red());
            assertTrue(helper, face != Direction.UP || level.getBlockState(dust).getValue(RedStoneWireBlock.SOUTH) == RedstoneSide.SIDE, "dust doesn't run to the servo");
            for (int[] c : new int[][] {{0, 0, 0}, {15, 0, 15}, {0, 15, -15}, {15, 15, 0}, {9, 3, 6}, {2, 14, -12}}) {
                WingFlapGameTests.power(level, at, c[0], c[1]);
                assertTrue(helper, f.pull() == c[2], face + ": " + c[0] + " into red and " + c[1] + " into blue pull " + f.pull());
            }
            helper.runAfterDelay(2, () -> {
                int told = f.getUpdateTag(level.registryAccess()).getInt("Signals");
                assertTrue(helper, told == 2 + 16 * 14, face + ": the clients know " + told);
                for (Direction d : Direction.values()) {
                    if (d.getAxis() != f.red().getAxis() && d != face.getOpposite()) {
                        level.setBlockAndUpdate(at.relative(d), Blocks.REDSTONE_BLOCK.defaultBlockState());
                    }
                }
                assertTrue(helper, f.pull() == -12, face + ": it reads what is around it, " + f.pull());
            });
            helper.runAfterDelay(5, () -> {
                int told = f.getUpdateTag(level.registryAccess()).getInt("Signals");
                assertTrue(helper, told == 256 + 2 + 16 * 14, face + ": the clients aren't told of what isn't read, " + told);
            });
        }
        helper.runAfterDelay(6, helper::succeed);
    }

    /** As the world ticks it, but at once. */
    static void ticks(FittingsBlockEntity f, int ticks) {
        Level level = f.getLevel();
        BlockEntityTicker<FittingsBlockEntity> ticker = f.getBlockState().getTicker(level, AerospaceRegistry.FITTINGS_ENTITY.get());
        for (int i = 0; i < ticks; i++) {
            ticker.tick(level, f.getBlockPos(), f.getBlockState(), f);
        }
    }

    /** Makes a servo hold so many steps to its red side. */
    static void hold(FittingsBlockEntity f, double steps) {
        f.setHolding(true);
        CompoundTag tag = f.saveWithoutMetadata(f.getLevel().registryAccess());
        tag.putInt("Held", (int) Math.round(300 * steps));
        f.loadWithComponents(tag, f.getLevel().registryAccess());
    }

    /** A step a second at a full signal, slower at a weaker one, no further than fifteen; it stays where it is, also saved, and is forgotten with the servo. */
    @GameTest(template = FIELD)
    public static void aServoHolds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(6, 3, 6));
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
        WingFlapGameTests.power(level, at, 0, 0);
        FittingsBlockEntity f = fittings(level, at);
        assertTrue(helper, !f.isHolding() && f.held() == 0, "a new one holds");
        f.setHolding(true);
        assertTrue(helper, f.isHolding() && f.pull() == 0, "it begins at " + f.pull());
        record Case(int red, int blue, int ticks, double pull) {}
        for (Case k : List.of(new Case(15, 0, 20, 1), new Case(0, 0, 100, 1), new Case(5, 0, 30, 1.5), new Case(0, 15, 60, -1.5), new Case(9, 9, 100, -1.5), new Case(1, 0, 1, -1.5 + 1 / 300.0),
                new Case(15, 3, 500, 15), new Case(0, 15, 1, 14.95), new Case(0, 15, 700, -15), new Case(12, 0, 25, -14))) {
            WingFlapGameTests.power(level, at, k.red, k.blue);
            ticks(f, k.ticks);
            assertTrue(helper, Math.abs(f.pull() - k.pull) < 1e-9 && f.held() == f.pull(), k + ": " + f.pull());
        }
        level.getChunkAt(at).setUnsaved(false);
        ticks(f, 1);
        assertTrue(helper, level.getChunkAt(at).isUnsaved(), "a servo that moves isn't saved");
        hold(f, -14);
        CompoundTag tag = f.getUpdateTag(level.registryAccess()), printed = new CompoundTag();
        f.writeSafe(printed, level.registryAccess());
        for (CompoundTag t : List.of(tag, printed)) {
            FittingsBlockEntity copy = new FittingsBlockEntity(at, f.getBlockState());
            copy.loadWithComponents(t, level.registryAccess());
            assertTrue(helper, copy.isHolding() && copy.held() == -14, "saved: " + copy.held() + " of " + t);
        }
        for (int held : new int[] {99999, Integer.MIN_VALUE}) {
            tag.putInt("Held", held);
            FittingsBlockEntity copy = new FittingsBlockEntity(at, f.getBlockState());
            copy.loadWithComponents(tag, level.registryAccess());
            assertTrue(helper, copy.held() == (held > 0 ? 15 : -15), held + " is read as " + copy.held());
        }
        tag.remove("Servo");
        FittingsBlockEntity bare = new FittingsBlockEntity(at, f.getBlockState());
        bare.loadWithComponents(tag, level.registryAccess());
        assertTrue(helper, !bare.isHolding(), "no servo holds");
        assertTrue(helper, f.turnOn(FittingsBlockEntity.Device.SERVO) && f.held() == -14, "turned by a wrench it stands at " + f.held());
        f.take(f.first(FittingsBlockEntity.Device.SERVO));
        assertTrue(helper, f.add(FittingsBlockEntity.Device.SERVO, 5, 0) && !f.isHolding() && f.held() == 0, "another servo holds what the last one did");
        // left to the world's own ticks
        WingFlapGameTests.power(level, at, 0, 0);
        f.setHolding(true);
        WingFlapGameTests.power(level, at, 15, 0);
        helper.runAfterDelay(10, () -> {
            double pull = f.pull();
            assertTrue(helper, pull >= 0.4 && pull <= 0.6, "after 10 ticks: " + pull);
            helper.succeed();
        });
    }

    /** The client counts on by itself from what it was told, as the server does, and stops where it does; the arm and the goggles show it. */
    @GameTest(template = FIELD)
    public static void theClientCountsWithTheServer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(6, 3, 6));
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
        WingFlapGameTests.power(level, at, 0, 0);
        FittingsBlockEntity f = fittings(level, at), copy = new FittingsBlockEntity(at, f.getBlockState());
        f.setHolding(true);
        WingFlapGameTests.power(level, at, 2, 13);
        ticks(f, 1);
        copy.loadWithComponents(f.getUpdateTag(level.registryAccess()), level.registryAccess());
        for (int i = 0; i < 450; i++) {
            assertTrue(helper, copy.held() == f.held(), "after " + i + " ticks the client has " + copy.held() + ", the server " + f.held());
            ticks(f, 1);
            copy.clientTick();
        }
        assertTrue(helper, f.held() == -15 && copy.held() == -15, "at the stop: " + f.held() + ", " + copy.held());
        List<Component> tip = new ArrayList<>();
        copy.addToGoggleTooltip(tip, false);
        String shown = tip.toString();
        assertTrue(helper, copy.arm(1) == -1 && List.of("servo.goggles.holding", "servo.goggles.blue", "15.0").stream().allMatch(shown::contains), "shown: arm " + copy.arm(1) + ", " + shown);
        helper.succeed();
    }

    /** An empty hand's click, on the servo only; either way it begins in the middle, whatever signal is on. */
    @GameTest(template = FIELD)
    public static void aClickLetsAServoHold(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(6, 3, 6));
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
        WingFlapGameTests.power(level, at, 0, 9);
        FittingsBlockEntity f = fittings(level, at);
        Spot servo = new Spot(at, Wires.SERVO), hook = hook(level, at, 0);
        Clicker player = new Clicker(level, at.above(2));
        assertTrue(helper, player.click(servo).equals("servo.holding") && f.isHolding() && f.pull() == 0, "a click: " + player.told + ", pulls " + f.pull());
        WingFlapGameTests.power(level, at, 0, 0);
        hold(f, -3.52);
        assertTrue(helper, player.click(hook).isEmpty() && f.isHolding(), "a click on a hook: " + player.told);
        AABB free = f.box(15).move(at);
        player.click(at, Direction.UP, new Vec3(free.getCenter().x, at.getY() + 1 / 16.0, free.getCenter().z), false);
        assertTrue(helper, f.isHolding(), "a click beside it");
        player.holds(Items.REDSTONE, 1).click(servo);
        assertTrue(helper, f.isHolding() && player.told.isEmpty(), "with something in hand: " + player.told);
        player.holds(Items.AIR, 0).setItemInHand(InteractionHand.OFF_HAND, new ItemStack(AerospaceRegistry.CONTROL_WIRE.get()));
        player.both(at, f.box(Wires.SERVO).move(at).getCenter().add(0, 0.09, 0));
        assertTrue(helper, f.isHolding() && player.told.endsWith("started"), "a wire in the other hand: " + player.told);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(AerospaceRegistry.WIRE_HOOK.get()));
        player.both(at, f.box(Wires.SERVO).move(at).getCenter().add(0, 0.09, 0));
        assertTrue(helper, f.isHolding() && player.told.endsWith("no_room"), "a hook in the other hand: " + player.told);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK)); // a wrench here
        Direction red = f.red();
        player.both(at, f.box(Wires.SERVO).move(at).getCenter().add(0, 0.09, 0));
        assertTrue(helper, f.isHolding() && f.held() == -3.52 && f.red() != red, "a wrench in the other hand: " + player.told + ", held " + f.held() + ", red " + f.red());
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        player.getAbilities().mayBuild = false;
        assertTrue(helper, player.click(servo).isEmpty() && f.isHolding(), "one who may not build: " + player.told);
        player.getAbilities().mayBuild = true;
        assertTrue(helper, player.click(servo).equals("servo.centering.blue") && player.with[0].equals("3.5") && !f.isHolding() && f.pull() == 0, "a second click: " + player.told + ", pulls " + f.pull());
        assertTrue(helper, player.click(servo).equals("servo.holding") && player.click(servo).equals("servo.centering"), "from the middle: " + player.told);
        hold(f, 0.5);
        assertTrue(helper, player.click(servo).equals("servo.centering.red"), "from the red side: " + player.told);
        helper.succeed();
    }

    // ---- laying wires -------------------------------------------------------------------------------------------------

    @GameTest(template = FIELD)
    public static void aWireIsLaidFromPartToPart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(8, 2, 4), on = helper.absolutePos(base);
        wing(helper, base, 9, new Box(p(1, 0, 0), p(1, 0, 2)), new Box(p(1, 0, 4), p(1, 0, 6)));
        for (BlockPos q : BlockPos.betweenClosed(on.offset(-5, -1, 0), on.offset(-2, -1, 8))) {
            level.setBlock(q, Blocks.STONE.defaultBlockState(), 2);
        }
        Spot servo = servo(level, on.offset(-4, 0, 1)), other = servo(level, on.offset(-4, 0, 5)), a = hook(level, on.offset(-3, 0, 2), 3), b = hook(level, on.offset(-3, 0, 2), 9), c = hook(level, on.offset(-2, 0, 3), 0);
        BlockPos left = on.offset(1, 0, 1), right = on.offset(1, 0, 5);
        Clicker player = new Clicker(level, on.above(3));
        Item wire = AerospaceRegistry.CONTROL_WIRE.get(), bearing = AerospaceRegistry.WIRE_BEARING.get();
        Function<ItemStack, @Nullable List<Spot>> laid = s -> s.has(AerospaceRegistry.LAYING) ? s.get(AerospaceRegistry.LAYING).spots() : null;

        // the bearing: on a flap, one to a flap
        player.holds(bearing, 5);
        assertTrue(helper, player.click(new Spot(on.offset(0, 0, 1), Wires.NONE)).endsWith("bearing.no_flap") && player.left() == 5, "on no flap: " + player.told);
        assertTrue(helper, player.click(new Spot(left, Wires.NONE)).endsWith("bearing.done") && player.left() == 4 && panel(level, left).hasBearing(), "on a flap: " + player.told);
        assertTrue(helper, player.click(new Spot(left.north(), Wires.NONE)).endsWith("bearing.has_one") && player.left() == 4, "a second one: " + player.told);
        level.removeBlock(right.south(), false);
        assertTrue(helper, player.click(new Spot(right, Wires.NONE)).endsWith("bearing.not_whole") && player.left() == 4, "on half a flap: " + player.told);
        wing(helper, base, 9, new Box(p(1, 0, 0), p(1, 0, 2)), new Box(p(1, 0, 4), p(1, 0, 6)));
        panel(level, left).setBearing();

        // where it starts and what it takes hold of
        player.holds(wire, 8);
        assertTrue(helper, player.click(a.pos(), Direction.EAST, fittings(level, a.pos()).box(a.part()).move(a.pos()).getCenter().relative(Direction.EAST, 0.125), false).endsWith("start_at_an_end"), "on a hook's side: " + player.told);
        assertTrue(helper, player.click(a).endsWith("start_at_an_end") && laid.apply(player.getMainHandItem()) == null, "from a hook: " + player.told);
        assertTrue(helper, player.click(new Spot(right, Wires.NONE)).endsWith("no_bearing"), "on a flap without a bearing: " + player.told);
        assertTrue(helper, player.click(new Spot(on.offset(0, 0, 1), Wires.NONE)).endsWith("bearing.no_flap"), "beside the flap: " + player.told);
        assertTrue(helper, player.click(a.pos(), Direction.UP, Vec3.atCenterOf(a.pos()).add(0.4, -0.43, 0.4), false).endsWith("nothing_there"), "on the bare plate: " + player.told);
        assertTrue(helper, player.click(servo).endsWith("wire.started") && player.click(a).endsWith("over_hook") && player.click(b).endsWith("over_hook"), "over hooks: " + player.told);
        assertTrue(helper, player.click(b).isEmpty() && player.click(servo).isEmpty() && player.click(other).endsWith("two_sources"), "the same again, a second servo: " + player.told);
        assertTrue(helper, List.of(servo, a, b).equals(laid.apply(player.getMainHandItem())), "in hand: " + laid.apply(player.getMainHandItem()));
        assertTrue(helper, player.click(a.pos(), Direction.UP, Vec3.atCenterOf(a.pos()), true).endsWith("taken_back") && List.of(servo, a).equals(laid.apply(player.getMainHandItem())), "taken back: " + player.told);
        assertTrue(helper, player.click(c).endsWith("over_hook"), player.told);
        assertTrue(helper, player.click(new Spot(left.south(), Wires.NONE)).endsWith("wire.done") && player.left() == 7 && laid.apply(player.getMainHandItem()) == null, "at the flap: " + player.told);
        AeroPanelBlockEntity keeper = panel(level, left);
        Wire w = keeper.wires().getFirst();
        assertTrue(helper, keeper.wires().size() == 1 && Wires.spots(keeper, w).equals(List.of(new Spot(left, Wires.BEARING), c, a, servo)), "kept as " + Wires.spots(keeper, w));
        assertTrue(helper, !Wires.isCrossed(level, keeper, w) && !w.away() && !w.hidden() && !Wires.isCut(level, keeper, w), "it is " + w); // red pulls the edge up

        // laid again, from either end: crossed, uncrossed, for nothing
        player.click(servo);
        assertTrue(helper, player.click(new Spot(left, Wires.NONE)).endsWith("wire.crossed") && player.left() == 7 && Wires.isCrossed(level, keeper, keeper.wires().getFirst()), "again: " + player.told);
        player.click(new Spot(left, Wires.NONE));
        player.click(b);
        assertTrue(helper, player.click(servo).endsWith("wire.uncrossed") && player.left() == 7 && keeper.wires().equals(List.of(w)), "and back: " + player.told + " " + keeper.wires());

        // from flap to flap, kept by the first
        panel(level, right).setBearing();
        panel(level, right.north()).setBearing(); // two on a flap, as a schematic or a joined flap can bring: the nearest one, and one flap still
        player.click(new Spot(right, Wires.NONE));
        assertTrue(helper, player.click(new Spot(right.north(), Wires.NONE)).endsWith("same_flap"), "to itself: " + player.told);
        assertTrue(helper, player.click(new Spot(left, Wires.NONE)).endsWith("wire.done") && player.left() == 6, "between flaps: " + player.told);
        assertTrue(helper, panel(level, right).wires().size() == 1 && keeper.wires().size() == 1 && panel(level, right).fromHere(panel(level, right).wires().getFirst().end()).equals(new Spot(left, Wires.BEARING)) && panel(level, right).wires().getFirst().away(), "kept by the first, both away together");
        player.click(new Spot(left, Wires.NONE));
        assertTrue(helper, player.click(new Spot(right, Wires.NONE)).endsWith("wire.crossed") && player.left() == 6 && keeper.wires().size() == 1 && Wires.isCrossed(level, panel(level, right), panel(level, right).wires().getFirst()), "crossed from the other end: " + player.told);

        // something it hung on is gone: it starts anew
        player.click(other);
        player.click(a);
        fittings(level, a.pos()).take(a.part());
        assertTrue(helper, player.click(b).endsWith("not_from_there") && laid.apply(player.getMainHandItem()).size() == 2, "on to a hook after one broke: " + player.told);
        assertTrue(helper, player.click(servo).endsWith("wire.started_anew") && List.of(servo).equals(laid.apply(player.getMainHandItem())), "after its hook broke: " + player.told);
        player.getMainHandItem().set(AerospaceRegistry.LAYING, new Wires.Laying(Level.NETHER, List.of(servo)));
        assertTrue(helper, player.click(b).endsWith("not_from_there"), "begun in another dimension: " + player.told);
        player.getMainHandItem().set(AerospaceRegistry.LAYING, new Wires.Laying(level.dimension(), List.of(servo)));
        assertTrue(helper, player.click(on, Direction.UP, Vec3.atCenterOf(on), true).endsWith("forgotten") && laid.apply(player.getMainHandItem()) == null, "forgotten: " + player.told);
        assertTrue(helper, Wires.isCut(level, keeper, w), "without its hook the wire isn't cut");
        fittings(level, a.pos()).addHook(a.part());
        assertTrue(helper, !Wires.isCut(level, keeper, w), "with it again it is");

        // no more than eight
        List<Wire> eight = new ArrayList<>(keeper.wires());
        for (int k = 0; k < 7; k++) {
            eight.add(new Wire(new Spot(p(-9, k, 0), Wires.SERVO), List.of(), false, false, false));
        }
        keeper.setWires(eight);
        player.click(other);
        assertTrue(helper, player.click(new Spot(left, Wires.NONE)).endsWith("wire.full") && player.left() == 6 && keeper.wires().size() == 8, "a ninth: " + player.told);
        // a player who can't build, in an adventure
        player.setGameMode(GameType.ADVENTURE);
        assertTrue(helper, player.click(servo).isEmpty(), "a wire in adventure mode: " + player.told);
        player.holds(bearing, 1).click(new Spot(right, Wires.NONE));
        assertTrue(helper, player.left() == 1 && player.told.isEmpty(), "in adventure mode: " + player.told);
        helper.succeed();
    }

    /** Laid again a cut wire takes the new way and pulls as before, for nothing; a whole one is crossed, whichever bearings of the two flaps are clicked. */
    @GameTest(template = FIELD)
    public static void aWireIsLaidAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(8, 2, 4), on = helper.absolutePos(base);
        Box one = new Box(p(1, 0, 0), p(1, 0, 2)), two = new Box(p(1, 0, 4), p(1, 0, 6)), three = new Box(p(1, 0, 8), p(1, 0, 10));
        List<AeroPanelBlockEntity> panels = wing(helper, base, 12, one, two, three);
        for (BlockPos q : BlockPos.betweenClosed(on.offset(-5, -1, 0), on.offset(-2, -1, 11))) {
            level.setBlock(q, Blocks.STONE.defaultBlockState(), 2);
        }
        Spot servo = servo(level, on.offset(-4, 0, 1)), other = servo(level, on.offset(-4, 0, 5)), a = hook(level, on.offset(-3, 0, 2), 3), b = hook(level, on.offset(-3, 0, 3), 9);
        AeroPanelBlockEntity left = panel(level, on.offset(1, 0, 1)), middle = panel(level, on.offset(1, 0, 5)), right = panel(level, on.offset(1, 0, 9));
        List.of(left, middle, right).forEach(AeroPanelBlockEntity::setBearing);
        Clicker player = new Clicker(level, on.above(3)).holds(AerospaceRegistry.CONTROL_WIRE.get(), 9);
        class Again {
            String lay(Spot... parts) {
                for (Spot part : parts) {
                    player.click(part);
                }
                return player.told.substring(player.told.lastIndexOf('.') + 1);
            }

            Spot at(int z) {
                return new Spot(on.offset(1, 0, z), Wires.NONE);
            }

            // the ways the servo pulls the flap that begins at z
            List<Integer> ways(int z) {
                return Wires.net(level, panels).getOrDefault(on.offset(1, 0, z), List.of()).stream().filter(q -> q.source().pos().equals(servo.pos())).map(Wires.Pull::way).toList();
            }

            void sets(Box flap, @Nullable Angles angles) {
                WingPanels.Snapshot s = WingDiagramGameTests.gatherHere(helper, base);
                WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(flap), angles);
                assertTrue(helper, plan.refusal() == null && WingHinges.set(level, s, on, plan, q -> true).refused().isEmpty(), "not set: " + plan.refusal());
            }
        }
        Again k = new Again();
        // its hook moved
        assertTrue(helper, k.lay(servo, a, k.at(1)).equals("done") && k.lay(servo, k.at(1)).equals("crossed") && player.left() == 8 && left.wires().getFirst().away(), "crossed: " + left.wires());
        fittings(level, a.pos()).take(a.part());
        assertTrue(helper, k.lay(servo, b, k.at(1)).equals("mended") && player.left() == 8 && left.wires().size() == 1, "over another hook: " + player.told + " " + left.wires());
        assertTrue(helper, Wires.spots(left, left.wires().getFirst()).equals(List.of(new Spot(left.getBlockPos(), Wires.BEARING), b, servo)) && left.wires().getFirst().away() && k.ways(0).equals(List.of(1)), "mended: " + left.wires());
        // between flaps, kept by the one now clicked first
        hook(level, a.pos(), a.part());
        assertTrue(helper, k.lay(k.at(5), a, k.at(1)).equals("done") && middle.wires().size() == 1, "from flap to flap: " + player.told);
        fittings(level, a.pos()).take(a.part());
        List<Wire> full = new ArrayList<>(left.wires());
        for (int i = 0; i < 7; i++) {
            full.add(new Wire(new Spot(p(-9, i, 0), Wires.SERVO), List.of(), false, false, false));
        }
        left.setWires(full);
        assertTrue(helper, k.lay(k.at(1), k.at(5)).equals("full") && middle.wires().size() == 1 && player.left() == 7, "to one that is full: " + player.told);
        left.setWires(full.subList(0, 7));
        k.lay(k.at(1));
        assertTrue(helper, k.lay(k.at(5)).equals("mended") && middle.wires().isEmpty() && left.wires().size() == 8 && player.left() == 7, "mended from the other end: " + player.told + " " + middle.wires());
        fittings(level, b.pos()).take(b.part());
        assertTrue(helper, k.lay(servo, k.at(1)).equals("mended") && left.wires().size() == 8 && k.ways(4).equals(List.of(1)), "a cut one of eight: " + player.told);
        left.setWires(List.of());

        // two flaps made one: both bearings go on, one with a plain wire and one with a crossed one. From here on it goes one way
        left.setWires(List.of(new Wire(left.toHere(servo), List.of(), true, false, false)));
        middle.setWires(List.of(new Wire(middle.toHere(servo), List.of(), false, false, false)));
        right.setWires(List.of(new Wire(right.toHere(new Spot(left.getBlockPos(), Wires.BEARING)), List.of(), true, false, false)));
        k.sets(new Box(p(1, 0, 0), p(1, 0, 6)), new Angles(0, 300, 300));
        assertTrue(helper, k.ways(0).equals(List.of(0)), "one against the other: " + k.ways(0));
        assertTrue(helper, k.lay(servo, k.at(5)).equals("uncrossed") && k.ways(0).equals(List.of(-1)) && player.left() == 7, "both one way: " + player.told + " " + k.ways(0));
        assertTrue(helper, k.lay(k.at(1), servo).equals("crossed") && k.ways(0).equals(List.of(1)), "and the other: " + player.told + " " + k.ways(0));
        assertTrue(helper, k.ways(8).equals(List.of(1)) && k.lay(k.at(5), k.at(9)).equals("crossed") && k.ways(8).equals(List.of(-1)) && middle.wires().size() == 1 && player.left() == 7, "a flap's wire to the other bearing: " + player.told + " " + k.ways(8));
        left.setWires(List.of(new Wire(left.toHere(other), List.of(), true, false, false)));
        middle.setWires(List.of());
        assertTrue(helper, within(level, Vec3.atLowerCornerOf(on).add(-1, 0, 9), 12, () -> k.lay(other, k.at(5))).equals("not_allowed") && left.wires().getFirst().away(), "where a part of it may not be changed: " + player.told);
        assertTrue(helper, k.lay(k.at(5)).equals("uncrossed") && !left.wires().getFirst().away() && player.left() == 7, "one wire on the other bearing: " + player.told);
        assertTrue(helper, within(level, Vec3.atLowerCornerOf(on).add(-1, 0, 9), 12, () -> k.lay(servo, k.at(9))).equals("not_allowed") && right.wires().size() == 1, "from a servo that may not be changed: " + player.told);
        // two of a flap's wires cut, one against the other: the one on the bearing clicked is mended, hidden as it was, and both go its way
        List<Wire> kept = left.wires();
        hook(level, a.pos(), a.part());
        left.setWires(List.of(new Wire(left.toHere(servo), List.of(left.toHere(a)), true, false, false)));
        middle.setWires(List.of(new Wire(middle.toHere(servo), List.of(middle.toHere(a)), false, true, false)));
        fittings(level, a.pos()).take(a.part());
        hook(level, b.pos(), b.part());
        assertTrue(helper, k.lay(servo, b, k.at(5)).equals("mended") && middle.wires().size() == 1 && middle.wires().getFirst().hidden() && left.wires().size() == 1 && player.left() == 7, "one of two cut ones: " + player.told + " " + left.wires() + " " + middle.wires());
        assertTrue(helper, k.ways(0).equals(List.of(-1)), "the mended one: " + k.ways(0));
        hook(level, a.pos(), a.part());
        assertTrue(helper, !left.wires().getFirst().away() && !Wires.isCut(level, left, left.wires().getFirst()) && k.ways(0).equals(List.of(-1)), "the other one whole again: " + left.wires() + " " + k.ways(0));
        List.of(a, b).forEach(q -> fittings(level, q.pos()).take(q.part()));
        left.setWires(kept);
        middle.setWires(List.of());

        // where nothing may be changed
        assertTrue(helper, within(level, Vec3.atLowerCornerOf(on).add(500, 0, 500), 12, () -> k.lay(servo, k.at(9))).equals("not_allowed") && right.wires().size() == 1, "beyond the border: " + player.told);
        // a bearing left without its flap takes no wire: plain or crossed isn't known. Nor does one go on from it
        player.getMainHandItem().remove(AerospaceRegistry.LAYING);
        assertTrue(helper, k.lay(k.at(9)).equals("started"), "from the third flap: " + player.told);
        k.sets(three, null);
        assertTrue(helper, k.lay(servo).equals("started_anew") && k.lay(k.at(9)).equals("no_flap") && player.left() == 7, "on no flap: " + player.told);
        k.sets(three, new Angles(0, 300, 300));
        right.setWires(List.of());
        right.clearWireParts();
        player.holds(AerospaceRegistry.WIRE_BEARING.get(), 2);
        assertTrue(helper, within(level, Vec3.atLowerCornerOf(on).add(500, 0, 500), 12, () -> k.lay(k.at(9))).equals("not_allowed") && !right.hasBearing() && player.left() == 2, "a bearing beyond the border: " + player.told);
        helper.succeed();
    }

    /** What a schematic or a save may hold: a wire no player could lay isn't one. */
    @GameTest(template = "empty")
    public static void onlyWiresAreReadAsWires(GameTestHelper helper) {
        Function<int[], CompoundTag> tag = spots -> {
            CompoundTag t = new CompoundTag();
            t.putIntArray("Spots", spots);
            return t;
        };
        int[] good = {-5, 1, 2, Wires.SERVO, 3, 0, 0, 4}, most = new int[4 + 4 * 16], tooMany = new int[4 + 4 * 17];
        most[3] = tooMany[3] = Wires.BEARING;
        most[0] = 578;
        List<int[]> bad = List.of(new int[0], new int[] {1, 2, 3}, new int[] {1, 2, 3, Wires.SERVO, 0}, tooMany, new int[] {1, 2, 3, 3}, new int[] {1, 2, 3, Wires.NONE},
                new int[] {1, 2, 3, Wires.SERVO, 0, 0, 0, Wires.SERVO}, new int[] {1, 2, 3, Wires.SERVO, 0, 0, 0, -1}, new int[] {579, 0, 0, Wires.SERVO}, new int[] {0, Integer.MIN_VALUE, 0, Wires.SERVO},
                new int[] {0, 0, 0, Wires.SERVO, 0, 0, -579, 1});
        for (int[] b : bad) {
            ListTag tags = new ListTag();
            tags.addAll(List.of(tag.apply(b), tag.apply(good), tag.apply(most)));
            List<Wire> read = Wires.read(tags);
            assertTrue(helper, read.size() == 2 && read.getFirst().equals(new Wire(new Spot(p(-5, 1, 2), Wires.SERVO), List.of(new Spot(p(3, 0, 0), 4)), false, false, false)) && read.getLast().hooks().size() == 16,
                    Arrays.toString(b) + " is read as " + read);
        }
        ListTag nine = new ListTag();
        IntStream.range(0, 9).forEach(i -> nine.add(tag.apply(good)));
        assertTrue(helper, Wires.read(nine).size() == 8, "nine are read as " + Wires.read(nine).size());
        helper.succeed();
    }

    /** 32 blocks from part to part, 16 hooks. */
    @GameTest(template = FIELD)
    public static void aWireHasItsLimits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 230, 4), on = helper.absolutePos(base);
        wing(helper, base, 3, new Box(p(1, 0, 0), p(1, 0, 2)));
        panel(level, on.offset(1, 0, 1)).setBearing();
        Clicker player = new Clicker(level, on).holds(AerospaceRegistry.CONTROL_WIRE.get(), 4);
        Spot flap = new Spot(on.offset(1, 0, 1), Wires.BEARING);
        Spot near = servo(level, on.offset(1, -31, 1)), far = servo(level, on.offset(1, -33, 1));
        player.click(far);
        assertTrue(helper, player.click(flap).endsWith("too_long") && player.left() == 4, "33 blocks: " + player.told);
        Spot between = hook(level, on.offset(2, -20, 1), 5);
        assertTrue(helper, player.click(between).endsWith("over_hook") && player.click(flap).endsWith("wire.done"), "over a hook: " + player.told);
        player.click(near);
        assertTrue(helper, player.click(flap).endsWith("wire.done") && player.left() == 2, "31 blocks: " + player.told);
        AeroPanelBlockEntity keeper = panel(level, flap.pos());
        keeper.setWires(List.of());
        List<Spot> hooks = IntStream.range(0, 17).mapToObj(k -> hook(level, on.offset(3, -10 + k / 16, 1), k % 16)).toList();
        player.click(near);
        for (int k = 0; k < 16; k++) {
            assertTrue(helper, player.click(hooks.get(k)).endsWith("over_hook"), "hook " + (k + 1) + ": " + player.told);
        }
        assertTrue(helper, player.click(hooks.get(16)).endsWith("too_many_hooks"), "a 17th: " + player.told);
        assertTrue(helper, player.click(flap).endsWith("wire.done") && keeper.wires().getFirst().hooks().size() == 16, "over 16: " + player.told);
        AeroPanelBlockEntity read = new AeroPanelBlockEntity(keeper.getBlockPos(), keeper.getBlockState());
        read.loadWithComponents(keeper.saveWithoutMetadata(level.registryAccess()), level.registryAccess());
        assertTrue(helper, read.hasBearing() && read.wires().equals(keeper.wires()), "read back as " + read.wires());
        helper.succeed();
    }

    // ---- what pulls what ------------------------------------------------------------------------------------------------

    @GameTest(template = FIELD)
    public static void theNetGoesByTheShortestWay(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(8, 2, 2), on = helper.absolutePos(base);
        List<AeroPanelBlockEntity> panels = wing(helper, base, 12, new Box(p(1, 0, 0), p(1, 0, 2)), new Box(p(1, 0, 4), p(1, 0, 6)), new Box(p(1, 0, 8), p(1, 0, 10)));
        level.setBlock(on.offset(-4, -1, 1), Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(on.offset(-4, -1, 5), Blocks.STONE.defaultBlockState(), 2);
        Spot s = servo(level, on.offset(-4, 0, 1)), t = servo(level, on.offset(-4, 0, 5));
        AeroPanelBlockEntity a = panel(level, on.offset(1, 0, 1)), b = panel(level, on.offset(1, 0, 5)), c = panel(level, on.offset(1, 0, 9));
        BlockPos fa = on.offset(1, 0, 0), fb = on.offset(1, 0, 4), fc = on.offset(1, 0, 8); // named by their first panels
        List.of(a, b, c).forEach(AeroPanelBlockEntity::setBearing);
        class Net {
            Set<String> of(BlockPos flap) {
                return Wires.net(level, panels).getOrDefault(flap, List.of()).stream().map(q -> (q.source().pos().equals(s.pos()) ? "s" : "t") + q.way()).collect(Collectors.toSet());
            }

            void is(String when, Set<String> first, Set<String> second, Set<String> third) {
                assertTrue(helper, of(fa).equals(first) && of(fb).equals(second) && of(fc).equals(third), when + ": " + of(fa) + ", " + of(fb) + ", " + of(fc));
            }

            Wire wire(AeroPanelBlockEntity from, Spot end, boolean away) {
                return new Wire(from.toHere(end), List.of(), away, false, false);
            }
        }
        Net n = new Net();
        Spot toA = new Spot(a.getBlockPos(), Wires.BEARING), toB = new Spot(b.getBlockPos(), Wires.BEARING);
        n.is("no wires", Set.of(), Set.of(), Set.of());
        a.setWires(List.of(n.wire(a, s, true)));
        n.is("a servo", Set.of("s1"), Set.of(), Set.of());
        b.setWires(List.of(n.wire(b, toA, false)));
        c.setWires(List.of(n.wire(c, toB, false)));
        n.is("a chain of crossed ones", Set.of("s1"), Set.of("s-1"), Set.of("s1"));
        b.setWires(List.of(n.wire(b, toA, false), n.wire(b, s, true)));
        n.is("a shorter way, against the longer", Set.of("s1"), Set.of("s1"), Set.of("s-1"));
        c.setWires(List.of(n.wire(c, toB, false), n.wire(c, toA, true)));
        n.is("two ways as long, one against the other", Set.of("s1"), Set.of("s1"), Set.of("s0"));
        c.setWires(List.of(n.wire(c, toB, false), n.wire(c, toA, false)));
        n.is("two ways as long that agree", Set.of("s1"), Set.of("s1"), Set.of("s-1"));
        b.setWires(List.of(n.wire(b, t, false)));
        c.setWires(List.of(n.wire(c, toB, true), n.wire(c, toA, true)));
        n.is("two servos (the net runs on through a flap, from the servos of others too)", Set.of("s1", "t-1"), Set.of("t-1", "s1"), Set.of("s1", "t-1"));
        fittings(level, s.pos()).take(5);
        n.is("one of them gone", Set.of("t-1"), Set.of("t-1"), Set.of("t-1"));
        servo(level, s.pos());
        // on a flap that is no more it still leads on; two bearings of one flap are one
        WingPanels.Snapshot snap = WingDiagramGameTests.gatherHere(helper, base);
        WingHinges.set(level, snap, on, WingHinges.plan(snap.panels(), Direction.EAST, List.of(new Box(p(1, 0, 0), p(1, 0, 2))), null), q -> true);
        b.setWires(List.of());
        c.setWires(List.of(n.wire(c, toA, true)));
        assertTrue(helper, n.of(a.getBlockPos()).equals(Set.of("s1")) && n.of(fc).equals(Set.of("s1")) && a.collar().loose() && !c.collar().loose(), "over a bearing on no flap: " + n.of(fc));
        AeroPanelBlockEntity second = panel(level, on.offset(1, 0, 10));
        second.setBearing();
        second.setWires(List.of(n.wire(second, t, true)));
        assertTrue(helper, n.of(fc).equals(Set.of("s1", "t1")), "two bearings on a flap: " + n.of(fc));
        // a bearing taken off on the way: nothing goes over its panel, though a wire of its own would lead on
        second.clearWireParts();
        b.setWires(List.of(n.wire(b, s, true), n.wire(b, toA, true)));
        c.setWires(List.of(n.wire(c, toA, true)));
        assertTrue(helper, n.of(fc).equals(Set.of("s1")), "over a bearing: " + n.of(fc));
        a.clearWireParts();
        assertTrue(helper, n.of(fc).isEmpty() && n.of(fb).equals(Set.of("s1")) && Wires.isCut(level, c, c.wires().getFirst()), "over a panel whose bearing is gone: " + n.of(fc));
        helper.succeed();
    }

    // ---- where the strands run ------------------------------------------------------------------------------------------

    /** The red strand moves toward the servo when the servo pulls: its pointer swings to the red side and the flap goes as told, whichever way the wire comes. */
    @GameTest(template = FIELD)
    public static void theRedStrandIsThePulledOne(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(10, 4, 6), on = helper.absolutePos(base);
        wing(helper, base, 9, new Box(p(1, 0, 0), p(1, 0, 2)), new Box(p(1, 0, 4), p(1, 0, 6)));
        AeroPanelBlockEntity a = panel(level, on.offset(1, 0, 1)), b = panel(level, on.offset(1, 0, 5));
        a.setBearing();
        b.setBearing();
        assertTrue(helper, a.collar().at().distanceTo(Vec3.atLowerCornerOf(on).add(1, a.collar().at().y - on.getY(), 1.5)) < 1e-6 && !a.collar().loose(), "the bearing is at " + a.collar().at());
        for (BlockPos at : List.of(p(-5, 0, 1), p(2, -3, 1), p(4, 2, -3), p(-2, 3, 8))) {
            Spot servo = servo(level, on.offset(at)), hook = hook(level, on.offset(at).offset(1, 0, 1), 6);
            for (boolean away : new boolean[] {false, true}) {
                for (List<Spot> hooks : List.of(List.<Spot>of(), List.of(hook))) {
                    Wire w = new Wire(a.toHere(servo), hooks.stream().map(a::toHere).toList(), away, false, false);
                    WirePath path = WirePath.of(level, a, w);
                    String how = at + (away ? " away" : "") + " over " + hooks.size() + ": ";
                    int last = path.places().size() - 1;
                    Vec3 out = path.places().get(1).subtract(path.places().getFirst()).normalize(), in = path.places().get(last).subtract(path.places().get(last - 1)).normalize();
                    Vec3 turns = path.red().getFirst().cross(out).normalize(); // about it the strand's end goes along the wire
                    assertTrue(helper, Math.abs(path.red().getFirst().dot(out)) < 1e-6 && Math.abs(path.red().getLast().dot(in)) < 1e-6, how + "a strand isn't square to its wire");
                    double tail = turns.cross(new Vec3(1, 0, 0)).y; // how the trailing edge goes
                    assertTrue(helper, away ? tail < -0.1 : tail > 0.1, how + "the trailing edge goes " + tail);
                    FittingsBlockEntity f = fittings(level, servo.pos());
                    Vec3 swing = path.red().getLast().cross(in).normalize().cross(Vec3.atLowerCornerOf(FittingsBlockEntity.direction(f.axes(), f.turn(FittingsBlockEntity.Device.SERVO)).getNormal()));
                    assertTrue(helper, swing.dot(Vec3.atLowerCornerOf(f.red().getNormal())) > 0.1, how + "the pointer swings to " + swing);
                    assertTrue(helper, !path.isCut() && path.red().size() == path.places().size(), how + "cut");
                    assertTrue(helper, last == 1 || path.red().get(1).dot(path.red().getFirst()) > 0 && Math.abs(path.red().get(1).length() - 1 / 32.0) < 1e-9, how + "the strands change sides at the hook");
                }
                Wire on2 = new Wire(a.toHere(new Spot(b.getBlockPos(), Wires.BEARING)), List.of(a.toHere(hook)), away, false, false);
                WirePath path = WirePath.of(level, a, on2);
                double[] tails = new double[2];
                for (int k = 0; k < 2; k++) {
                    Vec3 d = path.places().get(k + 1).subtract(path.places().get(k)).normalize();
                    tails[k] = path.red().get(2 * k).cross(d).normalize().cross(new Vec3(1, 0, 0)).y;
                }
                assertTrue(helper, tails[0] * tails[1] > 0 == away, at + ": flap to flap they go " + tails[0] + " and " + tails[1]);
            }
            fittings(level, servo.pos()).take(5);
        }
        // a stick and pedals: the stick leans to the red side or back, the bar's end on the red side goes ahead
        for (BlockPos at : List.of(p(-6, 0, 1), p(-5, 2, 8), p(-7, 1, -2))) {
            FittingsBlockEntity f = fittings(level, on.offset(at));
            f.add(FittingsBlockEntity.Device.PEDALS, 1, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
            f.add(FittingsBlockEntity.Device.STICK, 6, FittingsBlockEntity.turnOf(f.axes(), Direction.WEST));
            Spot hook = hook(level, on.offset(at).offset(3, 0, 1), 6), along = hook(level, on.offset(at).offset(3, 0, 0), 6);
            for (int part = Wires.ROLL; part <= Wires.YAW; part++) {
                Vec3 pointer = Vec3.atLowerCornerOf((part == Wires.YAW ? Direction.NORTH : Direction.UP).getNormal());
                Vec3 swings = Vec3.atLowerCornerOf((part == Wires.ROLL ? Direction.NORTH : part == Wires.PITCH ? Direction.EAST : Direction.WEST).getNormal());
                for (List<Spot> hooks : List.of(List.<Spot>of(), List.of(hook), List.of(along))) {
                    WirePath path = WirePath.of(level, a, new Wire(a.toHere(new Spot(on.offset(at), part)), hooks.stream().map(a::toHere).toList(), false, false, false));
                    int last = path.places().size() - 1;
                    Vec3 in = path.places().get(last).subtract(path.places().get(last - 1)).normalize(), red = path.red().getLast();
                    double swing = red.cross(in).normalize().cross(pointer).dot(swings);
                    String how = at + ", part " + part + " over " + hooks + ": ";
                    assertTrue(helper, Math.abs(red.dot(in)) < 1e-6 && Math.abs(red.length() - (part == Wires.YAW ? 4 : 1.5) / 16) < 1e-6, how + "a strand at " + red);
                    boolean aside = Math.abs(in.dot(pointer.cross(swings))) > 0.995; // it comes along the axis: nothing is pulled aside there
                    assertTrue(helper, aside ? hooks.isEmpty() || red.dot(path.red().get(last - 1)) > 0 : swing > 0, how + "it swings by " + swing);
                }
            }
        }
        Wire w = new Wire(a.toHere(servo(level, on.offset(-5, 0, 1))), List.of(), false, false, false);
        WirePath path = WirePath.of(level, a, w);
        assertTrue(helper, path.distance(path.places().getFirst().add(0, 2, 0)) > 1.9 && path.distance(path.places().getFirst().lerp(path.places().getLast(), 0.5).add(0, 0, 0.5)) < 0.51, "the distance");
        double[] pass = WirePath.pass(new Vec3(0, 0, 0), new Vec3(1, 0, 0), new Vec3(5, 0.5, -3), new Vec3(5, 0.5, 3)), behind = WirePath.pass(new Vec3(0, 0, 0), new Vec3(1, 0, 0), new Vec3(-5, 0, -3), new Vec3(-5, 0, 3));
        assertTrue(helper, Math.abs(pass[0] - 0.5) < 1e-9 && Math.abs(pass[1] - 5) < 1e-9 && behind[0] > 4.9 && behind[1] == 0, "a line of sight passes " + pass[0] + " beside it, " + behind[0]);
        double[] point = WirePath.pass(Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(3, 0.2, 0), new Vec3(3, 0.2, 0));
        assertTrue(helper, Math.abs(point[0] - 0.2) < 1e-9 && Math.abs(point[1] - 3) < 1e-9, "a bearing " + point[0] + " beside it");
        helper.succeed();
    }

    // ---- networks ------------------------------------------------------------------------------------------------------

    private static String changes(Clicker player, BlockPos at, Spot end, Wires.Change what) {
        String no = WireNetwork.handle(player, new WireNetwork.Edit(at, Optional.of(end), what));
        return no == null ? "done" : no;
    }

    /** Two flaps: a stick, and a servo for trim, pull the one, and a hidden wire goes on from it to the other. Put away together, each of them comes back as it was. */
    @GameTest(template = FIELD)
    public static void aNetworkComesBackAsItWas(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(10, 4, 6), on = helper.absolutePos(base);
        wing(helper, base, 9, new Box(p(1, 0, 0), p(1, 0, 2)), new Box(p(1, 0, 4), p(1, 0, 6)));
        AeroPanelBlockEntity a = panel(level, on.offset(1, 0, 1)), b = panel(level, on.offset(1, 0, 5));
        a.setBearing();
        b.setBearing();
        Spot servo = servo(level, on.offset(-6, 0, 1)), other = servo(level, on.offset(-6, 0, 7)), hook = hook(level, on.offset(-3, 1, 3), 5), stick = new Spot(on.offset(-6, 0, 3), Wires.ROLL);
        fittings(level, stick.pos()).add(Device.STICK, 6, 1);
        Wire trim = new Wire(a.toHere(servo), List.of(), true, false, false), roll = new Wire(a.toHere(stick), List.of(a.toHere(hook)), true, false, false), on2 = new Wire(b.toHere(new Spot(a.getBlockPos(), Wires.BEARING)), List.of(), true, true, false),
                own = new Wire(b.toHere(other), List.of(), true, false, false);
        Clicker player = new Clicker(level, on.offset(-2, 1, 3)).holds(AerospaceRegistry.RIGGING_TOOL.get(), 1);
        class Net {
            void has(String when, boolean cut, Spot... nets) {
                Map<Wires.Kept, Spot> is = Wires.networks(level, List.of(a, b));
                List<Spot> all = java.util.stream.Stream.concat(a.wires().stream().map(w -> is.get(new Wires.Kept(a, w))), b.wires().stream().map(w -> is.get(new Wires.Kept(b, w)))).toList();
                assertTrue(helper, all.equals(List.of(nets)) && Wires.isCut(level, a, roll) == cut, when + " the networks are " + all);
            }

            /** H hidden by itself, S put away with its network. */
            void are(String when, String wants) {
                String is = java.util.stream.Stream.of(a, b).flatMap(k -> k.wires().stream()).map(w -> (w.hidden() ? "H" : "") + (w.stowed() ? "S" : "") + (w.isShown() ? "-" : "")).collect(Collectors.joining(" "));
                assertTrue(helper, is.equals(wants), when + ": " + is + ", not " + wants);
            }

            void click(AeroPanelBlockEntity at, Wire w, Wires.Change what, String wants) {
                String told = changes(player, at.getBlockPos(), w.end(), what);
                assertTrue(helper, told.equals("done"), what + ": " + told);
                are(what + " at " + w.end(), wants);
            }
        }
        Net net = new Net();
        a.setWires(List.of(trim, roll));
        b.setWires(List.of(on2, own));
        net.has("with all of them there", false, servo, stick, stick, other); // the pilot's comes first, whichever was laid first
        net.click(a, roll, Wires.Change.NETWORK, "- S HS -");
        net.click(b, on2, Wires.Change.NETWORK, "- - H -");
        net.click(b, on2, Wires.Change.NETWORK, "- S HS -");
        net.click(b, on2, Wires.Change.HIDE, "- S - -"); // one that isn't drawn is shown, whyever it wasn't
        net.click(b, on2, Wires.Change.HIDE, "- S H -");
        net.click(a, roll, Wires.Change.NETWORK, "- - H -");
        net.click(a, roll, Wires.Change.HIDE, "- H H -");
        net.click(a, roll, Wires.Change.NETWORK, "- - - -"); // each hidden by itself: shown
        // with a hook gone it is the same network, and mended it stays put away
        net.click(a, roll, Wires.Change.NETWORK, "- S S -");
        fittings(level, hook.pos()).take(5);
        net.has("with its hook gone", true, servo, stick, stick, other);
        player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 2);
        player.click(stick);
        player.click(new Spot(a.getBlockPos(), Wires.BEARING));
        net.are("mended: " + player.told, "- S S -");
        player.holds(AerospaceRegistry.RIGGING_TOOL.get(), 1);
        net.click(b, on2, Wires.Change.NETWORK, "- - - -");
        // put away as the servo's, as nothing else pulled it then, the wire between the flaps comes back with it
        a.setWires(List.of(trim));
        net.has("without the stick's", true, servo, servo, other);
        net.click(a, trim, Wires.Change.NETWORK, "S S -");
        a.setWires(List.of(a.wires().getFirst(), roll));
        net.has("with the stick's again", true, servo, stick, stick, other);
        net.click(a, trim, Wires.Change.NETWORK, "- - - -");
        // the one where the player may not build stays as it is, and keeps the others from nothing
        net.click(a, roll, Wires.Change.NETWORK, "- S S -");
        for (String wants : List.of("- - S -", "- S S -")) {
            within(level, Vec3.atCenterOf(a.getBlockPos()), 4, () -> {
                net.click(a, roll, Wires.Change.NETWORK, wants);
                return null;
            });
        }
        // saved
        for (Wire w : List.of(on2, new Wire(on2.end(), List.of(), true, false, true), new Wire(on2.end(), List.of(), true, true, true))) {
            assertTrue(helper, Wires.read(Wires.write(List.of(w))).equals(List.of(w)) && w.isShown() == (!w.hidden() && !w.stowed()), w + " is read as " + Wires.read(Wires.write(List.of(w))));
        }
        helper.succeed();
    }

    /** Hooks and servos are hidden one by one, by who may take them off as well. */
    @GameTest(template = FIELD)
    public static void partsAreHiddenAndTakenOff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 2, 6));
        FittingsBlockEntity f = fittings(level, on);
        f.addHook(0);
        f.addHook(3);
        f.add(Device.SERVO, 9, 1);
        fittings(level, on.east(3)).add(Device.STICK, 6, 1);
        Clicker player = new Clicker(level, on.offset(1, 0, 2)).holds(AerospaceRegistry.RIGGING_TOOL.get(), 1);
        for (int part : new int[] {0, Wires.SERVO}) {
            assertTrue(helper, changes(player, on, new Spot(on, part), Wires.Change.PART).equals("done") && f.isHidden(part) && !f.isHidden(3), "part " + part + " isn't hidden");
        }
        Clicker odd = new Clicker(level, on.offset(1, 0, 2)).holds(AerospaceRegistry.RIGGING_TOOL.get(), 1); // the limit on requests is a player's
        for (int bad : new int[] {1, Wires.NONE, 32, 48, Wires.BEARING, Wires.ROLL, Wires.YAW, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            for (Wires.Change what : Wires.Change.values()) {
                assertTrue(helper, !changes(odd, on, new Spot(on, bad), what).equals("done"), what + " done to part " + bad);
            }
        }
        assertTrue(helper, !changes(player, on.east(3), new Spot(on, Wires.ROLL), Wires.Change.PART).equals("done") && !changes(player, on, new Spot(on, 3), Wires.Change.HIDE).equals("done")
                && !changes(player, on, new Spot(on, 3), Wires.Change.NETWORK).equals("done") && f.isHidden(0) && !f.isHidden(3), "a stick is hidden, or a part as a wire");
        for (Wires.Change what : List.of(Wires.Change.PART, Wires.Change.TAKE)) {
            Spot third = new Spot(on, 3);
            String outside = within(level, Vec3.atCenterOf(on).add(500, 0, 500), 12, () -> changes(player, on, third, what));
            player.moveTo(on.getX() + 20, on.getY(), on.getZ());
            String far = changes(player, on, third, what);
            player.moveTo(on.getX() + 1, on.getY(), on.getZ() + 2);
            ItemStack tool = player.getMainHandItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
            String wrench = changes(player, on, third, what);
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            assertTrue(helper, List.of(outside, far, wrench).stream().noneMatch("done"::equals) && f.isHook(3) && !f.isHidden(3), what + ": " + outside + ", " + far + ", " + wrench);
        }
        // saved and printed; what isn't there isn't hidden
        CompoundTag tag = new CompoundTag();
        f.writeSafe(tag, level.registryAccess());
        FittingsBlockEntity g = fittings(level, on.south(3));
        tag.putInt("Hidden", tag.getInt("Hidden") | 1 << 7);
        g.loadWithComponents(tag, level.registryAccess());
        g.addHook(7);
        assertTrue(helper, g.isHidden(0) && g.isHidden(Wires.SERVO) && !g.isHidden(3) && !g.isHidden(7), "printed: " + tag);
        tag.remove("Servo");
        g.loadWithComponents(tag, level.registryAccess());
        g.add(Device.SERVO, 9, 1);
        assertTrue(helper, !g.isHidden(Wires.SERVO), "a servo put there is hidden by what is said of one that isn't");
        // taken off and put on again it is seen
        assertTrue(helper, changes(player, on, new Spot(on, 0), Wires.Change.TAKE).equals("done") && !f.isHook(0) && player.has(AerospaceRegistry.WIRE_HOOK.get()) == 1, "a hook isn't taken");
        assertTrue(helper, changes(player, on, new Spot(on, Wires.SERVO), Wires.Change.TAKE).equals("done") && !f.has(Device.SERVO) && player.has(AerospaceRegistry.SERVO.get()) == 1, "a servo isn't taken");
        f.addHook(0);
        f.add(Device.SERVO, 9, 1);
        assertTrue(helper, !f.isHidden(0) && !f.isHidden(Wires.SERVO), "a new part is hidden at once");
        assertTrue(helper, changes(player, on, new Spot(on, 0), Wires.Change.PART).equals("done") && f.isHidden(0) && changes(player, on, new Spot(on, 0), Wires.Change.PART).equals("done") && !f.isHidden(0), "hidden and shown");
        assertTrue(helper, changes(player, on.east(3), new Spot(on, Wires.PITCH), Wires.Change.TAKE).equals("done") && player.has(AerospaceRegistry.CONTROL_STICK.get()) == 1 && level.getBlockState(on.east(3)).isAir(), "the last part leaves its block");
        helper.succeed();
    }

    // ---- what the Rigging Tool does to a wire inside a wing -----------------------------------------------------------------------

    @GameTest(template = FIELD)
    public static void theToolReachesWiresAndBearings(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(10, 4, 6), on = helper.absolutePos(base);
        wing(helper, base, 9, new Box(p(1, 0, 0), p(1, 0, 2)), new Box(p(1, 0, 4), p(1, 0, 6)));
        BlockPos at = on.offset(1, 0, 1);
        AeroPanelBlockEntity a = panel(level, at);
        a.setBearing();
        Spot servo = servo(level, on.offset(-6, 0, 1)), end = a.toHere(servo);
        Wire w = new Wire(end, List.of(), true, false, false);
        a.setWires(List.of(w));
        Item wire = AerospaceRegistry.CONTROL_WIRE.get(), bearing = AerospaceRegistry.WIRE_BEARING.get();
        class Hand {
            Clicker player = new Clicker(level, at.above(2));

            String does(@Nullable Spot what, Wires.Change change) {
                player = again(player);
                String no = WireNetwork.handle(player, new WireNetwork.Edit(at, Optional.ofNullable(what), change));
                return no == null ? "done" : no;
            }

            Clicker again(Clicker p) { // the limit on requests is a player's
                Clicker n = new Clicker(level, p.blockPosition());
                n.setGameMode(p.gameMode.getGameModeForPlayer());
                n.setPos(p.position());
                n.setItemInHand(InteractionHand.MAIN_HAND, p.getMainHandItem().copy());
                return n;
            }
        }
        Hand hand = new Hand();
        for (ItemStack in : List.of(ItemStack.EMPTY, AllItems.WRENCH.asStack())) {
            hand.player.setItemInHand(InteractionHand.MAIN_HAND, in);
            assertTrue(helper, hand.does(end, Wires.Change.TAKE).contains("can't"), "with " + in);
        }
        hand.player.setItemInHand(InteractionHand.MAIN_HAND, AerospaceRegistry.RIGGING_TOOL.toStack());
        hand.player.setGameMode(GameType.ADVENTURE);
        assertTrue(helper, hand.does(end, Wires.Change.TAKE).contains("can't"), "in adventure mode");
        hand.player.setGameMode(GameType.SURVIVAL);
        assertTrue(helper, hand.does(new Spot(end.pos(), Wires.BEARING), Wires.Change.TAKE).contains("no such wire"), "a wire that isn't there");
        assertTrue(helper, within(level, Vec3.atCenterOf(at).add(500, 0, 500), 12, () -> hand.does(end, Wires.Change.TAKE)).contains("may change") && a.wires().equals(List.of(w)), "beyond the border");
        assertTrue(helper, IntStream.range(0, 200).mapToObj(i -> WireNetwork.handle(hand.player, new WireNetwork.Edit(at, Optional.empty(), Wires.Change.HIDE))).toList().getLast().contains("rate"), "two hundred clicks in a tick");
        hand.player.moveTo(at.getX(), at.getY() + 12, at.getZ());
        assertTrue(helper, hand.does(end, Wires.Change.TAKE).contains("reach") && hand.does(null, Wires.Change.TAKE).contains("reach") && a.wires().equals(List.of(w)), "from 12 blocks up");
        hand.player.moveTo(servo.pos().getX() - 4, servo.pos().getY(), servo.pos().getZ()); // the bearing is 11 blocks off, the wire 4
        assertTrue(helper, hand.does(null, Wires.Change.TAKE).contains("reach") && hand.does(end, Wires.Change.HIDE).equals("done") && a.wires().getFirst().hidden(), "at the wire's far end");
        assertTrue(helper, hand.does(end, Wires.Change.HIDE).equals("done") && !a.wires().getFirst().hidden(), "shown again");
        assertTrue(helper, hand.does(end, Wires.Change.TAKE).equals("done") && a.wires().isEmpty() && a.hasBearing() && hand.player.has(wire) == 1, "taken off");
        a.setWires(List.of(w, new Wire(new Spot(p(-7, 0, 3), Wires.SERVO), List.of(), false, false, false)));
        hand.player.moveTo(at.getX(), at.getY() + 2, at.getZ());
        assertTrue(helper, hand.does(null, Wires.Change.HIDE).contains("nothing to do"), "a bearing can't be hidden");
        assertTrue(helper, hand.does(null, Wires.Change.TAKE).equals("done") && !a.hasBearing() && a.wires().isEmpty() && hand.player.has(wire) == 2 && hand.player.has(bearing) == 1, "the bearing with its wires");
        assertTrue(helper, hand.does(null, Wires.Change.TAKE).contains("nothing to do"), "once more");
        a.setBearing();
        hand.player.setGameMode(GameType.CREATIVE);
        assertTrue(helper, hand.does(null, Wires.Change.TAKE).equals("done") && hand.player.has(bearing) == 0, "in creative");
        // broken with its panel all of it comes out
        a.setBearing();
        a.setWires(List.of(w, new Wire(new Spot(p(-7, 0, 3), Wires.SERVO), List.of(), false, false, false)));
        AeroPanelBlockEntity b = panel(level, on.offset(1, 0, 5));
        b.setBearing();
        b.setWires(List.of(w));
        b.accept(a); // printed over by a schematic
        assertTrue(helper, dropped(level, at, wire) == 1 && dropped(level, at, bearing) == 1 && b.wires().equals(a.wires()), "printed over: " + dropped(level, at, wire) + " wires");
        level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(8)).forEach(ItemEntity::discard);
        level.destroyBlock(at, true);
        assertTrue(helper, dropped(level, at, wire) == 2 && dropped(level, at, bearing) == 1 && dropped(level, at, AerospaceRegistry.AERO_PANEL_ITEM.get()) == 1, "the panel broken: " + dropped(level, at, wire) + " wires");
        helper.succeed();
    }

    /** Round the hinge and in the middle of its column, wherever on the flap the bearing was put; as thick as the wing there. */
    @GameTest(template = FIELD)
    public static void theCollarGoesRoundTheHinge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(5, 3, 4), on = helper.absolutePos(base);
        for (int z = 0; z < 7; z++) { // a wing three deep, its nose to +x, and a tail
            for (int x = 0; x < 3; x++) {
                place(helper, base.offset(x, 0, z), UP);
            }
        }
        for (int z = 2; z < 5; z++) {
            place(helper, base.offset(-4, 0, z), UP);
        }
        WingPanels.Snapshot s = WingDiagramGameTests.gatherHere(helper, base);
        WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.WEST, List.of(new Box(p(0, 0, 0), p(1, 0, 3)), new Box(p(-4, 0, 2), p(-4, 0, 4))), new Angles(0, 300, 300));
        assertTrue(helper, plan.refusal() == null && WingHinges.set(level, s, on, plan, q -> true).refused().isEmpty(), "not set: " + plan.refusal());
        AeroPanelShape shape = panel(level, on).getShape();
        double half = Math.max(0.5 * (shape.upper(8, 4) - shape.lower(8, 4)), AeroPanelHingeBar.LEAST - AeroPanelHingeBar.PROUD);
        for (int x = 0; x < 2; x++) {
            for (int z = 0; z < 4; z++) {
                WingHinges.Collar c = panel(level, on.offset(x, 0, z)).collar();
                Vec3 at = c.at().subtract(Vec3.atLowerCornerOf(on));
                assertTrue(helper, Math.abs(at.x - 2) < 1e-6 && Math.abs(at.z - z - 0.5) < 1e-6 && !c.loose() && c.flow() == Direction.WEST && Math.abs(Math.abs(c.axis().z) - 1) < 1e-6, x + ", " + z + ": " + c);
                assertTrue(helper, Math.abs(c.half() - half) < 1e-6, x + ", " + z + ": " + c.half() + " thick, not " + half);
            }
        }
        for (int z = 2; z < 5; z++) {
            WingHinges.Collar c = panel(level, on.offset(-4, 0, z)).collar();
            Vec3 at = c.at().subtract(Vec3.atLowerCornerOf(on));
            assertTrue(helper, Math.abs(at.x + 3.25) < 0.05 && Math.abs(at.z - z - 0.5) < 1e-6 && !c.loose(), "the tail at " + z + ": " + c);
        }
        // a mark outside its flap's box, as one printed over another can leave: in no flap
        AeroPanelData last = panel(level, on.offset(0, 0, 3)).getData();
        WingHinges.Plan less = WingHinges.plan(WingDiagramGameTests.gatherHere(helper, base).panels(), Direction.WEST, List.of(new Box(p(0, 0, 0), p(1, 0, 1))), new Angles(0, 300, 300));
        WingHinges.set(level, WingDiagramGameTests.gatherHere(helper, base), on, less, q -> true);
        panel(level, on.offset(0, 0, 3)).setData(last);
        assertTrue(helper, last.hinge() != null && WingHinges.at(level, on.offset(0, 0, 3)) == null && WingHinges.at(level, on.offset(0, 0, 1)) != null, "a mark that outlived its flap counts");
        assertTrue(helper, panel(level, on.offset(0, 0, 3)).collar().loose(), "its collar isn't loose");
        // a wing's edge may reach over a hook beside it
        assertTrue(helper, AeroPanelSharing.isFree(AerospaceRegistry.FITTINGS.get().defaultBlockState()) && !AeroPanelSharing.isFree(Blocks.STONE.defaultBlockState()), "what an edge may reach into");
        helper.succeed();
    }

    // ---- schematics --------------------------------------------------------------------------------------------------------

    private static final BlockPos ORIGIN = new BlockPos(2, 1, 2);

    /** A servo, a hook on a wall, a flap with a bearing and a wire; in the box of 5 x 3 x 3 from ORIGIN. */
    private static BlockPos build(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(ORIGIN);
        wing(helper, ORIGIN.offset(3, 1, 0), 3, new Box(p(1, 0, 0), p(1, 0, 2)));
        for (int x = 0; x < 2; x++) {
            level.setBlock(on.offset(x, 0, 1), Blocks.STONE.defaultBlockState(), 2);
        }
        Spot servo = servo(level, on.offset(0, 1, 1));
        hold(fittings(level, servo.pos()), 2.5);
        BlockPos wall = on.offset(1, 0, 2);
        level.setBlock(wall, AerospaceRegistry.FITTINGS.get().defaultBlockState().setValue(AeroPanelBlock.FACING, Direction.SOUTH), 2);
        Spot hook = hook(level, wall, 6), second = hook(level, wall, 8);
        AeroPanelBlockEntity keeper = panel(level, on.offset(4, 1, 1));
        keeper.setBearing();
        keeper.setWires(List.of(new Wire(keeper.toHere(servo), List.of(keeper.toHere(second), keeper.toHere(hook)), true, true, false)));
        WingFlapGameTests.power(level, servo.pos().above(40), 0, 0); // not in it
        return keeper.getBlockPos();
    }

    private static ItemStack export(GameTestHelper helper, String file, BlockPos anchor, Rotation rotation, Mirror mirror) {
        SchematicExport.SchematicExportResult saved = SchematicExport.saveSchematic(CreatePaths.UPLOADED_SCHEMATICS_DIR.resolve("create_aerospace_gametest"),
                file, true, helper.getLevel(), helper.absolutePos(ORIGIN), helper.absolutePos(ORIGIN.offset(4, 1, 2)));
        assertTrue(helper, saved != null, "Create's export should save it");
        ItemStack schematic = SchematicItem.create(helper.getLevel(), saved.fileName(), "create_aerospace_gametest");
        schematic.set(AllDataComponents.SCHEMATIC_DEPLOYED, true);
        schematic.set(AllDataComponents.SCHEMATIC_ANCHOR, anchor);
        schematic.set(AllDataComponents.SCHEMATIC_ROTATION, rotation);
        schematic.set(AllDataComponents.SCHEMATIC_MIRROR, mirror);
        return schematic;
    }

    /** The copy is wired as the original: whole, its parts where the turn puts them, pulled the mirrored way. */
    private static void assertPrinted(GameTestHelper helper, BlockPos was, BlockPos anchor, Rotation rotation, Mirror mirror, String how) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(ORIGIN);
        Function<BlockPos, BlockPos> to = q -> anchor.offset(StructureTemplate.transform(q.subtract(origin), mirror, rotation, BlockPos.ZERO));
        AeroPanelBlockEntity from = panel(level, was), copy = panel(level, to.apply(was));
        assertTrue(helper, copy.hasBearing() && copy.wires().equals(from.wires()), how + "wires " + copy.wires());
        Wire w = copy.wires().getFirst();
        List<Spot> expected = Wires.spots(from, w).stream().map(s -> new Spot(to.apply(s.pos()), s.part())).toList();
        assertTrue(helper, Wires.spots(copy, w).equals(expected) && !Wires.isCut(level, copy, w), how + "runs over " + Wires.spots(copy, w) + ", not " + expected);
        assertTrue(helper, Wires.isCrossed(level, copy, w) == Wires.isCrossed(level, from, w), how + "a wing's flap turns the other way");
        assertTrue(helper, fittings(level, copy.fromHere(w.end()).pos()).held() == 2.5, how + "its servo stands elsewhere");
        for (Spot s : Wires.spots(from, w)) {
            Vec3 a = Wires.place(level, s).subtract(Vec3.atLowerCornerOf(origin)), b = Wires.place(level, new Spot(to.apply(s.pos()), s.part())).subtract(Vec3.atLowerCornerOf(anchor));
            assertTrue(helper, StructureTemplate.transform(a, mirror, rotation, BlockPos.ZERO).distanceTo(b) < 1e-3, how + s + " takes hold at " + b);
        }
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void wiresSurviveACreativePrint(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos was = build(helper), anchor = helper.absolutePos(new BlockPos(14, 1, 14));
        Clicker player = new Clicker(level, anchor.above(5));
        player.setGameMode(GameType.CREATIVE);
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                for (BlockPos q : BlockPos.betweenClosed(anchor.offset(-5, 0, -5), anchor.offset(5, 2, 5))) {
                    level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
                }
                new SchematicPlacePacket(export(helper, "wires_print.nbt", anchor, rotation, mirror)).handle(player);
                assertPrinted(helper, was, anchor, rotation, mirror, "printed " + rotation + " " + mirror + ": ");
            }
        }
        helper.succeed();
    }

    /** It asks for every part, uses each once and gives none away. */
    @GameTest(template = FIELD, timeoutTicks = 600)
    public static void aSchematicannonPaysForEveryPart(GameTestHelper helper) {
        BlockPos was = build(helper), anchor = helper.absolutePos(new BlockPos(14, 1, 14));
        Rotation rotation = Rotation.CLOCKWISE_90;
        Mirror mirror = Mirror.LEFT_RIGHT;
        BlockPos at = new BlockPos(20, 1, 20);
        helper.setBlock(at.east(), Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(at.east());
        Map<Item, Integer> needs = Map.of(AerospaceRegistry.AERO_PANEL_ITEM.get(), 6, Items.STONE, 2, AerospaceRegistry.SERVO.get(), 1, AerospaceRegistry.WIRE_HOOK.get(), 2, AerospaceRegistry.WIRE_BEARING.get(), 1, AerospaceRegistry.CONTROL_WIRE.get(), 1);
        int slot = 0;
        for (Map.Entry<Item, Integer> e : needs.entrySet()) {
            chest.setItem(slot++, new ItemStack(e.getKey(), e.getValue() + 1));
        }
        helper.setBlock(at, AllBlocks.SCHEMATICANNON.get());
        SchematicannonBlockEntity cannon = helper.getBlockEntity(at);
        cannon.inventory.setStackInSlot(4, new ItemStack(Items.GUNPOWDER));
        cannon.inventory.setStackInSlot(0, export(helper, "wires_cannon.nbt", anchor, rotation, mirror));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, cannon.statusMsg.equals("ready"), "the cannon loads the schematic: " + cannon.statusMsg))
                .thenExecute(() -> {
                    needs.forEach((item, n) -> assertTrue(helper, cannon.checklist.required.getInt(item) == n, item + " on the checklist: " + cannon.checklist.required.getInt(item)));
                    cannon.state = SchematicannonBlockEntity.State.RUNNING; // the screen's play button
                })
                .thenWaitUntil(() -> assertTrue(helper, cannon.statusMsg.equals("finished") && cannon.flyingBlocks.isEmpty(), "the cannon finishes: " + cannon.statusMsg + ", missing " + cannon.missingItem))
                .thenExecute(() -> {
                    assertPrinted(helper, was, anchor, rotation, mirror, "shot: ");
                    needs.keySet().forEach(item -> assertTrue(helper, chest.countItem(item) == 1, item + ": " + chest.countItem(item) + " left of one more"));
                })
                .thenSucceed();
    }

    // ---- crafts --------------------------------------------------------------------------------------------------------------

    /** Built and wired on the ground, assembled, its flaps turned, taken apart turned round: every part is there, once, and the wires whole. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void aWiredCraftGoesUpAndComesDown(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerLevel level = sky.level;
            List<BlockPos> all = new ArrayList<>(), flat = box(0, 1, 0, 0, 0, 12), stone = box(-8, 9, -1, -1, 6, 6);
            flat.addAll(box(9, 9, 0, 0, 4, 8));
            flat.forEach(q -> level.setBlock(q, UP, 2));
            stone.forEach(q -> level.setBlock(q, Blocks.STONE.defaultBlockState(), 2));
            WingPanels.Snapshot s = WingPanels.gather(level, HOME);
            WingHinges.Plan plan = WingHinges.plan(s.panels(), Direction.EAST, List.of(new Box(p(1, 0, 10), p(1, 0, 12)), new Box(p(1, 0, 0), p(1, 0, 2))), new Angles(0, 200, 200));
            sky.check(plan.refusal() == null && WingHinges.set(level, s, HOME, plan, q -> true).refused().isEmpty(), "no flaps: %s, of %d panels", plan.refusal(), s.panels().size());
            BlockPos right = HOME.offset(1, 0, 1), left = HOME.offset(1, 0, 11);
            WingFlapGameTests.power(level, HOME.offset(-5, 0, 6), 0, 0);
            hold(fittings(level, HOME.offset(-5, 0, 6)), 15);
            Spot servo = new Spot(HOME.offset(-5, 0, 6), Wires.SERVO), hook = hook(level, HOME.offset(-1, 0, 6), 9);
            AeroPanelBlockEntity a = panel(level, left), b = panel(level, right);
            a.setBearing();
            b.setBearing();
            a.setWires(List.of(new Wire(a.toHere(servo), List.of(a.toHere(hook)), false, false, false)));                         // up
            b.setWires(List.of(new Wire(b.toHere(new Spot(left, Wires.BEARING)), List.of(b.toHere(hook)), false, true, false)));    // and the other one down
            all.addAll(stone);
            all.addAll(flat);
            List.of(p(-5, 0, 6), p(-5, 0, 5), p(-5, 0, 7), p(-1, 0, 6)).forEach(q -> all.add(HOME.offset(q)));
            ServerSubLevel c = sky.ready(SubLevelAssemblyHelper.assembleBlocks(level, all.getFirst(), all, BoundingBox3i.from(all)));
            WingFlapGameTests.Rig r = new WingFlapGameTests.Rig(sky, c);
            for (int i = 0; i < 12; i++) {
                sky.run();
            }
            List<AeroPanelBlockEntity> up = sky.panels(c).stream().map(q -> sky.at(c, q.rel())).filter(AeroPanelBlockEntity::hasBearing).toList();
            sky.check(up.size() == 2 && r.bodies().size() == 2, "%d bearings, %d flaps out", up.size(), r.bodies().size());
            Map<Integer, List<Boolean>> was = new HashMap<>();
            Map<Integer, Double> edges = new HashMap<>();
            for (AeroPanelBlockEntity q : up) {
                Wire w = q.wires().getFirst();
                was.put(w.end().part(), List.of(Wires.isCrossed(level, q, w), w.hidden()));
                edges.put(w.end().part(), r.drawn(q.getBlockPos().subtract(sky.origin(c)), 1, 0.5, 0.5).y);
                sky.check(q.wires().size() == 1 && !Wires.isCut(level, q, q.wires().getFirst()), "a wire is cut in the air: %s", q.wires());
                BlockPos rel = q.getBlockPos().subtract(sky.origin(c));
                sky.check(Math.abs(r.turned(rel) - 20) < 0.5, "the flap at %s is turned by %.2f", rel, r.turned(rel));
            }
            sky.check(edges.get(Wires.SERVO) > edges.get(Wires.BEARING) + 0.4, "the servo's flap goes up and the other down: %s", edges);
            int hooks = dropped(level, HOME, AerospaceRegistry.WIRE_HOOK.get());
            SimAssemblyHelper.disassembleSubLevel(level, c, sky.at(c, sky.panels(c).getFirst().rel()).getBlockPos(), HOME, Rotation.CLOCKWISE_180, false);
            sky.run();
            sky.run();
            List<AeroPanelBlockEntity> down = WingPanels.gather(level, HOME).panels().stream().map(q -> panel(level, HOME.offset(q.rel()))).filter(q -> q != null && q.hasBearing()).toList();
            sky.check(down.size() == 2 && down.stream().allMatch(q -> q.wires().size() == 1 && !Wires.isCut(level, q, q.wires().getFirst())), "on the ground again: %d bearings", down.size());
            Map<Integer, List<Boolean>> is = down.stream().collect(Collectors.toMap(q -> q.wires().getFirst().end().part(), q -> List.of(Wires.isCrossed(level, q, q.wires().getFirst()), q.wires().getFirst().hidden())));
            sky.check(is.equals(was), "crossed and hidden: %s, before %s", is, was);
            Map<BlockPos, Double> held = WingPanels.gather(level, HOME).held();
            sky.check(held.size() == 2 && held.values().stream().allMatch(h -> Math.abs(h) == 15), "what its servo holds: %s", held);
            List<String> lie = level.getEntitiesOfClass(ItemEntity.class, new AABB(HOME).inflate(40)).stream().map(e -> e.getItem() + " at " + e.position() + ", " + e.tickCount + " ticks old").toList();
            sky.check(lie.isEmpty() && hooks == 0, "something dropped: %s", lie);
        });
    }

    /** A hook gone in flight leaves the flap where it rests, the hook back turns it again; and a servo pulls all flaps of a chain. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void aCutWirePullsNothing(GameTestHelper helper) {
        fly(helper, sky -> {
            WingFlapGameTests.Rig r = new WingFlapGameTests.Rig(sky, sky.glider()).out(p(1, 0, 10), p(1, 0, 12), 20).out(p(1, 0, 0), p(1, 0, 2), 20);
            BlockPos left = p(1, 0, 11), right = p(1, 0, 1);
            r.power(p(-5, 0, 6), 15, 0);
            Spot servo = new Spot(r.at(-5, 0, 6), Wires.SERVO), hook = hook(sky.level, r.at(-1, 0, 6), 9);
            AeroPanelBlockEntity a = panel(sky.level, r.at(left)), b = panel(sky.level, r.at(right));
            a.setBearing();
            b.setBearing();
            a.setWires(List.of(new Wire(a.toHere(servo), List.of(a.toHere(hook)), true, false, false)));
            b.setWires(List.of(new Wire(b.toHere(new Spot(a.getBlockPos(), Wires.BEARING)), List.of(), false, false, false)));
            class Now {
                void is(String when, double turned) {
                    for (int i = 0; i < 12; i++) {
                        r.tick();
                    }
                    sky.check(Math.abs(r.turned(left) - turned) < 0.5 && Math.abs(r.turned(right) - turned) < 0.5, "%s: turned by %.2f and %.2f", when, r.turned(left), r.turned(right));
                    double l = r.drawn(left, 1, 0.5, 0.5).y, q = r.drawn(right, 1, 0.5, 0.5).y;
                    sky.check(turned == 0 || l < q - 0.2, "%s: the left one's edge at %.2f, the right one's at %.2f", when, l, q);
                }
            }
            Now now = new Now();
            now.is("wired", 20);
            fittings(sky.level, hook.pos()).take(9);
            now.is("without its hook", 0);
            fittings(sky.level, hook.pos()).addHook(9);
            now.is("with it again", 20);
            sky.level.removeBlock(hook.pos(), false);
            now.is("without its block", 0);
            hook(sky.level, r.at(-1, 0, 6), 9);
            now.is("with a new one", 20);
            // drawn anew another panel is its first one, and no wire has changed
            sky.check(r.hinge(p(1, 0, 9), p(1, 0, 12), new Angles(0, 200, 200)) == null, "not drawn anew");
            now.is("drawn anew", 20);
            // two servos add up to one full pull and no more
            r.power(p(-7, 0, 6), 15, 0);
            List<Wire> both = new ArrayList<>(a.wires());
            both.add(new Wire(a.toHere(new Spot(r.at(-7, 0, 6), Wires.SERVO)), List.of(), true, false, false));
            a.setWires(both);
            now.is("with two servos", 20);
            r.power(p(-7, 0, 6), 0, 15);
            now.is("with one against the other", 0);
        });
    }

    /** Wire in one hand, parts in the other: a click where the wire has nothing to take hold of puts the part there. */
    @GameTest(template = FIELD)
    public static void theOtherHandPutsItsPart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(8, 2, 4), on = helper.absolutePos(base), plate = on.offset(-3, 0, 1);
        wing(helper, base, 4, new Box(p(1, 0, 0), p(1, 0, 2)));
        level.setBlock(plate.below(), Blocks.STONE.defaultBlockState(), 2);
        Spot hook = hook(level, plate, 0);
        FittingsBlockEntity f = fittings(level, plate);
        AABB free = f.box(15).move(plate), taken = f.box(0).move(plate);
        Clicker player = new Clicker(level, on.above(2)).holds(AerospaceRegistry.CONTROL_WIRE.get(), 4);
        Vec3 beside = new Vec3(free.getCenter().x, plate.getY(), free.getCenter().z);
        player.both(plate, beside);
        assertTrue(helper, player.told.endsWith("nothing_there") && f.partAt(15) == Wires.NONE, "nothing in the other hand: " + player.told);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(AerospaceRegistry.WIRE_HOOK.get(), 2));
        player.both(plate, beside);
        assertTrue(helper, f.partAt(15) == 15 && player.getOffhandItem().getCount() == 1 && player.left() == 4, "a second hook on the plate: " + player.told + ", " + f.partAt(15));
        f.addHook(5);
        AABB middle = f.box(5).move(plate);
        for (Direction side : Direction.Plane.HORIZONTAL) { // on its side it is that hook, not the free place beside it
            Vec3 at = middle.getCenter().relative(side, middle.getXsize() / 2);
            assertTrue(helper, player.click(plate, side, at, false).endsWith("start_at_an_end"), "a hook's " + side + " side: " + player.told);
        }
        player.both(plate, taken.getCenter());
        assertTrue(helper, player.told.endsWith("start_at_an_end") && player.getOffhandItem().getCount() == 1, "on a hook the wire is asked: " + player.told + " " + hook);
        AeroPanelBlockEntity flap = panel(level, on.offset(1, 0, 1));
        player.both(flap.getBlockPos(), Vec3.atCenterOf(flap.getBlockPos()));
        assertTrue(helper, player.told.endsWith("no_bearing") && !flap.hasBearing(), "a flap, a hook in the other hand: " + player.told);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(AerospaceRegistry.WIRE_BEARING.get(), 2));
        player.both(flap.getBlockPos(), Vec3.atCenterOf(flap.getBlockPos()));
        assertTrue(helper, flap.hasBearing() && player.getOffhandItem().getCount() == 1 && player.left() == 4, "a bearing on the flap: " + player.told);
        helper.succeed();
    }

    /** On a craft that has turned: the way a servo points, the wrench's reach, a flap that is out; and no wire comes to it from the ground. */
    @GameTest(template = "empty", batch = WingForcesGameTests.BATCH, timeoutTicks = 400)
    public static void clicksReachACraftInTheAir(GameTestHelper helper) {
        fly(helper, sky -> {
            ServerLevel level = sky.level;
            ServerSubLevel c = sky.glider();
            WingFlapGameTests.Rig r = new WingFlapGameTests.Rig(sky, c);
            sky.system.getPipeline().teleport(c, new Vector3d(c.logicalPose().position()), new Quaterniond().rotateY(Math.PI / 2));
            sky.run();
            Clicker player = new Clicker(level, BlockPos.ZERO).holds(AerospaceRegistry.SERVO.get(), 1);
            Vector3d deck = c.logicalPose().transformPosition(new Vector3d(r.at(-6, 0, 6).getX() + 0.5, r.at(-6, 0, 6).getY(), r.at(-6, 0, 6).getZ() + 0.5));
            player.setPos(deck.x, deck.y, deck.z);
            player.click(r.at(-6, -1, 6), Direction.UP, Vec3.atBottomCenterOf(r.at(-6, 0, 6)), false);
            Vector3d look = c.logicalPose().transformNormalInverse(new Vector3d(-1, 0, 0)); // the player looks west
            Direction way = Direction.getNearest(look.x, look.y, look.z);
            sky.check(player.left() == 0 && level.getBlockEntity(r.at(-6, 0, 6)) instanceof FittingsBlockEntity, "no servo on the deck");
            FittingsBlockEntity f = fittings(level, r.at(-6, 0, 6));
            sky.check(way.getAxis() == Direction.Axis.Z && FittingsBlockEntity.direction(f.axes(), f.turn(FittingsBlockEntity.Device.SERVO)) == way, "looking %s on the craft it points %s", way, FittingsBlockEntity.direction(f.axes(), f.turn(FittingsBlockEntity.Device.SERVO)));
            level.removeBlock(r.at(-6, 0, 6), false);

            BlockPos left = p(1, 0, 11);
            r.out(p(1, 0, 10), p(1, 0, 12), 20);
            r.power(p(-5, 0, 6), 15, 0);
            r.wire(left, p(-5, 0, 6), false);
            AeroPanelBlockEntity a = panel(level, r.at(left));
            Wire w = a.wires().getFirst();
            Vec3 collar = a.collar().at();
            Vector3d at = c.logicalPose().transformPosition(new Vector3d(collar.x, collar.y, collar.z));
            for (int up : new int[] {20, 1}) {
                Clicker hand = new Clicker(level, BlockPos.ZERO);
                hand.setItemInHand(InteractionHand.MAIN_HAND, AerospaceRegistry.RIGGING_TOOL.toStack());
                hand.setPos(at.x, at.y + up, at.z);
                String no = WireNetwork.handle(hand, new WireNetwork.Edit(a.getBlockPos(), Optional.of(w.end()), Wires.Change.HIDE));
                sky.check(up == 1 ? no == null && a.wires().getFirst().hidden() : no != null && no.contains("reach"), "the tool %d blocks over the wing: %s", up, no);
                for (boolean shown : up == 1 ? new boolean[] {true, false, true} : new boolean[0]) {
                    no = WireNetwork.handle(hand, new WireNetwork.Edit(a.getBlockPos(), Optional.of(w.end()), Wires.Change.NETWORK));
                    sky.check(no == null && a.wires().getFirst().isShown() == shown && a.wires().getFirst().stowed() != shown, "a network aboard: %s %s", no, a.wires());
                }
            }
            // the flap is out: clicks go to its copy
            Spot servo = new Spot(r.at(-5, 0, 6), Wires.SERVO), hook = hook(level, r.at(-1, 0, 6), 9);
            BlockPos copy = r.skin(left).getBlockPos();
            player.holds(AerospaceRegistry.CONTROL_WIRE.get(), 3);
            player.click(servo);
            sky.check(player.click(copy, Direction.UP, Vec3.atCenterOf(copy), true).endsWith("forgotten") && !player.getMainHandItem().has(AerospaceRegistry.LAYING) && a.wires().getFirst().away() == w.away(), "sneaking on a flap that is out: %s", player.told);
            player.click(servo);
            sky.check(player.click(copy, Direction.UP, Vec3.atCenterOf(copy), false).endsWith("crossed") && a.wires().getFirst().away() != w.away() && player.left() == 3, "laid to a flap that is out: %s", player.told);
            // a wire in the first hand, the bearing in the other
            a.clearWireParts();
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(AerospaceRegistry.WIRE_BEARING.get(), 2));
            player.both(copy, Vec3.atCenterOf(copy));
            sky.check(a.hasBearing() && player.getOffhandItem().getCount() == 1 && player.left() == 3, "put on by the other hand: %s", player.told);
            player.both(copy, Vec3.atCenterOf(copy));
            sky.check(player.told.endsWith("started") && player.getOffhandItem().getCount() == 1, "a wire from the bearing: %s", player.told);
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            player.getMainHandItem().remove(AerospaceRegistry.LAYING);
            // from the ground
            Spot ground = servo(level, HOME.offset(0, -8, 0));
            player.click(ground);
            sky.check(player.click(hook).endsWith("not_from_there") && player.click(servo).endsWith("started_anew"), "from the ground to a craft: %s", player.told);
            level.removeBlock(ground.pos(), false);
        });
    }
}
