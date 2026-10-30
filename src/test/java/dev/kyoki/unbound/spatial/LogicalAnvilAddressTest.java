package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LogicalAnvilAddressTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");
    private static final int[] EDGES = {-FrameConstants.SECTOR_CHUNKS - 1, -FrameConstants.SECTOR_CHUNKS, -513, -512, -33, -32, -1, 0, 31, 32, 511, 512, FrameConstants.SECTOR_CHUNKS - 1, FrameConstants.SECTOR_CHUNKS};

    @Test void nativeAndLogicalRegionSlotsMatchIndependentSignedFloorOracles() {
        for (int x : EDGES) for (int z : EDGES) {
            var key = new LogicalChunkKey(SPACE, BigInteger.valueOf(x), BigInteger.valueOf(z));
            var address = LogicalAnvilAddress.of(key);
            assertEquals(key, address.key());
            assertEquals(new LogicalRegionKey(SPACE, BigInteger.valueOf(Math.floorDiv(x, 32)),
                    BigInteger.valueOf(Math.floorDiv(z, 32))), address.region());
            assertEquals(new SimulationOrigin(SPACE, BigInteger.valueOf(Math.floorDiv(x, FrameConstants.SECTOR_CHUNKS)),
                    BigInteger.valueOf(Math.floorDiv(z, FrameConstants.SECTOR_CHUNKS))), address.storageFrame());
            assertEquals(new PhysicalChunkPosition(Math.floorMod(x, FrameConstants.SECTOR_CHUNKS), Math.floorMod(z, FrameConstants.SECTOR_CHUNKS)), address.physical());
            assertEquals(Math.floorMod(x, 32), address.physical().x() & 31);
            assertEquals(Math.floorMod(z, 32), address.physical().z() & 31);
            assertEquals(key, address.storageFrame().chunkKey(address.physical()));
        }
    }

    @Test void hugeMixedSignCoordinatesRemainExactBeforeBoundedProjection() {
        var huge = BigInteger.TEN.pow(300);
        for (int signX : new int[]{-1, 1}) for (int signZ : new int[]{-1, 1}) {
            for (int offsetX : EDGES) for (int offsetZ : EDGES) {
                var x = huge.multiply(BigInteger.valueOf(signX)).add(BigInteger.valueOf(offsetX));
                var z = huge.multiply(BigInteger.valueOf(signZ)).add(BigInteger.valueOf(offsetZ));
                var key = new LogicalChunkKey(SPACE, x, z);
                var address = LogicalAnvilAddress.of(key);
                // Positive-divisor mod is nonnegative even for negative coordinates.
                // Subtracting that remainder gives an independent exact floor quotient.
                var physicalX = x.mod(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS));
                var physicalZ = z.mod(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS));
                var sectorX = x.subtract(physicalX).divide(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS));
                var sectorZ = z.subtract(physicalZ).divide(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS));
                var regionX = x.subtract(x.mod(BigInteger.valueOf(32))).divide(BigInteger.valueOf(32));
                var regionZ = z.subtract(z.mod(BigInteger.valueOf(32))).divide(BigInteger.valueOf(32));
                assertEquals(new SimulationOrigin(SPACE, sectorX, sectorZ), address.storageFrame());
                assertEquals(new LogicalRegionKey(SPACE, regionX, regionZ), address.region());
                assertEquals(new PhysicalChunkPosition(physicalX.intValueExact(), physicalZ.intValueExact()), address.physical());
                assertTrue(address.storageFrame().sectorX().toBigIntegerExact().abs().bitLength() > Long.SIZE);
                assertTrue(address.storageFrame().sectorZ().toBigIntegerExact().abs().bitLength() > Long.SIZE);
                assertEquals(key, address.storageFrame().chunkKey(address.physical()));
                assertTrue(address.digest().matches("[0-9a-f]{64}"));
            }
        }
    }

    @Test void allNativeSlotsInOneLogicalRegionShareItsDigestAndStorageFrame() {
        var huge = BigInteger.TEN.pow(300);
        for (var region : new LogicalRegionKey[]{
                new LogicalRegionKey(SPACE, BigInteger.valueOf(-17), BigInteger.valueOf(-1)),
                new LogicalRegionKey(SPACE, BigInteger.ZERO, BigInteger.valueOf(15)),
                new LogicalRegionKey(SPACE, BigInteger.valueOf(16), BigInteger.valueOf(-16)),
                new LogicalRegionKey(SPACE, huge.negate().subtract(BigInteger.ONE), huge.add(BigInteger.ONE))}) {
            var first = LogicalAnvilAddress.of(region.chunk(0, 0));
            var nativeSlots = new HashSet<Integer>();
            for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) {
                var address = LogicalAnvilAddress.of(region.chunk(x, z));
                assertEquals(region, address.region());
                assertEquals(first.digest(), address.digest());
                assertEquals(first.storageFrame(), address.storageFrame());
                assertEquals(x, address.physical().x() & 31);
                assertEquals(z, address.physical().z() & 31);
                assertTrue(nativeSlots.add((address.physical().z() & 31) * 32 + (address.physical().x() & 31)));
            }
            assertEquals(1024, nativeSlots.size());
        }
    }

    @Test void regionDigestUsesTheSpecifiedSpaceAndCanonicalDecimalTuple() {
        // Independently calculated SHA-256 vectors pin separators, signs, decimal
        // text, lowercase hexadecimal and the absence of a trailing newline.
        assertEquals("212c59f87d7bc8868e1f35e7c4dbb781220b7117cbb97283ee8960525f5cfef8",
                LogicalAnvilAddress.of(key(SPACE, 0, 0)).digest());
        assertEquals("d46ea6bc264c4efc25d25f18b1259590ab09a3ad157228d466c44425f4d7f552",
                LogicalAnvilAddress.of(key(SPACE, -1, 512)).digest());
        var moon = new SpaceId("example:moon");
        assertEquals("3aca9ec7091eb500d1c212b17131a7f2cdb7aa1718493deabb429fea646bdfaf",
                LogicalAnvilAddress.of(key(moon, 0, 0)).digest());
        var a = LogicalAnvilAddress.of(key(SPACE, 0, 0));
        var b = LogicalAnvilAddress.of(key(moon, 0, 0));
        assertEquals(a.physical(), b.physical());
        assertNotEquals(a.region(), b.region());
        assertNotEquals(a.digest(), b.digest());
    }

    @Test void differentLogicalRegionsWithMatchingNativeSlotsHaveDistinctBoundedNames() {
        var huge = BigInteger.TEN.pow(300).multiply(BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS));
        var digests = new HashSet<String>();
        var regions = new HashSet<LogicalRegionKey>();
        for (var space : new SpaceId[]{SPACE, new SpaceId("example:dimension/path_with-dashes.0")}) {
            for (var x : new BigInteger[]{BigInteger.valueOf(-FrameConstants.SECTOR_CHUNKS), BigInteger.ZERO, BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS), huge}) {
                for (var z : new BigInteger[]{BigInteger.valueOf(-FrameConstants.SECTOR_CHUNKS), BigInteger.ZERO, BigInteger.valueOf(FrameConstants.SECTOR_CHUNKS), huge.negate()}) {
                    var address = LogicalAnvilAddress.of(new LogicalChunkKey(space, x.add(BigInteger.valueOf(31)), z.add(BigInteger.valueOf(7))));
                    assertEquals(new PhysicalChunkPosition(31, 7), address.physical());
                    assertTrue(regions.add(address.region()));
                    assertTrue(digests.add(address.digest()));
                    assertEquals(64, address.digest().length());
                    assertTrue(address.digest().matches("[0-9a-f]{64}"));
                }
            }
        }
        assertEquals(32, regions.size());
        assertEquals(regions.size(), digests.size());
    }

    @Test void logicalIdentityDeterminesAddressEqualityAndNullKeysRefuse() {
        var a = LogicalAnvilAddress.of(key(SPACE, -513, 512));
        var b = LogicalAnvilAddress.of(key(new SpaceId("minecraft:overworld"), -513, 512));
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, LogicalAnvilAddress.of(key(SPACE, -1, 512)));
        assertNotEquals(a, LogicalAnvilAddress.of(key(new SpaceId("example:moon"), -513, 512)));
        assertThrows(NullPointerException.class, () -> LogicalAnvilAddress.of(null));
    }

    @Test void symbolicNativeAnvilKeyKeepsLowRemaindersWithoutExpandingZeroSpans() {
        ExactInteger n=ExactInteger.TEN.pow(100),power=ExactInteger.pow2(n.subtract(ExactInteger.of(4)));
        var key=new LogicalChunkKey(SPACE,power.negate().subtract(ExactInteger.of(3)),power.add(ExactInteger.ONE));
        var address=LogicalAnvilAddress.of(key);
        ExactInteger regionPower=ExactInteger.pow2(n.subtract(ExactInteger.of(9)));
        assertEquals(new LogicalRegionKey(SPACE,regionPower.negate().subtract(ExactInteger.ONE),regionPower),address.region());
        int shift=Integer.numberOfTrailingZeros(FrameConstants.SECTOR_CHUNKS);
        ExactInteger sectorPower=ExactInteger.pow2(n.subtract(ExactInteger.of(4L+shift)));
        assertEquals(new SimulationOrigin(SPACE,sectorPower.negate().subtract(ExactInteger.ONE),sectorPower),address.storageFrame());
        assertEquals(new PhysicalChunkPosition(FrameConstants.SECTOR_CHUNKS-3,1),address.physical());
        assertEquals(29,key.regionAddress().localX());assertEquals(1,key.regionAddress().localZ());
        assertEquals(key,address.storageFrame().chunkKey(address.physical()));
        assertEquals(64,address.digest().length());
    }

    @Test void capturedSymbolicBorrowIntervalsKeepNativeRoutingAndStructureCellsLocal() {
        ExactInteger n=ExactInteger.TEN.pow(100),power=ExactInteger.pow2(n.add(ExactInteger.of(13)));
        var key=new LogicalChunkKey(SPACE,power.add(ExactInteger.of(13)),power.negate().add(ExactInteger.of(17)));
        var address=LogicalAnvilAddress.of(key);
        ExactInteger regionPower=ExactInteger.pow2(n.add(ExactInteger.of(8)));
        assertEquals(new LogicalRegionKey(SPACE,regionPower,regionPower.negate()),address.region());
        assertEquals(new PhysicalChunkPosition(13,17),address.physical());
        assertEquals(13,key.regionAddress().localX());assertEquals(17,key.regionAddress().localZ());
        assertEquals(key,address.storageFrame().chunkKey(address.physical()));
        var frame=address.storageFrame();var translated=frame.shifted(FrameConstants.SECTOR_BLOCKS,-FrameConstants.SECTOR_BLOCKS);
        for(int spacing:new int[]{1,3,17,31,34,64,127,4096}) {
            var cell=GenerationStructureCell.containing(frame,13,17,spacing);
            int x=cell.physicalBlockX()/16,z=cell.physicalBlockZ()/16;
            assertEquals(0,cell.physicalBlockX()%16);assertEquals(0,cell.physicalBlockZ()%16);
            assertTrue(x<=13&&13-x<spacing);assertTrue(z<=17&&17-z<spacing);
            assertEquals(new PhysicalChunkPosition(13,17),cell.candidate(13-x,17-z));
            var moved=GenerationStructureCell.containing(translated,13-FrameConstants.SECTOR_CHUNKS,17+FrameConstants.SECTOR_CHUNKS,spacing);
            assertEquals(cell.physicalBlockX()-FrameConstants.SECTOR_BLOCKS,moved.physicalBlockX());
            assertEquals(cell.physicalBlockZ()+FrameConstants.SECTOR_BLOCKS,moved.physicalBlockZ());
            assertEquals(new PhysicalChunkPosition(13-FrameConstants.SECTOR_CHUNKS,17+FrameConstants.SECTOR_CHUNKS),moved.candidate(13-x,17-z));
        }
    }

    private static LogicalChunkKey key(SpaceId space, long x, long z) {
        return new LogicalChunkKey(space, BigInteger.valueOf(x), BigInteger.valueOf(z));
    }
}
