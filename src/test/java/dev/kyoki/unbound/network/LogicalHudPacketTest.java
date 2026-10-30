package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.ExactDecimal;
import io.netty.buffer.Unpooled;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import net.minecraft.network.PacketByteBuf;
import org.junit.jupiter.api.Test;

class LogicalHudPacketTest {
    @Test void packetRoundTripRetainsEveryAxisAtSignedMagnitudeOneHundred() {
        BigInteger far = BigInteger.TEN.pow(100);
        for (int sign : new int[]{-1, 1}) {
            GameplayPosition exact = GameplayPosition.capture(new SpaceId("unbound:overworld"), far.multiply(BigInteger.valueOf(sign)),
                    far.negate().multiply(BigInteger.valueOf(sign)), far.multiply(BigInteger.valueOf(sign)), -17.125, 63.75, 123.5);
            var sent = new LogicalHudPacket(exact);
            PacketByteBuf wire = new PacketByteBuf(Unpooled.buffer());
            try {
                sent.write(wire);
                var received = LogicalHudPacket.read(wire);
                assertEquals(exact, received.position());
                assertEquals(ExactDecimal.parse("0.875"), received.position().x().fraction());
                assertEquals(ExactDecimal.parse("0.75"), received.position().y().fraction());
                assertEquals(ExactDecimal.parse("0.5"), received.position().z().fraction());
                assertFalse(wire.isReadable());
                assertArrayEquals(sent.encode(), received.encode());
                assertEquals(4,received.displayLines(72).size());
                assertTrue(received.displayLines(72).stream().allMatch(line->line.length()<=72));
            } finally { wire.release(); }
        }
    }

    @Test void existingFiniteVersionOneSavedAddressesRemainReadable()throws Exception {
        var bytes=new java.io.ByteArrayOutputStream();
        try(var output=new java.io.DataOutputStream(bytes)){
            output.writeByte(1);byte[] dimension="unbound:the_end".getBytes(java.nio.charset.StandardCharsets.UTF_8);output.writeInt(dimension.length);output.write(dimension);
            for(byte[] axis:new byte[][]{{1,1,0},{1,10,0},{0,0}}){output.writeInt(axis.length);output.write(axis);}
        }
        var expected=GameplayPosition.blocks(new SpaceId("unbound:the_end"),BigInteger.ONE,BigInteger.TEN,BigInteger.ZERO);
        assertEquals(expected,LogicalHudPacket.decode(bytes.toByteArray()).position());
    }

    @Test void decoderRejectsTruncationTrailingDataUnknownVersionAndOversizedFields() {
        var value = new LogicalHudPacket(GameplayPosition.blocks(new SpaceId("unbound:the_end"), BigInteger.ONE, BigInteger.TEN, BigInteger.ZERO));
        byte[] valid = value.encode();
        assertThrows(IllegalArgumentException.class, () -> LogicalHudPacket.decode(Arrays.copyOf(valid, valid.length - 1)));
        assertThrows(IllegalArgumentException.class, () -> LogicalHudPacket.decode(Arrays.copyOf(valid, valid.length + 1)));
        byte[] version = valid.clone(); version[0] = 2;
        assertThrows(IllegalArgumentException.class, () -> LogicalHudPacket.decode(version));
        byte[] huge = valid.clone(); Arrays.fill(huge, 1, 5, (byte)0x7f);
        assertThrows(IllegalArgumentException.class, () -> LogicalHudPacket.decode(huge));
        assertThrows(IllegalArgumentException.class, () -> LogicalHudPacket.decode(new byte[LogicalHudPacket.MAX_PACKET_BYTES + 1]));
    }

    @Test void wireDecoderRejectsAnExtraPayloadAfterTheEnvelope() {
        PacketByteBuf wire = new PacketByteBuf(Unpooled.buffer());
        try {
            new LogicalHudPacket(GameplayPosition.blocks(new SpaceId("unbound:the_nether"), BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO)).write(wire);
            wire.writeByte(1);
            assertThrows(IllegalArgumentException.class, () -> LogicalHudPacket.read(wire));
        } finally { wire.release(); }
    }
}
