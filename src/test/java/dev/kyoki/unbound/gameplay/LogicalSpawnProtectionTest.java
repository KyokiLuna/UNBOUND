package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import org.junit.jupiter.api.Test;

class LogicalSpawnProtectionTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void nativeInclusiveSquareIncludesCornersAtEveryAltitudeInNearAndSymbolicFrames() {
        var huge = ExactInteger.parse("2^(10^100)");
        for (var frame : java.util.List.of(FrameState.zero(SPACE),
                new FrameState(new SimulationOrigin(SPACE, huge, huge.negate()), huge, 3))) {
            var spawn = frame.capture(-17, 900, 31);
            for (int dx : new int[]{-17, -16, 0, 16, 17}) for (int dz : new int[]{-17, -16, 0, 16, 17})
                for (int y : new int[]{-768, 0, 767}) {
                    boolean expected = Math.max(Math.abs(dx), Math.abs(dz)) <= 16;
                    assertEquals(expected, LogicalSpawnProtection.protectedColumn(true, true, false, 16,
                            spawn, frame.capture(-17 + dx, y, 31 + dz)));
                }
            assertFalse(LogicalSpawnProtection.protectedColumn(true, true, false, 16,
                    spawn, FrameState.zero(new SpaceId("unbound:the_nether")).capture(-17, 900, 31)));
        }
    }

    @Test void nativeOperatorDimensionAndDisabledRadiusExemptionsRemainIndependent() {
        var position = FrameState.zero(SPACE).capture(0, 0, 0);
        for (boolean overworld : new boolean[]{false, true}) for (boolean hasOps : new boolean[]{false, true})
            for (boolean operator : new boolean[]{false, true}) for (int radius : new int[]{-1, 0, 16})
                assertEquals(overworld && hasOps && !operator && radius == 16,
                        LogicalSpawnProtection.protectedColumn(overworld, hasOps, operator, radius, position, position));
    }

    @Test void distantLogicalSpawnDoesNotProtectItsUnrelatedBoundedLoginPlaceholder() {
        var frame = FrameState.zero(SPACE);
        var remote = frame.moved(ExactInteger.parse("2^(10^100)"), ExactInteger.ZERO, ExactInteger.ZERO);
        assertFalse(LogicalSpawnProtection.protectedColumn(true, true, false, 16,
                remote.capture(0, 70, 0), frame.capture(0, 70, 0)));
    }
}
