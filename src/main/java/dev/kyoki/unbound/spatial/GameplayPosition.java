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
        return blocks(space,ExactInteger.of(x),ExactInteger.of(y),ExactInteger.of(z));
    }
    public static GameplayPosition blocks(SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z) {
        return new GameplayPosition(space, LogicalAxis.ofBlock(x, ExactDecimal.ZERO),
                LogicalVerticalAxis.ofBlock(y, ExactDecimal.ZERO), LogicalAxis.ofBlock(z, ExactDecimal.ZERO));
    }

    public static GameplayPosition capture(SpaceId space, BigInteger sectorX, BigInteger sectorY, BigInteger sectorZ,
                                           double physicalX,double physicalY,double physicalZ) {
        return capture(space,ExactInteger.of(sectorX),ExactInteger.of(sectorY),ExactInteger.of(sectorZ),physicalX,physicalY,physicalZ);
    }
    public static GameplayPosition capture(SpaceId space, ExactInteger sectorX, ExactInteger sectorY, ExactInteger sectorZ,
                                           double physicalX, double physicalY, double physicalZ) {
        return capture(space, sectorX, new VerticalOrigin(sectorY), sectorZ, physicalX, physicalY, physicalZ);
    }

    /** Page-aware frame capture; the serialized logical axes still use their original sector units. */
    public static GameplayPosition capture(SpaceId space, ExactInteger sectorX, VerticalOrigin vertical, ExactInteger sectorZ,
                                           double physicalX, double physicalY, double physicalZ) {
        LogicalPosition horizontal = new SimulationOrigin(space, sectorX, sectorZ)
                .toLogical(new PhysicalPosition(physicalX, physicalY, physicalZ));
        return new GameplayPosition(space, horizontal.x(), vertical.toLogical(physicalY), horizontal.z());
    }

    public PhysicalPosition project(BigInteger sectorX,BigInteger sectorY,BigInteger sectorZ) {
        return project(ExactInteger.of(sectorX),ExactInteger.of(sectorY),ExactInteger.of(sectorZ));
    }
    public PhysicalPosition project(ExactInteger sectorX, ExactInteger sectorY, ExactInteger sectorZ) {
        return project(sectorX, new VerticalOrigin(sectorY), sectorZ);
    }

    public PhysicalPosition project(ExactInteger sectorX, VerticalOrigin vertical, ExactInteger sectorZ) {
        var block = projectBlock(new SimulationOrigin(space, sectorX, sectorZ), vertical);
        return new PhysicalPosition(withinBlock(block.x(), x.fraction()), withinBlock(block.y(), y.fraction()),
                withinBlock(block.z(), z.fraction()));
    }

    private static double withinBlock(int block, ExactDecimal fraction) {
        double value = ExactDecimal.of(block).add(fraction).doubleValue(); // UNBOUND-ALLOW: bounded gameplay projection
        return Math.floor(value) > block ? Math.nextDown(value) : value;
    }

    /** Select the exact voxel before projecting its fractional display or entity position. */
    public PhysicalBlockPosition projectBlock(SimulationOrigin frame, VerticalOrigin vertical) {
        if (!space.equals(frame.space())) throw new IllegalArgumentException("Cannot project a block across dimensions");
        return new PhysicalBlockPosition(SimulationOrigin.localBlock(frame.sectorX(), x), vertical.localBlock(y),
                SimulationOrigin.localBlock(frame.sectorZ(), z));
    }

    /** Add a bounded native displacement to every part of an exact origin, including its page offset. */
    public GameplayPosition offset(PhysicalPosition local) {
        return offset(component(local.x()), component(local.y()), component(local.z()));
    }

    /**
     * Advance exact authority by two accepted native observations in the same frame.
     * Subtract exact endpoint values before applying the displacement to the retained fractions.
     * Placement in a different frame must project this position and establish a new baseline.
     */
    public GameplayPosition movedByNativeDisplacement(PhysicalPosition before, PhysicalPosition after) {
        if (before.equals(after)) return this;
        return offset(nativeDifference(before.x(), after.x()), nativeDifference(before.y(), after.y()),
                nativeDifference(before.z(), after.z()));
    }

    private static ExactDecimal nativeDifference(double before, double after) {
        return before == after ? ExactDecimal.ZERO : ExactDecimal.of(after).subtract(ExactDecimal.of(before));
    }

    private static ExactDecimal component(double value) {
        return value == 0 ? ExactDecimal.ZERO : ExactDecimal.of(value);
    }

    private GameplayPosition offset(ExactDecimal deltaX, ExactDecimal deltaY, ExactDecimal deltaZ) {
        var movedX = shift(x, deltaX);
        var movedY = shift(y, deltaY);
        var movedZ = shift(z, deltaZ);
        return movedX == x && movedY == y && movedZ == z ? this : new GameplayPosition(space, movedX, movedY, movedZ);
    }

    // Retain unchanged axes verbatim, including any sparse or nonterminating
    // residual. Only a carry out of the current block needs a grid split.
    private static LogicalAxis shift(LogicalAxis axis, ExactDecimal delta) {
        if (delta.signum() == 0) return axis;
        var sum = axis.fraction().signum() == 0 ? delta : delta.add(axis.fraction());
        if (sum.floor().signum() == 0) return new LogicalAxis(axis.sector(), axis.block(), sum);
        var cell = GridMath.split(sum.floor().add(ExactInteger.of(axis.block())), LogicalAxis.SECTOR_BLOCKS);
        return new LogicalAxis(axis.sector().add(cell.index()), cell.offset(), sum.subtract(ExactDecimal.of(sum.floor())));
    }

    private static LogicalVerticalAxis shift(LogicalVerticalAxis axis, ExactDecimal delta) {
        if (delta.signum() == 0) return axis;
        var sum = axis.fraction().signum() == 0 ? delta : delta.add(axis.fraction());
        if (sum.floor().signum() == 0) return new LogicalVerticalAxis(axis.sector(), axis.block(), sum);
        var cell = GridMath.split(sum.floor().add(ExactInteger.of(axis.block())), LogicalVerticalAxis.SECTOR_BLOCKS);
        return new LogicalVerticalAxis(axis.sector().add(cell.index()), cell.offset(), sum.subtract(ExactDecimal.of(sum.floor())));
    }

    /** Centered sector choice keeps an arriving player below automatic-rebase thresholds. */
    public ExactInteger centeredSectorX() { return centered(x.sector(), x.block(), LogicalAxis.SECTOR_BLOCKS); }
    public ExactInteger centeredSectorY() { return centered(y.sector(), y.block(), LogicalVerticalAxis.SECTOR_BLOCKS); }
    public ExactInteger centeredSectorZ() { return centered(z.sector(), z.block(), LogicalAxis.SECTOR_BLOCKS); }
    public VerticalOrigin centeredVerticalPage() {
        return new VerticalOrigin(y.sector(), (y.block() + VerticalOrigin.PAGE_BLOCKS / 2) / VerticalOrigin.PAGE_BLOCKS);
    }

    private static ExactInteger centered(ExactInteger sector, int block, int size) {
        return block >= size / 2 ? sector.add(ExactInteger.ONE) : sector;
    }

    public String displayX() { return decimal(x.absoluteBlock(), x.fraction()).summary(256); }
    public String displayY() { return decimal(y.absoluteBlock(), y.fraction()).summary(256); }
    public String displayZ() { return decimal(z.absoluteBlock(), z.fraction()).summary(256); }
    private static ExactDecimal decimal(ExactInteger block, ExactDecimal fraction) { return ExactDecimal.of(block).add(fraction).stripTrailingZeros(); }
}
