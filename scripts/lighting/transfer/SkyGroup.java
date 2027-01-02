// Standalone diagnostic. Deliberately uses the original default-package JNI name.
// Keep this class off the game and D141/D146 classpaths.
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;

public final class SkyGroup {
    static final int ROWS = 324 * 4, GRID = ROWS + 16 * 4, LIGHT = 2048, LIMIT = 800;
    static final int SIZE = GRID + LIMIT * 4;
    static native int scan(ByteBuffer batch, int bottom, int group);
    static native int borrow(ByteBuffer batch, byte[] light, int bottom, int group);

    static ByteBuffer buffer(int length) {
        return ByteBuffer.allocateDirect(length).order(ByteOrder.nativeOrder());
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void reject(ByteBuffer batch, byte[] light, int y, int base) {
        byte[] before = batch == null ? null : new byte[batch.capacity()];
        if (batch != null) batch.get(0, before);
        byte[] prior = light == null ? null : light.clone();
        require(borrow(batch, light, y, base) == -1, "invalid batch accepted");
        require(Arrays.equals(prior, light), "invalid call changed light");
        if (batch != null)
            require(batch.equals(ByteBuffer.wrap(before)), "invalid call changed direct storage");
    }

    static void rejection() {
        ByteBuffer batch = buffer(SIZE);
        byte[] light = new byte[LIGHT];
        Arrays.fill(light, (byte)0x36);
        for (int z = 0; z < 16; ++z) batch.putInt(ROWS + z * 4, 65535);
        reject(null, light, 0, 0);
        reject(batch, null, 0, 0);
        reject(batch, new byte[LIGHT - 1], 0, 0);
        reject(batch, new byte[LIGHT + 1], 0, 0);
        reject(ByteBuffer.allocate(SIZE), light, 0, 0);
        reject(buffer(SIZE - 1), light, 0, 0);
        reject(buffer(7504), light, 0, 0); // previous borrowed layout
        require(scan(buffer(9552), 0, 0) == -1, "accepted previous staged layout");
        reject(buffer(SIZE + 1).slice(1, SIZE), light, 0, 0);
        reject(batch, light, 1, 0);
        reject(batch, light, 0, -1);
        reject(batch, light, 0, -256);
        reject(batch, light, 0, 16);
        reject(batch, light, -2064, -2064);
        reject(batch, light, 2048, 2048);
        batch.putInt(GRID - 4, 65536);
        reject(batch, light, 0, 0);
    }

    // Reproduce the D141 signed fixture stream, including the random prior layer bytes.
    record Input(int base, int[] grid, byte[][] previous) {
        static Input create(Random r, int scene, int base) {
            int[] grid = new int[GRID / 4];
            for (int z = 0; z < 18; z++) for (int x = 0; x < 18; x++) {
                grid[z * 18 + x] = switch (scene) {
                    case 0 -> base + r.nextInt(288) - 16;
                    case 1 -> x == 16 && z == 16 ? base : base + 256;
                    case 2 -> base + 256;
                    case 3 -> ((x ^ z) & 1) == 0 ? base : base + 256;
                    case 4 -> r.nextInt();
                    case 5 -> base;
                    case 7 -> (x == 1 || x == 16) && z == 16 ? base : base + 256;
                    default -> base + 15;
                };
            }
            Arrays.fill(grid, ROWS / 4, grid.length, 65535);
            byte[][] previous = new byte[16][LIGHT];
            for (byte[] layer : previous) r.nextBytes(layer);
            return new Input(base, grid, previous);
        }
    }

    private final boolean borrowed;
    private final int offset;
    private final ByteBuffer batch;
    private final java.nio.IntBuffer words;
    private final byte[] light = new byte[LIGHT];
    private int copies;

    SkyGroup(boolean borrowed) {
        this.borrowed = borrowed;
        offset = borrowed ? GRID : GRID + LIGHT;
        batch = buffer(offset + LIMIT * 4);
        words = batch.asIntBuffer();
    }

    int section(Input input, int index) {
        System.arraycopy(input.previous[index], 0, light, 0, LIGHT);
        int y = input.base + 16 * index;
        if (borrowed) {
            int status = borrow(batch, light, y, input.base);
            require(status >= 0 && (status >>> 16) <= 1, "borrow failed");
            copies += status >>> 16;
            return status & 65535;
        }
        batch.put(GRID, light);
        int count = scan(batch, y, input.base);
        batch.get(GRID, light);
        return count;
    }

    // Independent voxel traversal. Match every packed nibble and every expanded
    // event without using a span, an active mask or an early-out in the oracle.
    int verify(Input input, int index) {
        int y = input.base + 16 * index;
        int[] grid = input.grid;
        for (int i = offset / 4; i < words.capacity(); i++) words.put(i, 0x53ace7df);
        int count = section(input, index);
        require(count >= 0 && count <= LIMIT, "span count");
        byte[] expected = input.previous[index].clone();
        int events = 0, span = 0, remaining = 0, pos = 0, flags = 0;
        for (int z = 0; z < 16; z++) {
            int active = 0;
            for (int x = 0; x < 16; x++) {
                int k = (z + 1) * 18 + x + 1, floor = grid[k];
                if (floor <= y + 15) active |= 1 << x;
                for (int h = 15; h >= 0; h--) {
                    int block = y + h;
                    if (block < floor) continue;
                    int cell = h * 256 + z * 16 + x;
                    expected[cell / 2] |= (byte)(15 << ((cell % 2) * 4));
                    int directions = block == floor && block > input.base ? 16 : 0;
                    if (block < grid[k-18]) directions |= 64;
                    if (block < grid[k+18]) directions |= 128;
                    if (block < grid[k-1]) directions |= 256;
                    if (block < grid[k+1]) directions |= 512;
                    if (directions == 0) continue;
                    if (remaining == 0) {
                        require(span < count, "missing span");
                        int value = words.get(offset / 4 + span++);
                        pos = value & 4095;
                        flags = (value >>> 12) & 4095;
                        remaining = 1 + (value >>> 24);
                    }
                    require(pos == cell && flags == (directions | 15), "wrong ordered event");
                    pos -= 256;
                    remaining--;
                    events++;
                }
            }
            require(words.get(324 + z) == active, "wrong mask");
        }
        require(span == count && remaining == 0, "extra events");
        require(Arrays.equals(expected, light), "wrong light");
        for (int i = 0; i < 324; i++) require(words.get(i) == grid[i], "changed height");
        for (int i = offset / 4 + count; i < words.capacity(); i++)
            require(words.get(i) == 0x53ace7df, "unused span write");
        return events;
    }

    // Distinct neighbor heights give a transition on every internal edge.
    // The rim is higher on all sides, including two different heights at corners.
    static void maximum(SkyGroup worker) {
        for (int base : new int[]{-2048, -256, 0, 1792}) {
            for (int layer : new int[]{0, 15}) {
                int[] grid = new int[340];
                for (int z = 0; z < 18; z++) for (int x = 0; x < 18; x++) {
                    int height = x == 0 || x == 17 ? 11 : z == 0 || z == 17 ? 13 : 1 + 2 * ((x + 2 * z) % 5);
                    grid[z * 18 + x] = base + 16 * layer + height;
                }
                Arrays.fill(grid, 324, 340, 65535);
                var input = new Input(base, grid, new byte[16][LIGHT]);
                worker.words.put(0, grid);
                require(worker.section(input, layer) == 800, "expected one span per edge and source");
                worker.words.put(0, grid);
                worker.verify(input, layer);
            }
        }
    }

    static void check() {
        rejection();
        maximum(new SkyGroup(false));
        maximum(new SkyGroup(true));
        var random = new Random(8192);
        var staged = new SkyGroup(false);
        var direct = new SkyGroup(true);
        int events = 0;
        for (int n = 0; n < 256; n++) {
            Input input = Input.create(random, n % 7, (n % 16 - 8) * 256);
            direct.words.put(0, input.grid);
            staged.words.put(0, input.grid);
            for (int j = 15; j >= 0; j--) {
                int actual = direct.verify(input, j);
                require(staged.verify(input, j) == actual, "different counts");
                events += actual;
            }
        }
        require(events == 3239663, "D141 fixture drift");
        System.out.println("sections=4096 events=" + events + " copied=" + direct.copies);
    }

    long batch(Input[] inputs) {
        long fingerprint = 0;
        for (Input input : inputs) {
            words.put(0, input.grid);
            for (int index = 15; index >= 0; index--) {
                int count = section(input, index);
                require(count >= 0 && count <= LIMIT, "span count");
                fingerprint = 31 * fingerprint + count;
                for (int k = 0; k < count; k++)
                    fingerprint = 31 * fingerprint + words.get(offset / 4 + k);
            }
        }
        return fingerprint;
    }

    void measure() {
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        require(bean.isThreadAllocatedMemoryEnabled() && bean.isThreadCpuTimeEnabled(), "missing counters");
        Random r = new Random(8192);
        for (int scene : new int[]{0, 3, 7}) {
            Input[] inputs = new Input[16];
            for (int i = 0; i < inputs.length; i++) inputs[i] = Input.create(r, scene, (i - 8) * 256);
            long[] elapsedNs = new long[224], cpuNs = new long[224], allocations = new long[224];
            int[] copied = new int[224];
            long stamp = 0;
            for (int i = 0; i < 224; i++) {
                copies = 0;
                long bytes = bean.getCurrentThreadAllocatedBytes();
                long cpu = bean.getCurrentThreadCpuTime();
                long start = System.nanoTime();
                long hash = batch(inputs);
                long elapsed = System.nanoTime() - start;
                long cost = bean.getCurrentThreadCpuTime() - cpu;
                long delta = bean.getCurrentThreadAllocatedBytes() - bytes;
                if (i == 0) stamp = hash;
                require(stamp == hash, "unstable output");
                elapsedNs[i] = elapsed;
                cpuNs[i] = cost;
                allocations[i] = delta;
                copied[i] = copies;
            }
            for (int i = 96; i < 224; i++) {
                System.out.println("ROW " + scene + " " + (i - 96) + " " + stamp + " " +
                        elapsedNs[i] + " " + cpuNs[i] + " " + allocations[i] + " " + copied[i]);
            }
            // Check every timed input byte and event after the measurements.
            for (Input input : inputs) {
                words.put(0, input.grid);
                for (int j = 15; j >= 0; j--) verify(input, j);
            }
            System.out.println("VERIFIED " + scene + " " + borrowed);
        }
    }

    public static void main(String[] args) {
        System.load(args[0]);
        if (args.length == 1) check();
        else switch (args[1]) {
            case "staged" -> new SkyGroup(false).measure();
            case "borrowed" -> new SkyGroup(true).measure();
            default -> throw new IllegalArgumentException();
        }
    }
}
