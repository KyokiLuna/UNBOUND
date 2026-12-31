import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Compare complete terrain samples and window bounds in separate old and new JVMs. */
public final class DecimalTerrain {
    private static final VerticalTerrain TERRAIN = new VerticalTerrain(38106L,
            new SpaceId("unbound_test:valley/board"), 1, CoordinateIdentity.COMPACT_NUMERIC);

    private static void write(DataOutputStream out, ExactInteger base, int count) throws Exception {
        var opposite = base.negate();
        for (int i = 0; i < count; i++) {
            var x = base.add(ExactInteger.of((i % 64 - 32) * 16));
            var z = opposite.add(ExactInteger.of((i / 64 - 32) * 16 + 8));
            var y = (i % 2 == 0 ? base : opposite).add(ExactInteger.of(i - 1024));
            var window = VerticalTerrain.window(VerticalTerrain.Profile.NORMAL, y, -2032, 2032);
            out.writeInt(window.nativeBottom());
            out.writeInt(window.nativeTop());
            var point = TERRAIN.at(x, y, z).sample(0, 0, 0);
            out.writeLong(Double.doubleToRawLongBits(point.undergroundDensity()));
            out.writeLong(Double.doubleToRawLongBits(point.landmassDensity()));
            out.writeLong(Double.doubleToRawLongBits(point.material()));
        }
    }

    public static void main(String[] args) throws Exception {
        var base = ExactInteger.parse(args[0]);
        var bean = (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        try (var warmup = new DataOutputStream(OutputStream.nullOutputStream())) {
            write(warmup, base, 256);
        }
        var target = Path.of(args[1]);
        long before = bean.getCurrentThreadAllocatedBytes(), start = System.nanoTime();
        try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)))) {
            write(out, base, 4096);
        }
        long elapsed = System.nanoTime() - start, allocated = bean.getCurrentThreadAllocatedBytes() - before;
        if (Files.size(target) != 4096 * 32) throw new AssertionError("Incomplete terrain output");
        System.out.printf("base=%s positions=4096 allocatedBytes=%d elapsedMs=%.3f%n", args[0], allocated, elapsed / 1e6);
    }
}
