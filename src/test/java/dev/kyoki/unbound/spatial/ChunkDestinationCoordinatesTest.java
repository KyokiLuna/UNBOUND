package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChunkDestinationCoordinatesTest {
    private static final SimulationOrigin ZERO=SimulationOrigin.zero(new SpaceId("minecraft:overworld"));
    private static RebasePlan plan(int x,int z) {return new RebasePlan(ZERO,ZERO.shifted(x,z),x,z);}
    @Test void nativePackedZeroAndSignedColumnsRetainExactLogicalIdentity() {
        var plan=plan(FrameConstants.SECTOR_BLOCKS,-FrameConstants.SECTOR_BLOCKS);
        for(var before:new PhysicalChunkPosition[]{new PhysicalChunkPosition(0,0),new PhysicalChunkPosition(-1,-1),new PhysicalChunkPosition(FrameConstants.SECTOR_CHUNKS,-FrameConstants.SECTOR_CHUNKS)}) {
            long packed=ChunkDestinationCoordinates.pack(before);var p=ChunkDestinationCoordinates.project(plan,packed);
            assertEquals(before,p.before());assertEquals(ZERO.chunkKey(before),p.logical());
            assertEquals(p.logical(),plan.after().chunkKey(p.after()));
            assertEquals(new PhysicalChunkPosition(before.x()-FrameConstants.SECTOR_CHUNKS,before.z()+FrameConstants.SECTOR_CHUNKS),p.after());
        }
        assertEquals(0,ChunkDestinationCoordinates.project(plan,ChunkDestinationCoordinates.pack(new PhysicalChunkPosition(FrameConstants.SECTOR_CHUNKS,-FrameConstants.SECTOR_CHUNKS))).destinationPacked());
    }
    @Test void reversePlanRestoresNativePackedKeyIncludingNegativeCoordinates() {
        var forward=plan(FrameConstants.SECTOR_BLOCKS,FrameConstants.SECTOR_BLOCKS);var reverse=new RebasePlan(forward.after(),ZERO,-FrameConstants.SECTOR_BLOCKS,-FrameConstants.SECTOR_BLOCKS);
        for(var source:new PhysicalChunkPosition[]{new PhysicalChunkPosition(0,0),new PhysicalChunkPosition(-13,77),new PhysicalChunkPosition(1000,-819)}) {
            long packed=ChunkDestinationCoordinates.pack(source);
            assertEquals(packed,ChunkDestinationCoordinates.project(reverse,ChunkDestinationCoordinates.project(forward,packed).destinationPacked()).destinationPacked());
        }
    }
    @Test void exactDestinationBoundaryAcceptedAndOutsideRefused() {
        var plan=plan(FrameConstants.SECTOR_BLOCKS,0);int limit=PhysicalChunkPosition.LIMIT;
        var valid=new PhysicalChunkPosition(-limit+FrameConstants.SECTOR_CHUNKS,limit-1);
        assertEquals(new PhysicalChunkPosition(-limit,limit-1),ChunkDestinationCoordinates.project(plan,ChunkDestinationCoordinates.pack(valid)).after());
        assertThrows(IllegalArgumentException.class,()->ChunkDestinationCoordinates.project(plan,ChunkDestinationCoordinates.pack(new PhysicalChunkPosition(-limit,0))));
        long illegal=(long)Integer.MAX_VALUE;
        assertThrows(IllegalArgumentException.class,()->ChunkDestinationCoordinates.project(plan,illegal));
    }
    @Test void arbitraryPrecisionSourceIdentityIsPreservedWithoutDoubleConversion() {
        var huge=BigInteger.TEN.pow(400);var origin=new SimulationOrigin(ZERO.space(),huge,huge.negate());
        var plan=new RebasePlan(origin,origin.shifted(FrameConstants.SECTOR_BLOCKS,0),FrameConstants.SECTOR_BLOCKS,0);
        var p=ChunkDestinationCoordinates.project(plan,0);
        assertEquals(origin.chunkKey(new PhysicalChunkPosition(0,0)),p.logical());
        assertEquals(p.logical(),plan.after().chunkKey(p.after()));
    }
    @Test void callbackBearingIntegerSubclassRefusesBeforeProjection() {
        var foreign = new BigInteger("1") { private static final long serialVersionUID = 1L; };
        var after = new SimulationOrigin(ZERO.space(), foreign, BigInteger.ZERO);
        var plan = new RebasePlan(ZERO,after,FrameConstants.SECTOR_BLOCKS,0);
        assertThrows(IllegalArgumentException.class,()->ChunkDestinationCoordinates.project(plan,0));
    }
    @Test void invalidEmptyMisalignedAndCrossSpacePlansRefuse() {
        assertThrows(IllegalArgumentException.class,()->new RebasePlan(ZERO,ZERO,0,0));
        assertThrows(IllegalArgumentException.class,()->plan(16,0));
        var other=SimulationOrigin.zero(new SpaceId("minecraft:the_end")).shifted(FrameConstants.SECTOR_BLOCKS,0);
        assertThrows(IllegalArgumentException.class,()->new RebasePlan(ZERO,other,FrameConstants.SECTOR_BLOCKS,0));
    }
}
