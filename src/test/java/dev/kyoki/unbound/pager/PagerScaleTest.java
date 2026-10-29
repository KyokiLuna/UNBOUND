package dev.kyoki.unbound.pager;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Random;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * P2.5. One million chunk keys spread uniformly across +-10^30 are written, then read back from a fresh store.
 * Random keys land in (almost) distinct regions, so this is the worst case for file count and fan-out.
 * Needs about 4-5 GB of scratch disk (one filesystem block per region file) under build/slow, removed afterwards.
 */
@Tag("slow")
class PagerScaleTest {
    private static final int KEYS = Integer.getInteger("unbound.scale.keys", 1_000_000);
    private static final BigInteger RANGE = BigInteger.TEN.pow(30);
    private static final long SEED = 0x5343414c45L;
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    private static LogicalChunkKey key(Random r) {
        BigInteger span = RANGE.multiply(BigInteger.TWO).add(BigInteger.ONE);
        return new LogicalChunkKey(SPACE, new BigInteger(span.bitLength() + 8, r).mod(span).subtract(RANGE),
                new BigInteger(span.bitLength() + 8, r).mod(span).subtract(RANGE));
    }

    private static byte[] payload(Random r) {
        byte[] b = new byte[16 + r.nextInt(240)];
        r.nextBytes(b);
        return b;
    }

    @Test void oneMillionKeysAcrossPlusMinusTenToThirtyRoundTripExactly() throws IOException {
        Path root = Path.of("build/slow/scale-" + System.nanoTime());
        Files.createDirectories(root);
        var cfg = new PagerConfig(0, 32, PagerConfig.Durability.BATCH, 1);
        long payloadBytes = 0;
        long t0 = System.nanoTime();
        try {
            try (var store = new RegionColdStore(root, cfg)) {
                var r = new Random(SEED);
                for (int i = 0; i < KEYS; i++) {
                    var k = key(r);
                    byte[] p = payload(r);
                    payloadBytes += p.length;
                    store.write(k, p, 1);
                    if (i % 100_000 == 0) System.out.println("wrote " + i + " in " + (System.nanoTime() - t0) / 1_000_000_000 + "s");
                }
            }
            System.out.println("write phase " + (System.nanoTime() - t0) / 1_000_000_000 + "s");

            // Fan-out and overhead, measured on disk.
            long[] stats = new long[3]; // files, bytes, max entries in one directory
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (Files.isDirectory(p)) {
                        try (var entries = Files.list(p)) { stats[2] = Math.max(stats[2], entries.count()); }
                    } else if (p.toString().endsWith(".ubr")) {
                        stats[0]++; stats[1] += Files.size(p);
                    }
                }
            }
            System.out.println("regions=" + stats[0] + " maxDirEntries=" + stats[2] + " bytes=" + stats[1] + " payload=" + payloadBytes);
            assertTrue(stats[2] <= 4096, "directory with " + stats[2] + " entries");
            double overhead = (stats[1] - payloadBytes) / (double) KEYS;
            System.out.println("overhead/chunk=" + overhead);
            assertTrue(overhead <= 64, "overhead " + overhead + " bytes/chunk");
            assertTrue(stats[0] >= KEYS * 0.99, "keys must land in (nearly) distinct regions, got " + stats[0]);

            // Read everything back from a fresh store and compare exactly.
            long t1 = System.nanoTime();
            try (var store = new RegionColdStore(root, cfg)) {
                var r = new Random(SEED);
                for (int i = 0; i < KEYS; i++) {
                    var k = key(r);
                    byte[] expected = payload(r);
                    var got = store.read(k).orElse(null);
                    assertNotNull(got, "missing key #" + i);
                    assertTrue(Arrays.equals(expected, got.payload()), "payload mismatch at key #" + i);
                    if (i % 250_000 == 0) System.out.println("read " + i + " in " + (System.nanoTime() - t1) / 1_000_000_000 + "s");
                }
            }
        } finally {
            deleteTree(root);
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk.sorted(java.util.Comparator.reverseOrder())::iterator) Files.deleteIfExists(p);
        }
    }
}
