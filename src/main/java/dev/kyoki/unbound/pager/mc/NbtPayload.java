package dev.kyoki.unbound.pager.mc;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.scanner.NbtScanner;
import net.minecraft.util.FixedBufferInputStream;

/** Pager payload codec: zlib-compressed uncompressed-NBT, the same bytes vanilla keeps inside a region slot (minus its framing). */
public final class NbtPayload {
    private NbtPayload() { }

    // Only encode creates this stream. The entire chain is owned here and the
    // buffer consumes each array synchronously without exposing it to callers.
    private static final class PayloadOutput extends DataOutputStream {
        private PayloadOutput(ByteArrayOutputStream bytes) {
            super(new BufferedOutputStream(new DeflaterOutputStream(bytes)));
        }
    }

    public static boolean ownsOutput(DataOutput output) {
        return output instanceof PayloadOutput;
    }

    static byte[] encode(NbtCompound nbt) throws IOException {
        var bytes = new ByteArrayOutputStream(4096);
        // As in vanilla's compressed NBT writer, batch the primitive tag writes before compression.
        try (var out = new PayloadOutput(bytes)) {
            NbtIo.write(nbt, out);
        }
        return bytes.toByteArray();
    }

    static NbtCompound decode(byte[] payload) throws IOException {
        try (var in = new DataInputStream(new FixedBufferInputStream(new InflaterInputStream(new ByteArrayInputStream(payload))))) {
            return NbtIo.read(in);
        }
    }

    /** Consecutive independent streams in one synchronous column read share one native inflater. */
    static final class Reader implements AutoCloseable {
        private final Inflater inflater = new Inflater();

        NbtCompound decode(byte[] payload) throws IOException {
            inflater.reset();
            try (var input = new DataInputStream(new FixedBufferInputStream(new InflaterInputStream(new ByteArrayInputStream(payload), inflater)))) {
                return NbtIo.read(input);
            }
        }

        @Override public void close() { inflater.end(); }
    }

    static void scan(byte[] payload, NbtScanner scanner) throws IOException {
        try (var in = new DataInputStream(new FixedBufferInputStream(new InflaterInputStream(new ByteArrayInputStream(payload))))) {
            NbtIo.scan(in, scanner);
        }
    }
}
