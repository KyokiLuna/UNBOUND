package dev.kyoki.unbound.spatial;

import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/**
 * Streaming exact coordinates plus the frozen v1 finite-array compatibility form. The
 * streaming methods retain exact values with bounded leaves and no total-size fields.
 * Exact decimal finite-run and reduced-rational descriptors can express the same value;
 * their bytes are not a numeric identity hash.
 *
 * <p>The following format and unique-encoding rules apply to the v1 byte-array adapters:
 * each decoder re-encodes what it parsed and rejects noncanonical padding, redundant
 * escapes, trailing bytes and unnormalised fractions.
 * <p>Number: signed big-endian two's complement, minimal length; zero is the empty string.
 * <p>Coordinate triple: 2-byte header {@code [Lx:4 Ly:4][Lz:4 0:4]} then the three numbers. A length nibble
 * of 15 means "length >= 15, as unsigned LEB128, follows after the header"; lengths below 15 must use the
 * nibble. Worst case for |v| < 2^63 on all three axes is 2 + 3*8 = 26 bytes (see DECISIONS.md D12:
 * three signed 64-bit values plus any length information cannot fit in 24).
 * <p>Axis: number(absolute block), then fraction: varint scale (0 = exactly zero), else varint length and
 * minimal unsigned magnitude of the unscaled value (trailing decimal zeros stripped, value in (0, 1)).
 * <p>Block key: varint-length UTF-8 space id, then a coordinate triple (y widened to BigInteger).
 */
public final class LogicalCodec {
    private LogicalCodec() { }

    /** Authoritative streams have bounded pages and no total coordinate-size field. */
    public static void writeCoordinates(DataOutput out,ExactInteger x,ExactInteger y,ExactInteger z)throws IOException { x.writeTo(out);y.writeTo(out);z.writeTo(out); }
    public static ExactInteger[] readExactCoordinates(DataInput in)throws IOException { return new ExactInteger[]{ExactInteger.readFrom(in),ExactInteger.readFrom(in),ExactInteger.readFrom(in)}; }
    public static void writeAxis(DataOutput out,LogicalAxis axis)throws IOException { axis.sector().writeTo(out);out.writeInt(axis.block());axis.fraction().writeTo(out); }
    public static LogicalAxis readAxis(DataInput in)throws IOException { return new LogicalAxis(ExactInteger.readFrom(in),in.readInt(),ExactDecimal.readFrom(in)); }
    public static void writeVerticalAxis(DataOutput out,LogicalVerticalAxis axis)throws IOException { axis.sector().writeTo(out);out.writeInt(axis.block());axis.fraction().writeTo(out); }
    public static LogicalVerticalAxis readVerticalAxis(DataInput in)throws IOException { return new LogicalVerticalAxis(ExactInteger.readFrom(in),in.readInt(),ExactDecimal.readFrom(in)); }
    public static void writeBlockKey(DataOutput out,LogicalBlockKey key)throws IOException {
        String space=key.space().value();for(int i=0;i<space.length();i++){out.writeBoolean(true);out.writeChar(space.charAt(i));}out.writeBoolean(false);
        key.x().writeTo(out);out.writeInt(key.y());key.z().writeTo(out);
    }
    public static LogicalBlockKey readBlockKey(DataInput in)throws IOException {
        StringBuilder space=new StringBuilder();while(in.readBoolean())space.append(in.readChar());
        return new LogicalBlockKey(new SpaceId(space.toString()),ExactInteger.readFrom(in),in.readInt(),ExactInteger.readFrom(in));
    }

    public static final class DecodeException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        public DecodeException(String message) { super(message); }
    }

    // ---- coordinate triples ----

    public static byte[] encodeCoordinates(BigInteger x, BigInteger y, BigInteger z) {
        Objects.requireNonNull(x, "x"); Objects.requireNonNull(y, "y"); Objects.requireNonNull(z, "z");
        byte[] bx = number(x), by = number(y), bz = number(z);
        var out = new ByteArrayOutputStream(2 + bx.length + by.length + bz.length);
        out.write(nibble(bx.length) << 4 | nibble(by.length));
        out.write(nibble(bz.length) << 4);
        escape(out, bx.length); escape(out, by.length); escape(out, bz.length);
        out.writeBytes(bx); out.writeBytes(by); out.writeBytes(bz);
        return out.toByteArray();
    }

    public static BigInteger[] decodeCoordinates(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        var in = new Reader(bytes);
        var result = readCoordinates(in);
        in.requireEnd();
        return verify(bytes, result, encodeCoordinates(result[0], result[1], result[2]));
    }

    private static BigInteger[] readCoordinates(Reader in) {
        int h0 = in.u8(), h1 = in.u8();
        if ((h1 & 0x0F) != 0) throw new DecodeException("Nonzero reserved header bits");
        int[] lengths = {h0 >>> 4, h0 & 15, h1 >>> 4};
        for (int i = 0; i < 3; i++) if (lengths[i] == 15) lengths[i] = in.varint();
        var out = new BigInteger[3];
        for (int i = 0; i < 3; i++) out[i] = readNumber(in, lengths[i]);
        return out;
    }

    // ---- axes ----

    public static byte[] encodeAxis(LogicalAxis axis) {
        Objects.requireNonNull(axis, "axis");
        return axisBytes(axis.absoluteBlock().toBigIntegerExact(), axis.fraction().toBigDecimalExact());
    }

    public static LogicalAxis decodeAxis(byte[] bytes) {
        var parsed = readAxis(bytes);
        var axis = LogicalAxis.ofBlock(parsed.block, parsed.fraction);
        return verify(bytes, axis, encodeAxis(axis));
    }

    public static byte[] encodeVerticalAxis(LogicalVerticalAxis axis) {
        Objects.requireNonNull(axis, "axis");
        return axisBytes(axis.absoluteBlock().toBigIntegerExact(), axis.fraction().toBigDecimalExact());
    }

    public static LogicalVerticalAxis decodeVerticalAxis(byte[] bytes) {
        var parsed = readAxis(bytes);
        var axis = LogicalVerticalAxis.ofBlock(parsed.block, parsed.fraction);
        return verify(bytes, axis, encodeVerticalAxis(axis));
    }

    private record RawAxis(BigInteger block, BigDecimal fraction) { }

    private static byte[] axisBytes(BigInteger block, BigDecimal fraction) {
        var out = new ByteArrayOutputStream();
        byte[] n = number(block);
        varint(out, n.length); out.writeBytes(n);
        BigDecimal f = fraction.stripTrailingZeros();
        if (f.signum() == 0) { varint(out, 0); return out.toByteArray(); }
        byte[] unscaled = f.unscaledValue().toByteArray();
        if (unscaled[0] == 0) unscaled = Arrays.copyOfRange(unscaled, 1, unscaled.length);
        varint(out, f.scale()); varint(out, unscaled.length); out.writeBytes(unscaled);
        return out.toByteArray();
    }

    private static RawAxis readAxis(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        var in = new Reader(bytes);
        BigInteger block = readNumber(in, in.varint());
        int scale = in.varint();
        BigDecimal fraction = BigDecimal.ZERO;
        if (scale != 0) {
            int length = in.varint();
            byte[] raw = in.bytes(length);
            fraction = new BigDecimal(new BigInteger(1, raw), scale);
        }
        in.requireEnd();
        return new RawAxis(block, fraction);
    }

    // ---- block keys ----

    public static byte[] encodeBlockKey(LogicalBlockKey key) {
        Objects.requireNonNull(key, "key");
        byte[] space = key.space().toString().getBytes(StandardCharsets.UTF_8);
        var out = new ByteArrayOutputStream();
        varint(out, space.length); out.writeBytes(space);
        out.writeBytes(encodeCoordinates(key.x().toBigIntegerExact(), BigInteger.valueOf(key.y()), key.z().toBigIntegerExact()));
        return out.toByteArray();
    }

    public static LogicalBlockKey decodeBlockKey(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        var in = new Reader(bytes);
        int spaceLength = in.varint();
        SpaceId space;
        try {
            space = new SpaceId(new String(in.bytes(spaceLength), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            if (e instanceof DecodeException) throw e;
            throw new DecodeException("Invalid space id: " + e.getMessage());
        }
        var c = readCoordinates(in);
        in.requireEnd();
        int y;
        try { y = c[1].intValueExact(); } catch (ArithmeticException e) { throw new DecodeException("Block Y does not fit a 32-bit block key"); }
        var key = new LogicalBlockKey(space, c[0], y, c[2]);
        return verify(bytes, key, encodeBlockKey(key));
    }

    // ---- primitives ----

    private static byte[] number(BigInteger v) {
        return v.signum() == 0 ? new byte[0] : v.toByteArray(); // toByteArray is minimal two's complement
    }

    private static BigInteger readNumber(Reader in, int length) {
        byte[] raw = in.bytes(length);
        return length == 0 ? BigInteger.ZERO : new BigInteger(raw);
    }

    private static int nibble(int length) { return Math.min(length, 15); }

    private static void escape(ByteArrayOutputStream out, int length) { if (length >= 15) varint(out, length); }

    private static void varint(ByteArrayOutputStream out, int value) {
        if (value < 0) throw new IllegalArgumentException("Negative varint");
        while (value >= 0x80) { out.write(value & 0x7F | 0x80); value >>>= 7; }
        out.write(value);
    }

    private static <T> T verify(byte[] input, T value, byte[] canonical) {
        if (!Arrays.equals(input, canonical)) throw new DecodeException("Non-canonical encoding");
        return value;
    }

    private static final class Reader {
        private final byte[] data; private int pos;
        Reader(byte[] data) { this.data = data; }
        int u8() { if (pos >= data.length) throw new DecodeException("Truncated input"); return data[pos++] & 0xFF; }
        byte[] bytes(int n) {
            if (n < 0) throw new DecodeException("Field length out of range");
            if (data.length - pos < n) throw new DecodeException("Truncated input");
            byte[] out = Arrays.copyOfRange(data, pos, pos + n); pos += n; return out;
        }
        int varint() {
            long v = 0; int shift = 0;
            while (true) {
                int b = u8();
                v |= (long) (b & 0x7F) << shift;
                if (v > Integer.MAX_VALUE) throw new DecodeException("Varint out of range");
                if ((b & 0x80) == 0) return (int) v; // UNBOUND-ALLOW: v1 byte-array adapter length checked against Java int above; authoritative streams have no total length field
                shift += 7;
                if (shift > 28) throw new DecodeException("Varint too long");
            }
        }
        void requireEnd() { if (pos != data.length) throw new DecodeException("Trailing bytes"); }
    }
}
