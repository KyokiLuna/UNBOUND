package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalRegionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

/** Immutable owners for the logs inside one compact-coordinate digest bucket. */
final class ExactRegionOwners {
    private static final int COLUMN_MAGIC = 0x55424b32; // UBK2
    private static final int SLAB_MAGIC = 0x55424b33; // UBK3
    private static final String OWNER = ".owner";
    private static final String BODY = ".ubr";
    static final String OWNER_TEMP = OWNER + ".tmp";

    record Claim(Path bucket, UUID id) {
        Path owner() { return bucket.resolve(id.toString() + OWNER); }
        Path body() { return bucket.resolve(id.toString() + BODY); }
        byte[] bodyIdentity() {
            return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
        }
    }

    private ExactRegionOwners() { }

    static Claim find(Path bucket, LogicalRegionKey wanted) throws IOException {
        Claim match = null;
        // Normally one owner. Stream a collision bucket without caching or materializing its members.
        try (var paths = Files.newDirectoryStream(bucket)) {
            for (Path path : paths) {
                String name = path.getFileName().toString();
                if (name.endsWith(OWNER)) {
                    var claim = new Claim(bucket, locator(name, OWNER));
                    if (!read(claim).equals(wanted)) continue;
                    if (match != null) throw new IOException("Duplicate exact region owners in " + bucket);
                    match = claim;
                } else if (name.endsWith(BODY)) {
                    var claim = new Claim(bucket, locator(name, BODY));
                    if (!Files.readAttributes(claim.owner(), BasicFileAttributes.class).isRegularFile()) {
                        throw new IOException("Region log has no regular owner descriptor: " + path);
                    }
                }
            }
        } catch (NoSuchFileException missing) {
            if (Files.notExists(bucket)) return null;
            throw new IOException("Incomplete exact region bucket " + bucket, missing);
        } catch (DirectoryIteratorException invalid) {
            throw invalid.getCause();
        }
        return match;
    }

    /** Publish the owner before the caller can write a body. Called under the pager's exclusive store lock. */
    static Claim reserve(Path bucket, LogicalRegionKey owner) throws IOException {
        Files.createDirectories(bucket);
        Claim claim;
        Path temporary;
        do {
            claim = new Claim(bucket, UUID.randomUUID());
            temporary = bucket.resolve(claim.id().toString() + OWNER_TEMP);
        } while (Files.exists(claim.owner()) || Files.exists(claim.body()) || Files.exists(temporary));

        try {
            var checksum = new CRC32C();
            try (var channel = FileChannel.open(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                 var output = new DataOutputStream(new CheckedOutputStream(new BufferedOutputStream(Channels.newOutputStream(channel)), checksum))) {
                output.writeInt(owner.storageSlab() == null ? COLUMN_MAGIC : SLAB_MAGIC);
                output.writeLong(claim.id().getMostSignificantBits());
                output.writeLong(claim.id().getLeastSignificantBits());
                // Valid SpaceId names are ASCII and have no NUL; this field has no fixed length.
                output.writeBytes(owner.space().value());
                output.writeByte(0);
                owner.x().writeTo(output);
                owner.z().writeTo(output);
                if (owner.storageSlab() != null) owner.storageSlab().writeTo(output);
                output.writeInt((int)checksum.getValue());
                output.flush();
                channel.force(true);
            }
            Files.move(temporary, claim.owner(), StandardCopyOption.ATOMIC_MOVE);
            RegionLog.fsyncDir(bucket);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return claim;
    }

    private static LogicalRegionKey read(Claim claim) throws IOException {
        var checksum = new CRC32C();
        try (var input = new DataInputStream(new CheckedInputStream(new BufferedInputStream(Files.newInputStream(claim.owner())), checksum))) {
            int magic = input.readInt();
            if (magic != COLUMN_MAGIC && magic != SLAB_MAGIC) throw new IOException("Invalid region owner format: " + claim.owner());
            if (input.readLong() != claim.id().getMostSignificantBits()
                    || input.readLong() != claim.id().getLeastSignificantBits()) {
                throw new IOException("Region owner locator mismatch: " + claim.owner());
            }
            var name = new StringBuilder();
            for (int next = input.readUnsignedByte(); next != 0; next = input.readUnsignedByte()) name.append((char)next);
            var space = new SpaceId(name.toString());
            var x = ExactInteger.readFrom(input);
            var z = ExactInteger.readFrom(input);
            var slab = magic == SLAB_MAGIC ? ExactInteger.readFrom(input) : null;
            var region = new LogicalRegionKey(space, x, z, slab);
            int expected = (int)checksum.getValue();
            if (input.readInt() != expected || input.read() != -1) throw new IOException("Invalid region owner checksum: " + claim.owner());
            return region;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid exact region owner: " + claim.owner(), invalid);
        }
    }

    private static UUID locator(String fileName, String suffix) throws IOException {
        String stem = fileName.substring(0, fileName.length() - suffix.length());
        try {
            var id = UUID.fromString(stem);
            if (id.toString().equals(stem)) return id;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid exact region locator " + fileName, invalid);
        }
        throw new IOException("Noncanonical exact region locator " + fileName);
    }
}
