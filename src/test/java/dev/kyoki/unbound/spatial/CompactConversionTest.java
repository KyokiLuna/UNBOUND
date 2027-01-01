package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.lang.management.ManagementFactory;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class CompactConversionTest {
    @Test void boundedDecimalConversionDoesNotRebuildRadixProducts() {
        var n = ExactInteger.parse("10^4120").subtract(ExactInteger.ONE);
        var expected = new BigInteger("9".repeat(4120));
        assertTrue(n.usesCompactDecimal());
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        long start = System.nanoTime();
        var result = n.toBigIntegerExact();
        long nanos = System.nanoTime() - start;
        long bytes = bean.getThreadAllocatedBytes(id) - before;
        assertEquals(expected, result);
        System.out.println("UNBOUND_COMPACT_CONVERSION bytes=" + bytes + " nanos=" + nanos);
        assertTrue(bytes < 4L * 1024 * 1024, "unexpected allocation for a 1.7 KiB result: " + bytes);
    }

    @Test void signedFractionalCoefficientsPreserveTheOriginalCompactOwner() throws Exception {
        for (int power : new int[]{4097, 4120, 8192, 16380}) {
            var expanded = new BigInteger("1" + "0".repeat(power));
            var compact = ExactInteger.TEN.pow(power);
            for (int sign : new int[]{-1, 1}) for (int divisor : new int[]{1, 3, 7, 512}) {
                var factor = BigInteger.valueOf(sign * 37);
                var d = BigInteger.valueOf(divisor);
                var expected = expanded.multiply(factor).subtract(BigInteger.valueOf(91)).divide(d);
                var value = compact.multiply(factor).subtract(BigInteger.valueOf(91)).divide(d);
                var original = encode(value);
                assertEquals(expected, value.toBigIntegerExact());
                var other = ExactInteger.of(expected);
                assertEquals(other, value);
                assertEquals(other.hashCode(), value.hashCode());
                assertArrayEquals(CoordinateIdentity.COMPACT_NUMERIC.digest(other),
                        CoordinateIdentity.COMPACT_NUMERIC.digest(value));
                assertArrayEquals(original, encode(value));
            }
        }
    }

    @Test void theWorkLimitCoversTheNumeratorBeforeDivision() {
        var power = DecimalPower.powerOfTen(BigInteger.valueOf(4120));
        int budget = 4 * 4120 + 2;
        assertTrue(power.tryMaterialize(budget - 1).isEmpty());
        assertEquals(BigInteger.TEN.pow(4120), power.tryMaterialize(budget).orElseThrow());
        assertTrue(power.add(BigInteger.valueOf(3)).tryMaterialize(budget).isEmpty());
        assertTrue(DecimalPower.powerOfTen(BigInteger.TEN.pow(100)).tryMaterialize(Integer.MAX_VALUE).isEmpty());
    }

    @Test void hugePositionsKeepTheExistingExactAdapterRefusal() {
        var power = ExactInteger.parse("10^(10^100)");
        assertThrows(ArithmeticException.class, power::toBigIntegerExact);
        assertEquals(ExactInteger.ONE, power.add(ExactInteger.ONE).subtract(power));
    }

    private static byte[] encode(ExactInteger n) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) { n.writeTo(output); }
        return bytes.toByteArray();
    }
}
