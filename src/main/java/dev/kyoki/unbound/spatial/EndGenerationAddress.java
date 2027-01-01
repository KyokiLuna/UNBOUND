package dev.kyoki.unbound.spatial;


import java.util.Optional;

/** The End's finite center belongs to a logical address, independently of the live physical frame. */
public final class EndGenerationAddress {
    private static final ExactInteger SECTOR = ExactInteger.of(FrameConstants.SECTOR_BLOCKS);
    private static final ExactInteger CENTRAL_CHUNK_RADIUS_SQUARED = ExactInteger.of(4096);
    private EndGenerationAddress() { }

    public record Column(int x, int z) { }

    /**
     * Intersection of a captured physical frame with the finite End center.
     * A signed block offset can reach at most 2^31 blocks. Even allowing
     * the outer blend, the next whole sector beyond that cannot reach it.
     * Work in chunks so that both extreme translations fit before clipping.
     * Every instance denotes one capture, including when both axes miss.
     */
    public static final class Projection {
        public static final int OUTER = 2048;
        private static final int RANGE = Math.floorDiv(Integer.MAX_VALUE, FrameConstants.SECTOR_BLOCKS) + 1;
        private final int chunkX, chunkZ;
        private final boolean reachable;

        public Projection(SimulationOrigin origin) {
            reachable = origin.sectorX().hasBoundedDifference(ExactInteger.ZERO, -RANGE, RANGE)
                    && origin.sectorZ().hasBoundedDifference(ExactInteger.ZERO, -RANGE, RANGE);
            chunkX = reachable ? origin.sectorX().boundedDifference(ExactInteger.ZERO, -RANGE, RANGE)
                    * FrameConstants.SECTOR_CHUNKS : 0;
            chunkZ = reachable ? origin.sectorZ().boundedDifference(ExactInteger.ZERO, -RANGE, RANGE)
                    * FrameConstants.SECTOR_CHUNKS : 0;
        }

        public boolean centralBiome(int biomeX, int biomeZ) {
            int x = chunkX + Math.floorDiv(Math.multiplyExact(biomeX, 4), 16);
            int z = chunkZ + Math.floorDiv(Math.multiplyExact(biomeZ, 4), 16);
            return reachable && Math.abs(x) <= 64 && Math.abs(z) <= 64 && x * x + z * z <= 4096;
        }

        public Optional<Column> nativeIsland(int physicalX, int physicalZ) {
            if (!reachable) return Optional.empty();
            int x = chunkX + Math.floorDiv(physicalX, 16);
            int z = chunkZ + Math.floorDiv(physicalZ, 16);
            if (Math.abs(x) > OUTER / 16 || Math.abs(z) > OUTER / 16) return Optional.empty();
            int bx = x * 16 + Math.floorMod(physicalX, 16);
            int bz = z * 16 + Math.floorMod(physicalZ, 16);
            if (bx > OUTER || bz > OUTER) return Optional.empty();
            return Optional.of(new Column(bx, bz));
        }
    }

    public static boolean centralBiome(SimulationOrigin origin, int biomeX, int biomeZ) {
        ExactInteger x = GridMath.split(logical(origin.sectorX(), Math.multiplyExact(biomeX, 4)), 16).index();
        ExactInteger z = GridMath.split(logical(origin.sectorZ(), Math.multiplyExact(biomeZ, 4)), 16).index();
        if(x.abs().compareTo(ExactInteger.of(64))>0 || z.abs().compareTo(ExactInteger.of(64))>0)return false;
        return x.multiply(x).add(z.multiply(z)).compareTo(CENTRAL_CHUNK_RADIUS_SQUARED) <= 0;
    }

    /** Only coordinates proven inside a finite origin chart become primitive samples. */
    public static Optional<Column> nearOrigin(SimulationOrigin origin, int physicalX, int physicalZ, int bound) {
        if (bound < 0) throw new IllegalArgumentException("Negative origin chart bound");
        ExactInteger x = logical(origin.sectorX(), physicalX), z = logical(origin.sectorZ(), physicalZ);
        ExactInteger limit = ExactInteger.of(bound);
        if (x.abs().compareTo(limit) > 0 || z.abs().compareTo(limit) > 0) return Optional.empty();
        return Optional.of(new Column(x.intValueExact(), z.intValueExact()));
    }

    private static ExactInteger logical(ExactInteger sector, int physical) { return sector.multiply(SECTOR).add(ExactInteger.of(physical)); }
}
