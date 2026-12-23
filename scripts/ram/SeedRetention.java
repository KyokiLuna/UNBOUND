import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.lang.management.ManagementFactory;
import java.lang.ref.Reference;
import java.util.Random;

/** Single-process sparse position seed diagnostic. Run each policy and implementation in a fresh JVM. */
public final class SeedRetention {
    private static final SpaceId DIMENSION = new SpaceId("pack:valley/deep");
    private static final ExactInteger HUGE = ExactInteger.parse("2^(10^100)");
    private static final SimulationOrigin ORIGIN = new SimulationOrigin(DIMENSION, HUGE.negate(), HUGE);
    private static final long SALT = 0x42494f4d4546555aL;

    private static long used() throws InterruptedException {
        for (int i = 0; i < 4; i++) {
            System.gc();
            Thread.sleep(65);
            // Exercise the same weak canonical table to drain queued references on both builds.
            ExactInteger.pow2(ExactInteger.of(6100 + i));
        }
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    public static void main(String[] args) throws Exception {
        var atlas = new GenerationAtlas(71, DIMENSION, 2, CoordinateIdentity.valueOf(args[0]));
        var random = new Random(38106);
        var physical = atlas.positionSeeds(ORIGIN, HUGE);
        var canonical = atlas.positionSeeds(ORIGIN, ExactInteger.ZERO);
        long baseline, started;
        try (var output = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[1])))) {
            for (int i = 0; i < 10; i++) physical.seed(i, -17, i, i, i);
            baseline = used();
            started = System.nanoTime();
            for (int i = 0; i < 1024; i++) {
                int x = random.nextInt(-30000, 30000) * 4;
                int y = random.nextInt(-500, 500) * 4;
                int z = random.nextInt(-30000, 30000) * 4;
                long seed = random.nextLong();
                for (int corner = 0; corner < 8; corner++) {
                    int px = x + 4 * (corner >> 2);
                    int py = y + 4 * ((corner >> 1) & 1);
                    int pz = z + 4 * (corner & 1);
                    output.writeLong(physical.seed(seed, SALT, px, py, pz));
                    output.writeLong(canonical.seed(seed, SALT, px, py, pz));
                }
            }
        }
        long elapsed = System.nanoTime() - started;
        long finalBytes = used();
        System.out.printf("%s 16384 outputs, initial=%d final=%d delta=%d elapsedMs=%.3f%n",
                args[0], baseline, finalBytes, finalBytes - baseline, elapsed / 1e6);
        Reference.reachabilityFence(physical);
        Reference.reachabilityFence(canonical);
    }
}
