package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import java.lang.reflect.Proxy;
import java.util.List;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldView;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import org.junit.jupiter.api.Test;

class RuntimeTemperatureTest {
    @Test void runtimeAltitudesMatchActualNativeBiomePredicatesAcrossSignedPagesAndFrozenXZ() {
        var sampling = new WorldgenSampling(0x57454154484552L);
        var origin = FrameState.zero(WorldgenSampling.SPACE);
        for (var key : List.of(BiomeKeys.PLAINS, BiomeKeys.FROZEN_OCEAN)) {
            var biome = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(key).value();
            for (int page : new int[]{-1, 0, 1}) {
                var context = sampling.logical.context(origin.movedPages(page));
                for (int[] xz : new int[][]{{0, 0}, {-2049, 2048}, {71, -39}})
                    for (int y : new int[]{-64, 63, 80, 127, 300}) {
                        var physical = new BlockPos(xz[0], y, xz[1]);
                        var logical = physical.withY(y + page * 256);
                        boolean expected = context.call(() -> context.withCanonicalY(() -> biome.doesNotSnow(logical)));
                        assertEquals(expected, RuntimeTemperature.doesNotSnow(context, false, biome, physical), key + " " + page + " " + physical);
                        assertEquals(expected ? Biome.Precipitation.RAIN : Biome.Precipitation.SNOW,
                                RuntimeTemperature.precipitation(context, false, biome, physical));
                        assertNull(GenerationContext.current());
                    }
            }
        }
    }

    @Test void samePhysicalSlotNeverReusesAnotherLogicalAltitudeAndCanonicalYIsNotAddedTwice() {
        var sampling = new WorldgenSampling(71);
        var biome = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value();
        var physical = new BlockPos(11, 64, 13);
        boolean nativeControl = biome.doesNotSnow(physical);
        assertTrue(nativeControl);
        var base = FrameState.zero(WorldgenSampling.SPACE);
        var high = sampling.logical.context(base.movedPages(3));
        var low = sampling.logical.context(base.movedPages(-3));
        for (int i = 0; i < 3; i++) {
            assertFalse(RuntimeTemperature.doesNotSnow(high, false, biome, physical));
            assertTrue(RuntimeTemperature.doesNotSnow(low, false, biome, physical));
            assertTrue(RuntimeTemperature.doesNotSnow(high, true, biome, physical));
            assertEquals(nativeControl, biome.doesNotSnow(physical));
        }
        var enormous = ExactInteger.parse("2^(10^100)");
        for (var y : new ExactInteger[]{enormous, enormous.negate()}) {
            var context = sampling.logical.context(new FrameState(new SimulationOrigin(WorldgenSampling.SPACE, enormous, enormous.negate()), y));
            assertEquals(y.signum() < 0, RuntimeTemperature.doesNotSnow(context, false, biome, physical));
        }
        assertNull(GenerationContext.current());
    }

    @Test void unavailableWorldAndNativeControlsKeepNativePredicatesEvenInsideForeignContext() {
        var sampling = new WorldgenSampling(71);
        var biome = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value();
        var nativeView = (WorldView)Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{WorldView.class},
                (proxy, method, arguments) -> { throw new AssertionError("temperature fallback queried geometry"); });
        var pos = new BlockPos(7, 64, 9);
        boolean expected = biome.doesNotSnow(pos);
        var context = sampling.logical.context(FrameState.zero(WorldgenSampling.SPACE).movedPages(4));
        context.call(() -> {
            assertEquals(expected, RuntimeTemperature.doesNotSnow(biome, nativeView, pos));
            assertEquals(Biome.Precipitation.RAIN, RuntimeTemperature.precipitation(biome, nativeView, pos));
            assertSame(context, GenerationContext.current());
            return null;
        });
        assertNull(GenerationContext.current());
    }
}
