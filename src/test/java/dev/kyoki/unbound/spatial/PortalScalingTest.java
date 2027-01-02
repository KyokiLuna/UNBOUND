package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PortalScalingTest {
    private static final SpaceId OVERWORLD = new SpaceId("unbound:overworld"), NETHER = new SpaceId("unbound:the_nether");

    @Test void orderedNetherDivisionSharesEndpointsAndMatchesIndependentLongDivision() {
        // 0.12 / 8 = 0.015. Each further pair shifts that value two places.
        var input = ExactDecimal.parse("0." + "12".repeat(35000));
        var expected = ExactDecimal.parse("0.0" + "15".repeat(35000));
        var point = new GameplayPosition(OVERWORLD, LogicalAxis.ofBlock(ExactInteger.of(-8), input),
                LogicalVerticalAxis.ofBlock(ExactInteger.ONE, input), LogicalAxis.ofBlock(ExactInteger.of(8), input));
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long start = bean.getCurrentThreadAllocatedBytes();
        var result = PortalScaling.toNether(point, NETHER);
        long bytes = bean.getCurrentThreadAllocatedBytes() - start;
        System.out.println("UNBOUND_ORDERED_NETHER bytes=" + bytes);
        assertTrue(bytes < 8_000_000L, "Nether division allocated " + bytes);
        assertSame(point.y(), result.y());
        assertEquals(ExactInteger.ONE.negate(), result.x().absoluteBlock());
        assertEquals(ExactInteger.ONE, result.z().absoluteBlock());
        for (var axis : new LogicalAxis[]{result.x(), result.z()}) {
            assertEquals(expected, axis.fraction());
            var runs = axis.fraction().digitRuns();
            assertEquals(70000, runs.size());
            for (int i = 1; i < runs.size(); i++) {
                assertSame(runs.get(i - 1).end(), runs.get(i).start());
                assertSame(input.digitRuns().get(i).end(), runs.get(i).start());
            }
        }
        assertEquals(point, PortalScaling.toOverworld(result, OVERWORLD));
        assertEquals(result, CoordinateText.paste(CoordinateText.command(result), point, -1));
    }

    @Test void orderedOverworldProductReusesDigitBoundariesAndPreservesBothSigns() {
        // Each 0.015 contributes 0.12 after multiplication, shifted by multiples of two digits.
        var fraction = ExactDecimal.parse("0.0" + "15".repeat(35_000));
        var point = new GameplayPosition(NETHER, LogicalAxis.ofBlock(ExactInteger.ONE.negate(), fraction),
                LogicalVerticalAxis.ofBlock(ExactInteger.ONE, fraction), LogicalAxis.ofBlock(ExactInteger.ONE, fraction));
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long start = bean.getCurrentThreadAllocatedBytes();
        var result = PortalScaling.toOverworld(point, OVERWORLD);
        long bytes = bean.getCurrentThreadAllocatedBytes() - start;
        System.out.println("UNBOUND_ORDERED_OVERWORLD bytes=" + bytes);
        assertTrue(bytes < 8_000_000L, "Overworld multiplication allocated " + bytes);
        assertSame(point.y(), result.y());
        assertEquals(ExactInteger.of(-8), result.x().absoluteBlock());
        assertEquals(ExactInteger.of(8), result.z().absoluteBlock());
        var expected = ExactDecimal.parse("0." + "12".repeat(35_000));
        for (var axis : new LogicalAxis[]{result.x(), result.z()}) {
            assertEquals(expected, axis.fraction());
            var runs = axis.fraction().digitRuns();
            assertEquals(70_000, runs.size());
            for (int i = 1; i < runs.size(); i++) {
                assertSame(runs.get(i - 1).end(), runs.get(i).start());
                assertSame(fraction.digitRuns().get(i - 1).start(), runs.get(i).start());
            }
        }
        assertEquals(point, PortalScaling.toNether(result, NETHER));
        assertEquals(result, CoordinateText.paste(CoordinateText.command(result), point, -1));
    }

    @Test void signedCompactEdgesRetainThirdsAndFloorOwnershipThroughBothScalesAndPaste() {
        for (var edge : new String[]{"2^63", "2^4096", "10^4120", "2^65538"}) {
            int power = Integer.parseInt(edge.substring(edge.indexOf('^') + 1));
            var magnitude = (edge.startsWith("10") ? BigInteger.TEN : BigInteger.TWO).pow(power);
            for (int offset = -9; offset <= 9; offset++) {
                var base = ExactInteger.parse(edge).add(ExactInteger.of(offset));
                var n = magnitude.add(BigInteger.valueOf(offset));
                var point = new GameplayPosition(OVERWORLD, LogicalAxis.ofBlock(base, ExactDecimal.ONE.divideSmall(3)),
                        LogicalVerticalAxis.ofBlock(base, ExactDecimal.of(5).divideSmall(7)),
                        LogicalAxis.ofBlock(base.negate(), ExactDecimal.of(2).divideSmall(3)));
                var down = PortalScaling.toNether(point, NETHER);
                var up = PortalScaling.toOverworld(point, NETHER);
                for (var scaled : new GameplayPosition[]{down, up}) {
                    int factor = scaled == down ? 1 : 8, denominator = scaled == down ? 24 : 3;
                    checkThird(scaled.x(), n, 1, factor, denominator);
                    checkThird(scaled.z(), n.negate(), 2, factor, denominator);
                    assertSame(point.y(), scaled.y());
                    assertEquals(NETHER, scaled.space());
                    assertEquals(scaled, CoordinateText.paste(CoordinateText.command(scaled), point, -1));
                }
                assertEquals(point, PortalScaling.toOverworld(down, OVERWORLD));
                assertEquals(point, PortalScaling.toNether(up, OVERWORLD));
            }
        }
    }

    private static void checkThird(LogicalAxis actual, BigInteger floor, int thirds, int factor, int denominator) {
        var numerator = floor.multiply(BigInteger.valueOf(3)).add(BigInteger.valueOf(thirds)).multiply(BigInteger.valueOf(factor));
        var divisor = BigInteger.valueOf(denominator);
        var remainder = numerator.mod(divisor);
        assertEquals(numerator.subtract(remainder).divide(divisor), actual.absoluteBlock().toBigIntegerExact());
        assertEquals(ExactDecimal.of(remainder), actual.fraction().multiplySmall(denominator));
    }

    @Test void localRemaindersEnterTheFractionScanWithoutWholeDivision() {
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var source = GameplayPosition.blocks(OVERWORLD, BigInteger.ONE.negate(), BigInteger.TWO, BigInteger.valueOf(15));
        var values = new GameplayPosition[1024];
        var expected = CoordinateText.parse(NETHER, "-0.125", "2", "1.875");
        for (int round = 0; round < 3; round++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < values.length; i++) values[i] = PortalScaling.toNether(source, NETHER);
            long allocated = bean.getCurrentThreadAllocatedBytes() - before;
            for (var value : values) assertEquals(expected, value);
            System.out.println("UNBOUND_BLOCK_EIGHTHS bytes per position=" + allocated / values.length);
            if (round == 2) assertTrue(allocated < 2048L * values.length, "whole block split allocated " + allocated);
        }
    }

    @Test void sparseEighthsCrossTheCompactSectorFoldWithExactOwners() {
        // Dividing 10^e by a 2^17 sector and then by eight subtracts twenty
        // decimal places. The compact power folds at exponent 4096.
        var tiny = ExactDecimal.parse("1e-2147483649");
        var tinyEighth = ExactDecimal.parse("125e-2147483652");
        var y = LogicalVerticalAxis.ofBlock(ExactInteger.of(-17), tiny);
        for (int exponent : new int[]{4113, 4114, 4115, 4116, 4117, 4120}) {
            var compact = ExactInteger.parse("10^" + exponent);
            var reference = BigInteger.TEN.pow(exponent);
            for (int offset = -8; offset <= 8; offset++) {
                var x = compact.add(ExactInteger.of(offset));
                var position = new GameplayPosition(OVERWORLD, LogicalAxis.ofBlock(x, tiny), y,
                        LogicalAxis.ofBlock(x.negate(), tiny));
                var scaled = PortalScaling.toNether(position, NETHER);
                var expectedX = reference.add(BigInteger.valueOf(offset));
                var expected = new GameplayPosition(NETHER, expectedEighth(expectedX, tinyEighth), y,
                        expectedEighth(expectedX.negate(), tinyEighth));
                assertEquals(expected, scaled);
                assertSame(y, scaled.y());
                var pasted = CoordinateText.paste(CoordinateText.command(scaled), position, -1);
                assertEquals(expected, pasted);
                assertEquals(position, PortalScaling.toOverworld(pasted, OVERWORLD));
                var key = LogicalSectionKey.containing(expected);
                var actual = LogicalSectionKey.containing(pasted);
                assertEquals(key, actual);
                assertEquals(key.hashCode(), actual.hashCode());
                assertEquals(LogicalAnvilAddress.regionDigest(key.column().regionAddress().region(), CoordinateIdentity.COMPACT_NUMERIC),
                        LogicalAnvilAddress.regionDigest(actual.column().regionAddress().region(), CoordinateIdentity.COMPACT_NUMERIC));
            }
        }
    }

    private static LogicalAxis expectedEighth(BigInteger floor, ExactDecimal tinyEighth) {
        var eighths = floor.mod(BigInteger.valueOf(8));
        var fraction = new BigDecimal(eighths).divide(BigDecimal.valueOf(8));
        return LogicalAxis.ofBlock(floor.shiftRight(3), ExactDecimal.of(fraction).add(tinyEighth));
    }

    @Test void independentlyConstructedGoogolplexEighthsSelectTheSameSectionsAndRegions() {
        // 10^e / 8 = 125 × 10^(e-3). Build the expected address without a
        // division, then approach each region boundary from either side.
        var magnitude = ExactInteger.parse("10^(10^100)");
        var eighth = ExactInteger.parse("125*10^(10^100-3)");
        for (int sign : new int[]{1, -1}) {
            var full = sign > 0 ? magnitude : magnitude.negate();
            var reduced = sign > 0 ? eighth : eighth.negate();
            var base = GameplayPosition.blocks(OVERWORLD, full, full.negate(), full.negate());
            var mapped = GameplayPosition.blocks(NETHER, reduced, full.negate(), reduced.negate());
            for (int edge : new int[]{-512, 0, 512}) {
                for (int step : new int[]{-1, 0, 1, 0, -1}) {
                    double local = edge + step / 32.0;
                    var at = base.offset(new PhysicalPosition(local * 8, step * .25, -local * 8));
                    var expected = mapped.offset(new PhysicalPosition(local, step * .25, -local));
                    var scaled = PortalScaling.toNether(at, NETHER);
                    assertEquals(expected, scaled);
                    assertEquals(at, PortalScaling.toOverworld(expected, OVERWORLD));
                    var pasted = CoordinateText.paste(CoordinateText.command(scaled), base, -1);
                    assertEquals(expected, pasted);
                    var section = LogicalSectionKey.containing(expected);
                    var owner = LogicalSectionKey.containing(pasted);
                    assertEquals(section, owner);
                    assertEquals(section.hashCode(), owner.hashCode());
                    var region = owner.column().regionAddress();
                    assertEquals(section.column().regionAddress(), region);
                    assertEquals(step < 0 ? 31 : 0, region.localX());
                    assertEquals(step > 0 ? 31 : 0, region.localZ());
                    assertEquals(LogicalAnvilAddress.regionDigest(section.column().regionAddress().region(), CoordinateIdentity.COMPACT_NUMERIC),
                            LogicalAnvilAddress.regionDigest(region.region(), CoordinateIdentity.COMPACT_NUMERIC));
                }
            }
        }
    }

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

    @Test void namedScaleAndOffsetsAreIndependentOfTheUnavailableGlobalTreeResidue() {
        var nether = GameplayPosition.blocks(NETHER, ExactInteger.parse("TREE(3)+37"), ExactInteger.of(600),
                ExactInteger.parse("-2*TREE(3)/3-19")).offset(new PhysicalPosition(.1875, .25, .09375));
        var overworld = PortalScaling.toOverworld(nether, OVERWORLD);
        assertEquals("8*TREE(3)+297.5", overworld.displayX());
        assertEquals("-16*TREE(3)/3-151.25", overworld.displayZ());
        assertEquals(ExactInteger.of(297), overworld.x().absoluteBlock().chartOffset());
        assertEquals(ExactInteger.of(-152), overworld.z().absoluteBlock().chartOffset());
        assertEquals(nether, PortalScaling.toNether(overworld, NETHER));

        var negative = GameplayPosition.blocks(OVERWORLD, ExactInteger.parse("-TREE(3)-1"), ExactInteger.ZERO,
                ExactInteger.parse("TREE(3)-9"));
        var divided = PortalScaling.toNether(negative, NETHER);
        assertEquals("-TREE(3)/8-0.125", divided.displayX());
        assertEquals("TREE(3)/8-1.125", divided.displayZ());
        assertEquals(negative, PortalScaling.toOverworld(divided, OVERWORLD));
    }

    @Test void projectionRetainsTheMappedVoxelWhenItsFractionRoundsAtTheUpperFace() {
        var almostOne = ExactDecimal.ONE.subtract(ExactDecimal.parse("1e-70"));
        var target = new GameplayPosition(OVERWORLD, new LogicalAxis(ExactInteger.ZERO, 65535, almostOne),
                new LogicalVerticalAxis(ExactInteger.ZERO, 511, almostOne), new LogicalAxis(ExactInteger.ZERO, 15, almostOne));
        var frame = SimulationOrigin.zero(OVERWORLD);
        var vertical = new VerticalOrigin(ExactInteger.ZERO);
        assertEquals(new PhysicalBlockPosition(65535, 511, 15), target.projectBlock(frame, vertical));
        var projected = target.project(ExactInteger.ZERO, vertical, ExactInteger.ZERO);
        assertEquals(65535, (int)Math.floor(projected.x()));
        assertEquals(511, (int)Math.floor(projected.y()));
        assertEquals(15, (int)Math.floor(projected.z()));
    }

}
