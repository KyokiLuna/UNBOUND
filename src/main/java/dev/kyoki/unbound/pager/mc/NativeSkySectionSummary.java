package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.LogicalSectionKey;
import java.util.List;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.light.ChunkSkyLight;

/** Native SKY source interfaces, evaluated only in a complete bounded physical chart. */
public final class NativeSkySectionSummary {
    private NativeSkySectionSummary() { }

    /**
     * The view must include the complete section and the block row immediately above it, including
     * the geometry needed by native culling faces. A zero entry means no blocking interface; 1..16
     * is the highest upper-interface Y relative to this section's bottom. The interface is owned by
     * its lower block's section, so a roof in the next section's first row is correctly represented.
     */
    public static byte[] summarize(BlockView view, int startX, int bottomY, int startZ) {
        if (Math.floorMod(bottomY, 16) != 0) throw new IllegalArgumentException("Summary chart must be section aligned");
        boolean empty = true;
        if (view instanceof Chunk chunk && chunk.getPos().getStartX() == startX && chunk.getPos().getStartZ() == startZ
                && bottomY >= chunk.getBottomY() && bottomY < chunk.getTopY()) {
            empty = chunk.getSection(chunk.getSectionIndex(bottomY)).isEmpty();
        } else {
            var at = new BlockPos.Mutable();
            search: for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                if (!view.getBlockState(at.set(startX + x, bottomY + y, startZ + z)).isAir()) { empty = false; break search; }
        }
        return summarize(view, startX, bottomY, startZ, empty);
    }

    /** A palette owner can supply native section emptiness without reading all 4,096 AIR voxels. */
    public static byte[] summarize(BlockView view, int startX, int bottomY, int startZ, boolean sectionEmpty) {
        if (Math.floorMod(bottomY, 16) != 0) throw new IllegalArgumentException("Summary chart must be section aligned");
        var result = new byte[256];
        // ChunkSkyLight.calculateSurfaceY:59–65 skips an entire empty section and resets the upper
        // state to AIR. It deliberately does not inspect the next section's downward-facing shape.
        if (sectionEmpty) return result;
        var upper = new BlockPos.Mutable(); var lower = new BlockPos.Mutable();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            upper.set(startX + x, bottomY + 16, startZ + z);
            BlockState upperState = view.getBlockState(upper);
            for (int y = 15; y >= 0; y--) {
                lower.set(startX + x, bottomY + y, startZ + z);
                BlockState lowerState = view.getBlockState(lower);
                if (ChunkSkyLight.faceBlocksLight(view, upper, upperState, lower, lowerState)) {
                    result[x + z * 16] = (byte)(y + 1); break;
                }
                upper.set(lower); upperState = lowerState;
            }
        }
        return result;
    }

    /** A bottom-row edit can also change the interface owned by the preceding section. */
    public static List<LogicalSectionKey> affectedSections(LogicalSectionKey section, int localY) {
        if (localY < 0 || localY >= 16) throw new IllegalArgumentException("Block is outside its section");
        return localY == 0 ? affectedSections(section) : List.of(section);
    }

    /** A whole-section replacement can change both its own interfaces and its lower neighbor's top. */
    public static List<LogicalSectionKey> affectedSections(LogicalSectionKey section) {
        return List.of(section, new LogicalSectionKey(section.space(), section.x(), section.y().subtract(ExactInteger.ONE), section.z()));
    }
}
