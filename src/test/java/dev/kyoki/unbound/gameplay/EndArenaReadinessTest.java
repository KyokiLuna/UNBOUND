package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class EndArenaReadinessTest {
    @Test void discoveryCannotStartWithAnyMissingColumnOrAssumeLastTicksReadiness() {
        var expected = new HashSet<ChunkPos>();
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) expected.add(new ChunkPos(x, z));
        var seen = new HashSet<ChunkPos>();
        assertTrue(LogicalEndFight.ready(true, (x, z) -> seen.add(new ChunkPos(x, z))));
        assertEquals(expected, seen);
        for (var missing : expected) {
            assertFalse(LogicalEndFight.ready(true, (x, z) -> x != missing.x || z != missing.z));
        }
    }

    @Test void warmFightChecksTheNativeRowAndCenterWithoutRescanningTheSquare() {
        var seen = new HashSet<ChunkPos>();
        assertTrue(LogicalEndFight.ready(false, (x, z) -> seen.add(new ChunkPos(x, z))));
        assertEquals(18, seen.size());
        assertTrue(seen.contains(new ChunkPos(0, 0)));
        for (int x = -8; x <= 8; x++) assertTrue(seen.contains(new ChunkPos(x, 8)));
        for (var missing : seen)
            assertFalse(LogicalEndFight.ready(false, (x, z) -> x != missing.x || z != missing.z));
    }

    @Test void anUnreadyColumnYieldsImmediatelyAndTheNextTickCanRetry() {
        for (boolean scan : new boolean[]{false, true}) {
            var calls = new AtomicInteger();
            assertFalse(LogicalEndFight.ready(scan, (x, z) -> calls.incrementAndGet() < 3));
            assertEquals(3, calls.get());
            assertTrue(LogicalEndFight.ready(scan, (x, z) -> true));
        }
    }
}
