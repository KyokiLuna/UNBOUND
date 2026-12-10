package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.io.UncheckedIOException;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class GenerationDemandPinsTest {
    @Test void activeNativeAttemptsRetainBothSidesOfASignedBucketEdge() {
        var pins = new GenerationDemandPins();
        var cache = new GenerationPayloadCache<Long, String>(1, 1024, String::length);
        var writes = new AtomicInteger();
        long first = ChunkPos.toLong(-49, -32);
        long adjacent = ChunkPos.toLong(-15, -32);
        long owner = ChunkPos.toLong(-32, -32);
        try (var earlier = pins.open(owner); var otherAttempt = pins.open(owner)) {
            pins.publish(cache, first, "neighbor", GenerationDemandPins.CARVERS_REACH, value -> writes.incrementAndGet());
            assertEquals(0, writes.get());
            assertEquals("neighbor", cache.get(first));

            earlier.close();
            pins.publish(cache, adjacent, "overflow", GenerationDemandPins.CARVERS_REACH, value -> writes.incrementAndGet());
            assertEquals(1, writes.get());
            assertEquals("neighbor", cache.get(first));
            assertNull(cache.get(adjacent));
        }

        pins.retainBacked(cache, adjacent, "overflow", GenerationDemandPins.CARVERS_REACH);
        assertNull(cache.get(first));
        assertEquals("overflow", cache.get(adjacent));
        assertEquals(1, writes.get());
    }

    @Test void failedIncomingWritePreservesProtectedInputAndCanBeRetried() {
        var pins = new GenerationDemandPins();
        var cache = new GenerationPayloadCache<Long, String>(1, 1024, String::length);
        long first = ChunkPos.toLong(7, 7), incoming = ChunkPos.toLong(8, 7);
        try (var attempt = pins.open(first)) {
            pins.publish(cache, first, "active", GenerationDemandPins.BIOME_REACH,
                    value -> fail("supported active input had space in memory"));
            assertThrows(UncheckedIOException.class, () -> pins.publish(cache, incoming, "other",
                    GenerationDemandPins.BIOME_REACH, value -> { throw new UncheckedIOException(new java.io.IOException("disk full")); }));
            assertNull(cache.get(incoming));
            assertEquals("active", cache.get(first));
        }

        var writes = new AtomicInteger();
        pins.publish(cache, incoming, "other", GenerationDemandPins.BIOME_REACH, value -> writes.incrementAndGet());
        assertEquals(1, writes.get(), "unscoped publishers still finish the original write-through");
        assertNull(cache.get(first));
        assertEquals("other", cache.get(incoming));
    }

    @Test void anActiveRootOnlyLendsUnbackedSpaceToItsActualStageClosure() {
        var pins = new GenerationDemandPins();
        var cache = new GenerationPayloadCache<Long, String>(4, 2048, String::length);
        long owner = ChunkPos.toLong(31, -33);
        long atBiomeEdge = ChunkPos.toLong(49, -51);
        var writes = new AtomicInteger();
        try (var attempt = pins.open(owner)) {
            pins.publish(cache, atBiomeEdge, "biome", GenerationDemandPins.BIOME_REACH,
                    value -> fail("an active BIOMES source at the verified distance may remain resident"));
            pins.publish(cache, atBiomeEdge, "carvers", GenerationDemandPins.CARVERS_REACH, value -> writes.incrementAndGet());
            assertEquals(1, writes.get());
            assertEquals("carvers", cache.get(atBiomeEdge));
        }
    }
}
