package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.*;
import java.util.Random;
import java.util.stream.Stream;

final class PagerTestSupport {
    static final SpaceId SPACE = new SpaceId("unbound:overworld");
    private PagerTestSupport() { }

    static LogicalChunkKey key(long x, long z) { return new LogicalChunkKey(SPACE, BigInteger.valueOf(x), BigInteger.valueOf(z)); }
    static LogicalChunkKey key(BigInteger x, BigInteger z) { return new LogicalChunkKey(SPACE, x, z); }

    static byte[] payload(Random random, int length) {
        byte[] b = new byte[length];
        random.nextBytes(b);
        return b;
    }

    static PagerConfig config(long warmBudget, int version) {
        return new PagerConfig(warmBudget, 16, PagerConfig.Durability.SYNC, version);
    }

    static long dirBytes(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().endsWith(".ubr")).mapToLong(p -> {
                try { return Files.size(p); } catch (IOException e) { throw new RuntimeException(e); }
            }).sum();
        }
    }

    static long regionFiles(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) { return s.filter(p -> p.toString().endsWith(".ubr")).count(); }
    }
}
