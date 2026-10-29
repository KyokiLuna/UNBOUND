package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * P1.7. The golden file is produced by scripts/golden_codec.py, an independent Python implementation
 * of the spec, so Java and Python must agree byte for byte. Hand-computed vectors below pin the layout.
 */
class LogicalCodecGoldenTest {
    private static final HexFormat HEX = HexFormat.of();
    private static final BigInteger I63 = BigInteger.ONE.shiftLeft(63);

    private static List<String> golden() throws IOException {
        try (var in = LogicalCodecGoldenTest.class.getResourceAsStream("/golden/logical-codec-v1.txt")) {
            assertNotNull(in, "golden file missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.startsWith("#") && !l.isBlank()).toList();
        }
    }

    private static byte[] hex(String s) { return s.equals("-") ? new byte[0] : HEX.parseHex(s); }

    private static BigDecimal fraction(String spec) {
        String[] p = spec.split("/");
        return p[0].equals("0") ? BigDecimal.ZERO : new BigDecimal(new BigInteger(p[0]), Integer.parseInt(p[1]));
    }

    @Test void handComputedVectorsPinTheLayout() {
        // (1, -1, 0): header 0x11 0x00, x=0x01, y=0xff, z empty.
        assertArrayEquals(HEX.parseHex("110001ff"), LogicalCodec.encodeCoordinates(BigInteger.ONE, BigInteger.ONE.negate(), BigInteger.ZERO));
        assertArrayEquals(HEX.parseHex("0000"), LogicalCodec.encodeCoordinates(BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO));
        // 128 needs a sign byte: 0x00 0x80. -128 is the single byte 0x80.
        assertArrayEquals(HEX.parseHex("2100" + "0080" + "80"), LogicalCodec.encodeCoordinates(BigInteger.valueOf(128), BigInteger.valueOf(-128), BigInteger.ZERO));
        // Axis block 5 + 0.5: len 1, 0x05, scale 1, mag len 1, 0x05.
        assertArrayEquals(HEX.parseHex("0105" + "01" + "01" + "05"), LogicalCodec.encodeAxis(LogicalAxis.ofBlock(BigInteger.valueOf(5), new BigDecimal("0.5"))));
        // Zero fraction: block 0, scale 0.
        assertArrayEquals(HEX.parseHex("0000"), LogicalCodec.encodeAxis(LogicalAxis.ofBlock(BigInteger.ZERO, BigDecimal.ZERO)));
        // Escape: x has 16 bytes (2^120), nibble 15, then varint 16, then data.
        var big = BigInteger.ONE.shiftLeft(120);
        byte[] enc = LogicalCodec.encodeCoordinates(big, BigInteger.ZERO, BigInteger.ZERO);
        assertEquals(0xF0, enc[0] & 0xFF); assertEquals(0x00, enc[1]); assertEquals(16, enc[2]);
        assertEquals(2 + 1 + 16, enc.length);
    }

    @Test void javaEncodesAndDecodesEveryGoldenVectorExactly() throws IOException {
        int checked = 0;
        for (String line : golden()) {
            if (line.startsWith("reject-")) continue;
            String[] t = line.split(" ");
            switch (t[0]) {
                case "coords" -> {
                    var v = new BigInteger[]{new BigInteger(t[1]), new BigInteger(t[2]), new BigInteger(t[3])};
                    byte[] expected = hex(t[4]);
                    assertArrayEquals(expected, LogicalCodec.encodeCoordinates(v[0], v[1], v[2]), line);
                    assertArrayEquals(v, LogicalCodec.decodeCoordinates(expected), line);
                }
                case "axis" -> {
                    var axis = LogicalAxis.ofBlock(new BigInteger(t[1]), fraction(t[2]));
                    byte[] expected = hex(t[3]);
                    assertArrayEquals(expected, LogicalCodec.encodeAxis(axis), line);
                    assertEquals(axis, LogicalCodec.decodeAxis(expected), line);
                }
                case "vaxis" -> {
                    var axis = LogicalVerticalAxis.ofBlock(new BigInteger(t[1]), fraction(t[2]));
                    byte[] expected = hex(t[3]);
                    assertArrayEquals(expected, LogicalCodec.encodeVerticalAxis(axis), line);
                    assertEquals(axis, LogicalCodec.decodeVerticalAxis(expected), line);
                }
                case "key" -> {
                    var key = new LogicalBlockKey(new SpaceId(t[1]), new BigInteger(t[2]), Integer.parseInt(t[3]), new BigInteger(t[4]));
                    byte[] expected = hex(t[5]);
                    assertArrayEquals(expected, LogicalCodec.encodeBlockKey(key), line);
                    assertEquals(key, LogicalCodec.decodeBlockKey(expected), line);
                }
                default -> fail("unknown golden record: " + line);
            }
            checked++;
        }
        assertTrue(checked >= 150, "golden file unexpectedly small: " + checked);
    }

    @Test void everyRejectVectorIsRefused() throws IOException {
        int rejected = 0;
        for (String line : golden()) {
            if (!line.startsWith("reject-")) continue;
            String[] t = line.split(" ");
            byte[] bytes = hex(t[1]);
            switch (t[0]) {
                case "reject-coords" -> assertThrows(IllegalArgumentException.class, () -> LogicalCodec.decodeCoordinates(bytes), line);
                case "reject-axis" -> {
                    assertThrows(IllegalArgumentException.class, () -> LogicalCodec.decodeAxis(bytes), line);
                    assertThrows(IllegalArgumentException.class, () -> LogicalCodec.decodeVerticalAxis(bytes), line);
                }
                default -> fail("unknown reject record: " + line);
            }
            rejected++;
        }
        assertTrue(rejected >= 15, "too few reject vectors: " + rejected);
    }

    @Test void positionAtOrBelow64BitMagnitudeFitsTheSizeBudget() {
        // DECISIONS.md D12: three signed 64-bit coordinates plus length information cannot fit in 24 bytes.
        // The budget is header (2) + 3 * 8 = 26 bytes for every value in [-2^63, 2^63).
        var random = new Random(0x434f444543L);
        int worst = 0;
        BigInteger[] extremes = {I63.negate(), I63.subtract(BigInteger.ONE), BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE.negate()};
        for (var x : extremes) for (var y : extremes) for (var z : extremes) {
            worst = Math.max(worst, LogicalCodec.encodeCoordinates(x, y, z).length);
        }
        for (int i = 0; i < 100_000; i++) {
            var x = new BigInteger(64, random).subtract(I63);
            var y = new BigInteger(64, random).subtract(I63);
            var z = new BigInteger(64, random).subtract(I63);
            int size = LogicalCodec.encodeCoordinates(x, y, z).length;
            worst = Math.max(worst, size);
        }
        assertEquals(26, worst, "worst case at the 64-bit boundary is exactly header + 3 * 8");
        // A realistic far-lands position (|v| < 2^40) is much smaller.
        assertTrue(LogicalCodec.encodeCoordinates(BigInteger.valueOf(1L << 39), BigInteger.valueOf(-64), BigInteger.valueOf(-(1L << 39))).length <= 14);
    }

    @Test void seededRandomRoundTripsAndMutatedBytesNeverDecodeToADifferentValue() {
        var random = new Random(0x524f554e44L);
        for (int i = 0; i < 20_000; i++) {
            int bits = random.nextInt(400);
            var x = new BigInteger(bits, random).multiply(random.nextBoolean() ? BigInteger.ONE : BigInteger.ONE.negate());
            var y = new BigInteger(random.nextInt(70), random);
            var z = new BigInteger(random.nextInt(400), random).negate();
            byte[] enc = LogicalCodec.encodeCoordinates(x, y, z);
            assertArrayEquals(new BigInteger[]{x, y, z}, LogicalCodec.decodeCoordinates(enc));
            // Any single-byte mutation must either be refused or decode to a value whose canonical bytes are the mutated bytes.
            byte[] mutated = enc.clone();
            mutated[random.nextInt(mutated.length)] ^= (byte) (1 << random.nextInt(8));
            try {
                var decoded = LogicalCodec.decodeCoordinates(mutated);
                assertArrayEquals(mutated, LogicalCodec.encodeCoordinates(decoded[0], decoded[1], decoded[2]));
            } catch (IllegalArgumentException expected) {
                // refused: fine
            }
            var axis = LogicalAxis.ofBlock(x, new BigDecimal(random.nextDouble()));
            assertEquals(axis, LogicalCodec.decodeAxis(LogicalCodec.encodeAxis(axis)));
            var vertical = LogicalVerticalAxis.ofBlock(z, new BigDecimal(random.nextDouble()));
            assertEquals(vertical, LogicalCodec.decodeVerticalAxis(LogicalCodec.encodeVerticalAxis(vertical)));
        }
    }

    @Test void blockKeyRejectsBadSpaceAndOversizedYAndNulls() {
        var key = new LogicalBlockKey(new SpaceId("minecraft:overworld"), BigInteger.ONE, 64, BigInteger.TWO);
        byte[] ok = LogicalCodec.encodeBlockKey(key);
        assertEquals(key, LogicalCodec.decodeBlockKey(ok));
        byte[] trailing = java.util.Arrays.copyOf(ok, ok.length + 1);
        assertThrows(IllegalArgumentException.class, () -> LogicalCodec.decodeBlockKey(trailing));
        byte[] badSpace = ok.clone(); badSpace[1] = 'M'; // uppercase is not a valid namespace
        assertThrows(IllegalArgumentException.class, () -> LogicalCodec.decodeBlockKey(badSpace));
        byte[] hugeY = new byte[0];
        var space = "minecraft:overworld".getBytes(StandardCharsets.UTF_8);
        var out = new java.io.ByteArrayOutputStream();
        out.write(space.length); out.writeBytes(space);
        out.writeBytes(LogicalCodec.encodeCoordinates(BigInteger.ZERO, BigInteger.ONE.shiftLeft(40), BigInteger.ZERO));
        assertThrows(IllegalArgumentException.class, () -> LogicalCodec.decodeBlockKey(out.toByteArray()));
        assertThrows(NullPointerException.class, () -> LogicalCodec.encodeAxis(null));
        assertThrows(NullPointerException.class, () -> LogicalCodec.decodeCoordinates(null));
    }
}
