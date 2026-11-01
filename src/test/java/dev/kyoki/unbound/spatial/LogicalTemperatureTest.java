package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LogicalTemperatureTest {
    @Test void exactAltitudeMatchesNativeFloatOrderAcrossTheIntegerDomain() {
        for (float base : new float[]{-1, 0, .14999999f, .15f, .2f, .8f, 21000, Float.MAX_VALUE,
                Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NaN})
            for (float noise : new float[]{-16, -.25f, 0, 16})
                for (int y : new int[]{Integer.MIN_VALUE, -256, 0, 79, 80, 81, 127, 255, 256, 319,
                        500, 10000, 16777215, 16777216, 16777217, 16777218, 16777219, Integer.MAX_VALUE})
                    assertEquals(nativeWarm(y, base, noise), LogicalTemperature.doesNotSnow(ExactInteger.of(y), base, noise),
                            "native float arithmetic at Y=" + y + " base=" + base + " noise=" + noise);
    }

    @Test void integerToFloatRoundingUsesBothEvenMidpointDirections() {
        for (int target : new int[]{16777216, 16777218}) {
            float loss = ((float)target - 80.0f) * .05f / 40.0f;
            float base = loss + .15f;
            assertTrue(nativeWarm(target, base, 0));
            assertFalse(nativeWarm(target + 2, base, 0));
            for (int y = target - 2; y <= target + 4; y++)
                assertEquals(nativeWarm(y, base, 0), LogicalTemperature.doesNotSnow(ExactInteger.of(y), base, 0));
        }
    }

    @Test void symbolicAltitudesAndFloatOverflowKeepExactDecisions() {
        var enormous = ExactInteger.parse("2^(10^100)");
        assertFalse(LogicalTemperature.doesNotSnow(enormous, .8f, 0));
        assertTrue(LogicalTemperature.doesNotSnow(enormous.negate(), .8f, 0));
        assertFalse(LogicalTemperature.doesNotSnow(enormous.negate(), .1f, 0));
        // The overflow midpoint rounds to infinity, whose subtraction from +infinity is NaN.
        var overflow = ExactInteger.ONE.shiftLeft(128).subtract(ExactInteger.ONE.shiftLeft(103));
        assertTrue(LogicalTemperature.doesNotSnow(overflow.subtract(ExactInteger.ONE), Float.POSITIVE_INFINITY, 0));
        assertFalse(LogicalTemperature.doesNotSnow(overflow, Float.POSITIVE_INFINITY, 0));
        assertFalse(LogicalTemperature.doesNotSnow(enormous, Float.POSITIVE_INFINITY, 0));
    }

    private static boolean nativeWarm(int y, float base, float noise) {
        return (y > 80 ? base - (noise + (float)y - 80.0f) * .05f / 40.0f : base) >= .15f;
    }
}
