// Diagnostic only. Reference follows the mixed section branch in SkyIslandLight.propagate.
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Random;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.ChunkLightProvider;

public final class SkyBatch {
    static final int LIGHT = 1280 * 4, EVENTS = LIGHT + 2048, CAPACITY = EVENTS + 4096 * 4;
    static final class Section {
        final int[] own = new int[256], adjacent = new int[1024];
        final byte[] previous = new byte[2048];
        final int bottom, group;
        int lowestSource = Integer.MAX_VALUE;
        Section(int bottom, int group) {
            this.bottom = bottom;
            this.group = group;
        }
        Section(Random r, int scene, int base) {
            bottom = base;
            group = base < 0 && r.nextBoolean() ? Integer.MIN_VALUE + 1 : base - Math.floorMod(base - 320, 256);
            r.nextBytes(previous);
            for (int i = 0; i < 256; i++) {
                own[i] = switch (scene) {
                    case 0 -> base + r.nextInt(32) - 8;
                    case 1 -> i == 0 ? base + 15 : base - 1;
                    case 2 -> base + 16;
                    case 3 -> Integer.MIN_VALUE;
                    case 5 -> i == 255 ? base + 15 : base + 16;
                    default -> r.nextInt();
                };
                lowestSource = Math.min(lowestSource, own[i]);
            }
            for (int i = 0; i < 256; i++) {
                int a = i * 4;
                adjacent[a] = i < 16 ? base : own[i - 16];
                adjacent[a+1] = i >= 240 ? base + 16 : own[i + 16];
                adjacent[a+2] = i % 16 == 0 ? base - 1 : own[i - 1];
                adjacent[a+3] = i % 16 == 15 ? base + 1 : own[i + 1];
            }
            if (scene == 3) Arrays.fill(adjacent, Integer.MAX_VALUE);
            if (scene == 4) for (int i = 0; i < adjacent.length; i++) adjacent[i] = r.nextInt();
        }
    }

    final byte[] bytes = new byte[2048];
    final ChunkNibbleArray output = new ChunkNibbleArray(bytes);
    final long[] queue = new long[8192];
    int size;
    final ByteBuffer scratch;
    final IntBuffer words;
    SkyBatch(boolean zig) {
        scratch = zig ? ByteBuffer.allocateDirect(CAPACITY).order(ByteOrder.nativeOrder()) : null;
        words = zig ? scratch.asIntBuffer() : null;
    }

    private static native int scan(ByteBuffer batch, int bottom, int group);

    void append(int x, int y, int z, boolean down, boolean north, boolean south, boolean west, boolean east) {
        queue[size++] = BlockPos.asLong(-640 + x, y, 144 + z);
        queue[size++] = ChunkLightProvider.class_8531.method_51578(down, north, south, west, east);
    }

    void reference(Section s) {
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int cell = z * 16 + x, a = cell * 4, source = s.own[cell];
            for (int y = s.bottom + 15; y >= Math.max(s.bottom, source); y--) {
                output.set(x, y & 15, z, 15);
                boolean down = y == source && y > s.group;
                boolean n = y < s.adjacent[a], south = y < s.adjacent[a+1];
                boolean w = y < s.adjacent[a+2], e = y < s.adjacent[a+3];
                if (down || n || south || w || e) append(x, y, z, down, n, south, w, e);
            }
        }
    }

    void stage(Section s) {
        words.put(0, s.own).put(256, s.adjacent);
        scratch.put(LIGHT, bytes);
    }

    void run(Section s, boolean zig) {
        size = 0;
        System.arraycopy(s.previous, 0, bytes, 0, bytes.length);
        if (!zig) { reference(s); return; }
        if (s.lowestSource > s.bottom + 15) return;
        stage(s);
        int n = scan(scratch, s.bottom, s.group);
        if (n == -1) { reference(s); return; }
        if (n < 0 || n > 4096) throw new AssertionError("invalid native count " + n);
        scratch.get(LIGHT, bytes);
        for (int i = 0; i < n; i++) {
            int v = words.get(EVENTS / 4 + i);
            queue[size++] = BlockPos.asLong(-640 + (v & 15), s.bottom + (v >>> 8 & 15), 144 + (v >>> 4 & 15));
            queue[size++] = v >>> 12;
        }
    }

    // A correct return value can still hide a write into a caller-owned input or unused slot.
    static void checkWrites(int bottom, int events) {
        int guard = 16;
        ByteBuffer owner = ByteBuffer.allocateDirect(CAPACITY + 2 * guard);
        byte[] before = new byte[owner.capacity()];
        new Random(123).nextBytes(before);
        owner.put(0, before);
        ByteBuffer batch = owner.slice(guard, CAPACITY).order(ByteOrder.nativeOrder());
        // All neighbors are dark. Admit exactly the requested number of source cells at Y 0..15.
        for (int cell = 0; cell < 256; cell++) {
            int sources = Math.min(16, Math.max(0, events - cell * 16));
            batch.putInt(cell * 4, 16 - sources);
        }
        for (int i = 256 * 4; i < LIGHT; i += 4) batch.putInt(i, 16);
        owner.get(0, before);
        int n = scan(batch, bottom, -1);
        if (n != events) throw new AssertionError("expected " + events + " events, got " + n);
        for (int i = 0; i < before.length; i++) {
            int offset = i - guard;
            if (n >= 0 && offset >= LIGHT && offset < EVENTS + 4 * n) continue;
            if (owner.get(i) != before[i]) throw new AssertionError("unexpected write at " + offset);
        }
    }

    static void check() {
        for (int n : new int[]{0, 1, 17, 4095, 4096}) checkWrites(0, n);
        for (int bottom : new int[]{-2064, 1, 2048}) checkWrites(bottom, -1);
        var control = new SkyBatch(false);
        var test = new SkyBatch(true);
        Section blocked = new Section(new Random(123), 2, -192);
        byte[] untouched = new byte[CAPACITY];
        Arrays.fill(untouched, (byte)0x55);
        test.scratch.put(0, untouched);
        test.run(blocked, true);
        if (test.size != 0 || !Arrays.equals(blocked.previous, test.bytes)
                || !test.scratch.equals(ByteBuffer.wrap(untouched)))
            throw new AssertionError("blocked section touched native scratch");
        for (ByteBuffer rejected : new ByteBuffer[]{null, ByteBuffer.allocate(CAPACITY),
                ByteBuffer.allocateDirect(CAPACITY - 1), ByteBuffer.allocateDirect(CAPACITY + 1).position(1).slice()}) {
            if (scan(rejected, 0, 0) != -1) throw new AssertionError("accepted invalid buffer");
        }
        Random r = new Random(122);
        // Vary all five faces on the top cell. A source at group bottom cannot emit down.
        Section single = new Section(new Random(123), 0, 320);
        for (int bits = 0; bits < 32; bits++) {
            Arrays.fill(single.own, 336);
            single.own[0] = (bits & 1) != 0 ? 335 : 320;
            single.lowestSource = single.own[0];
            Arrays.fill(single.adjacent, 320);
            for (int dir = 0; dir < 4; dir++)
                if ((bits & (2 << dir)) != 0) single.adjacent[dir] = 336;
            control.run(single, false);
            test.run(single, true);
            if (!Arrays.equals(control.bytes, test.bytes) || control.size != test.size
                    || !Arrays.equals(control.queue, 0, control.size, test.queue, 0, test.size))
                throw new AssertionError("section mask " + bits);
        }
        Section last = new Section(new Random(123), 5, -192);
        control.run(last, false);
        test.run(last, true);
        if (test.size != 2 || control.size != test.size || !Arrays.equals(control.bytes, test.bytes)
                || !Arrays.equals(control.queue, 0, control.size, test.queue, 0, test.size))
            throw new AssertionError("last direct source");
        long events = 0;
        for (int i = 0; i < 4096; i++) {
            int scene = i % 5;
            Section s = new Section(r, scene, (i % 256 - 128) * 16);
            control.run(s, false);
            test.run(s, true);
            // Exercise the raw kernel even when the caller skipped this section.
            if (s.lowestSource > s.bottom + 15) test.stage(s);
            if (scan(test.scratch, s.bottom, s.group) != control.size / 2) throw new AssertionError("unexpected fallback " + i);
            if (scene == 3 && control.size != 8192) throw new AssertionError("capacity control");
            if (!Arrays.equals(control.bytes, test.bytes) || control.size != test.size
                    || !Arrays.equals(control.queue, 0, control.size, test.queue, 0, test.size))
                throw new AssertionError("section " + i);
            events += control.size / 2;
        }
        Section outside = new Section(r, 0, 2048);
        control.run(outside, false);
        test.run(outside, true);
        if (scan(test.scratch, 2048, 0) != -1 || !Arrays.equals(control.bytes, test.bytes)
                || control.size != test.size || !Arrays.equals(control.queue, 0, control.size, test.queue, 0, test.size))
            throw new AssertionError("physical fallback");
        System.out.println("exact sections=4096 events=" + events + " plus fallback");
    }

    public static void main(String[] args) {
        if (!args[0].equals("java")) System.load(args[1]);
        if (args[0].equals("check")) { check(); return; }
        boolean zig = args[0].equals("zig");
        var worker = new SkyBatch(zig);
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        if (!bean.isThreadAllocatedMemoryEnabled() || !bean.isThreadCpuTimeEnabled()) throw new AssertionError();
        Random r = new Random(122);
        for (int scene = 0; scene < 4; scene++) {
            Section[] batch = new Section[256];
            for (int i = 0; i < batch.length; i++) batch[i] = new Section(r, scene, (i - 128) * 16);
            for (int rep = -32; rep < 32; rep++) {
                long hash = 0, tid = Thread.currentThread().getId();
                long alloc = bean.getThreadAllocatedBytes(tid), cpu = bean.getCurrentThreadCpuTime(), start = System.nanoTime();
                for (Section s : batch) {
                    worker.run(s, zig);
                    hash = hash * 31 + worker.size + worker.bytes[rep & 2047];
                    if (worker.size > 0) hash += worker.queue[rep & 1] + worker.queue[worker.size - 1];
                }
                long wall = System.nanoTime() - start, used = bean.getCurrentThreadCpuTime() - cpu;
                long bytes = bean.getThreadAllocatedBytes(tid) - alloc;
                System.out.println("sample " + scene + " " + rep + " " + wall + " " + used + " " + bytes + " " + hash);
            }
        }
    }
}
