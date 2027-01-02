package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.schematics.packet.SchematicPlacePacket;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeBlock;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData.End;
import io.github.mindbound.createaerospace.airframe.AirframeData.Part;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork.Pull;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeRow.Found;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline.Grip;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Skins;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** An airframe's row, its frames and their hoops. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AirframeGameTests {

    private AirframeGameTests() {}

    static final String FIELD = "panel_field";
    static final BlockState SPACER = AerospaceRegistry.AIRFRAME_SPACER.get().defaultBlockState(), STONE = Blocks.STONE.defaultBlockState(), PLANKS = Blocks.OAK_PLANKS.defaultBlockState();
    private static final BlockState SEAT = AllBlocks.SEATS.get(DyeColor.RED).getDefaultState();
    private static final BlockState PLATE = AerospaceRegistry.COCKPIT_PLATE.get().defaultBlockState();
    private static final Item FRAMES = AerospaceRegistry.AIRFRAME_ITEM.get(), SPACERS = AerospaceRegistry.AIRFRAME_SPACER_ITEM.get();
    /** More than the ten ticks a frame looks round itself by. */
    static final int LOOKED = 12;

    // ---- parts ---------------------------------------------------------------------------------------------------------

    static BlockState frame(Direction up, Direction along, boolean mirrored) {
        return IntStream.range(0, 4).mapToObj(roll -> AerospaceRegistry.AIRFRAME.get().defaultBlockState().setValue(AeroPanelBlock.FACING, up).setValue(AeroPanelBlock.ROLL, roll).setValue(AeroPanelBlock.MIRRORED, mirrored))
                .filter(s -> AeroPanelFrame.axes(s).v() == along).findFirst().orElseThrow();
    }

    static final BlockState EAST = frame(Direction.UP, Direction.EAST, false), WEST = frame(Direction.UP, Direction.WEST, false);

    static AirframeBlockEntity at(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof AirframeBlockEntity f ? f : null;
    }

    /** A row along x, frames where told, spacers between. */
    static List<AirframeBlockEntity> row(ServerLevel level, BlockPos first, int length, int... frames) {
        for (int k = 0; k < length; k++) {
            int n = k;
            level.setBlock(first.east(k), IntStream.of(frames).anyMatch(f -> f == n) ? EAST : SPACER, 3);
        }
        return IntStream.of(frames).mapToObj(f -> at(level, first.east(f))).toList();
    }

    static Outline outline(int width, int top) {
        return new Outline(width, top + 4, 6, 6, -4);
    }

    static AirframeData set(Outline hoop) {
        return new AirframeData(hoop, true, null, null);
    }

    /** Where a frame's hoop and its ends stand in the level: the same whatever way the frame looks along its row. */
    private static List<Vec3> corners(AirframeBlockEntity f) {
        Look look = Look.of(f);
        List<Vec3> all = new ArrayList<>();
        look.data().hoop().points(0).forEach(p -> all.add(place(f, look, p, look.plane())));
        for (boolean one : new boolean[] {true, false}) {
            if (look.side(one).distance() == 0 && look.data().end(one) instanceof End e) {
                e.outline().points(0).forEach(p -> all.add(place(f, look, p, look.plane() + (one ? 1 : -1) * e.length() / 16.0)));
            }
        }
        return all;
    }

    private static Vec3 place(AirframeBlockEntity f, Look look, double[] p, double along) {
        AeroPanelFrame.Axes a = look.axes();
        return Vec3.atCenterOf(f.getBlockPos()).add(Vec3.atLowerCornerOf(a.u().getNormal()).scale(p[0])).add(Vec3.atLowerCornerOf(a.facing().getNormal()).scale(p[1] - 0.5)).add(Vec3.atLowerCornerOf(a.v().getNormal()).scale(along));
    }

    private static boolean isSame(List<Vec3> a, List<Vec3> b) {
        return a.size() == b.size() && a.stream().allMatch(p -> b.stream().anyMatch(q -> p.distanceToSqr(q) < 1e-9));
    }

    private static ServerPlayer wrench(GameTestHelper helper, BlockPos near) {
        ServerPlayer player = AeroPanelNetworkGameTests.playerWithTool(helper, BlockPos.ZERO);
        player.moveTo(near.getX() + 0.5, near.getY(), near.getZ() - 1.5, 0, 30);
        return player;
    }

    static Pull pull(int stroke, Part part, Grip grip, int value, AirframeBlockEntity... frames) {
        return new Pull(stroke, Stream.of(frames).map(AirframeBlockEntity::getBlockPos).toList(), AeroPanelNetwork.frameOf(frames[0].getBlockState()), (byte) part.ordinal(), (byte) grip.ordinal(), (short) value);
    }

    // ---- the outline ---------------------------------------------------------------------------------------------------

    static Outline any(Random r, boolean hoop) {
        Outline o = Outline.ROW;
        for (int k = 0; k < 12; k++) {
            o = o.with(Grip.values()[r.nextInt(6)], r.nextInt(400) - 200, hoop);
        }
        return o;
    }

    /** Whatever is pulled in whatever order, an outline keeps to its limits; its edges point the same way in every outline, or skins between two would be bent; what is pulled goes with the hand. */
    @GameTest(template = "empty")
    public static void outlinesKeepTheirLimitsAndTheirWays(GameTestHelper helper) {
        for (Grip g : Grip.values()) {
            assertTrue(helper, IntStream.range(-50, 50).allMatch(n -> g.meant(g.told(n)) == n), g + " is told as another number");
        }
        Outline low = new Outline(8, 24, 6, 6, -4);
        assertTrue(helper, Outline.ROW.with(Grip.SILL, 15, true).equals(Outline.ROW) && low.with(Grip.UPPER, 5, true).equals(low) && low.with(Grip.UPPER, 3, true).upper() == 3, "a sill or a corner pulled against its limit is another one now");
        assertTrue(helper, Outline.ROW.of(Grip.TOP) == 20 && Grip.TOP.told(20) == 4 && Grip.BOTTOM.told(-4) == 4 && Grip.SILL.told(17) == 1 && Grip.WIDTH.told(24) == 24, "what is round the row reaches 4 pixels over it and under it");
        Random r = new Random(5);
        List<double[]> like = new Outline(64, 64, 16, 16, -4).points(0);
        for (int n = 0; n < 400; n++) {
            boolean hoop = n % 2 == 0;
            Outline o = any(r, hoop);
            String what = o.toString();
            assertTrue(helper, o.width() >= Outline.LEAST && o.width() <= Outline.MOST && o.height() >= Outline.LEAST && o.height() <= Outline.MOST && o.bottom() >= Outline.LOWEST && o.top() <= Outline.HIGHEST, what + " is out of its limits");
            assertTrue(helper, !hoop || o.bottom() <= 12 && o.top() >= 4, what + " leaves its frame's cell");
            for (double inset : new double[] {0, 0.125, -Skins.OFF}) {
                List<double[]> p = o.points(inset);
                assertTrue(helper, p.size() == 14, what + " has " + p.size() + " corners");
                for (int k = 0; k < 14; k++) {
                    double[] a = p.get(k), b = p.get((k + 1) % 14), c = like.get(k), d = like.get((k + 1) % 14);
                    double x = b[0] - a[0], y = b[1] - a[1], u = d[0] - c[0], v = d[1] - c[1];
                    assertTrue(helper, Math.abs(x * v - y * u) < 1e-9 && x * u + y * v >= -1e-9, what + ": edge " + k + " points another way");
                    assertTrue(helper, Math.abs(p.get(k)[0]) <= o.width() / 32.0 + Skins.OFF + 1e-9 && p.get(k)[1] <= o.top() / 16.0 + Skins.OFF + 1e-9 && p.get(k)[1] >= o.bottom() / 16.0 - Skins.OFF - 1e-9, what + ": corner " + k + " lies outside");
                }
            }
            for (Grip g : List.of(Grip.WIDTH, Grip.TOP, Grip.BOTTOM, Grip.UPPER, Grip.LOWER, Grip.SILL)) {
                for (boolean right : new boolean[] {true, false}) {
                    Outline to = o.with(g, o.of(g) + 2, hoop);
                    double[] a = o.place(g, right), b = to.place(g, right), way = Outline.way(g, right);
                    double by = (to.of(g) - o.of(g)) / Outline.gain(g);
                    assertTrue(helper, Math.abs(b[0] - a[0] - way[0] * by) < 1e-9 && Math.abs(b[1] - a[1] - way[1] * by) < 1e-9, what + ": " + g + " pulled by " + by + " moves by " + (b[0] - a[0]) + ", " + (b[1] - a[1]));
                }
            }
            assertTrue(helper, o.toward(Outline.ROW, 0).equals(o) && o.toward(Outline.ROW, 1).equals(Outline.ROW), what + " isn't itself at either end of a skin");
        }
        Outline big = new Outline(80, 100, 6, 6, -20);
        assertTrue(helper, big.holding(1, 2).equals(big), "made larger for what fits");
        assertTrue(helper, Outline.ROW.holding(1.5, 2).equals(outline(56, 36)) && Outline.ROW.holding(3.4, 9).width() == Outline.MOST && Outline.ROW.holding(3.4, 9).height() == Outline.MOST, "made too small or too large");
        assertTrue(helper, new Outline(24, 12, 2, 2, 2).holding(0.5, 1).equals(new Outline(24, 24, 2, 2, -4)), "not round the row itself");
        assertTrue(helper, Outline.ROW.with(Grip.BOTTOM, 300, true).bottom() == 12 && Outline.ROW.with(Grip.TOP, -300, true).top() == 4 && new Outline(8, 8, 2, 2, -120).with(Grip.TOP, 300, false).height() == Outline.MOST, "pulled further than it goes");
        helper.succeed();
    }

    // ---- saved ---------------------------------------------------------------------------------------------------------

    static CompoundTag data(AirframeBlockEntity f) {
        return f.saveWithoutMetadata(f.getLevel().registryAccess()).getCompound("Airframe");
    }

    static AirframeBlockEntity load(ServerLevel level, AirframeBlockEntity f, CompoundTag airframe) {
        CompoundTag tag = f.saveWithFullMetadata(level.registryAccess());
        tag.put("Airframe", airframe);
        f.loadWithComponents(tag, level.registryAccess());
        return f;
    }

    /** What a frame knows comes back from its save; what a newer Aerospace wrote, or nobody, is written back as it was, and nobody pulls at it. */
    @GameTest(template = FIELD)
    public static void framesAreSaved(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 4));
        AirframeBlockEntity f = row(level, on, 1, 0).getFirst(), g = row(level, on.south(4), 1, 0).getFirst();
        Random r = new Random(7);
        for (int n = 0; n < 200; n++) {
            Outline hoop = any(r, true); // as pulled, as put round what stands there, as put between two others
            AirframeData d = new AirframeData(n % 3 == 0 ? hoop : n % 3 == 1 ? hoop.holding(r.nextDouble() * 4, r.nextDouble() * 9) : hoop.toward(any(r, true), r.nextDouble()), r.nextBoolean(), r.nextInt(3) == 0 ? null : new End(r.nextInt(49), any(r, false)), r.nextInt(3) == 0 ? null : new End(r.nextInt(49), any(r, false)), null, r.nextInt(3) == 0 ? null : r.nextInt(49) - 24);
            f.setData(d);
            load(level, g, data(f));
            assertTrue(helper, g.getData().equals(d) && !g.hasKeptData(), "saved " + d + ", loaded " + g.getData());
        }
        f.setData(new AirframeData(outline(40, 30), true, new End(20, outline(20, 20)), null));
        CompoundTag good = data(f);
        List<CompoundTag> odd = new ArrayList<>();
        for (int k = 0; k < 10; k++) {
            CompoundTag t = good.copy();
            switch (k) {
                case 0 -> t.putInt("Version", 4);
                case 7 -> t.putInt("Place", 25);
                case 8 -> t.putInt("Place", Integer.MIN_VALUE);
                case 1 -> t.putIntArray("Hoop", new int[] {500, 24, 6, 6, -4});
                case 2 -> t.putIntArray("Hoop", new int[] {24, 24, 6, 6});
                case 3 -> t.putIntArray("Hoop", new int[] {24, 24, 6, 6, 40});
                case 4 -> t.getCompound("One").putInt("Length", 49);
                case 5 -> t.putIntArray("Hoop", new int[] {24, 24, 6, 6, -4, 500});
                case 6 -> t.putIntArray("Hoop", new int[] {24, 24, 6, 6, -4, 17, 0});
                default -> t.getCompound("One").putIntArray("Outline", new int[] {24, 24, -1, 6, 0});
            }
            t.putString("More", "kept");
            odd.add(t);
        }
        ServerPlayer player = wrench(helper, g.getBlockPos());
        for (CompoundTag t : odd) {
            load(level, g, t);
            assertTrue(helper, g.hasKeptData() && g.getData().equals(AirframeData.DEFAULT) && data(g).equals(t), "read " + t + ", written back " + data(g));
            assertTrue(helper, AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, 40, g)) == 0 && data(g).equals(t), "pulled at " + t);
        }
        AirframeBlockEntity copy = new AirframeBlockEntity(f.getBlockPos(), f.getBlockState());
        copy.loadWithComponents(g.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
        f.accept(copy);
        assertTrue(helper, f.hasKeptData() && data(f).equals(odd.getLast()), "printed from a newer one it has " + data(f));
        load(level, f, good);
        assertTrue(helper, good.getInt("Version") == 2 && !good.contains("Place"), "an Aerospace from before hoops moved along the row can't read " + good);
        load(level, g, odd.getLast());
        level.setBlock(on.south(4).above(), STONE, 3); // nor does it go by what stands there
        CompoundTag last = odd.getLast();
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, data(g).equals(last) && g.getData().equals(AirframeData.DEFAULT), "changed by itself to " + g.getData() + ", saved " + data(g));
            // a schematic printed over a frame leaves its own data
            CompoundTag safe = new CompoundTag();
            f.setData(new AirframeData(outline(40, 30), false, null, new End(0, outline(20, 20))));
            f.writeSafe(safe, level.registryAccess());
            AirframeBlockEntity printed = new AirframeBlockEntity(g.getBlockPos(), g.getBlockState());
            printed.loadWithComponents(safe, level.registryAccess());
            g.accept(printed);
            assertTrue(helper, g.getData().equals(new AirframeData(outline(40, 30), true, null, new End(0, outline(20, 20)))) && !g.hasKeptData(), "printed over it has " + g.getData());
        }).thenSucceed();
    }

    // ---- the row -------------------------------------------------------------------------------------------------------

    /** Where the next frame is, and why there is none. */
    @GameTest(template = FIELD)
    public static void theRowIsLookedAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        record Case(String name, int at, BlockState there, Map<Integer, BlockState> between, Found found, int distance) {}
        BlockState crossing = frame(Direction.UP, Direction.SOUTH, false);
        List<Case> cases = List.of(
                new Case("next to it", 1, EAST, Map.of(), Found.FRAME, 1),
                new Case("looking the other way", 5, WEST, Map.of(), Found.FRAME, 5),
                new Case("mirrored", 5, frame(Direction.UP, Direction.EAST, true), Map.of(), Found.FRAME, 5),
                new Case("as far as it goes", 8, EAST, Map.of(), Found.FRAME, 8),
                new Case("too far", 9, EAST, Map.of(), Found.NONE, 9),
                new Case("over any block", 4, EAST, Map.of(1, STONE, 2, Blocks.CHEST.defaultBlockState(), 3, SEAT), Found.FRAME, 4),
                new Case("air between", 4, EAST, Map.of(2, Blocks.AIR.defaultBlockState()), Found.GAP, 2),
                new Case("grass between", 4, EAST, Map.of(2, Blocks.SHORT_GRASS.defaultBlockState()), Found.GAP, 2),
                new Case("a torch between", 4, EAST, Map.of(2, Blocks.TORCH.defaultBlockState()), Found.GAP, 2),
                new Case("on its side", 4, frame(Direction.NORTH, Direction.EAST, false), Map.of(), Found.TURNED, 4),
                new Case("upside down", 4, frame(Direction.DOWN, Direction.EAST, false), Map.of(), Found.TURNED, 4),
                new Case("one of another row", 4, crossing, Map.of(), Found.TURNED, 9),
                new Case("one of another row, then air", 4, crossing, Map.of(5, Blocks.AIR.defaultBlockState()), Found.TURNED, 5),
                new Case("one of another row, then ours", 6, EAST, Map.of(3, crossing), Found.FRAME, 6));
        for (Case c : cases) {
            int k = cases.indexOf(c);
            BlockPos on = helper.absolutePos(new BlockPos(2 + 11 * (k % 2), 1 + k % 4, 2 + 3 * (k / 2)));
            for (int n = 0; n < 10; n++) {
                level.setBlock(on.east(n), n == 0 ? EAST : n == c.at ? c.there : c.between.getOrDefault(n, n > c.at ? STONE : SPACER), 2 | Block.UPDATE_KNOWN_SHAPE);
            }
            AirframeRow.Next n = AirframeRow.next(level, on, EAST, true);
            assertTrue(helper, n.found() == c.found && n.distance() == c.distance && (n.frame() != null) == (c.found == Found.FRAME), c.name + ": " + n.found() + " at " + n.distance());
            assertTrue(helper, AirframeRow.next(level, on, EAST, false).found() == Found.GAP, c.name + ": something on its other side");
            if (n.isBay()) {
                assertTrue(helper, AirframeRow.body(n.frame()).stream().map(AirframeBlockEntity::getBlockPos).toList().containsAll(List.of(on, on.east(c.at))), c.name + ": not one body");
                boolean back = AeroPanelFrame.axes(c.there).v() == Direction.WEST;
                assertTrue(helper, AirframeRow.next(level, on.east(c.at), c.there, back).frame() == at(level, on), c.name + ": not found from there");
            }
        }
        helper.succeed();
    }

    /** A body is all its frames in their order, whichever is asked, whichever way each looks, {@link AirframeRow#MOST} at most. */
    @GameTest(template = FIELD)
    public static void aBodyIsAllItsFrames(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(1, 2, 3));
        row(level, on, 22, 0, 3, 11, 12, 20);
        level.setBlock(on.east(11), WEST, 3);
        List<BlockPos> all = IntStream.of(0, 3, 11, 12, 20).mapToObj(on::east).toList();
        for (BlockPos p : all) {
            List<BlockPos> body = AirframeRow.body(at(level, p)).stream().map(AirframeBlockEntity::getBlockPos).toList();
            assertTrue(helper, body.equals(all) || body.equals(all.reversed()), "from " + p.subtract(on).getX() + " it is " + body);
        }
        level.setBlock(on.east(7), Blocks.AIR.defaultBlockState(), 3);
        assertTrue(helper, AirframeRow.body(at(level, on)).size() == 2 && AirframeRow.body(at(level, on.east(20))).size() == 3, "broken in two it is still one");
        BlockPos foot = helper.absolutePos(new BlockPos(12, 1, 12));
        for (int y = 0; y < AirframeRow.MOST + 6; y++) {
            level.setBlock(foot.above(y), frame(Direction.NORTH, Direction.UP, false), 2);
        }
        List<AirframeBlockEntity> tower = AirframeRow.body(at(level, foot.above(30)));
        assertTrue(helper, tower.size() == AirframeRow.MOST, "a body of " + tower.size());
        for (int y = 0; y < AirframeRow.MOST + 6; y++) {
            level.setBlock(foot.above(y), Blocks.AIR.defaultBlockState(), 2);
        }
        helper.succeed();
    }

    // ---- a hoop's first size -------------------------------------------------------------------------------------------

    private record Inside(String name, int width, int top, int farTop, Map<Vec3i, BlockState> what) {}

    // x along the row (frames at 0 and 4), y up, z aside
    private static Map<Vec3i, BlockState> fill(BlockState state, int x0, int x1, int y0, int y1, int z0, int z1) {
        Map<Vec3i, BlockState> all = new LinkedHashMap<>();
        BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1).forEach(p -> all.put(p.immutable(), state));
        return all;
    }

    private static Map<Vec3i, BlockState> both(Map<Vec3i, BlockState> a, Map<Vec3i, BlockState> b) {
        Map<Vec3i, BlockState> all = new LinkedHashMap<>(a);
        all.putAll(b);
        return all;
    }

    private static List<Inside> insides() {
        BlockState grass = Blocks.SHORT_GRASS.defaultBlockState(), snow = Blocks.SNOW.defaultBlockState(), water = Blocks.WATER.defaultBlockState();
        int head = 16 + 28 + 4, standing = 16 + 32 + 4;
        return List.of(
                new Inside("nothing", 24, 20, 20, Map.of()),
                new Inside("a seat on the row", 24, head, head, fill(SEAT, 2, 2, 1, 1, 0, 0)),
                new Inside("a floor beside the row", 56, standing, standing, fill(PLANKS, 1, 3, 0, 0, -1, 1)),
                new Inside("a floor on the row", 56, standing + 16, standing + 16, fill(PLANKS, 1, 3, 1, 1, -1, 1)),
                new Inside("wheels' blocks, no floor", 56, 20, 20, fill(PLANKS, 2, 2, 0, 0, -1, 1)),
                new Inside("a seat between a console's plates", 56, head, head, both(fill(SEAT, 1, 2, 1, 1, 0, 0), both(fill(PLATE, 1, 2, 1, 1, -1, -1), fill(PLATE, 1, 2, 1, 1, 1, 1)))),
                new Inside("one side only", 56, 20, 20, fill(PLANKS, 1, 3, 0, 0, 1, 1)),
                new Inside("an engine", 24, 52, 52, fill(STONE, 2, 2, 1, 2, 0, 0)),
                new Inside("a slab", 24, 28, 28, fill(Blocks.STONE_SLAB.defaultBlockState(), 2, 2, 1, 1, 0, 0)),
                new Inside("a hill", 24, 20, 20, fill(STONE, 1, 3, 0, 3, 1, 5)),
                new Inside("at this frame", 24, 36, 20, fill(STONE, 0, 0, 1, 1, 0, 0)),
                new Inside("a hill, and a seat on the row", 24, head, head, both(fill(STONE, 1, 3, 0, 3, 1, 5), fill(SEAT, 2, 2, 1, 1, 0, 0))),
                new Inside("grass, snow and water", 24, 20, 20, both(both(fill(grass, 1, 1, 1, 1, 0, 0), fill(snow.setValue(BlockStateProperties.LAYERS, 5), 2, 2, 1, 1, 0, 0)), fill(water, 3, 3, 1, 1, 0, 0))),
                new Inside("wings", 24, 20, 20, both(fill(AerospaceRegistry.AERO_PANEL.get().defaultBlockState(), 2, 2, 0, 0, 1, 4), fill(AllBlocks.SAIL.getDefaultState(), 3, 3, 0, 0, 1, 4))),
                new Inside("under the row", 24, 20, 20, fill(STONE, 1, 3, -1, -1, 0, 0)),
                new Inside("hanging in the air", 24, 20, 20, fill(STONE, 2, 2, 3, 3, 0, 0)),
                new Inside("at the next frame", 24, 20, 36, fill(STONE, 4, 4, 1, 1, 0, 0)));
    }

    /** A new hoop goes round what stands in its bays, however its row lies; the case's block of the frame at the far end is that one's alone. */
    @GameTest(template = FIELD)
    public static void newHoopsHoldWhatStandsInThem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Runnable> checks = new ArrayList<>();
        List<BlockPos> built = new ArrayList<>();
        BlockPos hung = helper.absolutePos(new BlockPos(6, 4, 1)); // a half block right under an upside down row
        level.setBlock(hung, frame(Direction.DOWN, Direction.EAST, false), 3);
        level.setBlock(hung.below(), Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP), 3);
        checks.add(() -> assertTrue(helper, at(level, hung).getData().hoop().equals(outline(24, 28)), "upside down round a half block: " + at(level, hung).getData().hoop()));
        BlockState[] ways = {EAST, frame(Direction.UP, Direction.NORTH, true), frame(Direction.SOUTH, Direction.UP, false)};
        List<Inside> insides = insides();
        for (int w = 0; w < ways.length; w++) {
            for (int k = 0; k < insides.size(); k++) {
                Inside in = insides.get(k);
                boolean turns = in.what.values().stream().anyMatch(s -> s.is(Blocks.WATER) || s.is(Blocks.STONE_SLAB) || s.is(SEAT.getBlock()) || s.is(PLATE.getBlock()));
                if (w == 2 && turns) {
                    continue; // these stand upright only
                }
                AeroPanelFrame.Axes a = AeroPanelFrame.axes(ways[w]);
                BlockPos on = helper.absolutePos(new BlockPos(6 + 12 * (k % 2), 8 + 13 * (w * 4 + k / 4), 6 + 12 * (k / 2 % 2)));
                Function<Vec3i, BlockPos> to = p -> on.relative(a.v(), p.getX()).relative(a.facing(), p.getY()).relative(a.u(), p.getZ());
                Map<Vec3i, BlockState> all = both(fill(SPACER, 0, 4, 0, 0, 0, 0), both(in.what, Map.of(BlockPos.ZERO, ways[w], new BlockPos(4, 0, 0), ways[w])));
                all.forEach((p, s) -> {
                    level.setBlock(to.apply(p), s, 2 | Block.UPDATE_KNOWN_SHAPE);
                    built.add(to.apply(p));
                });
                String name = in.name + " (" + a.v() + ")";
                checks.add(() -> {
                    AirframeData near = at(level, on).getData(), far = at(level, to.apply(new BlockPos(4, 0, 0))).getData();
                    assertTrue(helper, near.equals(new AirframeData(outline(in.width, in.top), false, null, null)), name + ": the hoop is " + near.hoop());
                    assertTrue(helper, far.hoop().equals(outline(in.width, in.farTop)), name + ": the far hoop is " + far.hoop());
                });
            }
        }
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> checks.forEach(Runnable::run)).thenExecute(() -> built.forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE))).thenSucceed();
    }

    /** It goes on fitting itself to what is built in it until it is pulled, and no longer. */
    @GameTest(template = FIELD)
    public static void aHoopFollowsUntilItIsPulled(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 4)), inside = on.east(2).above();
        List<AirframeBlockEntity> f = row(level, on, 5, 0, 4);
        ServerPlayer player = wrench(helper, on);
        level.setBlock(inside, STONE, 3);
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.stream().allMatch(q -> q.getData().hoop().equals(outline(24, 36))), "with a block in it: " + f.getFirst().getData());
            level.setBlock(inside.above(), STONE, 3);
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.stream().allMatch(q -> q.getData().hoop().equals(outline(24, 52))), "with two: " + f.getFirst().getData());
            level.setBlock(inside.above(), Blocks.AIR.defaultBlockState(), 3);
            assertTrue(helper, AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, 40, f.getFirst())) == 1, "it can't be pulled");
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.getFirst().getData().equals(set(outline(40, 52))), "pulled, then a block less: " + f.getFirst().getData());
            assertTrue(helper, f.getLast().getData().equals(new AirframeData(outline(24, 36), false, null, null)), "the other one, a block less: " + f.getLast().getData());
        }).thenSucceed();
    }

    // ---- put down by hand ----------------------------------------------------------------------------------------------

    /** What a player has once the tick with the click in it is over. */
    static int has(Clicker player, Item item) {
        boolean[] over = {false};
        player.server.tell(new TickTask(0, () -> over[0] = true));
        player.server.managedBlock(() -> over[0]);
        return player.has(item);
    }

    /** Where a claim says no after the click, as those mods do, the row stays as it was, and so does what the player has. */
    @GameTest(template = FIELD)
    public static void aVetoCostsAndGivesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 2, 6));
        row(level, on, 5, 2);
        Clicker player = new Clicker(level, on.offset(3, 0, 2));
        Consumer<BlockEvent.EntityPlaceEvent> claim = e -> e.setCanceled(e.isCanceled() || e.getEntity() == player);
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
        try {
            player.holds(FRAMES, 5).click(on.east(), Direction.UP, Vec3.atCenterOf(on.east()), false);
            assertTrue(helper, level.getBlockState(on.east()).equals(SPACER) && player.left() == 5 && has(player, SPACERS) == 0, "with a frame: " + level.getBlockState(on.east()) + ", " + player.left() + " left, " + player.has(SPACERS) + " spacers");
            player.holds(SPACERS, 5).click(on.east(2), Direction.UP, Vec3.atCenterOf(on.east(2)), true);
            assertTrue(helper, level.getBlockState(on.east(2)).equals(EAST) && at(level, on.east(2)) != null && player.left() == 5 && has(player, FRAMES) == 0, "with a spacer: " + level.getBlockState(on.east(2)) + ", " + player.left() + " left, " + player.has(FRAMES) + " frames");
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.succeed();
    }

    /** On the side of a row's spacer a frame changes places with it; sneaking, a spacer with a frame. Nothing is lost, and the row is never open. */
    @GameTest(template = FIELD)
    public static void framesAndSpacersChangePlaces(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 2, 6));
        for (int k = 0; k < 8; k++) {
            level.setBlock(on.south(k), SPACER, 3); // across the player's look
        }
        Clicker player = new Clicker(level, on.offset(3, 0, 2));
        player.holds(FRAMES, 5);
        BlockPos second = on.south(2), third = on.south(5);
        player.click(second, Direction.EAST, Vec3.atCenterOf(second), false);
        AirframeBlockEntity f = at(level, second);
        assertTrue(helper, f != null && AeroPanelFrame.axes(f.getBlockState()).v().getAxis() == Direction.Axis.Z && AeroPanelFrame.axes(f.getBlockState()).facing() == Direction.UP, "put in there is " + level.getBlockState(second));
        assertTrue(helper, player.left() == 4 && has(player, SPACERS) == 1, "left with " + player.left() + " frames and " + has(player, SPACERS) + " spacers");
        player.click(second, Direction.EAST, Vec3.atCenterOf(second), false); // the key still down
        assertTrue(helper, at(level, second) == f && player.left() == 4 && level.getBlockState(second.east()).isAir(), "a second click does something");
        player.click(third, Direction.UP, Vec3.atCenterOf(third), false);
        assertTrue(helper, level.getBlockState(third).equals(level.getBlockState(second)) && player.left() == 3, "the next one is " + level.getBlockState(third));
        f.setData(set(outline(40, 30)));
        at(level, third).setData(set(outline(60, 50)));
        player.click(second, Direction.EAST, Vec3.atCenterOf(second), false);
        assertTrue(helper, f.getData().equals(set(outline(40, 30))) && player.left() == 3, "a frame clicked on a pulled one makes it " + f.getData());
        f.setData(AirframeData.DEFAULT);
        at(level, third).setData(AirframeData.DEFAULT);
        // on the end of the row it goes on with it, sneaking it is put beside as any block
        player.click(on, Direction.NORTH, Vec3.atCenterOf(on), false);
        assertTrue(helper, level.getBlockState(on.north()).equals(level.getBlockState(second)) && level.getBlockState(on).equals(SPACER) && player.left() == 2 && has(player, SPACERS) == 2, "on the end there is " + level.getBlockState(on.north()));
        player.click(on, Direction.UP, Vec3.atCenterOf(on), true);
        assertTrue(helper, AirframeRow.isFrame(level.getBlockState(on.above())) && level.getBlockState(on).equals(SPACER) && player.left() == 1, "sneaking puts it elsewhere");
        // back
        player.getInventory().clearContent();
        player.holds(SPACERS, 3).click(second, Direction.EAST, Vec3.atCenterOf(second), false);
        assertTrue(helper, level.getBlockState(second.east()).equals(SPACER) && player.left() == 2 && at(level, second) != null, "a spacer beside a frame");
        level.setBlock(second.east(), Blocks.AIR.defaultBlockState(), 3);
        player.click(second, Direction.EAST, Vec3.atCenterOf(second), true);
        assertTrue(helper, level.getBlockState(second).equals(SPACER) && level.getBlockEntity(second) == null && player.left() == 1 && has(player, FRAMES) == 1, "sneaking it doesn't take the frame's place");
        player.click(on.south(3), Direction.EAST, Vec3.atCenterOf(on.south(3)), false);
        assertTrue(helper, level.getBlockState(on.south(3).east()).equals(SPACER) && player.left() == 0, "a spacer beside a spacer");
        player.holds(SPACERS, 3).click(on.north(), Direction.NORTH, Vec3.atCenterOf(on.north()), true);
        assertTrue(helper, level.getBlockState(on.north(2)).equals(SPACER) && AirframeRow.isFrame(level.getBlockState(on.north())) && player.left() == 2, "sneaking on the last frame's end it doesn't go on with the row");
        // who may not build changes nothing, who builds for free loses nothing
        player.holds(FRAMES, 5).setGameMode(GameType.ADVENTURE);
        player.click(second, Direction.UP, Vec3.atCenterOf(second), false);
        assertTrue(helper, level.getBlockState(second).equals(SPACER) && player.left() == 5, "an adventurer builds");
        player.setGameMode(GameType.CREATIVE);
        int had = has(player, SPACERS);
        player.click(second, Direction.UP, Vec3.atCenterOf(second), false);
        assertTrue(helper, at(level, second) != null && player.left() == 5 && has(player, SPACERS) == had, "in creative it costs something");
        helper.succeed();
    }

    /** Without a frame near, the way a new one stands is read off the row, or off the look where there is none; upright rows have their top side to who builds them. */
    @GameTest(template = FIELD)
    public static void theFirstFrameGoesAlongItsRow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos upright = helper.absolutePos(new BlockPos(4, 1, 4)), across = helper.absolutePos(new BlockPos(12, 1, 4)), alone = helper.absolutePos(new BlockPos(20, 1, 4));
        for (int k = 0; k < 4; k++) {
            level.setBlock(upright.above(k), SPACER, 3);
            level.setBlock(across.south(k), SPACER, 3);
        }
        level.setBlock(across.south(1).east(), SPACER, 3); // a stub to one side
        level.setBlock(alone.below(), STONE, 3);
        Clicker player = new Clicker(level, upright.east(3)); // looks west
        player.holds(FRAMES, 9);
        player.click(upright.above(1), Direction.EAST, Vec3.atCenterOf(upright.above(1)), false);
        player.click(across.south(1), Direction.UP, Vec3.atCenterOf(across.south(1)), false);
        player.click(alone.below(), Direction.UP, Vec3.atCenterOf(alone.below()), false);
        AeroPanelFrame.Axes a = AeroPanelFrame.axes(level.getBlockState(upright.above(1))), b = AeroPanelFrame.axes(level.getBlockState(across.south(1))), c = AeroPanelFrame.axes(level.getBlockState(alone));
        assertTrue(helper, a.v().getAxis() == Direction.Axis.Y && a.facing() == Direction.EAST, "in the upright row: " + a);
        assertTrue(helper, b.v().getAxis() == Direction.Axis.Z && b.facing() == Direction.UP, "in the row across: " + b);
        assertTrue(helper, c.v().getAxis() == Direction.Axis.X && c.facing() == Direction.UP, "alone: " + c);
        // the next one stands as the first, whoever looks from where
        player.setYRot(180);
        player.click(upright.above(3), Direction.EAST, Vec3.atCenterOf(upright.above(3)), false);
        assertTrue(helper, level.getBlockState(upright.above(3)).equals(level.getBlockState(upright.above(1))), "above it: " + level.getBlockState(upright.above(3)));
        // where two rows cross: as the nearer frame, and without any as one looks
        for (int k = 0; k < 3; k++) {
            BlockPos cross = helper.absolutePos(new BlockPos(k == 0 ? 6 : 16, k == 2 ? 4 : 2, 16));
            for (int n = -4; n <= 4; n++) {
                level.setBlock(cross.east(n), SPACER, 3);
                level.setBlock(cross.south(n), SPACER, 3);
            }
            if (k == 0) {
                level.setBlock(cross.east(2), EAST, 3);
                level.setBlock(cross.south(3), frame(Direction.UP, Direction.SOUTH, false), 3);
                level.setBlock(cross.north(3), frame(Direction.UP, Direction.SOUTH, false), 3);
            }
            player.moveTo(cross.getX() + 0.5, cross.getY() + 1, cross.getZ() + 0.5, k == 1 ? 90 : 0, 0);
            player.click(cross, Direction.UP, Vec3.atCenterOf(cross), false);
            assertTrue(helper, AeroPanelFrame.axes(level.getBlockState(cross)).v().getAxis() == (k == 2 ? Direction.Axis.Z : Direction.Axis.X), "where two rows cross, " + k + ": " + level.getBlockState(cross));
        }
        helper.succeed();
    }

    /** Between two hoops that have been pulled a new one lies in their skin, larger where something stands in it; beside one it is like that one; beside none it is a new one. */
    @GameTest(template = FIELD)
    public static void aNewHoopLiesInTheSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 4));
        List<AirframeBlockEntity> f = row(level, on, 17, 0, 8);
        Clicker player = new Clicker(level, on.offset(6, 0, 2));
        player.holds(FRAMES, 9);
        f.getFirst().setData(set(new Outline(40, 40, 4, 8, -4)));
        f.getLast().setData(set(new Outline(80, 60, 20, 8, -12)));
        player.click(on.east(2), Direction.UP, Vec3.atCenterOf(on.east(2)), false);
        assertTrue(helper, at(level, on.east(2)).getData().equals(set(new Outline(51, 45, 8, 8, -6))), "two blocks from the first, 2.5 from its hoop, of 9: " + at(level, on.east(2)).getData());
        level.setBlock(on.east(5).above(), STONE, 3);
        level.setBlock(on.east(5).above(2), STONE, 3);
        level.setBlock(on.east(5).above(3), STONE, 3);
        player.click(on.east(4), Direction.SOUTH, Vec3.atCenterOf(on.east(4)), false);
        Outline o = at(level, on.east(4)).getData().hoop();
        assertTrue(helper, o.width() == 60 && o.top() == 68 && at(level, on.east(4)).getData().set(), "round a stack of three: " + o);
        player.click(on.east(12), Direction.SOUTH, Vec3.atCenterOf(on.east(12)), false);
        assertTrue(helper, at(level, on.east(12)).getData().equals(set(new Outline(80, 60, 20, 8, -12))), "beside one: " + at(level, on.east(12)).getData());
        // one picked in creative brings its own hoop along, into the row and on its end
        ItemStack picked = new ItemStack(FRAMES, 2);
        AirframeData own = set(new Outline(30, 34, 5, 5, -4));
        AirframeBlockEntity copy = new AirframeBlockEntity(on, EAST);
        copy.setData(own);
        copy.saveToItem(picked, level.registryAccess());
        player.setItemInHand(InteractionHand.MAIN_HAND, picked);
        player.click(on.east(14), Direction.SOUTH, Vec3.atCenterOf(on.east(14)), false);
        player.click(on.east(16), Direction.EAST, Vec3.atCenterOf(on.east(16)), false);
        for (int k : new int[] {14, 17}) {
            assertTrue(helper, at(level, on.east(k)) instanceof AirframeBlockEntity q && q.getData().equals(own), "a picked one, " + k + " on: " + (at(level, on.east(k)) == null ? null : at(level, on.east(k)).getData()));
        }
        List<AirframeBlockEntity> fresh = row(level, on.south(10), 5, 0);
        player.moveTo(on.getX() + 3, on.getY(), on.getZ() + 12, 180, 0);
        player.holds(FRAMES, 1);
        player.click(on.offset(4, 0, 10), Direction.UP, Vec3.atCenterOf(on.offset(4, 0, 10)), false);
        assertTrue(helper, !at(level, on.offset(4, 0, 10)).getData().set() && !fresh.getFirst().getData().set(), "beside one nobody has pulled it counts as pulled");
        helper.succeed();
    }

    // ---- pulled --------------------------------------------------------------------------------------------------------

    /** The server believes nothing: it wants a wrench, reach, a frame that stands as the client saw it, and only frames of the same body go along. */
    @GameTest(template = FIELD)
    public static void pullsAreChecked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        List<AirframeBlockEntity> f = row(level, on, 9, 0, 4, 8);
        AirframeBlockEntity other = row(level, on.south(5), 1, 0).getFirst(), first = f.getFirst();
        ServerPlayer player = wrench(helper, on);
        Pull good = pull(1, Part.HOOP, Grip.WIDTH, 40, first);
        assertTrue(helper, AirframeNetwork.handle(player, good) == 1 && first.getData().equals(set(outline(40, 20))), "pulled: " + first.getData());
        AirframeData was = first.getData();
        List<Pull> bad = List.of(new Pull(1, List.of(), good.turn(), good.part(), good.grip(), (short) 60), new Pull(1, good.frames(), (byte) (good.turn() ^ 1), good.part(), good.grip(), (short) 60),
                new Pull(1, good.frames(), good.turn(), (byte) 3, good.grip(), (short) 60), new Pull(1, good.frames(), good.turn(), (byte) -1, good.grip(), (short) 60),
                new Pull(1, good.frames(), good.turn(), good.part(), (byte) 7, (short) 60), new Pull(1, good.frames(), good.turn(), good.part(), (byte) -1, (short) 60),
                new Pull(1, List.of(on.east()), good.turn(), good.part(), good.grip(), (short) 60), new Pull(1, List.of(on.offset(1000000, 0, 0)), good.turn(), good.part(), good.grip(), (short) 60));
        for (Pull p : bad) {
            assertTrue(helper, AirframeNetwork.handle(player, p) == -1, "believed: " + p);
        }
        Pull more = pull(1, Part.HOOP, Grip.WIDTH, 60, first);
        ItemStack tool = player.getMainHandItem();
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        assertTrue(helper, AirframeNetwork.handle(player, more) == -1, "without a wrench");
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        player.moveTo(player.getX(), player.getY(), player.getZ() - 14);
        assertTrue(helper, AirframeNetwork.handle(player, more) == -1, "from afar");
        player.moveTo(player.getX(), player.getY(), player.getZ() + 3);
        assertTrue(helper, first.getData().equals(was) && AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, 40, first)) == 0, "changed by what was refused: " + first.getData());
        assertTrue(helper, AirframeNetwork.handle(player, more) == 1, "a big hoop can't be reached");
        WorldBorder border = level.getWorldBorder(); // a place where the player may not build
        double size = border.getSize();
        border.setSize(1);
        int outside = AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, 80, first));
        Clicker other2 = new Clicker(level, on.offset(1, 0, 2));
        other2.holds(FRAMES, 2).click(on.east(2), Direction.UP, Vec3.atCenterOf(on.east(2)), false);
        border.setSize(size);
        assertTrue(helper, outside == 0 && first.getData().hoop().width() == 60 && level.getBlockState(on.east(2)).equals(SPACER) && other2.left() == 2, "changed where the player may not build");
        // together
        AirframeData alone = other.getData();
        assertTrue(helper, AirframeNetwork.handle(player, pull(2, Part.HOOP, Grip.TOP, 50, first, f.getLast(), other)) == 2, "two of the body's three and one of another");
        assertTrue(helper, first.getData().hoop().equals(outline(60, 50)) && f.getLast().getData().hoop().equals(outline(24, 50)) && f.get(1).getData().hoop().top() == 20 && other.getData().equals(alone), "together: " + f.stream().map(AirframeBlockEntity::getData).toList());
        assertTrue(helper, AirframeNetwork.handle(player, pull(3, Part.OTHER, Grip.LENGTH, 20, first, f.getLast())) == 1 && f.getLast().getData().other() == null, "an end is pulled at two frames");
        // limits
        for (Grip g : Grip.values()) {
            for (int value : new int[] {Short.MIN_VALUE, Short.MAX_VALUE}) {
                for (Part part : Part.values()) {
                    AirframeNetwork.handle(wrench(helper, on), pull(4, part, g, value, first));
                    load(level, other, data(first));
                    assertTrue(helper, other.getData().equals(first.getData()), g + " of " + part + " pulled to " + value + ": " + first.getData());
                }
            }
        }
        helper.succeed();
    }

    /** An end grows from nothing, as a cone or, round what stands before the frame, as wide as its hoop; pulled in all the way it is gone, and out again it is as it was. */
    @GameTest(template = FIELD)
    public static void endsArePulledOutAndIn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 2, 8));
        AirframeBlockEntity f = row(level, on, 1, 0).getFirst();
        level.setBlock(on.east(), STONE, 3); // an engine in the nose
        ServerPlayer player = wrench(helper, on);
        Outline hoop = new Outline(40, 40, 8, 4, -8), cone = new Outline(20, 20, 4, 2, 2);
        f.setData(set(hoop));
        assertTrue(helper, AirframeNetwork.handle(player, pull(1, Part.OTHER, Grip.WIDTH, 30, f)) == 0, "an end that isn't there is wider");
        assertTrue(helper, AirframeNetwork.handle(player, pull(1, Part.OTHER, Grip.LENGTH, -1, f)) == 0 && f.getData().equals(set(hoop)), "pulled in, an end that isn't there: " + f.getData());
        AirframeNetwork.handle(player, pull(1, Part.OTHER, Grip.LENGTH, 30, f));
        AirframeNetwork.handle(player, pull(1, Part.ONE, Grip.LENGTH, 100, f));
        assertTrue(helper, f.getData().equals(new AirframeData(hoop, true, new End(48, hoop), new End(30, cone))), "pulled out: " + f.getData());
        assertTrue(helper, AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.LENGTH, 30, f)) == 0, "a hoop has a length");
        AirframeNetwork.handle(player, pull(2, Part.OTHER, Grip.TOP, 40, f));
        AirframeNetwork.handle(player, pull(3, Part.OTHER, Grip.LENGTH, -5, f));
        assertTrue(helper, AirframeNetwork.handle(player, pull(3, Part.OTHER, Grip.TOP, 50, f)) == 0, "an end that is gone is higher");
        assertTrue(helper, f.getData().end(false) == null && f.getData().outline(Part.OTHER) == null && f.getData().of(Part.OTHER, Grip.TOP) == 0, "pulled in: " + f.getData());
        AirframeNetwork.handle(player, pull(4, Part.OTHER, Grip.LENGTH, 10, f));
        assertTrue(helper, f.getData().end(false).equals(new End(10, new Outline(20, 38, 4, 2, 2))), "out again: " + f.getData());
        helper.succeed();
    }

    /** One stroke is one step, whatever it pulled; undo gives back also that nobody had pulled a hoop, and leaves alone what has changed since. */
    @GameTest(template = FIELD)
    public static void pullsAreUndone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        List<AirframeBlockEntity> f = row(level, on, 9, 0, 4, 8);
        AirframeBlockEntity a = f.get(0), b = f.get(1), c = f.get(2);
        level.setBlock(on.east(2).above(), STONE, 3);
        ServerPlayer player = wrench(helper, on);
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        Function<Boolean, AeroPanelHistory.Outcome> go = redo -> redo ? history.redo(player.server, level.dimension(), p -> true) : history.undo(player.server, level.dimension(), p -> true);
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            List<AirframeData> before = f.stream().map(AirframeBlockEntity::getData).toList();
            for (int w = 26; w <= 50; w += 2) {
                AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, w, a, b, c));
            }
            List<AirframeData> wide = f.stream().map(AirframeBlockEntity::getData).toList();
            AirframeNetwork.handle(player, pull(2, Part.HOOP, Grip.TOP, 60, a));
            assertTrue(helper, wide.stream().allMatch(d -> d.set() && d.hoop().width() == 50) && history.undoSteps() == 2, history.undoSteps() + " steps");
            assertTrue(helper, history.undo(player.server, level.dimension(), p -> false).skipped() == 1 && a.getData().hoop().top() == 60, "undone where the player may not build");
            assertTrue(helper, history.redo(player.server, level.dimension(), p -> false).skipped() == 1 && history.nextSize(false) == 1, "a step of one frame has " + history.nextSize(false));
            AeroPanelHistory.Outcome one = go.apply(false), two = go.apply(false);
            assertTrue(helper, one.restored() == 1 && two.restored() == 3 && f.stream().map(AirframeBlockEntity::getData).toList().equals(before), "undone: " + f.stream().map(AirframeBlockEntity::getData).toList());
            assertTrue(helper, one.describe(false).equals("Undid an airframe edit (1 frame)") && two.describe(false).equals("Undid an airframe edit (3 frames)"), two.describe(false));
            level.setBlock(on.east(2).above(2), STONE, 3); // they go by what stands there again
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, !a.getData().set() && a.getData().hoop().top() == 52, "undone it doesn't follow: " + a.getData());
            assertTrue(helper, go.apply(true).restored() == 3 && a.getData().equals(set(outline(50, 36))), "redone: " + a.getData());
            b.setData(set(outline(70, 70))); // someone else
            AeroPanelHistory.Outcome partly = go.apply(false);
            assertTrue(helper, partly.restored() == 2 && partly.skipped() == 1 && !a.getData().set() && b.getData().equals(set(outline(70, 70))), "undone over another's pull: " + partly);
            assertTrue(helper, partly.describe(false).equals("Undid an airframe edit (2 frames); 1 frame was changed since and left as they are"), partly.describe(false));
            // there and back is nothing to undo; a hoop that grows by itself in the middle of a stroke doesn't part it
            int steps = history.undoSteps();
            c.setData(set(outline(24, 20)));
            for (int w : new int[] {50, 52, 24}) {
                AirframeNetwork.handle(player, pull(20, Part.HOOP, Grip.WIDTH, w, c));
            }
            c.setData(new AirframeData(outline(24, 20), false, null, null));
            AirframeNetwork.handle(player, pull(21, Part.HOOP, Grip.LENGTH, 5, c));
            c.setData(c.getData().withHoop(outline(24, 36), false));
            AirframeNetwork.handle(player, pull(21, Part.HOOP, Grip.LENGTH, 3, c));
            assertTrue(helper, history.undoSteps() == steps + 1 && go.apply(false).restored() == 1 && c.getData().place() == null, "there and back, then a hoop that grows while it is moved: " + (history.undoSteps() - steps) + " steps, " + c.getData());
            // an end that isn't there pulled out and in again; then one that is, undone after the hoop has grown by itself
            c.setData(new AirframeData(outline(24, 20), false, null, null));
            assertTrue(helper, AirframeNetwork.handle(player, pull(25, Part.HOOP, Grip.WIDTH, 24, c)) == 0 && !c.getData().set(), "as wide as it was, and it doesn't follow any more");
            for (int n : new int[] {5, 9, 0}) {
                AirframeNetwork.handle(player, pull(23, Part.ONE, Grip.LENGTH, n, c));
            }
            assertTrue(helper, history.undoSteps() == steps && c.getData().end(true) == null, "an end out and in again: " + (history.undoSteps() - steps) + " steps, " + c.getData());
            AirframeNetwork.handle(player, pull(24, Part.ONE, Grip.LENGTH, 9, c));
            c.setData(c.getData().withHoop(outline(24, 36), false));
            assertTrue(helper, go.apply(false).restored() == 1 && c.getData().end(true) == null && c.getData().hoop().equals(outline(24, 36)) && !c.getData().set(), "undone, the end of a hoop that grew: " + c.getData());
            AirframeNetwork.handle(player, pull(26, Part.HOOP, Grip.SILL, 8, c));
            assertTrue(helper, go.apply(false).restored() == 1 && c.getData().equals(new AirframeData(outline(24, 36), false, c.getData().one(), null)), "undone, its sill: " + c.getData());
            // a hoop that is as large as it would be by itself: only that it follows again is there to undo
            AirframeData fits = c.fitted(c.getData()).withHoop(c.fitted(c.getData()).hoop(), true);
            c.setData(fits);
            assertTrue(helper, AirframeNetwork.handle(player, new AirframeNetwork.Fit(c.getBlockPos())) == 1 && !c.getData().set() && go.apply(false).restored() == 1 && c.getData().equals(fits), "undone, a hoop that fitted: " + c.getData());
            // wider and back: the same size, but it stays as it is from now on, and that can be undone
            AirframeData by = c.getData().withHoop(c.getData().hoop(), false);
            c.setData(by);
            AirframeNetwork.handle(player, pull(27, Part.HOOP, Grip.WIDTH, 50, c));
            AirframeNetwork.handle(player, pull(27, Part.HOOP, Grip.WIDTH, by.hoop().width(), c));
            assertTrue(helper, c.getData().set() && go.apply(false).restored() == 1 && c.getData().equals(by), "undone, wider and back: " + c.getData());
            // a cover taken off in the middle of a stroke parts it, or undo would paint what is there then
            c.setData(set(outline(24, 20)).withCover(Cover.CANVAS));
            AirframeNetwork.handle(player, pull(22, Part.HOOP, Grip.WIDTH, 50, c));
            c.setData(c.getData().withCover(null));
            AirframeNetwork.handle(player, pull(22, Part.HOOP, Grip.WIDTH, 52, c));
            assertTrue(helper, history.undoSteps() == steps + 2 && go.apply(false).restored() == 1 && c.getData().equals(set(outline(50, 20))), "pulled on without its cover: " + (history.undoSteps() - steps) + " steps, " + c.getData());
            // someone else's pull in between parts a stroke; panels and hoops are undone in the order they were made
            AirframeNetwork.handle(player, pull(7, Part.HOOP, Grip.WIDTH, 30, c));
            c.setData(set(outline(90, 20)));
            AirframeNetwork.handle(player, pull(7, Part.HOOP, Grip.WIDTH, 34, c));
            go.apply(false);
            assertTrue(helper, c.getData().equals(set(outline(90, 20))), "undone past another's pull: " + c.getData());
            level.setBlock(on.south(3), AerospaceRegistry.AERO_PANEL.get().defaultBlockState(), 3);
            AeroPanelBlockEntity panel = (AeroPanelBlockEntity) level.getBlockEntity(on.south(3));
            var flat = panel.getData();
            AeroPanelNetwork.handleEdit(player, new AeroPanelNetwork.Edit(8, List.of(AeroPanelNetwork.Op.height(on.south(3), 4, 4, AeroPanelEdits.Surface.UPPER, true, 0.8))));
            AirframeNetwork.handle(player, pull(8, Part.HOOP, Grip.WIDTH, 40, c)); // the same number by chance
            var shaped = panel.getData();
            go.apply(false);
            assertTrue(helper, c.getData().equals(set(outline(90, 20))) && panel.getData().equals(shaped) && !shaped.equals(flat), "the hoop first");
            go.apply(false);
            assertTrue(helper, panel.getData().equals(flat), "then the panel");
            AirframeNetwork.handle(player, pull(10, Part.HOOP, Grip.WIDTH, 46, c));
            AeroPanelNetwork.handleEdit(player, new AeroPanelNetwork.Edit(10, List.of(AeroPanelNetwork.Op.height(on.south(3), 4, 4, AeroPanelEdits.Surface.UPPER, true, 0.8))));
            go.apply(false);
            assertTrue(helper, panel.getData().equals(flat) && c.getData().hoop().width() == 46, "the panel first");
            go.apply(false);
            // an end pulled by someone else since; data of a newer Aerospace since
            AirframeNetwork.handle(player, pull(11, Part.HOOP, Grip.WIDTH, 44, c));
            c.setData(new AirframeData(c.getData().hoop(), true, new End(9, Outline.ROW), null));
            assertTrue(helper, go.apply(false).skipped() == 1 && c.getData().end(true) != null, "undone over another's end");
            c.setData(AirframeData.DEFAULT);
            AirframeNetwork.handle(player, pull(13, Part.HOOP, Grip.WIDTH, 44, c));
            c.setData(new AirframeData(c.getData().hoop(), true, null, null, null, 4));
            assertTrue(helper, go.apply(false).skipped() == 1 && Integer.valueOf(4).equals(c.getData().place()), "undone over a hoop that someone else has moved along the row");
            c.setData(AirframeData.DEFAULT);
            AirframeNetwork.handle(player, pull(12, Part.HOOP, Grip.WIDTH, 44, c));
            go.apply(false);
            CompoundTag newer = data(c);
            newer.putInt("Version", 4);
            load(level, c, newer);
            assertTrue(helper, go.apply(true).skipped() == 1 && c.hasKeptData() && data(c).equals(newer), "redone over a newer Aerospace's data");
            load(level, c, data(a));
            // a frame turned or gone since
            AirframeNetwork.handle(player, pull(9, Part.HOOP, Grip.WIDTH, 44, c));
            level.setBlock(c.getBlockPos(), WEST, 3);
            assertTrue(helper, go.apply(false).skipped() == 1, "undone on a frame that was turned");
            level.setBlock(c.getBlockPos(), SPACER, 3);
            assertTrue(helper, go.apply(true).skipped() == 1, "redone on no frame");
        }).thenSucceed();
    }

    /** A click rounds every hoop it lights up, with their ends, however far down the body they are; undone as one. */
    @GameTest(template = FIELD)
    public static void aBodyIsRoundedAtOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(2, 2, 8));
        List<AirframeBlockEntity> f = row(level, on, 20, 0, 6, 12, 19);
        AirframeBlockEntity first = f.getFirst(), left = f.get(1), last = f.getLast(), other = row(level, on.south(5), 1, 0).getFirst();
        AirframeData was = set(outline(40, 36)), round = set(new Outline(40, 40, 20, 20, -4));
        f.forEach(g -> g.setData(was));
        last.setData(new AirframeData(was.hoop(), true, null, new End(16, new Outline(20, 20, 4, 2, 2))));
        List<AirframeData> before = Stream.concat(f.stream(), Stream.of(other)).map(AirframeBlockEntity::getData).toList();
        ServerPlayer player = wrench(helper, on);
        Function<List<AirframeBlockEntity>, Integer> click = frames -> AirframeNetwork.handle(player, new AirframeNetwork.Round(frames.stream().map(AirframeBlockEntity::getBlockPos).toList()));
        ItemStack tool = player.getMainHandItem();
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        int wrench = click.apply(List.of(first));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        assertTrue(helper, wrench == -1 && click.apply(List.of(last, first)) == -1 && click.apply(List.of()) == -1, "with a wrench, or clicked from afar");
        assertTrue(helper, click.apply(List.of(first, f.get(2), last, other)) == 3 && first.getData().equals(round) && f.get(2).getData().equals(round) && left.getData().equals(was) && other.getData().equals(before.getLast())
                && last.getData().equals(new AirframeData(round.hoop(), true, null, new End(16, new Outline(20, 20, 10, 10, 2)))), "rounded: " + f.stream().map(AirframeBlockEntity::getData).toList());
        assertTrue(helper, click.apply(List.of(left)) == 1 && left.getData().equals(round) && click.apply(List.of(left)) == 0, "one alone: " + left.getData());
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        for (int restored : new int[] {1, 3}) {
            assertTrue(helper, history.undo(player.server, level.dimension(), p -> true).restored() == restored, "a click isn't undone as one");
        }
        assertTrue(helper, Stream.concat(f.stream(), Stream.of(other)).map(AirframeBlockEntity::getData).toList().equals(before), "undone: " + f.stream().map(AirframeBlockEntity::getData).toList());
        helper.succeed();
    }

    /** A pulled hoop goes round what stands in it again, and on following that; the rest of what was pulled stays. The server asks for the same as with a pull, and it is one step to undo. */
    @GameTest(template = FIELD)
    public static void aPulledHoopFitsItselfAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8)), inside = on.east(2).above();
        List<AirframeBlockEntity> f = row(level, on, 5, 0, 4);
        AirframeBlockEntity first = f.getFirst(), last = f.getLast();
        level.setBlock(inside, STONE, 3);
        Outline pulled = new Outline(60, 70, 9, 3, -12, 20), fits = new Outline(24, 40, 6, 6, -4, 20);
        AirframeData was = new AirframeData(pulled, true, null, new End(16, new Outline(20, 20, 4, 2, 2)), Cover.CANVAS, 3), to = was.withHoop(fits, false);
        f.forEach(g -> g.setData(was));
        ServerPlayer player = wrench(helper, on);
        Function<BlockPos, Integer> fit = pos -> AirframeNetwork.handle(player, new AirframeNetwork.Fit(pos));
        ItemStack tool = player.getMainHandItem();
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        int wrench = fit.apply(on);
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        player.moveTo(player.getX(), player.getY(), player.getZ() - 14);
        int far = fit.apply(on);
        player.moveTo(player.getX(), player.getY(), player.getZ() + 14);
        WorldBorder border = level.getWorldBorder(); // a place where the player may not build
        double size = border.getSize();
        border.setSize(1);
        int outside = fit.apply(on);
        border.setSize(size);
        assertTrue(helper, wrench == -1 && far == -1 && fit.apply(on.east()) == -1 && outside == 0 && first.getData().equals(was), "changed by what was refused: " + first.getData());
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        assertTrue(helper, fit.apply(on) == 1 && first.getData().equals(to) && last.getData().equals(was), "fitted: " + first.getData());
        assertTrue(helper, fit.apply(on) == 0 && history.undoSteps() == 1, "fitted again it is another step");
        assertTrue(helper, history.undo(player.server, level.dimension(), p -> true).restored() == 1 && first.getData().equals(was) && history.redo(player.server, level.dimension(), p -> true).restored() == 1
                && first.getData().equals(to), "undone and redone: " + first.getData());
        CompoundTag newer = data(last);
        newer.putInt("Version", 4);
        load(level, last, newer);
        assertTrue(helper, fit.apply(last.getBlockPos()) == 0 && data(last).equals(newer), "a newer Aerospace's data is fitted");
        AirframeNetwork.handle(player, pull(2, Part.OTHER, Grip.LENGTH, 20, first)); // its end is another matter
        level.setBlock(inside.above(), STONE, 3);
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> assertTrue(helper, first.getData().hoop().top() == 52 && !first.getData().set() && first.getData().other().length() == 20, "fitted it doesn't follow: " + first.getData())).thenExecute(() -> {
            AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, 30, first));
            level.setBlock(inside.above(), Blocks.AIR.defaultBlockState(), 3);
        }).thenIdle(LOOKED).thenExecute(() -> assertTrue(helper, first.getData().hoop().top() == 52 && first.getData().hoop().width() == 30, "pulled since, it goes on following: " + first.getData())).thenSucceed();
    }

    /** On a craft it is fitted once, and keeps that. */
    @GameTest(template = FIELD)
    public static void aHoopAboardIsFittedOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(8, 2, 8));
        row(level, on, 5, 0, 4);
        level.setBlock(on.east(2).above(), STONE, 3);
        level.setBlock(on.east(2).above(2), STONE, 3);
        List<BlockPos> all = Stream.concat(IntStream.range(0, 5).mapToObj(on::east), Stream.of(on.east(2).above(), on.east(2).above(2))).toList();
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, on, all, BoundingBox3i.from(all));
        BoundingBox3ic b = craft.getPlot().getBoundingBox();
        AirframeBlockEntity f = BlockPos.betweenClosedStream(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).map(q -> at(level, q)).filter(Objects::nonNull).findFirst().orElseThrow();
        f.setData(set(outline(80, 80)));
        ServerPlayer player = wrench(helper, on);
        assertTrue(helper, AirframeNetwork.handle(player, new AirframeNetwork.Fit(f.getBlockPos())) == 1 && f.getData().equals(set(outline(24, 52))), "fitted aboard: " + f.getData());
        assertTrue(helper, AeroPanelHistory.of(player.getUUID()).undo(player.server, level.dimension(), p -> true).restored() == 1 && f.getData().equals(set(outline(80, 80))), "undone aboard: " + f.getData());
        craft.markRemoved();
        helper.startSequence().thenIdle(25).thenSucceed();
    }

    /** A flood of the largest pulls there are is cut off; how long the rest takes is in the log. */
    @GameTest(template = FIELD)
    public static void aFloodOfPullsIsCutOff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos foot = helper.absolutePos(new BlockPos(12, 1, 12));
        for (int y = 0; y < AirframeRow.MOST; y++) {
            level.setBlock(foot.above(y), frame(Direction.NORTH, Direction.UP, false), 2);
        }
        AirframeBlockEntity[] all = IntStream.range(0, AirframeRow.MOST).mapToObj(y -> at(level, foot.above(y))).toArray(AirframeBlockEntity[]::new);
        ServerPlayer player = wrench(helper, foot);
        long start = System.nanoTime();
        int through = 0;
        for (int n = 0; n < 200; n++) {
            through += AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, 30 + 2 * (n % 9), all)) >= 0 ? 1 : 0;
        }
        double ms = (System.nanoTime() - start) / 1e6;
        CreateAerospace.LOGGER.info("[airframe] {} of 200 pulls at {} frames took {} ms", through, all.length, ms);
        assertTrue(helper, through == 54, through + " of 200 got through");
        for (int y = 0; y < AirframeRow.MOST; y++) {
            level.setBlock(foot.above(y), Blocks.AIR.defaultBlockState(), 2);
        }
        helper.succeed();
    }

    // ---- its weight ----------------------------------------------------------------------------------------------------

    /** Sable weighs what the state says, and the state goes by the hoop and the ends that are there. */
    @GameTest(template = FIELD)
    public static void framesWeighWhatTheirHoopsDo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 4));
        for (int w = 0; w < 16; w++) {
            BlockState s = EAST.setValue(AirframeBlock.WEIGHT, w);
            double mass = PhysicsBlockPropertyHelper.getMass(level, on, s), volume = PhysicsBlockPropertyHelper.getVolume(s), wants = AirframeBlock.LIGHTEST * Math.pow(AirframeBlock.STEP, w);
            assertTrue(helper, Math.abs(mass - wants) < 1e-3 * wants && Math.abs(volume - Math.min(1, 2 * mass)) < 1e-3 * wants, "step " + w + " weighs " + mass + ", not " + wants + ", and has the volume " + volume);
        }
        assertTrue(helper, PhysicsBlockPropertyHelper.getMass(level, on, SPACER) == 0.15, "a spacer weighs " + PhysicsBlockPropertyHelper.getMass(level, on, SPACER));
        List<AirframeBlockEntity> f = row(level, on, 5, 0, 4);
        End end = new End(20, new Outline(64, 64, 0, 0, -4));
        f.getFirst().setData(new AirframeData(new Outline(64, 64, 0, 0, -4), true, end, null)); // its end sleeps in the bay
        f.getLast().setData(new AirframeData(new Outline(64, 64, 0, 0, -4), true, end, end));
        AirframeBlockEntity g = row(level, on.south(6), 1, 0).getFirst(); // while it is pulled its state stays: Sable weighs the whole craft anew each time
        int[] ticks = {0};
        helper.onEachTick(() -> {
            if (ticks[0]++ < LOOKED) {
                g.setData(set(outline(40 + 4 * ticks[0], 60)));
                assertTrue(helper, g.getBlockState().getValue(AirframeBlock.WEIGHT).equals(EAST.getValue(AirframeBlock.WEIGHT)), "it is weighed at every pixel");
            }
        });
        helper.startSequence().thenIdle(3 * LOOKED).thenExecute(() -> { // twelve pulls, ten ticks of rest, and up to ten till it looks
            assertTrue(helper, g.getBlockState().getValue(AirframeBlock.WEIGHT) > EAST.getValue(AirframeBlock.WEIGHT), "pulled it weighs what it did");
            double hoop = PhysicsBlockPropertyHelper.getMass(level, on, f.getFirst().getBlockState()), both = PhysicsBlockPropertyHelper.getMass(level, on, f.getLast().getBlockState());
            assertTrue(helper, Math.abs(hoop / (0.2 + 0.02 * 16) - 1) < 0.14 && Math.abs(both / (0.2 + 0.02 * 32) - 1) < 0.14, "a hoop of 4 by 4 weighs " + hoop + ", with an end like it " + both);
            f.getFirst().setData(new AirframeData(new Outline(114, 114, 0, 0, -4), true, null, null));
            level.setBlock(on.east(3), Blocks.AIR.defaultBlockState(), 3);
        }).thenIdle(2 * LOOKED).thenExecute(() -> {
            double large = PhysicsBlockPropertyHelper.getMass(level, on, f.getFirst().getBlockState());
            assertTrue(helper, Math.abs(large / (0.2 + 0.02 * 28.5) - 1) < 0.14, "the largest hoop weighs " + large);
            assertTrue(helper, level.getBlockEntity(on) == f.getFirst(), "it was put there anew");
        }).thenSucceed();
    }

    // ---- turned, copied, moved ----------------------------------------------------------------------------------------

    private static final Vec3i SIZE = new Vec3i(9, 3, 3);

    /** Frames that look both ways and one that is mirrored; an end on either side; one that nobody has pulled, round a seat. */
    private static void build(ServerLevel level, BlockPos on) {
        for (int x = 0; x < 9; x++) {
            level.setBlock(on.offset(x, 0, 1), SPACER, 3);
        }
        level.setBlock(on.offset(0, 0, 1), WEST, 3);
        level.setBlock(on.offset(3, 0, 1), frame(Direction.UP, Direction.EAST, true), 3);
        level.setBlock(on.offset(8, 0, 1), EAST, 3);
        level.setBlock(on.offset(5, 1, 1), SEAT, 3);
        at(level, on.offset(0, 0, 1)).setData(new AirframeData(new Outline(30, 40, 8, 3, -6), true, new End(20, new Outline(12, 10, 2, 2, 4)), new End(9, Outline.ROW), null, -5)); // it looks west
        at(level, on.offset(3, 0, 1)).setData(new AirframeData(Outline.ROW, false, null, null, null, 11));
        at(level, on.offset(8, 0, 1)).setData(new AirframeData(new Outline(22, 50, 1, 9, -2), true, new End(33, new Outline(8, 14, 3, 1, 20)), null, null, -16));
    }

    private static final List<BlockPos> BUILT = List.of(new BlockPos(0, 0, 1), new BlockPos(3, 0, 1), new BlockPos(8, 0, 1));

    private static void assertCopied(GameTestHelper helper, List<List<Vec3>> was, List<AirframeData> data, Function<BlockPos, BlockPos> to, Function<Vec3, Vec3> moved, boolean set, String how) {
        for (int k = 0; k < BUILT.size(); k++) {
            AirframeBlockEntity f = at(helper.getLevel(), to.apply(BUILT.get(k)));
            assertTrue(helper, f != null, how + ": frame " + k + " isn't there");
            assertTrue(helper, f.getData().equals(set ? data.get(k).withHoop(data.get(k).hoop(), true) : data.get(k)), how + ": frame " + k + " has " + f.getData());
            assertTrue(helper, isSame(was.get(k).stream().map(moved).toList(), corners(f)), how + ": frame " + k + "'s hoop or ends stand elsewhere");
        }
        assertTrue(helper, AirframeRow.body(at(helper.getLevel(), to.apply(BUILT.getFirst()))).size() == 3, how + ": no longer one body");
    }

    /** By vanilla's structures and by Create's schematics, turned and mirrored every way. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void copiesLookLikeTheOriginal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(2, 1, 2));
        build(level, on);
        Clicker player = new Clicker(level, on.above(5));
        player.setGameMode(GameType.CREATIVE);
        List<Runnable> checks = new ArrayList<>();
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            List<List<Vec3>> was = BUILT.stream().map(p -> corners(at(level, on.offset(p))).stream().map(v -> v.subtract(Vec3.atLowerCornerOf(on))).toList()).toList();
            List<AirframeData> data = BUILT.stream().map(p -> at(level, on.offset(p)).getData()).toList();
            assertTrue(helper, !data.get(1).set() && data.get(1).hoop().equals(outline(24, 48)) && was.getFirst().size() == 28 && was.getLast().size() == 28, "built: " + data);
            StructureTemplate template = new StructureTemplate();
            template.fillFromWorld(level, on, SIZE, false, null);
            int n = 0;
            for (Rotation rotation : Rotation.values()) {
                for (Mirror mirror : Mirror.values()) {
                    for (boolean schematic : new boolean[] {false, true}) {
                        BlockPos anchor = helper.absolutePos(new BlockPos(12, 10 + 6 * n++, 12));
                        if (schematic) {
                            new SchematicPlacePacket(SpoolGameTests.export(level, "airframe.nbt", on, SIZE, anchor, rotation, mirror)).handle(player);
                        } else {
                            template.placeInWorld(level, anchor, anchor, new StructurePlaceSettings().setRotation(rotation).setMirror(mirror), level.random, 2);
                        }
                        String how = (schematic ? "schematic " : "structure ") + rotation + " " + mirror;
                        checks.add(() -> assertCopied(helper, was, data, p -> anchor.offset(StructureTemplate.transform(p, mirror, rotation, BlockPos.ZERO)),
                                v -> StructureTemplate.transform(v, mirror, rotation, BlockPos.ZERO).add(Vec3.atLowerCornerOf(anchor)), schematic, how));
                        checks.add(() -> BlockPos.betweenClosed(anchor.offset(-9, 0, -9), anchor.offset(9, 2, 9)).forEach(q -> level.setBlock(q, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE)));
                    }
                }
            }
        }).thenIdle(LOOKED).thenExecute(() -> checks.forEach(Runnable::run)).thenSucceed();
    }

    /** On a bearing that puts it down a quarter turn on, standing upright. */
    @GameTest(template = FIELD)
    public static void aBearingTakesABodyAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(new BlockPos(12, 24, 4)), row = base.south(); // over the field's own roof
        level.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.SOUTH), 3);
        for (int k = 0; k <= 8; k++) {
            level.setBlock(row.offset(k, 0, 0), k == 2 || k == 6 ? k == 2 ? WEST : EAST : Blocks.SLIME_BLOCK.defaultBlockState(), 3);
        }
        AirframeData a = new AirframeData(new Outline(30, 40, 8, 3, -6), true, new End(20, new Outline(12, 10, 2, 2, 4)), null, null, -9), b = set(new Outline(22, 50, 1, 9, -2));
        at(level, row.east(2)).setData(a);
        at(level, row.east(6)).setData(b);
        Vec3 middle = Vec3.atCenterOf(row);
        List<List<Vec3>> was = Stream.of(2, 6).map(k -> corners(at(level, row.east(k))).stream().map(v -> v.subtract(middle)).toList()).toList();
        MechanicalBearingBlockEntity bearing = (MechanicalBearingBlockEntity) level.getBlockEntity(base);
        bearing.assemble();
        assertTrue(helper, bearing.getMovedContraption() != null && level.getBlockState(row.east(6)).isAir(), "the bearing leaves some behind");
        bearing.getMovedContraption().setAngle(90);
        bearing.disassemble();
        List<AirframeBlockEntity> there = BlockPos.betweenClosedStream(row.offset(-9, -9, 0), row.offset(9, 9, 0)).map(q -> at(level, q)).filter(Objects::nonNull).toList();
        assertTrue(helper, there.size() == 2 && there.stream().allMatch(f -> f.getBlockPos().getX() == row.getX()), "put down upright, frames: " + there.size());
        int up = Integer.signum(there.getFirst().getBlockPos().getY() - row.getY());
        for (int k = 0; k < 2; k++) {
            AirframeBlockEntity f = at(level, row.above(up * (k == 0 ? 2 : 6)));
            assertTrue(helper, f != null && f.getData().equals(k == 0 ? a : b), "put down it has " + (f == null ? null : f.getData()));
            assertTrue(helper, isSame(was.get(k).stream().map(v -> new Vec3(-up * v.y, up * v.x, v.z).add(middle)).toList(), corners(f)), "put down, frame " + k + "'s hoop or ends stand elsewhere");
        }
        helper.succeed();
    }

    /** Assembled, its hoops keep the size they have; landed on another heading it stands there as it flew, and goes by nothing it finds there. */
    @GameTest(template = FIELD)
    public static void aCraftTakesItsBodyAlong(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(8, 2, 8));
        build(level, on);
        List<BlockPos> all = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        List<List<Vec3>> was = new ArrayList<>();
        List<AirframeData> data = new ArrayList<>();
        double[] heavy = {0, 0};
        helper.onEachTick(() -> aboard.forEach(f -> tick(level, f))); // no block entity on a craft ticks in these tests
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            BUILT.forEach(p -> was.add(corners(at(level, on.offset(p))).stream().map(v -> v.subtract(Vec3.atLowerCornerOf(on))).toList()));
            BUILT.forEach(p -> data.add(at(level, on.offset(p)).getData()));
            BlockPos.betweenClosed(on, on.offset(8, 2, 2)).forEach(q -> {
                if (!level.getBlockState(q).isAir()) {
                    all.add(q.immutable());
                }
            });
            craft[0] = SubLevelAssemblyHelper.assembleBlocks(level, all.getFirst(), all, BoundingBox3i.from(all));
            BoundingBox3ic b = craft[0].getPlot().getBoundingBox();
            BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).forEach(q -> {
                if (at(level, q) instanceof AirframeBlockEntity f) {
                    aboard.add(f);
                }
            });
            assertTrue(helper, aboard.size() == 3 && !aboard.get(1).getData().set(), "aboard: " + aboard.size());
        }).thenIdle(LOOKED).thenExecute(() -> {
            BlockPos up = aboard.getFirst().getBlockPos().subtract(BUILT.getFirst());
            assertCopied(helper, was, data, up::offset, v -> v.add(Vec3.atLowerCornerOf(up)), true, "on the craft");
            double weight = all.stream().map(q -> up.offset(q.subtract(on))).mapToDouble(q -> PhysicsBlockPropertyHelper.getMass(level, q, level.getBlockState(q))).sum();
            assertTrue(helper, Math.abs(craft[0].getMassTracker().getMass() - weight) < 1e-6 && weight > 1.5, "it weighs " + craft[0].getMassTracker().getMass() + ", its blocks " + weight);
            heavy[0] = craft[0].getMassTracker().getMass();
            heavy[1] = PhysicsBlockPropertyHelper.getMass(level, up, aboard.get(1).getBlockState());
            aboard.get(1).setData(set(outline(100, 100)));
        }).thenIdle(2 * LOOKED).thenExecute(() -> {
            BlockPos up = aboard.getFirst().getBlockPos().subtract(BUILT.getFirst()), q = aboard.get(1).getBlockPos();
            double more = PhysicsBlockPropertyHelper.getMass(level, q, level.getBlockState(q)) - heavy[1];
            assertTrue(helper, more > 0.1 && Math.abs(craft[0].getMassTracker().getMass() - heavy[0] - more) < 1e-3, "pulled aboard it weighs " + more + " more, the craft " + (craft[0].getMassTracker().getMass() - heavy[0]));
            aboard.get(1).setData(data.get(1).withHoop(data.get(1).hoop(), true));
            level.setBlock(up.offset(5, 2, 1), STONE, 3); // built on: a craft's hoops wait for a hand
        }).thenIdle(LOOKED).thenExecute(() -> {
            BlockPos up = aboard.getFirst().getBlockPos().subtract(BUILT.getFirst());
            assertTrue(helper, aboard.get(1).getData().hoop().equals(data.get(1).hoop()), "built on in flight its hoop is " + aboard.get(1).getData().hoop());
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up, on, Rotation.CLOCKWISE_90, false);
        }).thenIdle(LOOKED).thenExecute(() -> {
            Rotation turn = Stream.of(Rotation.CLOCKWISE_90, Rotation.COUNTERCLOCKWISE_90).filter(r -> at(level, on.offset(BUILT.getLast().rotate(r))) != null).findFirst().orElse(null);
            assertTrue(helper, turn != null, "landed it isn't where a quarter turn puts it");
            assertCopied(helper, was, data, p -> on.offset(p.rotate(turn)), v -> StructureTemplate.transform(v, Mirror.NONE, turn, BlockPos.ZERO).add(Vec3.atLowerCornerOf(on)), true, "landed");
        }).thenIdle(25).thenSucceed(); // Sable drops the emptied craft a few ticks later
    }

    @SuppressWarnings("unchecked")
    static void tick(ServerLevel level, AirframeBlockEntity f) {
        BlockEntityTicker<AirframeBlockEntity> t = f.getBlockState().getTicker(level, (BlockEntityType<AirframeBlockEntity>) f.getType());
        t.tick(level, f.getBlockPos(), f.getBlockState(), f);
    }

    /** What a frame draws goes by the next ones: the hoop at a body's end stands at its outer face, and a bay goes on to where the next hoop stands. */
    @GameTest(template = FIELD)
    public static void whatIsDrawnGoesByTheNextFrames(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 4));
        row(level, on, 9, 0, 4, 8);
        level.setBlock(on.east(4), WEST, 3);
        at(level, on).setData(set(outline(40, 40)));
        Look a = Look.of(at(level, on)), b = Look.of(at(level, on.east(4))), c = Look.of(at(level, on.east(8)));
        assertTrue(helper, a.plane() == -0.5 && a.side(false).distance() == 0 && a.side(true).distance() == 4 && !a.side(true).last() && a.plane(true) == 4, "the first one's look: " + a);
        assertTrue(helper, b.plane() == 0 && b.side(false).last() && b.side(false).distance() == 4 && b.plane(true) == 4.5 && b.plane(false) == -4.5, "the middle one's look: " + b);
        assertTrue(helper, b.side(true).hoop().equals(outline(40, 40)), "the middle one sees its neighbor's hoop as " + b.side(true).hoop());
        at(level, on).setData(set(outline(44, 40)));
        assertTrue(helper, !Look.of(at(level, on.east(4))).equals(b) && Look.of(at(level, on.east(8))).equals(c), "a neighbor's pull isn't seen");
        level.setBlock(on.east(2), Blocks.AIR.defaultBlockState(), 3);
        assertTrue(helper, Look.of(at(level, on)).plane() == 0 && Look.of(at(level, on)).side(true).distance() == 0, "alone it still has a bay");
        helper.succeed();
    }

    /**
     * A hoop pulled along the row: both frames of a bay see it in the same place, whichever way each looks; two never meet; it goes no further than there is room, keeps what it was pulled to for when there is more,
     * and stands still whatever comes and goes further off. Each of a player's other works on the frame leaves it where it is.
     */
    @GameTest(template = FIELD)
    public static void hoopsMoveAlongTheirRow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(2, 2, 4));
        Random r = new Random(3);
        for (int n = 0; n < 300; n++) {
            TreeSet<Integer> at = new TreeSet<>(Set.of(0));
            for (int k = r.nextInt(4); k >= 0; k--) {
                at.add(at.last() + 1 + r.nextInt(n % 2 == 0 ? 2 : 5));
            }
            for (int k = 0; k <= at.last(); k++) {
                level.setBlock(on.east(k), at.contains(k) ? frame(Direction.UP, r.nextBoolean() ? Direction.EAST : Direction.WEST, r.nextBoolean()) : SPACER, 2);
            }
            List<AirframeBlockEntity> f = at.stream().map(k -> at(level, on.east(k))).toList();
            f.forEach(g -> g.setData(new AirframeData(Outline.ROW, true, null, null, null, r.nextInt(4) == 0 ? null : r.nextInt(49) - 24)));
            double[] stands = f.stream().mapToDouble(g -> x(g, on) + east(g) * Look.of(g).plane()).toArray();
            for (int k = 0; k < f.size(); k++) {
                AirframeBlockEntity g = f.get(k);
                Look look = Look.of(g);
                boolean to = east(g) > 0;
                String how = Arrays.toString(stands) + " in " + at;
                double off = stands[k] - x(g, on), itself = k == 0 ? -0.5 : k == f.size() - 1 ? 0.5 : 0;
                assertTrue(helper, g.getData().place() == null ? off == itself : off * g.getData().place() * east(g) >= 0 && Math.abs(off) <= Math.abs(g.getData().place()) / 16.0, "hoop " + k + " was pulled to " + g.getData().place() + ", " + how);
                assertTrue(helper, k == 0 || stands[k] - stands[k - 1] >= 0.25, "two hoops meet: " + how);
                for (int next : new int[] {k - 1, k + 1}) {
                    assertTrue(helper, next < 0 || next == f.size() || x(g, on) + east(g) * look.plane(next > k == to) == stands[next], "from frame " + k + " hoop " + next + " is seen at " + look.plane(next > k == to) + ", " + how);
                }
            }
            BlockPos.betweenClosed(on, on.east(at.last())).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
        }
        List<AirframeBlockEntity> f = row(level, on, 13, 0, 6, 12);
        AirframeBlockEntity first = f.getFirst(), middle = f.get(1);
        ServerPlayer player = wrench(helper, middle.getBlockPos());
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        assertTrue(helper, AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.LENGTH, -100, middle, first)) == 1 && middle.getData().equals(new AirframeData(Outline.ROW, false, null, null, null, -24)) && first.getData().place() == null, "pulled: " + middle.getData() + ", and with it " + first.getData());
        level.setBlock(on.east(4), WEST, 3); // two blocks on
        assertTrue(helper, middle.getData().place() == -24 && Look.of(middle).plane() == -14 / 16.0, "beside a new frame it stands at " + Look.of(middle).plane());
        assertTrue(helper, AirframeNetwork.handle(player, pull(3, Part.HOOP, Grip.LENGTH, -24, middle)) == 1 && middle.getData().place() == -14, "pulled there: " + middle.getData());
        history.undo(player.server);
        level.setBlock(on.east(4), SPACER, 3);
        level.setBlock(on.east(12), SPACER, 3); // the body ends at it now
        assertTrue(helper, Look.of(middle).plane() == -1.5, "with room again it stands at " + Look.of(middle).plane());
        for (Runnable work : List.<Runnable>of(() -> AirframeNetwork.handle(player, pull(4, Part.HOOP, Grip.WIDTH, 40, middle)), () -> AirframeNetwork.handle(player, pull(5, Part.OTHER, Grip.LENGTH, 20, middle)), () -> AirframeNetwork.handle(player, pull(6, Part.ONE, Grip.LENGTH, 20, middle)),
                () -> middle.setData(middle.getData().withCover(Cover.CANVAS)), () -> middle.setData(middle.getData().withCover(null)), () -> history.undo(player.server))) {
            work.run();
            assertTrue(helper, middle.getData().place() == -24, "after other work it is at " + middle.getData().place());
        }
        history.undo(player.server);
        history.undo(player.server);
        history.undo(player.server);
        assertTrue(helper, middle.getData().place() == null, "undone: " + middle.getData());
        assertTrue(helper, AirframeNetwork.handle(player, pull(7, Part.HOOP, Grip.LENGTH, 24, middle)) == 1 && middle.getData().place() == 24, "at the body's end: " + middle.getData());
        assertTrue(helper, AirframeNetwork.handle(player, pull(7, Part.HOOP, Grip.LENGTH, 8, middle)) == 1 && middle.getData().place() == null, "back at the outer face it doesn't stand by itself: " + middle.getData());
        level.setBlock(on.east(5), Blocks.AIR.defaultBlockState(), 3);
        assertTrue(helper, AirframeNetwork.handle(player, pull(8, Part.HOOP, Grip.LENGTH, 10, middle)) == 0 && Look.of(middle).plane() == 0, "alone it moves");
        helper.succeed();
    }

    /** What stands on a frame whose hoop was pulled away is in the next one's bay, and that one goes round it. */
    @GameTest(template = FIELD, timeoutTicks = 600)
    public static void aHoopHoldsWhatAPulledOneLeft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 8));
        List<AirframeBlockEntity> f = row(level, on, 9, 0, 4, 8);
        BlockPos.betweenClosed(on.offset(4, 1, 0), on.offset(4, 3, 0)).forEach(p -> level.setBlock(p, STONE, 3));
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(0).getData().hoop().top() == 20 && f.get(1).getData().hoop().top() == 68, "by themselves: " + f.stream().map(g -> g.getData().hoop()).toList());
            f.get(1).setData(new AirframeData(f.get(1).getData().hoop(), false, null, null, null, 24));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(0).getData().hoop().top() == 68 && f.get(1).getData().hoop().top() == 68 && f.get(2).getData().hoop().top() == 20, "with one pulled away: " + f.stream().map(g -> g.getData().hoop()).toList());
            BlockPos.betweenClosed(on.offset(4, 1, 0), on.offset(4, 3, 0)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 3));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(1).getData().hoop().top() == 20 && Integer.valueOf(24).equals(f.get(1).getData().place()), "with a smaller hoop again: " + f.get(1).getData());
            BlockPos.betweenClosed(on.offset(4, 1, 0), on.offset(4, 3, 0)).forEach(p -> level.setBlock(p, STONE, 3));
            f.get(1).setData(new AirframeData(f.get(1).getData().hoop(), false, null, null, null, -24));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(0).getData().hoop().top() == 20 && f.get(2).getData().hoop().top() == 68, "pulled away from the other one: " + f.stream().map(g -> g.getData().hoop()).toList());
            BlockPos.betweenClosed(on.offset(4, 1, 0), on.offset(4, 3, 0)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 3));
            BlockPos.betweenClosed(on.offset(3, 1, 0), on.offset(3, 3, 0)).forEach(p -> level.setBlock(p, STONE, 3));
            f.get(1).setData(new AirframeData(f.get(1).getData().hoop(), false, null, null, null, -16));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(0).getData().hoop().top() == 68, "what a hoop was pulled into is half in the bay before it: " + f.get(0).getData().hoop());
            level.setBlock(on.east(9), SPACER, 3);
            BlockPos.betweenClosed(on.offset(9, 1, 0), on.offset(9, 3, 0)).forEach(p -> level.setBlock(p, STONE, 3));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(2).getData().hoop().top() == 20, "what stands past the end: " + f.get(2).getData().hoop());
            f.get(2).setData(new AirframeData(f.get(2).getData().hoop(), false, null, null, null, 24));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(2).getData().hoop().top() == 68, "its hoop pulled out over that: " + f.get(2).getData().hoop());
            BlockPos.betweenClosed(on.offset(3, 1, 0), on.offset(3, 3, 0)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 3));
            level.setBlock(on.west(), SPACER, 3);
            BlockPos.betweenClosed(on.offset(-1, 1, 0), on.offset(-1, 3, 0)).forEach(p -> level.setBlock(p, STONE, 3));
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.get(0).getData().hoop().top() == 20, "what stands before the other end: " + f.get(0).getData().hoop());
            f.get(0).setData(new AirframeData(f.get(0).getData().hoop(), false, null, null, null, -24));
        }).thenIdle(LOOKED).thenExecute(() -> assertTrue(helper, f.get(0).getData().hoop().top() == 68, "the other end's hoop pulled out over that: " + f.get(0).getData().hoop())).thenSucceed();
    }

    private static double x(AirframeBlockEntity f, BlockPos on) {
        return f.getBlockPos().getX() - on.getX();
    }

    private static int east(AirframeBlockEntity f) {
        return AeroPanelFrame.axes(f.getBlockState()).v() == Direction.EAST ? 1 : -1;
    }

    /** A frame's own block is drawn where it lies inside the skin or stands out past the body's end, not where it would come through; and nothing beside it is left undrawn for it. */
    @GameTest(template = "empty")
    public static void noFrameComesThroughTheSkin(GameTestHelper helper) {
        Outline wide = new Outline(40, 40, 6, 6, -8), just = new Outline(16, 16, 0, 0, 0), round = new Outline(20, 20, 10, 10, -2), narrow = new Outline(12, 40, 2, 2, -8), high = new Outline(24, 30, 4, 4, 4);
        End nose = new End(24, new Outline(6, 6, 2, 2, 5)), blunt = new End(24, wide);
        record Case(String what, boolean drawn, AirframeData frame) {}
        for (Case c : List.of(new Case("bare", true, new AirframeData(narrow, true, null, null)), new Case("wide", true, HullGameTests.data(wide, null, null)), new Case("as large as the row", true, HullGameTests.data(just, null, null)),
                new Case("round", false, HullGameTests.data(round, null, null)), new Case("narrow", false, HullGameTests.data(narrow, null, null)), new Case("over the row's bottom", false, HullGameTests.data(high, null, null)), new Case("under the row's top", false, HullGameTests.data(new Outline(40, 14, 2, 2, -4), null, null)),
                new Case("wide, a long way behind", true, HullGameTests.data(wide, null, null, 8)), new Case("narrow, a long way behind", true, HullGameTests.data(narrow, null, null, 8)), new Case("narrow, a little way behind", true, HullGameTests.data(narrow, null, null, 4)), new Case("in the nose", false, HullGameTests.data(wide, null, nose, 8)), new Case("in a blunt nose", true, HullGameTests.data(wide, null, blunt, 8)), new Case("a long way behind a hoop whose nose widens", true, HullGameTests.data(new Outline(20, 20, 0, 0, -2), null, blunt, -24)))) {
            assertTrue(helper, HullRulesGameTests.stations(Map.of(0, c.frame.cover() == null ? c.frame : withOpen(c.frame), 4, HullGameTests.data(wide, null, null)), true).getFirst().look().showsCube(), c.what + ", all its panels open: its block isn't drawn");
            Look look = HullRulesGameTests.stations(Map.of(0, c.frame, 4, HullGameTests.data(wide, null, null)), true).getFirst().look();
            for (int hole : new int[] {-1, 0, 1}) {
                assertTrue(helper, new Look(look.axes(), look.data(), look.one(), look.other(), 0, true, false, Set.of(hole, 4)).showsCube(), c.what + ", its skin shot away at " + hole + ": its block isn't drawn");
            }
            assertTrue(helper, new Look(look.axes(), look.data(), look.one(), look.other(), 0, true, false, Set.of(-2, 2)).showsCube() == c.drawn, c.what + ", with holes further off");
            assertTrue(helper, look.showsCube() == c.drawn, c.what + (c.drawn ? ": its block isn't drawn" : ": its block is drawn"));
        }
        assertTrue(helper, !HullRulesGameTests.stations(Map.of(0, HullGameTests.data(wide, null, null), 1, HullGameTests.data(new Outline(14, 40, 0, 0, -8), null, null), 2, HullGameTests.data(wide, null, null)), true).get(1).look().showsCube(), "in a waist that is narrower than a block at the hoop alone its block is drawn");
        assertTrue(helper, HullRulesGameTests.stations(Map.of(0, HullGameTests.data(wide, null, null), 4, HullGameTests.data(narrow, null, null, -4)), true).getLast().look().showsCube(), "narrow, a little way before the other end: its block isn't drawn");
        for (Integer place : new Integer[] {null, -2}) { // the next hoop, a very small one, comes nearer
            assertTrue(helper, HullRulesGameTests.stations(Map.of(0, HullGameTests.data(wide, null, null), 1, HullGameTests.data(wide, null, null), 2, HullGameTests.data(HullGameTests.round(0.25), null, null, place)), true).get(1).look().showsCube() == (place == null), "beside one at " + place);
        }
        assertTrue(helper, !EAST.canOcclude() && !EAST.isSuffocating(helper.getLevel(), helper.absolutePos(BlockPos.ZERO)), "its neighbors aren't drawn toward it, or who gets into it sees nothing");
        assertTrue(helper, !Hull.room(HullRulesGameTests.stations(Map.of(0, HullGameTests.data(wide, null, null, 4), 4, HullGameTests.data(wide, null, null)), true)).contains(BlockPos.ZERO), "a block that stands out of the body's end is in its room");
        helper.succeed();
    }

    /** Nor is a spacer drawn where it would come through, wherever in its bay it stands, and to whichever of the bays beside it a hoop slid over it: both frames say the same, and so does a level that looks for itself. */
    @GameTest(template = FIELD)
    public static void noSpacerComesThroughTheSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 8));
        // between these two the skin is narrower than a block, over its bottom and under its top, after four fifths of the way
        Outline wide = new Outline(48, 48, 0, 0, -16), slim = new Outline(8, 8, 0, 0, 4);
        End cone = new End(36, slim);
        record Case(String what, Set<Integer> hidden, Outline[] hoops, int[] places, End tail, int bare, int open, int shot) {
            Case(String what, Set<Integer> hidden, Outline a, Outline b, Outline c, int... places) {
                this(what, hidden, new Outline[] {a, b, c}, places, null, -1, -1, -1);
            }
        }
        Outline[] waist = {wide, slim, wide}, thin = {slim, slim, slim}, tail = {wide, wide, wide};
        int[] still = {0, 0, 0};
        for (Case c : List.of(new Case("wide", Set.of(), wide, wide, wide, 0, 0, 0), new Case("slim", Set.of(1, 2, 3, 5, 6, 7), slim, slim, slim, 0, 0, 0), new Case("a waist", Set.of(3, 5), wide, slim, wide, 0, 0, 0),
                new Case("its hoop slid by a block", Set.of(5, 6), wide, slim, wide, 0, 16, 0), new Case("its hoop slid by one and a half", Set.of(5, 6), wide, slim, wide, 0, 24, 0), new Case("the other way", Set.of(2, 3), wide, slim, wide, 0, -24, 0),
                new Case("the ends pulled in", Set.of(2, 3, 5, 6), slim, slim, slim, 24, 0, -24), new Case("the ends pulled in to the middle of a spacer", Set.of(2, 3, 5, 6), slim, slim, slim, 16, 0, -16), new Case("a wide end pulled in", Set.of(3, 5), wide, slim, wide, 20, 0, 0),
                new Case("a waist, the last frame bare", Set.of(3, 5), waist, still, null, 8, -1, -1), new Case("the middle one bare", Set.of(), waist, still, null, 4, -1, -1),
                new Case("the last bay open", Set.of(1, 2, 3), thin, still, null, -1, 8, -1), new Case("thin, the last frame bare", Set.of(1, 2, 3, 5), thin, still, null, 8, -1, -1), new Case("the first one bare, the next hoop slid toward it", Set.of(2, 3, 5, 6, 7), thin, new int[] {0, -24, 0}, null, 0, -1, -1),
                new Case("a hole at the last frame", Set.of(1, 2, 3, 5, 6), thin, still, null, -1, -1, 8), new Case("a hole at the middle one", Set.of(1, 2, 6, 7), thin, still, null, -1, -1, 4), new Case("a hole in a bay", Set.of(5, 6, 7), thin, still, null, -1, -1, 2),
                new Case("a cone", Set.of(10), tail, still, cone, -1, -1, -1), new Case("a longer one", Set.of(11), tail, still, new End(48, slim), -1, -1, -1), new Case("a cone, open", Set.of(), tail, still, cone, -1, 9, -1))) {
            for (BlockState middle : List.of(EAST, WEST, frame(Direction.UP, Direction.EAST, true))) {
                BlockPos.betweenClosed(on, on.east(12)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 3));
                row(level, on, 12, 0, 4, 8);
                level.setBlock(on.east(4), middle, 3);
                List<AirframeBlockEntity> f = Stream.of(0, 4, 8).map(k -> at(level, on.east(k))).toList();
                for (int k = 0; k < 3; k++) {
                    AirframeBlockEntity g = f.get(k);
                    boolean ahead = east(g) > 0;
                    // the bay between the second and the third is open on both sides, or only what lies behind the third
                    Cover.Skin open = new Cover.Skin(Arrays.stream(Cover.Place.values()).map(p -> new Cover.Panel(null, true)).toList()), shut = Cover.CANVAS.side(true);
                    boolean behind = c.open == 8 && k == 1 || c.open == 9 && k == 2, before = c.open == 8 && k == 2;
                    Cover cover = c.bare == 4 * k ? null : new Cover((ahead ? behind : before) ? open : shut, (ahead ? before : behind) ? open : shut);
                    g.setData(new AirframeData(c.hoops[k], true, k == 2 && ahead ? c.tail : null, k == 2 && !ahead ? c.tail : null, cover, c.places[k] == 0 ? null : c.places[k] * east(g)));
                    if (c.shot >= 0) { // all three know of it
                        CompoundTag tag = g.saveWithoutMetadata(level.registryAccess());
                        tag.putLongArray("Holes", new long[] {new BlockPos(1, 0, (c.shot - 4 * k) * east(g)).asLong()});
                        g.loadWithComponents(tag, level.registryAccess());
                    }
                }
                Set<Integer> all = new TreeSet<>();
                for (AirframeBlockEntity g : f) {
                    for (BlockPos p : g.spacersInSkin()) {
                        all.add(p.getX() - on.getX());
                    }
                }
                String what = c.what + ", the middle frame " + middle;
                assertTrue(helper, all.equals(c.hidden), what + ": hidden are " + all + ", not " + c.hidden);
                for (int k = 0; k < 12; k++) {
                    int n = k;
                    BlockPos p = on.east(k);
                    assertTrue(helper, AirframeRow.isHidden(level, p) == all.contains(k) || k % 4 == 0 && k < 9, what + ": at " + k + " a level that looks for itself says otherwise");
                    if (k % 4 != 0 && k < 8) {
                        assertTrue(helper, Stream.of(k / 4, k / 4 + 1).allMatch(i -> f.get(i).spacersInSkin().contains(p) == all.contains(n)), what + ": of " + k + " its two frames say different things");
                    }
                }
            }
        }
        row(level, on, 12, 0, 4, 8).forEach(f -> f.setData(HullGameTests.data(slim, null, null)));
        level.setBlock(on.east(2), STONE, 3);
        assertTrue(helper, at(level, on).spacersInSkin().equals(Set.of(on.east(1), on.east(3))), "stone in the row counts as hidden");
        // a frame between an open bay and a closed one is swapped for a spacer: one half of the bay is open now
        List<AirframeBlockEntity> f = row(level, on, 9, 0, 8);
        f.forEach(g -> g.setData(HullGameTests.data(slim, null, null)));
        f.getFirst().setData(withOpen(f.getFirst().getData()));
        f.forEach(g -> assertTrue(helper, g.spacersInSkin().equals(Set.of(on.east(4), on.east(5), on.east(6), on.east(7))), "half open, hidden are " + g.spacersInSkin().stream().map(p -> p.getX() - on.getX()).toList()));
        BlockPos.betweenClosed(on, on.east(12)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 3));
        helper.succeed();
    }

    private static AirframeData withOpen(AirframeData d) {
        return new AirframeData(d.hoop(), d.set(), d.one(), d.other(), HullGameTests.with(Arrays.stream(Cover.Place.values()).collect(Collectors.toMap(p -> p, p -> new Cover.Panel(null, true)))), d.place());
    }

    /** What is drawn has the brightest light round its cell and right outside each side of its hoop, or a body with its cells walled in would be black by day. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void hoopsAreLitFromOutside(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(0, 60, 0)); // nothing else gives light up there
        level.setBlock(on, EAST, 3);
        at(level, on).setData(set(new Outline(80, 80, 4, 4, -32)));
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(EAST);
        List<BlockPos> outside = List.of(on.relative(axes.u(), 3), on.relative(axes.u(), -3), on.above(3), on.below(3), on.east());
        var steps = helper.startSequence();
        for (BlockPos p : outside) {
            // light is worked out on a thread of its own: wait until it has come, and until it has gone again
            steps = steps.thenExecute(() -> level.setBlock(p, Blocks.LIGHT.defaultBlockState(), 3))
                    .thenWaitUntil(() -> assertTrue(helper, level.getBrightness(LightLayer.BLOCK, p) == 15, "no light at " + p.subtract(on))).thenExecute(() -> {
                assertTrue(helper, (Look.of(at(level, on)).light() >> 4 & 15) == 15, "lit from " + p.subtract(on) + " it has the light " + (Look.of(at(level, on)).light() >> 4 & 15));
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }).thenWaitUntil(() -> assertTrue(helper, level.getBrightness(LightLayer.BLOCK, p) == 0, "still light at " + p.subtract(on)));
        }
        for (BlockPos p : List.of(on.offset(1, 3, 0), on.offset(1, -3, 0))) { // beside a hoop that was pulled away from its frame
            steps = steps.thenExecute(() -> {
                row(level, on, 7, 0, 6);
                at(level, on).setData(new AirframeData(new Outline(80, 80, 4, 4, -32), true, null, null, null, 20));
                level.setBlock(p, Blocks.LIGHT.defaultBlockState(), 3);
            }).thenWaitUntil(() -> assertTrue(helper, level.getBrightness(LightLayer.BLOCK, p) == 15, "no light at " + p.subtract(on))).thenExecute(() -> {
                assertTrue(helper, (Look.of(at(level, on)).light() >> 4 & 15) == 15 && (Look.of(at(level, on.east(6))).side(false).light() >> 4 & 15) == 15, "a pulled hoop lit from " + p.subtract(on) + " has the light " + (Look.of(at(level, on)).light() >> 4 & 15));
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }).thenWaitUntil(() -> assertTrue(helper, level.getBrightness(LightLayer.BLOCK, p) == 0, "still light at " + p.subtract(on)));
        }
        steps.thenExecute(() -> BlockPos.betweenClosed(on, on.east(6)).forEach(q -> level.setBlock(q, Blocks.AIR.defaultBlockState(), 3))).thenSucceed();
    }

    /** At the edge of what is loaded a frame waits: it doesn't load the next chunk to look into it, and doesn't go by the half it sees. */
    @GameTest(template = "empty", batch = "airframe_at_the_edge")
    public static void nothingIsLoadedForALook(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos away = new ChunkPos(helper.absolutePos(BlockPos.ZERO).offset(-640, 0, -640)), last = new ChunkPos(away.x + 2, away.z), gone = new ChunkPos(away.x + 3, away.z); // a forced chunk brings two more
        level.setChunkForced(away.x, away.z, true);
        BlockPos into = last.getBlockAt(13, 100, 4), along = last.getBlockAt(15, 100, 10); // rows that lead over the edge, and along it
        AirframeData was = new AirframeData(outline(90, 90), false, null, null);
        List<AirframeBlockEntity> f = new ArrayList<>();
        helper.onEachTick(() -> f.forEach(q -> tick(level, q))); // nothing ticks there by itself
        helper.startSequence().thenWaitUntil(() -> assertTrue(helper, level.isLoaded(into), "the last chunk isn't loaded")).thenExecute(() -> {
            for (int k = 1; k <= 2; k++) {
                level.setBlock(into.east(k), SPACER, 3);
                level.setBlock(along.south(k), SPACER, 3);
            }
            level.setBlock(into, EAST, 3);
            level.setBlock(along, frame(Direction.UP, Direction.SOUTH, false), 3);
        }).thenIdle(2).thenWaitUntil(() -> assertTrue(helper, !level.isLoaded(gone.getWorldPosition()), "the chunk beyond is loaded")).thenExecute(() -> { // building there loaded it for a moment
            for (BlockPos p : List.of(into, along)) {
                f.add(at(level, p));
                f.getLast().setData(was);
            }
        }).thenIdle(3 * LOOKED).thenExecute(() -> {
            assertTrue(helper, !level.isLoaded(gone.getWorldPosition()), "a frame has loaded the chunk beyond");
            assertTrue(helper, Stream.of(true, false).anyMatch(one -> AirframeRow.next(level, into, EAST, one).found() == Found.UNKNOWN), "the row's end is known");
            f.forEach(q -> assertTrue(helper, q.getData().equals(was), "it goes by half of what is there: " + q.getData()));
            f.clear();
            level.setChunkForced(away.x, away.z, false);
        }).thenSucceed();
    }

    /** Create's wrench takes both up, sneaking, and nothing of a row is left without its item. */
    @GameTest(template = FIELD)
    public static void theWrenchTakesThemUp(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 4));
        row(level, on, 2, 0);
        Clicker player = new Clicker(level, on.east(3));
        player.holds(AllItems.WRENCH.get(), 1);
        for (Direction face : Direction.values()) {
            player.click(on, face, Vec3.atCenterOf(on), false);
            assertTrue(helper, level.getBlockState(on).equals(EAST), "a plain click on its " + face + " side turns it");
        }
        player.click(on, Direction.UP, Vec3.atCenterOf(on), true);
        player.click(on.east(), Direction.UP, Vec3.atCenterOf(on.east()), true);
        assertTrue(helper, level.getBlockState(on).isAir() && level.getBlockState(on.east()).isAir() && player.has(FRAMES) == 1 && player.has(SPACERS) == 1, "taken up: " + player.has(FRAMES) + " frames, " + player.has(SPACERS) + " spacers");
        for (Item item : List.of(FRAMES, SPACERS)) {
            BlockState s = Block.byItem(item).defaultBlockState();
            List<ItemStack> drops = Block.getDrops(s, level, on, null, null, ItemStack.EMPTY);
            assertTrue(helper, drops.size() == 1 && drops.getFirst().is(item), "broken it drops " + drops);
        }
        helper.succeed();
    }
}
