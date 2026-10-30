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
    private static LogicalAxis axis(LogicalAxis source,boolean divide) {
        if(divide) {
            ExactInteger[] qr=source.absoluteBlock().floorDivRem(8);
            ExactDecimal fraction=ExactDecimal.of(qr[1]).add(source.fraction()).divideSmall(8);
            return LogicalAxis.ofBlock(qr[0],fraction);
        }
        ExactDecimal fraction=source.fraction().multiplySmall(8);
        ExactInteger carry=fraction.floor();
        return LogicalAxis.ofBlock(source.absoluteBlock().multiply(ExactInteger.of(8)).add(carry),fraction.subtract(ExactDecimal.of(carry)));
    }
}
