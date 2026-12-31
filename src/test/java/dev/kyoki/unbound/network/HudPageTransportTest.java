package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;
import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.gameplay.DeferredGameplayAddress;
import dev.kyoki.unbound.spatial.ExactDecimal;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalAxis;
import dev.kyoki.unbound.spatial.LogicalVerticalAxis;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import io.netty.buffer.Unpooled;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import net.minecraft.network.PacketByteBuf;

class HudPageTransportTest {
    @TempDir Path directory;

    private static byte[] payload(LogicalHudPacket packet) throws java.io.IOException {
        var bytes = new java.io.ByteArrayOutputStream();
        try (var out = new java.io.DataOutputStream(bytes)) { packet.writeTo(out); }
        return bytes.toByteArray();
    }

    @Test void completeFrameNeverTouchesDiskEvenOnFailure() throws Exception {
        var spool = directory.resolve("unused");
        var receiver = new HudPageTransport.Receiver(new PagedValueStore(spool));
        var packet = new LogicalHudPacket(position(ExactInteger.of(23)));
        var raw = payload(packet);
        var id = java.util.UUID.randomUUID();
        for (int length : new int[]{0, raw.length - 1, raw.length + 1}) {
            var broken = new HudPageTransport.Page(id, id, null, java.util.Arrays.copyOf(raw, length));
            assertThrows(java.io.IOException.class, () -> receiver.accept(broken));
            assertFalse(Files.exists(spool));
        }
        Files.writeString(spool, "not a directory");
        assertEquals(packet, receiver.accept(new HudPageTransport.Page(id, id, null, raw)).orElseThrow());
        assertEquals("not a directory", Files.readString(spool));
    }

    @Test void exactPageBoundaryNeedsAnEmptyTerminalCreditInBothDirections() throws Exception {
        var base = position(ExactInteger.of(23));
        int size = payload(new LogicalHudPacket(base)).length;
        // Each additional dimension character takes three bytes in GameplayAddressCodec.
        int limit = PagedValueStore.PAGE_BYTES;
        while ((limit - size) % 3 != 0) limit += PagedValueStore.PAGE_BYTES;
        var space = new SpaceId(base.space().value() + "x".repeat((limit - size) / 3));
        var point = new GameplayPosition(space, base.x(), base.y(), base.z());
        var packet = new LogicalHudPacket(point);
        assertEquals(limit, payload(packet).length);
        var receiver = new HudPageTransport.Receiver(new PagedValueStore(directory));
        try (var sender = new HudPageTransport.Sender(packet);
             var upload = new CoordinateUpload(sender.id(), directory, Runnable::run)) {
            for (int offset = 0; offset < limit; offset += PagedValueStore.PAGE_BYTES) {
                var page = sender.next();
                assertEquals(PagedValueStore.PAGE_BYTES, page.bytes().length);
                assertNotNull(page.next());
                assertTrue(receiver.accept(page).isEmpty());
                assertTrue(upload.accept(new CoordinateUpload.Frame(upload.credit(), page)).join().isEmpty());
            }
            var end = sender.next();
            assertNull(end.next());
            assertEquals(0, end.bytes().length);
            assertEquals(packet, receiver.accept(end).orElseThrow());
            assertEquals(point, upload.accept(new CoordinateUpload.Frame(upload.credit(), end)).join().orElseThrow());
            assertThrows(java.io.IOException.class, sender::next);
        } finally {
            receiver.reset();
        }
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    @Test void successiveCreditsCanRunOnWorkersThatExitBetweenPages() throws Exception {
        var point = dev.kyoki.unbound.spatial.CoordinateText.parse(new SpaceId("test:world"),
                "-10^(10^100)", "-0." + "12".repeat(2200), "TREE(3)-2");
        var packet = new LogicalHudPacket(point);
        var receiver = new HudPageTransport.Receiver(new PagedValueStore(directory));
        try (var sender = new HudPageTransport.Sender(packet)) {
            var cursor = sender.id();
            int count = 0;
            do {
                var read = new java.util.concurrent.FutureTask<>(sender::next);
                var worker = new Thread(read);
                worker.start();
                worker.join(10000);
                assertFalse(worker.isAlive(), "credit blocked on a previous reader");
                var page = read.get();
                assertEquals(cursor, page.cursor());
                cursor = page.next();
                var received = receiver.accept(page);
                if (cursor == null) assertEquals(packet, received.orElseThrow());
                else assertTrue(received.isEmpty());
                count++;
            } while (cursor != null);
            assertTrue(count > 2);
            assertThrows(java.io.IOException.class, sender::next);
        } finally {
            receiver.reset();
        }
    }

    @Test void cancellingBeforeContinuationDoesNotDeleteAnUnrelatedChain() throws Exception {
        var store = new PagedValueStore(directory);
        var unrelated = store.write(out -> out.writeInt(37));
        var receiver = new HudPageTransport.Receiver(store);
        var id = java.util.UUID.randomUUID();
        assertTrue(receiver.accept(new HudPageTransport.Page(id, id, unrelated, new byte[]{1})).isEmpty());
        receiver.reset();
        try (var input = new java.io.DataInputStream(store.open(unrelated))) {
            assertEquals(37, input.readInt());
        }
        store.discard(unrelated);
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    @Test void sameWireIdsAcrossIndependentReceiversCannotStealOrErasePages() throws Exception {
        var store = new PagedValueStore(directory);
        var first = new HudPageTransport.Receiver(store);
        var second = new HudPageTransport.Receiver(store);
        var id = java.util.UUID.randomUUID();
        var next = java.util.UUID.randomUUID();
        var packet = new LogicalHudPacket(position(ExactInteger.of(49)));
        var raw = payload(packet);
        assertTrue(first.accept(new HudPageTransport.Page(id, id, next, new byte[]{0})).isEmpty());
        assertTrue(second.accept(new HudPageTransport.Page(id, id, next, new byte[]{raw[0]})).isEmpty());
        first.reset();
        assertEquals(packet, second.accept(new HudPageTransport.Page(id, next, null,
                java.util.Arrays.copyOfRange(raw, 1, raw.length))).orElseThrow());
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
    }

    @Test void corruptSpoolCannotPublishOrPreventCleanupAndNextTransfer() throws Exception {
        var receiver = new HudPageTransport.Receiver(new PagedValueStore(directory));
        var id = java.util.UUID.randomUUID();
        var next = java.util.UUID.randomUUID();
        var packet = new LogicalHudPacket(position(ExactInteger.of(73)));
        var raw = payload(packet);
        assertTrue(receiver.accept(new HudPageTransport.Page(id, id, next, new byte[]{raw[0]})).isEmpty());
        try (var files = Files.walk(directory)) {
            var page = files.filter(Files::isRegularFile).findFirst().orElseThrow();
            var data = Files.readAllBytes(page);
            data[data.length - 1] ^= 1;
            Files.write(page, data);
        }
        var last = new HudPageTransport.Page(id, next, null, java.util.Arrays.copyOfRange(raw, 1, raw.length));
        assertThrows(java.io.IOException.class, () -> receiver.accept(last));
        try (var files = Files.list(directory)) { assertEquals(0, files.count()); }
        assertEquals(packet, receiver.accept(new HudPageTransport.Page(id, id, null, raw)).orElseThrow());
    }

    @Test void streamedRemainderMovesThePlayerCoordinateWithoutShiftingGeometry() throws Exception {
        var far = BigInteger.TEN.pow(100);
        var frame = GameplayPosition.blocks(new SpaceId("unbound:the_nether"), far, BigInteger.valueOf(-256), far.negate());
        assertRemainderAt(frame);
    }

    @Test void googolplexPlayerRemainderAndFrameUseTheProductionPageTransport() throws Exception {
        var far = ExactInteger.parse("10^(10^100)");
        var frame = GameplayPosition.blocks(new SpaceId("unbound:overworld"), far, ExactInteger.of(80), far.negate());
        assertRemainderAt(frame);
    }

    private void assertRemainderAt(GameplayPosition frame) throws Exception {
        var origin = frame.offset(new PhysicalPosition(-0x1p-53, 0x1p-53, -0x1p-52));
        var receiver = new HudPageTransport.Receiver(new PagedValueStore(directory));
        LogicalHudPacket decoded;
        try (var sender = new HudPageTransport.Sender(new LogicalHudPacket(origin))) {
            HudPageTransport.Page page;
            java.util.Optional<LogicalHudPacket> received;
            do {
                page = sender.next();
                received = receiver.accept(page);
            } while (page.next() != null);
            decoded = received.orElseThrow();
        }

        assertEquals(origin, decoded.position());
        assertEquals(frame, decoded.frameOrigin());
        var blockCorner = new PhysicalPosition(10, 8, -19);
        assertEquals(frame.offset(blockCorner), decoded.frameOrigin().offset(blockCorner));
        assertNotEquals(frame.offset(blockCorner), decoded.position().offset(blockCorner));
        for (String line : decoded.displayLines(72)) assertTrue(line.length() <= 72);
    }

    private static GameplayPosition position(ExactInteger value){return new GameplayPosition(new SpaceId("unbound:overworld"),new LogicalAxis(value,37,ExactDecimal.parse("0.125")),new LogicalVerticalAxis(value.negate(),19,ExactDecimal.parse("0.75")),new LogicalAxis(value,7,ExactDecimal.ZERO));}
    @Test void coordinateBeyondJavaBigIntegerBitIndexHasExactPagedRoundTripAndBoundedDisplay()throws Exception {
        var position=position(ExactInteger.parse("2^(10^100)"));
        var packet=new LogicalHudPacket(position);
        var receiver=new HudPageTransport.Receiver(new PagedValueStore(directory.resolve("huge")));
        LogicalHudPacket decoded=null;
        try(var sender=new HudPageTransport.Sender(packet)){
            for(;;){var page=sender.next();assertTrue(page.bytes().length<=PagedValueStore.PAGE_BYTES);var received=receiver.accept(page);if(received.isPresent())decoded=received.get();if(page.next()==null)break;}
        }
        assertNotNull(decoded);assertEquals(position,decoded.position());
        for(String line:decoded.displayLines(72))assertTrue(line.length()<=72);
    }
    @Test void literalDescriptorBeyondOldHudCapsUsesBoundedPagesAndDurablePersistence()throws Exception {
        byte[] literal=new byte[16384];new Random(827364).nextBytes(literal);literal[0]|=0x40;
        var position=position(ExactInteger.of(new BigInteger(1,literal)));
        var received=new HudPageTransport.Receiver(new PagedValueStore(directory.resolve("wire")));
        LogicalHudPacket decoded=null;int pages=0;
        try(var sender=new HudPageTransport.Sender(new LogicalHudPacket(position))){
            for(;;){var frame=sender.next();pages++;PacketByteBuf wire=new PacketByteBuf(Unpooled.buffer());
                try{frame.write(wire);assertTrue(wire.readableBytes()<=PagedValueStore.PAGE_BYTES+64);var value=received.accept(HudPageTransport.Page.read(wire));if(value.isPresent())decoded=value.get();}
                finally{wire.release();}
                if(frame.next()==null)break;
            }
        }
        assertTrue(pages>2,"the actual exact coordinate descriptor crosses the old16384-byte total limit");
        assertNotNull(decoded);assertEquals(position,decoded.position());
        try(var files=Files.list(directory.resolve("wire"))){assertEquals(0,files.count(),"received descriptor spool is removed after decoding");}
        var persistent=new PagedValueStore(directory.resolve("persistent"));
        byte[] reference=GameplayAddressPersistence.encode(persistent,position);
        assertTrue(reference.length<GameplayAddressPersistence.INLINE_BYTES);
        assertEquals(position,GameplayAddressPersistence.decode(new PagedValueStore(directory.resolve("persistent")),reference));
        var deferred=new DeferredGameplayAddress();deferred.load(reference);
        assertNull(deferred.value(),"a native saved object can retain its reference before acquiring a world");
        assertArrayEquals(reference,deferred.save(),"saving before world assignment preserves the exact reference");
        var copy=new DeferredGameplayAddress();deferred.copyTo(copy);copy.store(new PagedValueStore(directory.resolve("persistent")));
        assertEquals(position,copy.value());assertArrayEquals(reference,copy.save(),"resolved copies retain the durable descriptor instead of rewriting identical pages");
    }
    @Test void outOfOrderFramesAndOversizedPagesAreRejectedWithoutAggregateAllocation()throws Exception {
        var receiver=new HudPageTransport.Receiver(new PagedValueStore(directory));var id=java.util.UUID.randomUUID();
        assertThrows(java.io.IOException.class,()->receiver.accept(new HudPageTransport.Page(id,java.util.UUID.randomUUID(),null,new byte[]{1})));
        assertThrows(IllegalArgumentException.class,()->new HudPageTransport.Page(id,id,null,new byte[PagedValueStore.PAGE_BYTES+1]));
    }

    @Test void placementHasOnlyTwoWireShapesAndNeverResumesTheRetiredId() {
        var id = java.util.UUID.randomUUID();
        var buffer = new PacketByteBuf(Unpooled.buffer());
        try {
            for (var resume : new java.util.UUID[]{null, java.util.UUID.randomUUID()}) {
                var change = new HudPageTransport.Placement(id, resume);
                change.write(buffer);
                assertEquals(resume == null ? 16 : 32, buffer.readableBytes());
                assertEquals(change, HudPageTransport.Placement.read(buffer));
                assertFalse(buffer.isReadable());
            }
            for (int bad : new int[]{0, 1, 15, 17, 31, 33}) {
                buffer.clear().writeZero(bad);
                assertThrows(IllegalArgumentException.class, () -> HudPageTransport.Placement.read(buffer));
            }
            buffer.clear();
            buffer.writeUuid(id);
            buffer.writeUuid(id);
            assertThrows(IllegalArgumentException.class, () -> HudPageTransport.Placement.read(buffer));
        } finally { buffer.release(); }
    }
}
