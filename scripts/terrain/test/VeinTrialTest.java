package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class VeinTrialTest {
    @BeforeAll static void bootstrap() {
        net.minecraft.SharedConstants.createGameVersion();
        net.minecraft.Bootstrap.initialize();
    }

    static final class Oracle extends OreFeature {
        Oracle() { super(OreFeatureConfig.CODEC); }
        void run(StructureWorldAccess world, net.minecraft.util.math.random.Random random,
                OreFeatureConfig config, double a, double b, double c, double d, double e, double f,
                int x, int y, int z, int width, int height) {
            assertFalse(generateVeinPart(world, random, config, a,b,c,d,e,f, x,y,z,width,height));
        }
    }

    @Test void nativeOrderAndRandomStateMatchMinecraftAcrossClipPlanesAndAllStockSizes() {
        var expected = new ArrayList<BlockPos>();
        var actual = new ArrayList<BlockPos>();
        int[] clip = new int[2];
        var world = (StructureWorldAccess) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isOutOfHeightLimit": return (int)args[0] < clip[0] || (int)args[0] >= clip[1];
                        case "isValidForSetBlock":
                            expected.add(((BlockPos)args[0]).toImmutable());
                            return false;
                        default: throw new AssertionError(method);
                    }
                });
        var oracle = new Oracle();
        var positions = new java.util.Random(217238);
        var scratch = new VeinTrial();
        for (int n = 0; n <= 64; n++) for (int trial = 0; trial < 128; trial++) {
            var cfg = new OreFeatureConfig(List.of(), n);
            long seed = positions.nextLong();
            var r1 = new Xoroshiro128PlusPlusRandom(seed);
            var r2 = new Xoroshiro128PlusPlusRandom(seed);
            expected.clear();
            actual.clear();
            int x = positions.nextInt(48)-16, y = positions.nextInt(4096)-2048, z = positions.nextInt(48)-16;
            clip[0] = trial % 3 == 0 ? y : -4096;
            clip[1] = trial % 3 == 1 ? y : 4096;
            float theta = positions.nextFloat() * (float)Math.PI;
            double dx = Math.sin(theta) * n / 8.0, dz = Math.cos(theta) * n / 8.0;
            int dy = y + positions.nextInt(3)-2, ey = y + positions.nextInt(3)-2;
            int halo = MathHelper.ceil(n/16f + .5f), w = MathHelper.ceil(n/8f) + halo, h = halo + 2;
            oracle.run(world,r1,cfg,x+dx,x-dx,z+dz,z-dz,dy,ey,x-w,y-h,z-w,2*w,2*h);
            int count = scratch.collect(r2,n,x+dx,x-dx,z+dz,z-dz,dy,ey,x-w,y-h,z-w,2*w,2*h,clip[0],clip[1]);
            for (int i=0; i<count; i++) actual.add(scratch.point(i,x-w,y-h,z-w).toImmutable());
            assertEquals(expected, actual, "size " + n + " trial " + trial);
            assertEquals(r1.nextLong(),r2.nextLong());
        }
    }
}
