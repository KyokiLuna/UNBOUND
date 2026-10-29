package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import java.math.BigInteger;
import java.util.HashSet;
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
    void tenThousandDistinctBoundariesAgreeThroughIndependentCharts() {
        var sampling = new WorldgenSampling(0x5ea4c017L);
        var leftGenerator = sampling.logical;
        var rightGenerator = sampling.newLogicalGenerator();
        Random random = new Random(0x10_000_5eaL);
        BigInteger[] bases = {BigInteger.ZERO, BigInteger.valueOf(-17),
                BigInteger.TEN.pow(12).divide(BigInteger.valueOf(WorldgenSampling.TILE)),
                BigInteger.TEN.pow(30).negate().divide(BigInteger.valueOf(WorldgenSampling.TILE))};
        int tested = 0, maxSurfaceDifference = 0;
        double maxFieldDifference = 0;
        int corners = 0;
        var distinct = new HashSet<Boundary>();
        for (int chart = 0; chart < 10_000; chart++) {
            int group = chart / 2500, walk = chart % 2500;
            boolean xBoundary = (walk & 1) == 0, corner = walk % 16 == 0;
            BigInteger offset = BigInteger.valueOf(walk / 2);
            BigInteger tileX = bases[group].add(xBoundary ? offset : BigInteger.ZERO);
            BigInteger tileZ = bases[group].negate().add(xBoundary ? BigInteger.ZERO : offset);
            assertTrue(distinct.add(new Boundary(tileX, tileZ, corner ? 3 : xBoundary ? 1 : 2)), "duplicate logical boundary");
            FrameState rightFrame = WorldgenSampling.tileFrame(tileX, tileZ);
            FrameState leftFrame = WorldgenSampling.tileFrame(xBoundary || corner ? tileX.subtract(BigInteger.ONE) : tileX,
                    !xBoundary || corner ? tileZ.subtract(BigInteger.ONE) : tileZ);
            GenerationContext left = leftGenerator.context(leftFrame), right = rightGenerator.context(rightFrame);
            NoiseConfig leftNoise = leftGenerator.noise(left), rightNoise = rightGenerator.noise(right);
            int borderOffset = random.nextInt(4097) - 2048;
            int along = random.nextInt(WorldgenSampling.TILE);
            int rightX = xBoundary || corner ? borderOffset : along;
            int rightZ = corner ? random.nextInt(4097) - 2048 : xBoundary ? along : borderOffset;
            int leftX = rightX + (xBoundary || corner ? WorldgenSampling.TILE : 0);
            int leftZ = rightZ + (!xBoundary || corner ? WorldgenSampling.TILE : 0);
            int y = random.nextInt(384) - 64;
            double[] a = fields(left, leftNoise, leftX, y, leftZ);
            double[] b = fields(right, rightNoise, rightX, y, rightZ);
            for (int field = 0; field < a.length; field++) {
                assertTrue(Double.isFinite(a[field]) && Double.isFinite(b[field]), "non-finite production noise");
                maxFieldDifference = Math.max(maxFieldDifference, Math.abs(a[field] - b[field]));
                assertEquals(a[field], b[field], 1e-9, "boundary " + chart + ", field " + field);
            }
            int h1 = left.call(() -> leftGenerator.getHeight(leftX, leftZ, Heightmap.Type.WORLD_SURFACE_WG,
                    WorldgenSampling.HEIGHT, leftNoise));
            int h2 = right.call(() -> rightGenerator.getHeight(rightX, rightZ, Heightmap.Type.WORLD_SURFACE_WG,
                    WorldgenSampling.HEIGHT, rightNoise));
            maxSurfaceDifference = Math.max(maxSurfaceDifference, Math.abs(h1 - h2));
            assertTrue(Math.abs(h1 - h2) <= 4, "same logical column reconstructed differently: " + h1 + " vs " + h2);
            tested++;
            if (corner) corners++;
            if (tested % 100 == 0) System.out.println("P4.3 " + tested + "/10000 distinct boundaries complete, including " + corners + " corners");
        }
        assertEquals(10_000, tested);
        assertEquals(10_000, distinct.size());
        assertTrue(corners >= 600, "the fixed coverage must include corner overlaps");
        System.out.println("P4.3 production fields: " + tested + " distinct boundaries; max field disagreement=" + maxFieldDifference
                + ", max reconstructed surface disagreement=" + maxSurfaceDifference);
    }

    private record Boundary(BigInteger tileX, BigInteger tileZ, int axes) { }

    private static double[] fields(GenerationContext context, NoiseConfig noise, int x, int y, int z) {
        return context.call(() -> {
            var router = noise.getNoiseRouter();
            var pos = new DensityFunction.UnblendedNoisePos(x, y, z);
            return new double[]{router.finalDensity().sample(pos), router.temperature().sample(pos), router.vegetation().sample(pos),
                    router.continents().sample(pos), router.erosion().sample(pos), router.depth().sample(pos), router.ridges().sample(pos)};
        });
    }
}
