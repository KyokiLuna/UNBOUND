package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GatewayDirectionTest {
    @Test void enormousAxesBecomeOnlyCheckedBoundedRationalDirections() {
        var point=GameplayPosition.blocks(new SpaceId("unbound:the_end"),BigInteger.ONE,BigInteger.TEN.pow(100),BigInteger.TEN.pow(100));
        assertEquals(new GatewayDirection(0,1_048_576),GatewayDirection.of(point));
        var exit=GatewayDirection.initialExit(point);
        assertEquals(BigInteger.ZERO,exit.x().absoluteBlock());
        assertEquals(BigInteger.valueOf(1024),exit.z().absoluteBlock());
        assertEquals(BigInteger.valueOf(85),exit.y().absoluteBlock());
    }
    @Test void cardinalDirectionsAndZeroKeepNativeFiniteSearchOrientation() {
        var zero=GameplayPosition.blocks(new SpaceId("unbound:the_end"),BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO);
        assertEquals(new GatewayDirection(1,0),GatewayDirection.of(zero));
        var negative=GameplayPosition.blocks(zero.space(),BigInteger.TEN.pow(100).negate(),BigInteger.ZERO,BigInteger.ZERO);
        assertEquals(new GatewayDirection(-1_048_576,0),GatewayDirection.of(negative));
        assertEquals(BigInteger.valueOf(-1024),GatewayDirection.initialExit(negative).x().absoluteBlock());
    }
}
