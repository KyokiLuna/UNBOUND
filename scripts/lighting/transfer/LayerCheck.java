import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.world.chunk.ChunkNibbleArray;

// Exercise the D146 adapter on actual 1.20.1 light arrays, before queue insertion.
final class LayerCheck {
    static void require(boolean valid) {
        if (!valid) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        SkyGroup worker = new SkyGroup();
        boolean borrowed = Boolean.getBoolean("engine.borrow");
        require(worker.scratchBytes() == (borrowed ? 7504 : 9552));
        int[] heights = new int[340];
        int calls = 0;
        for (int base : new int[]{-2048, -192, 320, 1792}) {
            Arrays.fill(heights, base + 256);
            Arrays.fill(heights, 324, 340, 65535);
            heights[19] = base + 9;
            heights[304] = base + 253;
            for (int s = 15; s >= 0; s--) {
                var layer = new ChunkNibbleArray(6);
                var before = layer.copy();
                int bottom = base + 16 * s;
                int spans = worker.write(layer, heights, base, bottom, s == 15);
                require(spans == (s == 15 ? 3 : s == 0 ? 2 : 1));
                require(before.isArrayUninitialized() && !layer.isArrayUninitialized());
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) {
                    int floor = heights[(z + 1) * 18 + x + 1];
                    require(layer.get(x, y, z) == (bottom + y >= floor ? 15 : 6));
                    require(before.get(x, y, z) == 6);
                }
                calls++;
            }
        }
        var untouched = new ChunkNibbleArray();
        var failure = new AtomicReference<Throwable>();
        Thread other = new Thread(() -> {
            try { worker.write(untouched, heights, 0, 0, true); }
            catch (Throwable t) { failure.set(t); }
        });
        other.start();
        other.join();
        require(failure.get() instanceof AssertionError && untouched.isArrayUninitialized());
        var custom = new ChunkNibbleArray() {};
        boolean rejected = false;
        try { worker.write(custom, heights, 0, 0, true); }
        catch (AssertionError expected) { rejected = true; }
        require(rejected && custom.isArrayUninitialized() && worker.calls() == calls);
        System.out.println("checked " + calls + " layers and 262144 cells, borrowed=" + borrowed);
    }
}
