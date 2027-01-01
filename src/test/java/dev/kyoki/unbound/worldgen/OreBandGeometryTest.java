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
