package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.noise.InterpolatedNoiseSampler;
import net.minecraft.util.math.noise.OctavePerlinNoiseSampler;
import net.minecraft.util.math.noise.PerlinNoiseSampler;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;

/** Host side of native_base_noise.comp for the stock canonical noise bands. */
public final class NativeBaseNoiseHost {
    private static final long MAGIC = 0x554e424e41544931L;
    private static final int HEADER_WORDS = 8, OCTAVES = 40, OCTAVE_WORDS = 35;
    private static final int ROW_WORDS = 3, HORIZONTAL_WORDS = 4, RESULT_WORDS = 3;
    private static final Layout SURFACE = new Layout(-64, 384, 384, 2, 3, 684.412 * 0.125, 160.0, 8.0);
    private static final Layout NETHER = new Layout(0, 128, 256, 2, 3, 684.412 * 0.375, 60.0, 8.0);
    private static final Layout END = new Layout(0, 128, 256, 3, 2, 684.412 * 0.25, 160.0, 4.0);
    private static final int CHART_BOUND = 3 * GenerationAtlas.TILE_BLOCKS;
    private static final int WORKGROUP_SIZE = 64;
    private static final long NOT_WRITTEN = Double.doubleToRawLongBits(Double.NaN);

    /** Native NOISE is shorter than the raw source ProtoChunk in the Nether and End. */
    private record Layout(int bottomY, int noiseHeight, int sourceHeight, int xzShift, int yShift,
                          double scaledY, double yFactor, double smear) {
        int stepXZ() { return 1 << xzShift; }
        int stepY() { return 1 << yShift; }
        int width() { return (16 >> xzShift) + 1; }
        int rows() { return (noiseHeight >> yShift) + 1; }

        boolean matches(LogicalChunkGenerator generator) {
            GenerationShapeConfig noise = generator.settings().value().generationShapeConfig();
            var source = generator.generationBand();
            return noise.minimumY() == bottomY && noise.height() == noiseHeight
                    && noise.horizontalCellBlockCount() == stepXZ() && noise.verticalCellBlockCount() == stepY()
                    && source.getBottomY() == bottomY && source.getHeight() == sourceHeight;
        }
    }

    private static Layout layout(VerticalTerrain.Profile profile) {
        return switch (profile) {
            case NORMAL, AMPLIFIED -> SURFACE;
            case NETHER -> NETHER;
            case END -> END;
            default -> null;
        };
    }

    public interface InterpolatedAccess {
        OctavePerlinNoiseSampler unbound$baseSelector();
        OctavePerlinNoiseSampler unbound$baseLower();
        OctavePerlinNoiseSampler unbound$baseUpper();
        double unbound$baseScaledXz();
        double unbound$baseScaledY();
        double unbound$baseXzFactor();
        double unbound$baseYFactor();
        double unbound$baseSmear();
    }

    public interface OctaveAccess {
        int unbound$baseOctaveCount();
    }

    public interface PerlinAccess {
        byte[] unbound$basePermutation();
    }

    private NativeBaseNoiseHost() { }

    /** Export once for this exact sampler and world-generation identity. */
    static Tables capture(GenerationContext context) {
        var generator = context.generator();
        Layout layout = layout(generator.verticalProfile());
        if (!nativeContext(context, layout)) return null;
        var tile = generator.tile(context.worldSeed());
        if (!tile.nativeChart()) return null;
        InterpolatedNoiseSampler source = null;
        for (var node : tile.nodes()) {
            if (!(node instanceof InterpolatedNoiseSampler candidate)) continue;
            if (candidate.getClass() != InterpolatedNoiseSampler.class || source != null && candidate != source) return null;
            source = candidate;
        }
        if (!((Object)source instanceof InterpolatedAccess nativeNoise)
                || nativeNoise.unbound$baseScaledXz() != 684.412 * 0.25
                || nativeNoise.unbound$baseScaledY() != layout.scaledY()
                || nativeNoise.unbound$baseXzFactor() != 80.0 || nativeNoise.unbound$baseYFactor() != layout.yFactor()
                || nativeNoise.unbound$baseSmear() != layout.smear()) return null;
        var packed = new long[OCTAVES * OCTAVE_WORDS];
        var yRows = new long[layout.rows() * OCTAVES * ROW_WORDS];
        if (!exportBank(nativeNoise.unbound$baseSelector(), 0, 8, layout, packed, yRows)
                || !exportBank(nativeNoise.unbound$baseLower(), 8, 16, layout, packed, yRows)
                || !exportBank(nativeNoise.unbound$baseUpper(), 24, 16, layout, packed, yRows)) return null;
        return new Tables(generator, context.samplingIdentity(), source, layout, nativeNoise.unbound$baseScaledXz(),
                nativeNoise.unbound$baseXzFactor(), packed, yRows);
    }

    static boolean supportsGenerator(LogicalChunkGenerator generator) {
        Layout layout = layout(generator.verticalProfile());
        return layout != null && layout.matches(generator);
    }

    private static boolean nativeContext(GenerationContext context, Layout layout) {
        return layout != null && layout == layout(context.generator().verticalProfile()) && layout.matches(context.generator())
                && context.frame().originYBlocks().signum() == 0
                && context.generator().samplingIdentity() == context.samplingIdentity();
    }

    private static boolean exportBank(OctavePerlinNoiseSampler bank, int first, int count,
                                      Layout layout, long[] packed, long[] rows) {
        if (bank == null || bank.getClass() != OctavePerlinNoiseSampler.class
                || !((Object)bank instanceof OctaveAccess access) || access.unbound$baseOctaveCount() != count) return false;
        double smearScale = layout.scaledY() * layout.smear();
        boolean selector = first == 0;
        if (selector) smearScale /= layout.yFactor();
        for (int p = 0; p < count; p++) {
            var octave = bank.getOctave(p);
            if (octave == null) continue;
            if (!((Object)octave instanceof PerlinAccess perlin)
                    || !nativeOrigin(octave.originX) || !nativeOrigin(octave.originY) || !nativeOrigin(octave.originZ)) return false;
            byte[] permutation = perlin.unbound$basePermutation();
            if (permutation == null || permutation.length != 256) return false;
            int index = first + p;
            int table = index * OCTAVE_WORDS;
            packed[table] = 1;
            packed[table + 1] = bits(octave.originX);
            packed[table + 2] = bits(octave.originZ);
            for (int i = 0; i < permutation.length; i++)
                packed[table + 3 + (i >>> 3)] |= (long)Byte.toUnsignedInt(permutation[i]) << ((i & 7) * 8);
            double frequency = Math.scalb(1.0, -p);
            double smear = smearScale * frequency;
            for (int row = 0; row < layout.rows(); row++) {
                double baseY = (double)(layout.bottomY() + row * layout.stepY()) * layout.scaledY();
                if (selector) baseY /= layout.yFactor();
                double rawY = baseY * frequency;
                double shiftedY = OctavePerlinNoiseSampler.maintainPrecision(rawY) + octave.originY;
                int sectionY = MathHelper.floor(shiftedY);
                double fraction = shiftedY - (double)sectionY;
                double adjustment = 0.0;
                if (smear != 0.0) {
                    double m = rawY >= 0.0 && rawY < fraction ? rawY : fraction;
                    adjustment = (double)MathHelper.floor(m / smear + (double)1.0E-7f) * smear;
                }
                int offset = (row * OCTAVES + index) * ROW_WORDS;
                rows[offset] = sectionY;
                rows[offset + 1] = bits(fraction - adjustment);
                rows[offset + 2] = bits(MathHelper.perlinFade(fraction));
            }
        }
        return true;
    }

    private static boolean nativeOrigin(double v) { return v >= 0.0 && v < 256.0; }
    private static long bits(double value) { return Double.doubleToRawLongBits(value); }

    /** Arrays are owned by a successful capture and stay private. */
    static final class Tables {
        private final LogicalChunkGenerator generator;
        private final Object samplingIdentity;
        private final InterpolatedNoiseSampler source;
        private final Layout layout;
        private final double scaledXz, divisor;
        private final long[] octaves, yRows;

        private Tables(LogicalChunkGenerator generator, Object samplingIdentity, InterpolatedNoiseSampler source,
                       Layout layout, double scaledXz, double divisor, long[] octaves, long[] yRows) {
            this.generator = generator;
            this.samplingIdentity = samplingIdentity;
            this.source = source;
            this.layout = layout;
            this.scaledXz = scaledXz;
            this.divisor = divisor;
            this.octaves = octaves;
            this.yRows = yRows;
        }

        long packedBytes() { return (long)(octaves.length + yRows.length) * Long.BYTES; }
    }

    /** Build one single-sampler request in the existing bounded worker, before acquiring a Vulkan slot. */
    static Job prepare(Tables tables, GenerationContext context, ChunkPos pos,
                       long byteLimit, long maxGroupsX, long maxGroupsY) {
        if (tables == null || tables.generator != context.generator() || tables.samplingIdentity != context.samplingIdentity()
                || !nativeContext(context, tables.layout)) return null;
        int startX = pos.getStartX(), startZ = pos.getStartZ();
        var address = context.address().address();
        if ((startX >> 4) != pos.x || (startZ >> 4) != pos.z
                || (long)startX + address.localX() + 16 > Integer.MAX_VALUE
                || (long)startZ + address.localZ() + 16 > Integer.MAX_VALUE) return null;
        int width = tables.layout.width(), rows = tables.layout.rows(), step = tables.layout.stepXZ();
        int columns = width * width;
        int maxContributors = 4 * columns;
        long[] horizontal = new long[maxContributors * HORIZONTAL_WORDS];
        double[] weights = new double[maxContributors];
        int[] starts = new int[columns + 1];
        int count = 0;
        for (int ix = 0; ix < width; ix++) for (int iz = 0; iz < width; iz++) {
            starts[ix * width + iz] = count;
            var contributors = context.address().samples(startX + ix * step, startZ + iz * step);
            if (contributors.isEmpty() || contributors.size() > 4) return null;
            for (var contributor : contributors) {
                int x = contributor.noiseX(), z = contributor.noiseZ();
                // Exact atlas charts fit this bound, including the blend fringe and translated edge.
                if (x < -CHART_BOUND || x >= CHART_BOUND || z < -CHART_BOUND || z >= CHART_BOUND) return null;
                double sx = (double)x * tables.scaledXz, sz = (double)z * tables.scaledXz;
                int offset = count * HORIZONTAL_WORDS;
                horizontal[offset] = bits(sx);
                horizontal[offset + 1] = bits(sz);
                horizontal[offset + 2] = bits(sx / tables.divisor);
                horizontal[offset + 3] = bits(sz / tables.divisor);
                weights[count++] = contributor.weight();
            }
        }
        starts[columns] = count;
        int horizontalWords = Math.multiplyExact(count, HORIZONTAL_WORDS);
        int yBase = Math.addExact(HEADER_WORDS, tables.octaves.length);
        int horizontalBase = Math.addExact(yBase, tables.yRows.length);
        int resultBase = Math.addExact(horizontalBase, horizontalWords);
        int end = Math.addExact(resultBase, Math.multiplyExact(count, rows * RESULT_WORDS));
        int bytes = Math.multiplyExact(end, Long.BYTES);
        int groupsX = (count + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE;
        if (bytes > byteLimit || groupsX > maxGroupsX || rows > maxGroupsY) return null;
        long[] header = {MAGIC, count, rows, HEADER_WORDS, yBase, horizontalBase, resultBase, end};
        return new Job(tables, context, pos, header, Arrays.copyOf(horizontal, horizontalWords),
                Arrays.copyOf(weights, count), starts, resultBase, end, bytes, groupsX);
    }

    /** A slot must retain the same Job identity until its fence completes or its device retires. */
    static final class Job {
        private final Tables tables;
        private final GenerationContext context;
        private final ChunkPos column;
        private final long[] header, horizontal;
        private final double[] weights;
        private final int[] starts;
        private final int resultBase, end, bytes, groupsX;

        private Job(Tables tables, GenerationContext context, ChunkPos column, long[] header, long[] horizontal,
                    double[] weights, int[] starts, int resultBase, int end, int bytes, int groupsX) {
            this.tables = tables;
            this.context = context;
            this.column = column;
            this.header = header;
            this.horizontal = horizontal;
            this.weights = weights;
            this.starts = starts;
            this.resultBase = resultBase;
            this.end = end;
            this.bytes = bytes;
            this.groupsX = groupsX;
        }

        int bytes() { return bytes; }
        int groupsX() { return groupsX; }
        int groupsY() { return tables.layout.rows(); }

        void pack(ByteBuffer mapped) {
            requireBuffer(mapped);
            int at = put(mapped, 0, header);
            at = put(mapped, at, tables.octaves);
            at = put(mapped, at, tables.yRows);
            at = put(mapped, at, horizontal);
            for (int i = at; i < end; i++) mapped.putLong(i * Long.BYTES, NOT_WRITTEN);
        }

        /** Read only after this job's own device submission fence. */
        Grid collect(ByteBuffer mapped) {
            requireBuffer(mapped);
            for (int i = 0; i < header.length; i++) if (mapped.getLong(i * Long.BYTES) != header[i]) return null;
            int rows = tables.layout.rows();
            int columns = starts.length - 1;
            double[] grid = new double[columns * rows];
            for (int point = 0; point < columns; point++) for (int row = 0; row < rows; row++) {
                double value = 0.0;
                for (int h = starts[point]; h < starts[point + 1]; h++) {
                    int offset = (resultBase + (h * rows + row) * RESULT_WORDS) * Long.BYTES;
                    double selector = mapped.getDouble(offset);
                    double lower = mapped.getDouble(offset + Double.BYTES);
                    double upper = mapped.getDouble(offset + 2 * Double.BYTES);
                    if (!Double.isFinite(selector) || !Double.isFinite(lower) || !Double.isFinite(upper)) return null;
                    value += weights[h] * finish(selector, lower, upper);
                }
                grid[point * rows + row] = value;
            }
            return new Grid(context, tables.source, column, tables.layout, grid);
        }

        private void requireBuffer(ByteBuffer mapped) {
            if (mapped.order() != ByteOrder.nativeOrder() || mapped.limit() < bytes)
                throw new IllegalArgumentException("Native noise staging buffer does not match the admitted job");
        }
    }

    private static int put(ByteBuffer mapped, int at, long[] words) {
        for (long value : words) mapped.putLong(at++ * Long.BYTES, value);
        return at;
    }

    static double finish(double selector, double lower, double upper) {
        double q = (selector / 10.0 + 1.0) / 2.0;
        double l = q >= 1.0 ? 0.0 : lower;
        double m = q <= 0.0 ? 0.0 : upper;
        return MathHelper.clampedLerp(l / 512.0, m / 512.0, q) / 128.0;
    }

    static final class Grid {
        private final GenerationContext context;
        private final InterpolatedNoiseSampler source;
        private final ChunkPos column;
        private final Layout layout;
        private final double[] values;

        private Grid(GenerationContext context, InterpolatedNoiseSampler source, ChunkPos column, Layout layout, double[] values) {
            this.context = context;
            this.source = source;
            this.column = column;
            this.layout = layout;
            this.values = values;
        }

        /** Check once at the scoped private NOISE fill. Do not install this grid for other stages. */
        boolean matches(GenerationContext actual, Chunk target) {
            return actual == context && column.equals(target.getPos()) && nativeContext(context, layout)
                    && target.getClass() == ProtoChunk.class && target.getStatus() == ChunkStatus.BIOMES
                    && target.getBottomY() == layout.bottomY() && target.getHeight() == layout.sourceHeight()
                    && target.getBlendingData() == null && !target.hasBelowZeroRetrogen() && !target.isLightOn();
        }

        /** Identical coordinates to the existing trusted RawOffsetSamples leaf, before atlas remapping. */
        double sample(GenerationContext actual, InterpolatedNoiseSampler sampler, int x, int sourceY, int z) {
            if (actual != context || GenerationContext.current() != context || sampler != source) return Double.NaN;
            int startX = column.getStartX(), startZ = column.getStartZ();
            if (x < startX || x > startX + 16 || z < startZ || z > startZ + 16
                    || sourceY < layout.bottomY() || sourceY > layout.bottomY() + layout.noiseHeight()) return Double.NaN;
            int localX = x - startX, localZ = z - startZ, localY = sourceY - layout.bottomY();
            if ((((localX | localZ) & (layout.stepXZ() - 1)) | (localY & (layout.stepY() - 1))) != 0) return Double.NaN;
            int point = (localX >> layout.xzShift()) * layout.width() + (localZ >> layout.xzShift());
            return values[point * layout.rows() + (localY >> layout.yShift())];
        }
    }
}
