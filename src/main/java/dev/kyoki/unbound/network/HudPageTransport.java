package dev.kyoki.unbound.network;

import dev.kyoki.unbound.gameplay.PagedValueStore;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Util;

/** Bounded wire frames with continuation tokens; no aggregate byte length or page counter exists. */
public final class HudPageTransport {
    private HudPageTransport() { }
    public record Page(UUID transfer,UUID cursor,UUID next,byte[] bytes) {
        public Page {
            java.util.Objects.requireNonNull(transfer);java.util.Objects.requireNonNull(cursor);java.util.Objects.requireNonNull(bytes);
            if(bytes.length>PagedValueStore.PAGE_BYTES||bytes.length==0&&next!=null||cursor.equals(next))throw new IllegalArgumentException("Invalid HUD continuation page");
            bytes=bytes.clone();
        }
        public void write(PacketByteBuf output){uuid(output,transfer);uuid(output,cursor);output.writeBoolean(next!=null);if(next!=null)uuid(output,next);output.writeByteArray(bytes);}
        public static Page read(PacketByteBuf input){
            UUID transfer=uuid(input),cursor=uuid(input),next=input.readBoolean()?uuid(input):null;
            Page page=new Page(transfer,cursor,next,input.readByteArray(PagedValueStore.PAGE_BYTES));
            if(input.isReadable())throw new IllegalArgumentException("Trailing HUD continuation frame");return page;
        }
    }
    /** Retire the old view before vanilla placement. A confirmed immutable origin may get a new token. */
    public record Placement(UUID transfer, UUID resume) {
        public Placement {
            if (java.util.Objects.requireNonNull(transfer).equals(resume))
                throw new IllegalArgumentException("A placement must change the view token");
        }
        public void write(PacketByteBuf out) {
            out.writeUuid(transfer);
            if (resume != null) out.writeUuid(resume);
        }
        public static Placement read(PacketByteBuf in) {
            if (in.readableBytes() != 16 && in.readableBytes() != 32)
                throw new IllegalArgumentException("Invalid HUD placement length");
            return new Placement(in.readUuid(), in.isReadable() ? in.readUuid() : null);
        }
    }

    public record Local(UUID origin,double x,double y,double z) {
        public Local {
            java.util.Objects.requireNonNull(origin);
            if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||Math.abs(x)>=30_000_000||Math.abs(z)>=30_000_000||Math.abs(y)>4096)throw new IllegalArgumentException("Invalid native HUD displacement");
        }
        public void write(PacketByteBuf output){uuid(output,origin);output.writeDouble(x);output.writeDouble(y);output.writeDouble(z);}
        public static Local read(PacketByteBuf input){Local value=new Local(uuid(input),input.readDouble(),input.readDouble(),input.readDouble());if(input.isReadable())throw new IllegalArgumentException("Trailing native HUD displacement");return value;}
    }
    private static void uuid(PacketByteBuf output,UUID value){output.writeLong(value.getMostSignificantBits());output.writeLong(value.getLeastSignificantBits());}
    private static UUID uuid(PacketByteBuf input){return new UUID(input.readLong(),input.readLong());}

    public static final class Sender implements AutoCloseable {
        private final UUID id=UUID.randomUUID();
        private UUID cursor=id;
        private final PageBuffer output = new PageBuffer();
        private final CompletableFuture<Void> producer;

        public Sender(LogicalHudPacket value) throws IOException {
            // Keep blocked writers off the fixed pool used by HUD readers.
            producer = CompletableFuture.runAsync(() -> {
                try (var data = new DataOutputStream(output)) { value.writeTo(data); }
                catch (IOException failure) { throw new UncheckedIOException(failure); }
            }, Util.getIoWorkerExecutor());
        }

        public UUID id() { return id; }

        /** One worker per credit. Successive credits need not run on the same thread. */
        public Page next() throws IOException {
            if (cursor == null) throw new IOException("HUD continuation stream is closed");
            var page = output.take(id, cursor);
            if (page.next() == null) producer.join();
            cursor = page.next();
            return page;
        }

        @Override public void close() throws IOException {
            output.abort();
            producer.cancel(true);
        }
    }

    /** Single-page handoff. A Java pipe treats the last reader thread exiting as a disconnect. */
    private static final class PageBuffer extends OutputStream {
        private final byte[] bytes = new byte[PagedValueStore.PAGE_BYTES];
        private int size;
        private boolean finished, aborted;

        synchronized Page take(UUID transfer, UUID cursor) throws IOException {
            while (!aborted && !finished && size < bytes.length) awaitChange();
            if (aborted) throw new IOException("HUD continuation stream is closed");
            // Page snapshots the buffer before we release it. An exact multiple ends with an empty page.
            var page = size == bytes.length
                    ? new Page(transfer, cursor, UUID.randomUUID(), bytes)
                    : new Page(transfer, cursor, null, java.util.Arrays.copyOf(bytes, size));
            size = 0;
            notifyAll();
            return page;
        }

        private void awaitChange() throws InterruptedIOException {
            try { wait(); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted HUD continuation");
            }
        }

        private void awaitSpace() throws IOException {
            while (!aborted && !finished && size == bytes.length) awaitChange();
            if (aborted || finished) throw new IOException("HUD continuation stream is closed");
        }

        @Override public synchronized void write(int value) throws IOException {
            awaitSpace();
            bytes[size++] = (byte)value;
            if (size == bytes.length) notifyAll();
        }

        @Override public synchronized void write(byte[] data, int offset, int length) throws IOException {
            java.util.Objects.checkFromIndexSize(offset, length, data.length);
            while (length > 0) {
                awaitSpace();
                int count = Math.min(length, bytes.length - size);
                System.arraycopy(data, offset, bytes, size, count);
                offset += count;
                length -= count;
                size += count;
                if (size == bytes.length) notifyAll();
            }
        }

        @Override public synchronized void close() {
            finished = true;
            notifyAll();
        }

        synchronized void abort() {
            aborted = true;
            notifyAll();
        }
    }

    public static final class Receiver {
        private final PagedValueStore store;
        private PagedValueStore.TemporaryPages pages;
        private UUID transfer, expected;

        public Receiver(PagedValueStore store) { this.store = store; }

        public Optional<LogicalHudPacket> accept(Page page) throws IOException {
            if (page.cursor().equals(page.transfer()) && !page.transfer().equals(transfer)) {
                reset();
                if (page.next() == null) return decode(new ByteArrayInputStream(page.bytes()));
                pages = store.temporaryPages();
                transfer = expected = page.transfer();
            }
            if (!page.transfer().equals(transfer) || !page.cursor().equals(expected))
                throw new IOException("Out-of-order HUD continuation");
            try {
                pages.append(page.cursor(), page.next(), page.bytes());
            } catch (IOException | RuntimeException failure) {
                try { reset(); }
                catch (IOException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
            expected = page.next();
            if (expected != null) return Optional.empty();
            try (var finished = detach()) {
                return decode(finished.open(page.transfer()));
            }
        }

        private static Optional<LogicalHudPacket> decode(InputStream bytes) throws IOException {
            try (var input = new DataInputStream(bytes)) {
                var packet = LogicalHudPacket.readFrom(input);
                if (input.read() != -1) throw new IOException("Trailing HUD coordinate stream");
                return Optional.of(packet);
            }
        }

        private PagedValueStore.TemporaryPages detach() {
            var previous = pages;
            transfer = expected = null;
            pages = null;
            return previous;
        }

        public void reset() throws IOException {
            var previous = detach();
            if (previous != null) previous.close();
        }
    }
}
