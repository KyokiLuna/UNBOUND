import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

final class PackBatch {
    static final int STRIDE = 257;
    static native int packNative(long[] words, int n, boolean dictionary);

    private static void checkNativeBounds() {
        for (boolean dictionary : new boolean[]{false, true}) {
            long[] words = new long[STRIDE + 1];
            Arrays.fill(words, 0x1111111111111111L);
            long[] original = words.clone();
            if (packNative(null, 1, dictionary) >= 0 || packNative(words, 0, dictionary) >= 0
                    || packNative(words, 2, dictionary) >= 0 || packNative(words, -1, dictionary) >= 0
                    || packNative(new long[STRIDE * 257], 257, dictionary) >= 0
                    || !Arrays.equals(words, original)) throw new AssertionError("Invalid section batch accepted");
            int copied = packNative(words, 1, dictionary);
            if ((copied != 0 && copied != 1) || words[0] != 1 || words[STRIDE] != original[STRIDE])
                throw new AssertionError("Bad copy flag, header or sentinel");
        }
    }


    private static long pairs(long x) {
        x = (x | x >>> 2) & 0x0f0f0f0f0f0f0f0fL;
        x = (x | x >>> 4) & 0x00ff00ff00ff00ffL;
        x = (x | x >>> 8) & 0x0000ffff0000ffffL;
        return (x | x >>> 16) & 0xffffffffL;
    }

    private static long bits(long v) {
        long x = pairs(v);
        x = (x | x >>> 1) & 0x33333333;
        x = (x | x >>> 2) & 0x0f0f0f0f;
        x = (x | x >>> 4) & 0x00ff00ff;
        return (x | x >>> 8) & 0xffff;
    }

    static void packJava(long[] data, int n) {
        for (int r = 0; r < n; r++) {
            int base = r * STRIDE + 1;
            long mask = 0;
            for (int j = base; j < base + 256; j++) mask |= data[j];
            if ((mask & 0xeeeeeeeeeeeeeeeeL) == 0) {
                data[base-1] = 1;
                for (int j = 0; j < 64; j++) {
                    int p = base + j * 4;
                    data[base+j] = bits(data[p]) | bits(data[p+1]) << 16 |
                            bits(data[p+2]) << 32 | bits(data[p+3]) << 48;
                }
            } else if ((mask & 0xccccccccccccccccL) == 0) {
                data[base-1] = 2;
                for (int j = 0; j < 128; j++) {
                    int p = base + j * 2;
                    data[base+j] = pairs(data[p]) | pairs(data[p+1]) << 32;
                }
            } else data[base-1] = 4;
        }
    }

    static long pass(LongBuffer in, long[] batch, boolean nativeCode, boolean check, int[] widths, Dictionary dict) {
        // Every section reserves a width word plus at most the 256 original words.
        int size = batch.length / STRIDE;
        long checksum = 0;
        for (int off = 0; off < in.limit(); off += 256 * size) {
            int n = Math.min(size, (in.limit() - off) / 256);
            for (int r = 0; r < n; r++) in.get(off + r * 256, batch, r * STRIDE + 1, 256);
            if (nativeCode) {
                int rc = packNative(batch, n, dict != null);
                if (rc < 0) throw new AssertionError(rc);
                copies += rc;
            } else if (dict != null) dict.pack(batch, n);
            else packJava(batch, n);
            for (int r = 0; r < n; r++) {
                int base = r * STRIDE + 1;
                int b = (int)batch[base - 1];
                if (dict != null) {
                    if (b < 0 || b >= 224) throw new AssertionError(b);
                    if (check) dict.verify(in, off + r * 256, batch, base, b);
                    checksum = Long.rotateLeft(checksum, 1) ^ b;
                    int length = b == 0 ? 256 : 32 + b;
                    for (int j = 0; j < length; j++) checksum = Long.rotateLeft(checksum, 1) ^ batch[base + j];
                    continue;
                }
                if (b != 1 && b != 2 && b != 4) throw new AssertionError(b);
                if (check) {
                    long max = 0;
                    for (int j = 0; j < 4096; j++) {
                        long expected = in.get(off + r * 256 + j / 16) >>> ((j & 15)*4) & 15;
                        long actual = batch[base + j * b / 64] >>> ((j*b) & 63) & ((1 << b) - 1);
                        max = Math.max(max, expected);
                        if (expected != actual) throw new AssertionError("index mismatch at " + off + "/" + r + "/" + j);
                    }
                    if (b != (max < 2 ? 1 : max < 4 ? 2 : 4)) throw new AssertionError("wrong bit width");
                    widths[b]++;
                }
                for (int j = 0; j < b * 64; j++) checksum = Long.rotateLeft(checksum, 1) ^ batch[base + j];
            }
        }
        return checksum;
    }

    static long copies;
    static long read(String file, String key) throws Exception {
        for (String l : Files.readAllLines(Path.of("/proc/self", file)))
            if (l.startsWith(key + ":")) return Long.parseLong(l.split("\\s+")[1]);
        throw new IllegalStateException(key);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !(args[0].equals("java") || args[0].equals("zig")))
            throw new IllegalArgumentException("Usage: PackBatch java|zig palette-file batch-size");
        boolean nativeCode = args[0].equals("zig");
        if (nativeCode) System.load(Path.of("libpack.so").toAbsolutePath().toString());
        if (nativeCode) checkNativeBounds();
        LongBuffer input;
        try (var file = FileChannel.open(Path.of(args[1]))) {
            if (file.size() == 0 || file.size() % 2048 != 0 || file.size() > Integer.MAX_VALUE)
                throw new IllegalArgumentException("Expected whole 2 KiB palette records for a single read-only mapping");
            input = file.map(FileChannel.MapMode.READ_ONLY, 0, file.size()).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer();
        }
        int size = Integer.parseInt(args[2]);
        if (size < 1 || size > 256) throw new IllegalArgumentException("Batch size must be 1 to 256");
        long[] scratch = new long[size * STRIDE];
        int[] widths = new int[5];
        Dictionary dict = Boolean.getBoolean("pack.dictionary") ? new Dictionary() : null;
        long expected = pass(input, scratch, nativeCode, true, widths, dict);
        for (int k = 0; k < 16; k++) {
            if (pass(input, scratch, nativeCode, false, widths, dict) != expected) throw new AssertionError();
        }
        // Measure only warmed passes. The native path includes all JNI calls and staging.
        long[] times = new long[64], rss = new long[64];
        var cpu = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long io = read("io", "read_bytes") + read("io", "write_bytes");
        long startCpu = cpu.getProcessCpuTime();
        for (int k = 0; k < times.length; k++) {
            long start = System.nanoTime();
            if (pass(input, scratch, nativeCode, false, widths, dict) != expected) throw new AssertionError();
            times[k] = System.nanoTime() - start;
            rss[k] = read("status","VmRSS");
        }
        long used = cpu.getProcessCpuTime() - startCpu;
        io = read("io", "read_bytes") + read("io", "write_bytes") - io;
        Arrays.sort(times);
        Arrays.sort(rss);
        String details = dict == null ? "widths=" + Arrays.toString(widths) : "payload=" + dict.payload + " raw=" + dict.raw;
        System.out.printf(Locale.ROOT,"%s batch=%d sections=%d %s sum=%x medianMs=%.3f p95Ms=%.3f cpuMs=%.2f rssKiB=%d ioBytes=%d copies=%d%n",
                args[0], size, input.limit() / 256, details, expected,
                (times[31] + times[32]) / 2e6, times[60] / 1e6, used / 1e6, rss[60], io, copies);
    }
}
