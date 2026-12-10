package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class CompactCoordinateTest {
    private static final String GOOGOLPLEX = "10^(10^100)";
    private static final BigInteger EXPONENT = BigInteger.TEN.pow(100);

    @Test void compactPowerSupportsExactSignedCarriesAndGridArithmetic() {
        var p = ExactInteger.parse(GOOGOLPLEX);
        assertEquals(p, ExactInteger.parse("2*5*10^(10^100-1)"));
        assertEquals(p, p.subtract(ExactInteger.ONE).add(ExactInteger.ONE));
        assertEquals(19, p.add(ExactInteger.of(19)).boundedDifference(p, -32, 32));
        assertEquals(ExactInteger.of(13), p.add(ExactInteger.of(13)).subtract(p));
        for (int width : new int[]{8, 16, 32, 37, 192, 384, 131_072, 1_048_576}) {
            var modulus = BigInteger.valueOf(width);
            for (int sign : new int[]{-1, 1}) {
                var position = (sign < 0 ? p.negate() : p).subtract(ExactInteger.of(7));
                var expected = BigInteger.TEN.modPow(EXPONENT, modulus)
                        .multiply(BigInteger.valueOf(sign)).subtract(BigInteger.valueOf(7)).mod(modulus);
                var cell = GridMath.split(position, width);
                assertEquals(expected.intValueExact(), cell.offset());
                assertEquals(cell.offset(), GridMath.floorOffset(position, width));
                assertEquals(position, cell.index().multiply(ExactInteger.of(width)).add(ExactInteger.of(cell.offset())));
            }
        }
        assertEquals(p, ExactInteger.parse("sqrt(" + GOOGOLPLEX + ")").pow(2));
        assertEquals(ExactInteger.parse(GOOGOLPLEX + "/8"), p.shiftRight(3));
        assertEquals(p.negate().subtract(ExactInteger.ONE).shiftRight(3), p.negate().shiftRight(3).subtract(ExactInteger.ONE));
    }

    @Test void compactCodecAndBoundedProjectionKeepTheNumericValue() throws IOException {
        var p = ExactInteger.parse(GOOGOLPLEX);
        var value = p.negate().subtract(ExactInteger.ONE).shiftRight(5);
        var bytes = new ByteArrayOutputStream();
        value.writeTo(new DataOutputStream(bytes));
        assertTrue(bytes.size() < 200, "the exponent and local offset fit a compact record");
        var input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(value, ExactInteger.readFrom(input));
        assertEquals(-1, input.read());

        var overworld = new SpaceId("unbound:overworld");
        var nether = new SpaceId("unbound:the_nether");
        var position = GameplayPosition.blocks(overworld, p.subtract(ExactInteger.ONE), ExactInteger.of(80), p.negate().add(ExactInteger.of(8)))
                .offset(new PhysicalPosition(0.5, 0.25, 0.75));
        var axis = p.divide(ExactInteger.of(LogicalAxis.SECTOR_BLOCKS));
        assertEquals(new PhysicalPosition(-0.5, 80.25, 8.75), position.project(axis, ExactInteger.ZERO, axis.negate()));
        assertEquals(position, PortalScaling.toOverworld(PortalScaling.toNether(position, nether), overworld));
    }

    @Test void compactAndMaterializedValuesCompareNumericallyAndExportExactDigits() throws IOException {
        var p = ExactInteger.parse("10^4300");
        var nativePower = BigInteger.TEN.pow(4300);
        var radix = ExactInteger.of(nativePower);
        assertEquals(radix, p);
        assertEquals(radix.hashCode(), p.hashCode());
        assertArrayEquals(CoordinateIdentity.COMPACT_NUMERIC.digest(radix), CoordinateIdentity.COMPACT_NUMERIC.digest(p));
        assertArrayEquals(CoordinateIdentity.COMPACT_NUMERIC.digest(radix.negate()), CoordinateIdentity.COMPACT_NUMERIC.digest(p.negate()));
        var space = new SpaceId("unbound:overworld");
        assertEquals(LogicalAnvilAddress.regionDigest(new LogicalRegionKey(space, radix, radix.negate()), CoordinateIdentity.COMPACT_NUMERIC),
                LogicalAnvilAddress.regionDigest(new LogicalRegionKey(space, p, p.negate()), CoordinateIdentity.COMPACT_NUMERIC));
        assertTrue(p.add(ExactInteger.ONE).compareTo(radix) > 0);
        assertTrue(p.subtract(ExactInteger.ONE).compareTo(radix) < 0);
        var quotient = p.subtract(ExactInteger.ONE).divide(ExactInteger.of(3));
        var text = new StringWriter();
        quotient.writeExactText(text);
        assertEquals(nativePower.subtract(BigInteger.ONE).divide(BigInteger.valueOf(3)).toString(), text.toString());
    }

    @Test void decimalExportCanBeginAtAstronomicalMagnitudeWithoutAllocatingItsDigits() {
        var value = ExactInteger.parse(GOOGOLPLEX).subtract(ExactInteger.ONE);
        var prefix = new StringBuilder();
        var cancelled = new IOException("stop after the first page");
        var writer = new Writer() {
            @Override public void write(char[] digits, int start, int count) throws IOException {
                prefix.append(digits, start, Math.min(count, 24));
                throw cancelled;
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        assertSame(cancelled, assertThrows(IOException.class, () -> value.writeExactText(writer)));
        assertEquals("9".repeat(24), prefix.toString());
    }

    @Test void remoteMixedMagnitudesAreRejectedBeforeFormingWideDifferences() {
        var space = new SpaceId("unbound:overworld");
        var compact = ExactInteger.parse(GOOGOLPLEX);
        var radix = ExactInteger.pow2(ExactInteger.of(EXPONENT));
        var first = GameplayPosition.blocks(space, compact, ExactInteger.of(80), ExactInteger.ZERO);
        var remote = GameplayPosition.blocks(space, radix, ExactInteger.of(80), ExactInteger.ZERO);
        assertFalse(LogicalProximity.within(first, remote, 128));
        var frame = new SimulationOrigin(space, first.x().sector(), first.z().sector());
        assertThrows(IllegalArgumentException.class,
                () -> NativePositionProjection.project(frame, new LogicalPosition(space, remote.x(), 80, remote.z())));
    }
}
