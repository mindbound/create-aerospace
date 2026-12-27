package io.github.mindbound.createaerospace.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import dev.mccastle91.createcontrolling.api.ConsoleApi;
import dev.mccastle91.createcontrolling.api.PartOption;
import dev.mccastle91.createcontrolling.api.PartSize;
import dev.mccastle91.createcontrolling.panel.ComponentCosts;
import dev.mccastle91.createcontrolling.panel.ConsoleShape;
import dev.mccastle91.createcontrolling.panel.PanelBlock;
import dev.mccastle91.createcontrolling.panel.PanelBlockEntity;
import dev.mccastle91.createcontrolling.panel.PanelFaceGeometry;
import dev.mccastle91.createcontrolling.panel.PanelLayout;
import dev.mccastle91.createcontrolling.panel.element.PanelElement;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.Instrument;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart.Face;
import io.github.mindbound.createaerospace.cockpit.InstrumentPart.Nose;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The flight instruments as parts of Control Panels' consoles: their names, settings and paint, and that what is painted on a face is what its hand points at. */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InstrumentGameTests {

    private static final String EMPTY = "empty";

    private InstrumentGameTests() {}

    /** A part without its words shows a key in the designer, one without a cost can't be put on in survival. */
    @GameTest(template = EMPTY)
    public static void instrumentsAreParts(GameTestHelper helper) {
        JsonObject words = JsonParser.parseReader(new InputStreamReader(open("lang/en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        for (Instrument i : Instrument.values()) {
            for (String key : List.of("gui.create_controlling.add.create_aerospace.", "gui.create_controlling.element.create_aerospace.")) {
                assertTrue(helper, words.has(key + i.id()), "no words for " + key + i.id());
            }
            assertTrue(helper, ComponentCosts.costOf(i.type()).equals(List.of(new ComponentCosts.Cost("create:speedometer", 1))), i + " costs " + ComponentCosts.costOf(i.type()));
            InstrumentPart part = i.type().create() instanceof InstrumentPart p ? p : null;
            assertTrue(helper, part != null && part.instrument == i && part.face() == Face.BLACK && !part.isLarge() && !part.isPainted() && part.nose() == Nose.AHEAD, i + " starts otherwise");
            for (PartOption o : part.options()) {
                assertTrue(helper, words.has(key(o.label())), "no words for " + o.key());
                o.choices().forEach(c -> assertTrue(helper, words.has(key(c)), "no words for " + c));
            }
        }
        helper.succeed();
    }

    /** Every setting through a console's saved form and back; what isn't known, from another version, is the usual. */
    @GameTest(template = EMPTY)
    public static void settingsAreKept(GameTestHelper helper) {
        var registries = helper.getLevel().registryAccess();
        for (Instrument i : Instrument.values()) {
            PanelLayout layout = new PanelLayout();
            InstrumentPart part = i.type().create();
            for (PartOption o : part.options()) {
                assertTrue(helper, (o.value() < o.max() || part.setOption(o.key(), o.min())) && part.setOption(o.key(), o.max()) && !part.setOption(o.key(), o.max()) && !part.setOption(o.key(), o.max() + 1) && !part.setOption(o.key(), -1), i + ": " + o.key());
            }
            assertTrue(helper, !part.setOption("none", 0), "an unknown setting");
            part.setPos(1, 1);
            layout.addElement(part);
            CompoundTag tag = layout.save(registries);
            InstrumentPart back = only(PanelLayout.load(tag, registries));
            assertTrue(helper, back.isLarge() && back.face() == Face.CREAM && back.nose() == (i.needsNose ? Nose.LEFT : Nose.AHEAD) && back.scale() == part.scale() && back.width() == 6 && back.depth() == 6
                            && back.isBuiltUp() == (i == Instrument.TILT) && back.redLine() == (i == Instrument.ENGINE_GAUGE ? 256 : 0),
                    i + " came back otherwise: " + tag);
            assertTrue(helper, i.scales.isEmpty() ? back.scale() == 0 : back.scale() == i.scales.getLast(), i + " has the scale " + back.scale());
            CompoundTag odd = tag.getList(PanelLayout.TAG_ELEMENTS, Tag.TAG_COMPOUND).getCompound(0);
            for (String key : List.of("Size", "Face", "Nose", "Built")) {
                replace(odd, key, "from the future");
            }
            replace(odd, "Scale", null);
            replace(odd, "RedLine", null);
            InstrumentPart usual = only(PanelLayout.load(tag, registries));
            assertTrue(helper, !usual.isLarge() && usual.face() == Face.BLACK && usual.nose() == Nose.AHEAD && usual.scale() == i.usualScale && !usual.isBuiltUp() && usual.redLine() == (i == Instrument.ENGINE_GAUGE ? 77 : 0), i + " took what it can't know");
            PartSize large = part.footprintFor("size", 1), small = part.footprintFor("size", 0);
            assertTrue(helper, large != null && large.width() == 6 && large.depth() == 6 && small != null && small.width() == 4 && part.footprintFor("face", 1) == null, i + " asks for other room");
        }
        helper.succeed();
    }

    /** Glow ink makes a dial shine and ink stops it, one sac each. Any other click passes, for whatever is in the hand: so does one beside the dial, or of a player who sneaks or may not build. */
    @GameTest(template = EMPTY)
    public static void inkPaintsADial(GameTestHelper helper) {
        BlockPos at = new BlockPos(0, 1, 0);
        helper.setBlock(at, console(AttachFace.FLOOR, Direction.NORTH));
        PanelBlockEntity console = ConsoleApi.console(helper.getLevel(), helper.absolutePos(at)).orElseThrow();
        InstrumentPart part = Instrument.AIRSPEED.type().create();
        part.setPos(3, 3);
        assertTrue(helper, console.getLayout().addElement(part), "no room on an empty console");
        assertTrue(helper, !part.takesClicks(), "a dial takes every click");
        PanelFaceGeometry face = PanelFaceGeometry.of(console.getBlockState(), console.shape());
        FakePlayer player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "painter"));
        player.setGameMode(GameType.SURVIVAL);
        record Click(Item held, boolean builds, boolean sneaks, float at, boolean painted, int left) {}
        for (Click c : new Click[] {new Click(Items.INK_SAC, true, false, 5, false, 3), new Click(Items.STONE, true, false, 5, false, 3), new Click(Items.GLOW_INK_SAC, false, false, 5, false, 3),
                new Click(Items.GLOW_INK_SAC, true, true, 5, false, 3), new Click(Items.GLOW_INK_SAC, true, false, 11, false, 3), new Click(Items.GLOW_INK_SAC, true, false, 5, true, 2),
                new Click(Items.GLOW_INK_SAC, true, false, 5, true, 3), new Click(Items.STONE, true, false, 5, true, 3), new Click(Items.INK_SAC, false, false, 5, true, 3), new Click(Items.INK_SAC, true, false, 5, false, 2)}) {
            player.getAbilities().mayBuild = c.builds;
            player.setShiftKeyDown(c.sneaks);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(c.held, 3));
            Vec3 hit = Vec3.atLowerCornerOf(helper.absolutePos(at)).add(face.point(c.at, c.at, 0)), eye = hit.add(face.normal());
            player.setPos(eye.x, eye.y - player.getEyeHeight(), eye.z);
            LevelChunk chunk = helper.getLevel().getChunkAt(helper.absolutePos(at));
            chunk.setUnsaved(false);
            var click = NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, helper.absolutePos(at), new BlockHitResult(hit, Direction.UP, helper.absolutePos(at), false)));
            CompoundTag saved = console.getLayout().save(helper.getLevel().registryAccess());
            assertTrue(helper, part.isPainted() == c.painted && player.getMainHandItem().getCount() == c.left, c + " gave " + part.isPainted() + " and " + player.getMainHandItem());
            assertTrue(helper, click.isCanceled() == (c.left == 2) && chunk.isUnsaved() == (c.left == 2), c + ": taken " + click.isCanceled() + ", to be saved " + chunk.isUnsaved());
            assertTrue(helper, only(PanelLayout.load(saved, helper.getLevel().registryAccess())).isPainted() == c.painted, c + " isn't saved");
        }
        helper.succeed();
    }

    /** Ahead is into a wall, and over the far edge of a console that lies; it turns with the block and by the part's own setting. A corner's second face is read from another side. */
    @GameTest(template = EMPTY)
    public static void theNoseIsAhead(GameTestHelper helper) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            for (AttachFace face : AttachFace.values()) {
                BlockState console = console(face, d);
                Direction ahead = face == AttachFace.WALL ? d.getOpposite() : d;
                assertTrue(helper, Nose.AHEAD.ahead(console, 0) == ahead && Nose.RIGHT.ahead(console, 0) == ahead.getClockWise() && Nose.BEHIND.ahead(console, 0) == ahead.getOpposite()
                        && Nose.LEFT.ahead(console, 0) == ahead.getCounterClockWise(), console + " looks " + Nose.AHEAD.ahead(console, 0));
                assertTrue(helper, Nose.AHEAD.ahead(console.rotate(Rotation.CLOCKWISE_90), 0) == ahead.getClockWise(), console + " doesn't turn");
                for (Direction side : Direction.values()) { // a cockpit plate on any side of its block
                    BlockState plate = PlateGameTests.state(side, d).setValue(PanelBlock.MIRRORED, face == AttachFace.WALL);
                    assertTrue(helper, Nose.AHEAD.ahead(plate, 0) == d && Nose.LEFT.ahead(plate, 0) == d.getCounterClockWise() && Nose.AHEAD.ahead(plate.rotate(Rotation.CLOCKWISE_90), 0) == d.getClockWise(), plate + " looks " + Nose.AHEAD.ahead(plate, 0));
                }
                for (String corner : List.of("outer_corner_panel", "inner_corner_panel")) {
                    BlockState state = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_controlling:" + corner)).withPropertiesOf(console);
                    for (int side = 0; side < 2 && face != AttachFace.WALL; side++) { // where its reader stands, by Control Panels itself: at the low edge, or overhead at the high one
                        Vec3 v = PanelFaceGeometry.of(state, ConsoleShape.FLAT, side).v();
                        Direction low = Direction.getNearest(v.x, 0, v.z), looks = face == AttachFace.FLOOR ? low.getOpposite() : low;
                        assertTrue(helper, Nose.AHEAD.ahead(state, side) == looks && Nose.RIGHT.ahead(state, side) == looks.getClockWise(), state + ", face " + side + ", looks " + Nose.AHEAD.ahead(state, side) + ", not " + looks);
                    }
                }
            }
        }
        helper.succeed();
    }

    /** Under the hand at each value with a long mark there is that mark, and none half way to the next; every texture the drawing asks for is there. */
    @GameTest(template = EMPTY)
    public static void handsPointAtTheirMarks(GameTestHelper helper) {
        for (Face look : Face.values()) {
            for (boolean large : new boolean[] {false, true}) {
                int size = large ? 48 : 32;
                BufferedImage front = picture("case" + Instrument.kind(large, look));
                assertTrue(helper, front.getWidth() == size && (front.getRGB(size / 2, size / 2) >>> 24) == 0 && (front.getRGB(0, 0) >>> 24) == 255, "a case has no hole");
                picture(Instrument.HEADING.picture(0, large, look));
                for (int scale : Instrument.AIRSPEED.scales) {
                    marks(helper, Instrument.AIRSPEED, look, scale, large, 0, scale / 4.0, scale / 2.0, 3 * scale / 4.0, scale);
                }
                for (int scale : Instrument.VERTICAL_SPEED.scales) {
                    marks(helper, Instrument.VERTICAL_SPEED, look, scale, large, -scale, -0.6 * scale, 0, 0.6 * scale, scale);
                }
                for (int scale : Instrument.TURN_AND_SLIP.scales) {
                    marks(helper, Instrument.TURN_AND_SLIP, look, scale, large, -scale / 3.0, 0, scale / 3.0);
                }
                marks(helper, Instrument.ALTIMETER, look, 0, large, 0, 50, 100, -50);
                marks(helper, Instrument.HEIGHT_OVER_GROUND, look, 0, large, 0, 5, 10, 30, 50);
                for (int scale : Instrument.ENGINE_GAUGE.scales) {
                    marks(helper, Instrument.ENGINE_GAUGE, look, scale, large, 0, scale / 4.0, scale / 2.0, 3 * scale / 4.0, scale);
                }
                marks(helper, Instrument.TILT, look, 0, large, 0, 45, 90);
                // the rings under the dot's middle at 2 and 5 m/s, all round; between them and beyond there is nothing
                BufferedImage rings = picture(Instrument.HOVER.picture(0, large, look));
                int ground = rings.getRGB(size / 2, size / 2);
                for (double[] at : new double[][] {{0.7, 0}, {2, 1}, {3.5, 0}, {5, 1}, {14, 0}}) {
                    for (int a = 22; a < 360; a += 45) { // between the marks
                        boolean ring = false; // a circle in whole pixels: the middle of one of them is near
                        double x = size / 2 + Instrument.hover(at[0], large) * Math.sin(Math.toRadians(a)), y = size / 2 - Instrument.hover(at[0], large) * Math.cos(Math.toRadians(a));
                        for (int k = 0; k < 9; k++) {
                            int px = (int) x + k % 3 - 1, py = (int) y + k / 3 - 1;
                            ring |= Math.hypot(px + 0.5 - x, py + 0.5 - y) < 0.75 && rings.getRGB(px, py) != ground;
                        }
                        assertTrue(helper, ring == at[1] > 0, "the hover indicator, large " + large + ", at " + at[0] + " m/s, " + a + " degrees: " + (ring ? "a" : "no") + " ring");
                    }
                }
                double half = large ? 2.5 : 1.5;
                assertTrue(helper, Instrument.hover(20, large) + half <= (large ? 21 : 14) && Instrument.hover(300, large) == Instrument.hover(20, large) && Math.abs(Instrument.hover(5 + 1e-9, large) - Instrument.hover(5, large)) < 1e-6
                        && Instrument.hover(0, large) == 0 && Instrument.hover(20, large) > Instrument.hover(15, large), "the dot leaves its dial, or jumps");
                BufferedImage lift = picture(Instrument.LIFT_GAUGE.picture(0, large, look));
                int line = look == Face.BLACK ? 0xFFF2F0E6 : 0xFFE9DFC8;
                for (double[] at : new double[][] {{0.02, 0x4A9C3E}, {0.68, 0x4A9C3E}, {0.72, 0xE2B22C}, {0.81, 0xE2B22C}, {0.85, 0xC8281E}, {0.95, 0xC8281E}, {1, line}, {1.08, 0xC8281E}}) {
                    double a = Math.toRadians(Instrument.LIFT_GAUGE.angle(at[0], 0)), r = large ? 18.5 : 12;
                    int there = lift.getRGB((int) Math.floor(size / 2 + r * Math.sin(a)), (int) Math.floor(size / 2 - r * Math.cos(a)));
                    assertTrue(helper, (there & 0xFFFFFF) == ((int) at[1] & 0xFFFFFF), "the lift gauge at " + at[0] + ": " + Integer.toHexString(there));
                }
            }
        }
        BufferedImage print = picture("print");
        assertTrue(helper, print.getWidth() == 128 && print.getHeight() == 32, "the print is " + print.getWidth() + " wide");
        // the bar and the arc of the stall: each left out where the scale doesn't reach
        for (int scale : Instrument.AIRSPEED.scales) {
            for (double part : new double[] {0.4, 0.83, 0.84, 1, 1.01}) {
                double[] at = Instrument.stall(part * scale, scale);
                assertTrue(helper, part <= 1 ? Math.abs(at[0] - Instrument.AIRSPEED.angle(part * scale, scale)) < 1e-9 : Double.isNaN(at[0]), "the bar at " + part + " of " + scale + ": " + at[0]);
                assertTrue(helper, part < 0.834 ? Math.abs(at[1] - Instrument.AIRSPEED.angle(1.2 * part * scale, scale)) < 1e-9 : Double.isNaN(at[1]), "the arc at " + part + " of " + scale + ": " + at[1]);
            }
            assertTrue(helper, Double.isNaN(Instrument.stall(Double.NaN, scale)[0]) && Double.isNaN(Instrument.stall(Double.NaN, scale)[1]), "marks without a wing");
        }
        for (int scale : Instrument.ENGINE_GAUGE.scales) {
            assertTrue(helper, Double.isNaN(Instrument.redLine(0, scale)) && Instrument.redLine(scale, scale) == 135 && Double.isNaN(Instrument.redLine(scale + 8, scale)) && Instrument.redLine(scale / 2, scale) == 0, "the red line on " + scale);
        }
        // past its scale a hand stops a little beyond the end
        assertTrue(helper, Instrument.ENGINE_GAUGE.angle(200, 128) == 139 && Instrument.ENGINE_GAUGE.angle(0, 128) == -135 && Instrument.TILT.angle(190, 0) == -19 && Instrument.TILT.angle(-130, 0) == 109, "no stop at the linked ones");
        assertTrue(helper, Instrument.AIRSPEED.angle(400, 40) == 139 && Instrument.AIRSPEED.angle(-3, 40) == -139 && Instrument.VERTICAL_SPEED.angle(50, 5) == 64 && Instrument.VERTICAL_SPEED.angle(-50, 5) == -244
                && Instrument.TURN_AND_SLIP.angle(1000, 36) == 64, "no stop");
        assertTrue(helper, Instrument.LIFT_GAUGE.angle(3, 0) == 124 && Instrument.LIFT_GAUGE.angle(0, 0) == -120 && Instrument.HEIGHT_OVER_GROUND.angle(300, 0) == 139
                && Instrument.HEIGHT_OVER_GROUND.angle(10 - 1e-9, 0) > -1e-6, "no stop at the new ones");
        assertTrue(helper, Instrument.ALTIMETER.angle(25, 0) == 90 && Instrument.ALTIMETER.angle(-25, 0) == 270, "the altimeter's hand goes the wrong way round"); // its marks can't tell
        helper.succeed();
    }

    private static void marks(GameTestHelper helper, Instrument i, Face look, int scale, boolean large, double... values) {
        String name = i.picture(scale, large, look);
        BufferedImage face = picture(name);
        int middle = large ? 24 : 16, ink = look == Face.BLACK ? 0xFFF2F0E6 : 0xFF26211C;
        double r = large ? 18.5 : 11.5;
        for (int k = 0; k < values.length; k++) {
            double a = Math.toRadians(i.angle(values[k], scale));
            int there = face.getRGB((int) Math.floor(middle + r * Math.sin(a) - 1e-6), (int) Math.floor(middle - r * Math.cos(a) - 1e-6));
            assertTrue(helper, there == ink, name + " has no mark at " + values[k] + " but " + Integer.toHexString(there));
            if (i == Instrument.AIRSPEED && k > 0) { // the only one where nothing long stands between
                double b = Math.toRadians(i.angle((values[k] + values[k - 1]) / 2, scale));
                assertTrue(helper, face.getRGB((int) Math.floor(middle + r * Math.sin(b) - 1e-6), (int) Math.floor(middle - r * Math.cos(b) - 1e-6)) != ink, name + " has a long mark before " + values[k]);
            }
        }
    }

    // ----

    private static BlockState console(AttachFace face, Direction facing) {
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create_controlling:control_panel"));
        return block.defaultBlockState().setValue(PanelBlock.FACE, face).setValue(PanelBlock.FACING, facing);
    }

    private static InstrumentPart only(PanelLayout layout) {
        List<PanelElement> all = List.copyOf(layout.elements());
        return (InstrumentPart) all.getFirst();
    }

    /** Wherever in the part's own saved form the key stands. */
    private static void replace(CompoundTag tag, String key, String value) {
        for (String k : List.copyOf(tag.getAllKeys())) {
            if (k.equals(key)) {
                if (value == null) {
                    tag.putInt(k, 77);
                } else {
                    tag.putString(k, value);
                }
            } else if (tag.get(k) instanceof CompoundTag inner) {
                replace(inner, key, value);
            }
        }
    }

    private static String key(Component c) {
        return c.getContents() instanceof TranslatableContents t ? t.getKey() : c.getString();
    }

    private static InputStream open(String asset) {
        return Objects.requireNonNull(CreateAerospace.class.getResourceAsStream("/assets/create_aerospace/" + asset), asset);
    }

    private static BufferedImage picture(String name) {
        try (InputStream in = open("textures/block/instrument/" + name + ".png")) {
            return ImageIO.read(in);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static void assertTrue(GameTestHelper helper, boolean ok, String message) {
        helper.assertTrue(ok, message);
    }
}
