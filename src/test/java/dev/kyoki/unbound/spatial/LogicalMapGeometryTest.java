package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class LogicalMapGeometryTest {
    @Test void remoteMapZoomRetainsLogicalMagnitudeAndNativeAlignment() {
        BigInteger far = BigInteger.TEN.pow(100);
        var center = GameplayPosition.blocks(new SpaceId("unbound:overworld"), far, BigInteger.ZERO, far.negate());
        var zoomed = LogicalMapGeometry.recenter(center, 64, -64, 192, -64);
        assertEquals(far.add(BigInteger.valueOf(128)), zoomed.x().absoluteBlock().toBigIntegerExact());
        assertEquals(center.z(), zoomed.z());
        assertThrows(IllegalArgumentException.class, () -> LogicalMapGeometry.recenter(center, 0, 0, 10_000, 0));
    }
}
