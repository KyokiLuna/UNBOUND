package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Objects;

/** Nether coordinate scaling keeps the exact fractional remainder, including for negative blocks. */
public final class PortalScaling {
    private static final BigDecimal EIGHT = BigDecimal.valueOf(8);
    private PortalScaling() { }

    public static GameplayPosition toNether(GameplayPosition source, SpaceId destination) {
        return scale(source, destination, true);
    }

    public static GameplayPosition toOverworld(GameplayPosition source, SpaceId destination) {
        return scale(source, destination, false);
    }

    private static GameplayPosition scale(GameplayPosition source, SpaceId destination, boolean divide) {
        Objects.requireNonNull(source, "source");
        return new GameplayPosition(Objects.requireNonNull(destination, "destination"), axis(source.x(), divide), source.y(), axis(source.z(), divide));
    }

    private static LogicalAxis axis(LogicalAxis source, boolean divide) {
        BigDecimal exact = new BigDecimal(source.absoluteBlock()).add(source.fraction());
        BigDecimal scaled = divide ? exact.divide(EIGHT) : exact.multiply(EIGHT);
        BigInteger block = scaled.setScale(0, RoundingMode.FLOOR).toBigIntegerExact();
        return LogicalAxis.ofBlock(block, scaled.subtract(new BigDecimal(block)));
    }
}
