package dev.kyoki.unbound.spatial;

/** A bounded compass direction obtained from exact logical differences, never from a floating logical radius. */
public record LogicalDirection(double x, double z) {
    private static final int PRECISION=1_073_741_824;
    public static LogicalDirection toBlockCenter(GameplayPosition from, GameplayPosition block) {
        return between(from, new GameplayPosition(block.space(), LogicalAxis.ofBlock(block.x().absoluteBlock(), ExactDecimal.parse("0.5")),
                block.y(), LogicalAxis.ofBlock(block.z().absoluteBlock(), ExactDecimal.parse("0.5"))));
    }
    public static LogicalDirection between(GameplayPosition from, GameplayPosition to) {
        if (!from.space().equals(to.space())) throw new IllegalArgumentException("Compass target is in another dimension");
        ExactDecimal dx=ExactDecimal.of(to.x().absoluteBlock().subtract(from.x().absoluteBlock())).add(to.x().fraction()).subtract(from.x().fraction());
        ExactDecimal dz=ExactDecimal.of(to.z().absoluteBlock().subtract(from.z().absoluteBlock())).add(to.z().fraction()).subtract(from.z().fraction());
        ExactDecimal radius=dx.abs().compareTo(dz.abs())>=0?dx.abs():dz.abs();
        if (radius.signum() == 0) return new LogicalDirection(0, 0);
        int bx=dx.ratioScaledTo(radius,PRECISION),bz=dz.ratioScaledTo(radius,PRECISION);
        return new LogicalDirection(bx / 1073741824.0, bz / 1073741824.0);
    }
}
