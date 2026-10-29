package dev.kyoki.unbound.worldgen;

import java.util.function.Function;

/** Marks only schedulers belonging to the logical generator; loaded queues retain their existing execution order. */
public interface LogicalTickScheduler<T> {
    void unbound$logical();
    void unbound$normalizeFresh(Function<T, String> names);
}
