package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GatewayDirectionTest {
    @Test void enormousAxesBecomeOnlyCheckedBoundedRationalDirections() {
        var point=GameplayPosition.blocks(new SpaceId("unbound:the_end"),BigInteger.ONE,BigInteger.TEN.pow(100),BigInteger.TEN.pow(100));
        assertEquals(new GatewayDirection(0,1_048_576),GatewayDirection.of(point));
        var exit=GatewayDirection.initialExit(point);
        assertEquals(BigInteger.ZERO,exit.x().absoluteBlock().toBigIntegerExact());
        assertEquals(BigInteger.valueOf(1024),exit.z().absoluteBlock().toBigIntegerExact());
        assertEquals(BigInteger.valueOf(85),exit.y().absoluteBlock().toBigIntegerExact());
    }
    @Test void cardinalDirectionsAndZeroKeepNativeFiniteSearchOrientation() {
        var zero=GameplayPosition.blocks(new SpaceId("unbound:the_end"),BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO);
        assertEquals(new GatewayDirection(1,0),GatewayDirection.of(zero));
        var negative=GameplayPosition.blocks(zero.space(),BigInteger.TEN.pow(100).negate(),BigInteger.ZERO,BigInteger.ZERO);
        assertEquals(new GatewayDirection(-1_048_576,0),GatewayDirection.of(negative));
        assertEquals(BigInteger.valueOf(-1024),GatewayDirection.initialExit(negative).x().absoluteBlock().toBigIntegerExact());
    }
    @Test void symbolicGatewayDirectionUsesItsBoundedQuotientAtAnEnormousDiagonal() {
        ExactInteger far=ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var source=GameplayPosition.blocks(new SpaceId("unbound:end"),far.add(ExactInteger.of(37)),ExactInteger.ZERO,far.negate().add(ExactInteger.of(91)));
        assertEquals(new GatewayDirection(1048576,-1048575),GatewayDirection.of(source));
    }

    @Test void wideNonDyadicRadiusTruncatesBothSignsJustBelowHalfScale() {
        var space = new SpaceId("unbound:the_end");
        var far = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var radius = far.shiftLeft(1).add(ExactInteger.ONE);
        var east = GameplayPosition.blocks(space, radius, ExactInteger.ZERO, far.negate());
        var north = GameplayPosition.blocks(space, far, ExactInteger.ZERO, radius.negate());
        assertEquals(new GatewayDirection(1_048_576, -524_287), GatewayDirection.of(east));
        assertEquals(new GatewayDirection(524_287, -1_048_576), GatewayDirection.of(north));
    }
}
