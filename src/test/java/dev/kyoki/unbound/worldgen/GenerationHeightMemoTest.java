package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.VerticalBlockSample;
import org.junit.jupiter.api.Test;

class GenerationHeightMemoTest {
    @Test void repeatedNativePortalAndOceanStyleQueriesKeepExactAnswersAndEvaluateEachFactoryOnce() {
        var sampling = new WorldgenSampling(0x535441525453L);
        for (BigInteger tile : new BigInteger[]{BigInteger.ZERO, BigInteger.TEN.pow(30).negate()}) {
            var context = sampling.logical.context(WorldgenSampling.tileFrame(tile, tile.negate()));
            var nativeGenerator = new NoiseChunkGenerator(sampling.logical.getBiomeSource(), sampling.settings);
            var noise = sampling.logical.noise(context);
            int x = -45, z = 37;
            int[] expectedHeights = context.call(() -> GenerationRawSource.isolated(() -> new int[]{
                    nativeGenerator.getHeight(x, z, Heightmap.Type.WORLD_SURFACE_WG, WorldgenSampling.HEIGHT, noise),
                    nativeGenerator.getHeight(x, z, Heightmap.Type.OCEAN_FLOOR_WG, WorldgenSampling.HEIGHT, noise)}));
            int[][] corners = {{-53, 29}, {-37, 29}, {-53, 45}, {-37, 45}};
            var expectedColumns = new VerticalBlockSample[4];
            context.run(() -> GenerationRawSource.isolated(() -> {
                for (int i = 0; i < corners.length; i++) expectedColumns[i] = nativeGenerator.getColumnSample(
                        corners[i][0], corners[i][1], WorldgenSampling.HEIGHT, noise);
                return null;
            }));
            var heightFactories = new AtomicInteger(); var columnFactories = new AtomicInteger();
            context.run(() -> GenerationRawSource.isolated(() -> {
                GenerationHeightMemo.run(context, () -> {
                    for (int retry = 0; retry < 3; retry++) {
                        for (int i = 0; i < expectedHeights.length; i++) {
                            var type = i == 0 ? Heightmap.Type.WORLD_SURFACE_WG : Heightmap.Type.OCEAN_FLOOR_WG;
                            assertEquals(expectedHeights[i], GenerationHeightMemo.height(context, x, z, type,
                                    WorldgenSampling.HEIGHT, WorldgenSampling.HEIGHT, noise, noise, () -> {
                                        heightFactories.incrementAndGet();
                                        return nativeGenerator.getHeight(x, z, type, WorldgenSampling.HEIGHT, noise);
                                    }));
                        }
                        for (int i = 0; i < corners.length; i++) {
                            int cx = corners[i][0], cz = corners[i][1];
                            var actual = GenerationHeightMemo.column(context, cx, cz, WorldgenSampling.HEIGHT,
                                    -64, 384, noise, noise, () -> {
                                        columnFactories.incrementAndGet();
                                        return nativeGenerator.getColumnSample(cx, cz, WorldgenSampling.HEIGHT, noise);
                                    });
                            assertColumnEquals(expectedColumns[i], actual, -64, 384);
                            actual.setState(17, Blocks.DIAMOND_BLOCK.getDefaultState());
                        }
                    }
                    assertEquals(2, heightFactories.get()); assertEquals(4, columnFactories.get());
                    assertTrue(GenerationHeightMemo.retainedBytes() <= 32 << 10);
                });
                return null;
            }));

            // Exercise the actual ordinary generator hooks against their unchanged native output.
            context.run(() -> GenerationRawSource.isolated(() -> {
                GenerationHeightMemo.run(context, () -> {
                    for (int repeat = 0; repeat < 2; repeat++) {
                        assertEquals(expectedHeights[0], sampling.logical.getHeight(x, z, Heightmap.Type.WORLD_SURFACE_WG, WorldgenSampling.HEIGHT, noise));
                        var actual = sampling.logical.getColumnSample(corners[0][0], corners[0][1], WorldgenSampling.HEIGHT, noise);
                        assertColumnEquals(expectedColumns[0], actual, -64, 384);
                        actual.setState(17, Blocks.GOLD_BLOCK.getDefaultState());
                    }
                });
                return null;
            }));
        }
        assertEquals(0, GenerationHeightMemo.retainedBytes()); assertNull(GenerationContext.current());
    }

    @Test void fullKeysModesNestedFramesAndSamplingLifetimesNeverAlias() {
        var sampling = new WorldgenSampling(19); var otherNoise = new WorldgenSampling(20).vanillaNoise;
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var other = sampling.logical.context(context.frame().movedPages(-1));
        var calls = new AtomicInteger(); IntSupplier factory = calls::incrementAndGet;
        var bounds = WorldgenSampling.HEIGHT; var clipped = HeightLimitView.create(-32, 128);
        context.run(() -> GenerationHeightMemo.run(context, () -> {
            var noise = sampling.vanillaNoise;
            assertEquals(1, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
            assertEquals(1, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
            assertEquals(2, height(context, Heightmap.Type.OCEAN_FLOOR_WG, bounds, bounds, noise, noise, factory));
            assertEquals(3, height(context, Heightmap.Type.WORLD_SURFACE_WG, clipped, bounds, noise, noise, factory));
            assertEquals(4, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, clipped, noise, noise, factory));
            assertEquals(5, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, otherNoise, noise, factory));
            assertEquals(6, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, otherNoise, factory));
            context.withCanonicalY(() -> {
                assertEquals(7, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
                assertEquals(8, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
                return null;
            });
            other.run(() -> {
                assertEquals(9, height(other, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
                assertEquals(10, height(other, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
                GenerationHeightMemo.run(other, () -> {
                    assertEquals(11, height(other, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
                    assertEquals(11, height(other, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
                });
            });
            GenerationRawSource.isolated(() -> {
                assertEquals(12, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
                return null;
            });
            assertEquals(1, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
            sampling.logical.initializeSampling(sampling.lookup.getWrapperOrThrow(net.minecraft.registry.RegistryKeys.NOISE_PARAMETERS), 21);
            assertEquals(13, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
            assertEquals(14, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
        }));
        assertEquals(0, GenerationHeightMemo.retainedBytes());
    }

    @Test void stageMemoryIsBoundedOversizeBypassesAndFailureOrAnotherWorkerRetainsNoScope() throws Exception {
        var sampling = new WorldgenSampling(29);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE));
        var bounds = WorldgenSampling.HEIGHT; var noise = sampling.vanillaNoise;
        var calls = new AtomicInteger(); IntSupplier factory = calls::incrementAndGet;
        var failure = new IllegalStateException("native STARTS failure");
        context.run(() -> GenerationHeightMemo.run(context, () -> {
            assertEquals(1, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
            assertSame(failure, assertThrows(IllegalStateException.class, () -> GenerationHeightMemo.run(context, () -> {
                height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory);
                throw failure;
            })));
            assertEquals(1, height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory));
            int beforeWorker = calls.get();
            try {
                CompletableFuture.runAsync(() -> context.run(() -> {
                    assertEquals(0, GenerationHeightMemo.retainedBytes());
                    height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory);
                    height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory);
                })).get(5, TimeUnit.SECONDS);
            } catch (Exception unexpected) { throw new AssertionError(unexpected); }
            assertEquals(beforeWorker + 2, calls.get(), "another worker cannot see this STARTS scope's answers");
            long beforeOversize = GenerationHeightMemo.retainedBytes();
            var columnCalls = new AtomicInteger();
            for (int i = 0; i < 2; i++) GenerationHeightMemo.column(context, 5, 7, bounds, 0, 5000, noise, noise, () -> {
                columnCalls.incrementAndGet(); var values = new BlockState[5000]; Arrays.fill(values, Blocks.STONE.getDefaultState());
                return new VerticalBlockSample(0, values);
            });
            assertEquals(2, columnCalls.get()); assertEquals(beforeOversize, GenerationHeightMemo.retainedBytes());
            for (int i = 0; i < 1000; i++) GenerationHeightMemo.height(context, i, -i, Heightmap.Type.WORLD_SURFACE_WG,
                    bounds, bounds, noise, noise, factory);
            assertTrue(GenerationHeightMemo.retainedBytes() <= 32 << 10);
            int before = calls.get();
            for (int i = 0; i < 2; i++) GenerationHeightMemo.height(context, 5000, -5000, Heightmap.Type.WORLD_SURFACE_WG,
                    bounds, bounds, noise, noise, factory);
            assertEquals(before + 2, calls.get(), "a full stage budget bypasses new answers instead of retaining extra memory");
        }));
        assertEquals(0, GenerationHeightMemo.retainedBytes());
        context.run(() -> assertSame(failure, assertThrows(IllegalStateException.class,
                () -> GenerationHeightMemo.run(context, () -> { throw failure; }))));
        assertEquals(0, GenerationHeightMemo.retainedBytes(), "an exceptional outermost STARTS call retains no stage data");
        int before = calls.get();
        height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory);
        height(context, Heightmap.Type.WORLD_SURFACE_WG, bounds, bounds, noise, noise, factory);
        assertEquals(before + 2, calls.get());
        assertNull(GenerationContext.current());
    }

    private static int height(GenerationContext context, Heightmap.Type type, HeightLimitView bounds, HeightLimitView sampled,
            net.minecraft.world.gen.noise.NoiseConfig supplied, net.minecraft.world.gen.noise.NoiseConfig actual, IntSupplier factory) {
        return GenerationHeightMemo.height(context, -17, 31, type, bounds, sampled, supplied, actual, factory);
    }

    private static void assertColumnEquals(VerticalBlockSample expected, VerticalBlockSample actual, int bottom, int height) {
        for (int y = bottom; y < bottom + height; y++) assertEquals(expected.getState(y), actual.getState(y), "native column Y=" + y);
    }
}
