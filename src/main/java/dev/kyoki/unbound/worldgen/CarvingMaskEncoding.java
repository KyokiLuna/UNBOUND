package dev.kyoki.unbound.worldgen;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/** Sparse encoding for the immutable native BitSet words in disposable generation records. */
final class CarvingMaskEncoding {
    private CarvingMaskEncoding() { }

    /** Returns null when the native word array uses fewer bytes. */
    static byte[] compact(long[] words, int maximumWords) {
        if (words.length == 0) return new byte[0];
        if (words.length > maximumWords || words[words.length - 1] == 0) return null;
        long rawBytes = Long.BYTES * (long) words.length;
        var encoded = new ByteArrayOutputStream((int) Math.min(rawBytes, 512));
        writePositive(encoded, words.length);
        int previous = -1;
        for (int i = 0; i < words.length; i++) {
            long word = words[i];
            if (word == 0) continue;
            writePositive(encoded, i - previous);
            previous = i;
            int lanes = 0;
            for (int lane = 0; lane < Long.BYTES; lane++) {
                if (((word >>> (lane * Byte.SIZE)) & 0xff) != 0) lanes |= 1 << lane;
            }
            encoded.write(lanes);
            for (int remaining = lanes; remaining != 0; remaining &= remaining - 1) {
                int shift = Integer.numberOfTrailingZeros(remaining) * Byte.SIZE;
                encoded.write((int) (word >>> shift) & 0xff);
            }
            if (encoded.size() >= rawBytes) return null;
        }
        return encoded.toByteArray();
    }

    static long[] expand(byte[] encoded, int maximumWords) {
        if (encoded.length == 0) return new long[0];
        ByteBuffer input = ByteBuffer.wrap(encoded);
        int length = readPositive(input, maximumWords);
        var words = new long[length];
        int wordIndex = -1;
        while (input.hasRemaining()) {
            wordIndex += readPositive(input, length - (wordIndex + 1));
            int lanes = readByte(input);
            if (lanes == 0 || input.remaining() < Integer.bitCount(lanes)) throw malformed();
            long word = 0;
            for (int remaining = lanes; remaining != 0; remaining &= remaining - 1) {
                int value = readByte(input);
                if (value == 0) throw malformed();
                word |= (long) value << (Integer.numberOfTrailingZeros(remaining) * Byte.SIZE);
            }
            words[wordIndex] = word;
        }
        if (wordIndex != length - 1) throw malformed();
        return words;
    }

    private static void writePositive(ByteArrayOutputStream output, int value) {
        while (value >= 128) {
            output.write((value & 127) | 128);
            value >>>= 7;
        }
        output.write(value);
    }

    private static int readPositive(ByteBuffer input, int maximum) {
        int value = 0;
        for (int shift = 0; shift <= 28; shift += 7) {
            int next = readByte(input);
            if (shift == 28 && next > 7) throw malformed();
            value |= (next & 127) << shift;
            if (next < 128) {
                if (next == 0 || value > maximum) throw malformed();
                return value;
            }
        }
        throw malformed();
    }

    private static int readByte(ByteBuffer input) {
        if (!input.hasRemaining()) throw malformed();
        return Byte.toUnsignedInt(input.get());
    }

    private static IllegalArgumentException malformed() {
        return new IllegalArgumentException("Invalid compact native carving mask");
    }
}
