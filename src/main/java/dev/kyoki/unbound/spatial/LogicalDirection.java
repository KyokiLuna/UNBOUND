package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;

/** A bounded compass direction obtained from exact logical differences, never from a floating logical radius. */
public record LogicalDirection(double x, double z) {
    private static final BigInteger PRECISION = BigInteger.ONE.shiftLeft(30);
    public static LogicalDirection toBlockCenter(GameplayPosition from, GameplayPosition block) {
        return between(from, new GameplayPosition(block.space(), LogicalAxis.ofBlock(block.x().absoluteBlock(), new BigDecimal("0.5")),
                block.y(), LogicalAxis.ofBlock(block.z().absoluteBlock(), new BigDecimal("0.5"))));
    }
    public static LogicalDirection between(GameplayPosition from, GameplayPosition to) {
        if (!from.space().equals(to.space())) throw new IllegalArgumentException("Compass target is in another dimension");
        BigDecimal dx = new BigDecimal(to.x().absoluteBlock().subtract(from.x().absoluteBlock())).add(to.x().fraction()).subtract(from.x().fraction());
        BigDecimal dz = new BigDecimal(to.z().absoluteBlock().subtract(from.z().absoluteBlock())).add(to.z().fraction()).subtract(from.z().fraction());
        int scale = Math.max(0, Math.max(dx.scale(), dz.scale()));
        BigInteger ix = dx.setScale(scale).unscaledValue(), iz = dz.setScale(scale).unscaledValue();
        BigInteger radius = ix.abs().max(iz.abs());
        if (radius.signum() == 0) return new LogicalDirection(0, 0);
        int bx = ix.multiply(PRECISION).divide(radius).intValueExact();
        int bz = iz.multiply(PRECISION).divide(radius).intValueExact();
        return new LogicalDirection(bx / 1073741824.0, bz / 1073741824.0);
    }
}
