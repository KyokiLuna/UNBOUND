package dev.kyoki.unbound.network;

import static org.junit.jupiter.api.Assertions.*;
import dev.kyoki.unbound.client.CoordinateViewport;
import dev.kyoki.unbound.spatial.ExactInteger;
import org.junit.jupiter.api.Test;

class CoordinateViewportTest {
    @Test void viewportAtAnIndexBeyondPrimitiveAndBigIntegerBitAddressingReadsOnlyVisibleBits(){
        ExactInteger index=ExactInteger.parse("10^100");
        ExactInteger value=ExactInteger.pow2(index);
        String visible=CoordinateViewport.bits(value,index.subtract(ExactInteger.ONE));
        assertEquals(192,visible.length());assertEquals("010",visible.substring(189));
        assertEquals(1,visible.chars().filter(c->c=='1').count());
        assertEquals(visible,CoordinateViewport.bits(value.negate(),index.subtract(ExactInteger.ONE)));
    }
}
