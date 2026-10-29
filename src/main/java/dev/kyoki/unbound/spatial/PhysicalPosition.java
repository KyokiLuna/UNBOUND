package dev.kyoki.unbound.spatial;

/** Bounded vanilla coordinates. Vertical virtualization is deliberately not implemented yet. */
public record PhysicalPosition(double x, double y, double z) {
    public static final int HORIZONTAL_LIMIT = 30_000_000;
    public PhysicalPosition {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Nonfinite physical position");
        }
        // Signed zero is one spatial location, including through logical transforms.
        if (x == 0) x = 0;
        if (y == 0) y = 0;
        if (z == 0) z = 0;
        if (Math.abs(x) >= HORIZONTAL_LIMIT || Math.abs(z) >= HORIZONTAL_LIMIT) {
            throw new IllegalArgumentException("Outside the safe vanilla horizontal envelope");
        }
    }
}
