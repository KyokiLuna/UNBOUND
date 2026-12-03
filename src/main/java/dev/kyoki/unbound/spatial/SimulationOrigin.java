package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.math.BigDecimal;
import java.util.Objects;

/** Immutable frame. Origins are sector-aligned (therefore chunk- and region-aligned). */
public record SimulationOrigin(SpaceId space, ExactInteger sectorX, ExactInteger sectorZ) {
    private static final ExactInteger SIZE = ExactInteger.of(LogicalAxis.SECTOR_BLOCKS);
    public SimulationOrigin(SpaceId space,BigInteger sectorX,BigInteger sectorZ) { this(space,ExactInteger.of(sectorX),ExactInteger.of(sectorZ)); }
    public SimulationOrigin {
        Objects.requireNonNull(space, "space"); Objects.requireNonNull(sectorX, "sectorX"); Objects.requireNonNull(sectorZ, "sectorZ");
    }
    public static SimulationOrigin zero(SpaceId space) { return new SimulationOrigin(space, ExactInteger.ZERO, ExactInteger.ZERO); }
    public boolean isZero() { return sectorX.signum() == 0 && sectorZ.signum() == 0; }

    public LogicalPosition toLogical(PhysicalPosition physical) {
        return new LogicalPosition(space, axis(sectorX, physical.x()), physical.y(), axis(sectorZ, physical.z()));
    }

    public PhysicalPosition toPhysical(LogicalPosition logical) {
        requireSpace(logical.space());
        return new PhysicalPosition(local(sectorX, logical.x()), logical.y(), local(sectorZ, logical.z()));
    }

    public LogicalBlockKey blockKey(int physicalX, int y, int physicalZ) {
        return new LogicalBlockKey(space, sectorX.multiply(SIZE).add(ExactInteger.of(physicalX)), y,
                sectorZ.multiply(SIZE).add(ExactInteger.of(physicalZ)));
    }

    public LogicalChunkKey chunkKey(PhysicalChunkPosition physical) {
        ExactInteger chunksPerSector = ExactInteger.of(LogicalAxis.SECTOR_BLOCKS / PhysicalChunkPosition.CHUNK_BLOCKS);
        return new LogicalChunkKey(space, sectorX.multiply(chunksPerSector).add(ExactInteger.of(physical.x())),
                sectorZ.multiply(chunksPerSector).add(ExactInteger.of(physical.z())));
    }

    /**
     * Recover a persisted horizontal frame from its exact logical chunk identity
     * and saved physical address. A region slot alone cannot identify this frame.
     * This proves arithmetic consistency only; the caller must authenticate the
     * payload and native storage route before using it for installed loading.
     */
    public static SimulationOrigin fromChunkAddress(LogicalChunkKey logical, PhysicalChunkPosition physical) {
        Objects.requireNonNull(logical, "logical");
        Objects.requireNonNull(physical, "physical");
        ExactInteger chunksPerSector = ExactInteger.of(LogicalAxis.SECTOR_BLOCKS / PhysicalChunkPosition.CHUNK_BLOCKS);
        ExactInteger[] x = logical.x().subtract(ExactInteger.of(physical.x())).divideAndRemainder(chunksPerSector);
        ExactInteger[] z = logical.z().subtract(ExactInteger.of(physical.z())).divideAndRemainder(chunksPerSector);
        if (x[1].signum() != 0 || z[1].signum() != 0) {
            throw new IllegalArgumentException("Saved chunk identity and address do not define a sector-aligned frame");
        }
        return new SimulationOrigin(logical.space(), x[0], z[0]);
    }

    public PhysicalChunkPosition physicalChunk(LogicalChunkKey logical) {
        requireSpace(logical.space());
        ExactInteger chunksPerSector = ExactInteger.of(LogicalAxis.SECTOR_BLOCKS / PhysicalChunkPosition.CHUNK_BLOCKS);
        ExactInteger x = logical.x().subtract(sectorX.multiply(chunksPerSector));
        ExactInteger z = logical.z().subtract(sectorZ.multiply(chunksPerSector));
        ExactInteger minimum = ExactInteger.of(-PhysicalChunkPosition.LIMIT);
        ExactInteger maximum = ExactInteger.of(PhysicalChunkPosition.LIMIT);
        if (x.compareTo(minimum) < 0 || x.compareTo(maximum) >= 0 || z.compareTo(minimum) < 0 || z.compareTo(maximum) >= 0) {
            throw new IllegalArgumentException("Logical chunk is outside this simulation window");
        }
        return new PhysicalChunkPosition(x.intValueExact(), z.intValueExact());
    }

    public SimulationOrigin shifted(int blockDeltaX, int blockDeltaZ) {
        if (blockDeltaX % LogicalAxis.SECTOR_BLOCKS != 0 || blockDeltaZ % LogicalAxis.SECTOR_BLOCKS != 0) {
            throw new IllegalArgumentException("Origin shift must be sector-aligned");
        }
        return new SimulationOrigin(space, sectorX.add(ExactInteger.of(blockDeltaX / LogicalAxis.SECTOR_BLOCKS)),
                sectorZ.add(ExactInteger.of(blockDeltaZ / LogicalAxis.SECTOR_BLOCKS)));
    }

    private static LogicalAxis axis(ExactInteger originSector, double physical) {
        long floor = (long) Math.floor(physical);
        var containing = originSector.add(ExactInteger.of(Math.floorDiv(floor, LogicalAxis.SECTOR_BLOCKS)));
        return new LogicalAxis(containing, Math.floorMod(floor, LogicalAxis.SECTOR_BLOCKS),
                ExactDecimal.of(physical).subtract(ExactDecimal.of(ExactInteger.of(floor))));
    }

    private static double local(ExactInteger originSector, LogicalAxis logical) {
        int block = localBlock(originSector, logical);
        double value = ExactDecimal.of(block).add(logical.fraction()).doubleValue(); // UNBOUND-ALLOW: bounded physical projection
        return Math.floor(value) > block ? Math.nextDown(value) : value;
    }

    static int localBlock(ExactInteger originSector, LogicalAxis logical) {
        int limit = PhysicalPosition.HORIZONTAL_LIMIT;
        int sectorLimit = limit / LogicalAxis.SECTOR_BLOCKS + 1;
        final int sectorDelta;
        try { sectorDelta = logical.sector().boundedDifference(originSector, -sectorLimit, sectorLimit); }
        catch (ArithmeticException outside) { throw new IllegalArgumentException("Logical position is outside this simulation window", outside); }
        int delta = sectorDelta * LogicalAxis.SECTOR_BLOCKS + logical.block();
        if (delta < -limit || delta >= limit) {
            throw new IllegalArgumentException("Logical position is outside this simulation window");
        }
        return delta;
    }

    private void requireSpace(SpaceId other) {
        if (!space.equals(other)) throw new IllegalArgumentException("Cross-space conversion requires a portal transform");
    }
}
