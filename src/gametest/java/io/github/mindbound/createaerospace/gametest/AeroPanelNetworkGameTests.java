package io.github.mindbound.createaerospace.gametest;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits.EdgeAxis;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelEdits.Surface;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHistory;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork.Edit;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork.Op;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.frame;
import static io.github.mindbound.createaerospace.gametest.AeroPanelShapingGameTests.place;

/**
 * The aero panel's payload handlers, called as a client's payload would reach them, with mock players: the wrench,
 * reach (on the ground and on a Sable craft), rejected values, the rate limit, and strokes becoming one undo step.
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AeroPanelNetworkGameTests {

    private AeroPanelNetworkGameTests() {}

    private static final BlockPos BASE = new BlockPos(4, 2, 4);

    static ServerPlayer playerWithWrench(GameTestHelper helper, BlockPos near) {
        // a fake player: a mock player in the level gets other mods' payloads, which its test connection refuses
        ServerPlayer player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "aerospace_test"));
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(near)).add(0, 0, -2);
        player.moveTo(at.x, at.y, at.z, 0, 30);
        player.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", "wrench"))));
        return player;
    }

    @GameTest(template = "panel_field")
    public static void editsNeedAWrenchReachAndRealPoints(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, BASE, frame(Direction.UP, 0, false));
        BlockPos pos = panel.getBlockPos();
        ServerPlayer player = playerWithWrench(helper, BASE);

        AeroPanelNetwork.Handled ok = AeroPanelNetwork.handleEdit(player, new Edit(1, List.of(
                Op.height(pos, 4, 4, Surface.UPPER, true, 0.8), Op.edge(pos, 8, 2, EdgeAxis.U, 0.2))));
        helper.assertTrue(!ok.dropped() && ok.accepted() == 2 && ok.rejected() == 0 && Math.abs(panel.getShape().upper(4, 4) - 0.8) < 1e-3,
                "edits from a player with a wrench in reach apply: " + ok);

        AeroPanelNetwork.Handled bad = AeroPanelNetwork.handleEdit(player, new Edit(2, List.of(
                new Op(pos, (byte) 9, (byte) 1, (byte) 1, (byte) 0, false, 0.5f, Op.ANY_FRAME),
                new Op(pos, Op.HEIGHT, (byte) 1, (byte) 1, (byte) 7, false, 0.5f, Op.ANY_FRAME),
                new Op(pos, Op.HEIGHT, (byte) 20, (byte) 1, (byte) 0, false, 0.5f, Op.ANY_FRAME),
                new Op(pos, Op.HEIGHT, (byte) 1, (byte) 1, (byte) 0, false, Float.NaN, Op.ANY_FRAME),
                new Op(pos.above(), Op.HEIGHT, (byte) 1, (byte) 1, (byte) 0, false, 0.5f, Op.ANY_FRAME),
                Op.height(pos, 1, 1, Surface.UPPER, false, 0.5).forFrame(frame(Direction.UP, 1, false)))));
        helper.assertTrue(!bad.dropped() && bad.rejected() == 6 && bad.result().changes().isEmpty(),
                "unknown kinds, surfaces, points, values, non-panels and a panel in another frame are rejected: " + bad);
        AeroPanelNetwork.Handled framed = AeroPanelNetwork.handleEdit(player, new Edit(2, List.of(
                Op.height(pos, 1, 1, Surface.UPPER, false, 0.5).forFrame(panel.getBlockState()))));
        helper.assertTrue(framed.accepted() == 1 && framed.rejected() == 0, "an edit for the panel's own frame applies: " + framed);

        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        AeroPanelNetwork.Handled noWrench = AeroPanelNetwork.handleEdit(player, new Edit(3, List.of(Op.height(pos, 4, 4, Surface.UPPER, false, 0.2))));
        helper.assertTrue(noWrench.dropped() && "no wrench in hand".equals(noWrench.reason()), "no wrench, no edit: " + noWrench);

        ServerPlayer far = playerWithWrench(helper, BASE);
        far.moveTo(far.getX() + 30, far.getY(), far.getZ());
        AeroPanelNetwork.Handled tooFar = AeroPanelNetwork.handleEdit(far, new Edit(4, List.of(Op.height(pos, 4, 4, Surface.UPPER, false, 0.2))));
        helper.assertTrue(!tooFar.dropped() && tooFar.accepted() == 0 && tooFar.rejected() == 1, "out of reach, rejected: " + tooFar);
        helper.succeed();
    }

    @GameTest(template = "panel_field")
    public static void playersAreRateLimited(GameTestHelper helper) {
        AeroPanelBlockEntity panel = place(helper, BASE, frame(Direction.UP, 0, false));
        ServerPlayer player = playerWithWrench(helper, BASE);
        int accepted = 0;
        int dropped = 0;
        for (int k = 0; k < 300; k++) { // all in one tick
            AeroPanelNetwork.Handled h = AeroPanelNetwork.handleEdit(player,
                    new Edit(5, List.of(Op.height(panel.getBlockPos(), 4, 4, Surface.UPPER, false, 0.5 + (k % 5) / 100.0))));
            if (h.dropped()) {
                dropped++;
            } else {
                accepted++;
            }
        }
        helper.assertTrue(accepted == AeroPanelNetwork.BUCKET && dropped == 300 - AeroPanelNetwork.BUCKET,
                "one tick takes a full bucket of edits and drops the rest: " + accepted + " accepted, " + dropped + " dropped");
        helper.runAfterDelay(10, () -> {
            AeroPanelNetwork.Handled h = AeroPanelNetwork.handleEdit(player,
                    new Edit(6, List.of(Op.height(panel.getBlockPos(), 4, 4, Surface.UPPER, false, 0.7))));
            helper.assertTrue(!h.dropped(), "the bucket refills over ticks: " + h);
            helper.succeed();
        });
    }

    @GameTest(template = "panel_field")
    public static void strokesBecomeOneUndoStep(GameTestHelper helper) {
        AeroPanelBlockEntity a = place(helper, BASE, frame(Direction.UP, 0, false));
        AeroPanelBlockEntity b = place(helper, BASE.east(), frame(Direction.UP, 1, true));
        ServerPlayer player = playerWithWrench(helper, BASE);
        var before = new ArrayList<>(List.of(a.getData(), b.getData()));
        for (int k = 0; k < 5; k++) {
            AeroPanelNetwork.handleEdit(player, new Edit(42, List.of(Op.height(a.getBlockPos(), 8, 4, Surface.UPPER, true, 0.6 + k / 20.0))));
        }
        AeroPanelHistory history = AeroPanelHistory.of(player.getUUID());
        helper.assertTrue(history.undoSteps() == 1, "five payloads of one stroke are one step, got " + history.undoSteps());
        AeroPanelNetwork.Handled undone = AeroPanelNetwork.handleHistory(player, new AeroPanelNetwork.History(false));
        helper.assertTrue(undone.accepted() == 2 && a.getData().equals(before.get(0)) && b.getData().equals(before.get(1)),
                "undo takes the whole stroke back from both panels: " + undone);
        AeroPanelNetwork.handleEdit(player, new Edit(43, List.of(Op.height(a.getBlockPos(), 2, 2, Surface.UPPER, false, 0.9))));
        AeroPanelNetwork.handleEdit(player, new Edit(44, List.of(Op.height(a.getBlockPos(), 3, 3, Surface.UPPER, false, 0.9))));
        helper.assertTrue(history.undoSteps() == 2 && history.redoSteps() == 0, "two strokes are two steps, and redo is cleared");
        helper.succeed();
    }

    /** A panel on a Sable craft is edited by its plot position, in reach of a player standing by the craft. */
    @GameTest(template = "panel_field")
    public static void editsReachPanelsOnACraft(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        place(helper, BASE, frame(Direction.UP, 0, false));
        BlockPos at = helper.absolutePos(BASE);
        ServerSubLevel craft = SubLevelAssemblyHelper.assembleBlocks(level, at, List.of(at),
                new BoundingBox3i(at.getX(), at.getY(), at.getZ(), at.getX(), at.getY(), at.getZ()));
        ServerPlayer player = playerWithWrench(helper, BASE);
        helper.runAfterDelay(3, () -> {
            BoundingBox3ic plot = craft.getPlot().getBoundingBox();
            BlockPos onCraft = null;
            for (BlockPos p : BlockPos.betweenClosed(plot.minX(), plot.minY(), plot.minZ(), plot.maxX(), plot.maxY(), plot.maxZ())) {
                if (level.getBlockEntity(p) instanceof AeroPanelBlockEntity) {
                    onCraft = p.immutable();
                }
            }
            helper.assertTrue(onCraft != null, "the panel should be on the craft");
            helper.assertTrue(player.distanceToSqr(Vec3.atCenterOf(onCraft)) < 100, "Sable measures the distance to the craft where it is");
            AeroPanelNetwork.Handled h = AeroPanelNetwork.handleEdit(player, new Edit(7, List.of(Op.height(onCraft, 4, 4, Surface.UPPER, true, 0.9))));
            helper.assertTrue(!h.dropped() && h.accepted() == 1 && h.result().changes().size() == 1,
                    "the panel on the craft is in reach and takes the edit: " + h);
        });
        helper.runAfterDelay(25, helper::succeed);
    }
}
