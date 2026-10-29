package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.Vec3i;

/** Stable complete-footprint geometry for independent private feature owners. */
public final class GenerationStructureGeometry {
    private GenerationStructureGeometry() { }

    /**
     * ShiftableStructurePiece.java:54-66 already loops over its complete X/Z footprint, but line57 clips the
     * average to whichever chunk owns this FEATURES call. Private owners must all derive the same HPos/BB.
     * Its minimum-height variant (77-88) already samples the complete footprint and needs no hook.
     */
    public static boolean acceptsColumn(BlockBox ownerBox, Vec3i column) {
        return EntityGeneration.active() || ownerBox.contains(column);
    }
}
