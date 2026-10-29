package dev.kyoki.unbound.spatial;

/**
 * Single source of truth for frame sizing (DECISIONS.md D6, provisional).
 * Nothing else in the mod may hard-code a sector size or rebase threshold.
 * All horizontal sizes are powers of two and multiples of the chunk (16) and region (512) widths,
 * so a sector-aligned origin is also chunk- and region-aligned.
 */
public final class FrameConstants {
    private FrameConstants() { }

    /** Horizontal sector edge in blocks (2^17). Attempt 1 used 8,192. */
    public static final int SECTOR_BLOCKS = 1 << 17;
    /** Chunks per horizontal sector edge (sector / 16). */
    public static final int SECTOR_CHUNKS = SECTOR_BLOCKS / 16;
    /** Rebase when |physical| reaches this (0.75 sector); leaves the player >= 0.25 sector from the next trigger. */
    public static final int REBASE_THRESHOLD_BLOCKS = SECTOR_BLOCKS / 4 * 3;
    /** Vertical sector edge in blocks. Provisional (D6); vertical frame is wired in Phase 3c. */
    public static final int Y_SECTOR_BLOCKS = 2_048;
    /**
     * Half the physical vertical window in blocks. The UNBOUND dimension type is {@code unbound:tall_overworld}: min_y -2032, height 4064,
     * the maximum vanilla allows (LIMITS.md max-dimension-height), so the window is [-2032, 2032) (D17/D19).
     */
    public static final int Y_WINDOW_HALF_BLOCKS = 2_032;
    /** Vertical rebase trigger (0.75 sector). */
    public static final int Y_REBASE_THRESHOLD_BLOCKS = Y_SECTOR_BLOCKS / 4 * 3;
}
