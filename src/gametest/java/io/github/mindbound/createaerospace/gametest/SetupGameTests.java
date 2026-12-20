package io.github.mindbound.createaerospace.gametest;

import io.github.mindbound.createaerospace.CreateAerospace;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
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
            com.copycatsplus.copycats.neoforge.CopycatsImpl.class);

    @GameTest(template = "empty")
    public static void hardDependenciesAreLoaded(GameTestHelper helper) {
        helper.assertTrue(ModList.get().isLoaded(CreateAerospace.MOD_ID), "create_aerospace should be loaded");
        for (String id : CreateAerospace.HARD_DEPENDENCIES) {
            helper.assertTrue(ModList.get().isLoaded(id), id + " should be loaded");
        }
        helper.assertTrue(DEPENDENCY_CLASSES.size() == 6, "the dependency classes should resolve");
        helper.succeed();
    }
}
