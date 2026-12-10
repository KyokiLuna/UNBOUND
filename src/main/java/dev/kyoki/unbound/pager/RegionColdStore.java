package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.spatial.LogicalAnvilAddress;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalRegionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Cold tier: logical region logs in a hash-routed directory trie.
 * <pre>root/s-&lt;space hash&gt;/&lt;digest[0..2)&gt;/&lt;digest[2..4)&gt;/&lt;digest&gt;.ubr</pre>
 * Two hex levels give at most 256 entries per directory above the leaves and, for random region digests, a
 * leaf fan-out of (regions / 65,536). This class is the only code that opens UNBOUND region files.
 * One process may own a store at a time (lock file); the OS releases the lock if the process is killed.
 */
public final class RegionColdStore implements ColdBacking {
    private final Path root;
    private final PagerConfig config;
    private final FileChannel lockChannel;
    private final FileLock lock;
    private final Path runningMarker;
    private final Map<Path, RegionLog> open;
    private final Set<Path> dirty = new HashSet<>();
    private boolean closed;

    public RegionColdStore(Path root, PagerConfig config) throws IOException {
        this.root = root;
        this.config = config;
        Files.createDirectories(root);
        this.lockChannel = FileChannel.open(root.resolve("pager.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock acquired;
        try { acquired = lockChannel.tryLock(); } catch (OverlappingFileLockException e) { acquired = null; }
        if (acquired == null) { lockChannel.close(); throw new IOException("Pager store is in use by another owner: " + root); }
        this.lock = acquired;
        this.runningMarker = root.resolve("pager.running");
        if (Files.exists(runningMarker)) cleanStaleTemps(); // previous owner did not close cleanly
        Files.writeString(runningMarker, "owner is running; delete only if no process holds pager.lock\n");
        this.open = new LinkedHashMap<>(16, 0.75f, true);
    }

    // ---- ColdBacking ----

    @Override public synchronized Optional<StoredChunk> read(LogicalChunkKey key) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        return region(address.region()).read(slot(address));
    }

    @Override public synchronized boolean contains(LogicalChunkKey key) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        return region(address.region()).has(slot(address));
    }

    @Override public synchronized void write(LogicalChunkKey key, byte[] payload, int worldgenVersion) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        var log = region(address.region());
        boolean sync = config.durability() == PagerConfig.Durability.SYNC;
        log.put(slot(address), payload, worldgenVersion, sync);
        if (!sync) dirty.add(log.path);
    }

    @Override public synchronized void writeUnpublished(LogicalChunkKey key, byte[] payload, int worldgenVersion) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        var log = region(address.region());
        if (config.durability() == PagerConfig.Durability.SYNC) {
            log.putUnpublished(slot(address), payload, worldgenVersion);
        } else {
            log.put(slot(address), payload, worldgenVersion, false);
        }
        dirty.add(log.path);
    }

    @Override public synchronized void delete(LogicalChunkKey key) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        var log = region(address.region());
        boolean sync = config.durability() == PagerConfig.Durability.SYNC;
        log.delete(slot(address), sync);
        if (!sync) dirty.add(log.path);
    }

    @Override public synchronized void sync() throws IOException {
        requireOpen();
        for (Path p : dirty) {
            if (!Files.exists(p)) continue;
            try (var ch = FileChannel.open(p, StandardOpenOption.WRITE)) { ch.force(true); }
            RegionLog.fsyncDir(p.getParent());
        }
        dirty.clear();
    }

    @Override public synchronized void close() throws IOException {
        if (closed) return;
        try { sync(); } finally {
            closed = true;
            try { Files.deleteIfExists(runningMarker); } finally {
                lock.release();
                lockChannel.close();
            }
        }
    }

    // ---- introspection (tests, fuzz, tooling) ----

    public Path root() { return root; }

    synchronized int openRegionCount() { return open.size(); }

    /** Path of the region file that holds {@code key}. */
    public Path regionPath(LogicalChunkKey key) {
        var region = key.regionAddress().region();
        return pathFor(region, LogicalAnvilAddress.regionDigest(region));
    }

    /** Length of the valid, committed prefix of the region file holding {@code key} (0 if absent). */
    public synchronized long committedLength(LogicalChunkKey key) throws IOException {
        return region(key.regionAddress().region()).validLength();
    }

    /** Crash-test hook: see {@code RegionLog.appendOnlyFloor}. */
    public synchronized long appendOnlyFloor(LogicalChunkKey key, boolean delete, int payloadLength) throws IOException {
        var address = key.regionAddress();
        return region(address.region()).appendOnlyFloor(slot(address), delete, payloadLength);
    }

    /** Deletes leftover {@code *.tmp} files from interrupted creations/compactions. */
    public synchronized int cleanStaleTemps() throws IOException {
        int[] removed = {0};
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk.filter(f -> f.getFileName().toString().endsWith(".ubr.tmp"))::iterator) {
                Files.deleteIfExists(p);
                removed[0]++;
            }
        }
        return removed[0];
    }

    // ---- internals ----

    private RegionLog region(LogicalRegionKey region) throws IOException {
        String digest = LogicalAnvilAddress.regionDigest(region);
        Path path = pathFor(region, digest);
        var cached = open.get(path);
        if (cached != null) return cached;
        Path evicted = null;
        if (open.size() >= config.openRegionLimit()) {
            evicted = open.keySet().iterator().next();
            // BATCH writes cannot make the index cache unbounded. Durability precedes
            // eviction; a failed sync leaves the old index and dirty set available to retry.
            if (dirty.contains(evicted)) sync();
        }
        var log = RegionLog.open(path, HexFormat.of().parseHex(digest));
        // A failed incoming scan also preserves the previous resident index.
        if (evicted != null) open.remove(evicted);
        open.put(path, log);
        return log;
    }

    private Path pathFor(LogicalRegionKey region, String digest) {
        return root.resolve(spaceDir(region.space())).resolve(digest.substring(0, 2)).resolve(digest.substring(2, 4)).resolve(digest + ".ubr");
    }

    private static String spaceDir(SpaceId space) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(space.value().getBytes(StandardCharsets.UTF_8));
            return "s-" + HexFormat.of().formatHex(h, 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static int slot(LogicalChunkKey.RegionAddress address) {
        return address.localZ() * LogicalRegionKey.REGION_CHUNKS + address.localX();
    }

    private void requireOpen() { if (closed) throw new IllegalStateException("Cold store is closed"); }
}
