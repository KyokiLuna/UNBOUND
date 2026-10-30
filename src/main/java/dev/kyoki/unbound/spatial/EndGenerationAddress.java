package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.Optional;

/** The End's finite center belongs to a logical address, independently of the live physical frame. */
public final class EndGenerationAddress {
    private static final BigInteger SECTOR = BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS);
    private static final BigInteger CENTRAL_CHUNK_RADIUS_SQUARED = BigInteger.valueOf(4096);
    private EndGenerationAddress() { }

    public record Column(int x, int z) { }

    public static boolean centralBiome(SimulationOrigin origin, int biomeX, int biomeZ) {
        BigInteger x = GridMath.split(logical(origin.sectorX(), Math.multiplyExact(biomeX, 4)), 16).index();
        BigInteger z = GridMath.split(logical(origin.sectorZ(), Math.multiplyExact(biomeZ, 4)), 16).index();
        return x.multiply(x).add(z.multiply(z)).compareTo(CENTRAL_CHUNK_RADIUS_SQUARED) <= 0;
    }

    /** Only coordinates proven inside a finite origin chart become primitive samples. */
    public static Optional<Column> nearOrigin(SimulationOrigin origin, int physicalX, int physicalZ, int bound) {
        if (bound < 0) throw new IllegalArgumentException("Negative origin chart bound");
        BigInteger x = logical(origin.sectorX(), physicalX), z = logical(origin.sectorZ(), physicalZ);
        BigInteger limit = BigInteger.valueOf(bound);
        if (x.abs().compareTo(limit) > 0 || z.abs().compareTo(limit) > 0) return Optional.empty();
        return Optional.of(new Column(x.intValueExact(), z.intValueExact()));
    }

    private static BigInteger logical(BigInteger sector, int physical) { return sector.multiply(SECTOR).add(BigInteger.valueOf(physical)); }
}
