package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.content.blocks.merging_glue.MergingGlueBlock;
import dev.simulated_team.simulated.content.blocks.merging_glue.MergingGlueBlockEntity;
import dev.simulated_team.simulated.index.SimBlocks;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.Cover.Panel;
import io.github.mindbound.createaerospace.airframe.Cover.Place;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Station;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cell.Pieces;
import io.github.mindbound.createaerospace.gametest.HullGameTests.Body;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.at;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** Bodies that are changed after they got their hull: joined, cut, pulled, covered anew, in flight and on the ground; and what is put into their openings. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HullChangeGameTests {

    private HullChangeGameTests() {}

    private static final int LAID = 2 * LOOKED;
    private static final Item COVER = AerospaceRegistry.AIRFRAME_COVER.get(), SPACER = AerospaceRegistry.AIRFRAME_SPACER_ITEM.get();
    private static final Outline CABIN = new Outline(56, 56, 14, 10, -4);

    /** That all closed skin of these frames is drawn by the cells of their hull, once. */
    private static void assertWhole(GameTestHelper helper, List<AirframeBlockEntity> body, String what) {
        ServerLevel level = helper.getLevel();
        double ought = 0, is = 0;
        for (AirframeBlockEntity f : body) {
            double[] sum = {0, 0};
            Hull.panels(new Station(BlockPos.ZERO, Look.of(f)), (p, panel, part) -> sum[0] += f.getData().cover().side(panel.one()).at(panel.place()).open() ? 0 : Pieces.middle(part, new Vector3d()));
            for (BlockPos p : Hull.laidBy(level, f.getBlockPos())) {
                ((CellBlockEntity) level.getBlockEntity(p)).pieces().skins().stream().filter(k -> k.isSkin() && k.seen() && p.offset(k.owner()).equals(f.getBlockPos())).forEach(k -> sum[1] += Pieces.middle(k.sheet(), new Vector3d()));
            }
            ought += sum[0];
            is += sum[1];
        }
        assertTrue(helper, body.stream().allMatch(AirframeBlockEntity::isWalled) && ought > 10 && Math.abs(ought - is) < 0.01, what + ": " + is + " square blocks of skin of " + ought);
    }

    /** The same, and that no water gets in. */
    private static void assertClosed(GameTestHelper helper, List<AirframeBlockEntity> body, String what) {
        assertWhole(helper, body, what);
        ServerLevel level = helper.getLevel();
        BlockPos in = body.getFirst().getBlockPos().relative(Direction.EAST, 2).above();
        assertTrue(helper, !HullGameTests.isWet(level, in, 14), what + ": water gets in " + HullGameTests.way(level, in, 14).stream().map(p -> p.subtract(in).toShortString() + " " + level.getBlockState(p)).toList());
    }

    /**
     * In flight as on the ground: a light body joined to a solid one by a block of the row gets its hull and its look; a body that loses its last frame or a block of its row to a player closes there; hoops pulled larger
     * leave no gap; and covers on bare hoops make a solid skin.
     */
    @GameTest(template = FIELD, timeoutTicks = 500)
    public static void aBodyChangedInFlightStaysClosed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AirframeData hoop = HullGameTests.data(CABIN, null, null);
        Body half = new Body("half a body", 5, Map.of(0, hoop, 4, hoop)), cabin = HullGameTests.BODIES.getFirst();
        List<BlockPos> first = new ArrayList<>(); // of each body; those with an even number are to fly
        List<List<AirframeBlockEntity>> aboard = new ArrayList<>();
        List<ServerSubLevel[]> crafts = new ArrayList<>();
        for (int k = 0; k < 10; k++) {
            BlockPos on = helper.absolutePos(new BlockPos(6, 20 + 22 * k, 12));
            first.add(on);
            aboard.add(new ArrayList<>());
            crafts.add(new ServerSubLevel[] {null});
            if (k / 2 == 0) {
                half.build(level, on).forEach(f -> Hull.look(f, true));
                half.build(level, on.east(6)).forEach(f -> f.setWalled(false));
            } else {
                cabin.build(level, on).forEach(f -> f.setWalled(true));
            }
            if (k / 2 == 4) {
                List.of(0, 4, 8).forEach(x -> {
                    at(level, on.east(x)).setWalled(false);
                    at(level, on.east(x)).setData(at(level, on.east(x)).getData().withCover(null));
                });
            }
        }
        helper.onEachTick(() -> {
            for (int k = 0; k < 10; k += 2) {
                HullDamageGameTests.holdStill(level, crafts.get(k), aboard.get(k));
            }
        });
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < 10; k += 2) {
                crafts.get(k)[0] = HullWorldGameTests.assemble(level, first.get(k), k == 0 ? 11 : 9, aboard.get(k));
                first.set(k, aboard.get(k).getFirst().getBlockPos());
            }
        }).thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < 10; k++) {
                BlockPos on = first.get(k);
                Clicker player = new Clicker(level, on.offset(6, 0, 4));
                switch (k / 2) {
                    case 0 -> level.setBlock(on.east(5), AerospaceRegistry.AIRFRAME_SPACER.get().defaultBlockState(), 3);
                    case 1 -> player.holds(SPACER, 1).click(on.east(8), Direction.SOUTH, Vec3.atCenterOf(on.east(8)), true);
                    case 2 -> player.gameMode.destroyBlock(on.east(6));
                    case 3 -> List.of(0, 4, 8).forEach(x -> at(level, on.east(x)).setData(at(level, on.east(x)).getData().withHoop(new Outline(88, 72, 14, 10, -4), true)));
                    default -> assertTrue(helper, HullGameTests.cover(HullGameTests.painter(level, on).holds(COVER, 9), on.east(5)).endsWith("cover.done.solid"), "not covered");
                }
            }
        }).thenIdle(60 + 2 * LAID).thenExecute(() -> {
            for (int k = 0; k < 10; k++) {
                BlockPos on = first.get(k);
                String how = List.of("joined", "its last frame taken out", "its row broken", "pulled larger", "covered").get(k / 2) + (k % 2 == 0 ? " in flight" : " on the ground");
                List<AirframeBlockEntity> body = (k / 2 == 0 ? List.of(0, 4, 6, 10) : k / 2 == 1 || k / 2 == 2 ? List.of(0, 4) : List.of(0, 4, 8)).stream().map(x -> at(level, on.east(x))).toList();
                assertClosed(helper, body, how);
                assertTrue(helper, k / 2 != 0 || body.stream().allMatch(AirframeBlockEntity::isSolid), how + " it has two looks");
                String told = HullGameTests.cover(HullGameTests.painter(level, on).holds(COVER, 9), on.east(2));
                assertTrue(helper, told.endsWith("cover.already"), how + ", with nothing to mend: " + told);
            }
        }).thenSucceed();
    }

    /**
     * In flight covers make a whole hull also of a body without a room, a thin tube or a hold full of cargo; and one whose last airframe is taken out closes in the bay before that as well, as its last hoop stands elsewhere
     * now. A new end covered at once has the body's thick look. A gap that nobody knows of is closed by a click with a cover; one that is new as the craft is put away closes when it is back.
     */
    @GameTest(template = FIELD, timeoutTicks = 500)
    public static void noCellIsMissingAfterAChange(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Body> bodies = List.of(HullGameTests.BODIES.get(4), HullGameTests.BODIES.getFirst(), HullGameTests.BODIES.get(2), HullGameTests.BODIES.getFirst(), HullGameTests.BODIES.getFirst(), HullGameTests.BODIES.getFirst(), HullGameTests.BODIES.getFirst());
        List<String> how = List.of("a thin tube covered", "a full hold covered", "a round nose that is longer, and ends sooner", "an end that was open", "mended by a cover", "put away as its last airframe was taken out", "put away as an end was pulled out");
        int all = bodies.size();
        List<BlockPos> first = new ArrayList<>();
        List<List<AirframeBlockEntity>> aboard = new ArrayList<>();
        List<ServerSubLevel[]> crafts = new ArrayList<>();
        for (int k = 0; k < all; k++) {
            BlockPos on = helper.absolutePos(new BlockPos(6, 270 + 14 * k, 12));
            first.add(on);
            aboard.add(new ArrayList<>());
            crafts.add(new ServerSubLevel[] {null});
            List<AirframeBlockEntity> body = bodies.get(k).build(level, on);
            if (k < 2) {
                body.forEach(f -> {
                    f.setWalled(false);
                    f.setData(f.getData().withCover(null));
                });
            }
            if (k == 3) {
                body.getLast().setData(body.getLast().getData().withCover(HullGameTests.with(Map.of(Place.CAP, new Panel(null, true)))));
            }
            if (k == 1) {
                Hull.room(body.stream().map(f -> new Station(f.getBlockPos(), Look.of(f))).toList()).stream().filter(level::isEmptyBlock).forEach(p -> level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 2));
            }
        }
        BlockPos thick = helper.absolutePos(new BlockPos(8, 256, 12));
        HullGameTests.BODIES.getFirst().build(level, thick);
        helper.onEachTick(() -> IntStream.range(0, all).forEach(k -> HullDamageGameTests.holdStill(level, crafts.get(k), aboard.get(k))));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < all; k++) {
                crafts.get(k)[0] = HullWorldGameTests.assemble(level, first.get(k), bodies.get(k).length(), aboard.get(k));
                first.set(k, aboard.get(k).getFirst().getBlockPos());
            }
            Hull.look(at(level, thick), true);
            Clicker player = new Clicker(level, thick.offset(-2, 0, 3));
            player.holds(AerospaceRegistry.AIRFRAME_ITEM.get(), 1).click(thick, Direction.WEST, Vec3.atCenterOf(thick).add(-0.5, 0, 0), false);
            String told = HullGameTests.cover(player.holds(COVER, 9), thick.west());
            assertTrue(helper, told.contains("cover.done"), "a new end isn't covered: " + told);
        }).thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < 2; k++) {
                String told = HullGameTests.cover(HullGameTests.painter(level, first.get(k)).holds(COVER, 9), first.get(k));
                assertTrue(helper, told.endsWith("cover.done.solid"), how.get(k) + ": " + told);
            }
            AirframeBlockEntity nose = aboard.get(2).getFirst(), end = aboard.get(3).getLast();
            nose.setData(new AirframeData(nose.getData().hoop(), true, null, new AirframeData.End(44, HullGameTests.round(1)), nose.getData().cover(), null));
            level.setBlock(aboard.get(2).getLast().getBlockPos(), AerospaceRegistry.AIRFRAME_SPACER.get().defaultBlockState(), 3);
            List<BlockPos> cap = Hull.laidBy(level, end.getBlockPos()).stream().filter(p -> p.getX() > end.getBlockPos().getX()).toList();
            assertTrue(helper, cap.size() > 8, "an open end has no cells");
            cap.forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2)); // as if they had come off
            at(level, first.get(6).east(8)).setData(new AirframeData(CABIN, true, new AirframeData.End(40, new Outline(24, 24, 6, 6, 4)), null, Cover.CANVAS, null));
            for (int k : new int[] {4, 5, 6}) { // the craft is put away right then
                BlockPos last = first.get(k).east(k == 6 ? 8 : 4);
                BlockState state = level.getBlockState(last);
                CompoundTag tag = at(level, last).saveWithFullMetadata(level.registryAccess());
                if (k == 4) {
                    tag.remove("Bays"); // by an Aerospace that didn't save them: nobody knows of the new end then
                }
                if (k != 6) {
                    level.setBlock(last.east(4), AerospaceRegistry.AIRFRAME_SPACER.get().defaultBlockState(), 3);
                }
                level.removeBlockEntity(last);
                level.setBlockEntity(BlockEntity.loadStatic(last, state, tag, level.registryAccess()));
                aboard.get(k).add(at(level, last));
            }
        }).thenIdle(LAID).thenExecute(() -> aboard.get(3).getLast().setData(aboard.get(3).getLast().getData().withCover(Cover.CANVAS))).thenIdle(60 + LAID).thenExecute(() -> {
            aboard.get(2).removeIf(AirframeBlockEntity::isRemoved);
            BlockPos on = first.get(4);
            assertTrue(helper, HullGameTests.isWet(level, on.offset(2, 1, 0), 14), "there is no gap");
            String mended = HullGameTests.cover(HullGameTests.painter(level, on).holds(COVER, 9), on.east(2));
            assertTrue(helper, mended.endsWith("cover.mended"), "a click with a cover on a hull with a gap: " + mended);
            IntStream.range(0, all).forEach(k -> assertWhole(helper, aboard.get(k), how.get(k)));
            List.of(2, 3, 4, 5, 6).forEach(k -> assertClosed(helper, aboard.get(k), how.get(k)));
            for (int x : new int[] {-1, 0, 4, 8}) {
                assertTrue(helper, at(level, thick.east(x)).isWalled() && at(level, thick.east(x)).isSolid(), "with a new end the frame at " + x + " has lost the thick look");
            }
        }).thenSucceed();
    }

    /** What a player has broken out of a skin is whole again: of a cell that two bodies share for both, whichever is mended; and once other covers are put on, in flight as well. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aCutCellIsWholeAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AirframeData round = HullGameTests.data(HullGameTests.round(3), null, null);
        Body tube = new Body("a tube", 5, Map.of(0, round, 4, round));
        BlockPos a = helper.absolutePos(new BlockPos(6, 40, 10)), b = a.south(2), sky = helper.absolutePos(new BlockPos(6, 70, 12)), cut = new BlockPos(6, 1, 2);
        List<AirframeBlockEntity> one = tube.build(level, a), other = tube.build(level, b);
        HullGameTests.BODIES.getFirst().build(level, sky);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        helper.onEachTick(() -> HullDamageGameTests.holdStill(level, craft, aboard));
        Consumer<String> both = when -> {
            for (List<AirframeBlockEntity> body : List.of(one, other)) {
                assertTrue(helper, body.stream().flatMap(f -> Hull.laidBy(level, f.getBlockPos()).stream()).noneMatch(p -> ((CellBlockEntity) level.getBlockEntity(p)).isCut()
                        || ((CellBlockEntity) level.getBlockEntity(p)).pieces().skins().stream().anyMatch(k -> k.kind() == Pieces.Kind.OPEN)), when + " the " + (body == one ? "first" : "second") + " body has a hole");
            }
        };
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            craft[0] = HullWorldGameTests.assemble(level, sky, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
            both.accept("whole");
            new Clicker(level, a.north(3)).gameMode.destroyBlock(HullGameTests.cells(level, a, 5, Direction.EAST).values().stream().filter(c -> c.getBlockPos().getX() == a.getX() + 2 && c.getBlockState().getValue(CellBlock.DEPTH) > 0
                    && c.pieces().skins().stream().filter(k -> k.isSkin() && k.seen()).map(k -> c.getBlockPos().offset(k.owner()).getZ()).distinct().count() == 2).findFirst().orElseThrow().getBlockPos());
        }).thenIdle(LAID).thenExecute(() -> {
            String told = HullGameTests.cover(HullGameTests.painter(level, a).holds(COVER, 9), a.east(2));
            assertTrue(helper, told.endsWith("cover.mended"), "mended: " + told);
            Hull.cut(level, up[0].offset(cut));
        }).thenIdle(LAID).thenExecute(() -> {
            both.accept("mended on the first");
            assertTrue(helper, HullGameTests.isWet(level, up[0].offset(2, 1, 0), 9), "nothing is cut");
            List.of(4, 8).forEach(x -> at(level, up[0].east(x)).setData(at(level, up[0].east(x)).getData().withCover(null)));
        }).thenIdle(LAID).thenExecute(() -> at(level, up[0]).setData(at(level, up[0]).getData().withCover(null))).thenIdle(LAID).thenExecute(() -> {
            String told = HullGameTests.cover(HullGameTests.painter(level, sky).holds(COVER, 9), up[0].east(5));
            assertTrue(helper, told.endsWith("cover.done.solid"), "covered: " + told);
        }).thenIdle(LAID).thenExecute(() -> assertClosed(helper, aboard, "covered anew")).thenSucceed();
    }

    /**
     * Who stands in a cabin walks out through an opened side, also with the hoops as they come; a door set into it stays there, on the edge of the skin under it, and a hoop nobody has pulled doesn't grow
     * round it.
     */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aDoorStandsInItsOpening(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> ons = List.of(helper.absolutePos(new BlockPos(6, 100, 12)), helper.absolutePos(new BlockPos(6, 120, 12)), helper.absolutePos(new BlockPos(6, 140, 12)));
        for (BlockPos on : ons) {
            List<AirframeBlockEntity> frames = AirframeGameTests.row(level, on, 9, 0, 4, 8);
            BlockPos.betweenClosed(on.offset(0, 0, -1), on.offset(8, 0, 1)).forEach(p -> {
                if (p.getZ() != on.getZ()) {
                    level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 3);
                }
            });
            if (on != ons.getFirst()) {
                frames.forEach(f -> f.setData(new AirframeData(new Outline(56, 64, 6, 6, on == ons.getLast() ? -12 : -4), true, null, null)));
            }
        }
        List<Outline> hoops = new ArrayList<>();
        helper.startSequence().thenIdle(LAID).thenExecute(() -> ons.forEach(on -> HullGameTests.cover(new Clicker(level, on.offset(4, 1, 3)).holds(COVER, 9), on.east(2)))).thenIdle(LAID).thenExecute(() -> ons.forEach(on -> {
            Map<Place, Panel> open = Map.of(Place.LEFT, new Panel(null, true), Place.LEFT_LOW, new Panel(null, true), Place.RIGHT, new Panel(null, true), Place.RIGHT_LOW, new Panel(null, true));
            List.of(0, 4, 8).forEach(x -> at(level, on.east(x)).setData(at(level, on.east(x)).getData().withCover(HullGameTests.with(open))));
            hoops.add(at(level, on.east(4)).getData().hoop());
        })).thenIdle(LAID).thenExecute(() -> ons.forEach(on -> {
            Clicker player = new Clicker(level, on.offset(2, 1, 5));
            player.setPos(on.getX() + 2.5, on.getY() + 1, on.getZ() + 0.5);
            for (int k = 0; k < 40; k++) {
                player.move(MoverType.SELF, new Vec3(0, 0, 0.1));
            }
            assertTrue(helper, player.getBbHeight() == 1.8F && player.getZ() - on.getZ() > 4, "one bumps into the hull at " + (player.getZ() - on.getZ()));
            player.setPos(on.getX() + 2.5, on.getY() + 1, on.getZ() + 5.5);
            player.holds(Items.OAK_DOOR, 2).click(on.offset(2, -1, 2), Direction.UP, Vec3.atCenterOf(on.offset(2, -1, 2)), false);
            assertTrue(helper, player.left() == 1 && level.getBlockState(on.offset(2, 0, 2)).is(Blocks.OAK_DOOR), "no door goes in: " + level.getBlockState(on.offset(2, 0, 2)));
        })).thenIdle(3 * LAID).thenExecute(() -> ons.forEach(on -> {
            assertTrue(helper, level.getBlockState(on.offset(2, 0, 2)).is(Blocks.OAK_DOOR) && level.getBlockState(on.offset(2, 1, 2)).is(Blocks.OAK_DOOR), "the door fell out, over " + level.getBlockState(on.offset(2, -1, 2)));
            assertTrue(helper, level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(8)).isEmpty(), "something dropped");
            assertTrue(helper, at(level, on.east(4)).getData().hoop().equals(hoops.get(ons.indexOf(on))), "the hoop grew round the door: " + at(level, on.east(4)).getData().hoop());
        })).thenSucceed();
    }

    /** A light skin closes at a hit, whether it was solid before or not; of a solid one a frame that was shot away needs a cover, and with it every hole in the body closes. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void aHitOnALightSkinLeavesNoOpenEnd(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos light = helper.absolutePos(new BlockPos(6, 150, 12)), solid = helper.absolutePos(new BlockPos(6, 175, 12)), far = solid.offset(10, 1, 2), near = solid.offset(2, 1, 2);
        AirframeData hoop = HullGameTests.data(CABIN, null, null);
        HullGameTests.BODIES.getFirst().build(level, light);
        new Body("a long cabin", 13, Map.of(0, hoop, 4, hoop, 8, hoop, 12, hoop)).build(level, solid);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, HullGameTests.cells(level, light, 9, Direction.EAST).size() > 100, "it wasn't solid");
            Hull.turn(level, at(level, light), false);
        }).thenIdle(LAID).thenExecute(() -> {
            HullDamageGameTests.shoot(level, light.east(8));
            List.of(far, near, solid.east(4)).forEach(p -> HullDamageGameTests.shoot(level, p));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, !(level.getBlockEntity(light.east(8)) instanceof AirframeBlockEntity) && List.of(0, 4).stream().noneMatch(x -> at(level, light.east(x)).getData().cover().side(true).at(Place.CAP).open()
                    || at(level, light.east(x)).getData().cover().side(false).at(Place.CAP).open()), "a light body has an open end");
            level.setBlock(solid.east(4), AirframeGameTests.EAST, 3);
            at(level, solid.east(4)).setData(new AirframeData(CABIN, true, null, null, null, null));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, level.isEmptyBlock(far) && level.isEmptyBlock(near), "no holes");
            Clicker player = HullGameTests.painter(level, solid);
            String told = HullGameTests.cover(player.holds(COVER, 9), solid.east(6));
            assertTrue(helper, told.endsWith("cover.done.solid") && player.left() == 8, "covered: " + told + ", " + player.left() + " covers left");
        }).thenIdle(LAID).thenExecute(() -> assertClosed(helper, List.of(0, 4, 8, 12).stream().map(x -> at(level, solid.east(x))).toList(), "one click with a cover")).thenSucceed();
    }

    /** With a cover nobody mends a body that stands where they may not build. */
    @GameTest(template = FIELD, timeoutTicks = 100)
    public static void nobodyMendsWhatIsNotTheirs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 200, 12)), hole = on.offset(2, 1, 2);
        HullGameTests.BODIES.getFirst().build(level, on);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> HullDamageGameTests.shoot(level, hole)).thenIdle(LAID).thenExecute(() -> {
            double size = level.getWorldBorder().getSize();
            level.getWorldBorder().setSize(1);
            String told = HullGameTests.cover(HullGameTests.painter(level, on).holds(COVER, 9), on.east(5));
            level.getWorldBorder().setSize(size);
            assertTrue(helper, !told.endsWith("mended"), "where one may not build it is mended: " + told);
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, level.isEmptyBlock(hole), "the hole is closed")).thenSucceed();
    }

    /** A schematicannon with its settings as they come prints all that goes through a solid hull, though the hull is there first. */
    @GameTest(template = FIELD, timeoutTicks = 4000)
    public static void aCannonPrintsWhatGoesThroughAHull(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3i size = new Vec3i(13, 9, 11);
        BlockPos corner = helper.absolutePos(new BlockPos(4, 40, 7)), on = corner.offset(2, 4, 5), to = corner.above(20), gun = to.offset(6, 4, 13);
        level.setChunkForced(gun.getX() >> 4, gun.getZ() >> 4, true);
        HullGameTests.BODIES.getFirst().build(level, on);
        BlockPos.betweenClosed(3, 0, -5, 5, 0, 5).forEach(p -> {
            if (p.getZ() != 0) {
                level.setBlock(on.offset(p), AerospaceRegistry.AERO_PANEL.get().defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
            }
        });
        List.of(2, -2).forEach(z -> level.setBlock(on.offset(1, 1, z), Blocks.OAK_PLANKS.defaultBlockState(), 3));
        Supplier<SchematicannonBlockEntity> cannon = () -> (SchematicannonBlockEntity) level.getBlockEntity(gun);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            ItemStack schematic = SpoolGameTests.export(level, "hull_cannon.nbt", corner, size, to, Rotation.NONE, Mirror.NONE);
            level.setBlock(gun, AllBlocks.SCHEMATICANNON.getDefaultState(), 3);
            level.setBlock(gun.above(), AllBlocks.CREATIVE_CRATE.getDefaultState(), 3);
            cannon.get().inventory.setStackInSlot(0, schematic);
            cannon.get().inventory.setStackInSlot(4, new ItemStack(Items.GUNPOWDER, 64));
            cannon.get().state = SchematicannonBlockEntity.State.RUNNING;
        }).thenIdle(40).thenWaitUntil(() -> assertTrue(helper, cannon.get().state == SchematicannonBlockEntity.State.STOPPED, "still printing: " + cannon.get().statusMsg)).thenIdle(LAID).thenExecute(() -> {
            List<String> other = BlockPos.betweenClosedStream(BlockPos.ZERO, new BlockPos(size).offset(-1, -1, -1)).filter(p -> !level.getBlockState(corner.offset(p)).is(level.getBlockState(to.offset(p)).getBlock()))
                    .map(p -> p.toShortString() + ": " + level.getBlockState(to.offset(p)) + " in place of " + level.getBlockState(corner.offset(p)).getBlock()).toList();
            assertTrue(helper, other.isEmpty(), "the copy has " + other);
            assertTrue(helper, HullGameTests.cells(level, to.offset(2, 4, 5), 9, Direction.EAST).size() > 80, "it has no hull");
        }).thenSucceed();
    }

    /** A skin made solid in flight is as whole as on the ground, wherever its craft lies in its plot: Sable gives a craft new chunks only right beside its blocks. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHullReachesPastTheChunksOfItsCraft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        AirframeData.End nose = new AirframeData.End(40, new Outline(24, 24, 6, 6, 4));
        List<BlockPos> row = IntStream.range(0, 9).mapToObj(on::east).toList();
        for (boolean wide : new boolean[] {true, false}) {
            Runnable build = () -> HullGameTests.BODIES.getFirst().build(level, on).forEach(f -> {
                boolean last = f.getBlockPos().equals(on.east(8)) && !wide, one = AeroPanelFrame.axes(f.getBlockState()).v() == Direction.EAST;
                f.setData(new AirframeData(wide ? new Outline(112, 88, 20, 14, -4) : CABIN, true, last && one ? nose : null, last && !one ? nose : null, Cover.CANVAS, null));
                f.setWalled(false);
            });
            build.run();
            Hull.turn(level, at(level, on), true);
            Set<BlockPos> whole = HullGameTests.cells(level, on, 9, Direction.EAST).keySet().stream().map(p -> p.subtract(on)).collect(Collectors.toSet());
            assertTrue(helper, whole.size() > 100, "no hull on the ground");
            HullGameTests.clear(level, on, 9, Direction.EAST);
            for (int off = 1; off < 16; off += 2) {
                build.run();
                SubLevelAssemblyHelper.assembleBlocks(level, wide ? on.north(off) : on.east(off), row, BoundingBox3i.from(row));
                ServerSubLevel craft = (ServerSubLevel) SubLevelContainer.getContainer(level).getAllSubLevels().getLast();
                var box = craft.getPlot().getBoundingBox();
                BlockPos up = BlockPos.betweenClosedStream(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()).filter(q -> level.getBlockEntity(q) instanceof AirframeBlockEntity).findFirst().orElseThrow().immutable();
                Hull.turn(level, at(level, up), true);
                Set<BlockPos> there = HullGameTests.cells(level, up, 9, Direction.EAST).keySet().stream().map(p -> p.subtract(up)).collect(Collectors.toSet());
                assertTrue(helper, there.containsAll(whole), (wide ? "a wide body" : "a body with a nose") + ", moved by " + off + ": " + (whole.size() - there.size()) + " of " + whole.size() + " blocks of its hull are missing");
                craft.markRemoved(); // sixteen in one place keep Sable's engine busy for minutes
            }
        }
        helper.succeed();
    }

    /** A hoop nobody has pulled goes round the wall that a body stands at; once that stays behind, the smaller one is closed, too. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void aHoopThatShrinksAboardLeavesNoGap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        AirframeData free = new AirframeData(AirframeData.DEFAULT.hoop(), false, null, null, Cover.CANVAS, null);
        BlockPos.betweenClosed(on.offset(3, 1, 0), on.offset(5, 2, 0)).forEach(p -> level.setBlock(p, Blocks.BARREL.defaultBlockState(), 3));
        BlockPos.betweenClosed(on.offset(0, 0, 1), on.offset(8, 1, 2)).forEach(p -> level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 3)); // which no craft takes along here
        List<AirframeBlockEntity> aboard = new ArrayList<>(), ground = new Body("free", 9, Map.of(0, free, 4, free, 8, free)).build(level, on);
        ServerSubLevel[] craft = {null};
        int[] wide = {0};
        boolean[] all = {false}; // at first only the ends look round, and the body is laid while the hoop between them is still the ground's
        helper.onEachTick(() -> HullDamageGameTests.holdStill(level, craft, all[0] || aboard.isEmpty() ? aboard : new ArrayList<>(List.of(aboard.getFirst(), aboard.getLast()))));
        helper.startSequence().thenIdle(3 * LAID).thenExecute(() -> {
            wide[0] = ground.getFirst().getData().hoop().width();
            craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard);
            BlockPos.betweenClosed(on.offset(0, 0, 1), on.offset(8, 1, 2)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 3)); // as good as flown away
        }).thenIdle(LAID).thenExecute(() -> all[0] = true).thenIdle(3 * LAID).thenExecute(() -> {
            assertTrue(helper, aboard.size() == 3 && aboard.stream().allMatch(f -> f.getData().hoop().width() < wide[0]), "aboard the hoops are as wide as with the wall, " + wide[0]);
            assertClosed(helper, aboard, "with smaller hoops than on the ground");
        }).thenSucceed();
    }

    /**
     * In flight: a hoop pulled larger beside one that was pulled away from it, so that the bay between them goes on past that one's frame; a narrow frame between two wide ones swapped for a spacer; one put in there, that
     * takes away the room a hoop beside it had. The hull closes wherever its skin runs now.
     */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void hoopsMoveInFlight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Outline small = new Outline(24, 56, 0, 0, -4), wide = new Outline(80, 56, 0, 0, -4);
        AirframeData narrow = HullGameTests.data(small, null, null), big = HullGameTests.data(wide, null, null), aside = HullGameTests.data(wide, null, null, 24);
        List<Body> bodies = List.of(new Body("beside a hoop further off", 9, Map.of(0, narrow, 4, aside, 8, big)), new Body("without its waist", 9, Map.of(0, big, 4, narrow, 8, big)), new Body("with a frame more", 13, Map.of(0, narrow, 4, aside, 12, big)), new Body("pulled along the row", 9, Map.of(0, narrow, 4, big, 8, big)), new Body("that ends a pixel inside its last cell", 5, Map.of(0, narrow, 4, HullGameTests.data(wide, null, null, 7))));
        List<BlockPos> first = new ArrayList<>();
        List<List<AirframeBlockEntity>> aboard = new ArrayList<>();
        List<ServerSubLevel[]> crafts = new ArrayList<>();
        for (Body b : bodies) {
            first.add(helper.absolutePos(new BlockPos(6, 60 + 22 * first.size(), 12)));
            aboard.add(new ArrayList<>());
            crafts.add(new ServerSubLevel[] {null});
            b.build(level, first.getLast());
        }
        helper.onEachTick(() -> IntStream.range(0, 5).forEach(k -> HullDamageGameTests.holdStill(level, crafts.get(k), aboard.get(k))));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < 5; k++) {
                crafts.get(k)[0] = HullWorldGameTests.assemble(level, first.get(k), bodies.get(k).length(), aboard.get(k));
                first.set(k, aboard.get(k).getFirst().getBlockPos());
            }
        }).thenIdle(LAID).thenExecute(() -> {
            at(level, first.get(0)).setData(big);
            at(level, first.get(4)).setData(big);
            level.setBlock(first.get(1).east(4), AerospaceRegistry.AIRFRAME_SPACER.get().defaultBlockState(), 3);
            new Clicker(level, first.get(2).offset(6, 0, 4)).holds(AerospaceRegistry.AIRFRAME_ITEM.get(), 1).click(first.get(2).east(6), Direction.SOUTH, Vec3.atCenterOf(first.get(2).east(6)), false);
            aboard.get(2).add(at(level, first.get(2).east(6)));
            aboard.get(2).getLast().setData(big);
            AirframeBlockEntity f = at(level, first.get(3).east(4));
            f.setData(HullGameTests.data(wide, null, null, AeroPanelFrame.axes(f.getBlockState()).v() == Direction.EAST ? -24 : 24));
        }).thenIdle(2 * LAID).thenExecute(() -> {
            for (int k = 0; k < 5; k++) {
                BlockPos on = first.get(k);
                assertClosed(helper, (k == 0 || k == 3 ? List.of(0, 4, 8) : k == 1 ? List.of(0, 8) : k == 4 ? List.of(0, 4) : List.of(0, 4, 6, 12)).stream().map(x -> at(level, on.east(x))).toList(), bodies.get(k).name());
            }
        }).thenSucceed();
    }

    /** A door three blocks wide and high has gone back in flight: the panels close without a gap, also in its middle, of which no cell is told. */
    @GameTest(template = FIELD, timeoutTicks = 500)
    public static void aWideDoorLeavesNoGap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        List<BlockPos> door = BlockPos.betweenClosedStream(new BlockPos(5, 0, 2), new BlockPos(7, 2, 2)).map(BlockPos::immutable).toList();
        Consumer<Boolean> open = is -> List.of(aboard.get(1), aboard.get(2)).forEach(f -> f.setData(f.getData().withCover(is ? HullGameTests.with(Map.of(Place.UPPER_LEFT, new Panel(null, true), Place.UPPER_RIGHT, new Panel(null, true), Place.LEFT, new Panel(null, true), Place.LEFT_LOW, new Panel(null, true), Place.RIGHT, new Panel(null, true), Place.RIGHT_LOW, new Panel(null, true))) : Cover.CANVAS)));
        Consumer<BlockState> signal = s -> door.forEach(p -> level.setBlock(aboard.getFirst().getBlockPos().offset(p).south(3), s, 3));
        helper.onEachTick(() -> HullDamageGameTests.holdStill(level, craft, aboard));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard)).thenIdle(LAID).thenExecute(() -> {
            open.accept(true);
            for (BlockPos p : door) {
                BlockPos at = aboard.getFirst().getBlockPos().offset(p);
                level.setBlock(at.south(2), Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.NORTH), 3);
                level.setBlock(at.south(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
        }).thenIdle(2 * LAID).thenExecute(() -> signal.accept(Blocks.REDSTONE_BLOCK.defaultBlockState())).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, door.stream().allMatch(p -> level.getBlockState(aboard.getFirst().getBlockPos().offset(p)).is(Blocks.OAK_PLANKS)), "the door isn't shut: " + door.stream().map(p -> level.getBlockState(aboard.getFirst().getBlockPos().offset(p)).getBlock()).toList());
            signal.accept(Blocks.GLASS.defaultBlockState());
        }).thenIdle(2 * LAID).thenExecute(() -> {
            assertTrue(helper, door.stream().allMatch(p -> CellBlock.isCell(level.getBlockState(aboard.getFirst().getBlockPos().offset(p)))), "where the door was there is " + door.stream().map(p -> level.getBlockState(aboard.getFirst().getBlockPos().offset(p)).getBlock()).toList());
            open.accept(false);
        }).thenIdle(LAID).thenExecute(() -> {
            assertClosed(helper, aboard, "after a wide door");
        }).thenSucceed();
    }

    /** What stands open lets a piston's door through, on the ground and in flight, as often as it goes: an open panel, and a hole that a player has made; and the floor over the ground is back when the piston has gone. Closed skin stops it. */
    @GameTest(template = FIELD, timeoutTicks = 700)
    public static void aPistonDoorGoesThroughAnOpenPanel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos home = helper.absolutePos(new BlockPos(6, 60, 12)), wall = new BlockPos(6, 1, 2), floor = new BlockPos(4, 0, 1);
        List<String> names = List.of("a panel", "a hole", "a closed wall", "a panel aboard", "a hole aboard", "a closed wall aboard");
        List<BlockPos> on = new ArrayList<>(IntStream.range(0, 6).mapToObj(k -> home.above(20 * k)).toList());
        List<ServerSubLevel[]> crafts = List.of(new ServerSubLevel[1], new ServerSubLevel[1], new ServerSubLevel[1]);
        List<List<AirframeBlockEntity>> aboard = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (int k = 0; k < 6; k++) {
            BlockPos at = on.get(k);
            if (k < 3) {
                BlockPos.betweenClosed(at.offset(-3, -1, -5), at.offset(11, -1, 5)).forEach(p -> level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2));
            }
            HullGameTests.BODIES.getFirst().build(level, at);
            level.setBlock(at.offset(6, 1, 0), Blocks.STICKY_PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.SOUTH), 3);
            level.setBlock(at.offset(6, 1, 1), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            level.setBlock(at.offset(6, 2, 0), Blocks.GLASS.defaultBlockState(), 3); // where the signal comes from
        }
        helper.onEachTick(() -> IntStream.range(0, 3).forEach(k -> HullDamageGameTests.holdStill(level, crafts.get(k), aboard.get(k))));
        List<Set<BlockPos>> was = new ArrayList<>();
        GameTestSequence steps = helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            for (int k = 3; k < 6; k++) {
                crafts.get(k - 3)[0] = HullWorldGameTests.assemble(level, on.get(k), 9, aboard.get(k - 3));
                on.set(k, aboard.get(k - 3).getFirst().getBlockPos());
            }
        }).thenIdle(LAID).thenExecute(() -> {
            for (BlockPos at : on) {
                int k = on.indexOf(at) % 3;
                if (k == 0) {
                    for (int x : new int[] {4, 8}) {
                        AirframeBlockEntity f = at(level, at.east(x));
                        f.setData(f.getData().withCover(HullGameTests.with(Map.of(Place.LEFT, new Panel(null, true), Place.LEFT_LOW, new Panel(null, true), Place.RIGHT, new Panel(null, true), Place.RIGHT_LOW, new Panel(null, true)))));
                    }
                } else if (k == 1) {
                    new Clicker(level, at.offset(6, 1, 5)).gameMode.destroyBlock(at.offset(wall));
                }
            }
            level.setBlock(on.getFirst().offset(floor).west(), Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST), 3);
        }).thenIdle(2 * LAID).thenExecute(() -> {
            on.forEach(at -> was.add(HullGameTests.cells(level, at, 9, Direction.EAST).keySet().stream().map(p -> p.subtract(at)).filter(p -> !p.equals(wall)).collect(Collectors.toSet())));
            assertTrue(helper, was.getFirst().contains(floor), "there is no floor over the ground");
        });
        for (int n = 0; n < 6; n++) {
            boolean out = n % 2 == 0;
            steps = steps.thenExecute(() -> {
                on.forEach(at -> level.setBlock(at.offset(6, 2, 0), (out ? Blocks.REDSTONE_BLOCK : Blocks.GLASS).defaultBlockState(), 3));
                level.setBlock(on.getFirst().offset(floor).offset(-1, -1, 0), (out ? Blocks.REDSTONE_BLOCK : Blocks.BEDROCK).defaultBlockState(), 3); // from below: over it the floor goes on
            }).thenIdle(2 * LAID).thenExecute(() -> {
                for (int k = 0; k < 6; k++) {
                    BlockPos at = on.get(k);
                    BlockState there = level.getBlockState(at.offset(wall));
                    boolean shut = k % 3 == 2;
                    String what = names.get(k) + (out ? ", the door shut: " : ", the door open: ");
                    assertTrue(helper, level.getBlockState(at.offset(6, 1, out && !shut ? 2 : 1)).is(Blocks.OAK_PLANKS), what + "the planks are elsewhere, in the wall is " + there);
                    assertTrue(helper, out && !shut || (shut ? CellBlock.isCell(there) && there.getValue(CellBlock.DEPTH) > 0 : there.isAir() || CellBlock.isCell(there) && there.getValue(CellBlock.DEPTH) == 0), what + "in the wall is " + there);
                    Set<BlockPos> now = HullGameTests.cells(level, at, 9, Direction.EAST).keySet().stream().map(p -> p.subtract(at)).filter(p -> !p.equals(wall)).collect(Collectors.toSet()), then = new HashSet<>(was.get(k));
                    if (k == 0 && out) {
                        assertTrue(helper, then.remove(floor) && then.add(floor.above()) && level.getBlockState(at.offset(floor)).is(Blocks.PISTON_HEAD), what + "a piston along the floor is stopped by " + level.getBlockState(at.offset(floor)));
                    }
                    assertTrue(helper, now.equals(then), what + "the hull has " + now.size() + " cells of " + then.size() + ", not at " + then.stream().filter(p -> !now.contains(p)).toList() + ", but at " + now.stream().filter(p -> !then.contains(p)).toList());
                }
            });
        }
        steps.thenSucceed();
    }

    /** Two crafts joined in flight by Simulated's merging glue are one closed body. */
    @GameTest(template = FIELD, timeoutTicks = 500, batch = "hull_glue")
    public static void twoCraftsJoinedAreClosed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AirframeData hoop = HullGameTests.data(CABIN, null, null);
        BlockPos a = helper.absolutePos(new BlockPos(6, 60, 12)), b = a.east(14);
        IntStream.range(-1, 4).forEach(x -> level.setChunkForced((a.getX() >> 4) + x, a.getZ() >> 4, true));
        new Body("one", 7, Map.of(0, hoop, 4, hoop)).build(level, a);
        new Body("another", 7, Map.of(2, hoop, 6, hoop)).build(level, b);
        List<AirframeBlockEntity> all = new ArrayList<>();
        List<ServerSubLevel> crafts = new ArrayList<>();
        helper.onEachTick(() -> {
            all.removeIf(AirframeBlockEntity::isRemoved);
            all.forEach(f -> AirframeGameTests.tick(level, f));
            crafts.stream().filter(c -> !c.isRemoved()).forEach(c -> HullWorldGameTests.fly(c, new Vector3d(), new Vector3d()));
        });
        helper.startSequence().thenIdle(2 * LAID).thenExecute(() -> {
            BlockPos[] ends = {null, null};
            for (BlockPos p : List.of(a, b)) {
                List<AirframeBlockEntity> aboard = new ArrayList<>();
                crafts.add(HullWorldGameTests.assemble(level, p, 7, aboard));
                all.addAll(aboard);
                ends[p == a ? 0 : 1] = p == a ? aboard.getFirst().getBlockPos().east(7) : aboard.getFirst().getBlockPos().west(3);
            }
            level.setBlock(ends[0], SimBlocks.MERGING_GLUE.getDefaultState().setValue(MergingGlueBlock.FACING, Direction.EAST), 3);
            level.setBlock(ends[1], SimBlocks.MERGING_GLUE.getDefaultState().setValue(MergingGlueBlock.FACING, Direction.WEST), 3);
            MergingGlueBlockEntity one = (MergingGlueBlockEntity) level.getBlockEntity(ends[0]), other = (MergingGlueBlockEntity) level.getBlockEntity(ends[1]);
            one.setPartnerPos(ends[1]);
            other.setPartnerPos(ends[0]);
            one.startControlling(other);
        }).thenWaitUntil(() -> assertTrue(helper, crafts.stream().filter(c -> !c.isRemoved()).count() == 1, "they aren't joined")).thenExecute(() -> {
            var box = crafts.stream().filter(c -> !c.isRemoved()).findFirst().orElseThrow().getPlot().getBoundingBox();
            all.clear();
            BlockPos.betweenClosedStream(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()).filter(q -> level.getBlockEntity(q) instanceof AirframeBlockEntity).map(q -> at(level, q)).forEach(all::add);
            all.sort(Comparator.comparing(f -> f.getBlockPos().getX()));
            assertTrue(helper, all.size() == 4, all.size() + " frames");
        }).thenIdle(3 * LAID).thenExecute(() -> assertClosed(helper, all, "joined by glue")).thenSucceed();
    }
}
