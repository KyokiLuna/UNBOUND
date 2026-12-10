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

/** Host side of native_base_noise.comp for the canonical surface noise band. */
public final class NativeBaseNoiseHost {
    private static final long MAGIC = 0x554e424e41544931L;
    private static final int HEADER_WORDS = 8, OCTAVES = 40, OCTAVE_WORDS = 35;
    private static final int ROW_WORDS = 3, HORIZONTAL_WORDS = 4, RESULT_WORDS = 3;
    private static final int LOW_Y = -64, HEIGHT = 384, STEP_Y = 8, ROWS = 49;
    private static final int STEP_XZ = 4, WIDTH = 5, COLUMNS = WIDTH * WIDTH;
    private static final int MAX_CONTRIBUTORS = 4 * COLUMNS;
    private static final int CHART_BOUND = 3 * GenerationAtlas.TILE_BLOCKS;
    private static final int WORKGROUP_SIZE = 64;
    private static final GenerationShapeConfig SHAPE = new GenerationShapeConfig(LOW_Y, HEIGHT, 1, 2);
    private static final long NOT_WRITTEN = Double.doubleToRawLongBits(Double.NaN);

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
        if (!nativeContext(context) || !SHAPE.equals(generator.settings().value().generationShapeConfig())) return null;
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
                || nativeNoise.unbound$baseScaledY() != 684.412 * 0.125
                || nativeNoise.unbound$baseXzFactor() != 80.0 || nativeNoise.unbound$baseYFactor() != 160.0
                || nativeNoise.unbound$baseSmear() != 8.0) return null;
        var packed = new long[OCTAVES * OCTAVE_WORDS];
        var yRows = new long[ROWS * OCTAVES * ROW_WORDS];
        if (!exportBank(nativeNoise.unbound$baseSelector(), 0, 8, nativeNoise, packed, yRows)
                || !exportBank(nativeNoise.unbound$baseLower(), 8, 16, nativeNoise, packed, yRows)
                || !exportBank(nativeNoise.unbound$baseUpper(), 24, 16, nativeNoise, packed, yRows)) return null;
        return new Tables(generator, context.samplingIdentity(), source, nativeNoise.unbound$baseScaledXz(),
                nativeNoise.unbound$baseXzFactor(), packed, yRows);
    }

    static boolean supportedProfile(VerticalTerrain.Profile profile) {
        return profile == VerticalTerrain.Profile.NORMAL || profile == VerticalTerrain.Profile.AMPLIFIED;
    }

    private static boolean nativeContext(GenerationContext context) {
        return supportedProfile(context.generator().verticalProfile())
                && context.frame().originYBlocks().signum() == 0
                && context.generator().samplingIdentity() == context.samplingIdentity();
    }

    private static boolean exportBank(OctavePerlinNoiseSampler bank, int first, int count,
                                      InterpolatedAccess noise, long[] packed, long[] rows) {
        if (bank == null || bank.getClass() != OctavePerlinNoiseSampler.class
                || !((Object)bank instanceof OctaveAccess access) || access.unbound$baseOctaveCount() != count) return false;
        double smearScale = noise.unbound$baseScaledY() * noise.unbound$baseSmear();
        boolean selector = first == 0;
        if (selector) smearScale /= noise.unbound$baseYFactor();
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
            for (int row = 0; row < ROWS; row++) {
                double baseY = (double)(LOW_Y + row * STEP_Y) * noise.unbound$baseScaledY();
                if (selector) baseY /= noise.unbound$baseYFactor();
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
        private final double scaledXz, divisor;
        private final long[] octaves, yRows;

        private Tables(LogicalChunkGenerator generator, Object samplingIdentity, InterpolatedNoiseSampler source,
                       double scaledXz, double divisor, long[] octaves, long[] yRows) {
            this.generator = generator;
            this.samplingIdentity = samplingIdentity;
            this.source = source;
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
                || !nativeContext(context)) return null;
        int startX = pos.getStartX(), startZ = pos.getStartZ();
        var address = context.address().address();
        if ((startX >> 4) != pos.x || (startZ >> 4) != pos.z
                || (long)startX + address.localX() + 16 > Integer.MAX_VALUE
                || (long)startZ + address.localZ() + 16 > Integer.MAX_VALUE) return null;
        long[] horizontal = new long[MAX_CONTRIBUTORS * HORIZONTAL_WORDS];
        double[] weights = new double[MAX_CONTRIBUTORS];
        int[] starts = new int[COLUMNS + 1];
        int count = 0;
        for (int ix = 0; ix < WIDTH; ix++) for (int iz = 0; iz < WIDTH; iz++) {
            starts[ix * WIDTH + iz] = count;
            var contributors = context.address().samples(startX + ix * STEP_XZ, startZ + iz * STEP_XZ);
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
        starts[COLUMNS] = count;
        int horizontalWords = Math.multiplyExact(count, HORIZONTAL_WORDS);
        int yBase = Math.addExact(HEADER_WORDS, tables.octaves.length);
        int horizontalBase = Math.addExact(yBase, tables.yRows.length);
        int resultBase = Math.addExact(horizontalBase, horizontalWords);
        int end = Math.addExact(resultBase, Math.multiplyExact(count, ROWS * RESULT_WORDS));
        int bytes = Math.multiplyExact(end, Long.BYTES);
        int groupsX = (count + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE;
        if (bytes > byteLimit || groupsX > maxGroupsX || ROWS > maxGroupsY) return null;
        long[] header = {MAGIC, count, ROWS, HEADER_WORDS, yBase, horizontalBase, resultBase, end};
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
        int groupsY() { return ROWS; }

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
            double[] grid = new double[COLUMNS * ROWS];
            for (int point = 0; point < COLUMNS; point++) for (int row = 0; row < ROWS; row++) {
                double value = 0.0;
                for (int h = starts[point]; h < starts[point + 1]; h++) {
                    int offset = (resultBase + (h * ROWS + row) * RESULT_WORDS) * Long.BYTES;
                    double selector = mapped.getDouble(offset);
                    double lower = mapped.getDouble(offset + Double.BYTES);
                    double upper = mapped.getDouble(offset + 2 * Double.BYTES);
                    if (!Double.isFinite(selector) || !Double.isFinite(lower) || !Double.isFinite(upper)) return null;
                    value += weights[h] * finish(selector, lower, upper);
                }
                grid[point * ROWS + row] = value;
            }
            return new Grid(context, tables.source, column, grid);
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
        private final double[] values;

        private Grid(GenerationContext context, InterpolatedNoiseSampler source, ChunkPos column, double[] values) {
            this.context = context;
            this.source = source;
            this.column = column;
            this.values = values;
        }

        /** Check once at the scoped private NOISE fill. Do not install this grid for other stages. */
        boolean matches(GenerationContext actual, Chunk target) {
            return actual == context && column.equals(target.getPos()) && nativeContext(context)
                    && target.getClass() == ProtoChunk.class && target.getStatus() == ChunkStatus.BIOMES
                    && target.getBottomY() == LOW_Y && target.getHeight() == HEIGHT
                    && target.getBlendingData() == null && !target.hasBelowZeroRetrogen() && !target.isLightOn();
        }

        /** Identical coordinates to the existing trusted RawOffsetSamples leaf, before atlas remapping. */
        double sample(GenerationContext actual, InterpolatedNoiseSampler sampler, int x, int sourceY, int z) {
            if (actual != context || GenerationContext.current() != context || sampler != source) return Double.NaN;
            int startX = column.getStartX(), startZ = column.getStartZ();
            if (x < startX || x > startX + 16 || z < startZ || z > startZ + 16
                    || sourceY < LOW_Y || sourceY > LOW_Y + HEIGHT) return Double.NaN;
            int localX = x - startX, localZ = z - startZ, localY = sourceY - LOW_Y;
            if ((localX % STEP_XZ | localZ % STEP_XZ | localY % STEP_Y) != 0) return Double.NaN;
            return values[((localX / STEP_XZ) * WIDTH + localZ / STEP_XZ) * ROWS + localY / STEP_Y];
        }
    }
}
