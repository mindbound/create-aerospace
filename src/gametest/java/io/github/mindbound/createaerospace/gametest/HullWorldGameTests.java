package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlock;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Cover.Panel;
import io.github.mindbound.createaerospace.airframe.Cover.Place;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.airframe.Station;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cell.Pieces;
import io.github.mindbound.createaerospace.cell.SkinGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Intersectiond;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.at;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** What a hull is to the world round it: what its material makes of it, and who gets in, water, rain and mobs. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HullWorldGameTests {

    private HullWorldGameTests() {}

    private static final int LAID = 2 * LOOKED;
    static final Panel OPEN = new Panel(null, true);

    private static void log(String message, Object... args) {
        CreateAerospace.LOGGER.info("[hull world] {}", String.format(Locale.ROOT, message, args));
    }

    private static Cover all(Block material) {
        Cover.Skin skin = new Cover.Skin(Stream.of(Place.values()).map(p -> new Panel(material, false)).toList());
        return new Cover(skin, skin);
    }

    static void paint(List<AirframeBlockEntity> body, Cover cover) {
        body.forEach(f -> f.setData(f.getData().withCover(cover)));
    }

    /** All that stands near a body, as a craft; its frames are ticked from then on. */
    static ServerSubLevel assemble(ServerLevel level, BlockPos on, int length, List<AirframeBlockEntity> aboard) {
        List<BlockPos> all = new ArrayList<>();
        BlockPos.betweenClosed(on.offset(-4, -5, -5), on.offset(length + 3, 6, 5)).forEach(q -> {
            if (!level.getBlockState(q).isAir() && !level.getBlockState(q).is(Blocks.BEDROCK)) { // that is the ground
                all.add(q.immutable());
            }
        });
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, on, all, BoundingBox3i.from(all));
        BoundingBox3ic b = craft.getPlot().getBoundingBox();
        BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).forEach(q -> {
            if (at(level, q) instanceof AirframeBlockEntity f) {
                aboard.add(f);
            }
        });
        aboard.sort(Comparator.comparing(AirframeBlockEntity::getBlockPos));
        return craft;
    }

    // ---- its material ------------------------------------------------------------------------------------------------

    /** Every closed cell answers as a block of its material does; one of several as the one that most of its skin shows; canvas as canvas. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aHullIsAsItsMaterial(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FakePlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "hull_material"));
        player.setOnGround(true);
        Map<Block, BlockPos> bodies = new HashMap<>();
        for (Block m : List.of(Blocks.STONE, Blocks.GLASS, Blocks.GLOWSTONE, Blocks.BLUE_ICE, Blocks.OBSIDIAN, Blocks.BOOKSHELF)) {
            BlockPos on = helper.absolutePos(new BlockPos(8, 30 + 12 * bodies.size(), 12));
            paint(HullGameTests.BODIES.get(4).build(level, on), all(m));
            bodies.put(m, on);
        }
        BlockPos pos = helper.absolutePos(new BlockPos(2, 20, 2)), two = helper.absolutePos(new BlockPos(6, 104, 12));
        List<AirframeBlockEntity> bays = HullGameTests.BODIES.getFirst().build(level, two);
        for (int k = 0; k < bays.size(); k++) {
            Cover.Skin[] sides = Stream.of(k * 2 - 1, k * 2).map(n -> all(n % 4 < 2 ? Blocks.OBSIDIAN : Blocks.GLASS).side(true)).toArray(Cover.Skin[]::new);
            bays.get(k).setData(bays.get(k).getData().withCover(new Cover(sides[k % 2], sides[1 - k % 2])));
        }
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            bodies.forEach((m, on) -> {
                BlockState is = m.defaultBlockState();
                Map<BlockPos, CellBlockEntity> cells = HullGameTests.cells(level, on, 5, Direction.EAST);
                assertTrue(helper, cells.size() > 10, "no hull of " + m);
                cells.keySet().forEach(p -> {
                    BlockState s = level.getBlockState(p);
                    for (ItemStack tool : List.of(ItemStack.EMPTY, new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.IRON_AXE))) {
                        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
                        assertTrue(helper, s.getDestroyProgress(player, level, p) == is.getDestroyProgress(player, level, p) && s.canHarvestBlock(level, p, player) == is.canHarvestBlock(level, p, player), m + " broken with " + tool);
                    }
                    assertTrue(helper, s.getSoundType(level, p, null) == is.getSoundType(level, p, null) && s.getExplosionResistance(level, p, null) == is.getExplosionResistance(level, p, null)
                            && s.getFriction(level, p, null) == is.getFriction(level, p, null) && s.getMapColor(level, p) == is.getMapColor(level, p) && s.getEnchantPowerBonus(level, p) == is.getEnchantPowerBonus(level, p)
                            && s.getLightEmission(level, p) == is.getLightEmission(), m + ": " + s.getSoundType(level, p, null) + " " + s.getExplosionResistance(level, p, null) + " " + s.getFriction(level, p, null) + " " + s.getLightEmission(level, p));
                });
            });
            // two thirds of one side stone, a third glass, and canvas inside of it that only another cell draws
            level.setBlock(pos, AerospaceRegistry.CELL.get().defaultBlockState(), 2);
            CellBlockEntity c = (CellBlockEntity) level.getBlockEntity(pos);
            Pieces.Skin glass = floor(0, 0.33, Blocks.GLASS, Pieces.Kind.SEEN), stone = floor(0.33, 1, Blocks.STONE, Pieces.Kind.SEEN), other = floor(0, 1, null, Pieces.Kind.MET), open = floor(0, 1, Blocks.OBSIDIAN, Pieces.Kind.OPEN);
            c.set(new Pieces(List.of(other, open, glass, stone)));
            assertTrue(helper, level.getBlockState(pos).getSoundType(level, pos, null) == Blocks.STONE.defaultBlockState().getSoundType(), "two materials: not the larger one's");
            c.set(new Pieces(List.of(open, other)));
            assertTrue(helper, c.pieces().main() == null && level.getBlockState(pos).getExplosionResistance(level, pos, null) == AerospaceRegistry.CELL.get().getExplosionResistance(), "canvas isn't canvas");
            c.set(new Pieces(List.of(floor(0, 1, c.getBlockState().getBlock(), Pieces.Kind.SEEN)))); // as a doctored schematic could have it
            assertTrue(helper, level.getBlockState(pos).getSoundType(level, pos, null) == AerospaceRegistry.CELL.get().defaultBlockState().getSoundType(), "a cell made of itself");
            // two bays that share a cell half and half: a client, whose numbers come rounded, has to find the same one
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            Map<BlockPos, CellBlockEntity> cells = HullGameTests.cells(level, two, 9, Direction.EAST);
            assertTrue(helper, cells.values().stream().filter(k -> k.pieces().skins().stream().map(Pieces.Skin::material).distinct().count() > 1).count() > 20, "no cells of two materials");
            cells.values().forEach(k -> {
                CellBlockEntity client = new CellBlockEntity(k.getBlockPos(), k.getBlockState());
                client.loadCustomOnly(k.getUpdateTag(level.registryAccess()), level.registryAccess());
                assertTrue(helper, client.pieces().main() == k.pieces().main(), "server " + k.pieces().main() + ", client " + client.pieces().main());
            });
            BlockPos obsidian = HullGameTests.cells(level, bodies.get(Blocks.OBSIDIAN), 5, Direction.EAST).keySet().iterator().next();
            assertTrue(helper, !level.getBlockState(obsidian).canEntityDestroy(level, obsidian, EntityType.ENDER_DRAGON.create(level)), "a dragon breaks a hull of obsidian");
            for (Block m : List.of(Blocks.HAY_BLOCK, Blocks.SLIME_BLOCK, Blocks.STONE)) {
                float[] health = {0, 0};
                for (int k = 0; k < 2; k++) {
                    level.setBlock(pos, k == 0 ? m.defaultBlockState() : AerospaceRegistry.CELL.get().defaultBlockState(), 2);
                    if (level.getBlockEntity(pos) instanceof CellBlockEntity cell) {
                        cell.set(new Pieces(List.of(floor(0, 1, m, Pieces.Kind.SEEN))));
                    }
                    Husk husk = EntityType.HUSK.create(level);
                    husk.setPos(Vec3.atBottomCenterOf(pos.above()));
                    level.getBlockState(pos).getBlock().fallOn(level, level.getBlockState(pos), pos, husk, 13);
                    health[k] = husk.getHealth();
                }
                assertTrue(helper, health[0] == health[1], "a fall on " + m + " leaves " + health[0] + " of a husk, on a hull of it " + health[1]);
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }).thenSucceed();
    }

    private static Pieces.Skin floor(double from, double to, Block material, Pieces.Kind kind) {
        Vector3d x = new Vector3d(1, 0, 0), z = new Vector3d(0, 0, -1), o = new Vector3d(0, 0.5, 1);
        return new Pieces.Skin(Sheet.of(o, x, z, List.of(new Vector3d(from, 0.5, 1), new Vector3d(to, 0.5, 1), new Vector3d(to, 0.5, 0), new Vector3d(from, 0.5, 0))), material, BlockPos.ZERO, kind, false);
    }

    /** A glowing hull lights the ground and the craft that it is part of, and is dark again once it is painted over. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void aGlowingHullGivesLight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(8, 40, 12));
        List<AirframeBlockEntity> body = HullGameTests.BODIES.get(4).build(level, on), aboard = new ArrayList<>();
        Panel stone = new Panel(Blocks.STONE, false);
        paint(body, HullGameTests.with(Map.of(Place.TOP, new Panel(Blocks.GLOWSTONE, false), Place.UPPER_LEFT, stone, Place.UPPER_RIGHT, stone))); // a cell shines as the brightest in it
        ServerSubLevel[] craft = {null};
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        helper.startSequence().thenIdle(LAID + 20).thenExecute(() -> {
            assertTrue(helper, level.getBrightness(LightLayer.BLOCK, on.offset(2, 2, 0)) >= 13, "over a glowing hull there is light " + level.getBrightness(LightLayer.BLOCK, on.offset(2, 2, 0)));
            craft[0] = assemble(level, on, 5, aboard);
        }).thenIdle(20).thenExecute(() -> {
            assertTrue(helper, light(craft[0], aboard) >= 13, "aboard there is light " + light(craft[0], aboard));
            assertTrue(helper, level.getBrightness(LightLayer.BLOCK, on.offset(2, 2, 0)) == 0, "it stays light where the hull was");
            paint(aboard, all(Blocks.STONE));
        }).thenIdle(LAID + 20).thenExecute(() -> assertTrue(helper, light(craft[0], aboard) == 0, "painted over there is light " + light(craft[0], aboard))).thenIdle(25).thenSucceed();
    }

    private static int light(ServerSubLevel craft, List<AirframeBlockEntity> aboard) {
        return craft.getPlot().getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(aboard.getFirst().getBlockPos().offset(2, 2, 0));
    }

    // ---- rain --------------------------------------------------------------------------------------------------------

    /** A body's closed skin, as the frames draw it. */
    record Skin(List<HullGameTests.Flat> flats, List<Vector3d[]> triangles) {
        static Skin of(List<AirframeBlockEntity> body) {
            List<HullGameTests.Flat> flats = body.stream().flatMap(f -> HullGameTests.skin(Look.of(f), f.getBlockPos()).stream()).toList();
            List<Vector3d[]> all = new ArrayList<>();
            flats.stream().map(HullGameTests.Flat::corners).forEach(c -> IntStream.range(1, c.size() - 1).forEach(t -> all.add(new Vector3d[] {c.getFirst(), c.get(t), c.get(t + 1)})));
            return new Skin(flats, all);
        }

        /** Whether a place lies inside: a ray upward crosses the skin an odd number of times. */
        boolean contains(double x, double y, double z) {
            return over(x, y, z) % 2 == 1;
        }

        /** 1 inside, -1 outside, 0 nearer to the skin than that. */
        int side(Vec3 p, double near) {
            Vector3d q = new Vector3d(p.x, p.y, p.z);
            return triangles.stream().anyMatch(t -> HullGameTests.Flat.toTriangle(q, t[0], t[1], t[2]) < near) ? 0 : contains(p.x, p.y, p.z) ? 1 : -1;
        }

        /** How many times one does. */
        int over(double x, double y, double z) {
            Vector3d o = new Vector3d(x + 1.3e-3, y, z + 2.1e-3), up = new Vector3d(0, 1, 0); // not along an edge
            int crossed = 0;
            for (Vector3d[] t : triangles) {
                if (Math.max(t[0].x, Math.max(t[1].x, t[2].x)) > o.x && Math.min(t[0].x, Math.min(t[1].x, t[2].x)) < o.x && Math.max(t[0].z, Math.max(t[1].z, t[2].z)) > o.z && Math.min(t[0].z, Math.min(t[1].z, t[2].z)) < o.z) {
                    crossed += Intersectiond.intersectRayTriangle(o, up, t[0], t[1], t[2], 1e-9) > 0 ? 1 : 0;
                }
            }
            return crossed;
        }
    }

    /** How much of the room inside a body's skin it rains into: the share, and how far from the skin at most. */
    private static double[] wet(ServerLevel level, List<AirframeBlockEntity> body, BlockPos on, int length) {
        Skin skin = Skin.of(body);
        int in = 0, wet = 0;
        double deepest = 0;
        for (int i = -8; i < (length + 2) * 4; i++) {
            for (int k = -16; k < 20; k++) {
                Vector3d o = new Vector3d(on.getX() + i / 4.0 + 0.128, 0, on.getZ() + k / 4.0 + 0.132);
                int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(o.x), (int) Math.floor(o.z));
                for (int j = -16; j < 20; j++) {
                    o.y = on.getY() + j / 4.0 + 0.125;
                    if (skin.contains(o.x, o.y, o.z)) {
                        in++;
                        if (ground <= o.y) {
                            wet++;
                            deepest = Math.max(deepest, skin.flats.stream().mapToDouble(f -> f.distance(o)).min().orElse(0));
                        }
                    }
                }
            }
        }
        return new double[] {wet / (double) in, deepest, in / 64.0};
    }

    /** The cells of one depth. */
    static List<BlockPos> of(Map<BlockPos, CellBlockEntity> cells, int depth) {
        return cells.entrySet().stream().filter(c -> c.getValue().getBlockState().getValue(CellBlock.DEPTH) == depth).map(Map.Entry::getKey).sorted().toList();
    }

    static int ground(ServerLevel level, BlockPos p) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, p.getX(), p.getZ());
    }

    /** No rain comes through a closed skin, whatever the body's shape, but for a sliver along an edge. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void aClosedHullIsDry(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        List<List<AirframeBlockEntity>> built = new ArrayList<>();
        var steps = helper.startSequence();
        for (HullGameTests.Body b : HullGameTests.BODIES) {
            steps.thenExecute(() -> built.add(b.build(level, on))).thenIdle(LAID).thenExecute(() -> {
                double[] wet = wet(level, built.getLast(), on, b.length());
                Map<BlockPos, CellBlockEntity> cells = HullGameTests.cells(level, on, b.length(), Direction.EAST);
                String what = String.format(Locale.ROOT, "%s: %d cells, %d of them skin only; it rains into %.2f %% of its %.1f blocks of room, at most %.2f from the skin", b.name(), cells.size(), of(cells, CellBlock.SKIN_ONLY).size(), 100 * wet[0], wet[2], wet[1]);
                log("%s", what);
                assertTrue(helper, wet[2] > 1 && wet[0] < 0.001, what);
                HullGameTests.clear(level, on, b.length(), Direction.EAST);
            }).thenIdle(2);
        }
        steps.thenSucceed();
    }

    /** Through an open panel it rains in, and not a block beside it, where the roof over a place is closed. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void rainStaysUnderTheOpenPanel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 90, 12));
        var steps = helper.startSequence();
        for (int k : new int[] {0, 2, 3}) {
            for (Place place : List.of(Place.LEFT, Place.UPPER_LEFT, Place.TOP)) {
                HullGameTests.Body b = HullGameTests.BODIES.get(k);
                List<List<AirframeBlockEntity>> built = new ArrayList<>();
                List<Skin> whole = new ArrayList<>();
                steps.thenExecute(() -> {
                    built.add(b.build(level, on));
                    whole.add(Skin.of(built.getFirst()));
                    paint(built.getFirst(), HullGameTests.with(Map.of(place, OPEN)));
                }).thenIdle(LAID).thenExecute(() -> {
                    Skin skin = Skin.of(built.getFirst());
                    Map<List<Integer>, Boolean> rain = new HashMap<>(), open = new HashMap<>(); // by quarter blocks from above
                    for (int x = -8; x < 4 * b.length() + 8; x++) {
                        for (int z = -16; z < 20; z++) {
                            for (int y = -12; y < 16; y++) {
                                double px = on.getX() + x / 4.0 + 0.125, py = on.getY() + y / 4.0 + 0.125, pz = on.getZ() + z / 4.0 + 0.125;
                                if (whole.getFirst().contains(px, py, pz)) {
                                    open.merge(List.of(x, z), skin.over(px, py, pz) == 0, Boolean::logicalOr);
                                    rain.merge(List.of(x, z), ground(level, BlockPos.containing(px, py, pz)) <= py, Boolean::logicalOr);
                                }
                            }
                        }
                    }
                    List<List<Integer>> astray = rain.entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).filter(p -> IntStream.rangeClosed(-3, 3).noneMatch(x -> IntStream.rangeClosed(-3, 3).anyMatch(z -> open.getOrDefault(List.of(p.get(0) + x, p.get(1) + z), false)))).toList();
                    long wet = rain.values().stream().filter(w -> w).count(), ways = open.values().stream().filter(w -> w).count();
                    log("%s with %s open: rain on %d of %d quarters under open skin, astray %d", b.name(), place, wet, ways, astray.size());
                    assertTrue(helper, astray.isEmpty(), b.name() + " with " + place + " open: rain comes through closed skin at " + astray);
                    assertTrue(helper, ways < 40 || wet > ways / 8, b.name() + " with " + place + " open: rain on " + wet + " of " + ways + " quarters");
                    int gaps = of(HullGameTests.cells(level, on, b.length(), Direction.EAST), 0).size(); // a cell of the hull goes by the skin past its edges, too, and in a roof by how the rain sees it
                    log("%s with %s open: %d open cells", b.name(), place, gaps);
                    assertTrue(helper, place != Place.UPPER_LEFT || k == 0 || gaps == (k == 2 ? 15 : 12), b.name() + " with " + place + " open: " + gaps + " open cells");
                    HullGameTests.clear(level, on, b.length(), Direction.EAST);
                }).thenIdle(2);
            }
        }
        steps.thenSucceed();
    }

    /**
     * What keeps the rain out over the hull's edges weighs nothing and is there for nobody but the rain; opened it lets the rain in, on the ground and aboard, and closed again it keeps it out.
     * A block that stands where one lands stays.
     */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void skinPastTheHullWeighsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 260, 12));
        List<AirframeBlockEntity> body = HullGameTests.BODIES.get(2).build(level, on), aboard = new ArrayList<>();
        Cover opened = new Cover(new Cover.Skin(Collections.nCopies(Place.values().length, OPEN)), new Cover.Skin(Collections.nCopies(Place.values().length, OPEN)));
        ServerSubLevel[] craft = {null};
        List<BlockPos> were = new ArrayList<>(), over = new ArrayList<>();
        BlockPos[] up = {null, null};
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            were.addAll(of(HullGameTests.cells(level, on, 7, Direction.EAST), CellBlock.SKIN_ONLY));
            assertTrue(helper, were.size() > 20 && were.stream().allMatch(p -> ground(level, p) > p.getY()), "rain isn't stopped at the skin: " + were);
            assertTrue(helper, were.stream().allMatch(p -> !level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getBlockState(p).getCollisionShape(level.getChunkAt(p), p).isEmpty()), "it is met by nobody, or by a craft's engine");
            paint(body, opened);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, HullGameTests.cells(level, on, 7, Direction.EAST).keySet().containsAll(were), "an open panel has no cell to be closed in");
            over.addAll(were.stream().filter(p -> p.getY() > on.getY()).toList()); // the row keeps those below it dry
            assertTrue(helper, over.size() > 20 && over.stream().allMatch(p -> level.getBlockState(p).getValue(CellBlock.DEPTH) == 0 && ground(level, p) <= p.getY()), "all open it doesn't rain in");
            paint(body, Cover.CANVAS);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, of(HullGameTests.cells(level, on, 7, Direction.EAST), CellBlock.SKIN_ONLY).equals(were), "closed again there are others");
            craft[0] = assemble(level, on, 7, aboard);
            up[0] = aboard.getFirst().getBlockPos();
        }).thenIdle(LAID).thenExecute(() -> {
            BoundingBox3ic b = craft[0].getPlot().getBoundingBox();
            double[] sum = {0, 0};
            BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).forEach(q -> {
                BlockState s = level.getBlockState(q);
                if (CellBlock.isCell(s) && s.getValue(CellBlock.DEPTH) == CellBlock.SKIN_ONLY) {
                    sum[1]++;
                } else if (!s.isAir()) {
                    sum[0] += PhysicsBlockPropertyHelper.getMass(level, q, s);
                }
            });
            assertTrue(helper, sum[1] == were.size() && Math.abs(craft[0].getMassTracker().getMass() - sum[0]) < 1e-6, "with " + sum[1] + " cells of skin only of " + were.size() + " a craft of " + sum[0] + " weighs " + craft[0].getMassTracker().getMass());
            assertTrue(helper, were.stream().map(p -> p.subtract(on).offset(up[0])).allMatch(p -> ground(level, p) > p.getY()), "aboard rain isn't stopped");
            paint(aboard, opened);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, over.stream().map(p -> p.subtract(on).offset(up[0])).allMatch(p -> CellBlock.isCell(level.getBlockState(p)) && ground(level, p) <= p.getY()), "opened aboard it doesn't rain in");
            paint(aboard, Cover.CANVAS);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, were.stream().map(p -> p.subtract(on).offset(up[0])).allMatch(p -> level.getBlockState(p).getValue(CellBlock.DEPTH) == CellBlock.SKIN_ONLY), "closed again aboard they aren't as they were");
            up[1] = were.get(were.size() / 2);
            level.setBlock(up[1], Blocks.STONE.defaultBlockState(), 3);
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], on, Rotation.NONE, false);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(up[1]).is(Blocks.STONE), "a craft that lands takes a block's place: " + level.getBlockState(up[1]));
            assertTrue(helper, of(HullGameTests.cells(level, on, 7, Direction.EAST), CellBlock.SKIN_ONLY).equals(were.stream().filter(p -> !p.equals(up[1])).toList()), "landed there are others");
        }).thenIdle(25).thenSucceed();
    }

    /** Snow comes to lie on a closed hull's flat roof or not at all, and under an open panel in the room below it only. */
    @GameTest(template = FIELD, timeoutTicks = 300, batch = "hull_snow")
    public static void snowLiesInOpenPartsOnly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        List<AirframeBlockEntity> body = HullGameTests.BODIES.get(2).build(level, on);
        command(level, "fillbiome " + place(on.offset(-8, -8, -10)) + place(on.offset(16, 10, 14)) + "minecraft:snowy_plains");
        level.setWeatherParameters(0, 100000, true, false);
        level.setRainLevel(1);
        if (ModList.get().isLoaded("aeronauticswinds")) {
            command(level, "atmospherics weather set rain 1 1200 world");
        }
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            List<BlockPos> snow = snow(level, on, Skin.of(body));
            assertTrue(helper, snow.isEmpty(), "in a closed hull there is snow at " + snow);
            body.get(2).setData(body.get(2).getData().withCover(HullGameTests.with(Map.of(Place.TOP, OPEN, Place.UPPER_LEFT, OPEN))));
        }).thenIdle(LAID).thenExecute(() -> {
            List<BlockPos> snow = new ArrayList<>();
            fall(level, on);
            BlockPos.betweenClosed(on.offset(0, -3, -3), on.offset(6, 2, 3)).forEach(p -> {
                if (level.getBlockState(p).is(Blocks.SNOW)) {
                    snow.add(p.immutable());
                }
            });
            assertTrue(helper, !snow.isEmpty(), "under an open panel there is no snow");
            Skin closed = Skin.of(body);
            assertTrue(helper, snow.stream().allMatch(p -> closed.over(p.getX() + 0.5, p.getY() + 0.06, p.getZ() + 0.5) == 0), "snow under a closed part, at " + snow);
            level.setWeatherParameters(6000, 0, false, false);
            level.setRainLevel(0);
            becalm(level);
        }).thenSucceed();
    }

    private static String place(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ() + " ";
    }

    /** Create: Atmospherics' weather and wind, when a run has that mod, are kept off what is measured here. */
    static void becalm(ServerLevel level) {
        if (ModList.get().isLoaded("aeronauticswinds")) {
            command(level, "atmospherics weather reset world");
            WingForcesGameTests.Atmospherics.blows(false);
        }
    }

    private static void command(ServerLevel level, String c) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withPermission(4), c);
    }

    // the game's own snowfall, a few times on every column
    private static void fall(ServerLevel level, BlockPos on) {
        for (int k = 0; k < 4; k++) {
            BlockPos.betweenClosed(on.offset(-3, 0, -5), on.offset(9, 0, 5)).forEach(p -> level.tickPrecipitation(new BlockPos(p.getX(), level.getMinBuildHeight(), p.getZ())));
        }
    }

    private static List<BlockPos> snow(ServerLevel level, BlockPos on, Skin skin) {
        fall(level, on);
        List<BlockPos> out = new ArrayList<>();
        BlockPos.betweenClosed(on.offset(-3, -5, -5), on.offset(9, 6, 5)).forEach(p -> {
            if (level.getBlockState(p).is(Blocks.SNOW) && skin.contains(p.getX() + 0.5, p.getY() + 0.06, p.getZ() + 0.5)) {
                out.add(p.immutable());
            }
        });
        return out;
    }

    // ---- mobs --------------------------------------------------------------------------------------------------------

    /** Nothing gets out through a closed skin, nor in, wherever it starts and whichever way it pushes, round bodies and slants too: on the ground, and aboard a craft that tumbles. */
    @GameTest(template = FIELD, timeoutTicks = 600, batch = "hull_mobs")
    public static void nobodyWalksThroughTheSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = new BlockPos(200, 200, 200); // near the origin, where a craft's place is exact
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                level.setChunkForced((on.getX() >> 4) + x, (on.getZ() >> 4) + z, true);
            }
        }
        becalm(level);
        List<List<AirframeBlockEntity>> built = new ArrayList<>();
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        var steps = helper.startSequence().thenIdle(40);
        for (int k : new int[] {0, 1, 3, 2}) {
            HullGameTests.Body b = HullGameTests.BODIES.get(k);
            steps.thenExecute(() -> built.add(b.build(level, on))).thenIdle(LAID).thenExecute(() -> {
                push(helper, level, Skin.of(built.getLast()), on, b.length(), null, b.name());
                if (k != 2) {
                    HullGameTests.clear(level, on, b.length(), Direction.EAST);
                } else {
                    craft[0] = assemble(level, on, b.length(), aboard);
                    SubLevelContainer.getContainer(level).physicsSystem().getPipeline().addLinearAndAngularVelocity(craft[0], new Vector3d(1, 6, 0), new Vector3d(0.7, 1.1, 0.4));
                }
            }).thenIdle(2);
        }
        for (int k = 0; k < 2; k++) {
            steps.thenIdle(13).thenExecute(() -> push(helper, level, Skin.of(aboard), aboard.getFirst().getBlockPos(), 7, craft[0], "a round nose that tumbles"));
        }
        steps.thenExecute(() -> craft[0].markRemoved()).thenSucceed();
    }

    /**
     * Made-up closed bodies with their row on the ground, which is flat or steps by up to three blocks beside it. In flight, with a cell in each place that {@link Hull#torn} names, no water comes in anywhere, and
     * no skin is missing.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void bodiesFromAnyGroundAreClosedInFlight(GameTestHelper helper) {
        AeroPanelFrame.Axes axes = AeroPanelFrame.axes(AirframeGameTests.frame(Direction.UP, Direction.EAST, false));
        for (int step = 0; step <= 3; step++) {
            Random r = new Random(11);
            int before = 0, open = 0, named = 0, torn = 0;
            for (int k = 0; k < 120; k++) {
                int length = 4 + r.nextInt(6), steps = step;
                TreeMap<Integer, AirframeData> frames = new TreeMap<>();
                for (int at : new int[] {0, length - 1, length > 4 ? 2 + r.nextInt(length - 4) : 0}) {
                    int wide = 24 + r.nextInt(70), bottom = -r.nextInt(17), high = 20 + r.nextInt(50) - bottom, corner = Math.min(wide, high) / 2;
                    frames.put(at, HullGameTests.data(new Outline(wide, high, r.nextInt(corner + 1), r.nextInt(corner + 1), bottom), null, null, k < 60 ? null : (Integer) (r.nextInt(49) - 24)));
                }
                List<Station> body = HullRulesGameTests.stations(frames, false);
                Set<BlockPos> row = IntStream.range(0, length).mapToObj(i -> BlockPos.ZERO.relative(axes.v(), i)).collect(Collectors.toSet());
                long seed = r.nextLong();
                Predicate<BlockPos> ground = p -> p.getY() <= -1 + (steps == 0 ? 0 : new Random(seed ^ (p.getX() * 31L + p.getZ() * 977L)).nextInt(steps + 1) - steps / 2);
                Map<BlockPos, Hull.Cell> down = Hull.cells(body, p -> row.contains(p) || ground.test(p) ? Hull.Place.TAKEN : Hull.Place.FREE);
                Function<BlockPos, Hull.Place> up = p -> row.contains(p) ? Hull.Place.TAKEN : down.containsKey(p) ? Hull.Place.FREE : Hull.Place.MISSING;
                Set<BlockPos> due = Hull.torn(body, up);
                named += due.size();
                double first = body.getFirst().look().plane(), last = body.getLast().look().plane();
                boolean tight = Math.abs(first - Math.rint(first)) == 0.4375 || Math.abs(last - Math.rint(last)) == 0.4375; // a cap a pixel inside of a cell: on the ground the floor's cell there draws it, in flight it has one of its own
                assertTrue(helper, tight || due.stream().allMatch(ground), "a cell is wanted where the ground wasn't: " + due.stream().filter(ground.negate()).map(BlockPos::toShortString).toList() + " of body " + k + ", " + length + " long, " + frames.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue().hoop() + " at " + e.getValue().place()).toList());
                Set<BlockPos> room = Hull.room(body);
                room.removeIf(p -> row.contains(p) || ground.test(p));
                before += isOpen(Hull.cells(body, up), room, row) ? 1 : 0;
                Map<BlockPos, Hull.Cell> now = Hull.cells(body, p -> due.contains(p) ? Hull.Place.FREE : up.apply(p));
                open += isOpen(now, room, row) ? 1 : 0;
                double[] skin = {0};
                body.forEach(s -> Hull.panels(s, (p, panel, part) -> skin[0] += Pieces.middle(part, new Vector3d())));
                double drawn = now.values().stream().flatMap(c -> c.skins().stream()).filter(q -> q.isSkin() && q.seen()).mapToDouble(q -> Pieces.middle(q.sheet(), new Vector3d())).sum();
                torn += drawn < skin[0] - 0.01 ? 1 : 0;
                if (drawn < skin[0] - 0.01) {
                    log("body %d lacks %.3f of %.3f, due %s, frames %s", k, skin[0] - drawn, skin[0], due, frames.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue().hoop() + " at " + e.getValue().place()).toList());
                }
            }
            log("ground that steps by %d: %d places named for 120 bodies, %d open, without them %d; %d lack some of their skin", step, named, open, before, torn);
            assertTrue(helper, open == 0 && torn == 0 && (step < 2 || before > 20), torn + " of 120 lack skin and " + open + " of 120 open where the ground steps by " + step + ", " + named + " places named");
        }
        helper.succeed();
    }

    // Whether water gets from outside into the room, all counted from the first frame.
    private static boolean isOpen(Map<BlockPos, Hull.Cell> cells, Set<BlockPos> room, Set<BlockPos> row) {
        BoundingBox box = BoundingBox.encapsulatingPositions(Stream.concat(cells.keySet().stream(), room.stream()).toList()).orElseThrow().inflatedBy(1);
        Set<BlockPos> wet = new HashSet<>(Set.of(new BlockPos(box.minX(), box.minY(), box.minZ())));
        ArrayDeque<BlockPos> next = new ArrayDeque<>(wet);
        while (!next.isEmpty()) {
            BlockPos p = next.poll();
            for (Direction d : Direction.values()) {
                BlockPos q = p.relative(d);
                if (box.isInside(q) && !row.contains(q) && !(cells.get(q) instanceof Hull.Cell c && c.depth() > 0 && c.depth() < CellBlock.SKIN_ONLY) && wet.add(q)) {
                    next.add(q);
                }
            }
        }
        return room.stream().anyMatch(wet::contains);
    }

    /**
     * A cabin beside whose row the ground is a block high at one end and two deep at the other: it closes as it lifts off, not before, also with another frame put in meanwhile, and what stands on its
     * floor stays there; a cell that is lost afterwards stays a hole.
     */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHullClosesAsItLiftsOff(GameTestHelper helper) {
        liftOff(helper, true);
    }

    /** The same with nothing changed: only where the craft is tells that the ground is gone. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHullLeftAloneClosesAsItLiftsOff(GameTestHelper helper) {
        liftOff(helper, false);
    }

    private static void liftOff(GameTestHelper helper, boolean changed) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 225, 12));
        BlockPos.betweenClosed(on.offset(-2, -3, -4), on.offset(10, 0, 4)).forEach(p -> {
            if (p.getY() < on.getY() - 1 || p.getX() < on.getX() + 4 && (p.getY() < on.getY() || p.getZ() != on.getZ())) {
                level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2);
            }
        });
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos[] up = {null};
        Vector3d held = new Vector3d();
        Quaterniond turned = new Quaterniond();
        Supplier<BlockPos> lever = () -> up[0].offset(3, 2, 1); // on the floor over the high ground, where it will lie lower
        helper.onEachTick(() -> {
            aboard.forEach(f -> AirframeGameTests.tick(level, f));
            if (craft[0] != null) { // the ground it still stands in pushes it out
                SubLevelContainer.getContainer(level).physicsSystem().getPipeline().teleport(craft[0], held, turned);
                fly(craft[0], new Vector3d(), new Vector3d());
            }
        });
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> assertTrue(helper, !HullGameTests.cells(level, on, 9, Direction.EAST).isEmpty(), "the hull isn't laid yet")).thenExecute(() -> { // a busy server lets its chunk tick late
            craft[0] = assemble(level, on, HullGameTests.BODIES.getFirst().length(), aboard);
            up[0] = aboard.getFirst().getBlockPos();
            held.set(craft[0].logicalPose().position());
            turned.set(craft[0].logicalPose().orientation());
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, HullGameTests.isWet(level, up[0].offset(3, 2, 0), 9), "closed though the ground is still there: " + craft[0].logicalPose() + ", due " + aboard.stream().map(f -> f.saveWithoutMetadata(level.registryAccess()).getLongArray("Due").length).toList());
            held.add(0, 6, 0);
            if (!changed) {
                return;
            }
            AirframeBlockEntity f = aboard.getLast();
            f.loadWithComponents(f.saveWithFullMetadata(level.registryAccess()), level.registryAccess()); // the places are saved
            CompoundTag tag = aboard.getFirst().saveWithFullMetadata(level.registryAccess());
            tag.remove("Due");
            tag.remove("Grounded");
            level.setBlock(up[0], Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
            level.setBlock(up[0], f.getBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE);
            aboard.set(0, (AirframeBlockEntity) at(level, up[0]));
            aboard.getFirst().loadWithComponents(tag, level.registryAccess());
            level.setBlock(lever.get(), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR), 3);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, !HullGameTests.isWet(level, up[0].offset(3, 2, 0), 9), "water comes in by " + HullGameTests.way(level, up[0].offset(3, 2, 0), 9).stream().map(p -> p.subtract(up[0]).toShortString()).toList());
            assertTrue(helper, !changed || level.getBlockState(lever.get()).is(Blocks.LEVER), "the lever on the floor fell off");
            BlockPos wall = up[0].offset(6, 1, 2);
            assertTrue(helper, CellBlock.isCell(level.getBlockState(wall)), "no wall there");
            level.getBlockState(wall).onBlockExploded(level, wall, new Explosion(level, null, 0, 0, 0, 4, false, Explosion.BlockInteraction.DESTROY));
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, HullGameTests.isWet(level, up[0].offset(3, 2, 0), 9), "a hole closed by itself")).thenSucceed();
    }

    /** A hole shot into the belly in flight is still seen once the hull has been laid anew, as after a reload; nothing else of a hull that stood on flat ground is missing. And without its covers it is gone, also under a stone on its roof. */
    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aHoleInTheBellyIsSeen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 245, 12));
        BlockPos.betweenClosed(on.offset(-2, -2, -4), on.offset(10, -1, 4)).forEach(p -> level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2));
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        BlockPos[] up = {null};
        ServerSubLevel[] craft = {null};
        double[] whole = {0, 0};
        DoubleSupplier drawn = () -> HullGameTests.cells(level, up[0], 9, Direction.EAST).values().stream().flatMap(c -> c.pieces().skins().stream()).filter(k -> k.isSkin() && k.seen()).mapToDouble(k -> Pieces.middle(k.sheet(), new Vector3d())).sum();
        helper.onEachTick(() -> {
            aboard.forEach(f -> AirframeGameTests.tick(level, f));
            if (craft[0] != null) {
                fly(craft[0], new Vector3d(), new Vector3d());
            }
        });
        helper.startSequence().thenIdle(LAID).thenWaitUntil(() -> assertTrue(helper, !HullGameTests.cells(level, on, 9, Direction.EAST).isEmpty(), "the hull isn't laid yet")).thenExecute(() -> { // a busy server lets its chunk tick late
            craft[0] = assemble(level, on, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
            SubLevelContainer.getContainer(level).physicsSystem().getPipeline().teleport(craft[0], new Vector3d(craft[0].logicalPose().position()).add(0, 6, 0), craft[0].logicalPose().orientation());
        }).thenIdle(LAID).thenExecute(() -> {
            whole[0] = drawn.getAsDouble();
            whole[1] = aboard.stream().mapToDouble(f -> { // what there is to draw
                double[] sum = {0};
                Hull.panels(new Station(BlockPos.ZERO, Look.of(f)), (p, panel, part) -> sum[0] += Pieces.middle(part, new Vector3d()));
                return sum[0];
            }).sum();
            for (int x = 3; x < 6; x++) {
                BlockPos p = up[0].offset(x, 0, 1);
                assertTrue(helper, CellBlock.isCell(level.getBlockState(p)), "no floor at " + p.subtract(up[0]).toShortString());
                level.getBlockState(p).onBlockExploded(level, p, new Explosion(level, null, 0, 0, 0, 4, false, Explosion.BlockInteraction.DESTROY));
            }
        }).thenIdle(LAID).thenExecute(() -> Hull.layAnew(level, up[0])).thenIdle(LAID).thenExecute(() -> {
            log("a belly shot in three places: %.1f square blocks drawn of %.1f, before %.1f", drawn.getAsDouble(), whole[1], whole[0]);
            assertTrue(helper, Math.abs(whole[0] - whole[1]) < 0.01, whole[0] + " square blocks drawn of " + whole[1]);
            assertTrue(helper, drawn.getAsDouble() < whole[0] - 2.5, "drawn over the hole: " + drawn.getAsDouble() + " square blocks of " + whole[0]);
            assertTrue(helper, HullGameTests.isWet(level, up[0].offset(3, 2, 0), 9), "the hole closed by itself");
            BlockPos roof = HullGameTests.cells(level, up[0], 9, Direction.EAST).keySet().stream().filter(p -> p.getX() == up[0].getX() + 4 && p.getZ() == up[0].getZ()).max(Comparator.comparing(BlockPos::getY)).orElseThrow();
            level.setBlock(roof.above(), Blocks.STONE.defaultBlockState(), 3);
            aboard.forEach(f -> f.setData(f.getData().withCover(null)));
        }).thenIdle(LAID).thenExecute(() -> {
            long left = HullGameTests.cells(level, up[0], 9, Direction.EAST).values().stream().filter(c -> c.getBlockState().getValue(CellBlock.DEPTH) > 0).count();
            assertTrue(helper, left == 0, left + " cells of a roof stay under a stone though the hull has lost its covers");
        }).thenSucceed();
    }

    /** Each body is drawn as its frames say, whatever its neighbor is, also once it is saved, assembled or a frame is put in; the pieces themselves are the same. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aBodyKeepsItsLook(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 260, 9)), other = on.south(4); // they share cells
        HullGameTests.Body cabin = HullGameTests.BODIES.getFirst();
        cabin.build(level, on);
        AirframeBlockEntity middle = cabin.build(level, other).get(1);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        Function<BlockPos, List<Pieces.Skin>> skins = first -> HullGameTests.cells(level, first, cabin.length(), Direction.EAST).values().stream()
                .flatMap(c -> c.pieces().skins().stream().filter(k -> c.getBlockPos().offset(k.owner()).getZ() == first.getZ())).toList();
        int[] was = {0};
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            was[0] = skins.apply(other).size();
            assertTrue(helper, was[0] > 50 && skins.apply(other).stream().noneMatch(Pieces.Skin::solid), "solid from the start");
            Hull.look(middle, true);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, skins.apply(other).size() == was[0] && skins.apply(other).stream().allMatch(Pieces.Skin::solid), "not all of it is solid");
            assertTrue(helper, skins.apply(on).stream().noneMatch(Pieces.Skin::solid), "the body beside it is, too");
            CellBlockEntity c = (CellBlockEntity) level.getBlockEntity(other.offset(3, 1, 2));
            CellBlockEntity copy = new CellBlockEntity(c.getBlockPos(), c.getBlockState());
            copy.loadWithComponents(c.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            assertTrue(helper, copy.pieces().isLike(c.pieces().skins()), "saved, it looks another way");
            assertTrue(helper, ends(level, other, cabin.length(), false) < 0.02, "a closed body has pieces that end somewhere: " + ends(level, other, cabin.length(), false));
            middle.setData(middle.getData().withCover(HullGameTests.with(Map.of(Place.TOP, new Panel(null, true), Place.LEFT, new Panel(null, true)))));
        }).thenIdle(LAID).thenExecute(() -> {
            double round = ends(level, other, cabin.length(), true), is = ends(level, other, cabin.length(), false);
            assertTrue(helper, round > 8 && Math.abs(round - is) < 0.02, "around the openings " + round + " blocks of sides are seen, drawn are " + is);
            assemble(level, other, cabin.length(), aboard);
        }).thenIdle(LAID).thenExecute(() -> {
            aboard.removeIf(f -> f.getBlockPos().getZ() != aboard.getLast().getBlockPos().getZ()); // the other body has come along
            assertTrue(helper, aboard.size() > 1 && aboard.stream().allMatch(AirframeBlockEntity::isSolid) && skins.apply(aboard.getFirst().getBlockPos()).stream().allMatch(Pieces.Skin::solid), "aboard it looks another way");
            Hull.look(aboard.getFirst(), false);
        }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, skins.apply(aboard.getFirst().getBlockPos()).stream().noneMatch(Pieces.Skin::solid), "in flight it can't be changed back")).thenSucceed();
    }

    /** How long the sides are that a body's solid pieces show; or those of its open ones that no other open one has. */
    private static double ends(ServerLevel level, BlockPos first, int length, boolean open) {
        Map<Set<BlockPos>, Double> once = new HashMap<>();
        double[] shown = {0};
        HullGameTests.cells(level, first, length, Direction.EAST).forEach((cell, c) -> c.pieces().skins().stream().filter(k -> cell.offset(k.owner()).getZ() == first.getZ() && (open ? k.kind() == Pieces.Kind.OPEN : k.seen())).forEach(k -> {
            List<Vector3d> at = k.sheet().polygon().stream().map(p -> k.sheet().at(p[0], p[1]).add(cell.getX() - first.getX(), cell.getY() - first.getY(), cell.getZ() - first.getZ())).toList();
            for (int i = 0; i < at.size(); i++) {
                Vector3d a = at.get(i), b = at.get((i + 1) % at.size());
                Set<BlockPos> side = Stream.of(a, b).map(p -> BlockPos.containing(p.x * 500 + 0.3, p.y * 500 + 0.3, p.z * 500 + 0.3)).collect(Collectors.toSet());
                if (once.remove(side) == null) {
                    once.put(side, a.distance(b));
                }
                shown[0] += (k.joined() & 1 << i) == 0 ? a.distance(b) : 0;
            }
        }));
        return open ? once.values().stream().mapToDouble(d -> d).sum() : shown[0];
    }

    /** Whoever's middle goes through a closed skin anywhere is noticed, and put back on the side it came from; whose middle doesn't is left alone. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void noWayThroughTheSkinIsMissed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<List<AirframeBlockEntity>> built = new ArrayList<>();
        for (int k = 0; k < HullGameTests.BODIES.size(); k++) {
            built.add(HullGameTests.BODIES.get(k).build(level, helper.absolutePos(new BlockPos(6, 40 + 24 * k, 12))));
        }
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Random r = new Random(7);
            for (List<AirframeBlockEntity> body : built) {
                String name = HullGameTests.BODIES.get(built.indexOf(body)).name();
                Skin skin = Skin.of(body);
                Vec3 o = Vec3.atLowerCornerOf(body.getFirst().getBlockPos());
                int through = 0;
                List<String> missed = new ArrayList<>(), wrong = new ArrayList<>();
                for (int i = 0; i < 20000; i++) {
                    Vector3d[] t = skin.triangles.get(r.nextInt(skin.triangles.size()));
                    double a = r.nextDouble(), b = r.nextDouble() * (1 - a), c = 1 - a - b, part = r.nextDouble();
                    Vector3d on = new Vector3d(t[0]).mul(a).add(new Vector3d(t[1]).mul(b)).add(new Vector3d(t[2]).mul(c)); // a place on the skin
                    Vec3 way = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize().scale(r.nextDouble() * 0.5);
                    Vec3 from = new Vec3(on.x, on.y, on.z).subtract(way.scale(part)), to = from.add(way);
                    int was = skin.side(from, 0.1), is = skin.side(to, 0.001); // the smallest item's middle is 0.12 from what it touches
                    if (was == 0 || is == 0) {
                        continue; // too near to tell
                    }
                    Vec3 back = SkinGuard.kept(level, from, to);
                    through += was != is ? 1 : 0;
                    if (was != is && back == null || back != null && skin.side(back, 0.001) == -was) {
                        (back == null ? missed : wrong).add(from.subtract(o) + " to " + to.subtract(o));
                    }
                }
                assertTrue(helper, through > 2000 && missed.isEmpty() && wrong.isEmpty(), name + ": of " + through + " ways missed " + missed + ", put to the wrong side " + wrong);
                int cracks = 0;
                for (int i = 0; i < 20000; i++) { // straight through where two pieces meet, as the search for a free place may look
                    Vector3d[] t = skin.triangles.get(r.nextInt(skin.triangles.size()));
                    int one = r.nextInt(3);
                    Vector3d on = new Vector3d(t[one]).lerp(t[(one + 1) % 3], r.nextDouble());
                    Vec3 way = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize(), from = new Vec3(on.x, on.y, on.z).subtract(way.scale(0.5));
                    if (skin.side(from, 0.1) * skin.side(from.add(way), 0.1) < 0) {
                        cracks++;
                        assertTrue(helper, SkinGuard.isParted(level, from, way), name + ": a way out is found from " + from.subtract(o) + " to " + from.add(way).subtract(o));
                    }
                }
                assertTrue(helper, cracks > 2000, "few ways: " + cracks);
            }
        }).thenSucceed();
    }

    /** Mobs and items aboard crafts that are thrown about stay inside of their closed skins, tick by tick as in the game. */
    @GameTest(template = FIELD, timeoutTicks = 700, batch = "hull_tumble")
    public static void whoIsAboardStaysAboard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = new BlockPos(200, 120, 200); // near the origin, where a craft's place is exact
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                level.setChunkForced((on.getX() >> 4) + x, (on.getZ() >> 4) + z, true);
            }
        }
        becalm(level);
        // another test's craft that still falls here would end up inside of one of these, and its skin, too, puts back whoever it runs into
        List.copyOf(SubLevelContainer.getContainer(level).getAllSubLevels()).forEach(c -> ((ServerSubLevel) c).markRemoved());
        List<EntityType<? extends Entity>> kinds = List.of(EntityType.CHICKEN, EntityType.CHICKEN, EntityType.HUSK, EntityType.HUSK, EntityType.SILVERFISH, EntityType.ITEM, EntityType.ITEM, EntityType.PIG, EntityType.MINECART, EntityType.BOAT); // the last two only where there is room for them
        record Thrown(String name, ServerSubLevel craft, Skin skin, Vec3 middle, List<Entity> all) {}
        List<Thrown> crafts = new ArrayList<>();
        List<String> lost = new ArrayList<>();
        Map<Entity, Vec3> was = new HashMap<>();
        int[] ticks = {0};
        for (int k = 0; k < 4; k++) {
            HullGameTests.BODIES.get(k).build(level, on.above(40 * k));
        }
        helper.onEachTick(() -> {
            if (crafts.isEmpty()) {
                return;
            }
            double t = ticks[0]++ / 20.0;
            for (Thrown c : crafts) {
                fly(c.craft, new Vector3d(9 * Math.cos(2.1 * t), 7 * Math.cos(2.7 * t + 1), 9 * Math.sin(2.4 * t)), new Vector3d(1.6 * Math.cos(0.7 * t), 1.1 * Math.sin(0.9 * t), 1.5 * Math.cos(0.5 * t + 2)));
                for (Entity e : c.all) {
                    assertTrue(helper, !e.isPassenger() || c.all.indexOf(e) >= kinds.size(), e.getType().toShortString() + " got on");
                    Vec3 at = c.craft.logicalPose().transformPositionInverse(e.position().add(0, e.getBbHeight() / 2, 0));
                    if (!e.isPassenger() && (e.isRemoved() || !c.skin.contains(at.x, at.y, at.z))) {
                        lost.add(String.format(Locale.ROOT, "%s, %s in tick %d, %s, from %s to %s of its middle, the craft at %s", c.name, e.getType().toShortString(), ticks[0], e.getRemovalReason(), was.get(e), at.subtract(c.middle), c.craft.logicalPose().position()));
                        e.moveTo(c.craft.logicalPose().transformPosition(c.middle).subtract(0, e.getBbHeight() / 2, 0));
                    }
                    was.put(e, at.subtract(c.middle));
                }
            }
        });
        helper.startSequence().thenIdle(LAID + 40).thenExecute(() -> {
            for (int k = 0; k < 4; k++) {
                HullGameTests.Body b = HullGameTests.BODIES.get(k);
                List<AirframeBlockEntity> aboard = new ArrayList<>();
                ServerSubLevel craft = assemble(level, on.above(40 * k), b.length(), aboard);
                Vec3 middle = Vec3.atLowerCornerOf(aboard.getFirst().getBlockPos()).add(k == 2 ? 4.5 : 3.5, 1.6, 0.5);
                List<Entity> all = new ArrayList<>();
                for (EntityType<? extends Entity> kind : kinds.subList(0, k % 2 == 0 ? 10 : 8)) {
                    all.add(put(level, kind, craft.logicalPose().transformPosition(middle).subtract(0, kind.getHeight() / 2, 0)));
                }
                for (Entity e : List.copyOf(all)) { // full, or they take in those that are looked after
                    for (int i = e instanceof Boat ? 2 : e instanceof AbstractMinecart ? 1 : 0; i > 0; i--) {
                        Entity rider = put(level, EntityType.CHICKEN, e.position());
                        assertTrue(helper, rider.startRiding(e, true), "nobody gets on");
                        all.add(rider);
                    }
                }
                crafts.add(new Thrown(b.name(), craft, Skin.of(aboard), middle, all));
            }
        }).thenIdle(400).thenExecute(() -> {
            crafts.forEach(c -> c.all.forEach(Entity::discard));
            assertTrue(helper, ticks[0] > 390 && lost.isEmpty(), lost.size() + " lost in " + ticks[0] + " ticks: " + lost); // without SkinGuard some twenty
        }).thenSucceed();
    }

    /**
     * Whoever is put back finds room there: people aren't held in a cabin's wall for good (but those too tall for it stay aboard at least), nobody is pushed into the ground by a hull that comes down on them, and things that a fast stern
     * runs into come to lie on the floor.
     */
    @GameTest(template = FIELD, timeoutTicks = 700, batch = "hull_room")
    public static void whoIsPutBackHasRoom(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        becalm(level);
        for (int x = -3; x <= 9; x++) {
            for (int z = -6; z <= 8; z++) {
                level.setChunkForced((200 >> 4) + x, (200 >> 4) + z, true);
            }
        }
        BlockPos plane = new BlockPos(200, 120, 200), lift = new BlockPos(200, 70, 280), fast = new BlockPos(200, 170, 240);
        BlockPos.betweenClosed(lift.offset(-4, -12, -8), lift.offset(14, -9, 8)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), 2));
        HullGameTests.BODIES.get(1).build(level, plane);
        HullGameTests.BODIES.getFirst().build(level, lift);
        HullGameTests.BODIES.getFirst().build(level, fast);
        List<ServerSubLevel> crafts = new ArrayList<>();
        List<List<AirframeBlockEntity>> aboard = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        List<List<Entity>> all = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        Map<Entity, Integer> held = new HashMap<>();
        double[] low = {9};
        int[] ticks = {0};
        helper.onEachTick(() -> {
            if (crafts.isEmpty()) {
                return;
            }
            double t = ticks[0]++ / 20.0;
            boolean flies = ticks[0] < 300;
            fly(crafts.get(0), flies ? new Vector3d(12 * Math.cos(0.4 * t), 1.5 * Math.cos(t), -12 * Math.sin(0.4 * t)) : new Vector3d(), flies ? new Vector3d(0.3 * Math.cos(0.9 * t), 0.4, 0.3 * Math.sin(1.1 * t)) : new Vector3d());
            if (crafts.get(1).logicalPose().transformPosition(Vec3.atLowerCornerOf(aboard.get(1).getFirst().getBlockPos())).y > lift.getY() - 7.5) {
                fly(crafts.get(1), new Vector3d(0, -3, 0), new Vector3d());
            }
            if (ticks[0] < 80) {
                fly(crafts.get(2), new Vector3d(ticks[0] < 40 ? 30 : 8, 0, 0), new Vector3d());
            }
            all.get(1).forEach(e -> low[0] = Math.min(low[0], e.getY() - (lift.getY() - 8)));
            if (ticks[0] == 310) { // into the tail, where it has no room
                all.get(0).getFirst().moveTo(crafts.get(0).logicalPose().transformPosition(Vec3.atLowerCornerOf(aboard.get(0).getFirst().getBlockPos()).add(7.489, 0.819, 0.74)));
            }
            if (ticks[0] > 340) {
                all.get(0).stream().filter(e -> e.getBbHeight() < 1.2 && Math.abs(e.getDeltaMovement().y) < 0.03).forEach(e -> held.merge(e, 1, Integer::sum)); // who stands has gravity's, who was put back the craft's
            }
        });
        helper.startSequence().thenIdle(LAID + 10).thenExecute(() -> {
            crafts.addAll(List.of(assemble(level, plane, HullGameTests.BODIES.get(1).length(), aboard.get(0)), assemble(level, lift, 9, aboard.get(1)), assemble(level, fast, 9, aboard.get(2))));
            for (int k = 0; k < 8; k++) { // every other one is too tall for this cabin
                Mob e = (Mob) put(level, k % 2 == 0 ? EntityType.PIG : EntityType.HUSK, inside(crafts.get(0), aboard.get(0), 3 + 0.25 * k));
                e.getAttribute(Attributes.SCALE).setBaseValue(k % 2 == 0 ? 1 : k % 4 == 1 ? 0.92 : 0.77);
                e.refreshDimensions();
                all.get(0).add(e);
            }
            for (EntityType<? extends Entity> kind : List.of(EntityType.PIG, EntityType.HUSK, EntityType.CHICKEN)) {
                for (int z = -1; z <= 1; z++) {
                    all.get(1).add(put(level, kind, new Vec3(lift.getX() + 1.3 + all.get(1).size() / 3 * 1.5, lift.getY() - 8, lift.getZ() + 0.5 + 0.9 * z)));
                }
            }
        }).thenIdle(10).thenExecute(() -> {
            for (double x : new double[] {3, 4.5, 6}) {
                all.get(2).add(put(level, EntityType.ITEM, inside(crafts.get(2), aboard.get(2), x)));
            }
        }).thenIdle(380).thenExecute(() -> {
            Skin skin = Skin.of(aboard.get(0)), stern = Skin.of(aboard.get(2));
            long in = all.get(0).stream().filter(e -> holds(skin, crafts.get(0), e)).count(), lie = all.get(2).stream().filter(e -> holds(stern, crafts.get(2), e) && e.onGround()).count();
            all.forEach(l -> l.forEach(Entity::discard));
            log("%d of 8 still aboard, held in place at rest %s; lowest feet under a hull that lands %.3f; %d of 3 things lie", in, held.values(), low[0], lie);
            assertTrue(helper, in >= 6 && held.values().stream().allMatch(n -> n < 25), in + " of 8 still aboard, ticks they were held in their place at rest: " + held.values()); // without SkinGuard none
            assertTrue(helper, low[0] > -0.05, "a hull that lands pushes someone into the ground, to " + low[0]);
            assertTrue(helper, lie == 3, lie + " of 3 things lie on the floor");
        }).thenSucceed();
    }

    /** A boat that has gone through the skin is put back with whoever sits in it; one that a player steers isn't: only that player's client moves it. A boat keeps nobody else out. */
    @GameTest(template = FIELD, timeoutTicks = 200, batch = "hull_still")
    public static void aBoatIsPutBackByWhoMovesIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] up = {null};
        helper.onEachTick(() -> HullDamageGameTests.holdStill(level, up, aboard));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> up[0] = assemble(level, on, 9, aboard)).thenIdle(5).thenExecute(() -> {
            ServerSubLevel craft = up[0];
            Skin skin = Skin.of(aboard);
            Player sailor = new Player(level, on, 0, new GameProfile(UUID.randomUUID(), "sailor")) { // a fake one sits in nothing
                @Override
                public boolean isSpectator() {
                    return false;
                }

                @Override
                public boolean isCreative() {
                    return false;
                }
            };
            for (Entity rider : new Entity[] {null, EntityType.PIG.create(level), sailor}) {
                Entity boat = EntityType.BOAT.create(level);
                Vec3 in = inside(craft, aboard, 2.5), out = craft.logicalPose().transformPosition(Vec3.atLowerCornerOf(aboard.getFirst().getBlockPos()).add(2.5, 1.01, 3.2));
                boat.moveTo(in);
                assertTrue(helper, holds(skin, craft, boat) && (rider == null || rider.startRiding(boat, true)), "no boat aboard, or nobody in it");
                boat.setPos(out);
                assertTrue(helper, !holds(skin, craft, boat), "the boat isn't out");
                SkinGuard.tick(new EntityTickEvent.Post(boat));
                boolean back = holds(skin, craft, boat), steered = rider == sailor;
                boat.ejectPassengers();
                assertTrue(helper, back != steered, "a boat " + (rider == null ? "with nobody in it" : steered ? "that a player steers" : "with a pig in it") + (back ? " is put back by the server" : " stays outside"));
            }
            Entity boat = put(level, EntityType.BOAT, inside(craft, aboard, 2.5)), giant = EntityType.GIANT.create(level); // who has no room anywhere is stuck in the wall, and in the boat
            Vec3 half = new Vec3(0, giant.getBbHeight() / 2, 0);
            giant.moveTo(inside(craft, aboard, 2.5).add(0, 0.5, 0).subtract(half));
            giant.setPos(craft.logicalPose().transformPosition(Vec3.atLowerCornerOf(aboard.getFirst().getBlockPos()).add(2.5, 1.5, 3.2)).subtract(half));
            SkinGuard.tick(new EntityTickEvent.Post(giant));
            boolean back = holds(skin, craft, giant);
            boat.discard();
            assertTrue(helper, back, "who would stand in a boat isn't put back");
        }).thenSucceed();
    }

    /** Somebody who was put back in a craft that flies fast stays where they are aboard: Sable carries them along already. */
    @GameTest(template = FIELD, timeoutTicks = 400, batch = "hull_still")
    public static void whoIsPutBackStandsStill(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = new BlockPos(200, 120, 200);
        for (int x = -1; x <= 9; x++) {
            for (int z = -1; z <= 1; z++) {
                level.setChunkForced((on.getX() >> 4) + x, (on.getZ() >> 4) + z, true);
            }
        }
        becalm(level);
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        Entity[] who = {null};
        double[] x = {0, 0};
        int[] ticks = {0};
        Supplier<Vec3> at = () -> craft[0].logicalPose().transformPositionInverse(who[0].position()).subtract(Vec3.atLowerCornerOf(aboard.getFirst().getBlockPos()));
        Consumer<EntityTickEvent.Post> shove = e -> {
            if (e.getEntity() == who[0] && who[0] != null && ++ticks[0] == 20) { // as if a wall had gone past them within this tick
                x[0] = at.get().x;
                who[0].setPos(who[0].position().add(0, 0, 2.5));
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, EntityTickEvent.Post.class, shove);
        helper.onEachTick(() -> {
            if (craft[0] != null) {
                fly(craft[0], new Vector3d(20, 0, 0), new Vector3d());
            }
            if (ticks[0] >= 20) {
                x[1] = Math.max(x[1], Math.abs(at.get().x - x[0]));
            }
        });
        helper.startSequence().thenIdle(LAID + 10).thenExecute(() -> craft[0] = assemble(level, on, 9, aboard)).thenIdle(10).thenExecute(() -> {
            who[0] = put(level, EntityType.HUSK, inside(craft[0], aboard, 2.5));
            ((Mob) who[0]).setNoAi(false);
            ((Mob) who[0]).goalSelector.removeAllGoals(g -> true);
        }).thenIdle(50).thenExecute(() -> {
            NeoForge.EVENT_BUS.unregister(shove);
            log("put back at 20 m/s: slid by %.2f, now at %s", x[1], at.get());
            boolean in = holds(Skin.of(aboard), craft[0], who[0]);
            who[0].discard();
            assertTrue(helper, ticks[0] > 40 && in, "not aboard any more, or never put back, tick " + ticks[0]);
            assertTrue(helper, x[1] < 0.6, "slid by " + x[1] + " blocks through the cabin");
        }).thenSucceed();
    }

    /** The same for things: one that lies on the floor, and one in the air, which nothing carries along. What is put somewhere else, far away, stays there. */
    @GameTest(template = FIELD, timeoutTicks = 400, batch = "hull_still")
    public static void thingsPutBackStandStill(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = new BlockPos(200, 150, 200);
        for (int x = -1; x <= 9; x++) {
            for (int z = -1; z <= 1; z++) {
                level.setChunkForced((on.getX() >> 4) + x, (on.getZ() >> 4) + z, true);
            }
        }
        becalm(level);
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        Entity[] who = {null, null, null}; // on the floor, in the air, taken away
        double[] x = {0, 0}, slid = {0, 0};
        int[] ticks = {0};
        ToDoubleFunction<Entity> at = e -> craft[0].logicalPose().transformPositionInverse(e.position()).x - aboard.getFirst().getBlockPos().getX();
        Consumer<EntityTickEvent.Post> shove = e -> {
            int k = List.of(0, 1, 2).stream().filter(i -> e.getEntity() == who[i]).findFirst().orElse(-1);
            if (k >= 0 && who[k].tickCount == (k == 0 ? 20 : 2)) {
                if (k < 2) {
                    x[k] = at.applyAsDouble(who[k]);
                }
                who[k].setPos(who[k].position().add(0, k == 2 ? 6 : 0, k == 2 ? 0 : 2.5));
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, EntityTickEvent.Post.class, shove);
        helper.onEachTick(() -> {
            if (craft[0] != null) {
                fly(craft[0], new Vector3d(20, 0, 0), new Vector3d());
            }
            for (int k = 0; k < 2; k++) {
                int since = who[k] == null ? -1 : who[k].tickCount - (k == 0 ? 20 : 2);
                if (since >= 0 && since <= 3) {
                    slid[k] = Math.max(slid[k], Math.abs(at.applyAsDouble(who[k]) - x[k]));
                }
            }
        });
        helper.startSequence().thenIdle(LAID + 10).thenExecute(() -> craft[0] = assemble(level, on, 9, aboard)).thenIdle(10).thenExecute(() -> {
            for (int k = 0; k < 3; k++) {
                who[k] = put(level, EntityType.ITEM, inside(craft[0], aboard, 5).add(0, k == 0 ? 0 : 1, 0));
                who[k].setNoGravity(k > 0);
                who[k].setDeltaMovement(1, 0, 0);
            }
        }).thenIdle(8).thenExecute(() -> {
            assertTrue(helper, !who[2].isRemoved() && !holds(Skin.of(aboard), craft[0], who[2]), "taken out of the cabin a thing is put back");
            who[2].discard();
        }).thenIdle(30).thenExecute(() -> {
            NeoForge.EVENT_BUS.unregister(shove);
            log("things put back at 20 m/s slid by %.2f on the floor, %.2f in the air", slid[0], slid[1]);
            assertTrue(helper, who[0].tickCount > 25 && holds(Skin.of(aboard), craft[0], who[0]), "what lay on the floor isn't aboard any more");
            who[0].discard();
            who[1].discard();
            assertTrue(helper, slid[0] < 0.6 && slid[1] < 0.6, "put back things slid by " + slid[0] + " on the floor, by " + slid[1] + " in the air");
        }).thenSucceed();
    }

    /** A craft that is let fall can roll into the field of another test, and Sable takes it away when that one passes: hold it with no speed. */
    static void fly(ServerSubLevel craft, Vector3d v, Vector3d w) {
        RigidBodyHandle h = RigidBodyHandle.of(craft);
        h.addLinearAndAngularVelocity(v.sub(h.getLinearVelocity()), w.sub(h.getAngularVelocity()));
    }

    private static Vec3 inside(ServerSubLevel craft, List<AirframeBlockEntity> body, double x) {
        return craft.logicalPose().transformPosition(Vec3.atLowerCornerOf(body.getFirst().getBlockPos()).add(x, 1.01, 0.5));
    }

    private static boolean holds(Skin skin, ServerSubLevel craft, Entity e) {
        Vec3 at = craft.logicalPose().transformPositionInverse(e.position().add(0, e.getBbHeight() / 2, 0));
        return !e.isRemoved() && skin.contains(at.x, at.y, at.z);
    }

    private static Entity put(ServerLevel level, EntityType<? extends Entity> kind, Vec3 at) {
        Entity e = kind.create(level);
        if (e instanceof ItemEntity i) {
            i.setItem(new ItemStack(Items.STONE));
            i.setNeverPickUp();
        } else if (e instanceof Mob m) {
            m.setPersistenceRequired();
        }
        e.setInvulnerable(true);
        e.moveTo(at);
        level.addFreshEntity(e);
        return e;
    }

    private static void push(GameTestHelper helper, ServerLevel level, Skin skin, BlockPos on, int length, ServerSubLevel craft, String name) {
        int[] tried = {0, 0};
        List<String> lost = new ArrayList<>();
        for (EntityType<? extends Entity> type : List.of(EntityType.CHICKEN, EntityType.HUSK)) {
            Entity e = type.create(level);
            ((Mob) e).setNoAi(true);
            level.addFreshEntity(e);
            for (int i = 0; i < length; i += craft == null ? 1 : 3) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            Vec3 way = new Vec3(dx, dy, dz).normalize();
                            if (way.equals(Vec3.ZERO)) {
                                continue;
                            }
                            for (Vec3 from : List.of(new Vec3(i + 0.5, 1.02, 0.5), new Vec3(i + 0.5, 0.5, 0.5).add(way.scale(7)))) {
                                Vec3 start = Vec3.atLowerCornerOf(on).add(from), step = (from.y == 1.02 ? way : way.scale(-1)).scale(0.2);
                                boolean inside = from.y == 1.02;
                                e.setPos(world(craft, start));
                                AABB box = e.getBoundingBox().inflate(craft == null ? 0.02 : 0.15);
                                if (Stream.of(box.minX, box.maxX).anyMatch(x -> Stream.of(box.minY, (box.minY + box.maxY) / 2, box.maxY).anyMatch(y -> Stream.of(box.minZ, box.maxZ).anyMatch(z -> {
                                    Vec3 c = craft == null ? new Vec3(x, y, z) : craft.logicalPose().transformPositionInverse(new Vec3(x, y, z));
                                    return skin.contains(c.x, c.y, c.z) != inside;
                                })))) {
                                    continue; // no room for it there
                                }
                                Vec3 by = world(craft, start.add(step)).subtract(world(craft, start));
                                for (int k = 0; k < 50; k++) {
                                    e.move(MoverType.SELF, by);
                                }
                                Vec3 middle = e.position().add(0, e.getBbHeight() / 2, 0), end = craft == null ? middle : craft.logicalPose().transformPositionInverse(middle);
                                tried[inside ? 0 : 1]++;
                                if (inside != skin.contains(end.x, end.y, end.z)) {
                                    lost.add("a " + type.toShortString() + " gets " + (inside ? "out" : "in") + " at " + i + ", " + dx + " " + dy + " " + dz);
                                }
                            }
                        }
                    }
                }
            }
            e.discard();
        }
        log("%s: %d pushed from inside, %d from outside; lost %d: %s", name, tried[0], tried[1], lost.size(), lost);
        assertTrue(helper, tried[0] > 20 && tried[1] > 20, name + ": hardly tried");
        assertTrue(helper, lost.size() <= (craft == null ? 0 : 2), name + ": " + lost); // on a craft at an angle Sable lets one in a hundred through a wall of planks
    }

    static Vec3 world(ServerSubLevel craft, Vec3 p) {
        return craft == null ? p : craft.logicalPose().transformPosition(p);
    }

    /** What a mob takes for a way through a doorway is one: it plans through no cell that has closed skin in its middle, and through every other one. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void mobsKnowWhereTheDoorIs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Husk husk = EntityType.HUSK.create(level);
        BlockPos on = helper.absolutePos(new BlockPos(6, 40, 12));
        List<List<AirframeBlockEntity>> bodies = new ArrayList<>();
        for (int k = 0; k < 4; k++) {
            List<AirframeBlockEntity> b = HullGameTests.BODIES.get(k).build(level, on.above(16 * k));
            b.get(1).setData(b.get(1).getData().withCover(HullGameTests.with(Map.of(Place.LEFT, OPEN, Place.LEFT_LOW, OPEN, Place.RIGHT_LOW, OPEN))));
            bodies.add(b);
        }
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            int[] count = {0, 0};
            for (int k = 0; k < 4; k++) {
                Map<BlockPos, CellBlockEntity> cells = HullGameTests.cells(level, on.above(16 * k), HullGameTests.BODIES.get(k).length(), Direction.EAST);
                cells.keySet().forEach(p -> {
                    boolean open = level.getBlockState(p).getValue(CellBlock.DEPTH) == 0, free = level.noCollision(new AABB(p).deflate(0.1875, 0, 0.1875).contract(0, -0.5625, 0));
                    PathType type = WalkNodeEvaluator.getPathTypeStatic(husk, p);
                    count[open && free ? 0 : 1]++;
                    assertTrue(helper, (type == PathType.BLOCKED) != (open && free), (open ? "an open" : "a closed") + " cell with " + (free ? "nothing" : "skin") + " in its middle is " + type);
                });
            }
            assertTrue(helper, count[0] > 5 && count[1] > 5, "open " + count[0] + ", closed " + count[1]);
            BlockPos.betweenClosed(on.offset(1, -1, -6), on.offset(7, -1, -3)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), 2)); // ground before the cabin's open side
            BlockPos room = on.offset(4, 0, -1);
            husk.moveTo(on.getX() + 4.5, on.getY(), on.getZ() - 4.5, 0, 0);
            husk.setOnGround(true);
            level.addFreshEntity(husk);
            net.minecraft.world.level.pathfinder.Path in = husk.getNavigation().createPath(room, 0);
            husk.discard();
            assertTrue(helper, in != null && in.canReach(), "a husk finds no way through an open side: " + (in == null ? null : in.getEndNode()));
        }).thenSucceed();
    }
}
