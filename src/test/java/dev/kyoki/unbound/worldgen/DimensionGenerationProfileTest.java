package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.EndGenerationAddress;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSource;
import net.minecraft.world.biome.source.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.biome.source.TheEndBiomeSource;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.Test;

class DimensionGenerationProfileTest {
    @Test void projectedEndCenterMatchesExactGridAtDiskAndSignedIntegerEdges() {
        var space = new SpaceId("unbound:the_end");
        int[] offsets = {Integer.MIN_VALUE, Integer.MIN_VALUE + 2048, -2049, -2048, -1025, -1024, -1,
                0, 1, 1023, 1024, 1039, 1040, 2048, 2049, Integer.MAX_VALUE - 2047, Integer.MAX_VALUE};
        for (int s : new int[]{-16385, -16384, -16383, -1, 0, 1, 16383, 16384, 16385}) {
            var origin = new SimulationOrigin(space, BigInteger.valueOf(s), BigInteger.valueOf(-s));
            var projection = new EndGenerationAddress.Projection(origin);
            for (int x : offsets) for (int z : offsets) {
                assertEquals(EndGenerationAddress.nearOrigin(origin, x, z, 2048), projection.nativeIsland(x, z));
                int qx = Math.floorDiv(x, 4), qz = Math.floorDiv(z, 4);
                assertEquals(EndGenerationAddress.centralBiome(origin, qx, qz), projection.centralBiome(qx, qz));
            }
            assertThrows(ArithmeticException.class, () -> projection.centralBiome(Integer.MIN_VALUE, 0));
            assertThrows(ArithmeticException.class, () -> projection.centralBiome(0, Integer.MAX_VALUE));
        }
    }

    @Test void endBiomeSourceStillSamplesAuthoredVerticalErosion() {
        var generator = generator("end");
        var frame = generator.context(FrameState.zero(new SpaceId("unbound:the_end")));
        DensityFunction erosion = new DensityFunction.Base() {
            @Override public double sample(NoisePos pos) { return pos.blockY() >= 64 ? .5 : -.5; }
            @Override public double minValue() { return -.5; }
            @Override public double maxValue() { return .5; }
            @Override public net.minecraft.util.dynamic.CodecHolder<? extends DensityFunction> getCodecHolder() {
                throw new UnsupportedOperationException();
            }
        };
        var sampler = new MultiNoiseUtil.MultiNoiseSampler(erosion, erosion, erosion, erosion, erosion, erosion, java.util.List.of());
        frame.run(() -> {
            var source = generator.getBiomeSource();
            for (int y : new int[]{15, 16, 15}) {
                assertTrue(source.getBiome(260, y, 0, sampler).matchesKey(
                        y < 16 ? BiomeKeys.SMALL_END_ISLANDS : BiomeKeys.END_HIGHLANDS));
                assertTrue(source.getBiome(259, y, 0, sampler).matchesKey(BiomeKeys.THE_END));
            }
        });
    }

    @Test void contentBandRetainsTheNativeDimensionBuildHeightAboveItsNoiseShape() {
        var view = HeightLimitView.create(-2032, 4064);
        for (String dimension : new String[]{"overworld", "nether", "end"}) {
            var generator = generator(dimension);
            assertEquals(dimension.equals("overworld"), generator.hasSkyLight(), "native Nether and End profiles never acquire skylight");
            var band = generator.nativeStratum().physicalBand(BigInteger.ZERO, view.getBottomY(), view.getTopY()).orElseThrow();
            var shape = generator.settings().value().generationShapeConfig();
            assertEquals(shape.minimumY(), band.minY());
            assertEquals(dimension.equals("overworld") ? shape.minimumY() + shape.height() : 256, band.maxYExclusive(),
                    "vanilla Nether/End dimension height is 256 even though noise shape stops at 128; End-city tops need the complete feature window");
            assertTrue(generator.nativeStratum().physicalBand(BigInteger.TEN.pow(100), -2032, 2032).isEmpty());
            assertTrue(generator.nativeStratum().physicalBand(BigInteger.TEN.pow(100).negate(), -2032, 2032).isEmpty());
        }
    }

    @Test void nativeCanonicalLightSolveRespectsDimensionsWithoutSky() {
        var generator = generator("end");
        var biomes = new net.minecraft.registry.SimpleRegistry<net.minecraft.world.biome.Biome>(RegistryKeys.BIOME, com.mojang.serialization.Lifecycle.stable());
        net.minecraft.registry.Registry.register(biomes, BiomeKeys.THE_END,
                WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.THE_END).value());
        // ChunkSection.java:40 always constructs its initial palette with the native PLAINS entry.
        net.minecraft.registry.Registry.register(biomes, BiomeKeys.PLAINS,
                WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value());
        var chunks = new java.util.HashMap<Long, net.minecraft.world.chunk.ProtoChunk>();
        for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
            var chunk = new net.minecraft.world.chunk.ProtoChunk(new net.minecraft.util.math.ChunkPos(x, z), net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA,
                    HeightLimitView.create(0, 128), biomes, null);
            chunks.put(chunk.getPos().toLong(), chunk);
        }
        chunks.get(0L).setBlockState(new net.minecraft.util.math.BlockPos(8, 64, 8), net.minecraft.block.Blocks.GLOWSTONE.getDefaultState(), false);
        var light = CanonicalLighting.solve(new net.minecraft.util.math.ChunkPos(0, 0), chunks, generator.hasSkyLight());
        assertEquals(15, light.light(net.minecraft.world.LightType.BLOCK, 8, 64, 8));
        assertEquals(14, light.light(net.minecraft.world.LightType.BLOCK, 9, 64, 8));
        assertEquals(0, light.light(net.minecraft.world.LightType.SKY, 8, 64, 8));
        assertEquals(0, light.light(net.minecraft.world.LightType.SKY, 0, 127, 0));
    }

    @Test void endSamplingKeepsRawBitsWhenAlternatingCapturedFramesAndSeamWeights() {
        var generator = generator("end");
        var kernel = new EndIslandNoise(generator.worldSeed());
        var space = new SpaceId("unbound:the_end");
        var p = ExactInteger.parse("10^(10^100)");
        var zero = generator.context(FrameState.zero(space));
        var east = generator.context(new FrameState(new SimulationOrigin(space, p, p.negate()), ExactInteger.ZERO));
        var west = generator.context(new FrameState(new SimulationOrigin(space, p.negate(), p), ExactInteger.ZERO));
        var moved = generator.context(new FrameState(new SimulationOrigin(space, p.add(ExactInteger.ONE),
                p.negate().subtract(ExactInteger.ONE)), ExactInteger.ZERO));
        int[] edges = {-2049, -2048, -2047, -1025, -1024, -17, -8, -1, 0, 1, 7, 8, 16,
                1023, 1024, 1025, 2047, 2048, 2049, 8192};
        long checksum = 1;
        for (int x : edges) for (int z : edges) {
            for (var frame : new GenerationContext[]{zero, east, west}) {
                double value = kernel.sample(frame, x, z);
                checksum = checksum * 31 + Double.doubleToRawLongBits(value);
                assertEquals(value, kernel.sample(frame, x, z));
                if (frame == east) assertEquals(value, kernel.sample(moved, x - 131072, z + 131072));
            }
        }
        System.out.println("UNBOUND_END_FIELDS " + checksum);
        assertEquals(5008325866332986415L, checksum); // Pre-optimization atlas and exact-coordinate calculation at 9cf0003.
    }

    @Test void nativeEndQuartsAvoidPerSampleLogicalCoordinatesAndRepeatedIslandScans() {
        var generator = generator("end");
        var source = generator.getBiomeSource();
        var space = new SpaceId("unbound:the_end");
        var p = ExactInteger.parse("10^(10^100)");
        var frame = generator.context(new FrameState(new SimulationOrigin(space, p, p.negate()), ExactInteger.ZERO));
        var sampler = generator.noise(frame).getMultiNoiseSampler();
        var kernel = new EndIslandNoise(generator.worldSeed());
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        frame.run(() -> {
            for (int pass = 0; pass < 3; pass++) {
                long start = System.nanoTime(), before = bean.getCurrentThreadAllocatedBytes();
                long sum = 1;
                for (int x = -4; x < 4; x++) for (int y = 0; y < 64; y++)
                    for (int z = 0; z < 4; z++) for (int dx = 0; dx < 4; dx++) {
                        var biome = source.getBiome(x * 4 + dx, y, z, sampler);
                        sum = sum * 31 + biome.getKey().orElseThrow().getValue().hashCode();
                    }
                long middle = bean.getCurrentThreadAllocatedBytes(), time = System.nanoTime();
                long bits = 1;
                for (int x = -4; x < 4; x++) for (int i = 0; i < 1024; i++)
                    bits = bits * 31 + Double.doubleToRawLongBits(kernel.sample(frame, x * 16 + 8, 8));
                long end = bean.getCurrentThreadAllocatedBytes(), finish = System.nanoTime();
                System.out.println("UNBOUND_END_QUARTS cells=" + sum + " bytes=" + (middle-before)
                        + " nanos=" + (time-start) + " density=" + bits + " bytes=" + (end-middle)
                        + " nanos=" + (finish-time));
                if (pass == 2) {
                    assertEquals(953722796916736001L, sum);
                    assertEquals(-3216231684300210175L, bits);
                    assertTrue(middle - before < 8192L * 128, "End biome scan allocated " + (middle-before));
                    assertTrue(end - middle < 8192L * 8, "End density scan allocated " + (end-middle));
                }
            }
        });
    }

    @Test void endCentralBiomeBelongsToTheLogicalOriginInEveryFrame() {
        var generator = generator("end");
        SpaceId space = new SpaceId("unbound:the_end");
        var zero = generator.context(FrameState.zero(space));
        var moved = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), BigInteger.ZERO));
        var far = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate()), BigInteger.ZERO));
        assertTrue(zero.call(() -> generator.getBiomeSource().getBiome(0, 16, 0, generator.noise(zero).getMultiNoiseSampler())).matchesKey(BiomeKeys.THE_END));
        assertTrue(moved.call(() -> generator.getBiomeSource().getBiome(-32768, 16, 32768, generator.noise(moved).getMultiNoiseSampler())).matchesKey(BiomeKeys.THE_END));
        assertFalse(far.call(() -> generator.getBiomeSource().getBiome(0, 16, 0, generator.noise(far).getMultiNoiseSampler())).matchesKey(BiomeKeys.THE_END));
        for (int x : new int[]{-300, -256, 0, 256, 300}) for (int z : new int[]{-300, 0, 300}) {
            var expected = zero.call(() -> generator.getBiomeSource().getBiome(x, 16, z, generator.noise(zero).getMultiNoiseSampler()));
            var actual = moved.call(() -> generator.getBiomeSource().getBiome(x - 32768, 16, z + 32768, generator.noise(moved).getMultiNoiseSampler()));
            assertEquals(expected, actual, "actual End biomes must follow logical terrain across the physical origin");
        }
    }

    @Test void endIslandFieldIsBoundedAndFrameIndependentAtHugeCoordinates() {
        var generator = generator("end");
        SpaceId space = new SpaceId("unbound:the_end");
        var origin = new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var a = generator.context(new FrameState(origin, BigInteger.ZERO));
        var b = generator.context(new FrameState(new SimulationOrigin(space, origin.sectorX().add(BigInteger.ONE), origin.sectorZ().subtract(BigInteger.ONE)), BigInteger.ZERO));
        var kernel = new EndIslandNoise(generator.worldSeed());
        for (int x : new int[]{-4096, 0, 129, 16000}) for (int z : new int[]{-71, 0, 20000}) {
            double left = kernel.sample(a, x, z), right = kernel.sample(b, x - 131072, z + 131072);
            assertEquals(left, right, 1e-12);
            assertTrue(Double.isFinite(left));
            assertTrue(left >= -0.84375 && left <= 0.5625);
        }
        var zero = generator.context(FrameState.zero(space));
        var nativeField = generator.tile(generator.worldSeed()).nodes().stream()
                .filter(n -> n.getClass() == net.minecraft.world.gen.densityfunction.DensityFunctionTypes.EndIslands.class).findFirst().orElseThrow();
        for (int x : new int[]{-128, -32, 0, 64, 128}) for (int z : new int[]{-96, 0, 96})
            assertEquals(nativeField.sample(new net.minecraft.world.gen.densityfunction.DensityFunction.UnblendedNoisePos(x, 64, z)), kernel.sample(zero, x, z),
                    "the original finite central island remains at its logical address");
    }

    @Test void endCenterAddressNeverNarrowsADistantLogicalAxis() {
        SpaceId space = new SpaceId("unbound:the_end");
        var huge = new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        assertTrue(EndGenerationAddress.nearOrigin(huge, 0, 0, 2048).isEmpty());
        assertFalse(EndGenerationAddress.centralBiome(huge, 0, 0));
        var shifted = new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate());
        assertTrue(EndGenerationAddress.centralBiome(shifted, -32768, 32768));
        assertEquals(new EndGenerationAddress.Column(31, -21), EndGenerationAddress.nearOrigin(shifted, 31 - 131072, -21 + 131072, 2048).orElseThrow());
    }

    @Test void customNoiseSettingsKeepTheirAuthoredNativeBandAndBiomeSource() {
        var vanilla = generator("overworld");
        var custom = new LogicalChunkGenerator(vanilla.getBiomeSource(), net.minecraft.registry.entry.RegistryEntry.of(vanilla.settings().value()),
                new Identifier("fixture", "custom_dimension"));
        assertEquals(dev.kyoki.unbound.spatial.VerticalTerrain.Profile.NATIVE, custom.verticalProfile());
        assertSame(custom.nativeStratum(), custom.stratum());
        assertSame(vanilla.getBiomeSource(), custom.getBiomeSource());
        assertFalse(custom.verticalProfile().extendsAt(BigInteger.TEN.pow(30).negate()));
        assertFalse(custom.verticalProfile().extendsAt(BigInteger.TEN.pow(30)));
    }

    static LogicalChunkGenerator generator(String dimension) {
        var lookup = WorldgenSampling.registries();
        var key = switch (dimension) {
            case "nether" -> ChunkGeneratorSettings.NETHER;
            case "amplified" -> ChunkGeneratorSettings.AMPLIFIED;
            case "end" -> ChunkGeneratorSettings.END;
            default -> ChunkGeneratorSettings.OVERWORLD;
        };
        BiomeSource biomes = dimension.equals("end") ? TheEndBiomeSource.createVanilla(lookup.getWrapperOrThrow(RegistryKeys.BIOME))
                : MultiNoiseBiomeSource.create(lookup.getWrapperOrThrow(RegistryKeys.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                        .getOrThrow(dimension.equals("nether") ? MultiNoiseBiomeSourceParameterLists.NETHER : MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        var generator = new LogicalChunkGenerator(biomes, lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(key),
                new Identifier("unbound", dimension.equals("overworld") || dimension.equals("amplified") ? "overworld" : "the_" + dimension));
        generator.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L);
        return generator;
    }
}
