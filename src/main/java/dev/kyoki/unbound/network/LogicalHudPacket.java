package dev.kyoki.unbound.network;

import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.LogicalCodec;
import dev.kyoki.unbound.spatial.SpaceId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.PacketByteBuf;

/** Versioned logical position payload. Every axis uses the canonical exact codec, including Y and fractions. */
public record LogicalHudPacket(GameplayPosition position) {
    public static final int MAX_PACKET_BYTES = 16_384;
    private static final int MAX_AXIS_BYTES = 4_096;
    private static final int MAX_SPACE_BYTES = 1_024;
    private static final int VERSION = 1;

    public LogicalHudPacket { Objects.requireNonNull(position, "position"); }

    public byte[] encode() {
        try {
            var bytes = new ByteArrayOutputStream();
            var output = new DataOutputStream(bytes);
            output.writeByte(VERSION);
            writeField(output, position.space().value().getBytes(StandardCharsets.UTF_8), MAX_SPACE_BYTES);
            writeField(output, LogicalCodec.encodeAxis(position.x()), MAX_AXIS_BYTES);
            writeField(output, LogicalCodec.encodeVerticalAxis(position.y()), MAX_AXIS_BYTES);
            writeField(output, LogicalCodec.encodeAxis(position.z()), MAX_AXIS_BYTES);
            return bytes.toByteArray();
        } catch (IOException impossible) { throw new IllegalStateException(impossible); }
    }

    public static LogicalHudPacket decode(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length > MAX_PACKET_BYTES) throw new IllegalArgumentException("HUD payload is too large");
        try {
            var input = new DataInputStream(new ByteArrayInputStream(bytes));
            if (input.readUnsignedByte() != VERSION) throw new IllegalArgumentException("Unknown logical HUD format");
            SpaceId space = new SpaceId(utf8(readField(input, MAX_SPACE_BYTES)));
            var x = LogicalCodec.decodeAxis(readField(input, MAX_AXIS_BYTES));
            var y = LogicalCodec.decodeVerticalAxis(readField(input, MAX_AXIS_BYTES));
            var z = LogicalCodec.decodeAxis(readField(input, MAX_AXIS_BYTES));
            if (input.available() != 0) throw new IllegalArgumentException("Trailing HUD payload");
            return new LogicalHudPacket(new GameplayPosition(space, x, y, z));
        } catch (IOException malformed) { throw new IllegalArgumentException("Truncated logical HUD payload", malformed); }
    }

    public void write(PacketByteBuf output) { output.writeByteArray(encode()); }

    public static LogicalHudPacket read(PacketByteBuf input) {
        LogicalHudPacket result = decode(input.readByteArray(MAX_PACKET_BYTES));
        if (input.isReadable()) throw new IllegalArgumentException("Trailing HUD packet envelope");
        return result;
    }

    /** These exact strings are also rendered while the vanilla F3 screen is open. */
    public List<String> displayLines() {
        return List.of("UNBOUND " + position.space().value(), "X " + position.displayX(),
                "Y " + position.displayY(), "Z " + position.displayZ());
    }

    private static void writeField(DataOutputStream output, byte[] field, int limit) throws IOException {
        if (field.length > limit) throw new IllegalArgumentException("HUD field is too large");
        output.writeInt(field.length);
        output.write(field);
    }

    private static byte[] readField(DataInputStream input, int limit) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > limit || length > input.available()) throw new IllegalArgumentException("Invalid HUD field length");
        return input.readNBytes(length);
    }

    private static String utf8(byte[] bytes) {
        try { return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString(); }
        catch (CharacterCodingException malformed) { throw new IllegalArgumentException("Invalid HUD dimension UTF-8", malformed); }
    }
}
