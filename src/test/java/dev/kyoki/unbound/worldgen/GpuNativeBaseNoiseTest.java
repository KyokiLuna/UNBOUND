package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.math.BigInteger;
import java.util.List;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.noise.InterpolatedNoiseSampler;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("physical-gpu")
class GpuNativeBaseNoiseTest {
    @BeforeAll static void bootstrapRegistries() {
        WorldgenSampling.registries();
    }

    @Test void realNormalGpuMatchesNativeLeafBitsAtAnInteriorAndTranslatedSymbolicSeam() throws Exception {
        checkDevice("normal", ChunkGeneratorSettings.OVERWORLD);
    }

    @Test void realAmplifiedGpuMatchesNativeLeafBitsAtAnInteriorAndTranslatedSymbolicSeam() throws Exception {
        checkDevice("amplified", ChunkGeneratorSettings.AMPLIFIED);
    }

    private static void checkDevice(String profile,
            net.minecraft.registry.RegistryKey<ChunkGeneratorSettings> settingsKey) throws Exception {
        var baseline = new WorldgenSampling(0x61c2d243a32771b2L);
        var settings = baseline.lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(settingsKey);
        var generator = new LogicalChunkGenerator(baseline.biomes, settings,
                new Identifier(WorldgenSampling.SPACE.value()), profile);
        generator.initializeSampling(baseline.lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), baseline.seed);
        var source = generator.tile(baseline.seed).nodes().stream()
                .filter(InterpolatedNoiseSampler.class::isInstance)
                .map(InterpolatedNoiseSampler.class::cast)
                .findFirst().orElseThrow();
        var interior = generator.context(FrameState.zero(WorldgenSampling.SPACE));
        var interiorColumn = new ChunkPos(211, 197);
        var huge = ExactInteger.pow2(ExactInteger.TEN.pow(100))
                .multiply(ExactInteger.of(WorldgenSampling.TILE / FrameConstants.SECTOR_BLOCKS));
        var origin = new SimulationOrigin(WorldgenSampling.SPACE, huge, huge.negate());
        var seam = generator.context(new FrameState(origin, ExactInteger.ZERO));
        var seamColumn = new ChunkPos(-1, -1);
        var shifted = origin.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        var translated = generator.context(new FrameState(shifted, ExactInteger.ZERO));
        var translatedColumn = new ChunkPos(seamColumn.x - FrameConstants.SECTOR_CHUNKS,
                seamColumn.z + FrameConstants.SECTOR_CHUNKS);

        var tables = NativeBaseNoiseHost.capture(interior);
        assertNotNull(tables, () -> "the actual stock " + profile + " sampler must supply its own tables");

        try (var gpu = GpuTerrainDevice.open()) {
            assertTrue(gpu.supportsNativeBaseNoise(), () -> gpu.name() + " must expose the exact native compute pipeline");
            var first = gpu.prepareNative(tables, interior, interiorColumn);
            var second = gpu.prepareNative(tables, seam, seamColumn);
            var third = gpu.prepareNative(tables, translated, translatedColumn);
            assertNotNull(first, "the device-reported dispatch limits must admit the native interior grid");
            assertNotNull(second);
            assertNotNull(third);
            assertTrue(second.bytes() > first.bytes(), "the seam must dispatch multiple chart contributors");
            assertEquals(third.bytes(), second.bytes());
            assertNull(NativeBaseNoiseHost.prepare(tables, seam, seamColumn, second.bytes() - 1, 64, 64),
                    "oversize requests remain scalar");
            var one = gpu.submitNative(first);
            var two = gpu.submitNative(second);
            // Collect the more expensive seam first, then reuse that slot while the first result is still owned.
            var gpuSeam = gpu.collectNative(two);
            var three = gpu.submitNative(third);
            var gpuInterior = gpu.collectNative(one);
            var extension = new VerticalTerrain(baseline.seed, WorldgenSampling.SPACE, 2)
                    .at(BigInteger.valueOf(16), BigInteger.valueOf(320), BigInteger.valueOf(-64));
            var extensionWork = gpu.submit(List.of(extension.grid(0, 1)));
            var gpuTranslated = gpu.collectNative(three);
            assertEquals(extension.sample(0, 0, 0), gpu.collect(extensionWork)[0][0],
                    "extension terrain can reuse the first slot while native noise occupies the second");
            assertNotNull(gpuInterior, "the native interior dispatch must write finite output");
            assertNotNull(gpuSeam, "the native seam dispatch must write finite output");
            assertNotNull(gpuTranslated, "the translated native dispatch must write finite output");

            verifyGrid(gpuInterior, interior, interiorColumn, source);
            long[] seamBits = verifyGrid(gpuSeam, seam, seamColumn, source);
            assertArrayEquals(seamBits, verifyGrid(gpuTranslated, translated, translatedColumn, source));
            seam.run(() -> {
                assertTrue(Double.isNaN(gpuTranslated.sample(seam, source, seamColumn.getStartX(), 0, seamColumn.getStartZ())));
                assertTrue(Double.isNaN(gpuSeam.sample(seam, source, seamColumn.getStartX() + 1, 0, seamColumn.getStartZ())));
            });
            System.out.println("UNBOUND_NATIVE_BASE_NOISE_DEVICE: " + profile + " " + gpu.name());
        }
    }

    private static long[] verifyGrid(NativeBaseNoiseHost.Grid grid, GenerationContext context, ChunkPos column,
                                     InterpolatedNoiseSampler source) {
        return context.call(() -> {
            long[] output = new long[5 * 5 * 49];
            int at = 0;
            for (int x = column.getStartX(); x <= column.getStartX() + 16; x += 4)
                for (int z = column.getStartZ(); z <= column.getStartZ() + 16; z += 4)
                    for (int y = -64; y <= 320; y += 8) {
                        double expected = context.address().blend(x, y, z, (cx, cy, cz) ->
                                source.sample(new DensityFunction.UnblendedNoisePos(cx, cy, cz)));
                        long expectedBits = Double.doubleToRawLongBits(expected);
                        long actualBits = Double.doubleToRawLongBits(grid.sample(context, source, x, y, z));
                        if (expectedBits != actualBits)
                            assertEquals(expectedBits, actualBits, "raw bits at native position " + x + "," + y + "," + z);
                        output[at++] = actualBits;
                    }
            return output;
        });
    }
}
