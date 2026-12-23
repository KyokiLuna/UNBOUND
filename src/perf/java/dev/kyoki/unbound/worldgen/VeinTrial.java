package dev.kyoki.unbound.worldgen;

import java.util.function.Function;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.OreFeature;
import net.minecraft.world.gen.feature.OreFeatureConfig;

/** Development only. The native call sees numerical vein geometry and local chart limits.
 * Every target test, exposure check, random draw and write stays on the owning worker. */
public final class VeinTrial {
    private static final String LIBRARY = System.getProperty("unbound.zig.veins");
    static {
        if (LIBRARY != null) {
            System.load(LIBRARY);
            System.out.println("UNBOUND_ZIG_VEINS loaded " + LIBRARY);
        }
    }
    private static native int points(double[] data, int size, int x, int y, int z, int width, int height,
                                     int bottom, int top, int[] output);
    private static final ThreadLocal<VeinTrial> LOCAL = ThreadLocal.withInitial(VeinTrial::new);
    private final double[] spheres = new double[256];
    private int[] output = new int[256];
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    private boolean busy;
    private boolean reported;

    public static boolean enabled(StructureWorldAccess world, OreFeatureConfig config) {
        return LIBRARY != null && world instanceof ExtensionOreGeneration.OreRegion
                && config.getClass() == OreFeatureConfig.class && config.size >= 0 && config.size <= 64;
    }

    int collect(Random random, int n, double ax, double bx, double az, double bz, double ay, double by,
            int x, int y, int z, int width, int height, int bottom, int top) {
        for (int i = 0; i < n; i++) {
            float t = (float)i / n;
            spheres[4*i] = MathHelper.lerp(t, ax, bx);
            spheres[4*i+1] = MathHelper.lerp(t, ay, by);
            spheres[4*i+2] = MathHelper.lerp(t, az, bz);
            double scale = random.nextDouble() * n / 16.0;
            spheres[4*i+3] = ((MathHelper.sin((float)Math.PI * t) + 1.0f) * scale + 1.0) * 0.5;
        }
        int count = points(spheres, n, x,y,z,width,height,bottom,top,output);
        if (count > output.length && count <= 16384) {
            // Reuse the exact same spheres, without consuming additional random numbers.
            output = new int[count];
            count = points(spheres, n, x,y,z,width,height,bottom,top,output);
        }
        if (count < 0 || count > output.length) throw new IllegalStateException("Invalid vein batch " + count);
        return count;
    }

    BlockPos.Mutable point(int i, int x, int y, int z) {
        int key = output[i];
        return cursor.set(x + (key & 31), y + ((key >>> 5) & 31), z + (key >>> 10));
    }

    public static boolean place(StructureWorldAccess world, Random random, OreFeatureConfig config,
            double ax, double bx, double az, double bz, double ay, double by,
            int x, int y, int z, int width, int height) {
        var cached = LOCAL.get();
        var task = cached.busy ? new VeinTrial() : cached;
        task.busy = true;
        try {
            int n = task.collect(random, config.size, ax,bx,az,bz,ay,by, x,y,z,width,height,
                    world.getBottomY(), world.getTopY());
            if (!task.reported) {
                task.reported = true;
                System.out.println("UNBOUND_ZIG_VEINS first batch on " + Thread.currentThread().getName());
            }
            Function<BlockPos, BlockState> read = world::getBlockState;
            boolean changed = false;
            for (int i = 0; i < n; i++) {
                var pos = task.point(i,x,y,z);
                if (!world.isValidForSetBlock(pos)) continue;
                var host = world.getBlockState(pos);
                for (int j = 0; j < config.targets.size(); j++) {
                    var target = config.targets.get(j);
                    if (!OreFeature.shouldPlace(host, read, random, config, target, pos)) continue;
                    changed |= world.setBlockState(pos, target.state, 0);
                    break;
                }
            }
            return changed;
        } finally {
            task.busy = false;
        }
    }
}
