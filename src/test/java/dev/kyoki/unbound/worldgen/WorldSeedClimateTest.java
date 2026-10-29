package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.List;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.noise.NoiseRouter;
import org.junit.jupiter.api.Test;

/** A chart changes the bounded sampling domain, preserving vanilla's world-seed climate slice. */
class WorldSeedClimateTest {
    @Test void interiorClimatePreservesTheWorldSeedGraphAtItsTranslatedDomain() {
        var sampling = new WorldgenSampling(0xb10_4e5eedL);
        int x = 12_344, z = 54_320;
        for (BigInteger tile : new BigInteger[]{BigInteger.ZERO, BigInteger.TEN.pow(12), BigInteger.TEN.pow(30).negate()}) {
            var context = sampling.logical.context(WorldgenSampling.tileFrame(tile, tile.negate()));
            var domains = context.address().samples(x, z);
            assertEquals(1, domains.size(), "this regression isolates an interior domain, without seam blending");
            var domain = domains.get(0);
            var actual = context.call(() -> sampling.logical.noise(context).getMultiNoiseSampler().sample(x >> 2, 16, z >> 2));
            var fixedWorld = sampling.vanillaNoise.getMultiNoiseSampler().sample(domain.noiseX() >> 2, 16, domain.noiseZ() >> 2);
            assertEquals(fixedWorld, actual, "chart translation must preserve the world seed's vertical noise phases");
        }
    }

    @Test void everyDensityAndClimateFieldKeepsTheSameTranslatedWorldSeedGraph() {
        var sampling = new WorldgenSampling(0xb10_4e5eedL);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.TEN.pow(30), BigInteger.TEN.pow(12).negate()));
        var actualFields = fields(sampling.logical.noise(context).getNoiseRouter());
        var vanillaFields = fields(sampling.vanillaNoise.getNoiseRouter());
        for (int[] point : new int[][]{{12344, -32, 54320}, {64896, 64, 23456}, {54320, 240, 12344}}) {
            int x = point[0], y = point[1], z = point[2];
            for (int i = 0; i < actualFields.size(); i++) {
                int xzUnit = i == 2 ? 16 : i == 3 ? 64 : 1;
                int yUnit = i == 2 || i == 3 ? 40 : 1;
                int fieldX = Math.floorDiv(x, xzUnit), fieldY = Math.floorDiv(y, yUnit), fieldZ = Math.floorDiv(z, xzUnit);
                var domains = context.address().samples(fieldX * xzUnit, fieldZ * xzUnit);
                assertEquals(1, domains.size());
                var domain = domains.get(0);
                var actual = actualFields.get(i);
                double observed = context.call(() -> actual.sample(new DensityFunction.UnblendedNoisePos(fieldX, fieldY, fieldZ)));
                double expected = vanillaFields.get(i).sample(new DensityFunction.UnblendedNoisePos(
                        Math.floorDiv(domain.noiseX(), xzUnit), fieldY, Math.floorDiv(domain.noiseZ(), xzUnit)));
                assertEquals(expected, observed, 1e-12, "density/climate field " + i + " must share the world-seed graph");
            }
        }
    }

    private static List<DensityFunction> fields(NoiseRouter router) {
        return List.of(router.barrierNoise(), router.fluidLevelFloodednessNoise(), router.fluidLevelSpreadNoise(), router.lavaNoise(), router.temperature(), router.vegetation(),
                router.continents(), router.erosion(), router.depth(), router.ridges(), router.initialDensityWithoutJaggedness(),
                router.finalDensity(), router.veinToggle(), router.veinRidged(), router.veinGap());
    }
}
