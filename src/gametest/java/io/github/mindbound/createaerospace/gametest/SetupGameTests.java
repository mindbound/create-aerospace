package io.github.mindbound.createaerospace.gametest;

import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.cockpit.Blueprints;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * The workspace's own checks: Aerospace loads together with its hard dependencies, and the compiler sees their
 * classes (the class literals below fail to compile if libs/ or its unpacked nested jars are missing).
 */
@GameTestHolder(CreateAerospace.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SetupGameTests {

    private SetupGameTests() {}

    /**
     * One main class of each hard dependency. A class literal loads the class without initialising it, so this
     * test also checks that the classes resolve at run time.
     */
    private static final List<Class<?>> DEPENDENCY_CLASSES = List.of(
            com.simibubi.create.Create.class,
            dev.ryanhcode.sable.neoforge.SableNeoForge.class,
            dev.ryanhcode.sable.api.SubLevelHelper.class,
            dev.eriksonn.aeronautics.neoforge.AeronauticsNeoForge.class,
            dev.simulated_team.simulated.neoforge.SimulatedNeoForge.class,
            com.copycatsplus.copycats.neoforge.CopycatsImpl.class,
            guideme.Guides.class,
            dev.mccastle91.createcontrolling.CreateControllingMod.class);

    @GameTest(template = "empty")
    public static void hardDependenciesAreLoaded(GameTestHelper helper) {
        helper.assertTrue(ModList.get().isLoaded(CreateAerospace.MOD_ID), "create_aerospace should be loaded");
        for (String id : CreateAerospace.HARD_DEPENDENCIES) {
            helper.assertTrue(ModList.get().isLoaded(id), id + " should be loaded");
        }
        helper.assertTrue(DEPENDENCY_CLASSES.size() == 8, "the dependency classes should resolve");
        helper.succeed();
    }

    /** All of Aerospace's items are in its own creative tab, once each, and in none of vanilla's. */
    @GameTest(template = "empty")
    public static void theCreativeTabHoldsEveryItem(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Item> ours = BuiltInRegistries.ITEM.stream().filter(SetupGameTests::isOurs).toList();
        CreativeModeTabs.tryRebuildTabContents(level.enabledFeatures(), false, level.registryAccess());
        for (CreativeModeTab tab : List.of(AerospaceRegistry.TAB.get(), BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.BUILDING_BLOCKS),
                BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.TOOLS_AND_UTILITIES), BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.REDSTONE_BLOCKS))) {
            List<Item> shown = tab.getDisplayItems().stream().map(ItemStack::getItem).filter(SetupGameTests::isOurs).toList();
            boolean own = tab == AerospaceRegistry.TAB.get();
            helper.assertTrue(own ? shown.size() == ours.size() && shown.containsAll(ours) && !ours.isEmpty() : shown.isEmpty(), tab.getDisplayName().getString() + " shows " + shown);
        }
        List<ItemStack> drawn = Blueprints.all(level.registryAccess());
        helper.assertTrue(drawn.size() == 5 && drawn.stream().allMatch(AerospaceRegistry.TAB.get()::contains), "a console drawn beforehand isn't in our tab");
        helper.succeed();
    }

    private static boolean isOurs(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(CreateAerospace.MOD_ID);
    }
}
