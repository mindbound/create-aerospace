package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aero.BodyDrag;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelData;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelFrame;
import io.github.mindbound.createaerospace.aero.WingFigures;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingDesignSampler;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;

/**
 * The wing design diagram's surfaces: which wing a sheet shows (the one it hangs on, one picked, the main wing), that
 * surface's own figures, a design laid onto it alone, the sheet keeping each surface's design, and the picked surface
 * turning and mirroring with the sheet.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingSurfaceGameTests {

    private WingSurfaceGameTests() {}

    private static final String EMPTY = "empty";
    private static final String FIELD = "panel_field";
    private static final BlockState UP = frame(Direction.UP, 0, false);

    // A main wing 2 deep and 12 wide at x 0..1, a tailplane 1 deep and 4 wide at x 8, a fin on the tail; flying east.
    private static List<WingPanels.Panel> glider(BlockPos shift) {
        List<WingPanels.Panel> out = new ArrayList<>();
        for (int z = -6; z <= 5; z++) {
            for (int x = 0; x <= 1; x++) {
                out.add(panel(new BlockPos(x, 0, z).subtract(shift), UP));
            }
        }
        for (int z = -2; z <= 1; z++) {
            out.add(panel(new BlockPos(8, 0, z).subtract(shift), UP));
        }
        out.add(panel(new BlockPos(8, 1, 0).subtract(shift), frame(Direction.SOUTH, 0, false)));
        return out;
    }

    private static WingPanels.Panel panel(BlockPos rel, BlockState state) {
        return new WingPanels.Panel(rel, AeroPanelFrame.axes(state), AeroPanelData.DEFAULT);
    }

    private static WingPanels.Snapshot snapshot(List<WingPanels.Panel> panels) {
        return new WingPanels.Snapshot(BlockPos.ZERO, null, List.copyOf(panels), 0, false, Map.of());
    }

    @GameTest(template = EMPTY)
    public static void aSurfaceIsPickedByAPanelOfIt(GameTestHelper helper) {
        List<WingPanels.Panel> panels = glider(BlockPos.ZERO);
        WingAssembly.Layout layout = WingAssembly.layout(panels, Direction.EAST);
        int main = layout.reference(), tail = layout.wing()[24];
        helper.assertTrue(main >= 0 && tail >= 0 && tail != main, "a main wing and a tailplane: " + main + ", " + tail);
        helper.assertTrue(WingAssembly.surfaceWing(layout, panels, null) == main, "a sheet on a main wing panel shows it");
        helper.assertTrue(WingAssembly.surfaceWing(layout, panels, new BlockPos(8, 0, -1)) == tail, "a tail panel picks the tail");
        int fin = WingAssembly.surfaceWing(layout, panels, new BlockPos(8, 1, 0));
        helper.assertTrue(fin == layout.wing()[28] && fin >= 0 && layout.isUpright(panels, fin) && !layout.isUpright(panels, tail) && !layout.isUpright(panels, -1),
                "a fin's panel picks the fin: " + fin);
        helper.assertTrue(WingAssembly.surfaceWing(layout, panels, new BlockPos(50, 0, 0)) == -1, "a panel gone: no surface");
        helper.assertTrue(WingAssembly.surfaceWing(layout, panels, WingAssembly.MAIN) == main, "the main wing's marker");
        // a gone surface is never another one, only itself
        helper.assertTrue(!WingAssembly.sameSurface(layout, snapshot(panels), new BlockPos(50, 0, 0), null)
                        && !WingAssembly.sameSurface(layout, snapshot(panels), new BlockPos(50, 0, 0), new BlockPos(51, 0, 0))
                        && WingAssembly.sameSurface(layout, snapshot(panels), new BlockPos(8, 0, -2), new BlockPos(8, 0, 1))
                        && WingAssembly.sameSurface(layout, snapshot(panels), null, WingAssembly.MAIN),
                "two tail panels are one surface; a gone one only itself");
        // a sheet hanging on a tail panel starts on the tail
        List<WingPanels.Panel> fromTail = glider(new BlockPos(8, 0, 1));
        WingAssembly.Layout l2 = WingAssembly.layout(fromTail, Direction.EAST);
        helper.assertTrue(WingAssembly.surfaceWing(l2, fromTail, null) == l2.wing()[24], "a sheet on the tail shows the tail");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aSurfacesFiguresAreItsOwn(GameTestHelper helper) {
        List<WingPanels.Panel> panels = glider(BlockPos.ZERO);
        WingAssembly.Geometry whole = WingAssembly.build(panels, Direction.EAST);
        WingAssembly.Geometry onTail = WingAssembly.build(WingPanels.Snapshot.of(panels), Direction.EAST, new BlockPos(8, 0, 0), false);
        WingFigures tail = onTail.surfaceFigures();
        helper.assertTrue(onTail.surface() != onTail.reference() && Math.abs(tail.area() - 4) < 1e-6 && Math.abs(tail.span() - 4) < 1e-6,
                "the tail's own area and span: " + tail.area() + ", " + tail.span());
        helper.assertTrue(whole.surfaceFigures() == whole.figures() && whole.surface() == whole.reference(), "by default the main wing");
        helper.assertTrue(Math.abs(onTail.figures().liftSlope() - whole.figures().liftSlope()) < 1e-12
                        && Math.abs(onTail.figures().area() - whole.figures().area()) < 1e-12,
                "the main wing's figures don't change with the surface shown");
        // the same tail alone lifts more: the main wing's downwash takes some of its angle
        List<WingPanels.Panel> tailOnly = panels.subList(24, 28);
        WingFigures alone = WingAssembly.build(tailOnly, Direction.EAST).figures();
        helper.assertTrue(tail.liftSlope() > 0.3 * alone.liftSlope() && tail.liftSlope() < 0.95 * alone.liftSlope(),
                "the tail in the wing's wash: " + tail.liftSlope() + " against " + alone.liftSlope() + " alone");
        helper.assertTrue(Math.abs(tail.spanEfficiency() - alone.spanEfficiency()) < 0.15 * alone.spanEfficiency(),
                "its span efficiency is its own loading's: " + tail.spanEfficiency() + " against " + alone.spanEfficiency());
        // glide and balance stay the whole craft's, on the main wing
        WingAssembly.Air air = new WingAssembly.Air(0.2, 11, 0.09);
        WingAssembly.Flight a = WingAssembly.fly(whole, 14, null, BodyDrag.NONE, air), b = WingAssembly.fly(onTail, 14, null, BodyDrag.NONE, air);
        helper.assertTrue(a.damped() != null && b.damped() != null && a.damped().bestGlide().ratio() == b.damped().bestGlide().ratio()
                        && a.stability().staticMargin() == b.stability().staticMargin(),
                "the same glide and margin whichever surface is shown");
        // a surface gone: no figures of its own
        WingAssembly.Geometry gone = WingAssembly.build(WingPanels.Snapshot.of(panels), Direction.EAST, new BlockPos(50, 0, 0), false);
        helper.assertTrue(gone.ok() && gone.surface() == -1 && gone.surfaceFigures() == null && gone.figures() != null, "a gone surface");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void aDesignForTheTailReshapesOnlyTheTail(GameTestHelper helper) {
        List<WingPanels.Panel> panels = glider(BlockPos.ZERO);
        WingPanels.Snapshot s = WingPanels.Snapshot.of(panels);
        WingAssembly.Layout layout = WingAssembly.layout(panels, Direction.EAST);
        WingAssembly.Layout onTail = layout.withReference(WingAssembly.surfaceWing(layout, panels, new BlockPos(8, 0, 0)));
        WingDesign built = WingDesignSampler.asBuilt(s, onTail);
        helper.assertTrue(built != null && Math.abs(built.halfSpan() - 2) < 1e-9 && Math.abs(built.stations().getFirst().chord() - 1) < 1e-9,
                "as built is the tail's: " + built);
        WingDesignSampler.Result r = WingDesignSampler.sample(s, onTail, WingDesign.of(2, 0, 1, 0.25, 0.75));
        helper.assertTrue(r.refusal() == null && r.designs().size() == 4 && r.designs().keySet().stream().allMatch(p -> p >= 24 && p < 28),
                "only the tail's four panels change: " + r.designs().keySet());
        helper.succeed();
    }

    // ---- the sheet ---------------------------------------------------------------------------------------------

    private static ServerPlayer player(GameTestHelper helper, BlockPos absolute) {
        ServerPlayer player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "aerospace_test"));
        Vec3 at = Vec3.atBottomCenterOf(absolute).add(0, 0, -2);
        player.moveTo(at.x, at.y, at.z, 0, 30);
        return player;
    }

    private static WingDiagramNetwork.Outcome surface(ServerPlayer player, WingDiagramEntity sheet, @org.jetbrains.annotations.Nullable BlockPos offset) {
        return WingDiagramNetwork.handleSurface(player, new WingDiagramNetwork.Surface(sheet.getId(), Optional.ofNullable(offset)));
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void theSheetKeepsEachSurfacesDesign(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 90, 6); // apart from the other tests' wings
        List<BlockPos> wing = new ArrayList<>(), tail = new ArrayList<>();
        for (int z = 0; z < 12; z++) {
            place(helper, base.offset(0, 0, z), UP);
            wing.add(helper.absolutePos(base.offset(0, 0, z)));
        }
        for (int z = 4; z < 8; z++) {
            place(helper, base.offset(8, 0, z), UP);
            tail.add(helper.absolutePos(base.offset(8, 0, z)));
        }
        place(helper, base.offset(8, 1, 6), frame(Direction.SOUTH, 0, false));
        BlockPos support = helper.absolutePos(base.offset(0, 0, 5));
        WingDiagramEntity sheet = new WingDiagramEntity(level, support.above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(sheet);
        ServerPlayer player = player(helper, support);
        BlockPos tailPanel = new BlockPos(8, 0, 0), otherTailPanel = new BlockPos(8, 0, 2), mainPanel = new BlockPos(0, 0, -3);
        // refused: out of reach, a spectator, a sheet gone (nothing changes)
        ServerPlayer far = player(helper, support);
        far.moveTo(far.getX() + 30, far.getY(), far.getZ());
        ServerPlayer spectator = player(helper, support);
        spectator.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        WingDiagramEntity gone = new WingDiagramEntity(level, support.above().above(), Direction.UP, Direction.NORTH);
        level.addFreshEntity(gone);
        int goneId = gone.getId();
        gone.discard();
        for (WingDiagramNetwork.Outcome o : new WingDiagramNetwork.Outcome[] {surface(far, sheet, tailPanel), surface(spectator, sheet, tailPanel),
                WingDiagramNetwork.handleSurface(player, new WingDiagramNetwork.Surface(goneId, Optional.of(tailPanel)))}) {
            helper.assertTrue(o != null && !o.done() && sheet.surface() == null, "refused: " + o);
        }
        helper.assertTrue(sheet.surface() == null, "a new sheet shows its default surface");
        // refused: a place with no panel
        WingDiagramNetwork.Outcome air = surface(player(helper, support), sheet, new BlockPos(3, 0, 0));
        helper.assertTrue(air != null && !air.done() && sheet.surface() == null, "nor air: " + air);
        // the tail, with a design of its own; a second switch at once is too soon
        helper.assertTrue(surface(player, sheet, tailPanel) == null && tailPanel.equals(sheet.surface()), "the tail picked");
        WingDiagramNetwork.Outcome soon = surface(player, sheet, null);
        helper.assertTrue(soon != null && soon.message().contains("soon") && tailPanel.equals(sheet.surface()), "too soon: " + soon);
        WingDesign tailDesign = WingDesign.of(2, 0, 1, 0.25, 0.75), mainDesign = WingDesign.of(6, 0, 1, 0.1, 0.9);
        WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(), tailDesign.write(), false, 0, Optional.ofNullable(sheet.surface())));
        helper.assertTrue(tailDesign.equals(sheet.design()), "the tail's design kept");
        // back to the main wing: no design yet; then one of its own
        helper.assertTrue(surface(player(helper, support), sheet, null) == null && sheet.surface() == null && sheet.design() == null, "back to the main wing, no design");
        WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(), mainDesign.write(), false, 0, Optional.ofNullable(sheet.surface())));
        // another panel of the tail brings the tail's design back; a main wing panel the main wing's
        helper.assertTrue(surface(player(helper, support), sheet, otherTailPanel) == null && tailDesign.equals(sheet.design()), "the tail's design is back: " + sheet.design());
        helper.assertTrue(surface(player(helper, support), sheet, mainPanel) == null && mainDesign.equals(sheet.design()), "and the main wing's: " + sheet.design());
        // a save made for the tail after another player switched the sheet away: kept for the tail, not shown here
        WingDesign tailDesign2 = WingDesign.of(2, 0, 1, 0.2, 0.8);
        helper.assertTrue(WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(), tailDesign2.write(), false, 0,
                Optional.of(otherTailPanel))) == null && mainDesign.equals(sheet.design()), "a raced save stays off the main wing");
        WingDiagramNetwork.Outcome racedApply = WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(),
                tailDesign2.write(), true, 0, Optional.of(otherTailPanel)));
        helper.assertTrue(racedApply != null && !racedApply.done() && racedApply.message().contains("changed"), "a raced Apply is refused: " + racedApply);
        // saved and loaded: the surface and the other surface's design
        surface(player(helper, support), sheet, tailPanel);
        helper.assertTrue(tailDesign2.equals(sheet.design()), "the raced save came back with the tail: " + sheet.design());
        WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(), tailDesign.write(), false, 0, Optional.of(tailPanel)));
        CompoundTag tag = new CompoundTag();
        sheet.save(tag);
        CompoundTag d = tag.getCompound("Diagram");
        helper.assertTrue(d.getIntArray("Surface").length == 3 && d.getList("Others", Tag.TAG_COMPOUND).size() == 1, "saved: " + d);
        tag.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity copy = (WingDiagramEntity) EntityType.loadEntityRecursive(tag, level, e -> e);
        helper.assertTrue(tailPanel.equals(copy.surface()) && tailDesign.equals(copy.design()), "loaded with its surface and design");
        copy.selectSurface(mainPanel, java.util.Objects::equals);
        helper.assertTrue(mainDesign.equals(copy.design()), "and the main wing's design kept for it: " + copy.design());
        // Apply on the tail: the tail reshaped, the main wing as it was
        Map<BlockPos, AeroPanelData> before = new HashMap<>();
        for (BlockPos p : wing) {
            before.put(p, ((AeroPanelBlockEntity) level.getBlockEntity(p)).getData());
        }
        WingDiagramNetwork.Outcome applied = WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(), tailDesign.write(), true, 0, Optional.ofNullable(sheet.surface())));
        helper.assertTrue(applied != null && applied.done(), "applied to the tail: " + applied);
        for (BlockPos p : tail) {
            helper.assertTrue(!((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(AeroPanelData.DEFAULT), "the tail panel at " + p + " reshaped");
        }
        before.forEach((p, data) -> helper.assertTrue(((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(data), "the main wing untouched"));
        // the picked tail panel broken: the sheet's surface is gone, not the main wing; Apply is refused
        level.removeBlock(support.offset(tailPanel), false);
        WingDiagramNetwork.Outcome goneApply = WingDiagramNetwork.handleDesign(player(helper, support), new WingDiagramNetwork.Design(sheet.getId(),
                tailDesign.write(), true, 0, Optional.of(tailPanel)));
        helper.assertTrue(goneApply != null && !goneApply.done() && goneApply.message().contains("gone"), "the surface gone: " + goneApply);
        before.forEach((p, data) -> helper.assertTrue(((AeroPanelBlockEntity) level.getBlockEntity(p)).getData().equals(data), "the main wing untouched"));
        // picking the tail again keeps the main wing's design for it
        helper.assertTrue(surface(player(helper, support), sheet, otherTailPanel) == null && sheet.design() == null, "the tail again");
        helper.assertTrue(surface(player(helper, support), sheet, null) == null && mainDesign.equals(sheet.design()), "the main wing's design survived");
        // with the flight turned a quarter, the tail lies beside the main wing across the span: one wing, nothing to pick
        helper.assertTrue(WingDiagramNetwork.handleSettings(player, new WingDiagramNetwork.Settings(sheet.getId(), 1)) == null, "turned");
        helper.assertTrue(surface(player(helper, support), sheet, otherTailPanel) == null && sheet.surface() == null
                && mainDesign.equals(sheet.design()), "the tail is the main wing now: " + sheet.surface());
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void thePickedSurfaceTurnsWithTheSheet(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(BlockPos.ZERO).above(40);
        BlockPos offset = new BlockPos(8, 1, -3);
        BlockPos kept = new BlockPos(-2, 0, 5);
        WingDesign d = WingDesign.of(2, 0, 1, 0.25, 0.75);
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                WingDiagramEntity sheet = new WingDiagramEntity(level, at, Direction.UP, Direction.NORTH);
                sheet.selectSurface(kept, java.util.Objects::equals);
                sheet.setDesign(d);
                sheet.selectSurface(offset, java.util.Objects::equals); // d kept for the other surface
                // as structure placement turns an entity: rotate, then mirror, in one tick
                sheet.rotate(rotation);
                sheet.mirror(mirror);
                BlockPos want = StructureTemplate.transform(offset, mirror, rotation, BlockPos.ZERO);
                helper.assertTrue(want.equals(sheet.surface()), rotation + ", " + mirror + ": " + sheet.surface() + " for " + want);
                sheet.selectSurface(StructureTemplate.transform(kept, mirror, rotation, BlockPos.ZERO), java.util.Objects::equals);
                helper.assertTrue(d.equals(sheet.design()), rotation + ", " + mirror + ": the kept design's surface turned too");
            }
        }
        // a newer Aerospace's sheet: its offsets turn with it as well
        WingDiagramEntity source = new WingDiagramEntity(level, at, Direction.UP, Direction.NORTH);
        source.selectSurface(offset, java.util.Objects::equals);
        CompoundTag tag = new CompoundTag();
        source.save(tag);
        tag.getCompound("Diagram").putInt("Version", 99);
        tag.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity newer = (WingDiagramEntity) EntityType.loadEntityRecursive(tag, level, e -> e);
        newer.rotate(Rotation.CLOCKWISE_90);
        CompoundTag again = new CompoundTag();
        newer.save(again);
        int[] v = again.getCompound("Diagram").getIntArray("Surface");
        helper.assertTrue(newer.hasKeptData() && v.length == 3 && new BlockPos(v[0], v[1], v[2]).equals(offset.rotate(Rotation.CLOCKWISE_90)),
                "a newer sheet's surface turned: " + java.util.Arrays.toString(v));
        // at most 8 other designs, the oldest going first, also when saved
        WingDiagramEntity many = new WingDiagramEntity(level, at, Direction.UP, Direction.NORTH);
        for (int k = 1; k <= 10; k++) {
            many.selectSurface(new BlockPos(k, 0, 0), java.util.Objects::equals);
            many.setDesign(WingDesign.of(1 + k * 0.125, 0, 1, 0, 1));
        }
        many.selectSurface(new BlockPos(11, 0, 0), java.util.Objects::equals);
        CompoundTag manyTag = new CompoundTag();
        many.save(manyTag);
        helper.assertTrue(manyTag.getCompound("Diagram").getList("Others", Tag.TAG_COMPOUND).size() == 8, "eight kept");
        many.selectSurface(new BlockPos(10, 0, 0), java.util.Objects::equals);
        helper.assertTrue(WingDesign.of(1 + 10 * 0.125, 0, 1, 0, 1).equals(many.design()), "the newest kept");
        many.selectSurface(new BlockPos(1, 0, 0), java.util.Objects::equals);
        helper.assertTrue(many.design() == null, "the oldest dropped");
        // a format 2 sheet's design was the main wing's
        WingDiagramEntity old = new WingDiagramEntity(level, at, Direction.UP, Direction.NORTH);
        old.setDesign(d);
        CompoundTag v2 = new CompoundTag();
        old.save(v2);
        v2.getCompound("Diagram").putInt("Version", 2);
        v2.getCompound("Diagram").remove("Surface");
        v2.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity migrated = (WingDiagramEntity) EntityType.loadEntityRecursive(v2, level, e -> e);
        helper.assertTrue(WingAssembly.MAIN.equals(migrated.surface()) && d.equals(migrated.design()), "a format 2 design stays the main wing's");
        // a sheet saved with the first marker, which the stream codec can't carry, reads with the one it can
        CompoundTag first = new CompoundTag();
        old.save(first);
        first.getCompound("Diagram").putIntArray("Surface", new int[] {0, WingAssembly.OLD_MAIN.getY(), 0});
        first.putUUID("UUID", UUID.randomUUID());
        WingDiagramEntity firstMarker = (WingDiagramEntity) EntityType.loadEntityRecursive(first, level, e -> e);
        helper.assertTrue(WingAssembly.MAIN.equals(firstMarker.surface()), "the first marker reads as the main wing's: " + firstMarker.surface());
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void theMainWingsMarkerSurvivesTheWire(GameTestHelper helper) {
        // payloads and synced data carry a surface with BlockPos.STREAM_CODEC, which packs y into 12 bits
        io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();
        WingDiagramNetwork.Design sent = new WingDiagramNetwork.Design(7, WingDesign.of(2, 0, 1, 0, 1).write(), true, 1, Optional.of(WingAssembly.MAIN));
        WingDiagramNetwork.Design.STREAM_CODEC.encode(buf, sent);
        WingDiagramNetwork.Design got = WingDiagramNetwork.Design.STREAM_CODEC.decode(buf);
        helper.assertTrue(got.surface().equals(Optional.of(WingAssembly.MAIN)), "a design payload keeps the marker: " + got.surface());
        var synced = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), helper.getLevel().registryAccess(),
                net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        net.minecraft.network.syncher.EntityDataSerializers.OPTIONAL_BLOCK_POS.codec().encode(synced, Optional.of(WingAssembly.MAIN));
        helper.assertTrue(net.minecraft.network.syncher.EntityDataSerializers.OPTIONAL_BLOCK_POS.codec().decode(synced).equals(Optional.of(WingAssembly.MAIN)),
                "synced data keeps the marker");
        io.netty.buffer.ByteBuf clear = io.netty.buffer.Unpooled.buffer();
        WingDiagramNetwork.ClearHeights.STREAM_CODEC.encode(clear, new WingDiagramNetwork.ClearHeights(3, 2, Optional.of(WingAssembly.MAIN)));
        helper.assertTrue(WingDiagramNetwork.ClearHeights.STREAM_CODEC.decode(clear).surface().equals(Optional.of(WingAssembly.MAIN)), "so does Clear heights");
        helper.succeed();
    }
}
