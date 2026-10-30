package dev.kyoki.unbound.gametest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.test.GameTest;
import net.minecraft.test.GameTestState;
import net.minecraft.test.TestContext;
import net.minecraft.util.BlockRotation;

/** Proves the headless GameTest run boots a server and executes tests. Not evidence of anything else. */
public class HarnessGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void serverBootsAndRunsTests(TestContext context) {
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 2000000)
    public void activeFixtureLeaseDoesNotExpire(TestContext context) {
        if (RebaseHarness.skip(context, "activeFixtureLeaseDoesNotExpire", "single", "verify")) return;
        RebaseHarness.run(context, List.of(() -> {
            // TestContext:60 owns the actual native state; a fresh, unregistered state
            // is sufficient to attempt admission without running a second fixture.
            Field nativeTest = TestContext.class.getDeclaredField("test");
            nativeTest.setAccessible(true);
            GameTestState active = (GameTestState) nativeTest.get(context);
            GameTestState contender = new GameTestState(active.getTestFunction(), BlockRotation.NONE, context.getWorld());
            Field guard = RebaseHarness.class.getDeclaredField("LOCK_GUARD");
            Field owner = RebaseHarness.class.getDeclaredField("lockOwner");
            Field touched = RebaseHarness.class.getDeclaredField("lockTouched");
            guard.setAccessible(true); owner.setAccessible(true); touched.setAccessible(true);
            Method acquire = Arrays.stream(RebaseHarness.class.getDeclaredMethods())
                    .filter(method -> method.getName().equals("acquire") && method.getParameterCount() == 1)
                    .findFirst().orElseThrow();
            acquire.setAccessible(true);
            synchronized (guard.get(null)) {
                Object originalOwner = owner.get(null);
                long originalTouched = touched.getLong(null);
                context.assertTrue(originalOwner != null && !active.isCompleted(), "the real active fixture must hold the harness lease");
                try {
                    touched.setLong(null, System.nanoTime() - TimeUnit.MINUTES.toNanos(6));
                    boolean stolen = (boolean) acquire.invoke(null, contender);
                    context.assertTrue(!stolen, "an unfinished native fixture must keep its lease after a long generation step");
                    context.assertTrue(owner.get(null) == originalOwner, "attempted admission must preserve the active owner");
                } finally {
                    owner.set(null, originalOwner);
                    touched.setLong(null, originalTouched);
                }
            }
            return true;
        }));
    }
}
