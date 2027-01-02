package dev.kyoki.unbound.spatial;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Pattern;
import java.util.zip.CRC32C;

/** Exact clipboard arguments. Display summaries are never inputs to the writer. */
public final class CoordinateText {
    private static final String PREFIX = "ub1_";
    private static final ExactInteger LITERAL_BITS = ExactInteger.of(192);
    private static final ExactInteger LITERAL_SCALE = ExactInteger.of(64);
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Pattern COPY = Pattern.compile(
            "/execute in ([a-z0-9_.:/-]++) run unbound (tp|inspect) \"([^\"]++)\" \"([^\"]++)\" \"([^\"]++)\"(.*+)");
    private static final Pattern LITERAL = Pattern.compile("-?[0-9]++(?:\\.[0-9]++)?");
    private static final Pattern RATIO = Pattern.compile("([+-]?[0-9]+)/([0-9]+)");
    private static final Pattern DECIMAL = Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    private CoordinateText() { }

    public static String command(GameplayPosition point) {
        // Quote even plain decimals. If chat clips the last digit, Brigadier must
        // see an unterminated argument rather than a different valid destination.
        return destination(point, null);
    }

    // Keep the prefix separate until the final string concatenation. Otherwise each
    // compact axis, and then the whole inspection destination, is copied again.
    private record Encoded(String prefix, String body) {
        String token() { return prefix.isEmpty() ? body : prefix + body; }
    }

    private static String destination(GameplayPosition point, String escapedAction) {
        var x = encodedAxis(point, 0);
        var y = encodedAxis(point, 1);
        var z = encodedAxis(point, 2);
        boolean inspect = escapedAction != null;
        return "/execute in " + point.space().value() + " run unbound " + (inspect ? "inspect" : "tp")
                + " \"" + x.prefix + x.body + "\" \"" + y.prefix + y.body + "\" \"" + z.prefix + z.body + "\""
                + (inspect ? " \"" : "") + (inspect ? escapedAction : "") + (inspect ? "\"" : "");
    }

    /** A standalone decimal also needs an end marker. A clipped 80.5 could otherwise become 80. */
    public static String quotedAxis(GameplayPosition point, int index) {
        var axis = encodedAxis(point, index);
        return "\"" + axis.prefix + axis.body + "\"";
    }

    /** Keep the entire native action in a required, quoted argument so a clipped copy cannot run. */
    public static String inspect(GameplayPosition point, String action) {
        String argument = InspectionText.encode(action);
        return destination(point, argument.replace("\\", "\\\\").replace("\"", "\\\""));
    }

    /** Decode only after the outer quoted Brigadier argument has been read. */
    public static String parseInspectionAction(String argument) {
        return InspectionText.decode(argument);
    }

    private static void checkInspection(String tail) {
        if (!tail.startsWith(" \"") || !tail.endsWith("\"") || tail.length() <= 3)
            throw new IllegalArgumentException("Incomplete inspection");
        var action = new StringBuilder();
        for (int index = 2; index < tail.length() - 1; index++) {
            char c = tail.charAt(index);
            if (c == '"') throw new IllegalArgumentException("Trailing inspection data");
            if (c == '\\') {
                if (++index >= tail.length() - 1 || ((c = tail.charAt(index)) != '"' && c != '\\'))
                    throw new IllegalArgumentException("Invalid inspection escape");
            }
            action.append(c);
        }
        parseInspectionAction(action.toString());
    }

    public static String axis(GameplayPosition point, int index) {
        return encodedAxis(point, index).token();
    }

    private static Encoded encodedAxis(GameplayPosition point, int index) {
        return switch (index) {
            case 0 -> encode(point.x().absoluteBlock(), point.x().fraction());
            case 1 -> encode(point.y().absoluteBlock(), point.y().fraction());
            case 2 -> encode(point.z().absoluteBlock(), point.z().fraction());
            default -> throw new IllegalArgumentException("Unknown coordinate axis");
        };
    }

    /** Consume only the writer's grammar. Never interpret clipboard contents as executable commands. */
    public static GameplayPosition paste(String text, GameplayPosition base, int selection) {
        var copy = COPY.matcher(text);
        if (copy.matches()) {
            var space = new SpaceId(copy.group(1));
            if (copy.group(2).equals("inspect")) checkInspection(copy.group(6));
            else if (!copy.group(6).isEmpty()) throw new IllegalArgumentException("Trailing coordinate data");
            return position(space, copiedAxis(text, copy.start(3), copy.end(3)),
                    copiedAxis(text, copy.start(4), copy.end(4)), copiedAxis(text, copy.start(5), copy.end(5)));
        }
        var value = selectionAxis(text);
        return switch (selection) {
            case 0 -> new GameplayPosition(base.space(), LogicalAxis.ofBlock(value.block, value.fraction), base.y(), base.z());
            case 1 -> new GameplayPosition(base.space(), base.x(), LogicalVerticalAxis.ofBlock(value.block, value.fraction), base.z());
            case 2 -> new GameplayPosition(base.space(), base.x(), base.y(), LogicalAxis.ofBlock(value.block, value.fraction));
            default -> throw new IllegalArgumentException("Unknown coordinate axis");
        };
    }

    // Accept legacy bare tokens too. Writer tokens never contain quotes or escapes.
    private static Axis selectionAxis(String text) {
        if (!text.startsWith("\"")) return copiedAxis(text, 0, text.length());
        if (text.length() < 3 || !text.endsWith("\""))
            throw new IllegalArgumentException("Incomplete copied coordinate");
        return copiedAxis(text, 1, text.length() - 1);
    }

    private static Axis copiedAxis(String text, int start, int end) {
        if (end - start >= PREFIX.length() && text.startsWith(PREFIX, start)) {
            var value = decodeAxis(text, start + PREFIX.length(), end);
            if (usesLiteral(value.block, value.fraction))
                throw new IllegalArgumentException("Not a canonical clipboard coordinate");
            return value;
        }
        // The literal writer uses at most 192 bits, a sign, a dot, and 64 fractional digits.
        if (end - start > 124 || !LITERAL.matcher(text).region(start, end).matches())
            throw new IllegalArgumentException("Expected one copied coordinate");
        var token = text.substring(start, end);
        var value = parseBare(token);
        if (!encode(value.block, value.fraction).token().equals(token))
            throw new IllegalArgumentException("Not a canonical clipboard coordinate");
        return value;
    }

    public static GameplayPosition parse(SpaceId space, String x, String y, String z) {
        return position(space, parseAxis(x), parseAxis(y), parseAxis(z));
    }

    private static GameplayPosition position(SpaceId space, Axis a, Axis b, Axis c) {
        return new GameplayPosition(space, LogicalAxis.ofBlock(a.block, a.fraction),
                LogicalVerticalAxis.ofBlock(b.block, b.fraction), LogicalAxis.ofBlock(c.block, c.fraction));
    }

    private record Axis(ExactInteger block, ExactDecimal fraction) { }

    private static Axis parseAxis(String input) {
        String text = input.trim();
        return text.startsWith("\"") ? selectionAxis(text) : parseBare(text);
    }

    private static Axis parseBare(String text) {
        try {
            if (text.startsWith(PREFIX)) return decodeAxis(text, PREFIX.length(), text.length());
            var ratio = RATIO.matcher(text);
            ExactDecimal number;
            if (ratio.matches()) {
                number = ExactDecimal.of(ExactInteger.parse(ratio.group(1)))
                        .divide(ExactDecimal.of(ExactInteger.parse(ratio.group(2))));
            } else if ((text.indexOf('.') >= 0 || text.indexOf('e') >= 0 || text.indexOf('E') >= 0)
                    && DECIMAL.matcher(text).matches()) {
                number = ExactDecimal.parse(text);
            } else {
                // Preserve the existing integer expression language, including chart arithmetic.
                return new Axis(ExactInteger.parse(text), ExactDecimal.ZERO);
            }
            return new Axis(number.floor(), number.subtract(ExactDecimal.of(number.floor())));
        } catch (ArithmeticException invalid) {
            throw new IllegalArgumentException("Invalid exact coordinate", invalid);
        }
    }

    private static boolean usesLiteral(ExactInteger block, ExactDecimal fraction) {
        // A formatting budget only. Never expand a symbolic floor or sparse decimal.
        return block.isDense() && block.bitLength().compareTo(LITERAL_BITS) <= 0 && fraction.explicitRatio() == null
                && fraction.scaleExact().compareTo(LITERAL_SCALE) <= 0;
    }

    private static Encoded encode(ExactInteger block, ExactDecimal fraction) {
        if (usesLiteral(block, fraction)) {
            // The literal guard bounds the exact BigDecimal conversion. Adding the
            // positive residual to a negative floor handles sub-block borrows directly.
            return new Encoded("", ExactDecimal.of(block).add(fraction).toPlainString());
        }
        return new Encoded(PREFIX, compactBody(block, fraction));
    }

    /** Private to one axis. Never expose or retain the backing array across clipboard requests. */
    private static final class Payload extends ByteArrayOutputStream {
        Payload(byte[] scratch, ExactInteger block, ExactDecimal fraction) throws IOException {
            super(0);
            buf = scratch;
            var out = new DataOutputStream(this);
            block.writeTo(out);
            fraction.writeTo(out);
        }

        String body() throws IOException {
            var crc = new CRC32C();
            crc.update(buf, 0, count);
            new DataOutputStream(this).writeInt((int)crc.getValue());
            // Give the encoder only the live bytes. The view never escapes this call.
            var encoded = ENCODER.encode(ByteBuffer.wrap(buf, 0, count));
            if (!encoded.hasArray()) return StandardCharsets.US_ASCII.decode(encoded).toString();
            return new String(encoded.array(), encoded.arrayOffset() + encoded.position(),
                    encoded.remaining(), StandardCharsets.ISO_8859_1);
        }

        boolean matches(byte[] bytes, int payload) {
            return Arrays.equals(buf, 0, count, bytes, 0, payload);
        }
    }

    // Encode floor and residual separately, avoiding a common denominator with a named origin.
    private static String compactBody(ExactInteger block, ExactDecimal fraction) {
        // A run with two three-byte endpoints costs 14 bytes including tags and digit.
        // Budget by stored runs, never by the logical scale. Cap only the initial
        // reservation. Payload still grows for wider endpoints and large integers.
        int runs = fraction.digitRuns().size();
        int initial = runs < 5 ? 64 : (int)Math.min(1L << 20, 64L + 14L * runs);
        try { return new Payload(new byte[initial], block, fraction).body(); }
        catch (IOException impossible) { throw new AssertionError(impossible); }
    }

    private static Axis decodeAxis(String text, int start, int end) {
        try { return decode(text, start, end); }
        catch (IOException | ArithmeticException invalid) {
            throw new IllegalArgumentException("Invalid exact coordinate", invalid);
        }
    }

    private static Axis decode(String text, int start, int end) throws IOException {
        // Keep one ASCII body for the JDK decoder, without materializing the quoted
        // axis and prefix-stripped strings. Reject non-ASCII before any byte cast.
        byte[] body = new byte[end - start];
        for (int i = start; i < end; i++) {
            char symbol = text.charAt(i);
            if (symbol > 127) throw new IOException("Non-ASCII coordinate token");
            body[i - start] = (byte) symbol;
        }
        byte[] bytes = Base64.getUrlDecoder().decode(body);
        int payload = bytes.length - Integer.BYTES;
        if (payload <= 0) throw new IOException("Missing coordinate payload");
        var crc = new CRC32C();
        crc.update(bytes, 0, payload);
        if ((int) crc.getValue() != ByteBuffer.wrap(bytes, payload, Integer.BYTES).getInt())
            throw new IOException("Damaged coordinate payload");
        // The strict URL decoder admits padding and ignores unused low bits only
        // in the final quantum. Full triples already have a unique spelling.
        int tail = bytes.length % 3;
        if (text.charAt(end - 1) == '=') throw new IOException("Noncanonical coordinate text");
        if (tail != 0) {
            var suffix = ENCODER.encodeToString(Arrays.copyOfRange(bytes, bytes.length - tail, bytes.length));
            if (!text.startsWith(suffix, end - suffix.length())) throw new IOException("Noncanonical coordinate text");
        }
        try (var input = new DataInputStream(new ByteArrayInputStream(bytes, 0, payload))) {
            var block = ExactInteger.readFrom(input);
            var fraction = ExactDecimal.readFrom(input);
            // decode(byte[]) returned a separate array. Reuse the retired ASCII
            // input for canonical serialization, keeping the original bytes intact.
            if (input.read() != -1 || fraction.signum() < 0 || fraction.compareTo(ExactDecimal.ONE) >= 0
                    || !new Payload(body, block, fraction).matches(bytes, payload))
                throw new IOException("Invalid coordinate encoding");
            return new Axis(block, fraction);
        }
    }
}
