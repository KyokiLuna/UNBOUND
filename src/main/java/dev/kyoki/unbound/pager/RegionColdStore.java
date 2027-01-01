package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.LogicalAnvilAddress;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalRegionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Cold tier: logical region logs in a hash-routed directory trie.
 * <pre>root/s-&lt;space hash&gt;/&lt;digest[0..2)&gt;/&lt;digest[2..4)&gt;/&lt;digest&gt;.ubr</pre>
 * Two hex levels give at most 256 entries per directory above the leaves and, for random region digests, a
 * leaf fan-out of (regions / 65,536). This class is the only code that opens UNBOUND region files.
 * Compact-coordinate stores keep exact owner descriptors and their logs in isolated digest buckets.
 * One process may own a store at a time (lock file); the OS releases the lock if the process is killed.
 */
public final class RegionColdStore implements ColdBacking {
    private final Path root;
    private final PagerConfig config;
    private final Function<LogicalRegionKey, String> routeDigest;
    private final FileChannel lockChannel;
    private final FileLock lock;
    private final Path runningMarker;
    private final Map<Route, RegionLog> open;
    // Seven slots spread a typical 2x2 neighborhood with the 31-based key hash.
    // Weak paths cannot keep evicted indices or retired coordinate graphs alive.
    private final RouteHint[] recent = new RouteHint[7];
    private static final class RouteHint extends WeakReference<Route> {
        int absentBucketProbes;
        RouteHint(Route route) { super(route); }
    }
    private final Set<Path> dirty = new HashSet<>();
    private boolean closed;

    /** The legacy identity remains the complete existing routing path. Compact routes also own an exact key. */
    private record Route(Path path, String digest, LogicalRegionKey exactOwner) { }

    public RegionColdStore(Path root, PagerConfig config) throws IOException {
        this(root, config, key -> LogicalAnvilAddress.regionDigest(key, config.coordinateIdentity()));
    }

    /** A route override lets a regression reproduce real digest collisions. */
    RegionColdStore(Path root, PagerConfig config, Function<LogicalRegionKey, String> routeDigest) throws IOException {
        this.root = root;
        this.config = config;
        this.routeDigest = Objects.requireNonNull(routeDigest, "routeDigest");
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
        var log = region(address.region(), false);
        return log == null ? Optional.empty() : log.read(slot(address));
    }

    @Override public synchronized boolean contains(LogicalChunkKey key) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        var log = region(address.region(), false);
        return log != null && log.has(slot(address));
    }

    @Override public synchronized void write(LogicalChunkKey key, byte[] payload, int worldgenVersion) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        var log = region(address.region(), true);
        boolean sync = config.durability() == PagerConfig.Durability.SYNC;
        log.put(slot(address), payload, worldgenVersion, sync);
        if (!sync) dirty.add(log.path);
    }

    @Override public synchronized void writeUnpublished(LogicalChunkKey key, byte[] payload, int worldgenVersion) throws IOException {
        requireOpen();
        var address = key.regionAddress();
        var log = region(address.region(), true);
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
        var log = region(address.region(), false);
        if (log == null) return;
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
            java.util.Arrays.fill(recent, null);
            try { Files.deleteIfExists(runningMarker); } finally {
                lock.release();
                lockChannel.close();
            }
        }
    }

    // ---- introspection (tests, fuzz, tooling) ----

    public Path root() { return root; }

    synchronized int openRegionCount() { return open.size(); }

    /** Path for a legacy key, or the path of a compact key with a published owner. */
    public synchronized Path regionPath(LogicalChunkKey key) {
        invalidateMisses();
        var route = route(key.regionAddress().region());
        if (route.exactOwner() == null) return route.path();
        try {
            var claim = ExactRegionOwners.find(route.path(), route.exactOwner());
            if (claim == null) throw new IllegalStateException("No published region owner for " + key);
            return claim.body();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** Length of the valid, committed prefix of the region file holding {@code key} (0 if absent). */
    public synchronized long committedLength(LogicalChunkKey key) throws IOException {
        var log = region(key.regionAddress().region(), false);
        return log == null ? 0 : log.validLength();
    }

    /** Crash-test hook: see {@code RegionLog.appendOnlyFloor}. */
    public synchronized long appendOnlyFloor(LogicalChunkKey key, boolean delete, int payloadLength) throws IOException {
        var address = key.regionAddress();
        var log = region(address.region(), false);
        return log == null ? -1 : log.appendOnlyFloor(slot(address), delete, payloadLength);
    }

    /** Deletes leftover {@code *.tmp} files from interrupted creations/compactions. */
    public synchronized int cleanStaleTemps() throws IOException {
        int[] removed = {0};
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk.filter(this::isStaleTemp)::iterator) {
                Files.deleteIfExists(p);
                removed[0]++;
            }
        }
        return removed[0];
    }

    private boolean isStaleTemp(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".ubr.tmp") || (file.startsWith(root.resolve("coordinate-v2"))
                && name.endsWith(ExactRegionOwners.OWNER_TEMP));
    }

    // ---- internals ----

    private void invalidateMisses() {
        for (var hint : recent) if (hint != null) hint.absentBucketProbes = 0;
    }

    private RegionLog region(LogicalRegionKey region, boolean createOwner) throws IOException {
        // This synchronized store owns the sole writer lock. Invalidate before
        // any publication attempt, including writes which later fail or abort.
        boolean exact = config.coordinateIdentity() == CoordinateIdentity.COMPACT_NUMERIC;
        Route route;
        RouteHint hint = null;
        if (exact) {
            if (createOwner) invalidateMisses();
            int slot = Math.floorMod(region.hashCode(), recent.length);
            hint = recent[slot];
            route = hint == null ? null : hint.get();
            if (route == null || !route.exactOwner().equals(region)) {
                route = route(region);
                hint = new RouteHint(route);
                recent[slot] = hint;
            }
        } else {
            // Legacy paths can depend on how an equal value was represented.
            route = route(region);
        }
        var cached = open.get(route);
        if (cached != null) return cached;

        if (hint != null && !createOwner && !closed) {
            // Only confirmed missing directories qualify. A positive existence
            // check revokes the hint early. Reconfirm after at most one row.
            if (hint.absentBucketProbes > 0) {
                hint.absentBucketProbes--;
                if (!Files.exists(route.path())) return null;
                hint.absentBucketProbes = 0;
            } else if (Files.notExists(route.path())) {
                hint.absentBucketProbes = LogicalRegionKey.REGION_CHUNKS - 1;
                return null;
            }
        }
        // An existing collision bucket always needs a complete owner scan.
        var claim = exact ? ExactRegionOwners.find(route.path(), region) : null;
        if (exact && claim == null && !createOwner) return null;

        Route evicted = null;
        if (open.size() >= config.openRegionLimit()) {
            var oldest = open.entrySet().iterator().next();
            evicted = oldest.getKey();
            // BATCH writes cannot make the index cache unbounded. Durability precedes
            // eviction; a failed sync leaves the old index and dirty set available to retry.
            if (dirty.contains(oldest.getValue().path)) sync();
        }

        RegionLog log;
        if (exact) {
            if (claim == null) claim = ExactRegionOwners.reserve(route.path(), region);
            log = RegionLog.open(claim.body(), claim.bodyIdentity());
        } else {
            log = RegionLog.open(route.path(), HexFormat.of().parseHex(route.digest()));
        }
        // A failed incoming scan also preserves the previous resident index.
        if (evicted != null) open.remove(evicted);
        open.put(route, log);
        return log;
    }

    private Route route(LogicalRegionKey region) {
        boolean compact = config.coordinateIdentity() == CoordinateIdentity.COMPACT_NUMERIC;
        if (!compact && region.storageSlab() != null) {
            throw new IllegalArgumentException("Exact storage slabs require a compact-coordinate pager");
        }
        String digest = routeDigest.apply(region);
        Path base = compact ? root.resolve("coordinate-v2") : root;
        Path directory = base.resolve(spaceDir(region.space())).resolve(digest.substring(0, 2)).resolve(digest.substring(2, 4));
        return new Route(directory.resolve(compact ? digest : digest + ".ubr"), digest, compact ? region : null);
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
