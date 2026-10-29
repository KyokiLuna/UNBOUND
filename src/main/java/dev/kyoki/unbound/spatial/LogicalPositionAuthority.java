package dev.kyoki.unbound.spatial;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Exact horizontal authority paired with its last observed native position and frame.
 * This immutable value does not mutate entities, worlds, origins, or persistence.
 * Engine adapters must publish a successor with the corresponding native mutation.
 */
public final class LogicalPositionAuthority {
    private final SimulationOrigin frame;
    private final LogicalPosition logical;
    private final PhysicalPosition physical;
    private final NativePositionProjection.Limit xLimit, zLimit;

    private LogicalPositionAuthority(SimulationOrigin frame, LogicalPosition logical, PhysicalPosition physical) {
        this(frame, logical, physical, NativePositionProjection.Limit.NONE, NativePositionProjection.Limit.NONE);
    }

    private LogicalPositionAuthority(SimulationOrigin frame, LogicalPosition logical, PhysicalPosition physical,
            NativePositionProjection.Limit xLimit, NativePositionProjection.Limit zLimit) {
        this.xLimit = Objects.requireNonNull(xLimit); this.zLimit = Objects.requireNonNull(zLimit);
        this.frame = Objects.requireNonNull(frame, "frame");
        this.logical = Objects.requireNonNull(logical, "logical");
        this.physical = Objects.requireNonNull(physical, "physical");
        if (!frame.space().equals(logical.space())) {
            throw new IllegalArgumentException("Position authority belongs to another space");
        }
        if (logical.y() != physical.y()) {
            throw new IllegalArgumentException("Horizontal authority and physical Y disagree");
        }
    }

    /** Establish authority once for a newly admitted native position in its known frame. */
    public static LogicalPositionAuthority bind(SimulationOrigin frame, PhysicalPosition physical) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(physical, "physical");
        return new LogicalPositionAuthority(frame, frame.toLogical(physical), physical);
    }

    /**
     * Prepare a native projection of already validated saved/transferred logical authority.
     * The caller must establish its provenance and install this physical value before admission.
     */
    public static LogicalPositionAuthority project(SimulationOrigin frame, LogicalPosition logical) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(logical, "logical");
        return new LogicalPositionAuthority(frame, logical, NativePositionProjection.project(frame, logical));
    }

    /** Restore authenticated persistence without quantizing a retained residual or limit. */
    public static LogicalPositionAuthority restore(SimulationOrigin frame, LogicalPosition logical,
            PhysicalPosition physical, NativePositionProjection.Limit xLimit, NativePositionProjection.Limit zLimit) {
        var result = new LogicalPositionAuthority(frame, logical, physical, xLimit, zLimit);
        result.requireNativeBlockProjection();
        requireLimit(logical.x(), physical.x(), xLimit);
        requireLimit(logical.z(), physical.z(), zLimit);
        return result;
    }

    private static void requireLimit(LogicalAxis axis, double physical,
            NativePositionProjection.Limit limit) {
        // requireNativeBlockProjection already proves the common integral component.
        // Compare fractions without expanding an arbitrarily tiny exact decimal scale.
        BigDecimal nativeFraction = new BigDecimal(physical).subtract(BigDecimal.valueOf((long)Math.floor(physical)));
        int side = nativeFraction.compareTo(axis.fraction());
        if (limit == NativePositionProjection.Limit.AT_MOST_EXACT && side > 0
                || limit == NativePositionProjection.Limit.AT_LEAST_EXACT && side < 0)
            throw new IllegalArgumentException("Restored native position crosses its exact collision limit");
    }

    public SimulationOrigin frame() { return frame; }
    public LogicalPosition logical() { return logical; }
    public PhysicalPosition physical() { return physical; }
    public NativePositionProjection.Limit xLimit() { return xLimit; }
    public NativePositionProjection.Limit zLimit() { return zLimit; }

    /**
     * A rounded double must not put the native block/section in another logical block.
     * Engine admission must prove this separately from retaining exact coordinate authority.
     */
    public void requireNativeBlockProjection() {
        BigInteger size = BigInteger.valueOf(LogicalAxis.SECTOR_BLOCKS);
        BigInteger x = frame.sectorX().multiply(size).add(BigInteger.valueOf((long)Math.floor(physical.x())));
        BigInteger z = frame.sectorZ().multiply(size).add(BigInteger.valueOf((long)Math.floor(physical.z())));
        if (!logical.x().absoluteBlock().equals(x) || !logical.z().absoluteBlock().equals(z)) {
            throw new IllegalStateException("Position authority and native block projection disagree");
        }
    }

    /** Refuse a stale origin or missed native write before deriving any successor. */
    public void requireCurrent(SimulationOrigin observedFrame, PhysicalPosition observedPhysical) {
        Objects.requireNonNull(observedFrame, "observedFrame");
        Objects.requireNonNull(observedPhysical, "observedPhysical");
        if (!frame.equals(observedFrame)) {
            throw new IllegalStateException("Position authority frame changed");
        }
        if (!physical.equals(observedPhysical)) {
            throw new IllegalStateException("Position authority physical position changed");
        }
    }

    /**
     * Ordinary native movement adds the exact difference of the old and new binary doubles.
     * Subtracting as doubles first, or rebuilding from the frame, loses retained fractions.
     * Y continues to use the existing horizontal-only model's native double authority.
     */
    public LogicalPositionAuthority move(SimulationOrigin observedFrame, PhysicalPosition observedPhysical,
            PhysicalPosition nextPhysical) {
        requireCurrent(observedFrame, observedPhysical);
        Objects.requireNonNull(nextPhysical, "nextPhysical");
        if (physical.equals(nextPhysical)) return this;
        LogicalPosition nextLogical = new LogicalPosition(logical.space(),
                movedAxis(logical.x(), physical.x(), nextPhysical.x()), nextPhysical.y(),
                movedAxis(logical.z(), physical.z(), nextPhysical.z()));
        return new LogicalPositionAuthority(frame, nextLogical, nextPhysical);
    }

    /**
     * Explicit accepted horizontal movement intent, e.g. the original collision-resolved Vec3d.
     * Quantization of the native endpoint does not erase the declared displacement. The engine
     * must use physical() for the original native position/cache/listener operation.
     */
    public LogicalPositionAuthority moveBy(SimulationOrigin observedFrame, PhysicalPosition observedPhysical,
            double deltaX, double nextPhysicalY, double deltaZ) {
        requireCurrent(observedFrame, observedPhysical);
        if (!Double.isFinite(deltaX) || !Double.isFinite(deltaZ) || !Double.isFinite(nextPhysicalY)) {
            throw new IllegalArgumentException("Nonfinite native movement intent");
        }
        return projectedMovement(new BigDecimal(deltaX), nextPhysicalY, new BigDecimal(deltaZ));
    }

    /** Validated native packet movement endpoints provide an exact endpoint difference. */
    public LogicalPositionAuthority moveToEndpoint(SimulationOrigin observedFrame, PhysicalPosition observedPhysical,
            PhysicalPosition validatedEndpoint) {
        requireCurrent(observedFrame, observedPhysical);
        Objects.requireNonNull(validatedEndpoint, "validatedEndpoint");
        return projectedMovement(new BigDecimal(validatedEndpoint.x()).subtract(new BigDecimal(physical.x())),
                validatedEndpoint.y(), new BigDecimal(validatedEndpoint.z()).subtract(new BigDecimal(physical.z())));
    }

    /** Native placement adopts changed coordinates while preserving untouched axis authority. */
    public LogicalPositionAuthority placedPhysical(SimulationOrigin observedFrame, PhysicalPosition observedPhysical,
            PhysicalPosition incoming) {
        requireCurrent(observedFrame, observedPhysical);
        if (incoming.equals(physical)) return this;
        var captured = frame.toLogical(incoming);
        var next = new LogicalPosition(logical.space(), incoming.x() == physical.x() ? logical.x() : captured.x(),
                incoming.y(), incoming.z() == physical.z() ? logical.z() : captured.z());
        var result = new LogicalPositionAuthority(frame, next, incoming,
                incoming.x() == physical.x() ? xLimit : NativePositionProjection.Limit.NONE,
                incoming.z() == physical.z() ? zLimit : NativePositionProjection.Limit.NONE);
        result.requireNativeBlockProjection();
        return result;
    }

    /** Absolute placement adopts an already validated logical destination, not an old residual. */
    public LogicalPositionAuthority positionedAt(SimulationOrigin observedFrame, PhysicalPosition observedPhysical,
            LogicalPosition destination) {
        requireCurrent(observedFrame, observedPhysical);
        return project(frame, destination);
    }

    private LogicalPositionAuthority projectedMovement(BigDecimal deltaX, double nextY, BigDecimal deltaZ) {
        LogicalPosition next = new LogicalPosition(logical.space(), movedAxis(logical.x(), deltaX), nextY,
                movedAxis(logical.z(), deltaZ));
        return new LogicalPositionAuthority(frame, next, NativePositionProjection.project(frame, next,
                deltaX.signum() == 0 ? xLimit : NativePositionProjection.Limit.NONE,
                deltaZ.signum() == 0 ? zLimit : NativePositionProjection.Limit.NONE),
                deltaX.signum() == 0 ? xLimit : NativePositionProjection.Limit.NONE,
                deltaZ.signum() == 0 ? zLimit : NativePositionProjection.Limit.NONE);
    }

    public LogicalPositionAuthority withCollisionClamps(LogicalAxis clippedX, NativePositionProjection.Limit limitX,
            LogicalAxis clippedZ, NativePositionProjection.Limit limitZ) {
        var next = new LogicalPosition(logical.space(), clippedX == null ? logical.x() : clippedX,
                logical.y(), clippedZ == null ? logical.z() : clippedZ);
        var x = clippedX == null ? xLimit : Objects.requireNonNull(limitX);
        var z = clippedZ == null ? zLimit : Objects.requireNonNull(limitZ);
        return new LogicalPositionAuthority(frame, next, NativePositionProjection.project(frame, next, x, z), x, z);
    }

    /** Original collision-plane witness deliberately clamps only genuinely clipped axes. */
    public LogicalPositionAuthority collisionMoved(SimulationOrigin observedFrame, PhysicalPosition observedPhysical,
            double deltaX, double nextPhysicalY, double deltaZ, LogicalAxis clippedX,
            NativePositionProjection.Limit limitX, LogicalAxis clippedZ, NativePositionProjection.Limit limitZ) {
        var moved = moveBy(observedFrame, observedPhysical, deltaX, nextPhysicalY, deltaZ);
        var next = new LogicalPosition(logical.space(), clippedX == null ? moved.logical.x() : clippedX,
                nextPhysicalY, clippedZ == null ? moved.logical.z() : clippedZ);
        var x = clippedX == null ? moved.xLimit : Objects.requireNonNull(limitX);
        var z = clippedZ == null ? moved.zLimit : Objects.requireNonNull(limitZ);
        return new LogicalPositionAuthority(frame, next, NativePositionProjection.project(frame, next, x, z), x, z);
    }

    public LogicalPositionAuthority projectedTo(SimulationOrigin target) {
        return new LogicalPositionAuthority(target, logical, NativePositionProjection.project(target, logical, xLimit, zLimit), xLimit, zLimit);
    }

    /**
     * Rebase changes only projection and frame; the exact logical object remains authority.
     * Project from that authority to avoid accumulating rounded subtraction on inverse shifts.
     * A coherent engine transaction must install this successor with all other frame state.
     */
    public LogicalPositionAuthority rebase(RebasePlan plan, PhysicalPosition observedPhysical) {
        Objects.requireNonNull(plan, "plan");
        requireCurrent(plan.before(), observedPhysical);
        return projectedTo(plan.after());
    }

    @Override public boolean equals(Object other) {
        return other instanceof LogicalPositionAuthority value && frame.equals(value.frame)
                && logical.equals(value.logical) && physical.equals(value.physical) && xLimit == value.xLimit && zLimit == value.zLimit;
    }

    @Override public int hashCode() { return Objects.hash(frame, logical, physical, xLimit, zLimit); }

    private static LogicalAxis movedAxis(LogicalAxis axis, double before, double after) {
        if (before == after) return axis;
        BigDecimal delta = new BigDecimal(after).subtract(new BigDecimal(before));
        return movedAxis(axis, delta);
    }

    private static LogicalAxis movedAxis(LogicalAxis axis, BigDecimal delta) {
        if (delta.signum() == 0) return axis;
        BigDecimal local = axis.fraction().add(delta);
        BigInteger whole = local.setScale(0, RoundingMode.FLOOR).toBigIntegerExact();
        return LogicalAxis.ofBlock(axis.absoluteBlock().add(whole), local.subtract(new BigDecimal(whole)));
    }
}
