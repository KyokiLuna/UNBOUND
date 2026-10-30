package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PortalScalingTest {
    private static final SpaceId OVERWORLD = new SpaceId("unbound:overworld"), NETHER = new SpaceId("unbound:the_nether");

    @Test void oneHundredThousandExactSignedThreeAxisAddressesRoundTripBothWays() {
        Random random = new Random(0x8c0ffeeL);
        for (int i = 0; i < 100_000; i++) {
            int bits = switch (i % 5) { case 0 -> 1; case 1 -> 20; case 2 -> 40; case 3 -> 100; default -> 334; };
            var x = new BigInteger(bits, random).multiply(random.nextBoolean() ? BigInteger.ONE : BigInteger.ONE.negate());
            var y = new BigInteger(bits, random).multiply(random.nextBoolean() ? BigInteger.ONE : BigInteger.ONE.negate());
            var z = new BigInteger(bits, random).multiply(random.nextBoolean() ? BigInteger.ONE : BigInteger.ONE.negate());
            var fraction = BigDecimal.valueOf(random.nextInt(256)).divide(BigDecimal.valueOf(256));
            var position = new GameplayPosition(OVERWORLD, LogicalAxis.ofBlock(x, fraction), LogicalVerticalAxis.ofBlock(y, fraction), LogicalAxis.ofBlock(z, fraction));
            var nether = PortalScaling.toNether(position, NETHER);
            assertEquals(position, PortalScaling.toOverworld(nether, OVERWORLD), "division retains every fractional remainder for sample " + i);
            assertSame(position.y(), nether.y(), "Nether scaling must never alter logical Y");
            var expanded = PortalScaling.toOverworld(position, NETHER);
            assertEquals(position, PortalScaling.toNether(expanded, OVERWORLD), "multiplication/division retains sample " + i);
        }
    }

    @Test void negativeDivisionUsesCanonicalFloorAndRetainsOneEighth() {
        var position = GameplayPosition.blocks(OVERWORLD, BigInteger.ONE.negate(), BigInteger.TEN.pow(100), BigInteger.valueOf(-9));
        var actual = PortalScaling.toNether(position, NETHER);
        assertEquals(BigInteger.ONE.negate(), actual.x().absoluteBlock().toBigIntegerExact());
        assertEquals(new BigDecimal("0.875"), actual.x().fraction().toBigDecimalExact());
        assertEquals(BigInteger.valueOf(-2), actual.z().absoluteBlock().toBigIntegerExact());
        assertEquals(new BigDecimal("0.875"), actual.z().fraction().toBigDecimalExact());
        assertEquals(position, PortalScaling.toOverworld(actual, OVERWORLD));
    }
}
