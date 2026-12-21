package dev.kyoki.unbound.gameplay;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.spatial.ExactInteger;
import net.minecraft.nbt.NbtCompound;
import org.junit.jupiter.api.Test;

class MapAltitudeTest {
    @Test void defaultBandAndSingleHeight() {
        var layer = new MapAltitude();
        assertEquals(200, layer.height());
        assertTrue(layer.project(ExactInteger.ZERO, ExactInteger.ZERO, -2032, 2032));
        assertEquals(60, layer.floor());
        assertEquals(200, layer.limit(201));
        assertEquals(91, layer.limit(91));
        assertEquals(60, layer.limit(0));
        assertEquals(60, MapAltitude.first(200, -2032, 2031));
        assertEquals(200, MapAltitude.first(201, -2032, 2031));
        assertEquals(1891, MapAltitude.first(2031, -2032, 2031));
    }

    @Test void capturedSliceTracksOnlyBoundedFrameOffsets() {
        var layer = new MapAltitude();
        var huge = ExactInteger.ONE.shiftLeft(10000);
        for (var origin : new ExactInteger[]{huge, huge.negate()}) {
            assertTrue(layer.project(origin, origin.add(ExactInteger.of(256)), -2032, 2032));
            assertEquals(-196, layer.floor());
            assertEquals(-56, layer.limit(700));
            assertEquals(320, layer.holderHeight(64, -2032, 2032));
            assertTrue(layer.accepts(320, -2032, 2032));
            assertFalse(layer.accepts(-2032, -2032, 2032));
            assertFalse(layer.project(origin, ExactInteger.ZERO, -2032, 2032));
            assertFalse(layer.project(origin, origin.add(ExactInteger.of(2048)), -768, 768));
        }
    }

    @Test void heldControlsRepeatAcrossBothEndsAndStopAtRelease() {
        var hold = new AltitudeHold();
        int y = 200;
        hold.begin(1);
        for (int tick = 0; tick < 40; tick++) y += hold.tick();
        assertTrue(y > 200);
        hold.release();
        assertEquals(0, hold.tick());
        hold.begin(-1);
        for (int tick = 0; tick < 100; tick++) y += hold.tick();
        assertTrue(y < 60);
        assertTrue(MapAltitude.first(y, -2032, 2031) <= y);
    }

    @Test void missingOrInvalidTagUsesGroundLayer() {
        var layer = new MapAltitude();
        var nbt = new NbtCompound();
        layer.read(nbt);
        assertEquals(200, layer.height());
        for (int y : new int[]{Integer.MIN_VALUE, -2033, 2032, Integer.MAX_VALUE}) {
            nbt.putInt("unbound_map_height", y);
            layer.read(nbt);
            assertEquals(200, layer.height());
        }
    }
}
