package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ExactDecimalTest {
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
