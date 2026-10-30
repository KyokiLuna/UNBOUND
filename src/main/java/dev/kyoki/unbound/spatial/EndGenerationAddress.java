package dev.kyoki.unbound.spatial;


import java.util.Optional;

/** The End's finite center belongs to a logical address, independently of the live physical frame. */
public final class EndGenerationAddress {
    private static final ExactInteger SECTOR = ExactInteger.of(FrameConstants.SECTOR_BLOCKS);
    private static final ExactInteger CENTRAL_CHUNK_RADIUS_SQUARED = ExactInteger.of(4096);
    private EndGenerationAddress() { }

    public record Column(int x, int z) { }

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
