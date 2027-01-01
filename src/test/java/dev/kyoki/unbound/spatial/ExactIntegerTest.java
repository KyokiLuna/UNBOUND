package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class ExactIntegerTest {
    @Test void signedLeafBytesMatchIndependentEndpointsInBothDirections() throws Exception {
        for (int value = -32770; value <= 32769; value++)
            verifyDenseLeaf(BigInteger.valueOf(value));
        for (int bits : new int[]{7, 15, 23, 31, 39, 63, 127, 255, 4095}) {
            var edge = BigInteger.ONE.shiftLeft(bits);
            for (int sign : new int[]{1, -1}) {
                var center = edge.multiply(BigInteger.valueOf(sign));
                for (int i = -3; i <= 3; i++) {
                    var n = center.add(BigInteger.valueOf(i));
                    verifyDenseLeaf(n);
                    var raw = n.toByteArray();
                    var redundant = new byte[raw.length + 1];
                    redundant[0] = (byte)(n.signum() < 0 ? -1 : 0);
                    System.arraycopy(raw, 0, redundant, 1, raw.length);
                    var malformed = leafInput(redundant, redundant.length);
                    assertThrows(java.io.IOException.class, () -> ExactInteger.readRunStart(malformed, ExactInteger.of(n)));
                    var clipped = leafInput(raw, raw.length + 1);
                    assertThrows(java.io.IOException.class, () -> ExactInteger.readFrom(clipped));
                }
            }
        }
    }

    private static DataInputStream leafInput(byte[] signed, int length) throws Exception {
        var buf = new ByteArrayOutputStream();
        var out = new DataOutputStream(buf);
        out.writeByte(0);
        out.writeShort(length);
        out.write(signed);
        return new DataInputStream(new ByteArrayInputStream(buf.toByteArray()));
    }

    private static void verifyDenseLeaf(BigInteger n) throws Exception {
        var signed = n.toByteArray();
        var value = ExactInteger.of(n);
        assertArrayEquals(leafInput(signed, signed.length).readAllBytes(), encoded(value));
        var input = leafInput(signed, signed.length);
        assertEquals(n, ExactInteger.readFrom(input).toBigIntegerExact());
        assertEquals(-1, input.read());
        assertSame(value, ExactInteger.readRunStart(leafInput(signed, signed.length), value));
        assertEquals(value, ExactInteger.readRunStart(leafInput(signed, signed.length), value.add(ExactInteger.ONE)));
    }

    @Test void signedPaddingPreservesCanonicalPagesAcrossRootSplits() throws Exception {
        for (int width : new int[]{4097, 8191, 8192, 8193, 16384, 32769}) {
            var high = BigInteger.ONE.shiftLeft(width - 1);
            for (int gap : new int[]{0, 1, 255, 256, 257, width - 4097}) {
                var a = high.add(high.divide(BigInteger.valueOf(3))).add(BigInteger.valueOf(41));
                var b = high.shiftRight(gap).add(BigInteger.ONE.shiftLeft(265)).subtract(BigInteger.ONE);
                for (int signs = 0; signs < 4; signs++) {
                    var x = (signs & 1) == 0 ? a : a.negate();
                    var y = (signs & 2) == 0 ? b : b.negate();
                    var expected = x.add(y);
                    var sum = ExactInteger.of(x).add(ExactInteger.of(y));
                    assertEquals(expected, sum.toBigIntegerExact());
                    assertEquals(sum, ExactInteger.of(y).add(ExactInteger.of(x)));
                    assertArrayEquals(encoded(ExactInteger.of(expected)), encoded(sum));
                    assertEquals(ExactInteger.of(x), roundTrip(sum).subtract(ExactInteger.of(y)));
                }
            }
        }
    }

    @Test void localBorrowsFromSingleBitMagnitudesPreserveBothSigns() throws Exception {
        for (int bit : new int[]{4096, 4097, 4352, 8191, 8192, 8193, 16384}) {
            var high = BigInteger.ONE.shiftLeft(bit);
            for (var gap : java.util.List.of(BigInteger.ONE, BigInteger.valueOf(23),
                    BigInteger.ONE.shiftLeft(63), BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE))) {
                for (int sign : new int[]{-1, 1}) {
                    var source = ExactInteger.of(sign < 0 ? high.negate() : high);
                    var offset = ExactInteger.of(sign < 0 ? gap : gap.negate());
                    var result = source.add(offset);
                    var expected = sign < 0 ? gap.subtract(high) : high.subtract(gap);
                    assertEquals(expected, result.toBigIntegerExact());
                    assertArrayEquals(encoded(ExactInteger.of(expected)), encoded(result));
                    assertEquals(source, result.subtract(offset));
                }
            }
        }
    }

    @Test void highCancellationPreservesSignedPageAndRootBoundaries() throws Exception {
        var high = BigInteger.ONE.shiftLeft(32771).add(BigInteger.ONE.shiftLeft(32768));
        var x = ExactInteger.of(high);
        for (int bits : new int[]{1, 255, 256, 257, 4095, 4096, 4097, 8191, 8192, 8193, 16384, 16385, 32769}) {
            var top = BigInteger.ONE.shiftLeft(bits - 1);
            for (var residual : java.util.List.of(top, top.shiftLeft(1).subtract(BigInteger.ONE),
                    top.add(top.divide(BigInteger.valueOf(3))))) {
                var y = ExactInteger.of(high.subtract(residual));
                for (var expected : java.util.List.of(residual, residual.negate())) {
                    var actual = expected.signum() > 0 ? x.subtract(y) : y.subtract(x);
                    assertEquals(expected, actual.toBigIntegerExact());
                    assertArrayEquals(encoded(ExactInteger.of(expected)), encoded(actual));
                    assertEquals(actual, roundTrip(actual));
                }
            }
        }
    }

    @Test void radixArithmeticAgreesWithIndependentDenseOracleAcrossTheFastPath() throws Exception {
        BigInteger a=BigInteger.ONE.shiftLeft(5003).add(new BigInteger("123456789012345678901234567890"));
        BigInteger b=BigInteger.ONE.shiftLeft(4207).subtract(BigInteger.valueOf(79));
        ExactInteger x=ExactInteger.of(a),y=ExactInteger.of(b);
        assertEquals(a.add(b),x.add(y).toBigIntegerExact());
        assertEquals(a.subtract(b),x.subtract(y).toBigIntegerExact());
        assertEquals(b.subtract(a),y.subtract(x).toBigIntegerExact());
        assertEquals(a.multiply(BigInteger.valueOf(34)),x.multiply(ExactInteger.of(34)).toBigIntegerExact());
        assertEquals(a.shiftLeft(73),x.shiftLeft(73).toBigIntegerExact());
        assertEquals(a.negate().shiftRight(93),x.negate().shiftRight(93).toBigIntegerExact());
        assertEquals(x,roundTrip(x));
        assertEquals(x.hashCode(),roundTrip(x).hashCode());
        assertEquals(ExactInteger.of(a.negate()),x.negate());
    }

    @Test void addressesPastBigIntegerBitLengthRetainLocalGridAndBorrow() throws Exception {
        hugeAddress(ExactInteger.of(2147483648L));
        hugeAddress(ExactInteger.parse("10^100"));
    }

    private static void hugeAddress(ExactInteger exponent)throws Exception {
        ExactInteger power=ExactInteger.pow2(exponent),address=power.add(ExactInteger.of(37));
        assertTrue(power.bitLength().compareTo(ExactInteger.of(Integer.MAX_VALUE))>0);
        assertEquals(37,address.boundedDifference(power,-100,100));
        assertEquals(power,address.subtract(ExactInteger.of(37)));
        assertEquals(power, power.subtract(ExactInteger.ONE).add(ExactInteger.ONE));
        ExactInteger[] grid=address.floorDivRem(131072);
        assertEquals(ExactInteger.pow2(exponent.subtract(ExactInteger.of(17))),grid[0]);
        assertEquals(ExactInteger.of(37),grid[1]);
        ExactInteger[] negative=address.negate().floorDivRem(131072);
        assertEquals(grid[0].negate().subtract(ExactInteger.ONE),negative[0]);
        assertEquals(ExactInteger.of(131072-37),negative[1]);
        assertEquals(power.shiftLeft(1),power.add(power));
        assertEquals(address,roundTrip(address));
        assertEquals(address.hashCode(),roundTrip(address).hashCode());
        assertArrayEquals(encoded(address),encoded(roundTrip(address)));
        assertTrue(encoded(address).length<262144,"a symbolic address must not expand into its bit/digit count");
        assertThrows(ArithmeticException.class,address::toBigIntegerExact);
    }

    @Test void hugeOddStructureGridQuotientRemainsPagedAndExact() throws Exception {
        ExactInteger address=ExactInteger.parse("2^(10^100)+37");
        ExactInteger divisor=ExactInteger.of(34);
        ExactInteger[] qr=address.divideAndRemainder(divisor);
        assertEquals(ExactInteger.of(21),qr[1]);
        assertEquals(address,qr[0].multiply(divisor).add(qr[1]));
        assertEquals(qr[0],roundTrip(qr[0]));
        assertTrue(encoded(qr[0]).length<1048576,"periodic quotient pages must share repeated subtrees");
    }

    @Test void localOffsetPatchesRetainCanonicalIdentityThroughBorrowAndCarry() throws Exception {
        var random = new java.util.Random(4);
        for (int i = 0; i < 96; i++) {
            var pivot = BigInteger.ONE.shiftLeft(4096 + i * 13);
            var partial = new BigInteger(256, random);
            var address = i % 2 == 0 ? pivot.subtract(partial) : pivot.add(partial);
            if (i % 3 == 0) address = address.negate();
            long offset = i % 4 == 0 ? Long.MIN_VALUE : random.nextLong();
            var change = ExactInteger.of(offset);
            var base = ExactInteger.of(address);
            var expected = ExactInteger.of(address.add(BigInteger.valueOf(offset)));
            assertEquals(expected, base.add(change));
            assertEquals(expected, change.add(base));
            assertArrayEquals(encoded(expected), encoded(base.add(change)));
            assertArrayEquals(expected.canonicalDigest(), base.add(change).canonicalDigest());
        }
        var huge = ExactInteger.pow2(ExactInteger.of(2147483647L));
        var west = huge.subtract(ExactInteger.of(61_402));
        assertEquals(huge, west.add(ExactInteger.of(61_402)));
        assertEquals(west.negate(), huge.negate().add(ExactInteger.of(61_402)));
        var cell = GridMath.split(west, 16);
        assertEquals(6, cell.offset());
        assertEquals(west, cell.index().shiftLeft(4).add(ExactInteger.of(6)));
        assertThrows(ArithmeticException.class,
                () -> west.add(ExactInteger.of((1L << 32) + 6)).boundedDifference(west, -100, 100));
    }

    @Test void generalDivisionAndSquareRootDoNotFallBackToBigIntegerLimits() {
        ExactInteger divisor=ExactInteger.pow2(ExactInteger.of(4200)).add(ExactInteger.of(3));
        ExactInteger n=divisor.multiply(ExactInteger.of(9)).add(ExactInteger.of(7));
        ExactInteger[] qr=n.divideAndRemainder(divisor);
        assertEquals(ExactInteger.of(9),qr[0]);assertEquals(ExactInteger.of(7),qr[1]);
        assertEquals(ExactInteger.pow2(ExactInteger.of(5000)),ExactInteger.pow2(ExactInteger.of(10000)).sqrt());
    }

    @Test void globalInternerKeysDoNotOwnNumericGraphsStrongly()throws Exception {
        Class<?> key=java.util.Arrays.stream(ExactInteger.class.getDeclaredClasses()).filter(type->type.getSimpleName().equals("NodeKey")).findFirst().orElseThrow();
        for(String field:new String[]{"length","low","high"})
            assertEquals(java.lang.ref.WeakReference.class,key.getDeclaredField(field).getType(),"interner metadata must not retain a coordinate DAG between collections");
    }

    @Test void differentPagesWithTheSameDenseWidthShareOnlyWeakLookupMetadata() throws Exception {
        var high = BigInteger.ONE.shiftLeft(8192);
        var a = ExactInteger.of(high.add(BigInteger.ONE));
        var b = ExactInteger.of(high.add(BigInteger.TWO));
        var tree = ExactInteger.class.getDeclaredField("tree");
        tree.setAccessible(true);
        var left = tree.get(a);
        var right = tree.get(b);
        assertNotSame(left, right);
        var width = left.getClass().getDeclaredField("length");
        width.setAccessible(true);
        assertSame(width.get(left), width.get(right));
        var nodes = ExactInteger.class.getDeclaredField("NODES");
        nodes.setAccessible(true);
        synchronized (ExactInteger.class) {
            var table = (java.util.Map<?, ?>) nodes.get(null);
            Object first = null, second = null;
            for (var entry : table.entrySet()) {
                var node = ((java.lang.ref.WeakReference<?>) entry.getValue()).get();
                if (node == left) first = entry.getKey();
                if (node == right) second = entry.getKey();
            }
            assertNotNull(first);
            assertNotNull(second);
            for (var field : java.util.List.of("length", "high", "low")) {
                var part = first.getClass().getDeclaredField(field);
                part.setAccessible(true);
                var ref = assertInstanceOf(java.lang.ref.WeakReference.class, part.get(first));
                assertNotNull(ref.get());
                if (field.equals("low")) assertNotSame(ref, part.get(second));
                else assertSame(ref, part.get(second));
            }
        }
        assertEquals(high.add(BigInteger.ONE), roundTrip(a).toBigIntegerExact());
        assertEquals(high.add(BigInteger.TWO), roundTrip(b).toBigIntegerExact());
    }

    @Test void enormousOperandsWithABoundedQuotientDoNotScanEveryLogicalBit() {
        ExactInteger d=ExactInteger.pow2(ExactInteger.TEN.pow(100)).add(ExactInteger.of(37));
        ExactInteger numerator=d.shiftLeft(20).subtract(ExactInteger.of(17));
        var qr=numerator.divideAndRemainder(d);
        assertEquals(ExactInteger.of(1048575),qr[0]);assertEquals(d.subtract(ExactInteger.of(17)),qr[1]);
        var negative=numerator.negate().divideAndRemainder(d);
        assertEquals(qr[0].negate(),negative[0]);assertEquals(qr[1].negate(),negative[1]);
    }

    @Test void symbolicSyntaxAndCanonicalIdentityAgreeWithArithmetic() throws Exception {
        ExactInteger a=ExactInteger.parse("2^(2147483648)+37");
        ExactInteger b=ExactInteger.parse("37").add(ExactInteger.TWO.pow(ExactInteger.of(2147483648L)));
        assertEquals(a,b);assertEquals(a.hashCode(),b.hashCode());assertArrayEquals(encoded(a),encoded(b));
        assertEquals(a.negate().subtract(ExactInteger.of(19)),ExactInteger.parse("-2^(2147483648)-56"));
        assertTrue(a.summary(80).length()<=80);
    }

    @Test void integerExpressionsPreservePrecedenceAndRequireExactRootsAndQuotients() {
        var power = ExactInteger.parse("2^(10^100)");
        assertEquals(power, ExactInteger.parse("sqrt(2^(2*10^100))"));
        assertEquals(power, ExactInteger.parse("(2^(10^100)*37)/37"));
        assertEquals(ExactInteger.of(4), ExactInteger.parse("2 + 3*4 / 2 - (-6 % 5)"));
        assertEquals(ExactInteger.of(3), ExactInteger.parse("isqrt(15)"));
        assertThrows(ArithmeticException.class, () -> ExactInteger.parse("7/3"));
        assertThrows(ArithmeticException.class, () -> ExactInteger.parse("sqrt(2^(2*10^100+1))"));
        assertEquals(ExactInteger.of(15), ExactInteger.parse("TREE(3) % 16"));
        assertThrows(ArithmeticException.class, () -> ExactInteger.parse("TREE(3)/2 % 16"));
        assertEquals(ExactInteger.of(13), ExactInteger.parse("(TREE(3)-24 - TREE(3)) % 37"));
    }

    @Test void modulusOfVeryWideRadixValuesAgreesWithIndependentModularExponentiation() {
        var exponent = BigInteger.TEN.pow(100);
        var modulus = new BigInteger("100000000000000000000000000000000000000000000000000000000003");
        var value = ExactInteger.pow2(ExactInteger.of(exponent)).subtract(ExactInteger.of(61_402));
        var expected = BigInteger.TWO.modPow(exponent, modulus).subtract(BigInteger.valueOf(61_402)).mod(modulus);
        assertEquals(ExactInteger.of(expected), value.mod(modulus));
        assertEquals(ExactInteger.of(expected.negate().mod(modulus)), value.negate().mod(modulus));
    }

    private static byte[] encoded(ExactInteger value)throws Exception {
        var bytes=new ByteArrayOutputStream();value.writeTo(new DataOutputStream(bytes));return bytes.toByteArray();
    }
    private static ExactInteger roundTrip(ExactInteger value)throws Exception {
        return ExactInteger.readFrom(new DataInputStream(new ByteArrayInputStream(encoded(value))));
    }
}
