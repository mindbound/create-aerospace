package io.github.mindbound.createaerospace.gametest;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeBlock;
import io.github.mindbound.createaerospace.airframe.AirframeBlockEntity;
import io.github.mindbound.createaerospace.airframe.AirframeData;
import io.github.mindbound.createaerospace.airframe.AirframeData.End;
import io.github.mindbound.createaerospace.airframe.AirframeData.Part;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork;
import io.github.mindbound.createaerospace.airframe.AirframeNetwork.Paint;
import io.github.mindbound.createaerospace.airframe.AirframeRow;
import io.github.mindbound.createaerospace.airframe.Cover;
import io.github.mindbound.createaerospace.airframe.Cover.Panel;
import io.github.mindbound.createaerospace.airframe.Cover.Place;
import io.github.mindbound.createaerospace.airframe.Cover.Skin;
import io.github.mindbound.createaerospace.airframe.Look;
import io.github.mindbound.createaerospace.airframe.Outline;
import io.github.mindbound.createaerospace.airframe.Outline.Grip;
import io.github.mindbound.createaerospace.airframe.Sheet;
import io.github.mindbound.createaerospace.airframe.Skins;
import io.github.mindbound.createaerospace.gametest.WireGameTests.Clicker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.EAST;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.FIELD;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.LOOKED;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.SPACER;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.WEST;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.any;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.at;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.data;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.has;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.load;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.outline;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.pull;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.row;
import static io.github.mindbound.createaerospace.gametest.AirframeGameTests.set;
import static io.github.mindbound.createaerospace.gametest.WingDesignGameTests.assertTrue;

/** An airframe's cover: the skin it draws, its panels, what it costs and what a wrench in the off hand does to it. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AirframeCoverGameTests {

    private AirframeCoverGameTests() {}

    private static final Item COVER = AerospaceRegistry.AIRFRAME_COVER.get(), TOOL = AerospaceRegistry.RIGGING_TOOL.get();
    private static final Outline CABIN = new Outline(56, 56, 14, 10, -4);
    private static final int STRIPS = 14;

    // ---- which panel is where ------------------------------------------------------------------------------------------

    private static double wide(Outline o, int k) {
        double[] a = o.points(0).get(k), b = o.points(0).get((k + 1) % STRIPS);
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    private static Map<Place, Set<Integer>> panels(Outline a, Outline b) {
        Map<Place, Set<Integer>> all = new EnumMap<>(Place.class);
        for (int k = 0; k < STRIPS; k++) {
            if (Math.max(wide(a, k), wide(b, k)) > 1e-6) {
                all.computeIfAbsent(Cover.at(k, a, b), p -> new java.util.TreeSet<>()).add(k);
            }
        }
        return all;
    }

    /** Every strip of a skin belongs to one panel, the same one seen from either frame and in the mirror; what is too narrow to be hit goes with what is beside it. */
    @GameTest(template = "empty")
    public static void everyStripHasItsPanel(GameTestHelper helper) {
        record Case(String name, Outline a, Map<Place, Set<Integer>> panels) {}
        List<Case> cases = List.of(
                new Case("a cabin", CABIN, Map.of(Place.TOP, Set.of(2), Place.UPPER_LEFT, Set.of(0, 1), Place.UPPER_RIGHT, Set.of(3, 4), Place.RIGHT, Set.of(5), Place.RIGHT_LOW, Set.of(6),
                        Place.LOWER_RIGHT, Set.of(7, 8), Place.BOTTOM, Set.of(9), Place.LOWER_LEFT, Set.of(10, 11), Place.LEFT_LOW, Set.of(12), Place.LEFT, Set.of(13))),
                new Case("the row alone, its side under the sill", Outline.ROW, Map.of(Place.TOP, Set.of(0, 1, 2, 3, 4), Place.BOTTOM, Set.of(7, 8, 9, 10, 11), Place.LEFT_LOW, Set.of(12), Place.RIGHT_LOW, Set.of(6))),
                new Case("a box", new Outline(40, 40, 0, 0, -4), Map.of(Place.TOP, Set.of(2), Place.BOTTOM, Set.of(9), Place.LEFT, Set.of(13), Place.LEFT_LOW, Set.of(12), Place.RIGHT, Set.of(5), Place.RIGHT_LOW, Set.of(6))),
                new Case("a tube", new Outline(56, 56, 28, 28, -4), Map.of(Place.UPPER_LEFT, Set.of(1), Place.LEFT, Set.of(0), Place.LEFT_LOW, Set.of(11), Place.LOWER_LEFT, Set.of(10),
                        Place.UPPER_RIGHT, Set.of(3), Place.RIGHT, Set.of(4), Place.RIGHT_LOW, Set.of(7), Place.LOWER_RIGHT, Set.of(8))),
                new Case("a round belly, its side over the sill", new Outline(52, 52, 10, 26, -2), Map.of(Place.TOP, Set.of(2), Place.UPPER_LEFT, Set.of(0, 1), Place.UPPER_RIGHT, Set.of(3, 4), Place.LEFT, Set.of(13), Place.RIGHT, Set.of(5),
                        Place.LOWER_LEFT, Set.of(10, 11), Place.LOWER_RIGHT, Set.of(7, 8))),
                new Case("a round back on a flat bottom", new Outline(52, 28, 14, 7, -4), Map.of(Place.TOP, Set.of(2), Place.UPPER_LEFT, Set.of(1), Place.UPPER_RIGHT, Set.of(3), Place.LEFT, Set.of(0, 12), Place.RIGHT, Set.of(4, 6),
                        Place.BOTTOM, Set.of(7, 8, 9, 10, 11))));
        for (Case c : cases) {
            Map<Place, Set<Integer>> is = panels(c.a, c.a);
            for (Place p : Place.values()) {
                assertTrue(helper, c.panels.getOrDefault(p, Set.of()).equals(is.getOrDefault(p, Set.of())), c.name + ": " + p + " is " + is.get(p));
            }
        }
        Random r = new Random(3);
        for (int n = 0; n < 2000; n++) {
            Outline a = any(r, true), b = any(r, r.nextBoolean());
            for (int k = 0; k < STRIPS; k++) {
                Place p = Cover.at(k, a, b), q = Cover.at(Math.floorMod(4 - k, STRIPS), a, b);
                assertTrue(helper, p == Cover.at(k, b, a), a + " to " + b + ": strip " + k + " is " + p + " and, seen from there, " + Cover.at(k, b, a));
                assertTrue(helper, q == p.mirrored(), a + " to " + b + ": strip " + k + " is " + p + ", in the mirror " + q);
                assertTrue(helper, Cover.shown(p, a, b) == p, a + " to " + b + ": strip " + k + " is " + p + ", which shows as " + Cover.shown(p, a, b));
            }
            // a panel is at least half as wide as one is to be, but for what its hoops leave of it
            panels(a, b).forEach((p, strips) -> {
                double most = Math.max(strips.stream().mapToDouble(k -> wide(a, k)).sum(), strips.stream().mapToDouble(k -> wide(b, k)).sum());
                boolean corner = p.name().startsWith("UPPER") || p.name().startsWith("LOWER");
                assertTrue(helper, !corner || most * 16 > 3, a + " to " + b + ": " + p + " is " + most * 16 + " pixels wide");
            });
        }
        helper.succeed();
    }

    // ---- the skin -------------------------------------------------------------------------------------------------------

    /** A piece of skin in the level. {@code grid}: where its texture begins, and its two directions. */
    private record Drawn(Panel panel, boolean cap, List<Vec3> corners, Vec3 o, Vec3 u, Vec3 v) {
        Drawn moved(Function<Vec3, Vec3> to) {
            return new Drawn(panel, cap, corners.stream().map(to).toList(), o, u, v);
        }

        boolean looksLike(Drawn d) {
            return panel.equals(d.panel) && cap == d.cap && corners.size() == d.corners.size() && corners.stream().allMatch(p -> d.corners.stream().anyMatch(q -> p.distanceToSqr(q) < 1e-8));
        }
    }

    private static Vec3 turn(AeroPanelFrame.Axes a, Vector3d p) {
        return Vec3.atLowerCornerOf(a.u().getNormal()).scale(p.x).add(Vec3.atLowerCornerOf(a.facing().getNormal()).scale(p.y)).add(Vec3.atLowerCornerOf(a.v().getNormal()).scale(p.z));
    }

    private static List<Drawn> skin(AirframeBlockEntity f) {
        Look look = Look.of(f);
        List<Drawn> all = new ArrayList<>();
        if (f.getData().cover() instanceof Cover c) {
            Vec3 middle = Vec3.atCenterOf(f.getBlockPos());
            for (Skins.Piece p : Skins.of(look)) {
                Function<Vector3d, Vec3> place = q -> middle.add(turn(look.axes(), new Vector3d(q).sub(0, 0.5, 0)));
                all.add(new Drawn(c.side(p.one()).at(p.place()), p.strip() < 0, p.sheet().polygon().stream().map(q -> place.apply(p.sheet().at(q[0], q[1]))).toList(),
                        place.apply(p.sheet().o()), turn(look.axes(), p.sheet().eu()), turn(look.axes(), p.sheet().ev())));
            }
        }
        return all;
    }

    private static List<Drawn> skin(List<AirframeBlockEntity> body) {
        return body.stream().flatMap(f -> skin(f).stream()).toList();
    }

    private static boolean looksLike(List<Drawn> a, List<Drawn> b) {
        return a.size() == b.size() && a.stream().allMatch(p -> b.stream().anyMatch(p::looksLike));
    }

    private static final List<BlockState> WAYS = List.of(EAST, WEST, frame(Direction.UP, Direction.EAST, true), frame(Direction.UP, Direction.WEST, true));

    /** Whichever way two frames stand, the halves of their bay make one skin: closed, on one texture, upright and never mirrored seen from outside, each panel beside itself. */
    @GameTest(template = FIELD)
    public static void theHalvesOfABayMakeOneSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 8));
        row(level, on, 6, 0, 5);
        Random r = new Random(11);
        ServerPlayer painter = null;
        for (int n = 0; n < 160; n++) {
            painter = n % 40 == 0 ? painter(helper, on, Items.EMERALD_BLOCK) : painter; // so many clicks one player may make at once
            level.setBlock(on, WAYS.get(n % 4), 3);
            level.setBlock(on.east(5), WAYS.get(n / 4 % 4), 3);
            AirframeBlockEntity a = at(level, on), b = at(level, on.east(5));
            a.setData(new AirframeData(any(r, true), true, new End(r.nextInt(49), any(r, false)), new End(r.nextInt(49), any(r, false)), marked(r), null));
            b.setData(set(any(r, true)));
            Clicker player = new Clicker(level, on.south(3));
            player.holds(COVER, 1).click(on.east(5), Direction.UP, Vec3.atCenterOf(on.east(5)), false);
            String what = n + ": " + a.getData() + ", " + b.getData();
            assertTrue(helper, player.left() == 0 && b.getData().cover() != null, what + ": not covered");
            Vec3 axis = Vec3.atCenterOf(on);
            for (Drawn d : skin(List.of(a, b))) {
                Vec3 middle = d.corners.stream().reduce(Vec3.ZERO, Vec3::add).scale(1.0 / d.corners.size()), out = d.u.cross(d.v);
                assertTrue(helper, Math.abs(d.u.length() - 1) < 1e-9 && Math.abs(d.v.length() - 1) < 1e-9 && Math.abs(d.u.dot(d.v)) < 1e-9, what + ": stretched");
                if (d.cap) {
                    assertTrue(helper, out.dot(new Vec3(middle.x - axis.x - 2.5, 0, 0)) > 0.99 && d.v.y > 0.99, what + ": a cap's texture is mirrored or not upright");
                    continue;
                }
                assertTrue(helper, Math.abs(d.v.y) < 1e-9 || d.v.y > 0, what + ": a side's texture hangs upside down");
                assertTrue(helper, out.z * (middle.z - axis.z) > -1e-9, what + ": a strip is inside out"); // a body is the same to the left and right of its row
            }
            // the two halves of a side lie on one texture
            List<Skins.Piece> pieces = Skins.of(Look.of(a));
            for (Skins.Piece p : pieces) {
                for (Skins.Piece q : pieces) {
                    if (p.one() == q.one() && (p.strip() == 5 && q.strip() == 6 || p.strip() == 12 && q.strip() == 13)) {
                        Vector3d by = new Vector3d(q.sheet().o()).sub(p.sheet().o());
                        assertTrue(helper, p.sheet().eu().distance(q.sheet().eu()) < 1e-9 && p.sheet().ev().distance(q.sheet().ev()) < 1e-9 && isWhole(by.dot(p.sheet().eu())) && isWhole(by.dot(p.sheet().ev())), what + ": a side's texture jumps at the sill");
                    }
                }
            }
            // a click changes the panel that is drawn there, on both halves
            Skins.Piece hit = pieces.get(r.nextInt(pieces.size()));
            boolean bay = AirframeRow.across(a, hit.one()) != null;
            assertTrue(helper, AirframeNetwork.handle(painter, paint(a, hit.one(), hit.place(), false)) == (bay ? 2 : 1) && panel(a, hit.one(), hit.place()).equals(new Panel(Blocks.EMERALD_BLOCK, false)), what + ": " + hit.place() + " isn't painted");
            List<Drawn> mine = skin(a).stream().filter(d -> !d.cap && d.corners.stream().allMatch(p -> p.x > axis.x - 0.52)).toList();
            List<Drawn> theirs = skin(b).stream().filter(d -> !d.cap && d.corners.stream().allMatch(p -> p.x < axis.x + 5.52)).toList();
            assertTrue(helper, mine.size() == theirs.size() && mine.size() >= 4, what + ": " + mine.size() + " strips and " + theirs.size());
            for (Drawn d : mine) {
                // the one beside it shares two corners at the middle of the bay
                List<Vec3> edge = d.corners.stream().filter(p -> Math.abs(p.x - axis.x - 2.5) < 0.02).toList();
                Drawn e = theirs.stream().filter(q -> edge.stream().allMatch(p -> q.corners.stream().anyMatch(s -> s.distanceToSqr(p) < 1e-8))).findFirst().orElse(null);
                assertTrue(helper, edge.size() == 2 && e != null, what + ": a strip ends nowhere at " + edge);
                assertTrue(helper, e.panel.equals(d.panel), what + ": " + d.panel + " goes on as " + e.panel);
                Vec3 by = e.o.subtract(d.o);
                assertTrue(helper, e.u.distanceToSqr(d.u) < 1e-9 && e.v.distanceToSqr(d.v) < 1e-9 && isWhole(by.dot(d.u)) && isWhole(by.dot(d.v)), what + ": the texture jumps by " + by.dot(d.u) + ", " + by.dot(d.v));
            }
        }
        helper.succeed();
    }

    private static boolean isWhole(double d) {
        return Math.abs(d - Math.rint(d)) < 1e-6;
    }

    private static final List<Block> MATERIALS = List.of(Blocks.STONE, Blocks.GLASS, Blocks.OAK_PLANKS, Blocks.RED_WOOL, Blocks.GRASS_BLOCK, Blocks.BRICKS, Blocks.OAK_LOG, Blocks.IRON_BLOCK, Blocks.BLUE_STAINED_GLASS);

    private static Cover marked(Random r) {
        return new Cover(anySkin(r), anySkin(r));
    }

    private static Skin anySkin(Random r) {
        return new Skin(Stream.of(Place.values()).map(p -> new Panel(r.nextInt(4) == 0 ? null : MATERIALS.get(r.nextInt(MATERIALS.size())), r.nextInt(3) == 0)).toList());
    }

    /** Seen from outside no strip is inside out: a ray from far outside to the body's axis meets each side's first piece from the front. */
    @GameTest(template = FIELD)
    public static void theSkinIsMetFromOutside(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 8));
        row(level, on, 6, 0, 5);
        for (BlockState way : WAYS) {
            level.setBlock(on, way, 3);
            AirframeBlockEntity f = at(level, on);
            f.setData(new AirframeData(CABIN, true, new End(20, CABIN.half()), new End(20, CABIN.half()), Cover.CANVAS, null));
            at(level, on.east(5)).setData(new AirframeData(new Outline(80, 70, 20, 10, -8), true, null, null, Cover.CANVAS, null));
            Look look = Look.of(f);
            for (int k = 0; k < 64; k++) {
                double angle = Math.PI * 2 * k / 64 + 0.01, middle = 1.5;
                for (double z : new double[] {-0.9, 0.4, 1.3}) {
                    Vector3d eye = new Vector3d(9 * Math.cos(angle), middle + 9 * Math.sin(angle), z), dir = new Vector3d(-Math.cos(angle), -Math.sin(angle), 0);
                    int from = 0, behind = 0;
                    for (Skins.Piece p : Skins.of(look)) {
                        double t = p.sheet().meet(eye, dir);
                        if (Double.isNaN(t) || p.strip() < 0) {
                            continue;
                        }
                        Vector3d out = new Vector3d(p.sheet().eu()).cross(p.sheet().ev()).mul(Skins.isMirrored(look) ? -1 : 1);
                        assertTrue(helper, out.dot(dir) < 0 == t < 9, way + ": strip " + p.strip() + " at " + t + " is inside out");
                        from += t < 9 ? 1 : 0;
                        behind += t > 9 ? 1 : 0;
                    }
                    assertTrue(helper, from == 1 && behind == 1, way + ": from " + Math.toDegrees(angle) + " degrees at " + z + " a ray meets " + from + " and " + behind);
                }
            }
            // the caps, and past them
            int caps = 0;
            for (Skins.Piece p : Skins.of(look)) {
                caps += p.strip() < 0 && p.sheet().meet(new Vector3d(0, 1, -9), new Vector3d(0, 0, 1)) > 0 ? 1 : 0;
                assertTrue(helper, Double.isNaN(p.sheet().meet(new Vector3d(0, 40, 0), new Vector3d(0, 1, 0))), way + ": met behind the eye");
            }
            assertTrue(helper, caps == 1, way + ": " + caps + " caps");
        }
        helper.succeed();
    }

    /** The skin lies just outside its outline, the caps just outside the hoops and ends; two caps close a lone frame's hoop from both sides. */
    @GameTest(template = FIELD)
    public static void theSkinLiesJustOutside(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 8));
        AirframeBlockEntity f = row(level, on, 6, 0, 5).getFirst(), lone = row(level, on.south(4), 1, 0).getFirst();
        Outline box = new Outline(40, 40, 0, 0, -4), tip = new Outline(12, 16, 0, 0, 4);
        f.setData(new AirframeData(box, true, new End(20, tip), new End(20, tip), Cover.CANVAS, null));
        at(level, on.east(5)).setData(new AirframeData(box, true, null, null, Cover.CANVAS, null));
        lone.setData(new AirframeData(box, true, null, null, Cover.CANVAS, null));
        double off = Skins.OFF, plane = Look.of(f).plane();
        int seen = 0;
        for (Skins.Piece p : Skins.of(Look.of(f))) {
            boolean end = AirframeRow.across(f, p.one()) == null;
            List<Vector3d> at = p.sheet().polygon().stream().map(q -> p.sheet().at(q[0], q[1])).toList();
            if (p.place() == Place.CAP) {
                double z = plane + Math.signum(plane) * (20 / 16.0 + off);
                assertTrue(helper, at.size() == 14 && at.stream().allMatch(q -> Math.abs(q.z - z) < 1e-9 && Math.abs(Math.abs(q.x) - (6 / 16.0 + off)) < 1e-9
                        && (Math.abs(q.y - (4 / 16.0 - off)) < 1e-9 || Math.abs(q.y - (20 / 16.0 + off)) < 1e-9 || Math.abs(q.y - 17 / 16.0) < 1e-9)), "the end's cap is at " + at);
                seen++;
            } else if (!end && (p.place() == Place.LEFT || p.place() == Place.BOTTOM)) {
                assertTrue(helper, at.stream().allMatch(q -> p.place() == Place.LEFT ? Math.abs(q.x + 20 / 16.0 + off) < 1e-9 : Math.abs(q.y + 4 / 16.0 + off) < 1e-9), p.place() + " is at " + at);
                seen++;
            }
        }
        assertTrue(helper, seen == 3, seen + " pieces looked at");
        List<Double> caps = Skins.of(Look.of(lone)).stream().map(p -> p.sheet().o().z).sorted().toList();
        assertTrue(helper, caps.size() == 2 && Math.abs(caps.get(1) - caps.get(0) - Skins.HOOP - 2 * off) < 1e-9 && Math.abs(caps.get(1) + caps.get(0)) < 1e-9, "a lone frame's caps are at " + caps);
        Look in = HullRulesGameTests.stations(Map.of(0, HullGameTests.data(HullGameTests.round(1), null, null, 24), 4, HullGameTests.data(HullGameTests.round(1), null, null)), true).getFirst().look(); // its hoop pulled into the body
        List<Double> cap = Skins.of(in).stream().filter(p -> p.place() == Place.CAP).map(p -> p.sheet().o().z).toList();
        assertTrue(helper, cap.size() == 1 && in.plane() * in.outward() < 0 && Math.abs(cap.getFirst() - in.plane() - in.outward() * off) < 1e-9, "the cap of a hoop at " + in.plane() + " is at " + cap);
        helper.succeed();
    }

    /** What is drawn is cut into tiles that cover it once, with no part of the texture but its middle where the edge is left out. */
    @GameTest(template = "empty")
    public static void tilesCoverASheetOnce(GameTestHelper helper) {
        Random r = new Random(8);
        for (int n = 0; n < 500; n++) {
            double shift = r.nextDouble();
            Sheet sheet = Sheet.of(new Vector3d(shift, -shift, 0), new Vector3d(1, 0, 0), new Vector3d(0, 1, 0), any(r, false).points(0).stream().map(p -> new Vector3d(p[0], p[1], 0)).toList());
            for (double edge : new double[] {0, 1 / 16.0}) {
                List<Sheet.Tile> tiles = sheet.tiles(edge);
                assertTrue(helper, Math.abs(tiles.stream().mapToDouble(q -> area(q.polygon())).sum() - area(sheet.polygon())) < 1e-6, "tiles of " + sheet.polygon().size() + " corners, edge " + edge);
                for (Sheet.Tile q : tiles) {
                    assertTrue(helper, q.polygon().stream().allMatch(p -> p[0] > q.u() + edge - 1e-6 && p[0] < q.u() + 1 - edge + 1e-6 && p[1] > q.v() + edge - 1e-6 && p[1] < q.v() + 1 - edge + 1e-6), "a tile sticks out of its texture");
                }
            }
        }
        helper.succeed();
    }

    private static double area(List<double[]> p) {
        double sum = 0;
        for (int k = 0; k < p.size(); k++) {
            double[] a = p.get(k), b = p.get((k + 1) % p.size());
            sum += (a[0] * b[1] - b[0] * a[1]) / 2;
        }
        return Math.abs(sum);
    }

    // ---- put on, taken off ---------------------------------------------------------------------------------------------

    private static boolean isCovered(AirframeBlockEntity f) {
        return f.getData().cover() != null;
    }

    /** One cover a frame, the nearest first, on a whole body with one click if there are enough. */
    @GameTest(template = FIELD)
    public static void coversGoOnTheWholeBody(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        List<AirframeBlockEntity> f = row(level, on, 17, 0, 4, 8, 12, 16);
        AirframeBlockEntity other = row(level, on.south(4), 1, 0).getFirst();
        Clicker player = new Clicker(level, on.south(2));
        Function<List<AirframeBlockEntity>, List<Boolean>> covered = l -> l.stream().map(AirframeCoverGameTests::isCovered).toList();
        double size = level.getWorldBorder().getSize();
        level.getWorldBorder().setSize(1);
        String told = player.holds(COVER, 9).click(on.east(9), Direction.UP, Vec3.atCenterOf(on.east(9)), false);
        level.getWorldBorder().setSize(size);
        assertTrue(helper, player.left() == 9 && f.stream().noneMatch(AirframeCoverGameTests::isCovered), "where one may not build: " + covered.apply(f) + ", " + told);
        told = player.holds(COVER, 9).click(on.east(9), Direction.UP, Vec3.atCenterOf(on.east(9)), true);
        assertTrue(helper, player.left() == 8 && covered.apply(f).equals(List.of(false, false, true, false, false)) && told.endsWith("cover.more") && player.with[0].equals(4), "sneaking: " + covered.apply(f) + ", " + told);
        told = player.holds(COVER, 2).click(on.east(9), Direction.UP, Vec3.atCenterOf(on.east(9)), false);
        assertTrue(helper, player.left() == 0 && covered.apply(f).equals(List.of(false, true, true, true, false)) && told.endsWith("cover.more") && player.with[0].equals(2), "two covers: " + covered.apply(f) + ", " + told);
        told = player.holds(COVER, 9).click(on, Direction.UP, Vec3.atCenterOf(on), false);
        assertTrue(helper, player.left() == 7 && f.stream().allMatch(AirframeCoverGameTests::isCovered) && told.endsWith("cover.done.solid"), "all: " + covered.apply(f) + ", " + told);
        assertTrue(helper, f.stream().allMatch(g -> g.getData().cover().equals(Cover.CANVAS)) && !isCovered(other), "not plain canvas");
        told = player.click(on, Direction.UP, Vec3.atCenterOf(on), false);
        assertTrue(helper, player.left() == 7 && told.endsWith("cover.already"), "again: " + told);
        level.setBlock(on.south(7), SPACER, 3);
        told = player.click(on.south(7), Direction.UP, Vec3.atCenterOf(on.south(7)), false);
        assertTrue(helper, player.left() == 7 && told.endsWith("cover.none"), "on a spacer alone: " + told);
        level.setBlock(on.south(7), Blocks.STONE.defaultBlockState(), 3);
        told = player.click(on.south(7), Direction.UP, Vec3.atCenterOf(on.south(7)), false);
        assertTrue(helper, player.left() == 7 && told.endsWith("cover.where"), "on a stone: " + told);
        player.setGameMode(GameType.CREATIVE);
        player.holds(COVER, 1).click(on.south(4), Direction.UP, Vec3.atCenterOf(on.south(4)), false);
        assertTrue(helper, player.left() == 1 && isCovered(other), "in creative it costs something");
        f.forEach(g -> g.setData(g.getData().withCover(null)));
        player.click(on, Direction.UP, Vec3.atCenterOf(on), false);
        assertTrue(helper, player.left() == 1 && f.stream().allMatch(AirframeCoverGameTests::isCovered), "in creative one cover is for " + covered.apply(f));
        CompoundTag newer = data(other);
        newer.putInt("Version", 9);
        load(level, other, newer);
        player.setGameMode(GameType.SURVIVAL);
        told = player.click(on.south(4), Direction.UP, Vec3.atCenterOf(on.south(4)), false);
        assertTrue(helper, player.left() == 1 && told.endsWith("cover.already") && data(other).equals(newer), "a newer Aerospace's frame is covered: " + told);
        helper.succeed();
    }

    /** A new cover goes on with what is across its bays, left and right as they are; where nothing is, with its own other side, closed. */
    @GameTest(template = FIELD)
    public static void aNewCoverGoesOnWithTheSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        Random r = new Random(2);
        for (BlockState way : WAYS) {
            row(level, on, 9, 0, 8);
            Cover left = marked(r), right = marked(r);
            at(level, on).setData(new AirframeData(CABIN, true, null, null, left, null));
            at(level, on.east(8)).setData(new AirframeData(CABIN, true, null, null, right, null));
            level.setBlock(on.east(4), way, 3);
            level.setBlock(on.east(12), way, 3);
            for (int k = 9; k < 12; k++) {
                level.setBlock(on.east(k), SPACER, 3);
            }
            for (int k : new int[] {4, 12}) {
                at(level, on.east(k)).setData(set(CABIN));
            }
            Clicker player = new Clicker(level, on.south(2));
            player.holds(COVER, 2).click(on.east(6), Direction.UP, Vec3.atCenterOf(on.east(6)), false);
            assertTrue(helper, player.left() == 0, way + ": " + player.left() + " covers left");
            for (int k : new int[] {0, 4, 8}) {
                AirframeBlockEntity a = at(level, on.east(k));
                AirframeRow.Across x = AirframeRow.across(a, AeroPanelFrame.axes(a.getBlockState()).v() == Direction.EAST);
                Look look = Look.of(a), there = Look.of(x.frame());
                for (Place p : Place.values()) {
                    Place q = look.axes().u() == there.axes().u() ? p : p.mirrored();
                    boolean one = AeroPanelFrame.axes(a.getBlockState()).v() == Direction.EAST;
                    assertTrue(helper, a.getData().cover().side(one).at(p).equals(x.frame().getData().cover().side(x.one()).at(q)) && x.mirrored() == (look.axes().u() != there.axes().u()), way + ": after " + k + " " + p + " doesn't go on");
                }
            }
            AirframeBlockEntity last = at(level, on.east(12));
            boolean one = AeroPanelFrame.axes(way).v() == Direction.EAST;
            for (Place p : Place.values()) {
                Panel in = last.getData().cover().side(!one).at(p), out = last.getData().cover().side(one).at(p);
                assertTrue(helper, out.material() == in.material() && !out.open(), way + ": the end's " + p + " is " + out + ", the bay's " + in);
            }
        }
        helper.succeed();
    }

    private static int dropped(ServerLevel level, BlockPos near, Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(near).inflate(3)).stream().filter(e -> e.getItem().is(item)).mapToInt(e -> e.getItem().getCount()).sum();
    }

    /** However a covered frame goes, its cover comes back once: off by the wrench, broken, changed for a spacer; printed it is asked for. */
    @GameTest(template = FIELD)
    public static void aCoverComesBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        List<AirframeBlockEntity> f = row(level, on, 9, 0, 4, 8);
        for (AirframeBlockEntity g : f) {
            g.setData(new AirframeData(CABIN, true, null, null, Cover.CANVAS, null));
        }
        Clicker player = new Clicker(level, on.south(2));
        player.holds(AllItems.WRENCH.get(), 1);
        AirframeBlockEntity middle = f.get(1);
        player.click(middle.getBlockPos(), Direction.UP, Vec3.atCenterOf(middle.getBlockPos()), false);
        assertTrue(helper, isCovered(middle) && has(player, COVER) == 0, "a click without sneaking takes it off");
        player.click(middle.getBlockPos(), Direction.UP, Vec3.atCenterOf(middle.getBlockPos()), true);
        assertTrue(helper, middle.getData().equals(set(CABIN)) && has(player, COVER) == 1 && at(level, middle.getBlockPos()) == middle, "sneaking with a wrench: " + middle.getData() + ", " + has(player, COVER));
        player.click(middle.getBlockPos(), Direction.UP, Vec3.atCenterOf(middle.getBlockPos()), true);
        assertTrue(helper, at(level, middle.getBlockPos()) == null && has(player, COVER) == 1 && has(player, AerospaceRegistry.AIRFRAME_ITEM.get()) == 1, "a bare one isn't picked up");
        ItemRequirement asks = f.getFirst().getRequiredItems(EAST);
        assertTrue(helper, asks.getRequiredItems().size() == 1 && asks.getRequiredItems().getFirst().stack.is(COVER) && asks.getRequiredItems().getFirst().usage == ItemRequirement.ItemUseType.CONSUME, "printed it asks for " + asks.getRequiredItems());
        // changed for a spacer
        player.getInventory().clearContent();
        BlockPos last = f.getLast().getBlockPos();
        player.holds(AerospaceRegistry.AIRFRAME_SPACER_ITEM.get(), 2).click(last, Direction.UP, Vec3.atCenterOf(last), true);
        BlockPos first = f.getFirst().getBlockPos();
        helper.startSequence().thenIdle(2).thenExecute(() -> {
            assertTrue(helper, level.getBlockState(last).equals(SPACER) && has(player, COVER) == 1 && has(player, AerospaceRegistry.AIRFRAME_ITEM.get()) == 1, "changed for a spacer: " + has(player, COVER) + " covers, " + has(player, AerospaceRegistry.AIRFRAME_ITEM.get()) + " frames");
            // the wrench picks up a covered one's cover also where nothing else is held: broken by hand it falls with it
            level.destroyBlock(first, true);
            assertTrue(helper, dropped(level, first, COVER) == 1 && dropped(level, first, AerospaceRegistry.AIRFRAME_ITEM.get()) == 1, "broken: " + dropped(level, first, COVER));
            // one of a newer Aerospace too
            level.setBlock(first, EAST, 3);
            at(level, first).setData(new AirframeData(CABIN, true, null, null, Cover.CANVAS, null));
            CompoundTag newer = data(at(level, first));
            newer.putInt("Version", 9);
            load(level, at(level, first), newer);
            assertTrue(helper, !at(level, first).getRequiredItems(EAST).isEmpty(), "a newer Aerospace's cover is printed for nothing");
            level.destroyBlock(first, true);
            assertTrue(helper, dropped(level, first, COVER) == 2, "a newer Aerospace's cover is lost");
            // in creative nothing comes back, nor from a bare one
            level.setBlock(first, EAST, 3);
            at(level, first).setData(new AirframeData(CABIN, true, null, null, Cover.CANVAS, null));
            player.getInventory().clearContent();
            player.setGameMode(GameType.CREATIVE);
            player.holds(AllItems.WRENCH.get(), 1).click(first, Direction.UP, Vec3.atCenterOf(first), true);
            assertTrue(helper, !isCovered(at(level, first)) && has(player, COVER) == 0, "in creative a cover comes back");
            assertTrue(helper, at(level, first).getRequiredItems(EAST).isEmpty(), "a bare one asks for something");
            // blown up: the cover goes the way of the frame
            for (int n = 0; n < 40; n++) {
                BlockPos p = on.offset(n % 8, 5, 4 + n / 8);
                level.setBlock(p, EAST, 2);
                at(level, p).setData(new AirframeData(CABIN, true, null, null, Cover.CANVAS, null));
            }
            level.explode(null, on.getX() + 4, on.getY() + 7.5, on.getZ() + 6, 4, Level.ExplosionInteraction.BLOCK);
            long gone = BlockPos.betweenClosedStream(on.offset(0, 5, 4), on.offset(7, 5, 8)).filter(p -> level.getBlockState(p).isAir()).count();
            int covers = level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(16)).stream().filter(e -> e.getItem().is(COVER)).mapToInt(e -> e.getItem().getCount()).sum() - 2;
            int frames = level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(16)).stream().filter(e -> e.getItem().is(AerospaceRegistry.AIRFRAME_ITEM.get())).mapToInt(e -> e.getItem().getCount()).sum() - 2;
            assertTrue(helper, covers == frames && frames > 0 && frames < gone, "blown up: " + gone + ", " + frames + " frames and " + covers + " covers");
            level.getEntitiesOfClass(ItemEntity.class, new AABB(on).inflate(16)).forEach(ItemEntity::discard);
        }).thenSucceed();
    }

    // ---- painted -------------------------------------------------------------------------------------------------------

    private static ServerPlayer painter(GameTestHelper helper, BlockPos near, Item with) {
        ServerPlayer player = AeroPanelNetworkGameTests.playerWithTool(helper, BlockPos.ZERO);
        player.moveTo(near.getX() + 0.5, near.getY(), near.getZ() - 1.5, 0, 30);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(TOOL));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(with));
        return player;
    }

    private static Paint paint(AirframeBlockEntity f, boolean one, Place place, boolean all) {
        return new Paint(f.getBlockPos(), AeroPanelNetwork.frameOf(f.getBlockState()), one, (byte) place.ordinal(), all, false);
    }

    private static Paint open(AirframeBlockEntity f, boolean one, Place place, boolean all) {
        return new Paint(f.getBlockPos(), AeroPanelNetwork.frameOf(f.getBlockState()), one, (byte) place.ordinal(), all, true);
    }

    private static Panel panel(AirframeBlockEntity f, boolean one, Place p) {
        return f.getData().cover().side(one).at(p);
    }

    private static List<AirframeBlockEntity> covered(ServerLevel level, BlockPos on, Outline hoop) {
        List<AirframeBlockEntity> f = row(level, on, 13, 0, 4, 8, 12);
        f.forEach(g -> g.setData(new AirframeData(hoop, true, null, null, Cover.CANVAS, null)));
        return f;
    }

    /** A click is one panel's, on both halves of its bay; sneaking it is every panel that looks the same, or that one in every bay. */
    @GameTest(template = FIELD)
    public static void panelsArePaintedAndOpened(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        List<AirframeBlockEntity> f = covered(level, on, CABIN);
        level.setBlock(on.east(8), WEST, 3); // sees left and right the other way round
        AirframeBlockEntity a = f.get(0), b = f.get(1), c = at(level, on.east(8)), d = f.get(3);
        c.setData(new AirframeData(CABIN, true, null, null, Cover.CANVAS, null));
        Panel canvas = new Panel(null, false), open = new Panel(null, true), glass = new Panel(Blocks.GLASS, false);
        ServerPlayer hand = painter(helper, on.east(4), Items.AIR), glazier = painter(helper, on.east(4), Items.GLASS), painter = painter(helper, on.east(4), Items.RED_WOOL), draper = painter(helper, on.east(4), COVER);
        assertTrue(helper, AirframeNetwork.handle(hand, open(b, true, Place.RIGHT, false)) == 2 && panel(b, true, Place.RIGHT).equals(open) && panel(c, true, Place.LEFT).equals(open), "opened: " + b.getData() + ", " + c.getData());
        assertTrue(helper, panel(b, true, Place.LEFT).equals(canvas) && panel(b, false, Place.RIGHT).equals(canvas) && panel(c, false, Place.LEFT).equals(canvas), "more than that is open");
        assertTrue(helper, AirframeNetwork.handle(hand, open(c, true, Place.LEFT, false)) == 2 && b.getData().cover().equals(Cover.CANVAS) && c.getData().cover().equals(Cover.CANVAS), "closed from the other half: " + b.getData());
        // in every bay, not at the ends
        assertTrue(helper, AirframeNetwork.handle(hand, open(b, true, Place.RIGHT, true)) == 4, "in every bay");
        for (AirframeBlockEntity g : List.of(a, b, c, d)) {
            for (boolean one : new boolean[] {true, false}) {
                boolean bay = AirframeRow.across(g, one) != null;
                Place there = g == c ? Place.LEFT : Place.RIGHT;
                for (Place p : Place.values()) {
                    assertTrue(helper, panel(g, one, p).equals(bay && p == there ? open : canvas), g.getBlockPos().subtract(on).getX() + ", " + one + ": " + p + " is " + panel(g, one, p));
                }
            }
        }
        // a block closes the panel it is used on
        assertTrue(helper, AirframeNetwork.handle(glazier, paint(b, true, Place.RIGHT, false)) == 2 && panel(b, true, Place.RIGHT).equals(glass) && panel(c, true, Place.LEFT).equals(glass), "glazed: " + panel(b, true, Place.RIGHT));
        assertTrue(helper, glazier.getMainHandItem().getCount() == 1, "the glass is used up");
        // of every one that is made of the same, open ones stay open
        assertTrue(helper, AirframeNetwork.handle(painter, paint(b, true, Place.TOP, true)) == 4, "painted all");
        for (AirframeBlockEntity g : List.of(a, b, c, d)) {
            for (boolean one : new boolean[] {true, false}) {
                for (Place p : Place.values()) {
                    Panel is = panel(g, one, p);
                    assertTrue(helper, is.equals(glass) || is.material() == Blocks.RED_WOOL, p + " is " + is);
                }
            }
        }
        assertTrue(helper, panel(a, true, Place.RIGHT).open() && panel(b, true, Place.RIGHT).equals(glass) && !panel(a, true, Place.LEFT).open(), "openings: " + a.getData());
        assertTrue(helper, AirframeNetwork.handle(glazier, paint(a, true, Place.RIGHT, true)) == 4 && panel(a, true, Place.RIGHT).equals(glass) && panel(b, false, Place.RIGHT).equals(glass)
                && panel(d, false, Place.RIGHT).equals(new Panel(Blocks.GLASS, true)) && panel(a, true, Place.LEFT).equals(glass), "all glazed at an open one: " + a.getData() + ", " + d.getData());
        assertTrue(helper, AirframeNetwork.handle(draper, paint(a, true, Place.TOP, false)) == 2 && panel(a, true, Place.TOP).equals(canvas) && panel(b, false, Place.TOP).equals(canvas), "canvas again: " + panel(a, true, Place.TOP));
        // with the tool in the main hand the same from the other one, and what it holds doesn't matter to what opens
        ServerPlayer other = painter(helper, on.east(4), TOOL);
        other.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.GLASS));
        assertTrue(helper, AirframeNetwork.handle(other, paint(a, true, Place.TOP, false)) == 2 && panel(a, true, Place.TOP).equals(glass) && AirframeNetwork.handle(other, open(a, true, Place.TOP, false)) == 2 && panel(a, true, Place.TOP).equals(new Panel(Blocks.GLASS, true)), "from the other hand: " + panel(a, true, Place.TOP));
        // an end is one frame's; sneaking opens no more than that
        assertTrue(helper, AirframeNetwork.handle(hand, open(a, false, Place.CAP, true)) == 1 && panel(a, false, Place.CAP).open() && !panel(d, true, Place.CAP).open() && !panel(a, true, Place.CAP).open(), "a cap: " + a.getData());
        // what doesn't show by itself goes along with what does
        a.setData(new AirframeData(Outline.ROW, true, null, null, Cover.CANVAS, null));
        b.setData(new AirframeData(Outline.ROW, true, null, null, Cover.CANVAS, null));
        AirframeNetwork.handle(painter, paint(a, true, Place.TOP, false));
        AirframeNetwork.handle(glazier, paint(a, true, Place.LEFT_LOW, false));
        for (Place p : Place.values()) {
            Block wants = List.of(Place.TOP, Place.UPPER_LEFT, Place.UPPER_RIGHT).contains(p) ? Blocks.RED_WOOL : List.of(Place.LEFT, Place.LEFT_LOW).contains(p) ? Blocks.GLASS : null;
            assertTrue(helper, panel(a, true, p).material() == wants && panel(b, false, p).material() == wants, "on a narrow body " + p + " is " + panel(a, true, p));
        }
        helper.succeed();
    }

    /** The server takes the block from the hand itself, and wants the tool in either, reach, a covered frame that stands as the client saw it, and leave to build. */
    @GameTest(template = FIELD)
    public static void paintIsChecked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        List<AirframeBlockEntity> f = covered(level, on, CABIN);
        AirframeBlockEntity a = f.getFirst();
        List<AirframeData> was = f.stream().map(AirframeBlockEntity::getData).toList();
        Paint good = paint(a, true, Place.TOP, false);
        ServerPlayer player = painter(helper, on, Items.AIR);
        for (Paint p : List.of(new Paint(good.pos(), (byte) (good.turn() ^ 1), true, good.place(), false, true), new Paint(good.pos(), good.turn(), true, (byte) 11, false, true), new Paint(good.pos(), good.turn(), true, (byte) -1, false, true),
                new Paint(on.east(), good.turn(), true, good.place(), false, true), new Paint(on.offset(1000000, 0, 0), good.turn(), true, good.place(), false, true))) {
            assertTrue(helper, AirframeNetwork.handle(player, p) == -1, "believed: " + p);
        }
        for (Item bad : List.of(Items.AIR, TOOL, Items.GLASS_PANE, Items.OAK_SLAB, Items.CHEST, Items.TORCH, Items.STICK, Items.OAK_DOOR)) {
            assertTrue(helper, AirframeNetwork.handle(painter(helper, on, bad), good) == -1, "painted with " + bad);
        }
        ServerPlayer without = painter(helper, on, Items.GLASS), far = painter(helper, on.north(14), Items.GLASS), adventurer = painter(helper, on, Items.GLASS);
        without.setItemInHand(InteractionHand.OFF_HAND, AllItems.WRENCH.asStack());
        adventurer.setGameMode(GameType.ADVENTURE);
        assertTrue(helper, AirframeNetwork.handle(without, good) == -1 && AirframeNetwork.handle(far, good) == -1 && AirframeNetwork.handle(adventurer, good) == -1, "with a wrench, from afar or as an adventurer");
        double size = level.getWorldBorder().getSize();
        level.getWorldBorder().setSize(1);
        int outside = AirframeNetwork.handle(painter(helper, on, Items.GLASS), good);
        level.getWorldBorder().setSize(size);
        assertTrue(helper, outside == 0 && f.stream().map(AirframeBlockEntity::getData).toList().equals(was), "changed by what was refused");
        CompoundTag newer = data(f.get(1));
        newer.putInt("Version", 9);
        load(level, f.get(1), newer);
        assertTrue(helper, AirframeNetwork.handle(painter(helper, on, Items.GLASS), paint(a, true, Place.TOP, true)) >= 1 && data(f.get(1)).equals(newer), "a newer Aerospace's frame is painted");
        assertTrue(helper, AirframeNetwork.handle(painter(helper, on.east(4), Items.GLASS), paint(f.get(1), true, Place.TOP, false)) == -1, "a frame without a cover is painted");
        ServerPlayer flood = painter(helper, on, Items.AIR);
        int through = 0;
        for (int n = 0; n < 400; n++) {
            through += AirframeNetwork.handle(flood, open(f.get(2), true, Place.TOP, true)) >= 0 ? 1 : 0;
        }
        assertTrue(helper, through == 54, through + " of 400 got through");
        helper.succeed();
    }

    /** A click is a step of its own. A pull is undone whatever has become of the cover since, paint whatever of the hoop; a cover never goes or comes by it. */
    @GameTest(template = FIELD)
    public static void paintIsUndone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        AirframeBlockEntity a = row(level, on, 5, 0, 4).getFirst(), b = at(level, on.east(4));
        a.setData(set(CABIN));
        b.setData(set(CABIN));
        ServerPlayer player = painter(helper, on, Items.GLASS);
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        Function<Boolean, AeroPanelHistory.Outcome> go = redo -> redo ? history.redo(player.server, level.dimension(), p -> true) : history.undo(player.server, level.dimension(), p -> true);
        AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.WIDTH, 60, a));
        a.setData(a.getData().withCover(Cover.CANVAS)); // covered after the pull
        b.setData(b.getData().withCover(Cover.CANVAS));
        AirframeNetwork.handle(player, paint(a, true, Place.TOP, false));
        AirframeNetwork.handle(player, paint(a, true, Place.BOTTOM, false));
        assertTrue(helper, history.undoSteps() == 3, history.undoSteps() + " steps");
        AeroPanelHistory.Outcome one = go.apply(false);
        assertTrue(helper, one.restored() == 2 && panel(a, true, Place.TOP).material() == Blocks.GLASS && panel(a, true, Place.BOTTOM).material() == null && a.getData().hoop().width() == 60, "undone: " + a.getData());
        a.setData(a.getData().withHoop(CABIN.with(Grip.WIDTH, 80, true), true)); // pulled by another since
        assertTrue(helper, go.apply(false).restored() == 2 && a.getData().cover().equals(Cover.CANVAS) && a.getData().hoop().width() == 80, "paint isn't undone on a pulled hoop: " + a.getData());
        assertTrue(helper, go.apply(false).skipped() == 1 && a.getData().hoop().width() == 80, "a pull is undone over another's");
        a.setData(a.getData().withHoop(CABIN, true));
        assertTrue(helper, go.apply(true).restored() == 1 && a.getData().hoop().width() == 60 && isCovered(a), "a pull redone: " + a.getData());
        assertTrue(helper, go.apply(false).restored() == 1 && a.getData().equals(new AirframeData(CABIN, true, null, null, Cover.CANVAS, null)), "undone it takes the cover: " + a.getData());
        go.apply(true);
        assertTrue(helper, go.apply(true).restored() == 2 && panel(b, false, Place.TOP).material() == Blocks.GLASS, "paint redone: " + b.getData());
        b.setData(b.getData().withCover(null)); // taken off since
        AeroPanelHistory.Outcome partly = go.apply(false);
        assertTrue(helper, partly.restored() == 1 && partly.skipped() == 1 && !isCovered(b), "undone it gives a cover: " + partly);
        assertTrue(helper, partly.describe(false).equals("Undid an airframe edit (1 frame); 1 frame was changed since and left as they are"), partly.describe(false));
        helper.succeed();
    }

    /** One panel of one half changed, as no click does. */
    private static void half(AirframeBlockEntity f, boolean one, Place place, Block material) {
        Cover c = f.getData().cover();
        List<Panel> panels = new ArrayList<>(c.side(one).panels());
        panels.set(place.ordinal(), new Panel(material, false));
        Cover.Skin skin = new Cover.Skin(List.copyOf(panels));
        f.setData(f.getData().withCover(one ? new Cover(skin, c.other()) : new Cover(c.one(), skin)));
    }

    /** Paint undone or done again leaves no bay half painted: a frame covered since follows in its bays, and what someone else has painted since stays, panel by panel. */
    @GameTest(template = FIELD)
    public static void undoLeavesBaysWhole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        List<AirframeBlockEntity> f = covered(level, on, CABIN);
        level.setBlock(on.east(8), WEST, 3); // sees left and right the other way round
        AirframeBlockEntity a = f.get(0), b = f.get(1), c = at(level, on.east(8)), d = f.get(3);
        c.setData(set(CABIN));
        Clicker coverer = new Clicker(level, on.south(2));
        Runnable cover = () -> {
            coverer.holds(COVER, 1).click(on.east(8), Direction.UP, Vec3.atCenterOf(on.east(8)), false);
            assertTrue(helper, isCovered(c), "not covered");
        };
        ServerPlayer glazier = painter(helper, on.east(4), Items.GLASS), other = painter(helper, on.east(4), Items.RED_WOOL);
        AeroPanelHistory history = AeroPanelHistory.of(glazier.getUUID());
        Function<Boolean, AeroPanelHistory.Outcome> go = redo -> redo ? history.redo(level.getServer(), level.dimension(), p -> true) : history.undo(level.getServer(), level.dimension(), p -> true);
        // the whole body but for one bare frame, which copies the glass when it is covered
        assertTrue(helper, AirframeNetwork.handle(glazier, paint(a, true, Place.TOP, true)) == 3, "glazed");
        cover.run();
        assertTrue(helper, AirframeNetwork.handle(other, paint(a, true, Place.BOTTOM, false)) == 2, "one panel painted by another");
        for (Block was : new Block[] {null, Blocks.GLASS}) {
            AeroPanelHistory.Outcome out = go.apply(was != null);
            assertTrue(helper, out.restored() == 3 && out.skipped() == 0 && out.joined() == 1, "undone or redone: " + out);
            assertTrue(helper, was != null || out.describe(false).equals("Undid an airframe edit (3 frames); 1 neighbor follows in shared bays"), out.describe(false));
            for (AirframeBlockEntity g : List.of(a, b, c, d)) {
                for (boolean one : new boolean[] {true, false}) {
                    for (Place p : Place.values()) {
                        boolean painted = p == Place.BOTTOM && (g == a && one || g == b && !one);
                        assertTrue(helper, panel(g, one, p).equals(new Panel(painted ? Blocks.RED_WOOL : was, false)), g.getBlockPos().subtract(on).getX() + ", " + one + ": " + p + " is " + panel(g, one, p));
                    }
                }
            }
        }
        // one panel, seen in the mirror from the other half; only where one may change it
        for (AirframeBlockEntity g : List.of(a, b, d)) {
            g.setData(g.getData().withCover(Cover.CANVAS));
        }
        c.setData(set(CABIN));
        Panel canvas = new Panel(null, false), glass = new Panel(Blocks.GLASS, false), red = new Panel(Blocks.RED_WOOL, false);
        assertTrue(helper, AirframeNetwork.handle(glazier, paint(b, true, Place.RIGHT, false)) == 1, "one half glazed");
        cover.run();
        Cover glazed = c.getData().cover();
        assertTrue(helper, panel(c, true, Place.LEFT).equals(glass) && panel(c, true, Place.RIGHT).equals(canvas), "covered: " + glazed);
        AeroPanelHistory.Outcome fenced = history.undo(level.getServer(), level.dimension(), p -> !p.equals(c.getBlockPos()));
        assertTrue(helper, fenced.restored() == 1 && fenced.joined() == 0 && c.getData().cover().equals(glazed) && panel(b, true, Place.RIGHT).equals(canvas), "changed where one may not: " + fenced);
        go.apply(true);
        AeroPanelHistory.Outcome both = go.apply(false);
        assertTrue(helper, both.restored() == 1 && both.joined() == 1 && b.getData().cover().equals(Cover.CANVAS) && c.getData().cover().equals(Cover.CANVAS), "undone: " + both + ", " + c.getData());
        assertTrue(helper, go.apply(true).joined() == 1 && c.getData().cover().equals(glazed), "redone: " + c.getData());
        // that very panel painted by another: theirs, on both halves
        assertTrue(helper, AirframeNetwork.handle(other, paint(b, true, Place.RIGHT, false)) == 2, "painted by another");
        AeroPanelHistory.Outcome late = go.apply(false);
        assertTrue(helper, late.restored() == 0 && late.skipped() == 1 && late.joined() == 0 && panel(b, true, Place.RIGHT).equals(red) && panel(c, true, Place.LEFT).equals(red), "undone over another's: " + late);
        // of a frame covered since only what still looks like the paint follows; one that stands the same way
        a.setData(a.getData().withCover(Cover.CANVAS));
        b.setData(set(CABIN));
        assertTrue(helper, AirframeNetwork.handle(glazier, paint(a, true, Place.RIGHT, false)) == 1, "one half glazed");
        coverer.holds(COVER, 1).click(on.east(4), Direction.UP, Vec3.atCenterOf(on.east(4)), false);
        assertTrue(helper, panel(b, false, Place.RIGHT).equals(glass), "covered: " + b.getData());
        half(b, false, Place.TOP, Blocks.RED_WOOL);
        assertTrue(helper, go.apply(false).joined() == 1 && a.getData().cover().equals(Cover.CANVAS) && panel(b, false, Place.RIGHT).equals(canvas) && panel(b, false, Place.TOP).equals(red), "undone: " + b.getData());
        assertTrue(helper, go.apply(true).joined() == 1 && panel(b, false, Place.RIGHT).equals(glass) && panel(b, false, Place.TOP).equals(red), "redone: " + b.getData());
        half(b, false, Place.RIGHT, Blocks.RED_WOOL);
        assertTrue(helper, go.apply(false).joined() == 0 && a.getData().cover().equals(Cover.CANVAS) && panel(b, false, Place.RIGHT).equals(red), "undone over another's: " + b.getData());
        // a bay whose halves differed before the click differs again
        for (boolean all : new boolean[] {false, true}) {
            f.forEach(g -> at(level, g.getBlockPos()).setData(set(CABIN).withCover(Cover.CANVAS)));
            half(b, false, Place.TOP, Blocks.GLASS);
            List<AirframeData> was = Stream.of(a, b, c, d).map(AirframeBlockEntity::getData).toList();
            assertTrue(helper, AirframeNetwork.handle(glazier, paint(a, true, Place.TOP, all)) == (all ? 4 : 1) && panel(a, true, Place.TOP).equals(glass), "glazed, " + all);
            List<AirframeData> then = Stream.of(a, b, c, d).map(AirframeBlockEntity::getData).toList();
            for (boolean redo : new boolean[] {false, true, false}) {
                AeroPanelHistory.Outcome out = go.apply(redo);
                assertTrue(helper, out.restored() == (all ? 4 : 1) && out.skipped() == 0 && out.joined() == 0, "undone or redone: " + out);
                assertTrue(helper, Stream.of(a, b, c, d).map(AirframeBlockEntity::getData).toList().equals(redo ? then : was), "not as it was, " + all + ", " + redo + ": " + a.getData() + ", " + b.getData());
            }
        }
        int steps = history.undoSteps();
        half(a, true, Place.TOP, Blocks.GLASS);
        assertTrue(helper, AirframeNetwork.handle(glazier, paint(a, true, Place.TOP, false)) == 0 && history.undoSteps() == steps, "a click that changes nothing is a step");
        // a frame of the step that stands another way now: a new one that copied the paint
        f.forEach(g -> at(level, g.getBlockPos()).setData(set(CABIN).withCover(Cover.CANVAS)));
        assertTrue(helper, AirframeNetwork.handle(glazier, paint(b, true, Place.RIGHT, false)) == 2, "glazed");
        level.setBlock(on.east(8), SPACER, 3);
        level.setBlock(on.east(8), EAST, 3);
        AirframeBlockEntity turned = at(level, on.east(8));
        turned.setData(set(CABIN));
        coverer.holds(COVER, 1).click(on.east(8), Direction.UP, Vec3.atCenterOf(on.east(8)), false);
        assertTrue(helper, panel(turned, false, Place.RIGHT).equals(glass), "covered: " + turned.getData());
        AeroPanelHistory.Outcome swapped = go.apply(false);
        assertTrue(helper, swapped.restored() == 1 && swapped.skipped() == 0 && swapped.joined() == 1 && panel(turned, false, Place.RIGHT).equals(canvas), "undone with a new frame: " + swapped + ", " + turned.getData());
        // a pull on a bare frame beside a covered one
        a.setData(set(CABIN));
        assertTrue(helper, AirframeNetwork.handle(glazier, pull(7, Part.HOOP, Grip.WIDTH, 60, a)) == 1 && go.apply(false).restored() == 1 && a.getData().equals(set(CABIN)), "a bare frame's pull: " + a.getData());
        helper.succeed();
    }

    /** A sill pulled by someone else since is left alone, also on a hoop nobody has resized. */
    @GameTest(template = FIELD)
    public static void anotherPlayersSillStays(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 2, 8));
        AirframeBlockEntity f = row(level, on, 1, 0).getFirst();
        f.setData(new AirframeData(CABIN, false, null, null, Cover.CANVAS, null));
        ServerPlayer one = AeroPanelNetworkGameTests.playerWithTool(helper, BlockPos.ZERO), other = AeroPanelNetworkGameTests.playerWithTool(helper, BlockPos.ZERO);
        for (ServerPlayer p : List.of(one, other)) {
            p.moveTo(on.getX() + 0.5, on.getY(), on.getZ() - 1.5, 0, 30);
            assertTrue(helper, AirframeNetwork.handle(p, pull(1, Part.HOOP, Grip.SILL, p == one ? 26 : 34, f)) == 1, "not pulled");
        }
        AeroPanelHistory.Outcome undone = AeroPanelHistory.of(one.getUUID()).undo(one.server);
        assertTrue(helper, undone.restored() == 0 && undone.skipped() == 1 && !f.getData().set() && f.getData().hoop().of(Grip.SILL) == 34, "undone over another's: " + f.getData());
        assertTrue(helper, AeroPanelHistory.of(other.getUUID()).undo(other.server).restored() == 1 && f.getData().hoop().of(Grip.SILL) == 26, "one's own isn't undone: " + f.getData());
        helper.succeed();
    }

    // ---- the sill ------------------------------------------------------------------------------------------------------

    /** A sill stays on the straight side, is kept when that moves, and says nothing about a hoop's size: one that goes by what stands there still does, with its sill. */
    @GameTest(template = FIELD)
    public static void aSillIsPulledByItself(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(6, 2, 8));
        AirframeBlockEntity f = row(level, on, 1, 0).getFirst();
        f.setData(AirframeData.DEFAULT.withCover(Cover.CANVAS));
        ServerPlayer player = AeroPanelNetworkGameTests.playerWithTool(helper, BlockPos.ZERO);
        player.moveTo(on.getX() + 0.5, on.getY(), on.getZ() - 1.5, 0, 30);
        assertTrue(helper, CABIN.of(Grip.SILL) == 17 && Outline.ROW.of(Grip.SILL) == 14 && CABIN.with(Grip.SILL, 300, true).of(Grip.SILL) == 38 && CABIN.with(Grip.SILL, -300, true).of(Grip.SILL) == 6, "a cabin's sill is at " + CABIN.of(Grip.SILL));
        Outline high = CABIN.with(Grip.SILL, 30, true);
        for (Grip g : List.of(Grip.WIDTH, Grip.TOP, Grip.BOTTOM, Grip.UPPER, Grip.LOWER)) {
            assertTrue(helper, high.with(g, high.of(g) + 2, true).sill() == 30 && !high.with(g, high.of(g) + 2, true).equals(high), g + " takes the sill along");
        }
        assertTrue(helper, high.half().sill() == 30 && high.holding(3, 5).sill() == 30, "half as large it has another sill");
        // a new frame beside hoops nobody has resized has their sill
        List<AirframeBlockEntity> long1 = row(level, on.south(4), 9, 0, 8);
        long1.get(0).setData(new AirframeData(new Outline(24, 24, 6, 6, -4, 26), false, null, null));
        long1.get(1).setData(new AirframeData(new Outline(24, 24, 6, 6, -4, 34), false, null, null));
        for (int[] k : new int[][] {{4, 30}, {2, 28}}) {
            new Clicker(level, on.south(6)).holds(AerospaceRegistry.AIRFRAME_ITEM.get(), 1).click(on.offset(k[0], 0, 4), Direction.UP, Vec3.atCenterOf(on.offset(k[0], 0, 4)), false);
            assertTrue(helper, at(level, on.offset(k[0], 0, 4)).getData().hoop().sill() == k[1] && !at(level, on.offset(k[0], 0, 4)).getData().set(), "a new one's sill: " + at(level, on.offset(k[0], 0, 4)).getData());
        }
        assertTrue(helper, CABIN.with(Grip.SILL, 30, true).with(Grip.TOP, 20, true).with(Grip.TOP, 52, true).of(Grip.SILL) == 30, "it forgets its sill");
        level.setBlock(on.above(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(on.above(2), Blocks.STONE.defaultBlockState(), 3);
        helper.startSequence().thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, AirframeNetwork.handle(player, pull(1, Part.HOOP, Grip.SILL, 26, f)) == 1 && !f.getData().set() && f.getData().hoop().of(Grip.SILL) == 26 && f.getData().hoop().top() == 52, "pulled: " + f.getData());
            level.setBlock(on.above(3), AllBlocks.SEATS.get(DyeColor.RED).getDefaultState(), 3);
        }).thenIdle(LOOKED).thenExecute(() -> {
            assertTrue(helper, f.getData().hoop().top() > 60 && f.getData().hoop().of(Grip.SILL) == 26 && isCovered(f), "it doesn't grow, or loses its sill: " + f.getData());
            AeroPanelHistory.of(player.getUUID()).undo(player.server);
            assertTrue(helper, f.getData().hoop().of(Grip.SILL) == 17, "undone: " + f.getData());
        }).thenSucceed();
    }

    // ---- saved, copied, weighed ----------------------------------------------------------------------------------------

    /** A cover comes back from its save; a block that is gone is canvas; a frame saved before there were covers is bare with the usual sill; odd data is kept. */
    @GameTest(template = FIELD)
    public static void coversAreSaved(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(4, 2, 4));
        AirframeBlockEntity f = row(level, on, 1, 0).getFirst(), g = row(level, on.south(4), 1, 0).getFirst();
        Random r = new Random(9);
        for (int n = 0; n < 200; n++) {
            AirframeData d = new AirframeData(any(r, true), true, null, new End(3, any(r, false)), marked(r), null);
            f.setData(d);
            load(level, g, data(f));
            assertTrue(helper, g.getData().equals(d) && !g.hasKeptData(), "saved " + d + ", loaded " + g.getData());
            CompoundTag safe = new CompoundTag();
            f.writeSafe(safe, level.registryAccess());
            load(level, g, safe.getCompound("Airframe"));
            assertTrue(helper, g.getData().equals(d), "printed " + g.getData());
        }
        CompoundTag first = new CompoundTag();
        first.putInt("Version", 1);
        first.putIntArray("Hoop", new int[] {56, 56, 14, 10, -4});
        first.putBoolean("Set", true);
        load(level, g, first);
        assertTrue(helper, g.getData().equals(set(CABIN)) && !g.hasKeptData(), "the first version's: " + g.getData());
        f.setData(new AirframeData(CABIN, true, null, null, new Cover(new Skin(Stream.of(Place.values()).map(p -> new Panel(p == Place.TOP ? Blocks.STONE : Blocks.GLASS, p == Place.LEFT)).toList()), Cover.CANVAS.other()), null));
        CompoundTag good = data(f);
        assertTrue(helper, good.getCompound("Cover").getList("Blocks", Tag.TAG_STRING).size() == 2, "saved as " + good);
        CompoundTag gone = good.copy();
        gone.getCompound("Cover").getList("Blocks", Tag.TAG_STRING).set(0, StringTag.valueOf("gone:block"));
        load(level, g, gone);
        assertTrue(helper, panel(g, true, Place.TOP).equals(new Panel(null, false)) && panel(g, true, Place.LEFT).equals(new Panel(Blocks.GLASS, true)), "with a block gone: " + g.getData());
        for (int k = 0; k < 4; k++) {
            CompoundTag odd = good.copy(), c = odd.getCompound("Cover");
            switch (k) {
                case 0 -> c.putByteArray("One", new byte[10]);
                case 1 -> c.putByteArray("One", new byte[] {3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
                case 2 -> c.putByteArray("Other", new byte[] {-1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
                default -> c.remove("Other");
            }
            load(level, g, odd);
            assertTrue(helper, g.hasKeptData() && data(g).equals(odd), "read " + odd + ", written back " + data(g));
        }
        helper.succeed();
    }

    /** Turned, mirrored and flown the skin looks as it did, seen from outside. */
    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void copiesHaveTheSameSkin(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(2, 2, 2));
        List<BlockPos> frames = List.of(new BlockPos(0, 0, 0), new BlockPos(3, 0, 0), new BlockPos(5, 0, 0));
        Random r = new Random(4);
        row(level, on, 6, 0, 3, 5);
        level.setBlock(on.east(3), WEST, 3);
        for (BlockPos p : frames) {
            at(level, on.offset(p)).setData(new AirframeData(any(r, true), true, new End(9, any(r, false)), new End(12, any(r, false)), null, null));
        }
        at(level, on).setData(at(level, on).getData().withCover(marked(r)));
        at(level, on.east(5)).setData(at(level, on.east(5)).getData().withCover(marked(r)));
        new Clicker(level, on.south(2)).holds(COVER, 1).click(on.east(3), Direction.UP, Vec3.atCenterOf(on.east(3)), false);
        List<Drawn> was = skin(frames.stream().map(p -> at(level, on.offset(p))).toList());
        assertTrue(helper, was.size() > 40 && was.stream().map(Drawn::panel).distinct().count() > 8, was.size() + " pieces");
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, on, new Vec3i(6, 1, 1), false, null);
        int n = 0;
        for (Mirror mirror : Mirror.values()) {
            for (Rotation rotation : Rotation.values()) {
                StructurePlaceSettings how = new StructurePlaceSettings().setMirror(mirror).setRotation(rotation);
                BlockPos to = helper.absolutePos(new BlockPos(12, 2 + n++, 12));
                template.placeInWorld(level, to, to, how, level.random, 2 | Block.UPDATE_KNOWN_SHAPE);
                Function<Vec3, Vec3> moved = p -> StructureTemplate.transform(p.subtract(Vec3.atLowerCornerOf(on)), mirror, rotation, BlockPos.ZERO).add(Vec3.atLowerCornerOf(to));
                List<Drawn> is = skin(frames.stream().map(p -> at(level, to.offset(StructureTemplate.transform(p, mirror, rotation, BlockPos.ZERO)))).toList());
                assertTrue(helper, looksLike(was.stream().map(d -> d.moved(moved)).toList(), is), mirror + ", " + rotation + " looks otherwise");
                for (Drawn d : is) { // never mirrored, and up is up
                    assertTrue(helper, Math.abs(d.v.y) < 1e-9 || d.v.y > 0, mirror + ", " + rotation + ": upside down");
                }
                BlockPos.betweenClosed(to.offset(-6, 0, -6), to.offset(6, 0, 6)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
            }
        }
        BlockPos high = helper.absolutePos(new BlockPos(2, 40, 2));
        template.placeInWorld(level, high, high, new StructurePlaceSettings(), level.random, 2 | Block.UPDATE_KNOWN_SHAPE);
        List<BlockPos> all = BlockPos.betweenClosedStream(high, high.east(5)).map(BlockPos::immutable).toList();
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, high, all, BoundingBox3i.from(all));
        BlockPos there = craft.getPlot().getCenterBlock();
        Function<Vec3, Vec3> flown = p -> p.subtract(Vec3.atLowerCornerOf(on)).add(Vec3.atLowerCornerOf(there));
        assertTrue(helper, looksLike(was.stream().map(d -> d.moved(flown)).toList(), skin(frames.stream().map(p -> at(level, there.offset(p))).toList())), "a craft looks otherwise");
        SimAssemblyHelper.disassembleSubLevel(level, craft, there, high, Rotation.NONE, false);
        assertTrue(helper, looksLike(was.stream().map(d -> d.moved(p -> p.add(0, high.getY() - on.getY(), 0))).toList(), skin(frames.stream().map(p -> at(level, high.offset(p))).toList())), "landed it looks otherwise");
        all.forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | Block.UPDATE_KNOWN_SHAPE));
        helper.startSequence().thenIdle(25).thenSucceed(); // Sable drops the emptied craft a few ticks later
    }

    /** A cover weighs what its skin's area does, whatever it is made of; the state follows. */
    @GameTest(template = FIELD)
    public static void coversWeighWhatTheirSkinDoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos on = helper.absolutePos(new BlockPos(3, 2, 8));
        Random r = new Random(1);
        record Case(String name, int length, Outline hoop, Outline there, AirframeData.End end, Cover cover, double weighs) {}
        Outline small = new Outline(8, 8, 4, 4, 20);
        double girth = CABIN.girth(), less = small.girth();
        List<Case> cases = List.of(
                new Case("bare", 8, CABIN, CABIN, null, null, 0.2 + 0.02 * girth),
                new Case("canvas", 8, CABIN, CABIN, null, Cover.CANVAS, 0.2 + 0.02 * (girth + girth * 4 + 3.5 * 3.5)),
                new Case("of anything", 8, CABIN, CABIN, null, marked(r), 0.2 + 0.02 * (girth + girth * 4 + 3.5 * 3.5)),
                new Case("a short bay", 2, CABIN, CABIN, null, Cover.CANVAS, 0.2 + 0.02 * (girth + girth + 3.5 * 3.5)),
                new Case("with an end", 8, CABIN, CABIN, new End(32, CABIN), Cover.CANVAS, 0.2 + 0.02 * (2 * girth + girth * 6 + 3.5 * 3.5)),
                new Case("to a small hoop", 8, CABIN, small, null, Cover.CANVAS, 0.2 + 0.02 * (girth + (girth + less) / 2 * 4 + 3.5 * 3.5)),
                new Case("from a small hoop", 8, small, CABIN, null, Cover.CANVAS, 0.2 + 0.02 * (less + (girth + less) / 2 * 4 + 0.5 * 0.5)),
                new Case("with a small end", 2, CABIN, CABIN, new End(48, small), Cover.CANVAS, 0.2 + 0.02 * (girth + less + girth + (girth + less) / 2 * 3 + 0.5 * 0.5)),
                new Case("with a small end close by", 1, CABIN, CABIN, new End(1, small), Cover.CANVAS, 0.2 + 0.02 * (girth + less + girth / 2 + (girth + less) / 2 / 16 + 0.5 * 0.5)));
        for (Case c : cases) {
            BlockPos p = on.offset(0, cases.indexOf(c), 0);
            List<AirframeBlockEntity> f = row(level, p, c.length + 1, 0, c.length);
            f.get(0).setData(new AirframeData(c.hoop, true, null, c.end, c.cover, null));
            f.get(1).setData(new AirframeData(c.there, true, null, c.end, c.cover, null));
        }
        helper.startSequence().thenIdle(2 * LOOKED).thenExecute(() -> {
            for (Case c : cases) {
                int step = level.getBlockState(on.offset(0, cases.indexOf(c), 0)).getValue(AirframeBlock.WEIGHT), wants = (int) Math.round(Math.log(c.weighs / AirframeBlock.LIGHTEST) / Math.log(AirframeBlock.STEP));
                assertTrue(helper, step == wants, c.name + " is step " + step + ", not " + wants);
            }
        }).thenSucceed();
    }
}
