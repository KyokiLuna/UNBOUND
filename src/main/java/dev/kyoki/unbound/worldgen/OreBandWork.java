package dev.kyoki.unbound.worldgen;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;

/** Only private builds may run concurrently. The recipient thread still owns all writes. */
final class OreBandWork {
    private OreBandWork() { }

    static void run(GenerationContext context, Executor workers, List<Runnable> builds) {
        var pool = ForkJoinTask.getPool();
        if (pool == null || pool != workers || pool.getParallelism() == 1 || builds.size() < 2) {
            for (var build : builds) context.run(build);
            return;
        }
        // ForkJoinTask.join may execute unrelated generation inside our thread-local frame
        // and native recursion guard. FutureTask.run claims only this batch's work, once.
        var tasks = new ArrayList<FutureTask<Void>>(builds.size());
        for (var build : builds) tasks.add(new FutureTask<>(() -> context.run(build), null));
        for (int i = tasks.size() - 1; i > 0; i--) {
            try { workers.execute(tasks.get(i)); }
            catch (RejectedExecutionException stopping) { break; } // Caller drains even during shutdown.
        }
        // Claim every queued task before waiting. A saturated pool needs no additional worker.
        for (var task : tasks) task.run();
        Throwable failure = null;
        boolean interrupted = false;
        for (var task : tasks) {
            for (;;) {
                try { task.get(); break; }
                catch (InterruptedException e) { interrupted = true; }
                catch (ExecutionException e) {
                    if (failure == null) failure = e.getCause();
                    break;
                }
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (failure instanceof RuntimeException exception) throw exception;
        if (failure instanceof Error error) throw error;
        if (failure != null) throw new IllegalStateException("Ore preparation failed", failure);
    }
}
