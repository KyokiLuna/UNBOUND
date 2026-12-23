package dev.kyoki.unbound.network;

import dev.kyoki.unbound.gameplay.GameplayAddressCodec;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.GameplayPosition;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.network.PacketByteBuf;

/** One authorized paste. A server-generated credit admits just one continuation.
 * Client cursors are never filenames. Only multi-page values use a temporary file. */
public final class CoordinateUpload implements AutoCloseable {
    /** START includes the acknowledged HUD view that owned the confirmation. */
    public record Start(UUID transfer, UUID view) {
        public void write(PacketByteBuf out) {
            out.writeUuid(transfer);
            out.writeUuid(view);
        }

        public static Start read(PacketByteBuf in) {
            if (in.readableBytes() != 32) throw new IllegalArgumentException("Expected paste transfer and view");
            return new Start(in.readUuid(), in.readUuid());
        }
    }

    public record Frame(UUID credit, HudPageTransport.Page page) { }

    public static void write(PacketByteBuf out, UUID credit, HudPageTransport.Page page) {
        out.writeUuid(credit);
        page.write(out);
    }

    public static Frame read(PacketByteBuf in) {
        return new Frame(in.readUuid(), HudPageTransport.Page.read(in));
    }

    private final UUID transfer;
    private final Path directory;
    private final Executor worker;
    private UUID expected;
    private UUID credit = UUID.randomUUID();
    private volatile boolean closed;
    private volatile FileChannel spool;

    public CoordinateUpload(UUID transfer, Path directory, Executor worker) {
        this.transfer = expected = transfer;
        this.directory = directory;
        this.worker = worker;
    }

    UUID transfer() { return transfer; }

    public synchronized UUID credit() {
        if (closed || credit == null) throw new IllegalStateException("No pending coordinate credit");
        return credit;
    }

    public synchronized CompletableFuture<Optional<GameplayPosition>> accept(Frame frame) {
        var page = frame.page();
        if (closed || credit == null || !credit.equals(frame.credit()) || !transfer.equals(page.transfer())
                || !expected.equals(page.cursor())
                || page.next() != null && page.bytes().length != PagedValueStore.PAGE_BYTES)
            throw new IllegalArgumentException("Unexpected coordinate page");
        credit = null;
        try {
            return CompletableFuture.supplyAsync(() -> receive(page), worker).whenComplete((result, failure) -> {
                synchronized (this) {
                    if (closed || failure != null || result.isPresent()) {
                        close();
                    } else {
                        expected = page.next();
                        credit = UUID.randomUUID();
                    }
                }
            });
        } catch (RuntimeException rejected) {
            close();
            throw rejected;
        }
    }

    private Optional<GameplayPosition> receive(HudPageTransport.Page page) {
        try {
            if (closed) throw new IOException("Upload cancelled");
            if (page.next() == null && spool == null)
                return decode(new DataInputStream(new ByteArrayInputStream(page.bytes())));
            if (spool == null) {
                var file = Files.createTempFile(directory, "unbound-paste-", ".tmp");
                try {
                    spool = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                            StandardOpenOption.DELETE_ON_CLOSE);
                } catch (IOException failure) {
                    Files.deleteIfExists(file);
                    throw failure;
                }
            }
            var data = ByteBuffer.wrap(page.bytes());
            while (data.hasRemaining()) spool.write(data);
            if (page.next() != null) return Optional.empty();
            spool.position(0);
            return decode(new DataInputStream(new BufferedInputStream(Channels.newInputStream(spool))));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static Optional<GameplayPosition> decode(DataInputStream input) throws IOException {
        try (input) {
            var target = GameplayAddressCodec.readFrom(input);
            if (input.read() != -1) throw new IOException("Trailing coordinate data");
            return Optional.of(target);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        if (spool != null) {
            try { spool.close(); }
            catch (IOException failure) { throw new UncheckedIOException(failure); }
        }
    }
}
