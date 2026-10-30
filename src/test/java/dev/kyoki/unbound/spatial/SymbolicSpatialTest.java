package dev.kyoki.unbound.spatial;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** One actual spatial path beyond Java's maximum BigInteger bit index. */
class SymbolicSpatialTest {
    private static final SpaceId SPACE=new SpaceId("unbound:overworld");
    private static final SpaceId NETHER=new SpaceId("unbound:nether");

    @Test void symbolicAddressSurvivesFramesChunksPortalsStreamsAndProductionSeeds()throws Exception {
        for(ExactInteger exponent:new ExactInteger[]{ExactInteger.of(2147483648L),ExactInteger.TEN.pow(100)}) {
            ExactInteger far=ExactInteger.pow2(exponent);
            SimulationOrigin frame=new SimulationOrigin(SPACE,far,far.negate());
            var position=GameplayPosition.capture(SPACE,far,far.negate(),far.negate(),17.125,-12.25,-31.5);
            assertEquals(new PhysicalPosition(17.125,-12.25,-31.5),position.project(far,far.negate(),far.negate()));
            var after=frame.shifted(FrameConstants.SECTOR_BLOCKS,-FrameConstants.SECTOR_BLOCKS);
            var logical=frame.toLogical(new PhysicalPosition(17.125,64,-31.5));
            assertEquals(logical,after.toLogical(after.toPhysical(logical)));
            var key=frame.chunkKey(new PhysicalChunkPosition(17,-29));
            var address=LogicalAnvilAddress.of(key);
            assertEquals(key,address.storageFrame().chunkKey(address.physical()));
            var region=key.regionAddress();
            assertEquals(key,region.region().chunk(region.localX(),region.localZ()));
            assertEquals(64,address.digest().length());
            assertEquals(position,PortalScaling.toOverworld(PortalScaling.toNether(position,NETHER),SPACE));
            assertEquals(position,PortalScaling.toNether(PortalScaling.toOverworld(position,NETHER),SPACE));
            var bytes=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(bytes)) {
                LogicalCodec.writeAxis(out,position.x());LogicalCodec.writeVerticalAxis(out,position.y());LogicalCodec.writeAxis(out,position.z());
                LogicalCodec.writeBlockKey(out,key.block(15,64,3));
            }
            try(var in=new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                assertEquals(position.x(),LogicalCodec.readAxis(in));assertEquals(position.y(),LogicalCodec.readVerticalAxis(in));assertEquals(position.z(),LogicalCodec.readAxis(in));
                assertEquals(key.block(15,64,3),LogicalCodec.readBlockKey(in));assertEquals(-1,in.read());
            }
            var atlas=new GenerationAtlas(73,SPACE,2);
            assertEquals(atlas.seed(frame,far,8,91,17,4,-31),atlas.seed(after,far,8,91,17-FrameConstants.SECTOR_BLOCKS,4,-31+FrameConstants.SECTOR_BLOCKS));
            byte[] digest=far.canonicalDigest();digest[0]^=1;
            assertFalse(java.util.Arrays.equals(digest,far.canonicalDigest()));
            assertArrayEquals(far.canonicalDigest(),ExactInteger.parse("2^("+exponent.summary(256)+")").canonicalDigest());
        }
    }

    @Test void decimalResidualBeyondScaleLimitRetainsExactAuthorityUnderLocalMotionAndPortalScaling()throws Exception {
        ExactInteger far=ExactInteger.pow2(ExactInteger.TEN.pow(100));
        ExactDecimal tiny=ExactDecimal.parse("1e-(10^100)");
        ExactDecimal fraction=ExactDecimal.parse(".5").add(tiny);
        var axis=new LogicalAxis(far,37,fraction);
        var position=new GameplayPosition(SPACE,axis,new LogicalVerticalAxis(far.negate(),37,fraction),new LogicalAxis(far.negate(),37,fraction));
        assertEquals(position,PortalScaling.toOverworld(PortalScaling.toNether(position,NETHER),SPACE));
        var frame=new SimulationOrigin(SPACE,far,far.negate());
        var authority=LogicalPositionAuthority.project(frame,new LogicalPosition(SPACE,axis,64,position.z()));
        var moved=authority.moveBy(frame,authority.physical(),.25,64,-.25);
        assertEquals(fraction.add(ExactDecimal.parse(".25")),moved.logical().x().fraction());
        assertEquals(fraction.subtract(ExactDecimal.parse(".25")),moved.logical().z().fraction());
        var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){LogicalCodec.writeAxis(out,axis);}
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))){assertEquals(axis,LogicalCodec.readAxis(in));}
    }
}
