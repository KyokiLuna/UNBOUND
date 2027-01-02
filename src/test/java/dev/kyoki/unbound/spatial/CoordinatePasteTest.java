package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.math.BigInteger;
import java.util.Base64;
import java.util.Random;
import java.util.zip.CRC32C;
import org.junit.jupiter.api.Test;

class CoordinatePasteTest {
    private final GameplayPosition base = CoordinateText.parse(new SpaceId("test:base"), "-0.125", "80.75", "1/3");

    @Test void megabyteClipboardRoundTripUsesBoundedVerificationScratch() {
        var point = CoordinateText.parse(base.space(), "-TREE(3)/8-1", "-13/3", "4." + "12".repeat(35000));
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        for (int pass = 0; pass < 3; pass++) {
            long before = bean.getCurrentThreadAllocatedBytes(), start = System.nanoTime();
            String command = CoordinateText.command(point);
            long middle = bean.getCurrentThreadAllocatedBytes();
            var pasted = CoordinateText.paste(command, base, -1);
            long elapsed = System.nanoTime() - start;
            long after = bean.getCurrentThreadAllocatedBytes();
            System.out.println("UNBOUND_LARGE_COPY chars=" + command.length() + " write=" + (middle - before)
                    + " paste=" + (after - middle) + " nanos=" + elapsed);
            assertTrue(command.length() > 1024 * 1024);
            assertEquals(point, pasted);
            if (pass == 2) {
                assertTrue(after - before < 32L * 1024 * 1024, "allocated " + (after - before));
                assertTrue(after - middle < 14_000_000L, "paste allocated " + (after - middle));
                assertTrue(middle - before < 8L * 1024 * 1024, "writer allocated " + (middle - before));
            }
        }
    }

    @Test void largeSelectionsMatchIndependentBytesWithoutIntermediateCommandCopies() throws Exception {
        var point = CoordinateText.parse(base.space(), "-0.125", "80.75", "4." + "12".repeat(35_000));
        var payload = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(payload)) {
            ExactInteger.of(4).writeTo(out);
            point.z().fraction().writeTo(out);
        }
        String axis = "\"" + envelope(payload.toByteArray()) + "\"";
        String args = "\"-0.125\" \"80.75\" " + axis;
        String action = "setblock ~ ~ ~ minecraft:stone";
        String[] expected = {axis, "/execute in test:base run unbound tp " + args,
                "/execute in test:base run unbound inspect " + args + " \"" + action + "\""};
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long[] allocated = new long[3];
        for (int pass = 0; pass < 3; pass++) for (int kind = 0; kind < 3; kind++) {
            long start = bean.getCurrentThreadAllocatedBytes();
            String text = switch (kind) {
                case 0 -> CoordinateText.quotedAxis(point, 2);
                case 1 -> CoordinateText.command(point);
                default -> CoordinateText.inspect(point, action);
            };
            allocated[kind] = bean.getCurrentThreadAllocatedBytes() - start;
            assertEquals(expected[kind], text);
            if (pass == 2) {
                assertEquals(point, CoordinateText.paste(text, base, 2));
                var clipped = text.substring(0, text.length() - 1);
                assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(clipped, base, 2));
            }
        }
        System.out.println("UNBOUND_COPY_WRITERS axis/tp/inspect " + java.util.Arrays.toString(allocated));
        for (long bytes : allocated) assertTrue(bytes < 5L * 1024 * 1024, "writer allocated " + bytes);
    }

    @Test void literalCopyMatchesSignedDecimalAtBothFormattingLimits() {
        var limit = BigInteger.ONE.shiftLeft(192);
        var random = new Random(147);
        for (BigInteger floor : new BigInteger[]{limit.negate(), limit.negate().add(BigInteger.ONE),
                BigInteger.ONE.negate(), BigInteger.ZERO, limit.subtract(BigInteger.ONE), limit}) {
            for (int scale = 0; scale <= 65; scale++) {
                String tail = scale == 0 ? "" : "." + "0".repeat(scale / 2)
                        + Integer.toString(1 + random.nextInt(9)).repeat(scale - scale / 2);
                var residual = ExactDecimal.parse("0" + tail);
                var point = new GameplayPosition(base.space(), LogicalAxis.ofBlock(floor, residual), base.y(), base.z());
                String axis = CoordinateText.axis(point, 0);
                if (floor.abs().bitLength() <= 192 && scale <= 64) {
                    String expected = new java.math.BigDecimal(floor).add(new java.math.BigDecimal("0" + tail)).toPlainString();
                    assertEquals(expected, axis);
                } else assertTrue(axis.startsWith("ub1_"));
                assertEquals(point, CoordinateText.paste(CoordinateText.command(point), base, -1));
            }
        }
        var player = CoordinateText.parse(base.space(), "-0.125", "80.75", "1234.5");
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        for (int pass = 0; pass < 3; pass++) {
            long start = bean.getCurrentThreadAllocatedBytes();
            String command = CoordinateText.command(player);
            long bytes = bean.getCurrentThreadAllocatedBytes() - start;
            assertEquals("/execute in test:base run unbound tp \"-0.125\" \"80.75\" \"1234.5\"", command);
            if (pass == 2) assertTrue(bytes < 8192, "ordinary writer allocated " + bytes);
        }
    }

    @Test void signedCompactCommandsMatchIndependentEnvelopesAtBufferEdges() throws Exception {
        var fraction = ExactDecimal.parse("1e-2147483649");
        var tails = new java.util.HashSet<Integer>();
        var random = new Random(20270101);
        for (int size : new int[]{32, 64, 128, 512, 4096}) {
            for (int delta = -2; delta <= 2; delta++) for (int sign : new int[]{-1, 1}) {
                int bits = 8 * (size + delta);
                var magnitude = new BigInteger(bits, random).setBit(bits - 1);
                var block = ExactInteger.of(sign > 0 ? magnitude : magnitude.negate());
                var bytes = new ByteArrayOutputStream();
                try (var out = new DataOutputStream(bytes)) {
                    block.writeTo(out);
                    fraction.writeTo(out);
                }
                tails.add((bytes.size() + Integer.BYTES) % 3);
                String axis = "\"" + envelope(bytes.toByteArray()) + "\"";
                var horizontal = LogicalAxis.ofBlock(block, fraction);
                var point = new GameplayPosition(base.space(), horizontal,
                        LogicalVerticalAxis.ofBlock(block, fraction), horizontal);
                String args = axis + " " + axis + " " + axis;
                assertEquals(axis, CoordinateText.quotedAxis(point, 0));
                assertEquals("/execute in test:base run unbound tp " + args, CoordinateText.command(point));
                String action = "setblock ~ ~ ~ minecraft:stone";
                String inspection = CoordinateText.inspect(point, action);
                assertEquals("/execute in test:base run unbound inspect " + args + " \"" + action + "\"", inspection);
                assertEquals(point, CoordinateText.paste(inspection, base, -1));
                assertEquals(point, CoordinateText.paste(CoordinateText.command(point), base, -1));
            }
        }
        assertEquals(java.util.Set.of(0, 1, 2), tails);
    }

    @Test void embeddedCompactRangesRejectNonAsciiWithIdenticalLowBytes() {
        var point = CoordinateText.parse(base.space(), "-13/3", "1e-200", "2^65538-1");
        for (int axis = 0; axis < 3; axis++) {
            var token = CoordinateText.axis(point, axis);
            assertTrue(token.startsWith("ub1_"));
            for (int i : new int[]{4, token.length() / 2, token.length() - 1}) {
                String alias = token.substring(0, i) + (char)(token.charAt(i) + 256) + token.substring(i + 1);
                rejectCompact(alias);
                String quoted = "\"" + alias + "\"";
                int selected = axis;
                assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(quoted, base, selected));
                assertThrows(IllegalArgumentException.class, () -> CoordinateText.parse(base.space(), quoted, "0", "0"));
                for (String command : new String[]{CoordinateText.command(point),
                        CoordinateText.inspect(point, "setblock ~ ~ ~ minecraft:stone")}) {
                    String changed = command.replace(token, alias);
                    assertNotEquals(command, changed);
                    assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(changed, base, -1));
                }
            }
        }
    }

    @Test void onlyUnpaddedCanonicalTailBitsAreAllowed() {
        String symbols = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        var seen = new java.util.HashSet<Integer>();
        for (int bytes = 32; bytes <= 34; bytes++) {
            var n = BigInteger.ONE.shiftLeft(8 * bytes);
            String token = CoordinateText.axis(GameplayPosition.blocks(base.space(), n, n, n), 0);
            var raw = Base64.getUrlDecoder().decode(token.substring(4));
            assertEquals(ExactInteger.of(n), CoordinateText.paste(token, base, 0).x().absoluteBlock());
            seen.add(raw.length % 3);
            if (raw.length % 3 == 0) continue;
            rejectCompact("ub1_" + Base64.getUrlEncoder().encodeToString(raw));
            int last = token.length() - 1;
            String alias = token.substring(0, last) + symbols.charAt(symbols.indexOf(token.charAt(last)) | 1);
            assertArrayEquals(raw, Base64.getUrlDecoder().decode(alias.substring(4)));
            rejectCompact(alias);
        }
        assertEquals(java.util.Set.of(0, 1, 2), seen);
    }

    @Test void checksumAloneCannotAuthorizeAlternateEncodings() throws Exception {
        var n = ExactInteger.parse("10^(10^100)");
        var point = GameplayPosition.blocks(base.space(), n, n, n);
        var canonical = CoordinateText.axis(point, 0);
        var raw = Base64.getUrlDecoder().decode(canonical.substring(4));
        assertEquals(canonical, envelope(java.util.Arrays.copyOf(raw, raw.length - 4)));
        // A true run flag other than 1 is read as true by DataInputStream.
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            n.writeTo(out);
            out.writeByte(0);
            ExactInteger.ZERO.writeTo(out);
            out.writeByte(2);
            ExactInteger.ONE.writeTo(out);
            ExactInteger.TWO.writeTo(out);
            out.writeByte(5);
            out.writeBoolean(false);
        }
        rejectCompact(envelope(bytes.toByteArray()));
        bytes.reset();
        try (var out = new DataOutputStream(bytes)) {
            n.writeTo(out);
            out.writeByte(1);
            ExactInteger.TWO.writeTo(out);
            ExactInteger.of(6).writeTo(out);
        }
        rejectCompact(envelope(bytes.toByteArray()));
        // The clipboard writer always spells simple values as literals.
        bytes.reset();
        try (var out = new DataOutputStream(bytes)) {
            ExactInteger.ONE.writeTo(out);
            ExactDecimal.ZERO.writeTo(out);
        }
        String small = envelope(bytes.toByteArray());
        assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(small, base, 0));
        assertEquals(ExactInteger.ONE, CoordinateText.parse(base.space(), small, "0", "0").x().absoluteBlock());
    }

    private void rejectCompact(String token) {
        assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(token, base, 0));
        assertThrows(IllegalArgumentException.class, () -> CoordinateText.parse(base.space(), token, "0", "0"));
    }

    private static String envelope(byte[] payload) throws Exception {
        var crc = new CRC32C();
        crc.update(payload);
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.write(payload);
            out.writeInt((int)crc.getValue());
        }
        return "ub1_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
    }

    @Test void completeCommandSurvivesPastBothClipboardAndChatThresholds() {
        var literal = new BigInteger(180000, new Random(20261222)).setBit(179999);
        var point = new GameplayPosition(new SpaceId("test:other"),
                LogicalAxis.ofBlock(ExactInteger.of(literal.negate()), ExactDecimal.ONE.divideSmall(3)),
                LogicalVerticalAxis.ofBlock(ExactInteger.parse("TREE(3)-1"), ExactDecimal.parse("0.875")),
                LogicalAxis.ofBlock(ExactInteger.of(literal), ExactDecimal.parse("1e-1000000")));
        String command = CoordinateText.command(point);
        assertTrue(command.length() > 65536, "exercise real clipboard descriptors exceeding the old file threshold");
        assertEquals(point, CoordinateText.paste(command, base, 0));
        for (int size : new int[]{255, 256, 257, 65535, 65536, 65537, command.length() - 1})
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(command.substring(0, size), base, 0));
    }

    @Test void oneArgumentReplacesOnlyTheAxisSelectedWhenPasting() {
        var input = CoordinateText.parse(base.space(), "2^(2147483648)+9", "-0.0625", "10^(10^100)");
        assertEquals(new GameplayPosition(base.space(), input.x(), base.y(), base.z()),
                CoordinateText.paste(CoordinateText.axis(input, 0), base, 0));
        assertEquals(new GameplayPosition(base.space(), base.x(), input.y(), base.z()),
                CoordinateText.paste(CoordinateText.axis(input, 1), base, 1));
        assertEquals(new GameplayPosition(base.space(), base.x(), base.y(), input.z()),
                CoordinateText.paste(CoordinateText.axis(input, 2), base, 2));
    }

    @Test void onlyExactClipboardGrammarIsAccepted() {
        String copy = CoordinateText.command(base);
        for (String bad : new String[]{copy + " extra", copy + "\n" + copy, copy.replace("unbound tp", "say"),
                copy.replace("test:base", "test:base run say x"), "/tp 1 2 3", "1 2 3",
                "\"80\"\"", "\"\"80\"\"", "\"80\" \"1\"", "\" 80\"", "\"80 \"", "80\"", "\"80.0\"", "\"80…\"",
                "2^9999999", "integer[bits=123]", "0.333…", "123.", "../saved.txt", "", " 80", "1e9999"}) {
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(bad, base, 0), bad);
        }
    }
}
