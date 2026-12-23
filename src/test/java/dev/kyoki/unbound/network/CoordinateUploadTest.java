package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.*;
import io.netty.buffer.Unpooled;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import net.minecraft.network.PacketByteBuf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoordinateUploadTest {
    @TempDir Path root;

    @Test void clipboardToWireToExactPositionUsesOneCreditPerPage() throws Exception {
        var literal = ExactInteger.of(new BigInteger(180000, new Random(9345)));
        var point = new GameplayPosition(new SpaceId("test:remote"),
                LogicalAxis.ofBlock(literal.negate(), ExactDecimal.ONE.divideSmall(3)),
                LogicalVerticalAxis.ofBlock(ExactInteger.of(81), ExactDecimal.parse("1e-1000000")),
                LogicalAxis.ofBlock(literal, ExactDecimal.parse("0.125")));
        String text = CoordinateText.command(point);
        assertTrue(text.length() > 65536);
        var parsed = CoordinateText.paste(text, GameplayPosition.blocks(new SpaceId("test:start"),
                ExactInteger.ZERO, ExactInteger.ZERO, ExactInteger.ZERO), 0);
        try (var sender = new HudPageTransport.Sender(new LogicalHudPacket(parsed));
             var upload = new CoordinateUpload(sender.id(), root, Runnable::run)) {
            int pages = 0;
            while (true) {
                var credit = upload.credit();
                var page = sender.next();
                var wire = new PacketByteBuf(Unpooled.buffer());
                try {
                    CoordinateUpload.write(wire, credit, page);
                    assertTrue(wire.readableBytes() <= PagedValueStore.PAGE_BYTES + 96);
                    var received = CoordinateUpload.read(wire);
                    var complete = upload.accept(received).join();
                    pages++;
                    if (page.next() == null) {
                        assertEquals(point, complete.orElseThrow());
                        assertThrows(IllegalStateException.class, upload::credit);
                        assertThrows(IllegalArgumentException.class, () -> upload.accept(received));
                        break;
                    }
                    assertTrue(complete.isEmpty());
                    assertNotEquals(credit, upload.credit());
                    assertThrows(IllegalArgumentException.class, () -> upload.accept(received));
                } finally { wire.release(); }
            }
            assertTrue(pages > 2);
        }
        try (var files = Files.list(root)) { assertEquals(0, files.count()); }
    }

    @Test void disconnectWhilePageIsQueuedDiscardsItAndReleasesTheSpool() throws Exception {
        var work = new java.util.ArrayDeque<Runnable>();
        var id = UUID.randomUUID();
        var upload = new CoordinateUpload(id, root, work::add);
        var frame = new CoordinateUpload.Frame(upload.credit(),
                new HudPageTransport.Page(id, id, UUID.randomUUID(), new byte[PagedValueStore.PAGE_BYTES]));
        var pending = upload.accept(frame);
        assertThrows(IllegalArgumentException.class, () -> upload.accept(frame));
        upload.close();
        while (!work.isEmpty()) work.remove().run();
        assertThrows(CompletionException.class, pending::join);
        assertThrows(IllegalStateException.class, upload::credit);
        try (var files = Files.list(root)) { assertEquals(0, files.count()); }
    }

    @Test void rejectForeignPagesDamagedPayloadsAndTrailingBytes() throws Exception {
        var id = UUID.randomUUID();
        try (var upload = new CoordinateUpload(id, root, Runnable::run)) {
            var broken = new HudPageTransport.Page(id, id, null, new byte[]{1,2});
            var key = upload.credit();
            assertThrows(IllegalArgumentException.class, () ->
                    upload.accept(new CoordinateUpload.Frame(UUID.randomUUID(), broken)));
            assertThrows(IllegalArgumentException.class, () ->
                    upload.accept(new CoordinateUpload.Frame(key, new HudPageTransport.Page(id, UUID.randomUUID(), null, new byte[]{1}))));
            var wire = new PacketByteBuf(Unpooled.buffer());
            try {
                CoordinateUpload.write(wire, key, broken);
                wire.writeByte(0);
                assertThrows(IllegalArgumentException.class, () -> CoordinateUpload.read(wire));
            } finally { wire.release(); }
            assertThrows(CompletionException.class, () ->
                    upload.accept(new CoordinateUpload.Frame(key, broken)).join());
            assertThrows(IllegalStateException.class, upload::credit);
        }
    }
}
