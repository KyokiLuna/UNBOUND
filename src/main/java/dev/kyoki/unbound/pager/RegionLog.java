package dev.kyoki.unbound.pager;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.file.*;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.CRC32C;

/**
 * One logical region (32x32 chunks) as an append-only, checksummed log.
 *
 * <pre>
 * file   = header record*
 * header = "UBR1"(4) regionIdentity(16) crc32c(first 20 bytes)(4)                             24 bytes
 * record = "UBRr"(4) bodyLen(4) crc32c(bodyLen bytes ++ body)(4) body
 * body   = localIndex u16 | kind u8 (1 put, 2 delete) | worldgenVersion u32 | payload
 * </pre>
 * The region identity is the digest prefix for legacy files and the verified owner locator for compact files.
 *
 * <p>Crash model: a writer appends one record then (in SYNC mode) fsyncs. A kill leaves at most one torn
 * record at the tail; it fails its CRC and is ignored, then truncated before the next append. A new file is
 * created as {@code *.tmp}, fsynced and atomically renamed, so a header is never half-written. Compaction
 * writes a complete new file and atomically renames it over the old one. A bad record that is <em>followed</em>
 * by a valid record is not a torn tail but media corruption: the valid records are salvaged, the original is
 * preserved as {@code *.corrupt}, and the region is rewritten on next write.
 */
final class RegionLog {
    static final int HEADER_BYTES = 24;
    static final int RECORD_HEADER_BYTES = 12;
    static final int BODY_META_BYTES = 7;
    static final int MAX_BODY_BYTES = 128 << 20;
    private static final int SCAN_BUFFER_BYTES = 64 << 10;
    private static final byte[] FILE_MAGIC = {'U', 'B', 'R', '1'};
    private static final byte[] REC_MAGIC = {'U', 'B', 'R', 'r'};
    private static final int PUT = 1, DELETE = 2;
    static final int SLOTS = 1024;

    record Entry(long bodyOffset, int payloadLength, int version) { }

    final Path path;
    private final byte[] digest16;
    private final Map<Integer, Entry> index = new HashMap<>();
    private long validEnd;
    private long garbageBytes;
    private boolean salvaged;
    private boolean exists;

    private RegionLog(Path path, byte[] digest16) { this.path = path; this.digest16 = digest16; }

    static class CorruptRegionException extends IOException {
        private static final long serialVersionUID = 1L;
        CorruptRegionException(String message) { super(message); }
    }

    /** Opens (scans) the region file if present. A missing file or a torn creation is an empty region. */
    static RegionLog open(Path path, byte[] fullDigest) throws IOException {
        var log = new RegionLog(path, Arrays.copyOf(fullDigest, 16));
        log.scan();
        return log;
    }

    boolean fileExists() { return exists; }
    int liveCount() { return index.size(); }
    long validLength() { return exists ? validEnd : 0; }
    boolean salvaged() { return salvaged; }

    boolean has(int slot) { return index.containsKey(slot); }

    Optional<StoredChunk> read(int slot) throws IOException {
        var e = index.get(slot);
        if (e == null) return Optional.empty();
        try (var ch = FileChannel.open(path, StandardOpenOption.READ)) {
            var payload = ByteBuffer.allocate(e.payloadLength);
            readFully(ch, payload, e.bodyOffset + BODY_META_BYTES);
            return Optional.of(new StoredChunk(payload.array(), e.version));
        }
    }

    // ---- scanning / recovery ----

    private void scan() throws IOException {
        index.clear(); garbageBytes = 0; salvaged = false;
        if (!Files.exists(path)) { exists = false; validEnd = 0; return; }
        long size = Files.size(path);
        if (size < HEADER_BYTES) { exists = false; validEnd = 0; return; } // torn creation cannot happen (atomic rename); treat as empty
        try (var ch = FileChannel.open(path, StandardOpenOption.READ)) {
            var header = ByteBuffer.allocate(HEADER_BYTES);
            readFully(ch, header, 0);
            byte[] h = header.array();
            if (!Arrays.equals(Arrays.copyOf(h, 4), FILE_MAGIC)) throw new CorruptRegionException("Bad region magic: " + path);
            if (!Arrays.equals(Arrays.copyOfRange(h, 4, 20), digest16)) throw new CorruptRegionException("Region identity mismatch: " + path);
            var crc = new CRC32C(); crc.update(h, 0, 20);
            if ((int) crc.getValue() != ByteBuffer.wrap(h, 20, 4).getInt()) throw new CorruptRegionException("Bad region header checksum: " + path);
            exists = true;
            var scanner = new RecordScanner(ch, size);
            long pos = HEADER_BYTES;
            validEnd = HEADER_BYTES;
            while (pos < size) {
                long next = scanner.parseRecord(pos, true);
                if (next < 0) {
                    // Bad record at pos. Torn tail if no valid record follows; otherwise corruption: resync and salvage.
                    long resync = scanner.findNextValid(pos + 1);
                    if (resync < 0) break;
                    salvaged = true;
                    pos = resync;
                    continue;
                }
                pos = next;
                validEnd = next;
            }
            if (salvaged) validEnd = size; // never truncate a salvaged file in place; it is rewritten instead
        }
    }

    /** File offsets stay long; neither a region nor an individual record is materialized during indexing. */
    private final class RecordScanner {
        private final FileChannel channel;
        private final long size;
        private final ByteBuffer header = ByteBuffer.allocate(RECORD_HEADER_BYTES);
        private final ByteBuffer metadata = ByteBuffer.allocate(BODY_META_BYTES);
        private final ByteBuffer body = ByteBuffer.allocate(SCAN_BUFFER_BYTES);
        private final ByteBuffer search = ByteBuffer.allocate(SCAN_BUFFER_BYTES);
        RecordScanner(FileChannel channel, long size) { this.channel = channel; this.size = size; }

        /** Returns the end of a valid record, applying it only during the main scan. */
        long parseRecord(long pos, boolean apply) throws IOException {
            if (size - pos < RECORD_HEADER_BYTES) return -1;
            header.clear(); readFully(channel, header, pos);
            byte[] h = header.array();
            for (int i = 0; i < REC_MAGIC.length; i++) if (h[i] != REC_MAGIC[i]) return -1;
            int length = header.getInt(4);
            if (length < BODY_META_BYTES || length > MAX_BODY_BYTES || length > size - pos - RECORD_HEADER_BYTES) return -1;
            metadata.clear(); readFully(channel, metadata, pos + RECORD_HEADER_BYTES);
            int slot = metadata.getShort(0) & 0xFFFF;
            int kind = metadata.get(2) & 0xFF;
            int version = metadata.getInt(3);
            if (slot >= SLOTS || (kind != PUT && kind != DELETE) || (kind == DELETE && length != BODY_META_BYTES)) return -1;
            var crc = new CRC32C(); crc.update(h, 4, 4); crc.update(metadata.array(), 0, BODY_META_BYTES);
            long offset = pos + RECORD_HEADER_BYTES + BODY_META_BYTES;
            int remaining = length - BODY_META_BYTES;
            while (remaining > 0) {
                int count = Math.min(remaining, body.capacity());
                body.clear().limit(count); readFully(channel, body, offset);
                crc.update(body.array(), 0, count); offset += count; remaining -= count;
            }
            if ((int) crc.getValue() != header.getInt(8)) return -1;
            long recordBytes = RECORD_HEADER_BYTES + (long) length;
            if (apply) {
                var old = index.remove(slot);
                if (old != null) garbageBytes += RECORD_HEADER_BYTES + BODY_META_BYTES + old.payloadLength;
                if (kind == PUT) index.put(slot, new Entry(pos + RECORD_HEADER_BYTES, length - BODY_META_BYTES, version));
                else garbageBytes += recordBytes;
            }
            return pos + recordBytes;
        }

        long findNextValid(long from) throws IOException {
            int matched = 0;
            for (long offset = from; offset < size;) {
                int count = (int) Math.min(search.capacity(), size - offset);
                search.clear().limit(count); readFully(channel, search, offset);
                byte[] bytes = search.array();
                for (int i = 0; i < count; i++) {
                    byte value = bytes[i];
                    // UBRr has no repeated prefix; retain a possible U when a candidate mismatches.
                    matched = value == REC_MAGIC[matched] ? matched + 1 : value == REC_MAGIC[0] ? 1 : 0;
                    if (matched == REC_MAGIC.length) {
                        long candidate = offset + i + 1 - REC_MAGIC.length;
                        matched = 0;
                        if (parseRecord(candidate, false) >= 0) return candidate;
                    }
                }
                offset += count;
            }
            return -1;
        }
    }

    // ---- writing ----

    /**
     * For crash testing: the length up to which the file is guaranteed untouched by the next write of
     * {@code payloadLength} bytes to {@code slot} (or a delete if {@code delete}), or -1 if that write may
     * create, replace, compact or remove the file instead of appending to it.
     */
    long appendOnlyFloor(int slot, boolean delete, int payloadLength) {
        if (!exists || salvaged) return -1;
        if (delete) {
            if (!index.containsKey(slot)) return validEnd;
            if (index.size() == 1) return -1;
        }
        long record = RECORD_HEADER_BYTES + BODY_META_BYTES + (delete ? 0 : payloadLength);
        var old = index.get(slot);
        long newGarbage = garbageBytes + (old == null ? 0 : RECORD_HEADER_BYTES + BODY_META_BYTES + old.payloadLength) + (delete ? record : 0);
        return (newGarbage > 64 * 1024 && newGarbage * 2 > validEnd + record) ? -1 : validEnd;
    }

    void put(int slot, byte[] payload, int version, boolean sync) throws IOException {
        append(slot, PUT, version, payload, sync);
    }

    void putUnpublished(int slot, byte[] payload, int version) throws IOException {
        // Appending an unreachable value may wait for the publication barrier. File
        // replacement still needs its original durability because it affects older live records.
        append(slot, PUT, version, payload, false, true);
    }

    void delete(int slot, boolean sync) throws IOException {
        if (!index.containsKey(slot)) return;
        if (index.size() == 1) { // last live chunk: remove the file so disk use tracks edited chunks only
            if (salvaged) Files.copy(path, path.resolveSibling(path.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(path);
            if (sync) fsyncDir(path.getParent());
            index.clear(); exists = false; validEnd = 0; garbageBytes = 0;
            return;
        }
        append(slot, DELETE, 0, new byte[0], sync);
    }

    void sync() throws IOException {
        if (exists) {
            try (var ch = FileChannel.open(path, StandardOpenOption.WRITE)) {
                requirePrefix(ch.size());
                ch.force(true);
            }
        }
        fsyncDir(path.getParent());
    }

    private void requirePrefix(long size) throws IOException {
        if (size < validEnd) throw new IOException("Region log shorter than indexed prefix: "
                + path + " (" + size + " < " + validEnd + ")");
    }

    private void append(int slot, int kind, int version, byte[] payload, boolean sync) throws IOException {
        append(slot, kind, version, payload, sync, sync);
    }

    private void append(int slot, int kind, int version, byte[] payload, boolean syncAppend, boolean syncReplacement) throws IOException {
        byte[] record = encode(slot, kind, version, payload);
        if (!exists) { createWith(record, slot, kind, version, payload, syncReplacement); return; }
        if (salvaged) { rewriteCompacted(syncReplacement); }
        try (var ch = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            long size = ch.size();
            requirePrefix(size);
            if (size > validEnd) { ch.truncate(validEnd); } // drop a torn tail before appending behind it
            ch.position(validEnd);
            writeFully(ch, record);
            if (syncAppend) ch.force(false);
        }
        long recordStart = validEnd;
        validEnd += record.length;
        var old = index.remove(slot);
        if (old != null) garbageBytes += RECORD_HEADER_BYTES + BODY_META_BYTES + old.payloadLength;
        if (kind == PUT) index.put(slot, new Entry(recordStart + RECORD_HEADER_BYTES, payload.length, version));
        else garbageBytes += record.length;
        if (garbageBytes > 64 * 1024 && garbageBytes * 2 > validEnd) rewriteCompacted(syncReplacement);
    }

    private void createWith(byte[] record, int slot, int kind, int version, byte[] payload, boolean sync) throws IOException {
        if (kind == DELETE) return;
        Files.createDirectories(path.getParent());
        Path tmp = tmpPath(path);
        byte[] header = header();
        try (var ch = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            writeFully(ch, header);
            writeFully(ch, record);
            if (sync) ch.force(true);
        }
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE);
        if (sync) fsyncDir(path.getParent());
        exists = true; index.clear(); garbageBytes = 0; salvaged = false;
        index.put(slot, new Entry(HEADER_BYTES + RECORD_HEADER_BYTES, payload.length, version));
        validEnd = HEADER_BYTES + record.length;
    }

    /** Rewrites the live records into a fresh file and atomically replaces the old one. */
    void rewriteCompacted(boolean sync) throws IOException {
        if (!exists) return;
        Path tmp = tmpPath(path);
        var newIndex = new HashMap<Integer, Entry>();
        long pos = HEADER_BYTES;
        try (var out = FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            writeFully(out, header());
            for (var slot : index.keySet().stream().sorted().toList()) {
                var e = index.get(slot);
                var chunk = read(slot).orElseThrow();
                byte[] rec = encode(slot, PUT, e.version, chunk.payload());
                writeFully(out, rec);
                newIndex.put(slot, new Entry(pos + RECORD_HEADER_BYTES, e.payloadLength, e.version));
                pos += rec.length;
            }
            if (sync) out.force(true);
        }
        if (salvaged) Files.copy(path, path.resolveSibling(path.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        if (sync) fsyncDir(path.getParent());
        index.clear(); index.putAll(newIndex);
        validEnd = pos; garbageBytes = 0; salvaged = false;
    }

    // ---- helpers ----

    /** Blocking files only. Never publish a partial record or spin on a stalled write. */
    static void writeFully(WritableByteChannel channel, byte[] bytes) throws IOException {
        var buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            if (channel.write(buffer) <= 0) throw new IOException("Region log write made no progress");
        }
    }

    private byte[] header() {
        var b = ByteBuffer.allocate(HEADER_BYTES);
        b.put(FILE_MAGIC).put(digest16);
        var crc = new CRC32C(); crc.update(b.array(), 0, 20);
        b.putInt((int) crc.getValue());
        return b.array();
    }

    private static byte[] encode(int slot, int kind, int version, byte[] payload) {
        int len = BODY_META_BYTES + payload.length;
        if (len > MAX_BODY_BYTES) throw new IllegalArgumentException("Chunk payload too large: " + payload.length);
        var b = ByteBuffer.allocate(RECORD_HEADER_BYTES + len);
        b.put(REC_MAGIC).putInt(len).putInt(0);
        b.putShort((short) slot).put((byte) kind).putInt(version).put(payload);
        var crc = new CRC32C(); crc.update(b.array(), 4, 4); crc.update(b.array(), RECORD_HEADER_BYTES, len);
        b.putInt(8, (int) crc.getValue());
        return b.array();
    }

    static Path tmpPath(Path p) { return p.resolveSibling(p.getFileName() + ".tmp"); }

    static void fsyncDir(Path dir) {
        try (var ch = FileChannel.open(dir, StandardOpenOption.READ)) { ch.force(true); }
        catch (IOException | UnsupportedOperationException ignored) { /* directory fsync is best-effort on platforms that refuse it */ }
    }

    private static void readFully(FileChannel ch, ByteBuffer buf, long position) throws IOException {
        long p = position;
        while (buf.hasRemaining()) {
            int n = ch.read(buf, p);
            if (n < 0) throw new IOException("Unexpected end of file: read past " + p);
            p += n;
        }
    }
}
