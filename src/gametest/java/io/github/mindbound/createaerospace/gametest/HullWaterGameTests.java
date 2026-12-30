package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.water_occlusion.WaterOcclusionContainer;
import dev.ryanhcode.sable.util.BoundedBitVolume3i;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Cover.Place;
import io.github.mindbound.createaerospace.airframe.Hull;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Station;
import io.github.mindbound.createaerospace.cell.CellBlock;
import io.github.mindbound.createaerospace.cell.CellBlockEntity;
import io.github.mindbound.createaerospace.cell.DryHulls;
import io.github.mindbound.createaerospace.cell.Pieces;
import io.github.mindbound.createaerospace.gametest.HullWorldGameTests.Skin;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.HullGameTests.isWet;
import static io.github.mindbound.createaerospace.gametest.HullWorldGameTests.OPEN;
import static io.github.mindbound.createaerospace.gametest.HullWorldGameTests.paint;
import static io.github.mindbound.createaerospace.gametest.HullWorldGameTests.world;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** A closed hull stays closed, whatever stood beside it, under it or in it, and an open one is open; and what is dry in it. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HullWaterGameTests {

    private HullWaterGameTests() {}

    private static final int LAID = 2 * LOOKED;
    private static final Cover SIDES = HullGameTests.with(Map.of(Place.LEFT, OPEN, Place.LEFT_LOW, OPEN, Place.RIGHT, OPEN, Place.RIGHT_LOW, OPEN));

    private static void log(String message, Object... args) {
        CreateAerospace.LOGGER.info("[hull water] {}", String.format(Locale.ROOT, message, args));
    }

    private static HullGameTests.Body cabin(int width, int bottom) {
        Outline hoop = new Outline(width, 56, 14, 10, bottom);
        return new HullGameTests.Body("a cabin " + width + " wide with its bottom at " + bottom, 9, Map.of(0, HullGameTests.data(hoop, null, null), 4, HullGameTests.data(hoop, null, null), 8, HullGameTests.data(hoop, null, null)));
    }

    private static Map<BlockPos, BlockState> states(ServerLevel level, BlockPos on, int length) {
        return HullGameTests.cells(level, on, length, Direction.EAST).keySet().stream().collect(Collectors.toMap(p -> p, level::getBlockState, (a, b) -> a, TreeMap::new));
    }

    /** What two bodies share is closed as long as one of them is, whichever was laid last; and with one gone the other's cells are as they were by themselves. */
    @GameTest(template = FIELD, timeoutTicks = 500)
    public static void aBodyBesideAnotherStaysClosed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var steps = helper.startSequence();
        for (int apart : new int[] {4, 2}) {
            BlockPos a = helper.absolutePos(new BlockPos(6, 40 + 20 * apart, 9)), b = a.south(apart);
            List<List<AirframeBlockEntity>> bodies = new ArrayList<>();
            List<Map<BlockPos, BlockState>> was = new ArrayList<>();
            steps.thenExecute(() -> {
                bodies.add(HullGameTests.BODIES.getFirst().build(level, a));
                bodies.add(HullGameTests.BODIES.getFirst().build(level, b));
            }).thenIdle(LAID).thenExecute(() -> {
                assertTrue(helper, !isWet(level, a.offset(4, 1, 0), 12) && !isWet(level, b.offset(4, 1, 0), 12), "wet, both closed");
                paint(bodies.getFirst(), SIDES);
            }).thenIdle(LAID).thenExecute(() -> {
                if (apart == 4) { // nearer the one stands in the other's room
                    assertTrue(helper, isWet(level, a.offset(4, 1, 0), 12), "dry with its sides open");
                    assertTrue(helper, !isWet(level, b.offset(4, 1, 0), 12), "wet, as the one beside it has its sides open");
                }
                bodies.getFirst().forEach(f -> f.setData(f.getData().withCover(null)));
            }).thenIdle(2 * LAID).thenExecute(() -> {
                was.add(states(level, b, 9));
                assertTrue(helper, !isWet(level, b.offset(4, 1, 0), 12), "wet, with the one beside it gone");
                Hull.layAnew(level, b);
            }).thenIdle(LAID).thenExecute(() -> assertTrue(helper, was.getFirst().equals(states(level, b, 9)), apart + " apart: laid anew, though nothing changed, its cells are others"));
        }
        steps.thenSucceed();
    }

    /** The wall of each stands where the other wants its floor: laid once more, neither has the other laid anew. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void twoBodiesThatOverlapComeToRest(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 1, 9));
        BlockPos.betweenClosed(on.offset(-1, -1, -3), on.offset(9, -1, 6)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), 2 | 16));
        HullGameTests.BODIES.getFirst().build(level, on);
        HullGameTests.BODIES.getFirst().build(level, on.south(3));
        Map<BlockPos, Pieces> at = new HashMap<>();
        List<BlockPos> places = BlockPos.betweenClosedStream(on.offset(-4, -5, -5), on.offset(12, 6, 8)).map(BlockPos::immutable).toList();
        helper.startSequence().thenIdle(2 * LAID).thenExecute(() -> places.forEach(p -> {
            if (level.getBlockEntity(p) instanceof CellBlockEntity c) {
                at.put(p, c.pieces());
            }
        })).thenIdle(LAID).thenExecute(() -> {
            long moved = at.entrySet().stream().filter(e -> !(level.getBlockEntity(e.getKey()) instanceof CellBlockEntity c) || c.pieces() != e.getValue()).count();
            assertTrue(helper, at.size() > 100 && moved == 0, "of " + at.size() + " cells " + moved + " are still being laid");
        }).thenSucceed();
    }

    /** Aboard no cell goes: those that were the other one's hull, too, have to lose its weight when it loses its covers. */
    @GameTest(template = FIELD, timeoutTicks = 300)
    public static void aBodyAloneAgainIsAsLightAsBefore(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 40, 9));
        HullGameTests.BODIES.getFirst().build(level, on);
        HullGameTests.BODIES.getFirst().build(level, on.south(2));
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        double[] kpg = {0};
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard)).thenIdle(LAID).thenExecute(() -> {
            int z = aboard.getFirst().getBlockPos().getZ();
            aboard.stream().filter(f -> f.getBlockPos().getZ() == z).forEach(f -> f.setData(f.getData().withCover(null)));
        }).thenIdle(2 * LAID).thenExecute(() -> {
            kpg[0] = craft[0].getMassTracker().getMass();
            aboard.forEach(f -> Hull.layAnew(level, f.getBlockPos()));
        }).thenIdle(LAID).thenExecute(() -> {
            double anew = craft[0].getMassTracker().getMass();
            craft[0].markRemoved();
            assertTrue(helper, aboard.size() == 6 && Math.abs(anew - kpg[0]) < 1e-6, "with the one beside it gone the craft weighs " + kpg[0] + " kpg, laid anew " + anew);
        }).thenIdle(25).thenSucceed();
    }

    /** For a hull that isn't where it should be: what is in its place aboard, and the crafts round where it was built. */
    private static String near(ServerLevel level, BlockPos on, BlockPos up) {
        return BlockPos.betweenClosedStream(up.offset(-4, -5, -5), up.offset(12, 6, 5)).filter(p -> !level.getBlockState(p).isAir()).count() + " blocks aboard at " + up.toShortString() + ", its craft " + Sable.HELPER.getContaining(level, up) + ", crafts near "
                + SubLevelContainer.getContainer(level).getAllSubLevels().stream().filter(c -> Math.hypot(c.logicalPose().position().x() - on.getX(), c.logicalPose().position().z() - on.getZ()) < 24).map(c -> c + " at " + c.logicalPose().position() + " plot " + c.getPlot().getBoundingBox()).toList();
    }

    private static double drawn(ServerLevel level, BlockPos first) {
        return HullGameTests.cells(level, first, 9, Direction.EAST).values().stream().flatMap(c -> c.pieces().skins().stream()).filter(k -> k.isSkin() && k.seen()).mapToDouble(k -> Pieces.middle(k.sheet(), new Vector3d())).sum();
    }

    /** In flight a hull that stood on blocks under its row and on uneven ground lacks no skin; a block and a button at its belly leave it as it was; a wide opening closes, whichever of its blocks goes first; and a row waits for its block. */
    @GameTest(template = FIELD, timeoutTicks = 600)
    public static void aHullKeepsItsSkinAloft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int kind = 0; kind < 3; kind++) {
            int k = kind;
            BlockPos on = helper.absolutePos(new BlockPos(6, 60 + 30 * k, 12));
            if (k == 0) {
                Stream.of(0, 4, 8).forEach(x -> level.setBlock(on.offset(x, -1, 0), Blocks.BEDROCK.defaultBlockState(), 2 | 16));
            } else {
                BlockPos.betweenClosed(on.offset(-1, -1, -3), on.offset(9, -1, 3)).forEach(p -> level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2 | 16));
                if (k == 1) {
                    Stream.of(6, 7).forEach(x -> level.setBlock(on.offset(x, -1, 1), Blocks.AIR.defaultBlockState(), 2 | 16));
                }
            }
            HullGameTests.BODIES.getFirst().build(level, on);
            List<AirframeBlockEntity> aboard = new ArrayList<>();
            BlockPos[] up = {null};
            ServerSubLevel[] craft = {null};
            helper.onEachTick(() -> {
                aboard.forEach(f -> AirframeGameTests.tick(level, f));
                if (craft[0] != null) {
                    HullWorldGameTests.fly(craft[0], new Vector3d(), new Vector3d());
                }
            });
            Runnable whole = () -> {
                assertTrue(helper, Math.abs(drawn(level, up[0]) - 137.52) < 0.05, "kind " + k + ": " + drawn(level, up[0]) + " square blocks of skin; " + near(level, on, up[0]));
                assertTrue(helper, !HullGameTests.isWet(level, up[0].offset(3, 1, 0), 9), "kind " + k + ": wet");
            };
            helper.runAfterDelay(LAID, () -> {
                BlockPos.betweenClosedStream(on.offset(-4, -5, -5), on.offset(12, 6, 5)).filter(p -> level.getBlockState(p).is(Blocks.BEDROCK)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16));
                craft[0] = HullWorldGameTests.assemble(level, on, 9, aboard);
                up[0] = aboard.getFirst().getBlockPos();
            });
            helper.runAfterDelay(2 * LAID, () -> {
                whole.run();
                if (k == 2) {
                    level.setBlock(up[0].offset(3, -1, 1), Blocks.IRON_BLOCK.defaultBlockState(), 3);
                    level.setBlock(up[0].offset(6, -1, 1), Blocks.STONE_BUTTON.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.CEILING), 3);
                    Hull.layAnew(level, up[0]);
                }
            });
            List<BlockPos> wide = new ArrayList<>();
            helper.runAfterDelay(3 * LAID, () -> {
                if (k == 2) {
                    new WireGameTests.Clicker(level, up[0]).gameMode.destroyBlock(up[0].offset(3, -1, 1));
                    assertTrue(helper, level.getBlockState(up[0].offset(6, -1, 1)).is(Blocks.STONE_BUTTON), "the button at the belly drops");
                    new WireGameTests.Clicker(level, up[0]).gameMode.destroyBlock(up[0].offset(6, -1, 1));
                } else if (k == 1) {
                    Map<Place, Cover.Panel> open = new HashMap<>();
                    Stream.of(Place.LEFT, Place.LEFT_LOW, Place.UPPER_LEFT, Place.LOWER_LEFT, Place.RIGHT, Place.RIGHT_LOW, Place.UPPER_RIGHT, Place.LOWER_RIGHT).forEach(p -> open.put(p, OPEN));
                    paint(aboard, HullGameTests.with(open));
                } else {
                    new WireGameTests.Clicker(level, up[0]).gameMode.destroyBlock(up[0].offset(5, 0, 0));
                    helper.runAfterDelay(24, () -> { // half the time a row waits
                        assertTrue(helper, level.getBlockState(up[0].offset(5, 0, 0)).isAir(), "a cell in the row before anybody could put a block there");
                        level.setBlock(up[0].offset(5, 0, 0), Blocks.OAK_PLANKS.defaultBlockState(), 3);
                    });
                }
            });
            helper.runAfterDelay(4 * LAID, () -> {
                if (k == 2) {
                    whole.run();
                    assertTrue(helper, level.getBlockState(up[0].offset(3, -1, 1)).isAir() && level.getBlockState(up[0].offset(6, -1, 1)).isAir(), "a cell under the floor");
                } else if (k == 1) {
                    BlockPos.betweenClosed(up[0].offset(3, 0, 2), up[0].offset(5, 2, 2)).forEach(p -> wide.add(p.immutable()));
                    wide.forEach(p -> level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 3));
                }
            });
            helper.runAfterDelay(5 * LAID, () -> {
                if (k == 1) {
                    ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "wide"));
                    player.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
                    wide.sort(Comparator.comparing(p -> p.distManhattan(up[0].offset(4, 1, 2))));
                    wide.forEach(player.gameMode::destroyBlock);
                    paint(aboard, Cover.CANVAS);
                }
            });
            helper.runAfterDelay(6 * LAID, () -> {
                whole.run();
                if (k == 2) {
                    helper.succeed();
                }
            });
        }
    }

    /** All that stands on some ground, as a craft, without the ground. */
    private static ServerSubLevel lift(ServerLevel level, BlockPos on, int length, List<AirframeBlockEntity> aboard) {
        BlockPos.betweenClosedStream(on.offset(-4, -5, -5), on.offset(length + 3, 6, 5)).filter(p -> level.getBlockState(p).is(Blocks.BEDROCK)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16));
        return HullWorldGameTests.assemble(level, on, length, aboard);
    }

    /** Built with some of it in the ground a body is closed once it has left that behind, and nobody falls out of it, however small, also where a lever hung on the wall; opened it is open. */
    @GameTest(template = FIELD, timeoutTicks = 1500, batch = "hull_ground")
    public static void aHullBuiltInTheGroundClosesInFlight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = new BlockPos(200, 200, 200); // near the origin, where a craft's place is exact
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                level.setChunkForced((on.getX() >> 4) + x, (on.getZ() >> 4) + z, true);
            }
        }
        HullWorldGameTests.becalm(level);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        helper.onEachTick(() -> {
            aboard.forEach(f -> AirframeGameTests.tick(level, f));
            if (craft[0] != null && !craft[0].isRemoved()) { // it hangs in the air: whoever is pushed in a falling one twenty times a tick falls with it twenty times
                var body = SubLevelContainer.getContainer(level).physicsSystem().getPipeline();
                body.addLinearAndAngularVelocity(craft[0], body.getLinearVelocity(craft[0], new Vector3d()).negate(), body.getAngularVelocity(craft[0], new Vector3d()).negate());
            }
        });
        var steps = helper.startSequence().thenIdle(40);
        record Case(HullGameTests.Body body, int ground) {}
        List<Case> cases = Stream.of(cabin(56, -4), cabin(56, -8), cabin(56, -20), HullGameTests.BODIES.get(2), HullGameTests.BODIES.get(3)).flatMap(b -> Stream.of(new Case(b, -1), new Case(b, 0))).toList();
        for (Case c : cases) {
            String how = c.body.name() + ", the ground up to " + c.ground;
            int length = c.body.length();
            BlockPos lever = on.offset(5, 0, 1);
            boolean hung = c.body.length() == 9 && c.ground == -1;
            steps.thenExecute(() -> {
                aboard.clear();
                BlockPos.betweenClosed(on.offset(-3, -5, -5), on.offset(length + 2, c.ground, 5)).forEach(p -> level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2 | 16));
                c.body.build(level, on);
            }).thenIdle(LAID).thenExecute(() -> {
                if (hung) {
                    level.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.WALL).setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 2 | 16);
                }
            }).thenIdle(LAID).thenExecute(() -> craft[0] = lift(level, on, length, aboard)).thenIdle(LAID).thenExecute(() -> {
                BlockPos first = aboard.getFirst().getBlockPos();
                List<BlockPos> way = HullGameTests.way(level, first.offset(3, 1, 0), length + 3);
                assertTrue(helper, way.isEmpty(), how + ": water comes in by " + way.stream().map(p -> p.subtract(first).toShortString()).toList());
                Skin skin = Skin.of(aboard);
                List<String> lost = new ArrayList<>();
                int tried = 0;
                for (EntityType<?> type : List.of(EntityType.ITEM, EntityType.CHICKEN, EntityType.HUSK)) {
                    Entity e = type.create(level);
                    if (e instanceof Mob m) {
                        m.setNoAi(true);
                    } else if (e instanceof ItemEntity i) {
                        i.setItem(new ItemStack(Blocks.STONE));
                    }
                    level.addFreshEntity(e);
                    for (int x = 1; x < length - 1; x++) {
                        for (double z = -1.5; z < 2.6; z += 0.5) {
                            Vec3 from = Vec3.atLowerCornerOf(first).add(x + 0.5, 1.05, z);
                            double w = e.getBbWidth() / 2 + 0.05;
                            if (!Stream.of(-w, w).allMatch(dx -> Stream.of(-w, w).allMatch(dz -> Stream.of(0.0, (double) e.getBbHeight()).allMatch(dy -> skin.contains(from.x + dx, from.y + dy, from.z + dz)))) || hung && x == 5 && type != EntityType.HUSK) {
                                continue; // no room for it; and in a lever's place small ones do fall
                            }
                            e.setPos(world(craft[0], from));
                            Vec3 down = world(craft[0], from.add(0, -0.2, 0)).subtract(world(craft[0], from));
                            for (int k = 0; k < 20; k++) {
                                e.move(MoverType.SELF, down);
                            }
                            tried++;
                            Vec3 end = craft[0].logicalPose().transformPositionInverse(e.position().add(0, e.getBbHeight() / 2, 0));
                            if (!skin.contains(end.x, end.y, end.z)) {
                                lost.add(String.format(Locale.ROOT, "%s at %d, %.1f, down to %.2f", type.toShortString(), x, z, end.y - first.getY()));
                            }
                        }
                    }
                    e.discard();
                }
                log("%s: %d pushed down, lost %s", how, tried, lost);
                assertTrue(helper, tried > 20 && (lost.isEmpty() || length != 9 && c.ground == 0), how + ": of " + tried + " these fall out: " + lost); // dug in to its waist a round body leaves its lower half behind, and small ones slip down at the wall
                paint(aboard, HullGameTests.with(Map.of(Place.LEFT_LOW, OPEN, Place.RIGHT_LOW, OPEN)));
            }).thenIdle(LAID).thenExecute(() -> {
                if (length == 9 && c.ground == -1) {
                    assertTrue(helper, isWet(level, aboard.getFirst().getBlockPos().offset(3, 1, 0), length + 3), how + ": dry with its sides open under the sill");
                }
                craft[0].markRemoved();
                HullGameTests.clear(level, on, length, Direction.EAST);
            }).thenIdle(25);
        }
        steps.thenExecute(aboard::clear).thenSucceed();
    }

    /** Whether a click with it on a block puts it in that one's place. */
    private static boolean takes(ServerLevel level, BlockPos pos, ItemStack stack) {
        return new BlockPlaceContext(level, null, InteractionHand.MAIN_HAND, stack, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)).replacingClickedOnBlock();
    }

    /** What a player puts on a closed hull stands on it, and doesn't take a cell's place. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void nothingSinksIntoAClosedSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int k = 0; k < 4; k++) {
            HullGameTests.BODIES.get(k).build(level, helper.absolutePos(new BlockPos(6, 60 + 14 * k, 12)));
        }
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < 4; k++) {
                HullGameTests.Body b = HullGameTests.BODIES.get(k);
                states(level, helper.absolutePos(new BlockPos(6, 60 + 14 * k, 12)), b.length()).forEach((p, s) -> {
                    for (ItemStack stack : List.of(new ItemStack(Blocks.STONE), new ItemStack(Blocks.LEVER), new ItemStack(Blocks.COBWEB))) {
                        assertTrue(helper, !takes(level, p, stack), b.name() + ": " + stack + " takes the place of " + s);
                    }
                });
            }
        }).thenSucceed();
    }

    /**
     * A block that stood in a doorway, a hatch or the floor in flight leaves a cell behind when a player takes it out, and the way closes; where a cell itself was shot out the hole stays, and is seen, after
     * the world was loaded anew too, and back on the ground, until the hull is turned on again.
     */
    @GameTest(template = FIELD, timeoutTicks = 500)
    public static void aDoorwayClosesAfterABlockStoodInIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        BlockPos.betweenClosed(on.offset(-1, -1, -3), on.offset(9, -1, 3)).forEach(p -> level.setBlock(p, Blocks.BEDROCK.defaultBlockState(), 2));
        HullGameTests.BODIES.getFirst().build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        ServerSubLevel[] craft = {null};
        BlockPos door = new BlockPos(4, 1, 2), hatch = new BlockPos(4, 3, 0), seat = new BlockPos(2, 0, 1), wall = new BlockPos(6, 1, 2), inside = new BlockPos(6, 1, 1), roof = new BlockPos(6, 4, 0);
        BlockPos[] up = {null};
        Cover opened = HullGameTests.with(Map.of(Place.LEFT, OPEN, Place.LEFT_LOW, OPEN, Place.RIGHT, OPEN, Place.RIGHT_LOW, OPEN, Place.TOP, OPEN));
        helper.onEachTick(() -> aboard.forEach(f -> AirframeGameTests.tick(level, f)));
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            craft[0] = lift(level, on, 9, aboard);
            up[0] = aboard.getFirst().getBlockPos();
            paint(aboard, opened);
        }).thenIdle(LAID).thenExecute(() -> {
            BlockState floor = level.getBlockState(up[0].offset(seat));
            assertTrue(helper, takes(level, up[0].offset(seat), new ItemStack(Blocks.OAK_SLAB)) && !takes(level, up[0].offset(seat), new ItemStack(Blocks.LEVER)), "a seat doesn't go into the floor, or a lever does: " + floor);
            Stream.of(door, hatch, seat).map(up[0]::offset).forEach(p -> {
                assertTrue(helper, takes(level, p, new ItemStack(Blocks.OAK_PLANKS)), "no block goes in at " + p.subtract(up[0]));
                level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 3);
            });
            Stream.of(inside, roof).forEach(p -> level.setBlock(up[0].offset(p), Blocks.OAK_PLANKS.defaultBlockState(), 3));
        }).thenIdle(LAID).thenExecute(() -> {
            Stream.of(door, seat, inside, roof).forEach(p -> new WireGameTests.Clicker(level, up[0]).gameMode.destroyBlock(up[0].offset(p)));
            level.removeBlock(up[0].offset(hatch), false); // by itself
        }).thenIdle(LAID).thenExecute(() -> {
            Stream.of(inside, roof).forEach(p -> assertTrue(helper, level.getBlockState(up[0].offset(p)).isAir(), "where planks stood beside the skin, at " + p + ", there is " + level.getBlockState(up[0].offset(p))));
            Stream.of(door, hatch, seat).forEach(p -> assertTrue(helper, CellBlock.isCell(level.getBlockState(up[0].offset(p))), "after planks at " + p + " there is " + level.getBlockState(up[0].offset(p))));
            paint(aboard, Cover.CANVAS);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, !isWet(level, up[0].offset(3, 1, 0), 9), "closed again it is wet");
            assertTrue(helper, HullWorldGameTests.ground(level, up[0].offset(hatch)) == up[0].getY() + 4, "rain falls through the closed hatch");
            level.destroyBlock(up[0].offset(wall), false);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(up[0].offset(wall)).isAir() && isWet(level, up[0].offset(3, 1, 0), 9), "a hole closes in flight");
            Hull.layAnew(level, up[0]); // as after loading
        }).thenIdle(LAID).thenExecute(() -> {
            double drawn = HullGameTests.cells(level, up[0], 9, Direction.EAST).values().stream().mapToDouble(c -> c.pieces().skins().stream().filter(k -> k.isSkin() && k.seen() && k.kind() != Pieces.Kind.OPEN)
                    .filter(k -> BlockPos.containing(at(c, k)).equals(up[0].offset(wall))).mapToDouble(k -> Pieces.middle(k.sheet(), new Vector3d())).sum()).sum();
            assertTrue(helper, drawn == 0, "in the hole there is skin, " + drawn + " square blocks");
            aboard.clear();
            SimAssemblyHelper.disassembleSubLevel(level, craft[0], up[0], on.above(20), Rotation.NONE, false);
        }).thenIdle(LAID).thenExecute(() -> {
            assertTrue(helper, isWet(level, on.offset(3, 21, 0), 9), "landed the hole is closed");
            Hull.turn(level, AirframeGameTests.at(level, on.above(20)), true);
            assertTrue(helper, !isWet(level, on.offset(3, 21, 0), 9), "turned on again it is wet");
        }).thenIdle(25).thenSucceed();
    }

    private static Vec3 at(CellBlockEntity c, Pieces.Skin k) {
        Vector3d middle = new Vector3d();
        Pieces.middle(k.sheet(), middle);
        return new Vec3(middle.x, middle.y, middle.z).add(Vec3.atLowerCornerOf(c.getBlockPos()));
    }

    // ---- dry ---------------------------------------------------------------------------------------------------------

    /** Where Sable is told that a hull's whole cells are dry it is dry up to the skin; not where only some of them are, or where the dry goes on through an open panel. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aDryHullIsDryUpToItsSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        List<AirframeBlockEntity> body = cabin(76, -4).build(level, on);
        WaterOcclusionContainer<?> water = WaterOcclusionContainer.getContainer(level);
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            Set<BlockPos> room = Hull.room(body.stream().map(f -> new Station(f.getBlockPos(), Look.of(f))).toList()).stream().filter(p -> level.getBlockState(p).isAir()).collect(Collectors.toSet());
            Skin skin = Skin.of(body);
            var region = water.addRegion(BoundedBitVolume3i.fromBlocks(room));
            int[] strip = {0};
            for (double x = 0.05; x < 9; x += 0.3) {
                for (double y = -1; y < 5; y += 0.21) {
                    for (double z = -3; z < 4; z += 0.23) {
                        Vec3 p = Vec3.atLowerCornerOf(on).add(x, y, z);
                        boolean in = skin.contains(p.x, p.y, p.z);
                        if (skin.flats().stream().allMatch(f -> f.distance(new Vector3d(p.x, p.y, p.z)) > 0.02)) {
                            strip[0] += in && !room.contains(BlockPos.containing(p)) ? 1 : 0;
                            assertTrue(helper, water.isOccluded(p) == in && (water.getOccludingRegion(p) == region) == in, "at " + p.subtract(Vec3.atLowerCornerOf(on)) + (in ? " in the hull it is wet" : " outside it is dry"));
                        }
                    }
                }
            }
            water.removeRegion(region);
            assertTrue(helper, strip[0] > 500 && !water.isOccluded(Vec3.atCenterOf(on.offset(4, 1, 2))), "only " + strip[0] + " places between the cells and the skin, or it stays dry without its region");
            assertTrue(helper, hulls(level, on, room) == 1, "not whole when it is");
            assertTrue(helper, hulls(level, on, room.stream().filter(p -> p.getX() < on.getX() + 4).collect(Collectors.toSet())) == 0, "one half flooded it counts as dry");
            assertTrue(helper, hulls(level, on, room.stream().filter(p -> p.getY() <= on.getY() + 1).collect(Collectors.toSet())) == 1, "water over its lower half, and that doesn't count");
            assertTrue(helper, hulls(level, on, Set.of(on.offset(2, -1, 0))) == 0, "a pocket under the row makes the whole hull dry");
            level.setBlock(on.offset(6, 0, 1), Blocks.CHEST.defaultBlockState(), 3);
            room.remove(on.offset(6, 0, 1));
            assertTrue(helper, hulls(level, on, room) == 1, "a chest in it counts as water");
            List<BlockPos> deck = room.stream().filter(p -> p.getY() == on.getY() + 1).toList();
            Set<BlockPos> bilge = room.stream().filter(p -> p.getY() == on.getY()).collect(Collectors.toSet());
            deck.forEach(p -> level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), 2));
            assertTrue(helper, hulls(level, on, bilge) == 0, "over a closed deck it is flooded, and counts as dry like the bilge");
            level.setBlock(on.offset(4, 1, 1), Blocks.AIR.defaultBlockState(), 2);
            bilge.add(on.offset(4, 1, 1));
            assertTrue(helper, hulls(level, on, bilge) == 1, "the air over a hatch counts as water");
            deck.forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2));
            body.forEach(f -> f.setData(f.getData().withCover(SIDES)));
        }).thenIdle(LAID).thenExecute(() -> {
            Set<BlockPos> dry = new HashSet<>(Hull.room(body.stream().map(f -> new Station(f.getBlockPos(), Look.of(f))).toList()).stream().filter(p -> level.getBlockState(p).isAir()).toList());
            assertTrue(helper, hulls(level, on, dry) == 1, "a door that is open over the water makes it wet");
            dry.add(on.offset(4, 1, 2));
            assertTrue(helper, hulls(level, on, dry) == 1, "a doorway that is dry too makes it wet");
            dry.add(on.offset(4, 1, 3));
            assertTrue(helper, hulls(level, on, dry) == 0, "its skin parts it from a dry room built onto its door");
            body.getLast().setData(body.getLast().getData().withCover(null));
            dry.remove(on.offset(4, 1, 3));
            assertTrue(helper, hulls(level, on, dry) == 0, "a bay without covers has a skin");
        }).thenSucceed();
    }

    /** The same aboard a craft, however it is turned. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void aDryHullIsDryAboardToo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 60, 12));
        cabin(76, -4).build(level, on);
        List<AirframeBlockEntity> aboard = new ArrayList<>();
        helper.startSequence().thenIdle(LAID).thenExecute(() -> {
            ServerSubLevel craft = HullWorldGameTests.assemble(level, on, 9, aboard);
            craft.logicalPose().orientation().rotateY(0.6).rotateX(0.4);
            BlockPos first = aboard.getFirst().getBlockPos();
            Set<BlockPos> room = Hull.room(aboard.stream().map(f -> new Station(f.getBlockPos(), Look.of(f))).toList()).stream().filter(p -> level.getBlockState(p).isAir()).collect(Collectors.toSet());
            Skin skin = Skin.of(aboard);
            WaterOcclusionContainer<?> water = WaterOcclusionContainer.getContainer(level);
            var region = water.addRegion(BoundedBitVolume3i.fromBlocks(room));
            int strip = 0;
            for (double y = -0.9; y < 4; y += 0.21) {
                for (double z = -3; z < 4; z += 0.23) {
                    Vec3 p = Vec3.atLowerCornerOf(first).add(4.3, y, z);
                    if (skin.flats().stream().allMatch(f -> f.distance(new Vector3d(p.x, p.y, p.z)) > 0.02)) {
                        boolean in = skin.contains(p.x, p.y, p.z);
                        strip += in && !room.contains(BlockPos.containing(p)) ? 1 : 0;
                        assertTrue(helper, water.isOccluded(world(craft, p)) == in, "at " + p.subtract(Vec3.atLowerCornerOf(first)) + (in ? " in the hull it is wet" : " outside it is dry"));
                    }
                }
            }
            water.removeRegion(region);
            craft.markRemoved();
            assertTrue(helper, strip > 20, "only " + strip + " places between the cells and the skin");
        }).thenIdle(25).thenSucceed();
    }

    private static int hulls(ServerLevel level, BlockPos origin, Set<BlockPos> dry) {
        return DryHulls.of(level, origin, dry.stream().map(p -> p.subtract(origin)).collect(Collectors.toSet())).size();
    }

    /** By itself a cell weighs less than the water it takes the place of; and with Create: Atmospherics, which counts the air in a closed hull, a cabin with seven stones aboard floats, but not with a side and its bottom open. */
    @GameTest(template = FIELD, timeoutTicks = 1200, batch = "hull_afloat")
    public static void aClosedHullFloats(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState cell = AerospaceRegistry.CELL.get().defaultBlockState();
        double mass = PhysicsBlockPropertyHelper.getMass(level, BlockPos.ZERO, cell), volume = PhysicsBlockPropertyHelper.getVolume(cell);
        assertTrue(helper, 11 * mass < 10.5 * volume, "a cell of " + mass + " kpg and " + volume + " blocks sinks"); // Sable's gravity and lift
        if (!ModList.get().isLoaded("aeronauticswinds")) {
            helper.succeed();
            return;
        }
        HullWorldGameTests.becalm(level);
        int surface = 212;
        ServerSubLevel[] craft = {null, null};
        double[] high = new double[2];
        BlockPos[] on = {new BlockPos(208, surface + 6, 208), new BlockPos(208, surface + 6, 240)}, up = {null, null};
        for (int x = -2; x <= 3; x++) {
            for (int z = -2; z <= 4; z++) {
                level.setChunkForced((on[0].getX() >> 4) + x, (on[0].getZ() >> 4) + z, true);
            }
        }
        helper.startSequence().thenIdle(40).thenExecute(() -> {
            for (BlockPos o : on) {
                BlockPos.betweenClosed(o.offset(-6, -17, -7), o.offset(14, -7, 7)).forEach(p -> {
                    boolean rim = p.getX() == o.getX() - 6 || p.getX() == o.getX() + 14 || Math.abs(p.getZ() - o.getZ()) == 7 || p.getY() == o.getY() - 17;
                    level.setBlock(p, (rim ? Blocks.GLASS : Blocks.WATER).defaultBlockState(), 2 | 16);
                });
                List<AirframeBlockEntity> body = HullGameTests.BODIES.getFirst().build(level, o);
                BlockPos.betweenClosed(o.offset(1, 1, 0), o.offset(7, 1, 0)).forEach(p -> level.setBlock(p, Blocks.STONE.defaultBlockState(), 2));
                if (o == on[1]) {
                    paint(body, HullGameTests.with(Map.of(Place.BOTTOM, OPEN, Place.LOWER_LEFT, OPEN, Place.LEFT_LOW, OPEN, Place.LEFT, OPEN)));
                }
            }
        }).thenIdle(LAID).thenExecute(() -> {
            for (int k = 0; k < 2; k++) {
                List<AirframeBlockEntity> aboard = new ArrayList<>();
                craft[k] = HullWorldGameTests.assemble(level, on[k], 9, aboard);
                up[k] = aboard.getFirst().getBlockPos();
            }
        }).thenExecuteFor(600, () -> {
            for (int k = 0; k < 2; k++) {
                high[k] = world(craft[k], Vec3.atLowerCornerOf(up[k]).add(4.5, 0, 0.5)).y - surface;
            }
            if (helper.getTick() % 40 == 0) {
                log("of %.1f kpg, closed its row is %.2f over the water, open %.2f", craft[0].getMassTracker().getMass(), high[0], high[1]);
            }
        }).thenExecute(() -> {
            assertTrue(helper, high[0] > -1.5 && high[1] < -4, "closed its row is " + high[0] + " over the water, open " + high[1]);
            Stream.of(craft).forEach(ServerSubLevel::markRemoved);
            for (BlockPos o : on) {
                BlockPos.betweenClosed(o.offset(-6, -17, -7), o.offset(14, -7, 7)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16));
            }
        }).thenIdle(25).thenSucceed();
    }
}
