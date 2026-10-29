package dev.kyoki.unbound.spatial;

/** A frame-change calculation, not an engine mutation. Integration must migrate all active state atomically. */
public record RebasePlan(SimulationOrigin before, SimulationOrigin after, int deltaX, int deltaZ,
        boolean stationaryMember) {
    /** An individual requested rebase must move; retain the original four-argument contract. */
    public RebasePlan(SimulationOrigin before, SimulationOrigin after, int deltaX, int deltaZ) {
        this(before, after, deltaX, deltaZ, false);
    }
    public RebasePlan {
        if (before == null || after == null || !before.shifted(deltaX, deltaZ).equals(after)) {
            throw new IllegalArgumentException("Origin and displacement disagree");
        }
        if (stationaryMember != (deltaX == 0 && deltaZ == 0))
            throw new IllegalArgumentException(stationaryMember ? "Stationary member has a displacement" : "Empty rebase");
    }

    /** Coordinate-stationary participant in another world's real all-world transaction.
     * This data value grants no native mutation or publication permission. */
    public static RebasePlan stationary(SimulationOrigin origin) {
        return new RebasePlan(origin, origin, 0, 0, true);
    }

    /** The complete coordinator action must move at least one represented world. */
    public static void requireMovingMember(Iterable<RebasePlan> plans) {
        if (plans == null) throw new IllegalArgumentException("Missing cohort plans");
        boolean moving = false;
        for (var plan : plans) {
            if (plan == null) throw new IllegalArgumentException("Missing cohort member");
            moving |= !plan.stationaryMember();
        }
        if (!moving) throw new IllegalArgumentException("Empty rebase cohort");
    }

    /** The plan that undoes this one. A stationary member is its own inverse. */
    public RebasePlan inverse() {
        return new RebasePlan(after, before, Math.negateExact(deltaX), Math.negateExact(deltaZ), stationaryMember);
    }

    /**
     * Sequential composition: apply {@code this}, then {@code next}. {@code next} must start in the frame
     * this plan ends in. A net-zero result is the stationary plan of the starting frame, so
     * {@code plan.then(plan.inverse())} is the identity element {@link #stationary(SimulationOrigin)}.
     * Pure arithmetic: composing plans never moves anything in the engine.
     */
    public RebasePlan then(RebasePlan next) {
        if (next == null) throw new IllegalArgumentException("Missing plan");
        if (!after.equals(next.before)) throw new IllegalArgumentException("Plans do not chain: frames differ");
        int dx, dz;
        try {
            dx = Math.addExact(deltaX, next.deltaX);
            dz = Math.addExact(deltaZ, next.deltaZ);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Composed displacement overflows");
        }
        return new RebasePlan(before, next.after, dx, dz, dx == 0 && dz == 0);
    }

    public Projection project(PhysicalPosition position) {
        PhysicalPosition translated = new PhysicalPosition(position.x() - deltaX, position.y(), position.z() - deltaZ);
        // Subtraction at a new double exponent can round fractional bits. Keep the exact logical
        // position as authority; the engine adapter must retain it when committing the projection.
        return new Projection(before.toLogical(position), translated);
    }
    public record Projection(LogicalPosition logical, PhysicalPosition physical) { }
}
