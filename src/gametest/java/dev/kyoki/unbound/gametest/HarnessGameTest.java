package dev.kyoki.unbound.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;

/** Proves the headless GameTest run boots a server and executes tests. Not evidence of anything else. */
public class HarnessGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void serverBootsAndRunsTests(TestContext context) {
        context.complete();
    }
}
