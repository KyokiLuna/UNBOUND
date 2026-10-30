package dev.kyoki.unbound.spatial;

import java.math.BigInteger;

/** A bounded private generation query, including native source neighbors; never a live chunk address. */
public record GenerationChunkPosition(int x, int z) {
    // Complete private dependency chain: canonical light neighbor 1, structure metadata owner 8,
    // feature-region read 8, raw biome neighbor 1, raw structure header radius 8, native exclusion 16.
    // FeatureIsolation bounds both owner/read regions; GenerationRawSource bounds the header region;
    // StructurePlacement.ExclusionZone.CODEC:145 bounds the final native query.
    public static final int QUERY_HALO_CHUNKS = 1 + 8 + 8 + 1 + 8 + 16;
    // RandomSpreadStructurePlacement.CODEC:24 limits spacing/separation to 4096 chunks.
    public static final int MAX_SPACING_CHUNKS = 4096;
    private static final int QUERY_LIMIT = PhysicalChunkPosition.LIMIT + QUERY_HALO_CHUNKS;
    private static final int CANDIDATE_LIMIT = QUERY_LIMIT + MAX_SPACING_CHUNKS;
    private static final BigInteger SECTOR_CHUNKS = BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS);

    public GenerationChunkPosition {
        check(x, z, CANDIDATE_LIMIT);
    }

    public static GenerationChunkPosition query(int x, int z) {
        check(x, z, QUERY_LIMIT);
        return new GenerationChunkPosition(x, z);
    }

    public LogicalChunkKey logical(SimulationOrigin origin) {
        return new LogicalChunkKey(origin.space(), origin.sectorX().multiply(SECTOR_CHUNKS).add(BigInteger.valueOf(x)),
                origin.sectorZ().multiply(SECTOR_CHUNKS).add(BigInteger.valueOf(z)));
    }

    public static GenerationChunkPosition project(SimulationOrigin origin, LogicalChunkKey position) {
        if (!origin.space().equals(position.space())) throw new IllegalArgumentException("Cross-space private generation sample");
        BigInteger x = position.x().subtract(origin.sectorX().multiply(SECTOR_CHUNKS));
        BigInteger z = position.z().subtract(origin.sectorZ().multiply(SECTOR_CHUNKS));
        BigInteger minimum = BigInteger.valueOf(-CANDIDATE_LIMIT), maximum = BigInteger.valueOf(CANDIDATE_LIMIT);
        if (x.compareTo(minimum) < 0 || x.compareTo(maximum) >= 0 || z.compareTo(minimum) < 0 || z.compareTo(maximum) >= 0)
            throw new IllegalArgumentException("Candidate is outside its bounded private generation neighborhood");
        // Only the checked finite local displacement is converted; the logical axes remain exact.
        return new GenerationChunkPosition(x.intValueExact(), z.intValueExact());
    }

    private static void check(int x, int z, int limit) {
        if (x < -limit || x >= limit || z < -limit || z >= limit)
            throw new IllegalArgumentException("Outside the bounded private generation neighborhood");
    }
}
