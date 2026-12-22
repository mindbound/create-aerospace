package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramNetwork;
import io.github.mindbound.createaerospace.wing.WingAssembly;
import io.github.mindbound.createaerospace.wing.WingDesign;
import io.github.mindbound.createaerospace.wing.WingPanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;

@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingDiagramDropGameTests {

    private WingDiagramDropGameTests() {}

    private static CompoundTag held(WingDiagramEntity sheet) {
        CompoundTag tag = new CompoundTag();
        sheet.addAdditionalSaveData(tag);
        CompoundTag diagram = tag.getCompound("Diagram");
        diagram.remove("Facing");
        diagram.remove("Orientation");
        return diagram;
    }

    private static List<ItemEntity> items(ServerLevel level, BlockPos near) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(near).inflate(4),
                e -> e.isAlive() && e.getItem().is(AerospaceRegistry.WING_DIAGRAM.get()));
    }

    /** The item as a chest gives it back after a reload. */
    private static ItemStack saved(ServerLevel level, ItemStack stack) {
        return ItemStack.parse(level.registryAccess(), stack.save(level.registryAccess())).orElseThrow();
    }

    private static WingDiagramEntity hang(ServerPlayer player, BlockPos panel, ItemStack stack) {
        return hang(player, panel, Direction.UP, stack);
    }

    private static WingDiagramEntity hang(ServerPlayer player, BlockPos on, Direction face, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack.copy());
        AerospaceRegistry.WING_DIAGRAM.get().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(on).relative(face, 0.5), face, on, false)));
        List<WingDiagramEntity> found = player.serverLevel().getEntitiesOfClass(WingDiagramEntity.class, new AABB(on.relative(face)));
        if (found.size() != 1) {
            throw new IllegalStateException("one sheet expected: " + found.size());
        }
        return found.getFirst();
    }

    @GameTest(template = "panel_field", timeoutTicks = 200)
    public static void aSheetABearingLeavesBehindDropsWithWhatItHolds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(4, 250, 4); // above the other tests' wings, beyond any gathering reach
        helper.setBlock(base, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(BlockStateProperties.FACING, Direction.UP));
        place(helper, base.above(), frame(Direction.UP, 0, false));
        BlockPos panel = helper.absolutePos(base.above());
        WingDesign first = WingDesign.of(6, 0, 1, 0.1, 0.9), shown = WingDesign.of(2, 0, 1, 0.25, 0.75);
        WingDiagramEntity sheet = new WingDiagramEntity(level, panel.above(), Direction.UP, Direction.EAST);
        sheet.setTurns(3);
        sheet.setDesign(first);
        sheet.selectSurface(new BlockPos(8, 0, 0), Objects::equals); // `first` is now kept for the default surface
        sheet.setDesign(shown);
        level.addFreshEntity(sheet);
        CompoundTag before = held(sheet);

        MechanicalBearingBlockEntity bearing = (MechanicalBearingBlockEntity) level.getBlockEntity(helper.absolutePos(base));
        bearing.assemble();
        helper.assertTrue(bearing.getMovedContraption() != null && level.getBlockState(panel).isAir() && !sheet.isRemoved(),
                "the bearing takes the panel and leaves the sheet in the air");
        for (int k = 0; k < 101; k++) { // at once: without power the bearing puts the panel back in a few ticks
            sheet.tick();
        }
        helper.assertTrue(sheet.isRemoved(), "its support check (every 101 ticks) drops it");
        List<ItemEntity> dropped = items(level, panel);
        helper.assertTrue(dropped.size() == 1, "one item: " + dropped.size());
        ItemStack stack = saved(level, dropped.getFirst().getItem());
        dropped.getFirst().discard();
        bearing.disassemble();
        helper.assertTrue(level.getBlockState(panel).is(AerospaceRegistry.AERO_PANEL.get()), "the panel is back");

        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "aerospace_test"));
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(panel.getX() + 0.5, panel.getY(), panel.getZ() - 1.5, 0, 30);
        WingDiagramEntity again = hang(player, panel, stack);
        helper.assertTrue(held(again).equals(before), "turns, designs and surface are back: " + held(again) + " for " + before);
        helper.assertTrue(again.getPos().equals(panel.above()) && again.orientation() == Direction.SOUTH && !again.getUUID().equals(sheet.getUUID()),
                "hung where and how the player hung it: " + again.getPos() + ", " + again.orientation());

        // by hand, in survival and in creative
        for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
            player.setGameMode(mode);
            again.skipAttackInteraction(player);
            List<ItemEntity> broken = items(level, panel);
            helper.assertTrue(again.isRemoved() && broken.size() == 1 && broken.getFirst().getItem().has(DataComponents.ENTITY_DATA),
                    mode + ": the item keeps the design");
            stack = saved(level, broken.getFirst().getItem());
            broken.getFirst().discard();
            again = hang(player, panel, stack);
            helper.assertTrue(held(again).equals(before), mode + ": and gives it back");
        }
        again.discard();
        // a sheet that holds nothing: a plain item in survival, none in creative
        WingDiagramEntity plain = hang(player, panel, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get()));
        plain.skipAttackInteraction(player);
        helper.assertTrue(plain.isRemoved() && items(level, panel).isEmpty(), "creative: nothing drops from a plain sheet");
        player.setGameMode(GameType.SURVIVAL);
        hang(player, panel, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get())).skipAttackInteraction(player);
        List<ItemEntity> bare = items(level, panel);
        helper.assertTrue(bare.size() == 1 && ItemStack.isSameItemSameComponents(bare.getFirst().getItem(),
                new ItemStack(AerospaceRegistry.WING_DIAGRAM.get())), "survival: a plain, stackable item");
        bare.getFirst().discard();
        // a newer Aerospace's data, which this one can't read, goes along too
        WingDiagramEntity newer = hang(player, panel, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get()));
        CompoundTag tag = newer.saveWithoutId(new CompoundTag());
        tag.getCompound("Diagram").putInt("Version", 99);
        tag.getCompound("Diagram").putString("Future", "kept");
        newer.load(tag);
        newer.skipAttackInteraction(player);
        ItemStack unread = saved(level, items(level, panel).getFirst().getItem());
        items(level, panel).forEach(ItemEntity::discard);
        WingDiagramEntity back = hang(player, panel, unread);
        helper.assertTrue(newer.isRemoved() && back.hasKeptData() && held(back).getString("Future").equals("kept"), "a newer sheet's data: " + held(back));
        helper.succeed();
    }

    // ---- a sheet moved along its craft ----------------------------------------------------------------------------------

    private static final WingDesign MAIN = WingDesign.of(6, 0, 1, 0.25, 0.75), TAIL = WingDesign.of(2, 0, 1, 0.25, 0.75), FIN = WingDesign.of(3, 0, 1, 0.5, 1).withSide(1);

    /** The surface a sheet shows on the craft of the test below, and whether its design is that surface's. */
    private static String shows(WingDiagramEntity sheet) {
        WingPanels.Snapshot s = WingPanels.gather(sheet.level(), sheet.getPos().relative(sheet.getDirection().getOpposite()));
        WingAssembly.Layout l = WingAssembly.layout(s.panels(), WingAssembly.turned(WingAssembly.defaultWake(s.panels()), sheet.turns()));
        int wing = WingAssembly.surfaceWing(l, s.panels(), sheet.surface());
        WingDesign d = sheet.design();
        return (wing < 0 ? "none" : wing == l.reference() ? "main" : l.isUpright(s.panels(), wing) ? "fin" : "tail")
                + (d == null ? "" : d.equals(MAIN) ? " main" : d.equals(TAIL) ? " tail" : d.equals(FIN) ? " fin" : " " + d);
    }

    /** A new one each time: the sheets' payloads are rate limited by player. */
    private static ServerPlayer player(ServerLevel level, BlockPos near) {
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "aerospace_test"));
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(near.getX() + 0.5, near.getY(), near.getZ() - 1.5, 0, 30);
        return player;
    }

    private static void save(ServerPlayer player, WingDiagramEntity sheet, WingDesign d) {
        WingDiagramNetwork.handleDesign(player, new WingDiagramNetwork.Design(sheet.getId(), d.write(), false, sheet.turns(), Optional.ofNullable(sheet.surface())));
    }

    @GameTest(template = "panel_field", timeoutTicks = 200)
    public static void aSheetMovedAlongItsCraftKeepsEachSurfacesDesign(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // a wing, a stone boom behind it, a tailplane at its end and a fin on it; and another such craft over it
        BlockPos base = new BlockPos(6, 320, 12); // above the other tests' wings, beyond any gathering reach
        for (int up : new int[] {0, 14}) {
            for (int z = -6; z <= 5; z++) {
                place(helper, base.offset(0, up, z), frame(Direction.UP, 0, false));
            }
            for (int x = 1; x <= 7; x++) {
                helper.setBlock(base.offset(x, up, 0), Blocks.STONE);
            }
            for (int z = -2; z <= 1; z++) {
                place(helper, base.offset(8, up, z), frame(Direction.UP, 0, false));
            }
            for (int y = 1; y <= 3; y++) {
                place(helper, base.offset(6, up + y, 0), frame(Direction.SOUTH, 0, false));
            }
        }
        BlockPos boom = helper.absolutePos(base.offset(3, 0, 0));
        Map<BlockPos, String> kinds = new LinkedHashMap<>();
        kinds.put(helper.absolutePos(base.offset(0, 0, 2)), "main");
        kinds.put(helper.absolutePos(base.offset(8, 0, 1)), "tail");
        kinds.put(helper.absolutePos(base.offset(6, 2, 0)), "fin");
        Map<String, WingDesign> designs = Map.of("main", MAIN, "tail", TAIL, "fin", FIN);
        List<BlockPos> places = new ArrayList<>(kinds.keySet());
        places.add(boom);
        ServerPlayer player = player(level, boom);
        ItemStack plain = new ItemStack(AerospaceRegistry.WING_DIAGRAM.get());
        java.util.function.BiFunction<BlockPos, ItemStack, WingDiagramEntity> hanging = (on, stack) -> hang(player, on, "fin".equals(kinds.get(on)) ? Direction.NORTH : Direction.UP, stack);
        java.util.function.BiConsumer<WingDiagramEntity, BlockPos> pick = (sheet, panel) -> {
            // as the screen asks: no offset for the surface a sheet without one shows
            BlockPos on = sheet.getPos().relative(sheet.getDirection().getOpposite());
            String first = "tail".equals(kinds.get(on)) ? "tail" : "main";
            WingDiagramNetwork.Outcome o = WingDiagramNetwork.handleSurface(player(level, boom), new WingDiagramNetwork.Surface(sheet.getId(),
                    Optional.of(panel.subtract(on)).filter(p -> !kinds.get(panel).equals(first))));
            helper.assertTrue(o == null, "picked: " + o);
        };
        java.util.function.Function<WingDiagramEntity, ItemStack> take = sheet -> {
            sheet.skipAttackInteraction(player);
            List<ItemEntity> items = items(level, sheet.getPos());
            helper.assertTrue(items.size() == 1, "one item: " + items.size());
            ItemStack stack = saved(level, items.getFirst().getItem());
            items.getFirst().discard();
            return stack;
        };
        for (BlockPos from : places) {
            String own = kinds.getOrDefault(from, "main");
            WingDiagramEntity empty = hanging.apply(from, plain);
            helper.assertTrue(shows(empty).equals(own), "a new sheet on " + own + ": " + shows(empty));
            pick.accept(empty, places.get(1));
            empty.setTurns(2);
            helper.assertTrue(ItemStack.isSameItemSameComponents(take.apply(empty), plain), "nothing designed: a plain item");
            for (BlockPos to : places) {
                for (BlockPos last : kinds.keySet()) {
                    // the surface it starts on designed by itself, then all of them; `last` is the one shown at the end
                    WingDiagramEntity sheet = hanging.apply(from, plain);
                    save(player, sheet, designs.get(own));
                    for (Map.Entry<BlockPos, String> e : kinds.entrySet()) {
                        pick.accept(sheet, e.getKey());
                        save(player, sheet, designs.get(e.getValue()));
                    }
                    pick.accept(sheet, last);
                    WingDiagramEntity moved = hanging.apply(to, take.apply(sheet));
                    String what = "from " + from.subtract(boom) + " to " + to.subtract(boom) + ", showing the " + kinds.get(last) + ": ", kind = kinds.get(last);
                    helper.assertTrue(shows(moved).equals(kind + " " + kind), what + shows(moved));
                    for (BlockPos p : kinds.keySet()) {
                        pick.accept(moved, p);
                        helper.assertTrue(shows(moved).equals(kinds.get(p) + " " + kinds.get(p)), what + "then the " + kinds.get(p) + ": " + shows(moved));
                    }
                    moved.discard();
                }
                // one design, never picked: the design of the surface it hung on
                WingDiagramEntity sheet = hanging.apply(from, plain);
                save(player, sheet, designs.get(own));
                WingDiagramEntity moved = hanging.apply(to, take.apply(sheet));
                helper.assertTrue(shows(moved).equals(own + " " + own), "from " + from.subtract(boom) + " to " + to.subtract(boom) + ", one design: " + shows(moved));
                moved.discard();
            }
        }
        // the tail's panel broken from under its sheet: the design is still not the wing's, picked by its block (again) or never
        for (boolean picked : new boolean[] {false, true}) {
            BlockPos tail = places.get(1);
            WingDiagramEntity sheet = hanging.apply(tail, plain);
            if (picked) {
                pick.accept(sheet, places.getFirst());
                pick.accept(sheet, tail);
            }
            save(player, sheet, TAIL);
            BlockState panel = level.getBlockState(tail);
            level.setBlockAndUpdate(tail, Blocks.AIR.defaultBlockState());
            WingDiagramEntity moved = hanging.apply(boom, take.apply(sheet));
            helper.assertTrue(shows(moved).equals("none tail"), "from a broken panel" + (picked ? ", picked: " : ": ") + shows(moved));
            level.setBlockAndUpdate(tail, panel);
            helper.assertTrue(shows(moved).equals("tail tail"), "the panel is back: " + shows(moved));
            moved.discard();
        }
        // on another craft its surfaces are found as far from the sheet as they were
        WingDiagramEntity away = hanging.apply(boom, plain);
        pick.accept(away, places.get(1));
        save(player, away, TAIL);
        WingDiagramEntity there = hanging.apply(boom.above(14), take.apply(away));
        helper.assertTrue(shows(there).equals("tail tail"), "on another craft: " + shows(there));
        there.discard();
        // the item's turns, unless the craft's other sheets have theirs
        WingDiagramEntity sheet = hanging.apply(boom, plain);
        save(player, sheet, MAIN);
        sheet.setTurns(2);
        ItemStack turned = take.apply(sheet);
        WingDiagramEntity alone = hanging.apply(boom, turned);
        helper.assertTrue(alone.turns() == 2, "its own turns: " + alone.turns());
        alone.discard();
        hanging.apply(places.getFirst(), plain).setTurns(1);
        WingDiagramEntity joined = hanging.apply(boom, turned);
        helper.assertTrue(joined.turns() == 1, "the craft's turns: " + joined.turns());
        helper.succeed();
    }

    /** A 24-wide wing, a stone boom behind it and a 4-wide tail 18 blocks back: on the ground no sheet at the tail sees the wing. */
    private static List<BlockPos> longCraft(GameTestHelper helper, BlockPos base) {
        List<BlockPos> blocks = new ArrayList<>();
        for (int z = -12; z < 12; z++) {
            place(helper, base.offset(0, 0, z), frame(Direction.UP, 0, false));
            blocks.add(helper.absolutePos(base.offset(0, 0, z)));
        }
        for (int x = 1; x < 18; x++) {
            helper.setBlock(base.offset(x, 0, 0), Blocks.STONE);
            blocks.add(helper.absolutePos(base.offset(x, 0, 0)));
        }
        for (int z = -2; z < 2; z++) {
            place(helper, base.offset(18, 0, z), frame(Direction.UP, 0, false));
            blocks.add(helper.absolutePos(base.offset(18, 0, z)));
        }
        return blocks;
    }

    /** Takes a sheet down, on a craft too, and gives its item. */
    private static ItemStack take(ServerLevel level, WingDiagramEntity sheet) {
        SubLevel craft = Sable.HELPER.getContaining(sheet);
        BlockPos at = craft == null ? sheet.getPos() : BlockPos.containing(craft.logicalPose().transformPosition(sheet.position()));
        sheet.skipAttackInteraction(player(level, at));
        List<ItemEntity> items = items(level, at);
        if (items.size() != 1) {
            throw new IllegalStateException("one item expected: " + items.size());
        }
        ItemStack stack = saved(level, items.getFirst().getItem());
        items.getFirst().discard();
        return stack;
    }

    @GameTest(template = "panel_field", timeoutTicks = 200)
    public static void aTailsDesignStaysTheTailsWhereNoWingWasSeen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(1, 270, 12);
        longCraft(helper, base);
        ItemStack plain = new ItemStack(AerospaceRegistry.WING_DIAGRAM.get());
        for (int from : new int[] {18, 17}) { // on the tail, on the boom before it
            BlockPos on = helper.absolutePos(base.offset(from, 0, 0)), boom = helper.absolutePos(base.offset(8, 0, 0));
            WingDiagramEntity sheet = hang(player(level, on), on, Direction.UP, plain);
            save(player(level, on), sheet, TAIL);
            WingDiagramEntity moved = hang(player(level, boom), boom, Direction.UP, take(level, sheet));
            helper.assertTrue(shows(moved).equals("tail tail"), "the tail's design from " + from + ": " + shows(moved));
            moved.discard();
            // and the wing's, by way of that block
            sheet = hang(player(level, boom), boom, Direction.UP, plain);
            save(player(level, boom), sheet, MAIN);
            moved = hang(player(level, on), on, Direction.UP, take(level, sheet));
            helper.assertTrue(shows(moved).equals("none main"), "the wing's design at " + from + ": " + shows(moved));
            sheet = hang(player(level, boom), boom, Direction.UP, take(level, moved));
            helper.assertTrue(shows(sheet).equals("main main"), "and back: " + shows(sheet));
            sheet.discard();
        }
        // the tail two deep and nearer: its front row still sees the wing (which gets the main wing's marker there), its back row doesn't
        for (int z = -2; z < 2; z++) {
            helper.setBlock(base.offset(18, 0, z), Blocks.AIR);
            place(helper, base.offset(16, 0, z), frame(Direction.UP, 0, false));
            place(helper, base.offset(17, 0, z), frame(Direction.UP, 0, false));
        }
        place(helper, base.offset(15, 1, 0), frame(Direction.SOUTH, 0, false));
        BlockPos boom = helper.absolutePos(base.offset(8, 0, 0)), front = helper.absolutePos(base.offset(16, 0, 0)), back = front.east();
        for (boolean both : new boolean[] {false, true}) { // the wing's design alone, then kept while the tail is shown
            WingDiagramEntity sheet = hang(player(level, boom), boom, Direction.UP, plain);
            save(player(level, boom), sheet, MAIN);
            if (both) {
                WingDiagramNetwork.handleSurface(player(level, boom), new WingDiagramNetwork.Surface(sheet.getId(), Optional.of(new BlockPos(8, 0, 0))));
                save(player(level, boom), sheet, TAIL);
            }
            sheet = hang(player(level, front), front, Direction.UP, take(level, sheet));
            helper.assertTrue(shows(sheet).equals(both ? "tail tail" : "main main"), "on the tail's front row: " + shows(sheet));
            sheet = hang(player(level, back), back, Direction.UP, take(level, sheet));
            helper.assertTrue(shows(sheet).equals(both ? "main tail" : "none main"), "on its back row: " + shows(sheet)); // the only wing seen there
            if (both) { // another surface picked there puts the tail's design away, and only that
                WingDiagramNetwork.handleSurface(player(level, back), new WingDiagramNetwork.Surface(sheet.getId(), Optional.of(new BlockPos(-2, 1, 0))));
                helper.assertTrue(shows(sheet).equals("fin"), "the fin: " + shows(sheet));
            }
            sheet = hang(player(level, boom), boom, Direction.UP, take(level, sheet));
            WingDiagramNetwork.handleSurface(player(level, boom), new WingDiagramNetwork.Surface(sheet.getId(), Optional.empty()));
            helper.assertTrue(shows(sheet).equals("main main"), "the wing's design back on the boom: " + shows(sheet));
            sheet.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "panel_field", timeoutTicks = 200)
    public static void aSheetsItemKeepsItsSurfaceAboard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = new BlockPos(1, 370, 12);
        List<BlockPos> blocks = longCraft(helper, base);
        BlockPos boom = helper.absolutePos(base.offset(2, 0, 0)), lo = helper.absolutePos(base.offset(0, 0, -12)), hi = helper.absolutePos(base.offset(18, 0, 11));
        WingDiagramEntity sheet = hang(player(level, boom), boom, Direction.UP, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get()));
        WingDiagramNetwork.handleSurface(player(level, boom), new WingDiagramNetwork.Surface(sheet.getId(), Optional.of(new BlockPos(16, 0, 0))));
        save(player(level, boom), sheet, TAIL);
        ItemStack[] item = {take(level, sheet)};
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, boom, blocks, new BoundingBox3i(lo.getX(), lo.getY(), lo.getZ(), hi.getX(), hi.getY(), hi.getZ()));
        helper.runAfterDelay(5, () -> {
            // the block it was taken from on the ground, then along the craft, last further than a sheet sees on the ground
            for (int x : new int[] {2, 1, 18}) {
                BlockPos on = craft.getPlot().getCenterBlock().offset(x - 2, 0, 0);
                WingDiagramEntity aboard = hang(player(level, boom), on, Direction.UP, item[0]);
                helper.assertTrue(shows(aboard).equals("tail tail"), "aboard at " + x + ": " + shows(aboard) + " " + aboard.surface());
                item[0] = take(level, aboard);
            }
        });
        helper.runAfterDelay(30, helper::succeed);
    }
}
