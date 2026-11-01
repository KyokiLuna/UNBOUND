package dev.kyoki.unbound.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** The existing benchmark's native-only entry, without loading the production mod or its hooks. */
public final class NativeParityGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genVanillaParityWrite(TestContext context) {
        if (selected(context, "genVanillaParityWrite", "perf-write")) VanillaParityBenchmark.run(context, false);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void genVanillaParityReload(TestContext context) {
        if (selected(context, "genVanillaParityReload", "perf-reload")) VanillaParityBenchmark.run(context, true);
    }

    private static boolean selected(TestContext context, String name, String phase) {
        if (phase.equals(System.getProperty("unbound.test.phase")) && name.equals(System.getProperty("unbound.test.only"))) return true;
        System.out.println("UNBOUND_GAME_TEST_SKIPPED:" + name); context.complete(); return false;
    }
}
