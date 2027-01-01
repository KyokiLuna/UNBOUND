package dev.kyoki.unbound.worldgen;

import java.util.function.Predicate;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.pattern.BlockPattern;
import net.minecraft.block.pattern.CachedBlockPosition;
import net.minecraft.predicate.block.BlockPredicate;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;

/** Reject impossible heights before the dragon fight builds a native pattern cache for each one. */
public final class FountainSearch {
    private FountainSearch() { }

    @FunctionalInterface
    interface Columns {
        ChunkSection[] loaded(int x, int z);
    }

    private record RequiredBlock(Predicate<BlockState> material, Predicate<CachedBlockPosition> delegate)
            implements Predicate<CachedBlockPosition> {
        @Override public boolean test(CachedBlockPosition pos) { return delegate.test(pos); }
    }

    /** Remember the exact native obsidian test. A replaced or wrapped rule cannot certify absence. */
    public static Predicate<CachedBlockPosition> bind(Predicate<BlockState> material, Predicate<CachedBlockPosition> nativeRule) {
        if (material.getClass() != BlockPredicate.class || !material.test(Blocks.OBSIDIAN.getDefaultState())
                || nativeRule.getClass() != CachedBlockPosition.matchesBlockState(material).getClass()) return nativeRule;
        return new RequiredBlock(material, nativeRule);
    }

    public static boolean mayMatch(ServerWorld world, BlockPattern pattern, BlockPos start) {
        if (world.isDebugWorld() || !BedrockPolicy.logicalEnd(world)) return true;
        return mayMatch(pattern, start, world.getBottomSectionCoord(), (x, z) -> {
            var chunk = world.getChunkManager().getWorldChunk(x, z);
            return chunk == null || chunk.getClass() != WorldChunk.class ? null : chunk.getSectionArray();
        });
    }

    static boolean mayMatch(BlockPattern pattern, BlockPos start, int bottom, Columns columns) {
        if (pattern.getClass() != BlockPattern.class || pattern.getWidth() != 7 || pattern.getHeight() != 7
                || pattern.getDepth() != 5 || !(pattern.getPattern()[3][3][3] instanceof RequiredBlock required))
            return true;
        // BlockPattern.searchAround chooses its front corner in [0,6]^3. Every orientation
        // translates (3,3,3) by three signed unit axes. All possible centers lie in [-3,9]^3.
        int low = Math.max(0, ((start.getY() - 3) >> 4) - bottom);
        int high = ((start.getY() + 9) >> 4) - bottom;
        for (int x = (start.getX() - 3) >> 4; x <= (start.getX() + 9) >> 4; x++) {
            for (int z = (start.getZ() - 3) >> 4; z <= (start.getZ() + 9) >> 4; z++) {
                var sections = columns.loaded(x, z);
                if (sections == null) return true;
                for (int y = low; y <= high && y < sections.length; y++) {
                    var section = sections[y];
                    if (section == null || section.getClass() != ChunkSection.class
                            || section.getBlockStateContainer().getClass() != PalettedContainer.class
                            || section.hasAny(required.material())) return true;
                }
            }
        }
        return false;
    }
}
