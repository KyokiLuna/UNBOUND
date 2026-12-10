package dev.kyoki.unbound.pager;

import dev.kyoki.unbound.gameplay.GameplayAddressPersistence;
import dev.kyoki.unbound.gameplay.PagedValueStore;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalChunkKey;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Exact 3-D section ownership over the existing opaque-byte pager.
 *
 * <p>A digest only routes a logical Y plane to a linked collision bucket. Its complete dimension/Y
 * identity selects a bounded opaque storage family; exact X/Z keys retain the pager's region locality.
 * Every payload also verifies its complete space/X/Y/Z descriptor before it can be returned or replaced.
 * Ordinary descriptors stay inline; large coordinate graphs use existing durable continuation pages.
 *
 * <p>New plane heads publish only in {@link #flush}, after their entries and section values are durable.
 * Writes are immediately visible in this owner. Call flush before publishing a dependent frame commit.
 * No native NBT splitting, generation, elision, or live rebase is implemented by this byte-store adapter.
 */
public final class SectionStore implements Closeable {
    private static final SpaceId ROUTES = new SpaceId("unbound:section_routes");
    private static final SpaceId PLANES = new SpaceId("unbound:section_planes");
    private static final int ROUTE_MAGIC = 0x55535231, PLANE_MAGIC = 0x55535031, VALUE_MAGIC = 0x55535631;
    private final Pager pager;
    private final PagedValueStore coordinates;
    private final BiFunction<SpaceId, ExactInteger, byte[]> routeDigest;
    private final Map<LogicalChunkKey, UUID> pendingHeads = new LinkedHashMap<>();
    // Only immutable plane metadata is reused, and only by the thread running one bounded batch.
    // Ordinary reads still consult current heads and validate every value's complete owner.
    private final ThreadLocal<PlaneReads> planeReads = new ThreadLocal<>();
    private boolean closed;

    private record Plane(UUID id, UUID next, LogicalSectionKey identity, SpaceId values) {
        Plane(UUID id, UUID next, LogicalSectionKey identity) {
            this(id, next, identity, new SpaceId("unbound:section_values/" + id));
        }

        boolean ownsPlane(LogicalSectionKey key) {
            return identity.space().equals(key.space()) && identity.y().equals(key.y());
        }
    }
    private record Value(byte[] descriptor, byte[] payload, int version) { }

    private static final class PlaneReads {
        private SpaceId space;
        private ExactInteger y;
        private LogicalChunkKey route;
        private Plane plane;
    }

    @FunctionalInterface interface IoAction { void run() throws IOException; }

    /**
     * Reuses one exact route and one immutable decoded plane during a caller-owned batch.
     * The scope never holds this store's monitor across work: other callers retain ordinary
     * synchronized access with their own thread-local scope. Nested scopes restore their predecessor.
     */
    void withPlaneReads(IoAction action) throws IOException {
        Objects.requireNonNull(action, "action");
        PlaneReads previous = planeReads.get();
        planeReads.set(new PlaneReads());
        try { action.run(); }
        finally {
            if (previous == null) planeReads.remove();
            else planeReads.set(previous);
        }
    }

    public SectionStore(Pager pager, PagedValueStore coordinates) {
        this(pager, coordinates, CoordinateIdentity.LEGACY);
    }

    public SectionStore(Pager pager, PagedValueStore coordinates, CoordinateIdentity identity) {
        this(pager, coordinates, (space, y) -> digest(space, y, identity));
    }

    /** Package-private route injection proves that colliding digests never substitute for identity. */
    SectionStore(Pager pager, PagedValueStore coordinates, BiFunction<SpaceId, ExactInteger, byte[]> routeDigest) {
        this.pager = Objects.requireNonNull(pager, "pager");
        this.coordinates = Objects.requireNonNull(coordinates, "coordinates");
        this.routeDigest = Objects.requireNonNull(routeDigest, "routeDigest");
    }

    public synchronized Optional<StoredChunk> peek(LogicalSectionKey key) throws IOException {
        requireOpen();
        Plane plane = findPlane(key, route(key));
        if (plane == null) return Optional.empty();
        Value value = readValue(key, plane);
        return value == null ? Optional.empty() : Optional.of(new StoredChunk(value.payload(), value.version()));
    }

    public synchronized void store(LogicalSectionKey key, byte[] payload) throws IOException {
        store(key, payload, false);
    }

    synchronized void storeUnpublished(LogicalSectionKey key, byte[] payload) throws IOException {
        store(key, payload, true);
    }

    private void store(LogicalSectionKey key, byte[] payload, boolean unpublished) throws IOException {
        requireOpen();
        Objects.requireNonNull(payload, "payload");
        var route = route(key);
        Plane plane = findPlane(key, route);
        boolean fresh = plane == null;
        if (fresh) {
            UUID id;
            do { id = UUID.randomUUID(); } while (pager.peek(planeKey(id)).isPresent());
            plane = new Plane(id, head(route), new LogicalSectionKey(key.space(), ExactInteger.ZERO, key.y(), ExactInteger.ZERO));
            pager.store(planeKey(id), encodePlane(plane));
        }
        Value previous = readValue(key, plane);
        byte[] descriptor = previous == null ? descriptor(key) : previous.descriptor();
        var valueKey = valueKey(plane, key);
        byte[] encoded = encodeValue(descriptor, payload);
        if (unpublished) pager.storeUnpublished(valueKey, encoded);
        else pager.store(valueKey, encoded);
        if (fresh) pendingHeads.put(route, plane.id());
    }

    public synchronized void erase(LogicalSectionKey key) throws IOException {
        requireOpen();
        Plane plane = findPlane(key, route(key));
        if (plane != null && readValue(key, plane) != null) pager.erase(valueKey(plane, key));
    }

    public synchronized void flush() throws IOException {
        requireOpen();
        pager.flush(); // Every new immutable plane entry and its section values precede published heads.
        for (var pending : pendingHeads.entrySet()) pager.store(pending.getKey(), encodeHead(pending.getValue()));
        pager.flush();
        pendingHeads.clear();
    }

    @Override public synchronized void close() throws IOException {
        if (closed) return;
        try { flush(); } finally { closed = true; pager.close(); }
    }

    private Plane findPlane(LogicalSectionKey wanted, LogicalChunkKey route) throws IOException {
        PlaneReads reads = planeReads.get();
        // Collision buckets only prepend new, distinct plane identities. A verified
        // positive owner remains linked even when another writer publishes a new head.
        if (reads != null && reads.plane != null && reads.plane.ownsPlane(wanted)) return reads.plane;
        UUID cursor = head(route), slow = cursor, fast = cursor;
        while (cursor != null) {
            Plane plane = readPlane(cursor);
            if (plane.ownsPlane(wanted)) return plane;
            cursor = plane.next();
            slow = next(slow); fast = next(next(fast));
            if (slow != null && slow.equals(fast)) throw new IOException("Section-plane collision bucket contains a cycle");
        }
        return null;
    }

    private UUID next(UUID id) throws IOException { return id == null ? null : readPlane(id).next(); }

    private UUID head(LogicalChunkKey route) throws IOException {
        UUID pending = pendingHeads.get(route);
        if (pending != null) return pending;
        var stored = pager.peek(route);
        if (stored.isEmpty()) return null;
        try (var input = input(stored.orElseThrow().payload(), ROUTE_MAGIC)) {
            UUID head = uuid(input);
            end(input);
            return head;
        }
    }

    private Plane readPlane(UUID id) throws IOException {
        PlaneReads reads = planeReads.get();
        if (reads != null && reads.plane != null && reads.plane.id().equals(id)) return reads.plane;
        var stored = pager.peek(planeKey(id));
        if (stored.isEmpty()) throw new IOException("Published section plane is missing");
        try (var input = input(stored.orElseThrow().payload(), PLANE_MAGIC)) {
            LogicalSectionKey identity = identity(readDescriptor(input));
            if (identity.x().signum() != 0 || identity.z().signum() != 0) throw new IOException("Invalid section-plane identity");
            UUID next = input.readBoolean() ? uuid(input) : null;
            end(input);
            Plane plane = new Plane(id, next, identity);
            if (reads != null) reads.plane = plane;
            return plane;
        }
    }

    private Value readValue(LogicalSectionKey wanted, Plane plane) throws IOException {
        var stored = pager.peek(valueKey(plane, wanted));
        if (stored.isEmpty()) return null;
        var value = stored.orElseThrow();
        try (var input = input(value.payload(), VALUE_MAGIC)) {
            byte[] descriptor = readDescriptor(input);
            if (!wanted.equals(identity(descriptor))) throw new IOException("Stored section identity does not match the requested logical section");
            return new Value(descriptor, input.readAllBytes(), value.worldgenVersion());
        }
    }

    private byte[] descriptor(LogicalSectionKey key) throws IOException {
        return GameplayAddressPersistence.encode(coordinates, GameplayPosition.blocks(key.space(), key.x(), key.y(), key.z()));
    }

    private LogicalSectionKey identity(byte[] descriptor) throws IOException {
        try {
            GameplayPosition position = GameplayAddressPersistence.decode(coordinates, descriptor);
            if (position.x().fraction().signum() != 0 || position.y().fraction().signum() != 0 || position.z().fraction().signum() != 0)
                throw new IOException("A section identity must contain integer coordinates");
            return new LogicalSectionKey(position.space(), position.x().absoluteBlock(), position.y().absoluteBlock(), position.z().absoluteBlock());
        } catch (RuntimeException invalid) { throw new IOException("Invalid complete section identity", invalid); }
    }

    private byte[] encodePlane(Plane plane) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) {
            output.writeInt(PLANE_MAGIC); writeDescriptor(output, descriptor(plane.identity()));
            output.writeBoolean(plane.next() != null); if (plane.next() != null) uuid(output, plane.next());
        }
        return bytes.toByteArray();
    }

    private static byte[] encodeValue(byte[] descriptor, byte[] payload) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) {
            output.writeInt(VALUE_MAGIC); writeDescriptor(output, descriptor); output.write(payload);
        }
        return bytes.toByteArray();
    }

    private static byte[] encodeHead(UUID head) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) { output.writeInt(ROUTE_MAGIC); uuid(output, head); }
        return bytes.toByteArray();
    }

    private static void writeDescriptor(DataOutputStream output, byte[] descriptor) throws IOException {
        output.writeInt(descriptor.length); output.write(descriptor);
    }

    private static byte[] readDescriptor(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > GameplayAddressPersistence.INLINE_BYTES) throw new IOException("Invalid inline section descriptor");
        byte[] result = input.readNBytes(length);
        if (result.length != length) throw new IOException("Truncated section descriptor");
        return result;
    }

    private static DataInputStream input(byte[] payload, int magic) throws IOException {
        var input = new DataInputStream(new ByteArrayInputStream(payload));
        if (input.readInt() != magic) throw new IOException("Invalid section-store record");
        return input;
    }

    private static void end(DataInputStream input) throws IOException {
        if (input.read() != -1) throw new IOException("Trailing section-store metadata");
    }

    private LogicalChunkKey route(LogicalSectionKey key) {
        PlaneReads reads = planeReads.get();
        if (reads != null && reads.route != null && reads.space.equals(key.space()) && reads.y.equals(key.y())) return reads.route;
        byte[] digest = Objects.requireNonNull(routeDigest.apply(key.space(), key.y()), "route digest");
        if (digest.length != 32) throw new IllegalArgumentException("A section route must be a SHA-256-sized token");
        var route = new LogicalChunkKey(ROUTES, new BigInteger(1, Arrays.copyOfRange(digest, 0, 16)), new BigInteger(1, Arrays.copyOfRange(digest, 16, 32)));
        if (reads != null) { reads.space = key.space(); reads.y = key.y(); reads.route = route; }
        return route;
    }

    private static LogicalChunkKey planeKey(UUID id) {
        return new LogicalChunkKey(PLANES, ExactInteger.of(id.getMostSignificantBits()), ExactInteger.of(id.getLeastSignificantBits()));
    }

    private static LogicalChunkKey valueKey(Plane plane, LogicalSectionKey key) {
        return new LogicalChunkKey(plane.values(), key.x(), key.z());
    }

    private static byte[] digest(SpaceId space, ExactInteger y, CoordinateIdentity identity) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            String domain = identity == CoordinateIdentity.LEGACY ? "UNBOUND section plane 1\0" : "UNBOUND section plane 2\0";
            digest.update(domain.getBytes(StandardCharsets.UTF_8));
            digest.update(space.value().getBytes(StandardCharsets.UTF_8)); digest.update((byte)0);
            digest.update(identity.digest(y));
            return digest.digest();
        } catch (NoSuchAlgorithmException unavailable) { throw new IllegalStateException("SHA-256 unavailable", unavailable); }
    }

    private static UUID uuid(DataInputStream input) throws IOException { return new UUID(input.readLong(), input.readLong()); }
    private static void uuid(DataOutputStream output, UUID id) throws IOException { output.writeLong(id.getMostSignificantBits()); output.writeLong(id.getLeastSignificantBits()); }
    private void requireOpen() { if (closed) throw new IllegalStateException("Section store is closed"); }
}
