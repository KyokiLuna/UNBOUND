package dev.kyoki.unbound.worldgen;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Function;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkSectionCache;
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
    private static final int MAX_SIZE = 64;
    private static final int HEADER = MAX_SIZE * Double.BYTES;
    private static final int MAX_POINTS = 16384;

    // Only this worker writes the direct buffer. The native call borrows it
    // synchronously and may write only the packed output after the radii.
    private static native int scan(ByteBuffer buffer, int size, double ax, double bx, double az, double bz,
            double ay, double by, int x, int y, int z, int width, int height, int bottom, int top);

    static int collectDirect(ByteBuffer buffer, int size, double ax, double bx, double az, double bz,
            double ay, double by, int x, int y, int z, int width, int height, int bottom, int top) {
        if (buffer == null || !buffer.isDirect() || buffer.isReadOnly()
                || buffer.order() != ByteOrder.nativeOrder() || buffer.position() != 0 || buffer.limit() != buffer.capacity()) return -1;
        return scan(buffer, size, ax, bx, az, bz, ay, by, x, y, z, width, height, bottom, top);
    }

    private static ByteBuffer allocate(int points) {
        return ByteBuffer.allocateDirect(HEADER + Short.BYTES * points).order(ByteOrder.nativeOrder());
    }

    private static final ThreadLocal<VeinTrial> LOCAL = ThreadLocal.withInitial(VeinTrial::new);
    private ByteBuffer buffer = allocate(256);
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    private boolean busy;
    private boolean reported;

    public static boolean enabled(StructureWorldAccess world, OreFeatureConfig config) {
        return LIBRARY != null && OreFeatureHooks.canReplace() && world instanceof ExtensionOreGeneration.OreRegion
                && config.getClass() == OreFeatureConfig.class && config.size >= 0 && config.size <= MAX_SIZE
                && GenerationWrites.checkingHosts() == null;
    }

    int collect(Random random, int n, double ax, double bx, double az, double bz, double ay, double by,
            int x, int y, int z, int width, int height, int bottom, int top) {
        if (n < 0 || n > MAX_SIZE) throw new IllegalArgumentException("Invalid vein size " + n);
        for (int i = 0; i < n; i++) {
            float t = (float)i / n;
            double scale = random.nextDouble() * n / 16.0;
            buffer.putDouble(i * Double.BYTES, ((MathHelper.sin((float)Math.PI * t) + 1.0f) * scale + 1.0) * 0.5);
        }
        int count = collectDirect(buffer, n, ax, bx, az, bz, ay, by, x, y, z, width, height, bottom, top);
        if (count < 0 || count > MAX_POINTS) throw new IllegalStateException("Invalid vein batch " + count);
        if (count > (buffer.capacity() - HEADER) / Short.BYTES) {
            // Retry only pure geometry. The original random draws have already been consumed.
            ByteBuffer expanded = allocate(count);
            expanded.put(0, buffer, 0, n * Double.BYTES);
            int repeated = collectDirect(expanded, n, ax, bx, az, bz, ay, by, x, y, z, width, height, bottom, top);
            if (repeated != count) throw new IllegalStateException("Inconsistent vein batch " + repeated);
            buffer = expanded;
        }
        return count;
    }

    BlockPos.Mutable point(int i, int x, int y, int z) {
        int key = Short.toUnsignedInt(buffer.getShort(HEADER + i * Short.BYTES));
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
            // Use the same section views and locks as OreFeature. A world-level
            // write can dispatch additional feature logic on this private overlay.
            try (var sections = new ChunkSectionCache(world)) {
                Function<BlockPos, BlockState> read = sections::getBlockState;
                var reusable = OreTargetCursor.start(config.targets);
                boolean changed = false;
                for (int i = 0; i < n; i++) {
                    var pos = task.point(i, x, y, z);
                    if (!world.isValidForSetBlock(pos)) continue;
                    var section = sections.getSection(pos);
                    if (section == null) continue;
                    int lx = pos.getX() & 15, ly = pos.getY() & 15, lz = pos.getZ() & 15;
                    var host = section.getBlockState(lx, ly, lz);
                    var targets = reusable == null ? config.targets.iterator() : reusable.reset();
                    while (targets.hasNext()) {
                        var target = targets.next();
                        if (!OreFeature.shouldPlace(host, read, random, config, target, pos)) continue;
                        section.setBlockState(lx, ly, lz, target.state, false);
                        changed = true;
                        break;
                    }
                }
                return changed;
            }
        } finally {
            task.busy = false;
        }
    }
}
