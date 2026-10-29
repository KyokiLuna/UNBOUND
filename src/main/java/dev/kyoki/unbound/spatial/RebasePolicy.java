package dev.kyoki.unbound.spatial;

import java.util.Optional;

/** Hysteresis leaves the player near the new origin instead of bouncing between adjacent frames. */
public record RebasePolicy(int thresholdBlocks) {
    public static final int DEFAULT_THRESHOLD = FrameConstants.REBASE_THRESHOLD_BLOCKS;
    public RebasePolicy {
        if (thresholdBlocks <= LogicalAxis.SECTOR_BLOCKS / 2 || thresholdBlocks > LogicalAxis.SECTOR_BLOCKS) {
            throw new IllegalArgumentException("Threshold must be in (" + LogicalAxis.SECTOR_BLOCKS / 2 + ", " + LogicalAxis.SECTOR_BLOCKS + "]");
        }
    }
    public Optional<RebasePlan> plan(SimulationOrigin origin, PhysicalPosition player) {
        int dx = displacement(player.x());
        int dz = displacement(player.z());
        return dx == 0 && dz == 0 ? Optional.empty() : Optional.of(new RebasePlan(origin, origin.shifted(dx, dz), dx, dz));
    }
    private int displacement(double value) {
        if (Math.abs(value) < thresholdBlocks) return 0;
        return Math.toIntExact(Math.round(value / LogicalAxis.SECTOR_BLOCKS) * LogicalAxis.SECTOR_BLOCKS);
    }
}
