package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** P4.4: 50,000 real vanilla biome-source queries per population, with a two-sample chi-square test. */
class BiomeDistributionTest {
    private static final int SAMPLE_COUNT = 50_000;

    @Test @Timeout(value = 15, unit = TimeUnit.MINUTES)
    void nearAndFarBiomeDistributionsMatchTheVanillaBaseline() {
        var sampling = new WorldgenSampling(0xb10_4e5eedL);
        Map<String, Integer> baseline = new TreeMap<>();
        Map<String, Integer> near = sample(sampling, BigInteger.ZERO, baseline);
        Map<String, Integer> far = sample(sampling, BigInteger.TEN.pow(12), null);
        assertEquals(SAMPLE_COUNT, baseline.values().stream().mapToInt(Integer::intValue).sum());
        double nearP = homogeneityPValue(baseline, near);
        double farP = homogeneityPValue(baseline, far);
        System.out.println("P4.4 " + SAMPLE_COUNT + " samples/population: near-vs-vanilla p=" + nearP + "; far-vs-vanilla p=" + farP
                + "; vanilla=" + baseline + "; near=" + near + "; far=" + far);
        assertTrue(nearP > .01, "near biome distribution differs from vanilla, p=" + nearP);
        assertTrue(farP > .01, "far biome distribution differs from vanilla, p=" + farP);
    }

    private static Map<String, Integer> sample(WorldgenSampling sampling, BigInteger centre, Map<String, Integer> baseline) {
        Map<String, Integer> observed = new TreeMap<>();
        Random positions = new Random(0x50_000_b10L);
        BigInteger tile = centre.divide(BigInteger.valueOf(WorldgenSampling.TILE));
        int completed = 0;
        for (int chartX = -4; chartX < 4; chartX++) for (int chartZ = -4; chartZ < 4; chartZ++) {
            var frame = WorldgenSampling.tileFrame(tile.add(BigInteger.valueOf(chartX)), tile.negate().add(BigInteger.valueOf(chartZ)));
            var context = sampling.logical.context(frame);
            var noise = sampling.logical.noise(context);
            int index = (chartX + 4) * 8 + chartZ + 4;
            int count = SAMPLE_COUNT / 64 + (index < SAMPLE_COUNT % 64 ? 1 : 0);
            for (int i = 0; i < count; i++) {
                int x = positions.nextInt(WorldgenSampling.TILE), z = positions.nextInt(WorldgenSampling.TILE);
                var biome = context.call(() -> sampling.biomes.getBiome(x >> 2, 16, z >> 2, noise.getMultiNoiseSampler()));
                observed.merge(biome.getKey().orElseThrow().getValue().toString(), 1, Integer::sum);
                if (baseline != null) {
                    int vanillaX = chartX * WorldgenSampling.TILE + x, vanillaZ = chartZ * WorldgenSampling.TILE + z;
                    var original = sampling.biomes.getBiome(vanillaX >> 2, 16, vanillaZ >> 2, sampling.vanillaNoise.getMultiNoiseSampler());
                    baseline.merge(original.getKey().orElseThrow().getValue().toString(), 1, Integer::sum);
                }
                completed++;
            }
        }
        assertEquals(SAMPLE_COUNT, completed);
        return observed;
    }

    private static double homogeneityPValue(Map<String, Integer> first, Map<String, Integer> second) {
        assertEquals(SAMPLE_COUNT, first.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(SAMPLE_COUNT, second.values().stream().mapToInt(Integer::intValue).sum());
        var keys = new TreeSet<>(first.keySet());
        keys.addAll(second.keySet());
        var bins = new ArrayList<int[]>();
        int rareFirst = 0, rareSecond = 0;
        for (String key : keys) {
            int a = first.getOrDefault(key, 0), b = second.getOrDefault(key, 0);
            if (a + b < 10) { rareFirst += a; rareSecond += b; continue; }
            bins.add(new int[]{a, b});
        }
        if (rareFirst + rareSecond > 0) {
            if (rareFirst + rareSecond < 10 && !bins.isEmpty()) {
                int[] largest = bins.stream().max(java.util.Comparator.comparingInt(bin -> bin[0] + bin[1])).orElseThrow();
                largest[0] += rareFirst; largest[1] += rareSecond;
            } else bins.add(new int[]{rareFirst, rareSecond});
        }
        assertTrue(bins.size() > 1, "biome sampler collapsed to a single category");
        double chiSquare = 0;
        for (int[] bin : bins) chiSquare += (double)(bin[0] - bin[1]) * (bin[0] - bin[1]) / (bin[0] + bin[1]);
        return gammaQ((bins.size() - 1) / 2.0, chiSquare / 2.0);
    }

    @Test void chiSquareSurvivalHasKnownAnalyticalValues() {
        assertEquals(1, gammaQ(2, 0));
        assertEquals(Math.exp(-2), gammaQ(1, 2), 1e-12); // chi-square with two degrees of freedom
        assertEquals(.05, gammaQ(.5, 3.841458820694124 / 2), 1e-10);
    }

    // Regularized upper incomplete gamma; chi-square survival is Q(df/2, statistic/2).
    private static double gammaQ(double a, double x) {
        if (x == 0) return 1;
        double scale = Math.exp(-x + a * Math.log(x) - logGamma(a));
        if (x < a + 1) {
            double term = 1 / a, sum = term;
            for (int n = 1; n < 10_000; n++) {
                term *= x / (a + n); sum += term;
                if (Math.abs(term) < Math.abs(sum) * 1e-14) return Math.max(0, 1 - sum * scale);
            }
        } else {
            double b = x + 1 - a, c = 1e300, d = 1 / b, fraction = d;
            for (int n = 1; n < 10_000; n++) {
                double an = -n * (n - a);
                b += 2; d = an * d + b; c = b + an / c;
                if (Math.abs(d) < 1e-300) d = 1e-300;
                if (Math.abs(c) < 1e-300) c = 1e-300;
                d = 1 / d;
                double delta = d * c; fraction *= delta;
                if (Math.abs(delta - 1) < 1e-14) return Math.max(0, Math.min(1, scale * fraction));
            }
        }
        throw new AssertionError("chi-square survival calculation did not converge");
    }

    private static double logGamma(double value) {
        double[] coefficients = {676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059,
                12.507343278686905, -.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7};
        double z = value - 1, sum = .99999999999980993;
        for (int i = 0; i < coefficients.length; i++) sum += coefficients[i] / (z + i + 1);
        double t = z + coefficients.length - .5;
        return .5 * Math.log(2 * Math.PI) + (z + .5) * Math.log(t) - t + Math.log(sum);
    }
}
