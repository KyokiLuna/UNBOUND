package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SpaceId;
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
                assertEquals(new BigDecimal("0.875"), received.position().x().fraction());
                assertEquals(new BigDecimal("0.75"), received.position().y().fraction());
                assertEquals(new BigDecimal("0.5"), received.position().z().fraction());
                assertFalse(wire.isReadable());
                assertArrayEquals(sent.encode(), received.encode());
                assertEquals("X " + exact.displayX(), received.displayLines().get(1));
                assertEquals("Y " + exact.displayY(), received.displayLines().get(2));
            } finally { wire.release(); }
        }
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
