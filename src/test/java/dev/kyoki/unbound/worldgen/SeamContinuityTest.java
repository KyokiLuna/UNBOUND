package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import java.math.BigInteger;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** P4.3: compare the production density/climate fields and reconstructed surfaces, not atlas weights. */
class SeamContinuityTest {
    @Test @Timeout(value = 20, unit = TimeUnit.MINUTES)
    void tenThousandBoundarySamplesAgreeThroughIndependentCharts() {
        var sampling = new WorldgenSampling(0x5ea4c017L);
        var leftGenerator = sampling.logical;
        var rightGenerator = sampling.newLogicalGenerator();
        Random random = new Random(0x10_000_5eaL);
        BigInteger[] bases = {BigInteger.ZERO, BigInteger.valueOf(-17),
                BigInteger.TEN.pow(12).divide(BigInteger.valueOf(WorldgenSampling.TILE)),
                BigInteger.TEN.pow(30).negate().divide(BigInteger.valueOf(WorldgenSampling.TILE))};
        int tested = 0, maxSurfaceDifference = 0;
        double maxFieldDifference = 0;
        for (int chart = 0; chart < 32; chart++) {
            boolean xBoundary = (chart & 1) == 0;
            BigInteger tileX = bases[chart / 8].add(BigInteger.valueOf(chart % 8));
            BigInteger tileZ = bases[chart / 8].negate().add(BigInteger.valueOf(chart % 7));
            FrameState rightFrame = WorldgenSampling.tileFrame(tileX, tileZ);
            FrameState leftFrame = WorldgenSampling.tileFrame(xBoundary ? tileX.subtract(BigInteger.ONE) : tileX,
                    xBoundary ? tileZ : tileZ.subtract(BigInteger.ONE));
            GenerationContext left = leftGenerator.context(leftFrame), right = rightGenerator.context(rightFrame);
            NoiseConfig leftNoise = leftGenerator.noise(left), rightNoise = rightGenerator.noise(right);
            int count = 10_000 / 32 + (chart < 10_000 % 32 ? 1 : 0);
            for (int n = 0; n < count; n++) {
                int borderOffset = random.nextInt(4097) - 2048;
                int along = random.nextInt(WorldgenSampling.TILE);
                int rightX = xBoundary ? borderOffset : along;
                int rightZ = xBoundary ? along : borderOffset;
                int leftX = rightX + (xBoundary ? WorldgenSampling.TILE : 0);
                int leftZ = rightZ + (xBoundary ? 0 : WorldgenSampling.TILE);
                int y = random.nextInt(384) - 64;
                double[] a = fields(left, leftNoise, leftX, y, leftZ);
                double[] b = fields(right, rightNoise, rightX, y, rightZ);
                for (int field = 0; field < a.length; field++) {
                    assertTrue(Double.isFinite(a[field]) && Double.isFinite(b[field]), "non-finite production noise");
                    maxFieldDifference = Math.max(maxFieldDifference, Math.abs(a[field] - b[field]));
                    assertEquals(a[field], b[field], 1e-9, "chart " + chart + ", sample " + n + ", field " + field);
                }
                int h1 = left.call(() -> leftGenerator.getHeight(leftX, leftZ, Heightmap.Type.WORLD_SURFACE_WG,
                        WorldgenSampling.HEIGHT, leftNoise));
                int h2 = right.call(() -> rightGenerator.getHeight(rightX, rightZ, Heightmap.Type.WORLD_SURFACE_WG,
                        WorldgenSampling.HEIGHT, rightNoise));
                maxSurfaceDifference = Math.max(maxSurfaceDifference, Math.abs(h1 - h2));
                assertTrue(Math.abs(h1 - h2) <= 4, "same logical column reconstructed differently: " + h1 + " vs " + h2);
                tested++;
            }
            System.out.println("P4.3 chart " + chart + " complete: " + tested + "/10000 production seam pairs");
        }
        assertEquals(10_000, tested);
        System.out.println("P4.3 production fields: " + tested + " chart pairs; max field disagreement=" + maxFieldDifference
                + ", max reconstructed surface disagreement=" + maxSurfaceDifference);
    }

    private static double[] fields(GenerationContext context, NoiseConfig noise, int x, int y, int z) {
        return context.call(() -> {
            var router = noise.getNoiseRouter();
            var pos = new DensityFunction.UnblendedNoisePos(x, y, z);
            return new double[]{router.finalDensity().sample(pos), router.temperature().sample(pos), router.vegetation().sample(pos),
                    router.continents().sample(pos), router.erosion().sample(pos), router.depth().sample(pos), router.ridges().sample(pos)};
        });
    }
}
