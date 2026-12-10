package dev.kyoki.unbound.spatial;


import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Exact logical region routing with a bounded, sector-aligned native Anvil address.
 * The digest is a filename token, not an identity proof; storage must verify the
 * saved logical region and chunk keys independently of that token.
 */
public final class LogicalAnvilAddress {
    private static final int CHUNKS_PER_SECTOR =
            LogicalAxis.SECTOR_BLOCKS / PhysicalChunkPosition.CHUNK_BLOCKS;
    // Entire regions must fit the native signed chunk coordinates, so every
    // slot chooses the same naming family, including its external payload.
    private static final ExactInteger MIN_NATIVE_REGION = ExactInteger.of(Integer.MIN_VALUE)
            .divide(ExactInteger.of(LogicalRegionKey.REGION_CHUNKS));
    private static final ExactInteger MAX_NATIVE_REGION = ExactInteger.of(Integer.MAX_VALUE)
            .divide(ExactInteger.of(LogicalRegionKey.REGION_CHUNKS));

    private final LogicalChunkKey key;
    private final LogicalRegionKey region;
    private final SimulationOrigin storageFrame;
    private final PhysicalChunkPosition physical;
    private final String digest;

    private LogicalAnvilAddress(LogicalChunkKey key) {
        this.key = Objects.requireNonNull(key, "key");
        if (key.storageSlab() != null) throw new IllegalArgumentException("Native Anvil cannot address a compact storage slab");
        var x = GridMath.split(key.x(), CHUNKS_PER_SECTOR);
        var z = GridMath.split(key.z(), CHUNKS_PER_SECTOR);
        this.storageFrame = new SimulationOrigin(key.space(), x.index(), z.index());
        this.physical = new PhysicalChunkPosition(x.offset(), z.offset());
        var regionAddress = key.regionAddress();
        this.region = regionAddress.region();

        int nativeSlotMask = LogicalRegionKey.REGION_CHUNKS - 1;
        if (physical.x() < 0 || physical.x() >= CHUNKS_PER_SECTOR
                || physical.z() < 0 || physical.z() >= CHUNKS_PER_SECTOR
                || (physical.x() & nativeSlotMask) != regionAddress.localX()
                || (physical.z() & nativeSlotMask) != regionAddress.localZ()
                || !storageFrame.chunkKey(physical).equals(key)) {
            throw new IllegalStateException("Canonical Anvil address lost logical identity or its native region slot");
        }
        this.digest = regionDigest(region);
    }

    public static LogicalAnvilAddress of(LogicalChunkKey key) {
        return new LogicalAnvilAddress(key);
    }

    public LogicalChunkKey key() { return key; }
    public LogicalRegionKey region() { return region; }
    public SimulationOrigin storageFrame() { return storageFrame; }
    public PhysicalChunkPosition physical() { return physical; }
    public String digest() { return digest; }

    /** Legacy ZERO files retain their original names even after their frame changes. */
    public boolean usesLegacyNativeNames() {
        return fitsNativeRegion(region.x()) && fitsNativeRegion(region.z());
    }

    /** Stable flat name; the request's temporary physical region never enters it. */
    public String nativeRegionFileName() { // UNBOUND-ALLOW: attempt-1 native file-name string only; this class opens nothing (pager/ owns all UNBOUND files)
        return usesLegacyNativeNames()
                ? "r." + region.x().intValueExact() + "." + region.z().intValueExact() + ".mca" // UNBOUND-ALLOW: attempt-1 native file-name string only; this class opens nothing (pager/ owns all UNBOUND files)
                : "r." + digest + ".mca"; // UNBOUND-ALLOW: attempt-1 native file-name string only; this class opens nothing (pager/ owns all UNBOUND files)
    }

    /** Exact SpatialNbt.writeRegion metadata belongs beside this native container. */
    public String nativeRegionIdentityFileName() {
        return usesLegacyNativeNames()
                ? "r." + region.x().intValueExact() + "." + region.z().intValueExact() + ".unbound.key.dat"
                : "r." + digest + ".key.dat";
    }

    /** Covers original external reads, writes and deletions as well as internal slots. */
    public String nativeExternalFileName() {
        if (usesLegacyNativeNames())
            return "c." + key.x().intValueExact() + "." + key.z().intValueExact() + ".mcc";
        var slot = key.regionAddress();
        return "unbound." + digest + ".c." + slot.localX() + "." + slot.localZ() + ".mcc";
    }

    private static boolean fitsNativeRegion(ExactInteger coordinate) {
        return coordinate.compareTo(MIN_NATIVE_REGION) >= 0 && coordinate.compareTo(MAX_NATIVE_REGION) <= 0;
    }

    /** Stable filename token shared by native Anvil and the pager, without constructing a native frame. */
    public static String regionDigest(LogicalRegionKey region) {
        return regionDigest(region, CoordinateIdentity.LEGACY);
    }

    public static String regionDigest(LogicalRegionKey region, CoordinateIdentity identity) {
        ExactInteger slab = region.storageSlab();
        if (slab != null && identity != CoordinateIdentity.COMPACT_NUMERIC) {
            throw new IllegalArgumentException("Exact storage slabs require the compact coordinate identity");
        }
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            if(slab == null && region.x().isDense() && region.z().isDense()) {
                // Existing worlds keep their original bounded routing spelling.
                String coordinates=region.space().value()+"\n"+region.x().toBigIntegerExact()+"\n"+region.z().toBigIntegerExact();
                digest.update(coordinates.getBytes(StandardCharsets.UTF_8));
            } else {
                // The digest routes a region; the pager separately checks its complete exact key.
                String domain = identity == CoordinateIdentity.LEGACY ? "UNBOUND radix region 1\0" : "UNBOUND numeric region 2\0";
                if (slab != null) domain = "UNBOUND numeric slab region 2\0";
                digest.update(domain.getBytes(StandardCharsets.UTF_8));
                byte[] space=region.space().value().getBytes(StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(space.length).array());
                digest.update(space);digest.update(identity.digest(region.x()));digest.update(identity.digest(region.z()));
                if (slab != null) digest.update(identity.digest(slab));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Required SHA-256 digest is unavailable", failure);
        }
    }

    @Override public boolean equals(Object other) {
        return other instanceof LogicalAnvilAddress address && key.equals(address.key);
    }

    @Override public int hashCode() { return key.hashCode(); }
}
