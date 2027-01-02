package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ExactDecimalTest {
    @Test void contiguousRunBoundariesStaySharedThroughParseShiftAndBinaryRoundTrip() throws Exception {
        var value = ExactDecimal.parse("5." + "12".repeat(35000));
        var bytes = new ByteArrayOutputStream();
        value.writeTo(new DataOutputStream(bytes));
        var encoded = bytes.toByteArray();
        var read = ExactDecimal.readFrom(new DataInputStream(new ByteArrayInputStream(encoded)));
        var shifted = read.subtract(ExactDecimal.of(6));
        assertEquals(ExactInteger.of(-1), shifted.floor());
        assertEquals(value, read);
        assertEquals(value, shifted.add(ExactDecimal.of(6)));
        for (var point : new ExactDecimal[]{value, read, shifted}) {
            var runs = point.digitRuns();
            assertEquals(70000, runs.size());
            assertThrows(UnsupportedOperationException.class, runs::clear);
            for (int i = 1; i < runs.size(); i++) assertSame(runs.get(i-1).end(), runs.get(i).start());
        }
        assertSame(read.digitRuns(), shifted.digitRuns());
        bytes.reset();
        read.writeTo(new DataOutputStream(bytes));
        assertArrayEquals(encoded, bytes.toByteArray());
    }

    @Test void sharingAnEndpointCannotAcceptMalformedRuns() throws IOException {
        for (String defect : new String[]{"redundant", "overlap", "unmerged", "empty", "zero", "named"}) {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeByte(0);
                ExactInteger.ZERO.writeTo(out);
                out.writeBoolean(true);
                ExactInteger.ONE.writeTo(out);
                ExactInteger.TWO.writeTo(out);
                out.writeByte(3);
                out.writeBoolean(true);
                switch (defect) {
                    case "redundant" -> out.write(new byte[]{0, 0, 2, 0, 2});
                    case "overlap" -> ExactInteger.ONE.writeTo(out);
                    case "named" -> ExactInteger.parse("TREE(3)").writeTo(out);
                    default -> ExactInteger.TWO.writeTo(out);
                }
                ExactInteger.of(defect.equals("empty") ? 2 : 3).writeTo(out);
                out.writeByte(defect.equals("unmerged") ? 3 : defect.equals("zero") ? 0 : 4);
                out.writeBoolean(false);
            }
            var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
            assertThrows(IOException.class, () -> ExactDecimal.readFrom(in), defect);
        }
    }

    @Test void aRemoteDigitDecidesOrderingAtTheShorterRunEnd() {
        var last = ExactDecimal.parse("1e-(10^100)");
        var below = ExactDecimal.ONE.subtract(last);
        var lower = ExactDecimal.ONE.subtract(last.multiplySmall(2));
        assertTrue(below.compareTo(lower) > 0);
        assertTrue(lower.compareTo(below) < 0);
        assertTrue(below.compareTo(ExactDecimal.ONE.subtract(last.divideSmall(10))) < 0);
        assertEquals(last, below.subtract(lower));
        assertEquals(below, lower.add(last));
    }

    @Test void comparingAdjacentAndGappedRunsMatchesIndependentDecimalOrdering() {
        for (String a : new String[]{"0", ".1", ".11", ".1101", ".112", ".119", ".101", ".099", ".121", ".1222", ".123", ".12220001"}) {
            for (String b : new String[]{".1", ".11", ".111", ".12", ".122", ".1221", ".123", ".009", ".1001", ".110101"}) {
                for (String sign : new String[]{"", "-"}) {
                    var x = new BigDecimal(sign + a);
                    var y = new BigDecimal(sign + b);
                    int expected = Integer.signum(x.compareTo(y));
                    var left = ExactDecimal.of(x);
                    var right = ExactDecimal.of(y);
                    assertEquals(expected, Integer.signum(left.compareTo(right)));
                    assertEquals(-expected, Integer.signum(right.compareTo(left)));
                }
            }
        }
    }

    @Test void independentSmallDecimalOracleCoversArithmeticCarryBorrowAndRounding() {
        var random=new Random(78101);
        for(int i=0;i<400;i++) {
            BigDecimal a=BigDecimal.valueOf(random.nextInt(2000001)-1000000,random.nextInt(7));
            BigDecimal b=BigDecimal.valueOf(random.nextInt(2000001)-1000000,random.nextInt(7));
            ExactDecimal x=ExactDecimal.of(a),y=ExactDecimal.of(b);
            equal(a.add(b),x.add(y));equal(a.subtract(b),x.subtract(y));
            equal(a.multiply(b),x.multiply(y));equal(a.negate(),x.negate());
            for(int factor:new int[]{-125,-8,-1,1,2,8,125,Integer.MAX_VALUE})equal(a.multiply(BigDecimal.valueOf(factor)),x.multiplySmall(factor));
            for(int divisor:new int[]{-125,-8,-1,1,2,8,125})equal(a.divide(BigDecimal.valueOf(divisor)),x.divideSmall(divisor));
            for(var mode:RoundingMode.values())if(mode!=RoundingMode.UNNECESSARY)equal(a.setScale(2,mode),x.setScale(2,mode));
            assertEquals(Integer.signum(a.compareTo(b)),Integer.signum(x.compareTo(y)));
            assertEquals(a.setScale(0,RoundingMode.FLOOR).toBigIntegerExact(),x.floor().toBigIntegerExact());
        }
    }

    @Test void reverseProductsMatchSignedBytesAcrossCarryAndBorrowGaps() throws IOException {
        for (String digits : new String[]{"0", "8", "0.00010008", "0.0099999999999000000000000008",
                "2.123333333333333000000009", "6.2222222200000000011111111", "77.99999999999999999999"}) {
            for (String sign : new String[]{"", "-"}) {
                var source = new BigDecimal(sign + digits);
                var value = ExactDecimal.of(source);
                for (int factor : new int[]{0, 1, -1, 8, -8, 10, 125, -1024, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                    var reference = source.multiply(BigDecimal.valueOf(factor));
                    var product = value.multiplySmall(factor);
                    equal(reference, product);
                    var expected = new ByteArrayOutputStream();
                    ExactDecimal.of(reference).writeTo(new DataOutputStream(expected));
                    var actual = new ByteArrayOutputStream();
                    product.writeTo(new DataOutputStream(actual));
                    assertArrayEquals(expected.toByteArray(), actual.toByteArray(), source + " * " + factor);
                }
            }
        }
        for (var scale : new ExactInteger[]{ExactInteger.of(Integer.MAX_VALUE), ExactInteger.of(2147483648L),
                ExactInteger.TEN.pow(100)}) {
            var tiny = ExactDecimal.ONE.scaleByPowerOfTen(scale.negate());
            var gap = ExactDecimal.ONE.subtract(tiny);
            assertEquals(ExactDecimal.of(8).subtract(ExactDecimal.of(8).scaleByPowerOfTen(scale.negate())),
                    gap.multiplySmall(8));
            assertEquals(ExactDecimal.of(-8).add(ExactDecimal.of(8).scaleByPowerOfTen(scale.negate())),
                    gap.multiplySmall(-8));
            assertEquals(ExactDecimal.of(Integer.MIN_VALUE).scaleByPowerOfTen(scale.negate()),
                    tiny.multiplySmall(Integer.MIN_VALUE));
        }
    }

    @Test void orderedDivisionPreservesCanonicalBytesAcrossGapsAndStableRemainders() throws IOException {
        var tail = ExactDecimal.ONE.divideSmall(8).digitRuns();
        assertEquals(3, tail.size());
        assertSame(tail.get(0).end(), tail.get(1).start());
        assertSame(tail.get(1).end(), tail.get(2).start());
        for (String digits : new String[]{"0", "7", "0.00010008", "6.444444444400000001",
                "12.333333333399999999990001", "77.00000000000000000000000000999999"}) {
            for (String sign : new String[]{"", "-"}) {
                var source = new BigDecimal(sign + digits);
                var value = ExactDecimal.of(source);
                for (int divisor : new int[]{1, 2, -8, 125, 1024, 1 << 30, 1_220_703_125, Integer.MIN_VALUE}) {
                    var reference = source.divide(BigDecimal.valueOf(divisor));
                    var quotient = value.divideSmall(divisor);
                    equal(reference, quotient);
                    var expected = new ByteArrayOutputStream();
                    ExactDecimal.of(reference).writeTo(new DataOutputStream(expected));
                    var actual = new ByteArrayOutputStream();
                    quotient.writeTo(new DataOutputStream(actual));
                    assertArrayEquals(expected.toByteArray(), actual.toByteArray(), source + " / " + divisor);
                }
            }
        }
    }

    @Test void unlimitedFractionalRunsStayCompactThroughAdditionBorrowAndPortalScaling() throws Exception {
        for(ExactInteger scale:new ExactInteger[]{ExactInteger.of(2147483648L),ExactInteger.TEN.pow(100)}) {
            ExactDecimal tiny=ExactDecimal.ONE.scaleByPowerOfTen(scale.negate());
            ExactDecimal half=ExactDecimal.parse(".5"),sum=half.add(tiny),below=ExactDecimal.ONE.subtract(tiny);
            assertEquals(scale,tiny.scaleExact());assertTrue(tiny.signum()>0);
            assertEquals(ExactDecimal.ONE,tiny.scaleByPowerOfTen(scale));
            assertEquals(tiny,sum.subtract(half));assertEquals(tiny,ExactDecimal.ONE.subtract(below));
            assertEquals(sum,sum.divideSmall(8).multiplySmall(8));
            assertEquals(below,below.divideSmall(8).multiplySmall(8));
            assertEquals(tiny,tiny.negate().negate());
            assertEquals(ExactInteger.ONE.negate(),tiny.negate().floor());
            assertEquals(half.multiply(half).add(tiny).add(tiny.multiply(tiny)),sum.multiply(sum));
            var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){sum.writeTo(out);below.writeTo(out);tiny.negate().writeTo(out);}
            assertTrue(bytes.size()<4096,"huge decimal positions are a few compact exact run indexes");
            try(var in=new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))){assertEquals(sum,ExactDecimal.readFrom(in));assertEquals(below,ExactDecimal.readFrom(in));assertEquals(tiny.negate(),ExactDecimal.readFrom(in));assertEquals(-1,in.read());}
        }
    }

    @Test void hugeSparseIntegerAndTinyFractionCancelWithoutDecimalizingTheInteger() {
        ExactInteger enormous=ExactInteger.pow2(ExactInteger.TEN.pow(100));
        ExactDecimal tiny=ExactDecimal.ONE.scaleByPowerOfTen(ExactInteger.TEN.pow(100).negate());
        ExactDecimal whole=ExactDecimal.of(enormous),sum=whole.add(tiny);
        assertEquals(enormous,sum.floor());assertEquals(tiny,sum.subtract(whole));
        assertEquals(sum,sum.divideSmall(8).multiplySmall(8));
        assertEquals(1<<29,whole.ratioScaledTo(whole.multiplySmall(2),1<<30));
    }

    @Test void boundedRatioPreservesOneLsbDifferencesBelowHalfPrecision() {
        ExactDecimal tiny=ExactDecimal.parse("1e-(10^100)");
        ExactDecimal half=ExactDecimal.parse(".5");int grid=1<<30;
        assertEquals((1<<29)-1,half.subtract(tiny).ratioScaledTo(ExactDecimal.ONE,grid));
        assertEquals(1<<29,half.add(tiny).ratioScaledTo(ExactDecimal.ONE,grid));
        assertEquals(-((1<<29)-1),half.subtract(tiny).negate().ratioScaledTo(ExactDecimal.ONE,grid));
    }

    @Test void nativeDoubleConversionUsesStickyTailAtBinaryMidpoints() {
        ExactDecimal tiny=ExactDecimal.parse("1e-(10^100)");
        BigDecimal midpoint=new BigDecimal(1.0).add(new BigDecimal(Math.nextUp(1.0))).divide(BigDecimal.valueOf(2));
        ExactDecimal exact=ExactDecimal.of(midpoint);
        assertEquals(1.0,exact.doubleValue());
        assertEquals(Math.nextUp(1.0),exact.add(tiny).doubleValue());
        assertEquals(1.0,exact.subtract(tiny).doubleValue());
        BigDecimal zeroMidpoint=new BigDecimal(Double.MIN_VALUE).divide(BigDecimal.valueOf(2));
        assertEquals(Double.MIN_VALUE,ExactDecimal.of(zeroMidpoint).add(tiny).doubleValue());
        assertEquals(0.0,ExactDecimal.of(zeroMidpoint).subtract(tiny).doubleValue());
    }

    @Test void streamingParserAndExactRationalFallbackRetainValues() throws Exception {
        String text=".50000000000000000000000001e-"+ExactInteger.TEN.pow(100).summary(200);
        assertEquals(ExactDecimal.parse(text),ExactDecimal.parse(new StringReader(text)));
        ExactDecimal third=ExactDecimal.ONE.divide(ExactDecimal.of(3));
        assertEquals(ExactDecimal.ONE,third.multiplySmall(3));
        assertEquals(ExactInteger.ZERO,third.floor());
        equal(new BigDecimal(".33"),third.setScale(2,RoundingMode.DOWN));
    }

    @Test void exportWritesCompletePagedDigitsSparseFractionsAndNamedChartOffsets() throws Exception {
        var integer = java.math.BigInteger.ONE.shiftLeft(6900).subtract(java.math.BigInteger.valueOf(37));
        var coordinate = ExactDecimal.of(integer.negate()).subtract(ExactDecimal.parse("1e-8300"));
        var out = new java.io.StringWriter();
        coordinate.writeExactText(out);
        assertEquals("-" + integer + "." + "0".repeat(8299) + "1", out.toString());
        out.getBuffer().setLength(0);
        ExactDecimal.ONE.divide(ExactDecimal.of(3)).writeExactText(out);
        assertEquals("1/3", out.toString());
        out.getBuffer().setLength(0);
        ExactDecimal.of(ExactInteger.parse("TREE(3)-37")).add(ExactDecimal.parse("0.5")).writeExactText(out);
        assertEquals("TREE(3)-36.5", out.toString());
    }

    private static void equal(BigDecimal expected,ExactDecimal actual) {
        assertEquals(0,expected.compareTo(actual.toBigDecimalExact()),()->expected+" vs "+actual);
    }
}
