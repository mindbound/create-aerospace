package io.github.mindbound.createaerospace.gametest;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.gametest.HullGameTests.Body;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.EAST;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.SPACER;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.STONE;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.at;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** What a hull keeps while one of its frames is saved, printed, pulled, swapped or taken out, and when only a part of its body is there or may be changed. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HullKeepsGameTests {

    private HullKeepsGameTests() {}

    private static final int LAID = 2 * LOOKED;
    private static final Item COVER = AerospaceRegistry.AIRFRAME_COVER.get();

    /** That the cells of a body along x draw just its skin, and no water gets in. */
    private static void assertWhole(GameTestHelper helper, List<AirframeBlockEntity> body, int length, String what) {
        BlockPos on = body.getFirst().getBlockPos();
        HullGameTests.assertDraws(helper, body.stream().flatMap(f -> HullGameTests.skin(Look.of(f), f.getBlockPos()).stream()).toList(), HullGameTests.cells(helper.getLevel(), on, length, Direction.EAST), what);
        assertTrue(helper, !HullGameTests.isWet(helper.getLevel(), on.offset(1, 1, 0), 9), what + ": water gets in");
    }

    /** A frame comes back from its save with all it knows of its hull; a schematic prints it as solid and as thick as it was, also over another one. */
    @GameTest(template = FIELD)
    public static void aFrameKnowsItsHullAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 20, 6));
        AirframeBlockEntity f = AirframeGameTests.row(level, on, 1, 0).getFirst(), under = AirframeGameTests.row(level, on.south(6), 1, 0).getFirst();
        CompoundTag tag = f.saveWithFullMetadata(level.registryAccess()), safe = new CompoundTag();
        Stream.of("Walled", "Solid", "Grounded", "Renewed").forEach(k -> tag.putBoolean(k, true));
        tag.putIntArray("Bays", new int[] {0, 4});
        Stream.of("Due", "Holes").forEach(k -> tag.putLongArray(k, new long[] {new BlockPos(1, -1, 2).asLong()}));
        f.loadWithComponents(tag, level.registryAccess());
        CompoundTag again = f.saveWithFullMetadata(level.registryAccess());
        tag.getAllKeys().forEach(k -> assertTrue(helper, tag.get(k).equals(again.get(k)), "after a reload the hull has another look, holes that close, or none where the ground was that do as it lifts off: " + k + " was " + tag.get(k) + ", is " + again.get(k)));
        f.removeComponentsFromTag(again);
        assertTrue(helper, Stream.of("Grounded", "Due", "Holes", "Bays", "Renewed").noneMatch(again::contains) && again.getBoolean("Walled"), "picked up with its data it takes along what is so of the place where it stood: " + again);
        tag.putInt("Bays", 2); // an earlier Aerospace's
        f.loadWithComponents(tag, level.registryAccess());
        assertTrue(helper, f.saveWithoutMetadata(level.registryAccess()).getIntArray("Bays")[0] == -1, "all bays of an older save are new");
        f.writeSafe(safe, level.registryAccess());
        AirframeBlockEntity printed = new AirframeBlockEntity(under.getBlockPos(), under.getBlockState());
        printed.loadWithComponents(safe, level.registryAccess());
        under.accept(printed);
        for (AirframeBlockEntity g : List.of(printed, under)) {
            assertTrue(helper, g.isWalled() && g.isSolid(), "printed" + (g == under ? " over another frame" : "") + " a skin of thick pieces is " + (g.isWalled() ? "one of thin sheets" : "light"));
        }
        helper.succeed();
    }

    /**
     * One frame of a hull changes. Its hoop alone is pulled higher in flight: the roof closes, right up to the next frames. It is put anew in one tick, as a structure prints one over another: it has its skin
     * again. The only one there is is taken out in flight: what stands on the skin stays aboard.
     */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void oneFrameIsChanged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        AirframeData hoop = HullGameTests.data(new Outline(56, 56, 14, 10, -4), null, null);
        Body bus = new Body("a short cabin", 5, Map.of(0, hoop, 2, hoop, 4, hoop));
        BlockPos pulled = helper.absolutePos(new BlockPos(6, 50, 12)), printed = pulled.above(25), alone = printed.above(25);
        bus.build(level, pulled);
        bus.build(level, printed);
        HullGameTests.BODIES.getLast().build(level, alone);
        List<BlockPos> stones = List.of(new BlockPos(0, 3, 0), new BlockPos(0, -2, 0));
        stones.forEach(p -> level.setBlock(alone.offset(p), STONE, 3));
        List<List<AirframeBlockEntity>> aboard = List.of(new ArrayList<>(), new ArrayList<>());
        List<ServerSubLevel[]> crafts = List.of(new ServerSubLevel[1], new ServerSubLevel[1]);
        BlockPos[] up = {null, null};
        helper.onEachTick(() -> List.of(0, 1).forEach(k -> HullDamageGameTests.holdStill(level, crafts.get(k), aboard.get(k))));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            for (int k : new int[] {0, 1}) {
                crafts.get(k)[0] = HullWorldGameTests.assemble(level, k == 0 ? pulled : alone, k == 0 ? 5 : 1, aboard.get(k));
                up[k] = aboard.get(k).getFirst().getBlockPos();
            }
        }).thenIdle(LAID).thenExecute(() -> {
            assertWhole(helper, aboard.getFirst(), 5, "in flight");
            at(level, up[0].east(2)).setData(hoop.withHoop(new Outline(56, 88, 14, 10, -4), true));
            AirframeBlockEntity f = at(level, printed.east(2));
            BlockState state = f.getBlockState();
            CompoundTag tag = f.saveWithFullMetadata(level.registryAccess());
            level.setBlock(f.getBlockPos(), Blocks.BARRIER.defaultBlockState(), Block.UPDATE_INVISIBLE | Block.UPDATE_KNOWN_SHAPE);
            level.setBlock(f.getBlockPos(), state, Block.UPDATE_CLIENTS);
            at(level, printed.east(2)).loadWithComponents(tag, level.registryAccess());
            assertTrue(helper, stones.stream().allMatch(p -> level.getBlockState(up[1].offset(p)).is(Blocks.STONE)), "no stones came along");
            new Clicker(level, up[1].offset(0, 1, 4)).gameMode.destroyBlock(up[1]);
        }).thenIdle(2 * LAID).thenExecute(() -> {
            assertWhole(helper, aboard.getFirst(), 5, "one hoop pulled higher in flight");
            assertWhole(helper, Stream.of(0, 2, 4).map(x -> at(level, printed.east(x))).toList(), 5, "a frame printed over the old one");
            assertTrue(helper, level.isEmptyBlock(up[1]) && stones.stream().allMatch(p -> level.getBlockState(up[1].offset(p)).is(Blocks.STONE)), "the only frame taken out in flight, what stood on its hull falls off: " + stones.stream().map(p -> level.getBlockState(up[1].offset(p))).toList());
        }).thenSucceed();
    }

    /** Of a body with a hundred airframes the first bay has its hull as well as the last one. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aLongRowHasItsHullToTheEnd(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(12, 60, 12));
        AirframeData hoop = HullGameTests.data(HullGameTests.round(1.5), null, null);
        Body mast = new Body("a mast", 100, IntStream.range(0, 100).boxed().collect(Collectors.toMap(k -> k, k -> hoop)));
        mast.build(level, on, Direction.NORTH, Direction.UP, false);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Set<Integer> bare = IntStream.range(0, 100).boxed().collect(Collectors.toSet());
            HullGameTests.cells(level, on, 100, Direction.UP).keySet().forEach(p -> bare.remove(p.getY() - on.getY()));
            assertTrue(helper, bare.isEmpty(), "no hull round the airframes " + bare);
            HullGameTests.clear(level, on, 100, Direction.UP);
        }).thenSucceed();
    }

    /** Of a body that reaches out of where a player may build a cover goes on the frame that is theirs, and the holes beside the others stay. */
    @GameTest(template = FIELD, timeoutTicks = 100)
    public static void aCoverMendsNothingBesideOthersFrames(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 125, 12)), hole = on.offset(2, 1, 2);
        AirframeBlockEntity mine = HullGameTests.BODIES.getFirst().build(level, on).getLast();
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            HullDamageGameTests.shoot(level, hole);
            mine.setData(mine.getData().withCover(null));
        }).thenIdle(LAID).thenExecute(() -> {
            WorldBorder border = level.getWorldBorder();
            double x = border.getCenterX(), z = border.getCenterZ(), size = border.getSize();
            border.setCenter(on.getX() + 106, on.getZ());
            border.setSize(200);
            Clicker player = HullGameTests.painter(level, on).holds(COVER, 9);
            String told = HullGameTests.cover(player, on.east(8));
            border.setCenter(x, z);
            border.setSize(size);
            assertTrue(helper, told.endsWith("cover.done.solid") && player.left() == 8 && mine.getData().cover() != null, "one's own frame gets no cover: " + told);
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, level.isEmptyBlock(hole), "a hole is mended where one may not build")).thenSucceed();
    }

    /** A body that goes on where nothing is loaded isn't switched by half. */
    @GameTest(template = "empty", batch = "airframe_at_the_edge")
    public static void halfABodyIsNotSwitched(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos away = new ChunkPos(helper.absolutePos(BlockPos.ZERO).offset(-640, 0, 640)), last = new ChunkPos(away.x + 2, away.z), gone = new ChunkPos(away.x + 3, away.z); // a forced chunk brings two more
        level.setChunkForced(away.x, away.z, true);
        BlockPos on = last.getBlockAt(9, 100, 8);
        helper.startSequence().thenWaitUntil(() -> assertTrue(helper, level.isLoaded(on), "the last chunk isn't loaded")).thenExecute(() -> {
            for (int x = 0; x < 7; x++) {
                level.setBlock(on.east(x), x % 4 == 0 ? EAST : SPACER, 3);
            }
        }).thenIdle(2).thenWaitUntil(() -> assertTrue(helper, !level.isLoaded(gone.getWorldPosition()), "the chunk beyond is loaded")).thenExecute(() -> { // building there loaded it for a moment
            List<AirframeBlockEntity> body = List.of(at(level, on), at(level, on.east(4)));
            body.forEach(f -> f.setData(HullGameTests.data(new Outline(56, 56, 14, 10, -4), null, null)));
            Hull.Told told = Hull.turn(level, body.getFirst(), true);
            level.setChunkForced(away.x, away.z, false);
            assertTrue(helper, !told.done() && body.stream().noneMatch(AirframeBlockEntity::isWalled), "with its other end not loaded half a body is switched: " + told.text());
        }).thenSucceed();
    }

    /** What hangs on the side of a cell that was only skin drops when that cell gets a thickness and holds nothing there any more. */
    @GameTest(template = FIELD, timeoutTicks = 100)
    public static void nothingHangsOnAnEdgeThatIsGone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 160, 12));
        List<AirframeBlockEntity> body = HullGameTests.BODIES.getFirst().build(level, on);
        body.forEach(f -> f.setData(f.getData().withHoop(new Outline(40, 40, 4, 4, 0), true)));
        List<BlockPos> torches = new ArrayList<>();
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            HullGameTests.cells(level, on, 9, Direction.EAST).forEach((p, c) -> Direction.stream().filter(d -> d != Direction.DOWN && c.getBlockState().getValue(CellBlock.DEPTH) == CellBlock.SKIN_ONLY && level.isEmptyBlock(p.relative(d))).forEach(d -> {
                BlockState torch = d == Direction.UP ? Blocks.TORCH.defaultBlockState() : Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, d);
                if (torch.canSurvive(level, p.relative(d))) {
                    level.setBlock(p.relative(d), torch, 3);
                    torches.add(p.relative(d));
                }
            }));
            body.forEach(f -> f.setData(f.getData().withHoop(new Outline(56, 72, 20, 20, -4), true)));
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, torches.stream().anyMatch(p -> !(level.getBlockState(p).getBlock() instanceof TorchBlock)), "every edge goes on holding its torch: this shows nothing");
            assertTrue(helper, torches.stream().allMatch(p -> level.getBlockState(p).canSurvive(level, p)), "a torch hangs in the air: " + torches.stream().filter(p -> !level.getBlockState(p).canSurvive(level, p)).count() + " of " + torches.size());
        }).thenSucceed();
    }
}
