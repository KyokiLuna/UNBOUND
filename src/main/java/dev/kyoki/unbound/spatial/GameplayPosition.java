package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/** Exact three-axis gameplay address; only a checked frame-local displacement becomes a double. */
public record GameplayPosition(SpaceId space, LogicalAxis x, LogicalVerticalAxis y, LogicalAxis z) {
    public GameplayPosition {
        Objects.requireNonNull(space); Objects.requireNonNull(x); Objects.requireNonNull(y); Objects.requireNonNull(z);
    }

    public static GameplayPosition blocks(SpaceId space, BigInteger x, BigInteger y, BigInteger z) {
        return new GameplayPosition(space, LogicalAxis.ofBlock(x, BigDecimal.ZERO),
                LogicalVerticalAxis.ofBlock(y, BigDecimal.ZERO), LogicalAxis.ofBlock(z, BigDecimal.ZERO));
    }

    public static GameplayPosition capture(SpaceId space, BigInteger sectorX, BigInteger sectorY, BigInteger sectorZ,
                                           double physicalX, double physicalY, double physicalZ) {
        LogicalPosition horizontal = new SimulationOrigin(space, sectorX, sectorZ)
                .toLogical(new PhysicalPosition(physicalX, physicalY, physicalZ));
        return new GameplayPosition(space, horizontal.x(), new VerticalOrigin(sectorY).toLogical(physicalY), horizontal.z());
    }

    public PhysicalPosition project(BigInteger sectorX, BigInteger sectorY, BigInteger sectorZ) {
        double localY = new VerticalOrigin(sectorY).toPhysical(y);
        return new SimulationOrigin(space, sectorX, sectorZ).toPhysical(new LogicalPosition(space, x, localY, z));
    }

    /** Centered sector choice keeps an arriving player below automatic-rebase thresholds. */
    public BigInteger centeredSectorX() { return centered(x.absoluteBlock(), LogicalAxis.SECTOR_BLOCKS); }
    public BigInteger centeredSectorY() { return centered(y.absoluteBlock(), LogicalVerticalAxis.SECTOR_BLOCKS); }
    public BigInteger centeredSectorZ() { return centered(z.absoluteBlock(), LogicalAxis.SECTOR_BLOCKS); }

    private static BigInteger centered(BigInteger block, int size) {
        return GridMath.split(block.add(BigInteger.valueOf(size / 2)), size).index();
    }

    public String displayX() { return decimal(x.absoluteBlock(), x.fraction()).toPlainString(); }
    public String displayY() { return decimal(y.absoluteBlock(), y.fraction()).toPlainString(); }
    public String displayZ() { return decimal(z.absoluteBlock(), z.fraction()).toPlainString(); }
    private static BigDecimal decimal(BigInteger block, BigDecimal fraction) { return new BigDecimal(block).add(fraction).stripTrailingZeros(); }
}
