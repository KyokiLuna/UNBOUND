package dev.kyoki.unbound.worldgen;

import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.gen.chunk.ChunkNoiseSampler;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;

/** Samples one native NOISE cell from a fresh sampler constructed for the complete source column. */
public final class NativeNoiseCursor {
    public interface Sampler {
        BlockState unbound$sampleNativeBlock();
        int unbound$nativeCellWidth();
        int unbound$nativeCellHeight();
    }

    record Sample(BlockState block, BlockState above, int surfaceHeight) {
        Sample(BlockState block, BlockState above) { this(block, above, Integer.MIN_VALUE); }
    }
    private record Start(ChunkNoiseSampler sampler, int cell) { }
    private static final ThreadLocal<Start> CURSOR_START = new ThreadLocal<>();

    private NativeNoiseCursor() { }

    /** Sole hook at the native interpolation start. All ordinary fills retain the original X. */
    public static int firstDensityColumn(ChunkNoiseSampler sampler, int firstNativeCell) {
        var start = CURSOR_START.get();
        return start != null && start.sampler() == sampler
                ? Math.addExact(firstNativeCell, start.cell()) : firstNativeCell;
    }

    /**
     * The sampler belongs to this call alone. Reusing a sampler after stopping interpolation would
     * reset the native scalar sample index and could observe a previous iteration's cached value.
     */
    static Sample sample(ChunkNoiseSampler sampler, GenerationShapeConfig shape,
                         ChunkPos column, BlockPos at, BlockState defaultBlock, boolean dungeon,
                         int surfaceLimit) {
        var access = (Sampler) (Object) sampler;
        int width = access.unbound$nativeCellWidth(), height = access.unbound$nativeCellHeight();
        int y = at.getY();
        if (sampler.getClass() != ChunkNoiseSampler.class
                || width <= 0 || 16 % width != 0 || shape.horizontalCellBlockCount() != width
                || height <= 0 || shape.verticalCellBlockCount() != height || shape.minimumY() % height != 0
                || shape.height() % height != 0 || y < shape.minimumY() || y >= shape.minimumY() + shape.height()
                || (at.getX() >> 4) != column.x || (at.getZ() >> 4) != column.z)
            throw new IllegalArgumentException("Noise probe requires one in-bounds point in its native source shape");
        if (SharedConstants.isOutsideGenerationArea(column)) return new Sample(Blocks.AIR.getDefaultState(), null);

        int xInColumn = at.getX() & 15, zInColumn = at.getZ() & 15, yInShape = y - shape.minimumY();
        int cellX = xInColumn / width;
        var previous = CURSOR_START.get();
        CURSOR_START.set(new Start(sampler, cellX));
        try {
            sampler.sampleStartDensity();
        } finally {
            if (previous == null) CURSOR_START.remove();
            else CURSOR_START.set(previous);
        }
        try {
            // Native sampleStartDensity filled the lower X plane for this cell. Use the
            // unchanged native end-plane, cache fill, interpolation and aquifer/ore chain.
            sampler.sampleEndDensity(cellX);
            int yCell = yInShape / height, zCell = zInColumn / width;
            sampler.onSampledCellCorners(yCell, zCell);
            var block = block(sampler, at, y, yInShape, xInColumn, zInColumn, width, height, defaultBlock);
            BlockState above = null;
            if (dungeon && y < surfaceLimit && block.isAir() && yInShape + 1 < shape.height()) {
                if (yInShape % height == height - 1) sampler.onSampledCellCorners(yCell + 1, zCell);
                above = block(sampler, at, y + 1, yInShape + 1, xInColumn, zInColumn, width, height, defaultBlock);
            }
            if (!dungeon || block.isSolid()
                    || y < surfaceLimit && (!block.isAir() || above != null && !above.isAir()))
                return new Sample(block, above);
            // The same pair of X planes can answer the native WORLD_SURFACE_WG question
            // for this one horizontal point. No other columns or terrain writes are needed.
            int top = surfaceHeight(sampler, shape, at, xInColumn, zInColumn, width, height, defaultBlock);
            return new Sample(block, above, top);
        } finally {
            sampler.stopInterpolation();
        }
    }

    private static int surfaceHeight(ChunkNoiseSampler sampler, GenerationShapeConfig shape, BlockPos at,
                                     int xInColumn, int zInColumn, int width, int height, BlockState defaultBlock) {
        for (int offset = shape.height() - 1; offset >= 0; offset--) {
            if (offset % height == height - 1) sampler.onSampledCellCorners(offset / height, zInColumn / width);
            int y = shape.minimumY() + offset;
            if (!block(sampler, at, y, offset, xInColumn, zInColumn, width, height, defaultBlock).isAir())
                return y + 1;
        }
        return shape.minimumY();
    }

    private static BlockState block(ChunkNoiseSampler sampler, BlockPos at, int y, int yInShape,
                                    int xInColumn, int zInColumn, int width, int height, BlockState defaultBlock) {
        sampler.interpolateY(y, (double) (yInShape % height) / height);
        sampler.interpolateX(at.getX(), (double) (xInColumn % width) / width);
        sampler.interpolateZ(at.getZ(), (double) (zInColumn % width) / width);
        var block = ((Sampler) (Object) sampler).unbound$sampleNativeBlock();
        return block == null ? defaultBlock : block;
    }
}
