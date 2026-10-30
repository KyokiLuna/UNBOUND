package dev.kyoki.unbound.pager;

import static dev.kyoki.unbound.pager.PagerTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.LogicalAnvilAddress;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.HexFormat;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Byte-level recovery guarantees of the region log: torn tails, salvage, identity, compaction, atomic creation. */
class RegionLogRecoveryTest {
    @TempDir Path dir;

    private static byte[] digest(long x, long z) { return HexFormat.of().parseHex(LogicalAnvilAddress.of(key(x, z)).digest()); }

    private RegionLog log() throws IOException { return RegionLog.open(dir.resolve("r.ubr"), digest(0, 0)); }

    @Test void tornTailAtEveryByteOffsetYieldsTheCompleteOldValue() throws IOException {
        var random = new Random(1);
        byte[] oldValue = payload(random, 300), newValue = payload(random, 500), other = payload(random, 77);
        var l = log();
        l.put(1, other, 1, true);
        l.put(0, oldValue, 1, true);
        long committed = Files.size(l.path);
        l.put(0, newValue, 1, true);
        long full = Files.size(l.path);
        byte[] bytes = Files.readAllBytes(l.path);
        for (long cut = committed; cut < full; cut++) {
            Files.write(l.path, java.util.Arrays.copyOf(bytes, (int) cut));
            var r = RegionLog.open(l.path, digest(0, 0));
            assertArrayEquals(oldValue, r.read(0).orElseThrow().payload(), "cut=" + cut);
            assertArrayEquals(other, r.read(1).orElseThrow().payload());
            assertEquals(committed, r.validLength());
        }
        Files.write(l.path, bytes); // not torn: complete new value
        assertArrayEquals(newValue, RegionLog.open(l.path, digest(0, 0)).read(0).orElseThrow().payload());
    }

    @Test void garbageAfterTheCommittedPrefixIsIgnoredAndTruncatedBeforeNextAppend() throws IOException {
        var random = new Random(2);
        var l = log();
        l.put(5, payload(random, 100), 1, true);
        long committed = Files.size(l.path);
        Files.write(l.path, payload(random, 999), StandardOpenOption.APPEND);
        var r = RegionLog.open(l.path, digest(0, 0));
        assertEquals(committed, r.validLength());
        byte[] fresh = payload(random, 50);
        r.put(6, fresh, 1, true);
        assertEquals(committed + RegionLog.RECORD_HEADER_BYTES + RegionLog.BODY_META_BYTES + 50, Files.size(r.path), "torn tail was removed, not buried");
        var again = RegionLog.open(l.path, digest(0, 0));
        assertArrayEquals(fresh, again.read(6).orElseThrow().payload());
        assertTrue(again.read(5).isPresent());
        assertFalse(again.salvaged());
    }

    @Test void midFileCorruptionIsSalvagedPreservedAndRewritten() throws IOException {
        var random = new Random(3);
        var l = log();
        byte[] a = payload(random, 200), b = payload(random, 200), c = payload(random, 200);
        l.put(1, a, 1, true); long afterA = Files.size(l.path);
        l.put(2, b, 1, true); long afterB = Files.size(l.path);
        l.put(3, c, 1, true);
        byte[] bytes = Files.readAllBytes(l.path);
        bytes[(int) afterA + 40] ^= 0x5A;              // bit rot inside record B's payload
        Files.write(l.path, bytes);
        var r = RegionLog.open(l.path, digest(0, 0));
        assertTrue(r.salvaged());
        assertArrayEquals(a, r.read(1).orElseThrow().payload());
        assertTrue(r.read(2).isEmpty(), "the corrupted record is dropped, not returned wrong");
        assertArrayEquals(c, r.read(3).orElseThrow().payload(), "records after the damage are not lost");
        r.put(9, new byte[]{1}, 1, true);               // first write rewrites the region
        assertTrue(Files.exists(l.path.resolveSibling("r.ubr.corrupt")), "original preserved for forensics");
        var after = RegionLog.open(l.path, digest(0, 0));
        assertFalse(after.salvaged());
        assertArrayEquals(c, after.read(3).orElseThrow().payload());
        assertArrayEquals(new byte[]{1}, after.read(9).orElseThrow().payload());
        assertTrue(afterB > afterA);
    }

    @Test void sparseRegionPastTwoGiBResynchronizesAcrossBufferBoundaryAndReopens() throws IOException {
        var original = log();
        byte[] before = {1, 2, 3}, after = {4, 5, 6, 7};
        original.put(1, before, 3, true);
        long committed = Files.size(original.path);
        // Produce the later record through the real writer, preserving its native format and CRC.
        var donor = RegionLog.open(dir.resolve("donor.ubr"), digest(0, 0));
        donor.put(9, after, 7, true);
        byte[] donorFile = Files.readAllBytes(donor.path);
        byte[] record = java.util.Arrays.copyOfRange(donorFile, RegionLog.HEADER_BYTES, donorFile.length);
        // The scan begins at committed+1. Its UBRr marker straddles a 64-KiB search-buffer edge.
        long later = committed + (1L << 31) - 1;
        try (var channel = FileChannel.open(original.path, StandardOpenOption.WRITE)) {
            channel.position(later);
            var bytes = ByteBuffer.wrap(record);
            while (bytes.hasRemaining()) channel.write(bytes);
            channel.force(true);
        }
        assertTrue(Files.size(original.path) > Integer.MAX_VALUE);
        for (int reopen = 0; reopen < 2; reopen++) {
            var recovered = log();
            assertTrue(recovered.salvaged(), "a valid record follows the sparse corrupt gap");
            assertEquals(Files.size(original.path), recovered.validLength());
            assertEquals(2, recovered.liveCount());
            assertArrayEquals(before, recovered.read(1).orElseThrow().payload());
            var restored = recovered.read(9).orElseThrow();
            assertArrayEquals(after, restored.payload());
            assertEquals(7, restored.worldgenVersion());
        }
    }

    @Test void regionOfADifferentIdentityIsRefusedNotAdopted() throws IOException {
        var l = log();
        l.put(0, new byte[]{1}, 1, true);
        assertThrows(RegionLog.CorruptRegionException.class, () -> RegionLog.open(l.path, digest(40, 0)));
        byte[] bytes = Files.readAllBytes(l.path);
        bytes[2] ^= 1;
        Files.write(l.path, bytes);
        assertThrows(RegionLog.CorruptRegionException.class, () -> log());
        bytes[2] ^= 1; bytes[10] ^= 1; // flip an identity byte: header checksum catches it
        Files.write(l.path, bytes);
        assertThrows(RegionLog.CorruptRegionException.class, () -> log());
    }

    @Test void headerOnlyTornCreationIsAnEmptyRegionAndLeftoverTempsAreHarmless() throws IOException {
        Files.write(dir.resolve("r.ubr"), new byte[10]); // cannot occur via atomic create; still must not wedge the region
        var l = log();
        assertFalse(l.fileExists());
        Files.write(dir.resolve("r.ubr.tmp"), new byte[]{1, 2, 3}); // interrupted creation/compaction leftovers
        l.put(0, new byte[]{7}, 1, true);
        assertArrayEquals(new byte[]{7}, log().read(0).orElseThrow().payload());
        assertFalse(Files.exists(dir.resolve("r.ubr.tmp")), "the tmp was consumed by the atomic rename");
    }

    @Test void compactionKeepsLiveDataAndShrinksTheFile() throws IOException {
        var random = new Random(4);
        var l = log();
        byte[] last = null;
        for (int i = 0; i < 200; i++) { last = payload(random, 4000); l.put(0, last, 1, false); }
        byte[] other = payload(random, 123);
        l.put(1, other, 1, false);
        long size = Files.size(l.path);
        assertTrue(size < 200 * 4000 / 4, "compaction ran: " + size);
        var r = log();
        assertArrayEquals(last, r.read(0).orElseThrow().payload());
        assertArrayEquals(other, r.read(1).orElseThrow().payload());
        assertEquals(2, r.liveCount());
    }

    @Test void deletingTheLastChunkRemovesTheFile() throws IOException {
        var l = log();
        l.put(3, new byte[]{1}, 1, true);
        l.put(4, new byte[]{2}, 1, true);
        l.delete(3, true);
        assertTrue(Files.exists(l.path));
        assertTrue(log().read(3).isEmpty());
        l.delete(4, true);
        assertFalse(Files.exists(l.path));
        l.delete(4, true); // deleting nothing writes nothing
        assertFalse(Files.exists(l.path));
    }

    @Test void deleteOfAbsentSlotWritesNothing() throws IOException {
        var l = log();
        l.put(3, new byte[]{1}, 1, true);
        long size = Files.size(l.path);
        l.delete(8, true);
        assertEquals(size, Files.size(l.path));
    }

    @Test void singleChunkOverheadIsFarBelowTheBudget() throws IOException {
        var l = log();
        l.put(0, new byte[1000], 1, true);
        assertEquals(1000 + RegionLog.HEADER_BYTES + RegionLog.RECORD_HEADER_BYTES + RegionLog.BODY_META_BYTES, Files.size(l.path));
        assertTrue(RegionLog.HEADER_BYTES + RegionLog.RECORD_HEADER_BYTES + RegionLog.BODY_META_BYTES <= 64);
    }
}
