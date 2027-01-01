package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GridResidueTest {
    private static final SpaceId WORLD = new SpaceId("unbound:overworld");

    @Test void reductionRefusalsRemainDistinctThroughAllThreeAxes() {
        var base = CoordinateText.parse(WORLD, "-0.125", "80.75", "1/3");
        String saved = CoordinateText.command(base);
        var domain = rejected("TREE(3)/2%1", base);
        var unsupported = rejected("tower(3,TREE(3))%1", base);
        var exhausted = rejected("TREE(3)%(2^2147483648)", base);
        assertEquals(ArithmeticException.class, domain.getClass());
        assertInstanceOf(GridResidues.Unsupported.class, unsupported);
        assertInstanceOf(GridResidues.Exhausted.class, exhausted);
        assertThrows(NumberFormatException.class, () -> ExactInteger.parse("tower(3)%1"));
        for (String invalid : new String[]{"TREE(3)%0", "tower(2,-1)%1", "factorial(-1)%16", "(TREE(3)/2+1)%1"})
            assertEquals(domain.getClass(), rejected(invalid, base).getClass(), invalid);
        for (String unknown : new String[]{"tower(3,8)%TREE(3)", "factorial(TREE(3))%16", "tower(TREE(3),2)%1"})
            assertEquals(unsupported.getClass(), rejected(unknown, base).getClass(), unknown);
        for (int i = 0; i < 3; i++) {
            assertEquals(exhausted.getClass(), rejected("(TREE(3)+(0%(2^261893)))%1048576", base).getClass());
            assertEquals(ExactInteger.ZERO, ExactInteger.parse("tower(3,4)%1"));
            assertEquals(ExactInteger.of(15), ExactInteger.parse("TREE(3)%16"));
            assertEquals(base, CoordinateText.paste(saved, base, -1));
        }
    }

    private static ArithmeticException rejected(String expression, GameplayPosition base) {
        var failure = assertThrows(ArithmeticException.class, () -> ExactInteger.parse(expression), expression);
        for (int axis = 0; axis < 3; axis++) {
            String[] args = {"-0.125", "80.75", "1/3"};
            args[axis] = expression;
            var rejected = assertThrows(IllegalArgumentException.class,
                    () -> CoordinateText.parse(WORLD, args[0], args[1], args[2]), expression);
            assertInstanceOf(failure.getClass(), rejected.getCause(), expression);
            int selection = axis;
            assertThrows(IllegalArgumentException.class, () -> CoordinateText.paste(expression, base, selection));
        }
        return failure;
    }

    @Test void certifiedWidthsUseTheWholeLiftAndPreserveCompoundWorkCharges() {
        var finite = BigInteger.ONE.shiftLeft(65538).subtract(BigInteger.ONE);
        for (int k = 0; k <= 20; k++) for (int p : new int[]{1, 3}) {
            var width = BigInteger.valueOf(p).shiftLeft(k);
            assertEquals(finite.mod(width), new GridResidues().tree(width));
        }
        for (int k = 21; k <= 29; k++) {
            var width = BigInteger.ONE.shiftLeft(k);
            assertEquals(finite.mod(width), new GridResidues().tree(width));
        }
        // 8*2^20 does not divide 3*2^20. Using the unlifted width would give 131071.
        assertEquals(new GridMath.Phase(1048575, ExactDecimal.parse("0.875")),
                GridMath.numericalPhase(ExactInteger.parse("TREE(3)/8"), 1048576));
        assertEquals(ExactInteger.ZERO, ExactInteger.parse("((TREE(3)+1)/8)%16"));
        assertThrows(ArithmeticException.class, () -> ExactInteger.parse("(TREE(3)+1)/8"));
        assertEquals(ExactInteger.parse("94460301413731794943"), ExactInteger.parse("TREE(3)%(10^20)"));

        // 21 for the outer width, 230 for its period chain, then n+1 for the inner width.
        // Different TREE indices and repeated terms reuse that chain within this query.
        String expression = "(TREE(3)+TREE(4)-TREE(3)+(0%%(2^%d)))%%1048576";
        assertEquals(ExactInteger.of(1048575), ExactInteger.parse(String.format(java.util.Locale.ROOT, expression, 261892)));
        var error = assertThrows(ArithmeticException.class, () -> ExactInteger.parse(String.format(java.util.Locale.ROOT, expression, 261893)));
        assertTrue(error.getMessage().contains("budget"));
    }

    @Test void signedDyadicQuotientsAndOffsetsMatchIndependentIntegerFloors() {
        for (int bits : new int[]{0, 1, 7, 15, 31, 32, 63, 64, 255, 256, 4095, 4096, 4097}) {
            for (int sign : new int[]{-1, 1}) for (int delta : new int[]{-33, -1, 0, 1, 33}) {
                var n = BigInteger.valueOf(sign).shiftLeft(bits).add(BigInteger.valueOf(delta));
                var value = ExactInteger.of(n);
                for (int shift = 0; shift <= 30; shift++) {
                    int width = 1 << shift;
                    var split = GridMath.split(value, width);
                    var divisor = BigInteger.valueOf(width);
                    var remainder = n.mod(divisor);
                    assertEquals(n.subtract(remainder).divide(divisor), split.index().toBigIntegerExact());
                    assertEquals(remainder.intValueExact(), split.offset());
                }
            }
        }
        for (int invalid : new int[]{0, -1, Integer.MIN_VALUE})
            assertThrows(IllegalArgumentException.class, () -> GridMath.split(ExactInteger.ONE, invalid));
    }

    @Test void ordinaryRegionSplitsAvoidGeneralDivisionScratch() {
        var bean = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var keys = new ExactInteger[2048];
        for (int i = 0; i < keys.length; i++) keys[i] = ExactInteger.of(i - 1024);
        for (int pass = 0; pass < 4; pass++) {
            long before = bean.getCurrentThreadAllocatedBytes();
            int count = 0;
            for (int i = 0; i < 32768; i++) {
                var split = GridMath.split(keys[i & 2047], 32);
                if (split.index().intValueExact() == (i & 2047) / 32 - 32 && split.offset() == (i & 31)) count++;
            }
            long bytes = bean.getCurrentThreadAllocatedBytes() - before;
            assertEquals(32768, count);
            System.out.println("UNBOUND_REGION_SPLITS bytes=" + bytes);
            if (pass == 3) assertTrue(bytes < 32768L * 256, "region splits allocated " + bytes);
        }
    }

    private static void remainder(String expression, int width, int expected) {
        assertEquals(ExactInteger.of(expected), ExactInteger.parse("(" + expression + ") % " + width),
                () -> expression + " % " + width);
    }

    @Test void verifiedSignedGridsHaveNumericalRatherThanLegacyPhases() {
        int[][] table = {{1, 0, 0}, {8, 7, 1}, {16, 15, 1}, {192, 63, 129}, {256, 255, 1}, {512, 511, 1},
                {1536, 1023, 513}, {2048, 2047, 1}, {12288, 4095, 8193}, {131072, 131071, 1}, {1048576, 1048575, 1}};
        var named = ExactInteger.parse("TREE(3)");
        var digest = named.canonicalDigest();
        for (var row : table) {
            int width = row[0];
            remainder("TREE(3)", width, row[1]);
            remainder("-TREE(3)", width, row[2]);
            remainder("TREE(4)", width, row[1]);
            remainder("TREE(10^(10^100))", width, row[1]);
            assertEquals(ExactInteger.of(row[1]), named.mod(BigInteger.valueOf(width)));
            assertEquals(0, GridMath.split(named, width).offset());
            assertEquals(0, GridMath.floorOffset(named, width));
        }
        assertArrayEquals(digest, named.canonicalDigest());
        remainder("TREE(1)", 16, 1);
        remainder("TREE(2)", 16, 3);
        remainder("TREE(3)", 10, 3);
        assertEquals(ExactInteger.parse("94460301413731794943"), ExactInteger.parse("TREE(3) % (10^20)"));
    }

    @Test void liftedQuotientChecksDivisibilityBeforeReducing() {
        remainder("(TREE(3)-7)/8", 1536, 511);
        remainder("(-TREE(3)-1)/8", 1536, 1024);
        remainder("(TREE(3)+1)/2", 16, 0);
        remainder("TREE(3)/3", 16, 5);
        remainder("(TREE(3)+1)/-2", 16, 0);
        remainder("(TREE(4)*TREE(3)-1)/16", 16, 0);
        remainder("TREE(3) + 2^(10^100) - TREE(3)", 16, 0);
        for (var invalid : new String[]{"TREE(0)", "TREE(-1)", "TREE(3)/2", "TREE(3)/0", "TREE(3)/2*2",
                "factorial(-1)", "tower(2,-1)", "tower(0,3)", "graham(0)", "TREE(3)^-1"}) {
            assertThrows(ArithmeticException.class, () -> ExactInteger.parse("(" + invalid + ")%16"), invalid);
        }
        assertThrows(ArithmeticException.class, () -> ExactInteger.parse("TREE(3)%0"));
        assertThrows(ArithmeticException.class, () -> ExactInteger.parse("TREE(3)%-1"));
        assertThrows(ArithmeticException.class, () -> ExactInteger.parse("TREE(3)/2%1"));
    }

    @Test void commandAndClipboardAgreeWithRealBlockAndRegionOwners() {
        var point = CoordinateText.parse(WORLD, "(TREE(3)%512)+1", "-TREE(3)%1536", "(-TREE(3)%512)-2");
        assertEquals(GameplayPosition.blocks(WORLD, ExactInteger.of(512), ExactInteger.of(513), ExactInteger.of(-1)), point);
        assertEquals(point, CoordinateText.paste(CoordinateText.command(point), point, 0));
        var column = LogicalChunkKey.containing(new LogicalBlockKey(WORLD, point.x().absoluteBlock(), 513, point.z().absoluteBlock()));
        assertEquals(0, column.regionAddress().localX());
        assertEquals(31, column.regionAddress().localZ());
        assertEquals(LogicalAnvilAddress.of(new LogicalChunkKey(WORLD, ExactInteger.of(32), ExactInteger.of(-1))),
                LogicalAnvilAddress.of(column));
    }
    @Test void numericalPhaseIncludesTheFractionHiddenInALegacyScale() {
        var half = ExactInteger.parse("TREE(3)/2");
        assertEquals(new GridMath.Phase(15, ExactDecimal.parse("0.5")), GridMath.numericalPhase(half, 16));
        assertEquals(new GridMath.Phase(0, ExactDecimal.parse("0.5")), GridMath.numericalPhase(half.negate(), 16));
        assertThrows(ArithmeticException.class, () -> half.mod(BigInteger.valueOf(16)));
        var point = GameplayPosition.blocks(WORLD, ExactInteger.parse("TREE(3)"), ExactInteger.ZERO, ExactInteger.parse("-TREE(3)"));
        var nether = PortalScaling.toNether(point, new SpaceId("unbound:the_nether"));
        assertEquals(new GridMath.Phase(511, ExactDecimal.parse("0.875")),
                GridMath.numericalPhase(nether.x().absoluteBlock(), 1536));
        assertEquals(new GridMath.Phase(1024, ExactDecimal.parse("0.125")),
                GridMath.numericalPhase(nether.z().absoluteBlock(), 1536));
        assertEquals(point, PortalScaling.toOverworld(nether, WORLD));
        assertEquals(ExactDecimal.ZERO, nether.x().fraction(), "the legacy representation itself remains unmodified");
        assertThrows(IllegalArgumentException.class, () -> GridMath.numericalPhase(half, 0));
    }

    @Test void portalPhaseCombinesBothFractionsAcrossSignedEdgesAndPastes() {
        var anchor = ExactInteger.parse("TREE(3)");
        // The materialized analogue shares the needed lifted residues only.
        var finite = BigInteger.ONE.shiftLeft(65538).subtract(BigInteger.ONE);
        var scaled = new SpaceId("unbound:the_nether");
        for (int sign : new int[]{-1, 1}) {
            var signed = sign > 0 ? anchor : anchor.negate();
            var source = GameplayPosition.blocks(WORLD, signed, signed.divide(ExactInteger.of(8)), signed.negate());
            var start = PortalScaling.toNether(source, scaled);
            var point = start;
            var previous = new PhysicalPosition(0, 0, 0);
            for (int i = 0; i <= 16; i++) {
                int q = sign * (8 - Math.abs(i - 8));
                var next = new PhysicalPosition(q / 32.0, q / 32.0, -q / 32.0);
                var moved = point.movedByNativeDisplacement(previous, next);
                previous = next;
                point = CoordinateText.paste(CoordinateText.command(moved), start, -1);
                assertEquals(moved, point);
                var numerator = finite.multiply(BigInteger.valueOf(4L * sign)).add(BigInteger.valueOf(q));
                for (int width : new int[]{1, 16, 512, 1536, 2048, 131072}) {
                    checkPhase(numerator, point.x().absoluteBlock(), point.x().fraction(), width);
                    checkPhase(numerator, point.y().absoluteBlock(), point.y().fraction(), width);
                    checkPhase(numerator.negate(), point.z().absoluteBlock(), point.z().fraction(), width);
                }
            }
            assertEquals(start, point);
            assertEquals(source, PortalScaling.toOverworld(point, WORLD));
        }
        var half = anchor.divide(ExactInteger.TWO);
        var tiny = ExactDecimal.parse("1e-2147483649");
        var cut = ExactDecimal.parse("0.5");
        assertEquals(new GridMath.Phase(0, tiny), GridMath.numericalPhase(half, cut.add(tiny), 16));
        assertEquals(new GridMath.Phase(15, ExactDecimal.ONE.subtract(tiny)),
                GridMath.numericalPhase(half, cut.subtract(tiny), 16));
        assertThrows(IllegalArgumentException.class, () -> GridMath.numericalPhase(half, ExactDecimal.ONE, 16));
        assertThrows(IllegalArgumentException.class, () -> GridMath.numericalPhase(half, tiny.negate(), 16));
    }

    @Test void negativeHalfAndItsCarryRejectAllThreeBoundaryMutants() {
        var half = ExactDecimal.parse("0.5");
        var finite = PortalScaling.toNether(GameplayPosition.blocks(WORLD, ExactInteger.of(-4),
                ExactInteger.ZERO, ExactInteger.ZERO), new SpaceId("unbound:the_nether"));
        var raw = ExactInteger.parse("TREE(3)/2");
        assertEquals(new GridMath.Phase(511, half), GridMath.numericalPhase(raw, 1536));
        // 3(T+1) is divisible by every 2w below, including the mixed widths.
        var named = raw.multiply(ExactInteger.of(3)).add(ExactInteger.ONE);
        for (int width : new int[]{16, 256, 512, 1536, 2048, 12288}) {
            // 3T/2 + 1 and -1/2 agree locally. Their owners remain distinct.
            var expected = new GridMath.Phase(width - 1, half);
            assertEquals(expected, GridMath.numericalPhase(finite.x().absoluteBlock(), finite.x().fraction(), width));
            assertEquals(expected, GridMath.numericalPhase(named, width));
            assertEquals(new GridMath.Phase(0, ExactDecimal.ZERO), GridMath.numericalPhase(named, half, width));
        }
    }

    @Test void quarterStepsCommuteWithPortalScalingInBothDirections() {
        var nether = new SpaceId("unbound:the_nether");
        var anchor = ExactInteger.parse("TREE(3)");
        var finite = BigInteger.ONE.shiftLeft(65538).subtract(BigInteger.ONE);
        for (int sign : new int[]{1, -1}) {
            var signed = sign > 0 ? anchor : anchor.negate();
            var source = GameplayPosition.blocks(WORLD, signed, signed, signed.negate());
            var scaled = PortalScaling.toNether(source, nether);
            var previous = new PhysicalPosition(0, 0, 0);
            var moved = scaled;
            for (int q : new int[]{-1, -2, -3, -4, -3, -2, -1, 0, 1, 2, 3, 4, 3, 2, 1, 0}) {
                var before = source.offset(new PhysicalPosition(q / 4.0, q / 4.0, -q / 4.0));
                var destination = PortalScaling.toNether(before, nether);
                assertSame(before.y(), destination.y());
                var next = new PhysicalPosition(q / 32.0, q / 4.0, -q / 32.0);
                moved = moved.movedByNativeDisplacement(previous, next);
                previous = next;
                assertEquals(destination, moved);
                moved = CoordinateText.paste(CoordinateText.command(moved), scaled, -1);
                assertEquals(destination, moved);
                assertEquals(before, PortalScaling.toOverworld(moved, WORLD));
                var numerator = finite.multiply(BigInteger.valueOf(4L * sign)).add(BigInteger.valueOf(q));
                for (int width : new int[]{16, 256, 512, 1536, 2048, 12288}) {
                    checkPhase(numerator, moved.x().absoluteBlock(), moved.x().fraction(), width);
                    checkPhase(numerator.negate(), moved.z().absoluteBlock(), moved.z().fraction(), width);
                    checkPhase(numerator.shiftLeft(3), moved.y().absoluteBlock(), moved.y().fraction(), width);
                }
            }
            assertEquals(scaled, moved);
        }
    }

    private static void checkPhase(BigInteger numerator, ExactInteger block, ExactDecimal residual, int width) {
        var units = BigInteger.valueOf(32);
        var part = numerator.mod(units);
        var floor = numerator.subtract(part).divide(units);
        var phase = GridMath.numericalPhase(block, residual, width);
        assertEquals(floor.mod(BigInteger.valueOf(width)).intValueExact(), phase.block());
        assertEquals(ExactDecimal.of(part), phase.fraction().multiplySmall(32));
    }

    @Test void finiteTowersMatchIndependentExpandedIntegersAcrossSmallAndMixedModuli() {
        int[] widths = {1,2,3,4,5,7,8,9,12,16,25,27,32,36,81,125,192,256,512,1536,2048,12288,131072,1048576};
        for (int a = 1; a <= 9; a++) {
            var value = BigInteger.ONE;
            for (int h = 0; h <= 5; h++) {
                for (var width : widths) {
                    remainder("tower(" + a + "," + h + ")", width, value.mod(BigInteger.valueOf(width)).intValueExact());
                }
                if (value.compareTo(BigInteger.valueOf(65536)) > 0) break;
                value = BigInteger.valueOf(a).pow(value.intValueExact());
            }
        }
    }

    @Test void factorialProductsThresholdsAndSharedComposites() {
        var actual = BigInteger.ONE;
        for (int n = 0; n <= 35; n++) {
            for (int width : new int[]{1,4,8,9,16,25,27,31,36,125,1536,8192}) {
                remainder("factorial(" + n + ")", width, actual.mod(BigInteger.valueOf(width)).intValueExact());
            }
            actual = actual.multiply(BigInteger.valueOf(n + 1));
        }
        remainder("factorial(10^(10^100))", 1536, 0);
        remainder("factorial(0) + factorial(1) + 3*factorial(5)", 512, 362);
        remainder("tower(2,4)^2 - tower(2,4)*tower(2,4)", 729, 0);
        remainder("((TREE(3)%16)+1)/8", 16, 2);
        remainder("-(TREE(3)+1)/8", 1536, 1024);
        remainder("TREE(3)^2-1", 512, 0);
    }

    @Test void lastDigitsAndLargeExponentsUseIndependentOracles() {
        var ten = BigInteger.TEN;
        var width = ten.pow(100);
        // For k >= 2, 3^(10^k) = 1 modulo 10^k. Iterate at the full decimal precision,
        // independently of the production totient descent, and check the fixed point.
        var three = BigInteger.valueOf(3);
        assertEquals(BigInteger.ONE, three.modPow(width, width));
        var tail = BigInteger.ONE;
        for (int h = 0; h < 256; h++) tail = three.modPow(tail, width);
        assertEquals(tail, three.modPow(tail, width));
        for (var expression : new String[]{"graham(1)", "graham(64)", "tower(3,3^27)", "tower(3,10^(10^100))"})
            assertEquals(ExactInteger.of(tail), ExactInteger.parse(expression + "%(10^100)"), expression);
        var googol = ten.pow(100);
        for (int size : new int[]{1,8,9,16,25,27,64,125,192,1536,10007,131072,1048576}) {
            var m = BigInteger.valueOf(size);
            var expected = ten.modPow(googol, m);
            assertEquals(ExactInteger.of(expected), ExactInteger.parse("10^(10^100)").mod(m));
            remainder("10^(10^100)+factorial(0)-1", size, expected.intValueExact());
            remainder("tower(2,3)", size, 16 % size);
            remainder("tower(3,3)", size, three.pow(27).mod(m).intValueExact());
        }
        assertEquals(ExactInteger.parse("7690275548760900376071959421557083648485131366514498280582114787490400639413352394460301413731794943"),
                ExactInteger.parse("TREE(3)%(10^100)"));
    }

    @Test void budgetExhaustionAndMissingProofCannotReturnAZeroOffset() {
        for (var query : new String[]{"TREE(3)%(2^2147483648)", "TREE(3)%(2^127-1)",
                "tower(3,8)%TREE(3)", "factorial(TREE(3))%16"}) {
            assertThrows(ArithmeticException.class, () -> ExactInteger.parse(query), query);
        }
        remainder("TREE(3)", 16, 15);
    }
}
