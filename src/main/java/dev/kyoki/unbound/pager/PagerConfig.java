package dev.kyoki.unbound.pager;

/**
 * Pager tuning. {@code worldgenVersion} stamps every stored chunk; see {@link Pager} for the mismatch policy.
 */
public record PagerConfig(long warmBudgetBytes, int openRegionLimit, Durability durability, int worldgenVersion) {
    /** SYNC: every write is fsynced before it returns. BATCH: fsync happens in {@link Pager#flush()} / close. */
    public enum Durability { SYNC, BATCH }

    public PagerConfig {
        if (warmBudgetBytes < 0) throw new IllegalArgumentException("Negative warm budget");
        if (openRegionLimit < 1) throw new IllegalArgumentException("Need at least one open region");
        if (durability == null) throw new IllegalArgumentException("Missing durability");
    }

    /** 64 MiB warm tier, 64 cached region indexes, fsync every write. */
    public static PagerConfig defaults(int worldgenVersion) {
        return new PagerConfig(64L << 20, 64, Durability.SYNC, worldgenVersion);
    }
}
