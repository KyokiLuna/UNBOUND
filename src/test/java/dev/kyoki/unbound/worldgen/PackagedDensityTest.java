package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.HexFormat;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.world.gen.densityfunction.DensityFunction;
import org.junit.jupiter.api.Test;

/** Reference bits captured from the unmodified b2e0c53 JAR in Fabric's intermediary namespace. */
class PackagedDensityTest {
    @Test void packagedV11PreservesAllFifteenRouterFieldsWithoutChangingNewWorlds() throws Exception {
        check("overworld", "e379df231323507632ab402ad769f288c76bfb26c86df3d37e991d786c1cfb25",
                "eaf039abf9d4fa6564cc074a81fc708f4fe9748ce845449e2a86e71a71f6f116");
        check("nether", "35117a135d991f65112fafcd1ff08f6496d50548cbdbf0eb9dc3ab5451795c04",
                "35117a135d991f65112fafcd1ff08f6496d50548cbdbf0eb9dc3ab5451795c04");
        check("end", "165890b2e2955cad97ed7f11114abbd6dd262956f3f17bcebb7f16f6b0b52016",
                "165890b2e2955cad97ed7f11114abbd6dd262956f3f17bcebb7f16f6b0b52016");
        check("amplified", "f2892418edcd5ab9ef8dc1aa82e495abea1577ed9e7d84bca66d9c47f17426ec",
                "9d30117ca9d5a8c2ffcee83713921675359eb8dcd8ff1b10a472d0b43ea6fd71");
    }

    private static void check(String profile, String local, String distant) throws Exception {
        var fresh = DimensionGenerationProfileTest.generator(profile);
        var copy = fresh.forPackagedV11Density(true);
        assertNotSame(fresh, copy);
        assertSame(copy, copy.forPackagedV11Density(true));
        assertFalse(fresh.packagedV11Density());
        assertTrue(copy.packagedV11Density());
        copy.initializeSampling(WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), fresh.worldSeed());
        var space = new SpaceId(fresh.logicalDimension().toString());
        var huge = ExactInteger.parse("10^(10^100)");
        var zero = FrameState.zero(space);
        var far = new FrameState(new SimulationOrigin(space, huge, huge.negate()), ExactInteger.ZERO);
        String before = sample(fresh, far);
        assertEquals(local, sample(copy, zero), profile);
        assertEquals(distant, sample(copy, far), profile);
        assertEquals(local, sample(copy, zero.movedPages(1)), profile);
        assertEquals(before, sample(fresh, far), profile);
        assertNotEquals(distant, before, profile);
        assertNull(GenerationContext.current());
    }

    private static String sample(LogicalChunkGenerator generator, FrameState frame) throws Exception {
        var context = generator.context(frame);
        var r = generator.noise(context).getNoiseRouter();
        var bits = ByteBuffer.allocate(15 * 5 * Long.BYTES);
        for (var field : new DensityFunction[]{r.temperature(), r.vegetation(), r.continents(), r.erosion(), r.depth(),
                r.ridges(), r.initialDensityWithoutJaggedness(), r.finalDensity(), r.barrierNoise(), r.fluidLevelFloodednessNoise(),
                r.fluidLevelSpreadNoise(), r.lavaNoise(), r.veinToggle(), r.veinRidged(), r.veinGap()}) {
            for (int x : new int[]{0, 17, -72, 2048, -8195}) {
                var pos = new DensityFunction.UnblendedNoisePos(x, 64, x / 2 - 1);
                bits.putLong(Double.doubleToRawLongBits(context.call(() -> field.sample(pos))));
            }
        }
        assertFalse(bits.hasRemaining());
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bits.array()));
    }
}
