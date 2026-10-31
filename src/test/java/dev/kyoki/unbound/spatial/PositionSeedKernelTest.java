package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class PositionSeedKernelTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void capturedHeaderPreservesAcceptedSignedAndSymbolicSeedIdentities() {
        var atlas = new GenerationAtlas(-992771L, SPACE, 2);
        long[] seeds = {Long.MIN_VALUE, -129, -128, -1, 0, 127, 128, 255, Long.MAX_VALUE};
        for (var base : new ExactInteger[]{ExactInteger.ZERO, ExactInteger.parse("10^100"), ExactInteger.parse("2^(10^100)").negate()}) {
            var origin = new SimulationOrigin(SPACE, base, base.negate());
            var vertical = new VerticalOrigin(base, 3);
            var captured = atlas.positionSeeds(origin, vertical);
            for (long source : seeds) for (long salt : seeds) for (int offset : new int[]{-513, -1, 0, 127, 512})
                assertEquals(atlas.seed(origin, vertical, source, salt, offset, -offset, offset + 1),
                        captured.seed(source, salt, offset, -offset, offset + 1));
        }
    }

    @Test void simultaneousWorkersCannotShareMutableDigestState() throws Exception {
        var atlas = new GenerationAtlas(71, SPACE, 2);
        var origin = new SimulationOrigin(SPACE, ExactInteger.parse("2^(10^100)"), ExactInteger.of(-73));
        var vertical = new VerticalOrigin(ExactInteger.of(-7), 5);
        var captured = atlas.positionSeeds(origin, vertical);
        var pool = Executors.newFixedThreadPool(4);
        try {
            var work = new ArrayList<Callable<Void>>();
            for (int worker = 0; worker < 4; worker++) {
                int id = worker;
                work.add(() -> {
                    for (int i = 0; i < 256; i++) {
                        long source = Long.MIN_VALUE + i, salt = 127L + id;
                        assertEquals(atlas.seed(origin, vertical, source, salt, i, -i, id), captured.seed(source, salt, i, -i, id));
                    }
                    return null;
                });
            }
            for (var result : pool.invokeAll(work)) result.get();
        } finally { pool.shutdownNow(); }
    }
}
