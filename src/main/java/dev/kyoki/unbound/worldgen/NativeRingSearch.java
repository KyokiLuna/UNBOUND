package dev.kyoki.unbound.worldgen;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.world.gen.chunk.placement.ConcentricRingsStructurePlacement;

/** One demand signal per placement in a logical world's native calculator.
 * Logical starts and locate use LogicalStrongholds. Other consumers still get the
 * original native search, noise configuration, seed, list and failure on demand. */
public final class NativeRingSearch<K> {
    public interface Access {
        void unbound$deferRings();
        boolean unbound$pendingRing(ConcentricRingsStructurePlacement placement);
    }

    private final ConcurrentHashMap<K, CompletableFuture<Void>> waiting = new ConcurrentHashMap<>();

    public <V> CompletableFuture<V> defer(K placement, Supplier<CompletableFuture<V>> search) {
        var start = new CompletableFuture<Void>();
        var result = start.thenCompose(ignored -> search.get());
        // Vanilla's placement map also keeps the last entry for a shared placement.
        waiting.put(placement, start);
        return result;
    }

    public boolean pending(K placement) { return waiting.containsKey(placement); }

    public void request(K placement) {
        var start = waiting.remove(placement);
        if (start != null) start.complete(null);
    }
}
