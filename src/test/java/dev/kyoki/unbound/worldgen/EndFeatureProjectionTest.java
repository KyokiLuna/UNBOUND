package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.gameplay.LogicalEndGateways;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SpaceId;
import java.math.BigInteger;
import net.minecraft.world.gen.feature.EndSpikeFeature;
import org.junit.jupiter.api.Test;

class EndFeatureProjectionTest {
    @Test void selfRelativeExitMetadataRoundTripsWithoutBindingACloneToProduction() {
        SpaceId a=new SpaceId("unbound:test5enda"),b=new SpaceId("unbound:test5endb");
        var huge=BigInteger.TEN.pow(100);
        var target=GameplayPosition.blocks(a,huge,huge.negate(),BigInteger.valueOf(100));
        var encoded=LogicalEndGateways.encode(target,true);
        assertTrue(encoded.getBoolean("self"));
        assertFalse(encoded.contains("dimension"),"a generated return link never serializes a storage or production world id");
        assertEquals(encoded,LogicalEndGateways.encode(new GameplayPosition(b,target.x(),target.y(),target.z()),true));
        var decoded=LogicalEndGateways.decode(encoded);
        var first=LogicalEndGateways.resolveExit(decoded,true,a);
        var second=LogicalEndGateways.resolveExit(decoded,true,b);
        assertEquals(target,first);
        assertEquals(b,second.space());
        assertEquals(target.x(),second.x());assertEquals(target.y(),second.y());assertEquals(target.z(),second.z());
        assertEquals(encoded,LogicalEndGateways.encode(decoded,true));
    }

    @Test void explicitGatewayLinksRetainTheirAbsoluteDimension() {
        SpaceId absolute=new SpaceId("unbound:the_end"),clone=new SpaceId("unbound:test5enda");
        var target=GameplayPosition.blocks(absolute,BigInteger.ONE,BigInteger.TWO,BigInteger.TEN);
        var encoded=LogicalEndGateways.encode(target);
        assertFalse(encoded.getBoolean("self"));
        assertEquals(absolute.value(),encoded.getString("dimension"));
        var decoded=LogicalEndGateways.decode(encoded);
        assertEquals(target,LogicalEndGateways.resolveExit(decoded,false,clone));
    }

    @Test void generatedGatewayReturnMetadataDoesNotDependOnStorageDimension() {
        var generator = DimensionGenerationProfileTest.generator("end");
        var a = generator.context(FrameState.zero(new SpaceId("unbound:test5enda")));
        var b = generator.context(new FrameState(new SimulationOrigin(new SpaceId("unbound:test5endb"),
                BigInteger.ONE, BigInteger.ONE.negate()), BigInteger.ZERO));
        var nativeLiteral = new net.minecraft.util.math.BlockPos(100, 50, 0);
        assertEquals(LogicalEndGateways.encode(EndFeatureProjection.gatewayExit(a, nativeLiteral)),
                LogicalEndGateways.encode(EndFeatureProjection.gatewayExit(b, nativeLiteral)),
                "native generated gateway metadata must match in independent charts of the same logical dimension");
    }

    @Test void generatedGatewayReturnTargetIsTheFiniteLogicalOriginChart() {
        var generator = DimensionGenerationProfileTest.generator("end");
        SpaceId space = new SpaceId("unbound:the_end");
        var origin = new SimulationOrigin(space, BigInteger.TEN.pow(100), BigInteger.TEN.pow(100).negate());
        var context = generator.context(new FrameState(origin, BigInteger.TEN.pow(100)));
        var destination = EndFeatureProjection.gatewayExit(context, new net.minecraft.util.math.BlockPos(100, 50, 0));
        assertEquals(space, destination.space());
        assertEquals(BigInteger.valueOf(100), destination.x().absoluteBlock().toBigIntegerExact());
        assertEquals(BigInteger.valueOf(50), destination.y().absoluteBlock().toBigIntegerExact());
        assertEquals(BigInteger.ZERO, destination.z().absoluteBlock().toBigIntegerExact());
    }

    @Test void finiteNativeSpikePositionsProjectWithoutChangingTheirGeometry() {
        var generator = DimensionGenerationProfileTest.generator("end");
        SpaceId space = new SpaceId("unbound:the_end");
        var context = generator.context(new FrameState(new SimulationOrigin(space, BigInteger.ONE, BigInteger.ONE.negate()), BigInteger.ZERO));
        var source = new EndSpikeFeature.Spike(42, -17, 3, 94, true);
        var projected = EndFeatureProjection.projectSpike(context, source).orElseThrow();
        assertEquals(42 - 131072, projected.getCenterX());
        assertEquals(-17 + 131072, projected.getCenterZ());
        assertEquals(source.getRadius(), projected.getRadius());
        assertEquals(source.getHeight(), projected.getHeight());
        assertEquals(source.isGuarded(), projected.isGuarded());
        assertEquals(42, source.getCenterX(), "cached native spike descriptions stay immutable");
    }

    @Test void distantFrameCannotAcquireACopyOfTheCentralSpikes() {
        var generator = DimensionGenerationProfileTest.generator("end");
        var origin = new SimulationOrigin(new SpaceId("unbound:the_end"), BigInteger.TEN.pow(100), BigInteger.TEN.pow(100));
        var context = generator.context(new FrameState(origin, BigInteger.ZERO));
        assertTrue(EndFeatureProjection.projectSpike(context, new EndSpikeFeature.Spike(42, 0, 3, 94, false)).isEmpty());
    }
}
