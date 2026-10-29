package dev.kyoki.unbound.pager;

import static dev.kyoki.unbound.pager.PagerTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P2.1: tier transitions preserve bytes exactly; invalid transitions are rejected. */
class PagerTierTest {
    @TempDir Path dir;

    private Pager open(long budget) throws IOException {
        return new Pager(new RegionColdStore(dir, config(budget, 1)), config(budget, 1));
    }

    @Test void hotWarmColdHotReturnsByteIdenticalData() throws IOException {
        var random = new Random(1);
        var k = key(5, -7);
        byte[] data = payload(random, 4000);
        try (var pager = open(0)) { // budget 0: warm entries are evicted straight to cold
            assertEquals(Residency.ABSENT, pager.residency(k));
            var first = pager.activate(k);
            assertTrue(first.payload().isEmpty());
            assertEquals(Residency.HOT, pager.residency(k));
            pager.deactivate(k, data, false);
            assertEquals(Residency.COLD, pager.residency(k));
            var back = pager.activate(k);
            assertEquals(Residency.COLD, back.from());
            assertArrayEquals(data, back.payload().orElseThrow());
        }
    }

    @Test void warmResidencyIsReportedAndReturnsIdenticalBytes() throws IOException {
        var k = key(0, 0);
        byte[] data = payload(new Random(2), 100);
        try (var pager = open(1 << 20)) {
            pager.activate(k);
            pager.deactivate(k, data, false);
            assertEquals(Residency.WARM, pager.residency(k));
            var back = pager.activate(k);
            assertEquals(Residency.WARM, back.from());
            assertArrayEquals(data, back.payload().orElseThrow());
        }
    }

    @Test void dataSurvivesCloseAndReopenAtHugeKeys() throws IOException {
        var random = new Random(3);
        var keys = new ArrayList<dev.kyoki.unbound.spatial.LogicalChunkKey>();
        var data = new ArrayList<byte[]>();
        try (var pager = open(1 << 20)) {
            for (int i = 0; i < 50; i++) {
                var k = key(new BigInteger(300, random).multiply(i % 2 == 0 ? BigInteger.ONE : BigInteger.ONE.negate()), new BigInteger(200, random));
                byte[] d = payload(random, 1 + random.nextInt(3000));
                pager.activate(k); pager.deactivate(k, d, false);
                keys.add(k); data.add(d);
            }
        } // close flushes warm -> cold
        try (var pager = open(1 << 20)) {
            for (int i = 0; i < keys.size(); i++) {
                assertEquals(Residency.COLD, pager.residency(keys.get(i)));
                assertArrayEquals(data.get(i), pager.activate(keys.get(i)).payload().orElseThrow());
            }
        }
    }

    @Test void invalidTransitionsAreRejected() throws IOException {
        var k = key(1, 1);
        try (var pager = open(1 << 20)) {
            assertThrows(IllegalStateException.class, () -> pager.deactivate(k, new byte[1], false)); // ABSENT -> deactivate
            pager.activate(k);
            assertThrows(IllegalStateException.class, () -> pager.activate(k));                        // HOT -> activate
            pager.deactivate(k, new byte[]{1}, false);
            assertThrows(IllegalStateException.class, () -> pager.deactivate(k, new byte[1], false)); // WARM -> deactivate
            pager.flush();
            assertEquals(Residency.WARM, pager.residency(k));                                         // flush keeps it cached, clean
        }
        var closed = open(0);
        closed.close();
        assertThrows(IllegalStateException.class, () -> closed.activate(k));
    }

    @Test void overwritingKeepsOnlyTheLatestValueAcrossTiers() throws IOException {
        var k = key(-3, 9);
        var random = new Random(4);
        byte[] last = null;
        try (var pager = open(10)) {
            for (int i = 0; i < 40; i++) {
                pager.activate(k);
                last = payload(random, 1 + random.nextInt(500));
                pager.deactivate(k, last, false);
            }
        }
        try (var pager = open(10)) {
            assertArrayEquals(last, pager.activate(k).payload().orElseThrow());
        }
    }

    @Test void payloadsAreCopiedNotAliased() throws IOException {
        var k = key(2, 2);
        byte[] data = {1, 2, 3};
        try (var pager = open(1 << 20)) {
            pager.activate(k);
            pager.deactivate(k, data, false);
            data[0] = 99;
            assertArrayEquals(new byte[]{1, 2, 3}, pager.activate(k).payload().orElseThrow());
        }
    }

    @Test void twoOwnersCannotOpenTheSameStore() throws IOException {
        try (var first = open(0)) {
            assertThrows(IOException.class, () -> new RegionColdStore(dir, config(0, 1)));
            assertNotNull(first);
        }
        assertDoesNotThrow(() -> open(0).close()); // released on close
    }

    @Test void ioFailureSurfacesAsUncheckedAndNeverHidesLoss() throws IOException {
        // Covered in depth by WarmCacheBudgetTest; here: reading through a closed store is refused, not silent.
        var store = new RegionColdStore(dir, config(0, 1));
        var pager = new Pager(store, config(0, 1));
        store.close();
        assertThrows(IllegalStateException.class, () -> pager.activate(key(1, 1)));
    }
}
