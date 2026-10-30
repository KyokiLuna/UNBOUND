package dev.kyoki.unbound.gametest;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.ServerLightingProvider;
import net.minecraft.server.world.ServerWorld;

/** Test-only native queue barrier: no relighting, replacement light data or ticket changes. */
public final class GenerationLightBarrier {
    private static final Method ENQUEUE;
    private static final Object BEFORE, AFTER;

    static {
        try {
            // ServerLightingProvider.Stage is package-private. Putting an Invoker's mixin config in
            // its native package would make Mixin reject ordinary classes from that same package.
            Class<?> stage = Class.forName("net.minecraft.server.world.ServerLightingProvider$Stage");
            ENQUEUE = ServerLightingProvider.class.getDeclaredMethod("enqueue", int.class, int.class, stage, Runnable.class);
            ENQUEUE.setAccessible(true);
            Object before = null, after = null;
            for (Object value : stage.getEnumConstants()) {
                if (((Enum<?>) value).name().equals("PRE_UPDATE")) before = value;
                if (((Enum<?>) value).name().equals("POST_UPDATE")) after = value;
            }
            if (before == null || after == null) throw new IllegalStateException("Native light stages are missing");
            BEFORE = before; AFTER = after;
        } catch (ReflectiveOperationException failure) { throw new ExceptionInInitializerError(failure); }
    }

    private GenerationLightBarrier() { }

    /** Native per-key FIFO retains prior checks; POST_UPDATE executes after the real light solve. */
    public static CompletableFuture<Void> afterNeighborhood(ServerWorld world, int cx, int cz) {
        var provider = world.getChunkManager().getLightingProvider();
        var completed = new ArrayList<CompletableFuture<Void>>();
        for (int z = cz - 1; z <= cz + 1; z++) for (int x = cx - 1; x <= cx + 1; x++) {
            var future = new CompletableFuture<Void>();
            enqueue(provider, x, z, AFTER, () -> future.complete(null));
            completed.add(future);
        }
        return CompletableFuture.allOf(completed.toArray(CompletableFuture[]::new));
    }

    public static void awaitNeighborhood(ServerWorld world, int cx, int cz) {
        if (!world.getServer().isOnThread()) throw new IllegalStateException("Light snapshots require the native server thread");
        var future = afterNeighborhood(world, cx, cz);
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
        // ThreadExecutor.runTasks is the native blocking-future pump, rather than joining the main
        // thread while its chunk/lighting tasks still need to run (ServerChunkManager:202-224).
        world.getServer().runTasks(() -> {
            if (future.isDone()) return true;
            if (System.nanoTime() > deadline) throw new IllegalStateException("Native light barrier did not complete");
            world.getChunkManager().getLightingProvider().tick();
            world.getChunkManager().executeQueuedTasks();
            return future.isDone();
        });
        future.join();
    }

    static void beforeUpdates(ServerWorld world, int cx, int cz, Runnable action) {
        enqueue(world.getChunkManager().getLightingProvider(), cx, cz, BEFORE, action);
    }

    private static void enqueue(ServerLightingProvider provider, int cx, int cz, Object stage, Runnable action) {
        try { ENQUEUE.invoke(provider, cx, cz, stage, action); }
        catch (IllegalAccessException failure) { throw new IllegalStateException("Cannot access the native test light queue", failure); }
        catch (InvocationTargetException failure) { throw new IllegalStateException("Native test light queue rejected a task", failure.getCause()); }
    }
}
