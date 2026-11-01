package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.longs.LongConsumer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;

/**
 * One exact notification cuboid already inserted into its native LightStorage set.
 * Six ints and three flags retain no world, array or callback: conservatively 64 bytes
 * per storage including its owning reference. Native light values/dirty state stay native.
 */
public final class GenerationLightNotifications {
    private int minX, maxX, minY, maxY, minZ, maxZ;
    private boolean valid, collecting, clearedDuringVisit;

    public void around(long position, LongConsumer consumer) {
        int x = BlockPos.unpackLongX(position), y = BlockPos.unpackLongY(position), z = BlockPos.unpackLongZ(position);
        int lowX = ChunkSectionPos.getSectionCoord(x - 1), highX = ChunkSectionPos.getSectionCoord(x + 1);
        int lowY = ChunkSectionPos.getSectionCoord(y - 1), highY = ChunkSectionPos.getSectionCoord(y + 1);
        int lowZ = ChunkSectionPos.getSectionCoord(z - 1), highZ = ChunkSectionPos.getSectionCoord(z + 1);
        if (valid && lowX >= minX && highX <= maxX && lowY >= minY && highY <= maxY && lowZ >= minZ && highZ <= maxZ) return;
        // A reentrant callback may clear the native set. Only the outer successful
        // visit can publish coverage; a clear anywhere inside it invalidates that claim.
        if (collecting) {
            ChunkSectionPos.forEachChunkSectionAround(position, consumer);
            return;
        }
        collecting = true; clearedDuringVisit = false;
        try {
            ChunkSectionPos.forEachChunkSectionAround(position, consumer);
            if (!clearedDuringVisit) {
                minX = lowX; maxX = highX; minY = lowY; maxY = highY; minZ = lowZ; maxZ = highZ;
                valid = true;
            }
        } finally { collecting = false; }
    }

    /** Called at the exact native notifySections.clear, including callback reentry. */
    public void cleared() {
        valid = false;
        if (collecting) clearedDuringVisit = true;
    }
}
