package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.schematics.SchematicExport;
import com.simibubi.create.content.schematics.SchematicItem;
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity;
import com.simibubi.create.content.schematics.packet.SchematicPlacePacket;
import com.simibubi.create.foundation.utility.CreatePaths;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.diagram.WingDiagramEntity;
import io.github.mindbound.createaerospace.wing.WingDesign;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;

/**
 * Wing diagrams in Create's schematics, through Create's own code: exported, then printed at once by a creative player
 * (its packet) and shot by a real schematicannon out of a chest, turned and mirrored.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WingSchematicGameTests {

    private WingSchematicGameTests() {}

    private static final String FIELD = "panel_field";
    private static final String OWNER = "create_aerospace_gametest";
    /** The exported box's low corner: two panels in a row, a stone block, a sheet on, under and beside them. */
    private static final BlockPos ORIGIN = new BlockPos(4, 1, 3);

    private static WingDiagramEntity hang(GameTestHelper helper, BlockPos support, Direction facing, BlockPos panel) {
        BlockPos on = helper.absolutePos(support);
        WingDiagramEntity sheet = new WingDiagramEntity(helper.getLevel(), on.relative(facing), facing, Direction.EAST);
        sheet.setDesign(WingDesign.of(3, 0, 1, 0.25, 0.75));                                // kept for the default surface
        sheet.selectSurface(helper.absolutePos(panel).subtract(on), Objects::equals);
        sheet.setDesign(WingDesign.of(2, 0, 1, 0.125, 1));                                  // the one shown
        sheet.setTurns(1);
        helper.getLevel().addFreshEntity(sheet);
        helper.assertTrue(sheet.survives(), "the original hangs, facing " + facing);
        return sheet;
    }

    /** The little craft in the world, its three sheets. */
    private static List<WingDiagramEntity> build(GameTestHelper helper) {
        BlockPos a = ORIGIN.offset(0, 1, 1), b = a.south(), stone = a.offset(2, 0, 0);
        place(helper, a, frame(Direction.UP, 0, false));
        place(helper, b, frame(Direction.UP, 0, false));
        helper.setBlock(stone, Blocks.STONE);
        return List.of(hang(helper, a, Direction.UP, b), hang(helper, b, Direction.DOWN, a), hang(helper, stone, Direction.NORTH, b));
    }

    private static ItemStack export(GameTestHelper helper, String file, BlockPos anchor, Rotation rotation, Mirror mirror) {
        SchematicExport.SchematicExportResult saved = SchematicExport.saveSchematic(CreatePaths.UPLOADED_SCHEMATICS_DIR.resolve(OWNER),
                file, true, helper.getLevel(), helper.absolutePos(ORIGIN), helper.absolutePos(ORIGIN.offset(2, 2, 2)));
        helper.assertTrue(saved != null, "Create's export should save the craft");
        ItemStack schematic = SchematicItem.create(helper.getLevel(), saved.fileName(), OWNER);
        schematic.set(AllDataComponents.SCHEMATIC_DEPLOYED, true);
        schematic.set(AllDataComponents.SCHEMATIC_ANCHOR, anchor);
        schematic.set(AllDataComponents.SCHEMATIC_ROTATION, rotation);
        schematic.set(AllDataComponents.SCHEMATIC_MIRROR, mirror);
        return schematic;
    }

    private static CompoundTag diagram(WingDiagramEntity sheet) {
        return sheet.saveWithoutId(new CompoundTag()).getCompound("Diagram");
    }

    /** Every original has one printed copy where its cell lands, hanging, turned as the blocks are, with all its data. */
    private static List<WingDiagramEntity> assertPrinted(GameTestHelper helper, List<WingDiagramEntity> originals, BlockPos anchor,
                                                         Rotation rotation, Mirror mirror, String how) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(ORIGIN);
        return originals.stream().map(o -> {
            String what = how + " " + rotation + " " + mirror + ", the sheet facing " + o.getDirection() + ": ";
            BlockPos cell = anchor.offset(StructureTemplate.transform(o.getPos().subtract(origin), mirror, rotation, BlockPos.ZERO));
            List<WingDiagramEntity> there = level.getEntitiesOfClass(WingDiagramEntity.class, new AABB(cell), e -> e.getPos().equals(cell));
            helper.assertTrue(there.size() == 1, what + there.size() + " in its place");
            WingDiagramEntity copy = there.get(0);
            helper.assertTrue(!copy.getUUID().equals(o.getUUID()), what + "an id of its own");
            helper.assertTrue(copy.getDirection() == rotation.rotate(mirror.mirror(o.getDirection()))
                    && copy.orientation() == rotation.rotate(mirror.mirror(o.orientation())), what + "faces " + copy.getDirection() + ", top " + copy.orientation());
            helper.assertTrue(copy.survives(), what + "it hangs on its block");
            helper.assertTrue(copy.turns() == (mirror == Mirror.NONE ? o.turns() : Math.floorMod(-o.turns(), 4)), what + "turns " + copy.turns());
            helper.assertTrue(o.design() != null && o.design().equals(copy.design()), what + "the design " + copy.design());
            BlockPos surface = copy.surface();
            helper.assertTrue(StructureTemplate.transform(o.surface(), mirror, rotation, BlockPos.ZERO).equals(surface)
                    && level.getBlockEntity(cell.relative(copy.getDirection().getOpposite()).offset(surface)) instanceof AeroPanelBlockEntity,
                    what + "the surface is the copied panel: " + surface);
            helper.assertTrue(diagram(o).getList("Others", Tag.TAG_COMPOUND).size() == 1
                    && diagram(o).get("Others").equals(diagram(copy).get("Others")), what + "the other surface's design");
            return copy;
        }).toList();
    }

    @GameTest(template = FIELD, timeoutTicks = 200)
    public static void sheetsSurviveACreativePrint(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<WingDiagramEntity> originals = build(helper);
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "aerospace_test"));
        player.setGameMode(GameType.CREATIVE);
        BlockPos anchor = helper.absolutePos(new BlockPos(14, 1, 14));
        List<WingDiagramEntity> last = List.of();
        for (Rotation rotation : Rotation.values()) {
            for (Mirror mirror : Mirror.values()) {
                last.forEach(WingDiagramEntity::discard);
                for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-3, 0, -3), anchor.offset(3, 3, 3))) {
                    level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                }
                new SchematicPlacePacket(export(helper, "wing_diagram_print.nbt", anchor, rotation, mirror)).handle(player);
                last = assertPrinted(helper, originals, anchor, rotation, mirror, "printed");
            }
        }
        List<WingDiagramEntity> copies = last;
        // a hanging entity looks for its support on its 101st tick
        helper.runAfterDelay(105, () -> {
            helper.assertTrue(copies.stream().noneMatch(WingDiagramEntity::isRemoved), "the last copy still hangs after its support check");
            helper.succeed();
        });
    }

    @GameTest(template = FIELD, timeoutTicks = 400)
    public static void aSchematicannonShootsSheets(GameTestHelper helper) {
        List<WingDiagramEntity> originals = build(helper);
        BlockPos anchor = helper.absolutePos(new BlockPos(14, 1, 14));
        Rotation rotation = Rotation.CLOCKWISE_90;
        Mirror mirror = Mirror.LEFT_RIGHT;
        BlockPos at = new BlockPos(20, 1, 20);
        helper.setBlock(at.east(), Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(at.east());
        chest.setItem(0, new ItemStack(AerospaceRegistry.AERO_PANEL_ITEM.get(), 3));
        chest.setItem(1, new ItemStack(Items.STONE, 2));
        ItemStack designed = new ItemStack(AerospaceRegistry.WING_DIAGRAM.get()); // isn't paper to print on
        CompoundTag holds = new CompoundTag();
        holds.putString("id", EntityType.getKey(originals.getFirst().getType()).toString());
        holds.put("Diagram", diagram(originals.getFirst()));
        designed.set(DataComponents.ENTITY_DATA, CustomData.of(holds));
        chest.setItem(2, designed.copy());
        chest.setItem(3, new ItemStack(AerospaceRegistry.WING_DIAGRAM.get(), 3));
        helper.setBlock(at, AllBlocks.SCHEMATICANNON.get());
        SchematicannonBlockEntity cannon = helper.getBlockEntity(at);
        cannon.inventory.setStackInSlot(4, new ItemStack(Items.GUNPOWDER));
        cannon.inventory.setStackInSlot(0, export(helper, "wing_diagram_cannon.nbt", anchor, rotation, mirror));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(cannon.statusMsg.equals("ready"), "the cannon loads the schematic: " + cannon.statusMsg))
                .thenExecute(() -> {
                    helper.assertTrue(cannon.checklist.required.getInt(AerospaceRegistry.WING_DIAGRAM.get()) == 3, "three sheets on the checklist");
                    cannon.state = SchematicannonBlockEntity.State.RUNNING; // the screen's play button
                })
                .thenWaitUntil(() -> helper.assertTrue(cannon.statusMsg.equals("finished") && cannon.flyingBlocks.isEmpty(),
                        "the cannon finishes: " + cannon.statusMsg + ", missing " + cannon.missingItem))
                .thenExecute(() -> {
                    assertPrinted(helper, originals, anchor, rotation, mirror, "shot");
                    for (Item item : List.of(AerospaceRegistry.AERO_PANEL_ITEM.get(), Items.STONE, AerospaceRegistry.WING_DIAGRAM.get())) {
                        helper.assertTrue(chest.countItem(item) == 1, item + ": one each is used, " + chest.countItem(item) + " left of one more");
                    }
                    helper.assertTrue(ItemStack.matches(chest.getItem(2), designed), "the designed sheet stays in the chest");
                })
                .thenIdle(105)
                .thenExecute(() -> assertPrinted(helper, originals, anchor, rotation, mirror, "after its support check, shot"))
                .thenSucceed();
    }

    /**
     * Create's quill writes a schematic file from the client's level (only "convert immediately" has the server write it),
     * so the client's copy of a sheet, made from the spawn packet and the synced data, has to save all the server's does.
     */
    @GameTest(template = FIELD)
    public static void theClientsCopyOfASheetSavesAllOfIt(GameTestHelper helper) {
        for (WingDiagramEntity sheet : build(helper)) {
            WingDiagramEntity client = Objects.requireNonNull(AerospaceRegistry.WING_DIAGRAM_ENTITY.get().create(helper.getLevel()));
            client.recreateFromPacket((ClientboundAddEntityPacket) sheet.getAddEntityPacket(null)); // the tracker isn't used
            client.getEntityData().assignValues(Objects.requireNonNull(sheet.getEntityData().getNonDefaultValues()));
            helper.assertTrue(client.getPos().equals(sheet.getPos()) && diagram(client).equals(diagram(sheet)),
                    "the client would save " + diagram(client) + " of " + diagram(sheet));
        }
        helper.succeed();
    }
}
