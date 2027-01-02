import dev.kyoki.unbound.worldgen.GenerationLightQueue;
import dev.kyoki.unbound.worldgen.SkySpanQueue;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import java.lang.management.ManagementFactory;

/** Disposable D155 consumer for the D150 Zig spans. Never expose the encoded queue to Minecraft. */
public final class SkyQueue {
    private final LongArrayFIFOQueue queue;
    private final ByteBuffer grid = SkyGroup.buffer(SkyGroup.SIZE);
    private final java.nio.IntBuffer words = grid.asIntBuffer();
    private final byte[] light = new byte[SkyGroup.LIGHT];
    private final SkySpanQueue spans;
    private long position, flags;
    private int copies;
    SkyQueue(boolean compact) {
        var fifo = (GenerationLightQueue)GenerationLightQueue.install(new LongArrayFIFOQueue());
        spans = compact ? new SkySpanQueue(fifo) : null;
        queue = compact ? spans : fifo;
    }

    private static long block(int x, int y, int z) {
        return ((long)x & 0x3ffffff) << 38 | ((long)z & 0x3ffffff) << 12 | (y & 4095);
    }

    private void raw(long pos, long value) {
        queue.enqueue(pos);
        queue.enqueue(value);
    }

    private void offer(int x, int y, int z, int count) {
        if (spans != null && count >= 2) {
            spans.spans(block(x, y, z), grid, SkyGroup.GRID, count);
            return;
        }
        for (int i = 0; i < count; i++) {
            int value = words.get(SkyGroup.GRID / 4 + i);
            int top = value >>> 8 & 15;
            for (int h = top; h >= top - (value >>> 24); h--) {
                raw(block(x + (value & 15), y + h, z + (value >>> 4 & 15)), value >>> 12 & 1023);
            }
        }
    }

    private boolean rawNext() {
        if (queue.isEmpty()) return false;
        position = queue.dequeueLong();
        flags = queue.dequeueLong();
        return true;
    }

    private int push(SkyGroup.Input input, int x, int z) {
        words.put(0, input.grid());
        raw(block(x, input.base(), z), 4095);
        for (int i = 15; i >= 0; i--) {
            int y = input.base() + 16 * i;
            System.arraycopy(input.previous()[i], 0, light, 0, light.length);
            int status = SkyGroup.borrow(grid, light, y, input.base());
            SkyGroup.require(status >= 0 && status >>> 16 <= 1 && (status & 65535) <= SkyGroup.LIMIT, "bad borrow");
            copies += status >>> 16;
            offer(x, y, z, status & 65535);
            raw(block(x + 15, y, z + 2), i);
        }
        return spans == null ? queue.size() : spans.storedWords();
    }

    private static void reject(SkySpanQueue fifo, ByteBuffer buffer, long base, int offset, int count) {
        try {
            fifo.spans(base, buffer, offset, count);
            throw new AssertionError("invalid span header accepted");
        } catch (IllegalArgumentException expected) {
            SkyGroup.require(fifo.isEmpty() && fifo.storedWords() == 0, "rejection left work");
        }
    }

    private static void transitions() {
        var worker = new SkyQueue(true);
        var fifo = worker.spans;
        var input = SkyGroup.buffer(16);
        reject(fifo, input, 1, 0, 2);
        reject(fifo, input, 0, -1, 2);
        reject(fifo, input, 0, 12, 2);
        reject(fifo, input, 0, 0, 1);
        reject(fifo, SkyGroup.buffer((SkyGroup.LIMIT + 1) * 4), 0, 0, SkyGroup.LIMIT + 1);
        reject(fifo, input.order(ByteOrder.BIG_ENDIAN), 0, 0, 2);
        // An ordinary prefix and three spans of lengths 16, 3 and 1.
        input.order(ByteOrder.LITTLE_ENDIAN).putInt(0, 0x0f04ff00).putInt(4, 0x0208f200).putInt(8, 0x0010f300);
        for (int stop = 0; stop <= 42; stop++) {
            worker.raw(-7, 2048);
            fifo.spans(block(-16, -16, 16), input, 0, 3);
            for (int j = 0; j < stop; j++) {
                SkyGroup.require(fifo.size() == 42 - j, "wrong unread count");
                long result = fifo.dequeueLong();
                if (j == 0) SkyGroup.require(result == -7, "lost queued prefix");
                if (j == 41) SkyGroup.require(result == 271, "lost last flag");
            }
            if (stop < 42) fifo.clear();
            SkyGroup.require(fifo.isEmpty() && fifo.storedWords() == 0, "unfinished clear or drain");
            worker.raw(-17, 0);
            SkyGroup.require(worker.rawNext() && worker.position == -17 && worker.flags == 0
                    && !worker.rawNext(), "stale span after reuse");
        }
        System.out.println("rejected=6 clearOrDrain=43");
    }

    private static void check() {
        transitions();
        var a = new SkyQueue(false);
        var b = new SkyQueue(true);
        var random = new Random(8192);
        long events = 0, full = 0, packed = 0;
        for (int n = 0; n < 256; n++) {
            var in = SkyGroup.Input.create(random, n % 7, (n % 16 - 8) * 256);
            int x = (n - 129) * 16, z = (105 - n) * 16;
            int expanded = a.push(in, x, z);
            int encoded = b.push(in, x, z);
            full += expanded;
            packed += encoded;
            SkyGroup.require(encoded <= expanded, "larger queue");
            for (int i = 0; i < b.words.capacity(); i++) b.words.put(i, -1);
            int seen = 0;
            while (a.rawNext()) {
                SkyGroup.require(a.queue.size() + 2 == b.queue.size(), "queue length");
                SkyGroup.require(b.rawNext() && a.position == b.position && a.flags == b.flags, "FIFO mismatch");
                if (seen++ % 257 == 1) {
                    a.raw(~a.position, 2048);
                    b.raw(~b.position, 2048);
                }
            }
            SkyGroup.require(!b.rawNext() && b.spans.storedWords() == 0, "extra work");
            events += expanded / 2 - 17;
        }
        System.out.println("events=" + events + " expandedWords=" + full + " retainedWords=" + packed);
        SkyGroup.require(events == 3239663 && packed * 2 < full, "expected exact events with half the queued words");
    }

    private volatile long sink;

    private long cycle(SkyGroup.Input[] input) {
        long hash = 0;
        for (var group : input) {
            push(group, -32, 48);
            while (rawNext()) hash = hash * 31 + (position ^ flags);
        }
        return hash;
    }

    private void measure() {
        var bean = (com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().getId();
        Random random = new Random(8192);
        for (int scene : new int[]{0, 3, 7, 2}) {
            var input = new SkyGroup.Input[scene == 7 || scene == 2 ? 64 : 8];
            for (int i = 0; i < input.length; i++) input[i] = SkyGroup.Input.create(random, scene, (i % 8 - 4) * 256);
            long[][] rows = new long[128][5];
            for (int i = -128; i < rows.length; i++) {
                int old = copies;
                long allocated = bean.getThreadAllocatedBytes(id);
                long cpu = bean.getCurrentThreadCpuTime();
                long start = System.nanoTime();
                sink = cycle(input);
                long elapsed = System.nanoTime() - start;
                cpu = bean.getCurrentThreadCpuTime() - cpu;
                allocated = bean.getThreadAllocatedBytes(id) - allocated;
                if (i < 0) continue;
                rows[i][0] = elapsed;
                rows[i][1] = cpu;
                rows[i][2] = allocated;
                rows[i][3] = copies - old;
                rows[i][4] = sink;
            }
            for (int i = 0; i < rows.length; i++) {
                long[] row = rows[i];
                System.out.println((spans != null) + " " + scene + " " + i + " " + row[0] + " " + row[1] + " "
                        + row[2] + " " + row[3] + " " + row[4]);
            }
        }
    }

    public static void main(String[] args) {
        System.load(args[0]);
        SkyGroup.require(java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN, "Linux x86-64 only");
        if (args.length == 1) check();
        else new SkyQueue(Boolean.parseBoolean(args[1])).measure();
    }
}
