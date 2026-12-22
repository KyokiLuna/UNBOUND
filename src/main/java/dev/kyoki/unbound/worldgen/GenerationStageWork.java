package dev.kyoki.unbound.worldgen;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * In-flight work for one immutable generator/frame scope. A packed physical column
 * names one exact logical address only within that owning scope. Completed payloads
 * belong in the owner's bounded caches, never in this transient registry.
 *
 * Work runs on the requesting native worker. Dependencies run inline and strictly
 * descend the stage DAG; no child task is submitted to an occupied worker pool.
 */
final class GenerationStageWork {
    enum Stage { STARTS, BIOMES, CARVERS, METADATA, FEATURES, MERGED, LIGHT, POPULATION }
    private record Key(Stage stage, long chunk) { }
    private final Map<Key, CompletableFuture<Object>> active = new HashMap<>();
    private final ThreadLocal<Deque<Key>> stack = ThreadLocal.withInitial(ArrayDeque::new);

    <T> T get(Stage stage, long chunk, Supplier<T> build) {
        return getOrDefer(stage, chunk, build, null);
    }

    /**
     * A new owner still finishes synchronously. Only followers may receive a
     * read-only wait for the existing result, indicated by returning null.
     * Consume the wait inside the same parent stage, before publishing it.
     */
    <T> T getOrDefer(Stage stage, long chunk, Supplier<T> build, Consumer<Supplier<T>> defer) {
        Objects.requireNonNull(stage); Objects.requireNonNull(build);
        var key = new Key(stage, chunk);
        var path = stack.get();
        var parent = path.peek();
        if (parent != null && stage.ordinal() >= parent.stage().ordinal())
            throw new IllegalStateException("Generation dependency must descend stages: " + parent + " -> " + key);
        CompletableFuture<Object> result;
        boolean owner;
        synchronized (active) {
            result = active.get(key);
            owner = result == null;
            if (owner) { result = new CompletableFuture<>(); active.put(key, result); }
        }
        if (!owner) {
            if (defer == null) return await(result);
            var existing = result;
            defer.accept(() -> await(existing));
            return null;
        }
        path.push(key);
        try {
            T value = Objects.requireNonNull(build.get(), "Generation stages cannot complete with null");
            result.complete(value);
            return value;
        } catch (RuntimeException | Error failure) {
            result.completeExceptionally(failure);
            throw failure;
        } finally {
            path.pop();
            // An empty deque owns no stage or world. Retain it for this worker rather
            // than recreate/remove a thread-local for every independent stage.
            synchronized (active) { active.remove(key, result); }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T await(CompletableFuture<Object> result) {
        try { return (T)result.join(); }
        catch (CompletionException completed) {
            if (completed.getCause() instanceof RuntimeException failure) throw failure;
            if (completed.getCause() instanceof Error failure) throw failure;
            throw completed;
        }
    }

    boolean running(Stage stage, long chunk) {
        synchronized (active) { return active.containsKey(new Key(stage, chunk)); }
    }

    int inFlightCount() { synchronized (active) { return active.size(); } }
}
