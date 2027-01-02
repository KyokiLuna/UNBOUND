import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;

/** Standalone D54 diagnostic. Never load the library into the game. */
final class TerrainBatch {
    private static final int COUNT = 256, ROWS = 48, POINTS = ROWS * 9;
    private static final int STRIDE = 24 + POINTS * 24;
    private static final ByteBuffer data = ByteBuffer.allocateDirect(STRIDE * COUNT).order(ByteOrder.nativeOrder());
    private static final VerticalTerrain.Context[] inputs = new VerticalTerrain.Context[COUNT];
    private static final VerticalTerrain.Sample[] output = new VerticalTerrain.Sample[COUNT * POINTS];
    private static native int generateNative(ByteBuffer buffer, int count);
    private static int generate(ByteBuffer buffer, int count) {
        if (buffer == null || !buffer.isDirect() || buffer.isReadOnly() || buffer.order() != ByteOrder.nativeOrder()
                || buffer.position() != 0 || buffer.limit() != buffer.capacity()) return -1;
        return generateNative(buffer, count);
    }
    private static volatile long sink;

    private static void checkBounds() {
        var pair = ByteBuffer.allocateDirect(2 * STRIDE).order(ByteOrder.nativeOrder());
        pair.putInt(8, 2048).putInt(12, 2048).putInt(16, 2048).putLong(24, 1234567L);
        if (generate(null, 1) == 0 || generate(ByteBuffer.allocate(STRIDE), 1) == 0
                || generate(pair.asReadOnlyBuffer().order(ByteOrder.nativeOrder()), 1) == 0
                || generate(pair.duplicate().order(ByteOrder.nativeOrder()).limit(STRIDE - 1), 1) == 0
                || generate(pair.slice(0, STRIDE - 1).order(ByteOrder.nativeOrder()), 1) == 0
                || generate(pair.duplicate().order(ByteOrder.nativeOrder()).position(1), 1) == 0
                || generate(pair.slice(1, STRIDE).order(ByteOrder.nativeOrder()), 1) == 0
                || generate(pair, 2) == 0 || pair.getLong(24) != 1234567L)
            throw new AssertionError("Invalid input accepted or partially written");
        pair.putLong(STRIDE, 7654321L);
        if (generate(pair, 1) != 0 || pair.getLong(STRIDE) != 7654321L)
            throw new AssertionError("Grid overflow");
    }

    private static void fixtures() {
        Random r = new Random(8619234);
        var dimension = new SpaceId("minecraft:overworld");
        for (int i = 0; i < COUNT; i++) {
            var terrain = new VerticalTerrain(r.nextLong(), dimension, 1);
            var tile = BigInteger.ONE.shiftLeft(128 + i).multiply(BigInteger.valueOf((i & 1) == 0 ? 1 : -1));
            int x = i == 0 ? 2048 : 2048 + r.nextInt(1044400);
            int y = i == 0 ? 2048 : 2048 + r.nextInt(1044000);
            int z = i == 0 ? 1046512 : 2048 + r.nextInt(1044400);
            inputs[i] = terrain.at(tile.add(BigInteger.valueOf(x)), tile.negate().add(BigInteger.valueOf(y)),
                    tile.add(BigInteger.valueOf(z)));
        }
    }

    private static void reference() {
        int p = 0;
        for (var ctx : inputs) for (int y = 0; y < ROWS; y++)
            for (int z = 0; z < 3; z++) for (int x = 0; x < 3; x++)
                output[p++] = ctx.sample(x * 8, y * 8, z * 8);
    }

    private static void batch(int n) {
        int p = 0;
        for (int base = 0; base < COUNT; base += n) {
            for (int i = 0; i < n; i++) {
                var grid = inputs[base+i].grid(0, ROWS);
                data.position(i * STRIDE);
                data.putLong(grid.seed(13)).putInt(grid.x()).putInt(grid.y()).putInt(grid.z()).putInt(0);
            }
            data.clear();
            if (generate(data, n) != 0) throw new AssertionError("Native grid rejected");
            for (int i = 0; i < n; i++) {
                data.position(i * STRIDE + 24);
                for (int j = 0; j < POINTS; j++)
                    output[p++] = new VerticalTerrain.Sample(data.getDouble(), data.getDouble(), data.getDouble());
            }
        }
    }

    private static void exact(double a, double b, int i) {
        if (Double.doubleToRawLongBits(a) != Double.doubleToRawLongBits(b))
            throw new AssertionError("Mismatch at " + i + " expected " + a + " got " + b);
    }

    public static void main(String[] args) {
        System.load(args[0]);
        checkBounds();
        fixtures();
        reference();
        var oracle = output.clone();
        if (generate(data, 0) == 0 || generate(data, COUNT + 1) == 0 ||
                generate(ByteBuffer.allocateDirect(1), 1) == 0 || generate(data, 1) == 0)
            throw new AssertionError("Invalid count, capacity or tile seam accepted");
        int[] modes = {0, 1, 16, 256};
        for (int n : modes) {
            if (n == 0) continue;
            batch(n);
            for (int i = 0; i < output.length; i++) {
                var a = oracle[i];
                var b = output[i];
                exact(a.undergroundDensity(), b.undergroundDensity(), i);
                exact(a.landmassDensity(), b.landmassDensity(), i);
                exact(a.material(), b.material(), i);
            }
            System.out.println("Exact doubles per batch mode " + n + " = " + output.length * 3);
        }
        int reps = 24;
        long[][] times = new long[modes.length][reps];
        for (int round = -12; round < reps; round++) for (int k = 0; k < modes.length; k++) {
            int m = (k + round + 12) % modes.length;
            long start = System.nanoTime();
            if (modes[m] == 0) reference(); else batch(modes[m]);
            long elapsed = System.nanoTime() - start;
            if (round >= 0) times[m][round] = elapsed;
            sink ^= Double.doubleToRawLongBits(output[(round+12)*37].material());
        }
        for (int m = 0; m < modes.length; m++) {
            long[] t = times[m];
            Arrays.sort(t);
            System.out.printf("%s grids=%d medianMs=%.3f p95Ms=%.3f meanMs=%.3f%n",
                    m == 0 ? "Java" : "Zig/" + modes[m], COUNT,
                    (t[11]+t[12])/2e6, t[22]/1e6, Arrays.stream(t).average().orElseThrow()/1e6);
        }
    }
}
