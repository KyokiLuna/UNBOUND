// Diagnostic only. One cutoff grid per descending 256-block group, as in SkyIslandLight.
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Random;
import net.minecraft.util.math.BlockPos;

public final class SkyGroup {
    static final int GRID = 18 * 18, LIGHT = (GRID + 16) * 4;
    static final int LIMIT = 800, EVENTS = LIGHT + 2048, CAPACITY = EVENTS + LIMIT * 4;
    private static native int scan(ByteBuffer batch, int bottom, int group);

    static final class Input {
        final int[] heights = new int[GRID];
        final byte[][] previous = new byte[16][2048];
        final int base;

        Input(Random r, int scene, int base) {
            this.base = base;
            for (int z = 0; z < 18; z++) for (int x = 0; x < 18; x++) {
                int y = switch (scene) {
                    case 0 -> base + r.nextInt(288) - 16;
                    case 1 -> x == 16 && z == 16 ? base : base + 256;
                    case 2 -> base + 256;
                    case 3 -> ((x ^ z) & 1) == 0 ? base : base + 256;
                    case 4 -> r.nextInt();
                    case 5 -> base;
                    default -> base + 15;
                };
                heights[z * 18 + x] = y;
            }
            for (byte[] data : previous) r.nextBytes(data);
        }
    }

    final SkyBatch result = new SkyBatch(false);
    final int[] active = new int[16];
    final ByteBuffer scratch;
    final IntBuffer words;
    boolean staged;
    int calls, rejected;

    SkyGroup(boolean zig) {
        scratch = zig ? ByteBuffer.allocateDirect(CAPACITY).order(ByteOrder.nativeOrder()) : null;
        words = zig ? scratch.asIntBuffer() : null;
    }

    final int[] grid = new int[GRID];
    int low, high, sources, sourceCell, direct;

    // Include gathering the 320 sampled heights. World lookups are still external.
    // Only the hybrid worker counts potential sources, using the whole group top.
    void start(Input input) {
        low = Integer.MAX_VALUE;
        high = Integer.MIN_VALUE;
        int count = 0, top = input.base + 255;
        for (int z = 1; z <= 16; z++) for (int x = 1; x <= 16; x++) {
            int cell = z * 18 + x;
            int value = grid[cell] = input.heights[cell];
            low = Math.min(low, value);
            high = Math.max(high, value);
            if (scratch != null && value <= top) { sourceCell = cell; count++; }
        }
        for (int i = 1; i <= 16; i++) {
            int n = grid[i] = input.heights[i];
            int s = grid[17*18+i] = input.heights[17*18+i];
            int w = grid[i*18] = input.heights[i*18];
            int e = grid[i*18+17] = input.heights[i*18+17];
            high = Math.max(high, Math.max(Math.max(n,s), Math.max(w,e)));
        }
        sources = count;
        direct = 0;
        Arrays.fill(active, 65535);
        staged = false;
        calls = rejected = 0;
    }

    // Only called in descending order within one group. Omitted sections require no update.
    void section(Input input, int index) {
        int bottom = input.base + 16 * index;
        result.size = 0;
        System.arraycopy(input.previous[index], 0, result.bytes, 0, 2048);
        if (low > bottom + 15) return;
        if (high < bottom || (high == bottom && bottom == input.base)) {
            Arrays.fill(result.bytes, (byte)255);
            return;
        }
        if (sources == 1) {
            direct++;
            int cell = sourceCell;
            int z = cell / 18 - 1, x = cell % 18 - 1;
            int north = grid[cell-18], south = grid[cell+18], west = grid[cell-1], east = grid[cell+1];
            for (int y = bottom + 15; y >= Math.max(bottom, low); y--) {
                result.output.set(x, y & 15, z, 15);
                // At least two adjacent interior columns are blocked everywhere in this group.
                result.append(x, y, z, y == low && y > input.base, y < north, y < south, y < west, y < east);
            }
            return;
        }
        if (scratch != null && rejected == 0 && nativeSection(input, bottom)) return;
        javaSection(input, bottom);
    }

    private boolean nativeSection(Input input, int bottom) {
        if (!staged) {
            words.put(0, grid).put(GRID, active);
            staged = true;
        }
        scratch.put(LIGHT, result.bytes);
        calls++;
        int count = scan(scratch, bottom, input.base);
        if (count < -1 || count > LIMIT) throw new AssertionError("count " + count);
        if (count >= 0) {
            scratch.get(LIGHT, result.bytes);
            for (int i = 0; i < count; i++) {
                int v = words.get(EVENTS / 4 + i);
                int y = v >>> 8 & 15, last = y - (v >>> 24);
                if (last < 0) throw new AssertionError("span crossed section");
                for (; y >= last; y--) {
                    result.queue[result.size++] = BlockPos.asLong(-640 + (v & 15), bottom + y, 144 + (v >>> 4 & 15));
                    result.queue[result.size++] = v >>> 12 & 1023;
                }
            }
            return true;
        }
        // On rejection recompute from all columns until the next group.
        rejected++;
        return false;
    }

    private void javaSection(Input input, int bottom) {
        int[] heights = grid;
        for (int z = 0; z < 16; z++) {
            for (int bits = active[z]; bits != 0; bits &= bits - 1) {
                int x = Integer.numberOfTrailingZeros(bits);
                int cell = (z + 1) * 18 + x + 1, floor = heights[cell];
                if (floor > bottom + 15) {
                    active[z] &= ~(1 << x);
                    continue;
                }
                int north = heights[cell-18], south = heights[cell+18], west = heights[cell-1], east = heights[cell+1];
                for (int y = bottom + 15; y >= Math.max(bottom, floor); y--) {
                    result.output.set(x, y & 15, z, 15);
                    boolean down = y == floor && y > input.base;
                    if (down || y < north || y < south || y < west || y < east)
                        result.append(x, y, z, down, y < north, y < south, y < west, y < east);
                }
            }
        }
    }

    static void checkWrites() {
        for (ByteBuffer invalid : new ByteBuffer[]{null, ByteBuffer.allocate(CAPACITY),
                ByteBuffer.allocateDirect(CAPACITY - 1), ByteBuffer.allocateDirect(CAPACITY + 1).position(1).slice()})
            if (scan(invalid, 0, 0) != -1) throw new AssertionError("invalid direct buffer");

        ByteBuffer owner = ByteBuffer.allocateDirect(CAPACITY + 32);
        ByteBuffer buffer = owner.slice(16, CAPACITY).order(ByteOrder.nativeOrder());
        byte[] before = new byte[owner.capacity()];
        new Random(19).nextBytes(before);
        owner.put(0, before);
        for (int i = 0; i < GRID; i++) buffer.putInt(i * 4, 16);
        buffer.putInt((16 * 18 + 16) * 4, 15);
        for (int i = 0; i < 16; i++) buffer.putInt((GRID + i) * 4, 65535);
        for (int[] invalid : new int[][]{{2048, 2048}, {-2064, -2064}, {1, 0}, {0, 16}, {0, -256}, {0, -1}, {0, 0}}) {
            if (invalid[0] == 0 && invalid[1] == 0) buffer.putInt(LIGHT - 4, 65536);
            owner.get(0, before);
            if (scan(buffer, invalid[0], invalid[1]) != -1 || !owner.equals(ByteBuffer.wrap(before)))
                throw new AssertionError("unsafe rejection");
        }
        buffer.putInt(LIGHT - 4, 65535);
        owner.get(0, before);
        if (scan(buffer, 0, 0) != 1) throw new AssertionError("last source");
        for (int i = 0; i < 16; i++)
            if (buffer.getInt((GRID + i) * 4) != (i == 15 ? 32768 : 0)) throw new AssertionError("pruning");
        for (int i = 0; i < before.length; i++) {
            int offset = i - 16;
            if ((offset >= GRID * 4 && offset < LIGHT) || (offset >= EVENTS && offset < EVENTS + 4)) continue;
            int expected = before[i] & 255;
            if (offset == EVENTS - 1) expected |= 240;
            if ((owner.get(i) & 255) != expected) throw new AssertionError("unexpected write at " + offset);
        }
    }

    static void check() {
        checkWrites();
        var random = new Random(8192);
        var expected = new SkyBatch(false);
        var java = new SkyGroup(false);
        var zig = new SkyGroup(true);
        var fixture = new SkyBatch.Section(0, 0);
        long events = 0;
        int calls = 0;
        // Also exercise every single-source position and the switch back to
        // Zig with two sources. Vary open border heights and the source floor.
        for (int n = 0; n < 257 + 512; n++) {
            int scene = n == 256 ? 3 : n % 7;
            var input = new Input(random, scene, (n % 16 - 8) * 256 + (n == 256 ? 4096 : 0));
            if (n > 256) {
                int k = (n - 257) % 256;
                for (int z = 0; z < 18; z++) for (int x = 0; x < 18; x++) {
                    input.heights[z*18+x] = z == 0 || z == 17 || x == 0 || x == 17
                            ? input.base + random.nextInt(288) - 16 : input.base + 256;
                }
                input.heights[(k / 16 + 1) * 18 + k % 16 + 1] = input.base + k;
                if (n >= 513) input.heights[(k / 16 + 1) * 18 + (k % 16 ^ 1) + 1] = input.base + 255;
            }
            // Independent unpruned oracle, with each adjacent column explicitly materialized.
            for (int k = 0; k < 256; k++) {
                int i = (k / 16 + 1) * 18 + k % 16 + 1;
                fixture.own[k] = input.heights[i];
                fixture.adjacent[4*k] = input.heights[i-18];
                fixture.adjacent[4*k+1] = input.heights[i+18];
                fixture.adjacent[4*k+2] = input.heights[i-1];
                fixture.adjacent[4*k+3] = input.heights[i+1];
            }
            java.start(input);
            zig.start(input);
            for (int j = 15; j >= 0; j--) {
                var oracle = new SkyBatch.Section(input.base + j * 16, input.base);
                System.arraycopy(fixture.own, 0, oracle.own, 0, 256);
                System.arraycopy(fixture.adjacent, 0, oracle.adjacent, 0, 1024);
                System.arraycopy(input.previous[j], 0, oracle.previous, 0, 2048);
                expected.run(oracle, false);
                java.section(input, j);
                zig.section(input, j);
                for (var actual : new SkyBatch[]{java.result, zig.result}) {
                    if (!Arrays.equals(expected.bytes, actual.bytes) || expected.size != actual.size
                            || !Arrays.equals(expected.queue, 0, expected.size, actual.queue, 0, actual.size))
                        throw new AssertionError("group " + n + " section " + j);
                }
                if (n < 256) events += expected.size / 2;
            }
            if (n > 256) {
                boolean single = n < 513;
                if (zig.rejected != 0 || zig.sources != (single ? 1 : 2)
                        || zig.direct != (single ? 16 - (n - 257) / 16 : 0)
                        || (single ? zig.staged || zig.calls != 0 : !zig.staged || zig.calls == 0))
                    throw new AssertionError("source threshold " + n);
                continue;
            }
            if (zig.rejected != (n == 256 ? 1 : 0)
                    || (scene == 1 || scene == 2 || scene == 5 ? zig.calls != 0 : zig.calls == 0))
                throw new AssertionError("dispatch " + n);
            if (scene == 1 && (zig.sources != 1 || zig.staged || zig.direct != 16)) throw new AssertionError("sparse " + n);
            if (n < 256) calls += zig.calls;
        }
        System.out.println("exact groups=256 sections=4096 events=" + events + " calls=" + calls + " plus fallback and 512 threshold groups");
    }

    public static void main(String[] args) {
        boolean zig = !args[0].equals("java");
        if (zig) System.load(args[1]);
        if (args[0].equals("check")) { check(); return; }
        var worker = new SkyGroup(zig);
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled() || !bean.isThreadCpuTimeEnabled()) throw new AssertionError();
        boolean longer = Boolean.getBoolean("sky.longRun");
        Random r = new Random(8192);
        for (int scene = 0; scene < 4; scene++) {
            Input[] batch = new Input[16];
            for (int i = 0; i < batch.length; i++) batch[i] = new Input(r, scene, (i - 8) * 256);
            int warmup = longer ? (scene == 1 || scene == 2 ? 512 : 96) : 32;
            for (int rep = -warmup; rep < (longer ? 128 : 32); rep++) {
                long hash = 0, tid = Thread.currentThread().getId();
                long alloc = bean.getThreadAllocatedBytes(tid), cpu = bean.getCurrentThreadCpuTime(), start = System.nanoTime();
                for (Input input : batch) {
                    worker.start(input);
                    for (int j = 15; j >= 0; j--) {
                        worker.section(input, j);
                        var result = worker.result;
                        hash = hash * 31 + result.size + result.bytes[rep & 2047];
                        if (result.size > 0) hash += result.queue[rep & 1] + result.queue[result.size - 1];
                    }
                    if (worker.rejected != 0) throw new AssertionError("fallback in timing run");
                }
                long wall = System.nanoTime() - start, used = bean.getCurrentThreadCpuTime() - cpu;
                long bytes = bean.getThreadAllocatedBytes(tid) - alloc;
                System.out.println("sample " + scene + " " + rep + " " + wall + " " + used + " " + bytes + " " + hash);
            }
        }
    }
}
