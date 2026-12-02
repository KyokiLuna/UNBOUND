package dev.kyoki.unbound.spatial;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.GameplayAddresses;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TreeAddressTest {
    private static final SpaceId WORLD = new SpaceId("unbound:overworld");

    @Test void signedPositionsKeepExactOffsetsPastBothIntegerLimits() throws Exception {
        var anchor = ExactInteger.parse("TREE(3)");
        var offset = ExactInteger.parse("2^(2147483648)+37");
        var address = anchor.add(offset);
        assertEquals(offset, address.subtract(anchor));
        assertEquals(offset.negate(), anchor.subtract(address));
        assertEquals(address, roundTrip(address));
        assertArrayEquals(address.canonicalDigest(), roundTrip(address).canonicalDigest());
        assertThrows(ArithmeticException.class, anchor::bitLength);
        assertThrows(ArithmeticException.class, () -> anchor.testBit(0));

        for (int grid : new int[]{8, 16, 192, 2048, 131072, 1048576}) {
            for (var value : new ExactInteger[]{address, address.negate(), anchor.subtract(offset)}) {
                var split = GridMath.split(value, grid);
                var local = GridMath.split(value.chartOffset(), grid);
                assertEquals(local.offset(), split.offset());
                assertEquals(value, split.index().multiply(ExactInteger.of(grid)).add(ExactInteger.of(split.offset())));
            }
        }
        assertEquals(ExactInteger.parse("-2^(2147483648)-37"), anchor.subtract(address));
        assertNotEquals(address, offset);
    }

    @Test void frameMovementPortalScaleAndSavedAddressesShareOneExactIdentity() throws Exception {
        var point = GameplayPosition.blocks(WORLD, ExactInteger.parse("TREE(3)-37"), ExactInteger.parse("-TREE(3)+83"),
                ExactInteger.parse("2*TREE(3)/3+19"));
        var frame = new FrameState(new SimulationOrigin(WORLD, point.centeredSectorX(), point.centeredSectorZ()),
                point.centeredSectorY());
        var here = frame.project(point);
        assertEquals(point, frame.capture(here.x(), here.y(), here.z()));
        assertEquals(point, GameplayAddresses.decode(GameplayAddresses.encode(point)));
        var moved = point.offset(new PhysicalPosition(-0.5, -0.25, 1));
        assertEquals("TREE(3)-37.5", moved.displayX());
        assertEquals("-TREE(3)+82.75", moved.displayY());
        assertEquals("2*TREE(3)/3+20", moved.displayZ());
        assertEquals(moved, PortalScaling.toOverworld(PortalScaling.toNether(moved, new SpaceId("unbound:the_nether")), WORLD));
        assertEquals(ExactInteger.parse("TREE(3)/2+7"), ExactInteger.parse("2*TREE(3)/4+7"));
        assertEquals(ExactInteger.parse("TREE(3)+37"), ExactInteger.parse("TREE(3)+36").add(ExactInteger.ONE));
    }

    private static ExactInteger roundTrip(ExactInteger value) throws Exception {
        var bytes = new ByteArrayOutputStream();
        value.writeTo(new DataOutputStream(bytes));
        return ExactInteger.readFrom(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }
}
