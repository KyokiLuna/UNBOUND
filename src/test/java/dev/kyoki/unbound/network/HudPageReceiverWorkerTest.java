package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.UUID;
import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HudPageReceiverWorkerTest {
    @TempDir Path directory;

    @Test void receiptAndResetLeaveCallerFreeWhileWorkerPreservesPageOrder() throws Exception {
        var tasks = new ArrayDeque<Runnable>();
        var worker = new HudPageReceiverWorker(new HudPageTransport.Receiver(new PagedValueStore(directory)), tasks::add);
        var huge = ExactInteger.parse("2^(10^100)");
        var packet = new LogicalHudPacket(GameplayPosition.blocks(new SpaceId("unbound:overworld"), huge, huge.negate(), huge));
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) { packet.writeTo(output); }
        byte[] serialized = bytes.toByteArray();
        UUID transfer = UUID.randomUUID(), cursor = transfer;
        var receipts = new ArrayList<CompletableFuture<Optional<LogicalHudPacket>>>();
        for (int offset = 0; offset < serialized.length;) {
            int length = offset == 0 ? 8 : Math.min(PagedValueStore.PAGE_BYTES, serialized.length - offset);
            UUID next = offset + length == serialized.length ? null : UUID.randomUUID();
            receipts.add(worker.accept(new HudPageTransport.Page(transfer, cursor, next, Arrays.copyOfRange(serialized, offset, offset + length))));
            offset += length; cursor = next;
        }
        var reset = worker.reset();
        assertTrue(receipts.size() > 2, "the real symbolic descriptor needs bounded continuation pages");
        receipts.forEach(receipt -> assertFalse(receipt.isDone())); assertFalse(reset.isDone());
        try (var files = Files.list(directory)) { assertEquals(0, files.count(), "receiving enqueues IO without writing on the caller"); }
        assertEquals(1, tasks.size(), "only the head may enter the shared native IO executor");
        for (int i = 0; i < receipts.size(); i++) {
            tasks.remove().run();
            if (i + 1 == receipts.size()) assertEquals(packet, receipts.get(i).join().orElseThrow());
            else { assertTrue(receipts.get(i).join().isEmpty()); assertFalse(receipts.get(i + 1).isDone()); }
            assertFalse(reset.isDone());
        }
        tasks.remove().run(); reset.join();
        assertTrue(tasks.isEmpty());
        try (var files = Files.list(directory)) { assertEquals(0, files.count(), "terminal decoding and ordered reset remove the spool"); }
    }
}
