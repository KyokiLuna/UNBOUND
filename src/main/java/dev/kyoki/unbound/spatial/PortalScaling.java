package dev.kyoki.unbound.spatial;

import java.util.Objects;

/** Exact Nether scaling operates on local remainders, never a flattened absolute decimal. */
public final class PortalScaling {
    private PortalScaling() { }
    public static GameplayPosition toNether(GameplayPosition source,SpaceId destination) { return scale(source,destination,true); }
    public static GameplayPosition toOverworld(GameplayPosition source,SpaceId destination) { return scale(source,destination,false); }
    private static GameplayPosition scale(GameplayPosition source,SpaceId destination,boolean divide) {
        Objects.requireNonNull(source);Objects.requireNonNull(destination);
        return new GameplayPosition(destination,axis(source.x(),divide),source.y(),axis(source.z(),divide));
    }
    private static LogicalAxis axis(LogicalAxis source, boolean divide) {
        int size = LogicalAxis.SECTOR_BLOCKS;
        if (divide) {
            var sector = GridMath.split(source.sector(), 8);
            int block = sector.offset() * (size / 8) + source.block() / 8;
            var fraction = ExactDecimal.of(source.block() % 8).add(source.fraction()).divideSmall(8);
            return new LogicalAxis(sector.index(), block, fraction);
        }
        var fraction = source.fraction().multiplySmall(8);
        var carry = fraction.floor();
        int local = source.block() * 8 + carry.intValueExact(); // UNBOUND-ALLOW: carry is in [0, 7]
        return new LogicalAxis(source.sector().shiftLeft(3).add(ExactInteger.of(local / size)),
                local % size, fraction.subtract(ExactDecimal.of(carry)));
    }
}
