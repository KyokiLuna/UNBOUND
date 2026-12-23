package dev.kyoki.unbound.spatial;

/** Frame-local biome indices. The native source takes quart coordinates, four blocks per unit. */
public final class CheckerboardGrid {
    private final int shift, count;
    private final long phaseX, phaseZ;

    public CheckerboardGrid(SimulationOrigin origin, int scale, int count) {
        if (scale < 0 || scale > 62 || count <= 0) throw new IllegalArgumentException("Invalid checkerboard");
        // 1.20.1 shifts an int by scale + 2. Preserve its shift distance for all 63 codec settings.
        shift = (scale + 2) & 31;
        this.count = count;
        ExactInteger period = ExactInteger.of(count).shiftLeft(shift);
        phaseX = phase(origin.sectorX(), period);
        phaseZ = phase(origin.sectorZ(), period);
    }

    private static long phase(ExactInteger sector, ExactInteger period) {
        // Follow the stored chart like GridMath.floorOffset. Only the residue is bounded:
        // fewer than 2^31 entries times at most 2^31 quarts per cell.
        return sector.chartOffset().multiply(ExactInteger.of(FrameConstants.SECTOR_BLOCKS / 4))
                .mod(period).longValueExact();
    }

    public int index(int quartX, int quartZ) {
        return Math.floorMod(((phaseX + quartX) >> shift) + ((phaseZ + quartZ) >> shift), count);
    }
}
