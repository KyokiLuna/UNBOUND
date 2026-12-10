package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationAtlas;
import it.unimi.dsi.fastutil.HashCommon;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.noise.InterpolatedNoiseSampler;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;

/** Shares completed values of the pure native base-noise leaf at adjacent chunk edges. */
final class NativeBoundaryNoise {
    static final int BYTE_BUDGET = 256 << 10;
    private static final int FIXED_BYTES = 256;
    private static final int COLUMN_BYTES = 112;
    // A kernel returning these exact NaN bits remains correct and simply misses this table.
    private static final long ABSENT = 0x7ff8000000000001L;
    private static final VarHandle SAMPLE = MethodHandles.arrayElementVarHandle(long[].class);

    private final GenerationContext owner;
    private final int bottom, top, horizontalStep, verticalStep, rows;
    private final AtomicReferenceArray<Column> columns;

    static NativeBoundaryNoise create(GenerationContext owner, GenerationShapeConfig shape) {
        int horizontal = shape.horizontalCellBlockCount(), vertical = shape.verticalCellBlockCount();
        if (owner.frame().originYBlocks().signum() != 0 || horizontal <= 0 || 16 % horizontal != 0
                || vertical <= 0 || shape.height() <= 0 || shape.height() % vertical != 0
                || shape.minimumY() % vertical != 0) return null;
        int rows = shape.height() / vertical + 1;
        if (columnCapacity(rows) == 0) return null;
        return new NativeBoundaryNoise(owner, shape.minimumY(), shape.minimumY() + shape.height(),
                horizontal, vertical, rows);
    }

    private NativeBoundaryNoise(GenerationContext owner, int bottom, int top, int horizontalStep,
                                int verticalStep, int rows) {
        this.owner = owner;
        this.bottom = bottom;
        this.top = top;
        this.horizontalStep = horizontalStep;
        this.verticalStep = verticalStep;
        this.rows = rows;
        columns = new AtomicReferenceArray<>(columnCapacity(rows));
    }

    private static int columnCapacity(int rows) {
        return Integer.highestOneBit((BYTE_BUDGET - FIXED_BYTES) / columnWeight(rows));
    }

    private static int columnWeight(int rows) {
        // Include eight bytes for the table reference, the column, array header and alignment.
        return COLUMN_BYTES + Long.BYTES * rows;
    }

    int maximumRetainedBytes() {
        return FIXED_BYTES + columns.length() * columnWeight(rows);
    }

    Scope scope(ChunkPos chunk) {
        int startX = chunk.getStartX(), startZ = chunk.getStartZ();
        return startX > Integer.MAX_VALUE - 16 || startZ > Integer.MAX_VALUE - 16 ? null : new Scope(startX, startZ);
    }

    final class Scope {
        private final int startX, startZ, endX, endZ;

        private Scope(int startX, int startZ) {
            this.startX = startX;
            this.startZ = startZ;
            endX = startX + 16;
            endZ = startZ + 16;
        }

        double sample(GenerationContext context, GenerationAtlas.Context address, InterpolatedNoiseSampler source,
                      int x, int y, int z, GenerationAtlas.Noise3D sampler) {
            if (context == owner && address == owner.address() && y >= bottom && y <= top
                    && x >= startX && x <= endX && z >= startZ && z <= endZ
                    && (x == startX || x == endX || z == startZ || z == endZ)
                    && (x - startX) % horizontalStep == 0 && (z - startZ) % horizontalStep == 0
                    && (y - bottom) % verticalStep == 0) {
                return cachedColumn(address, source, x, y, z, sampler);
            }
            return address.blend(x, y, z, sampler);
        }
    }

    private double cachedColumn(GenerationAtlas.Context address, InterpolatedNoiseSampler source,
                                int x, int y, int z, GenerationAtlas.Noise3D sampler) {
        long position = ChunkPos.toLong(x, z);
        int index = (int)HashCommon.mix(position ^ ((long)System.identityHashCode(source) << 13)) & (columns.length() - 1);
        Column column = columns.getAcquire(index);
        if (column == null || !column.matches(position, source)) {
            var next = new Column(position, source, rows);
            if (columns.compareAndSet(index, column, next)) {
                column = next;
            } else {
                // Another worker may have published the same owner. Collisions take the
                // native path instead of waiting or replacing an unrelated winning entry.
                column = columns.getAcquire(index);
                if (column == null || !column.matches(position, source)) return address.blend(x, y, z, sampler);
            }
        }
        int row = (y - bottom) / verticalStep;
        long bits = (long)SAMPLE.getAcquire(column.samples, row);
        if (bits != ABSENT) return Double.longBitsToDouble(bits);
        double value = address.blend(x, y, z, sampler);
        // Concurrent misses compute the same pure value. Sampling stays outside all locks.
        SAMPLE.setRelease(column.samples, row, Double.doubleToRawLongBits(value));
        return value;
    }

    private static final class Column {
        final long position;
        final InterpolatedNoiseSampler source;
        final long[] samples;

        Column(long position, InterpolatedNoiseSampler source, int rows) {
            this.position = position;
            this.source = source;
            samples = new long[rows];
            Arrays.fill(samples, ABSENT);
        }

        boolean matches(long position, InterpolatedNoiseSampler source) {
            return this.position == position && this.source == source;
        }
    }
}
