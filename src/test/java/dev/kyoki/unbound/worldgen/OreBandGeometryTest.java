package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import org.junit.jupiter.api.Test;

class OreBandGeometryTest {
    private static Registry<Biome> biomes() {
        var entries = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        entries.streamEntries().forEach(entry -> Registry.register(registry, entry.registryKey(), entry.value()));
        return registry;
    }

    @Test void skyHostChecksAvoidUnusedDensityRows() {
        var registry = biomes();
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        // Same signed chunks, same clipped atmosphere groups. Extra
        // untouched vertical space should cost only the group directory.
        long expected = hostMask(context, registry, 432);
        assertNotEquals(0L, expected);
        assertNotEquals(-1L, expected);
        for (int i = 0; i < 4; i++) {
            assertEquals(expected, hostMask(context, registry, 432));
            assertEquals(expected, hostMask(context, registry, 4064));
        }
        long start = bean.getCurrentThreadAllocatedBytes();
        long compact = hostMask(context, registry, 432);
        long middle = bean.getCurrentThreadAllocatedBytes();
        long tall = hostMask(context, registry, 4064);
        long end = bean.getCurrentThreadAllocatedBytes();
        assertEquals(expected, compact);
        assertEquals(expected, tall);
        assertTrue(start >= 0 && middle > start && end > middle);
        long extra = (end - middle) - (middle - start);
        assertTrue(extra <= 64 * 256, "extra bytes for untouched density rows: " + extra);
    }

    private static long hostMask(GenerationContext context, Registry<Biome> registry, int height) {
        long mask = 0;
        for (int i = 0; i < 64; i++) {
            int x = (i - 32) * 64, z = (i * 47 % 67 - 33) * 64;
            var geometry = new VerticalTerrainGeneration.OreGeometry(context, registry, x, 424, z, 424 + height);
            if (geometry.hasSkyHost(432, 848)) mask |= 1L << i;
            else assertTrue(geometry.block(x, 432, z).isAir());
        }
        return mask;
    }

    @Test void firstSkyBlockAfterHostAndBiomeQueriesMatchesOverlappingMixedWindow() {
        var registry = biomes();
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var space = new SpaceId(generator.logicalDimension().toString());
        var far = ExactInteger.parse("10^(10^100)");
        int solid = 0;
        for (var sector : new ExactInteger[]{far.negate(), ExactInteger.ZERO, far}) {
            var context = generator.context(new FrameState(
                    new SimulationOrigin(space, sector, sector.negate()), ExactInteger.ZERO));
            for (int i = -8; i < 8; i++) {
                int x0 = i * 64, z0 = -i * 32;
                // Extend the reference one atmosphere lower into the native band.
                var mixed = new VerticalTerrainGeneration.OreGeometry(context, registry, x0, 168, z0, 856);
                var sky = new VerticalTerrainGeneration.OreGeometry(context, registry, x0, 424, z0, 856);
                assertEquals(mixed.hasSkyHost(432, 848), sky.hasSkyHost(432, 848));
                assertEquals(mixed.biome(x0, 544, z0), sky.biome(x0, 544, z0));
                for (int k = 0; k < 16; k++) {
                    int x = x0 + k, z = z0 + 15 - k;
                    for (int y = 847; y >= 432; y -= 7) {
                        var expected = mixed.block(x, y, z);
                        assertSame(expected, sky.block(x, y, z));
                        if (!expected.isAir()) solid++;
                    }
                    var type = Heightmap.Type.WORLD_SURFACE_WG;
                    assertEquals(mixed.top(type, x, z, 432, 848), sky.top(type, x, z, 432, 848));
                }
            }
        }
        assertTrue(solid > 0);
    }

    @Test void clippedSkyHostSearchMatchesIndependentColumnExtents() {
        var generator = DimensionGenerationProfileTest.generator("amplified");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var registry = biomes();
        int groupsWithTerrain = 0;
        for (int i = -32; i < 32; i++) {
            int x = i * 64, z = i * 16;
            var geometry = new VerticalTerrainGeneration.OreGeometry(context, registry, x, 560, z, 1104);
            var direct = VerticalTerrainGeneration.skyIslands(context, x, 560, z);
            assertFalse(geometry.hasSkyHost(560, 608));
            assertFalse(geometry.hasSkyHost(800, 864));
            for (int base : new int[]{576, 832}) {
                int first = base + 256, last = base - 1;
                for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                    var shape = direct.column(dx, base - 560, dz);
                    if (shape.bottom() > shape.surface()) continue;
                    first = Math.min(first, 560 + shape.bottom());
                    last = Math.max(last, 560 + shape.surface());
                }
                assertEquals(first <= last, geometry.hasSkyHost(base, base + 256));
                if (first > last) continue;
                groupsWithTerrain++;
                assertFalse(geometry.hasSkyHost(base, first));
                assertTrue(geometry.hasSkyHost(first, first + 1));
                assertTrue(geometry.hasSkyHost(last, last + 1));
                assertFalse(geometry.hasSkyHost(last + 1, base + 256));
            }
        }
        assertTrue(groupsWithTerrain > 0);
    }

    @Test void overlappingPrivateOwnersReuseTheSameCorners() {
        var registry = biomes();
        var generator = DimensionGenerationProfileTest.generator("nether");
        var context = generator.context(FrameState.zero(new SpaceId(generator.logicalDimension().toString())));
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class,
                java.lang.management.ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long thread = Thread.currentThread().getId();
        int expected = sweep(context, registry);
        assertEquals(7046, expected, "solid count from separate e008067 columns");
        assertEquals(expected, sweep(context, registry));
        long start = bean.getThreadAllocatedBytes(thread);
        int actual = sweep(context, registry);
        long bytes = bean.getThreadAllocatedBytes(thread) - start;
        assertEquals(expected, actual);
        System.out.println("UNBOUND_ORE_BAND_SAMPLE bytes=" + bytes + " solid=" + actual);
        // 11 by 11 horizontal lattice points across five chunks, 24 rows.
        assertTrue(bytes >= 0 && bytes < 192 * 1024, "private band bytes " + bytes);
    }

    private static int sweep(GenerationContext context, Registry<Biome> registry) {
        int solid = 0;
        var grid = new OreBandGeometry(context, registry, 0, 0, -408, -232);
        for (int oz = -1; oz <= 1; oz++) for (int ox = -1; ox <= 1; ox++)
            for (int z = oz - 1; z <= oz + 1; z++) for (int x = ox - 1; x <= ox + 1; x++) {
                var column = grid.column(x, z);
                for (int y = -408; y < -232; y += 8)
                    for (int dz = 0; dz <= 8; dz += 8) for (int dx = 0; dx <= 8; dx += 8)
                        if (!column.block(x * 16 + dx, y, z * 16 + dz).isAir()) solid++;
            }
        return solid;
    }

    @Test void privateColumnsMatchAcrossSignedSeamsHalosAndDistantBiomeReads() {
        var registry = biomes();
        var p = ExactInteger.parse("10^(10^100)");
        for (String dimension : new String[]{"nether", "overworld", "amplified", "forest"}) {
            var generator = dimension.equals("forest")
                    ? DimensionGenerationProfileTest.generator("nether").forStorage(false, NetherExtensions.SUPPORT)
                    : DimensionGenerationProfileTest.generator(dimension);
            if (dimension.equals("forest"))
                generator.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 31);
            var space = new SpaceId(generator.logicalDimension().toString());
            for (var edge : new ExactInteger[]{p.negate(), ExactInteger.ZERO, p}) {
                var context = generator.context(new FrameState(new SimulationOrigin(space, edge, edge.negate()), edge));
                var grid = new OreBandGeometry(context, registry, -1, 1, -152, 408);
                for (int z = -2; z <= 4; z++) for (int x = -4; x <= 2; x++) {
                    var shared = grid.column(x, z);
                    var original = new VerticalTerrainGeneration.OreGeometry(context, registry, x * 16, -152, z * 16, 408);
                    for (int k : new int[]{0, 7, 8, 15}) {
                        int bx = x * 16 + k, bz = z * 16 + 15 - k;
                        for (int y : new int[]{-152, -145, -65, -1, 0, 127, 128, 319, 320, 399, 407}) {
                            assertSame(original.block(bx, y, bz), shared.block(bx, y, bz));
                            assertEquals(original.biome(bx, y, bz), shared.biome(bx, y, bz));
                        }
                        var type = Heightmap.Type.WORLD_SURFACE_WG;
                        assertEquals(original.top(type, bx, bz, -144, -64), shared.top(type, bx, bz, -144, -64));
                    }
                }
            }
        }
    }
}
