package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.management.ManagementFactory;
import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StrongholdRingTest {
    private static final SpaceId SPACE = new SpaceId("unbound:overworld");

    @Test void radiusAndCountFollowSpecifiedFormulaAtArbitraryMagnitude() {
        var rings = new LogicalStrongholdRings(77, SPACE, List.of());
        for (BigInteger k : List.of(BigInteger.valueOf(8), BigInteger.valueOf(37), BigInteger.TEN.pow(100))) {
            BigInteger n = rings.count(k);
            assertEquals(k.add(BigInteger.valueOf(3)).multiply(BigInteger.valueOf(4)), n);
            for (BigInteger i : List.of(BigInteger.ZERO, n.divide(BigInteger.TWO), n.subtract(BigInteger.ONE))) {
                var candidate = rings.candidate(k, i);
                BigInteger r = rings.radius(k, i);
                BigInteger nominal = k.multiply(BigInteger.valueOf(192)).add(BigInteger.valueOf(128));
                assertTrue(r.subtract(nominal).abs().compareTo(BigInteger.valueOf(40)) <= 0);
                // Approved square rings retain the exact stated radius in L-infinity norm.
                BigInteger norm=candidate.x().toBigIntegerExact().abs().max(candidate.z().toBigIntegerExact().abs());
                assertEquals(r,norm);
                assertEquals(candidate, rings.candidate(k, i));
            }
        }
    }

    @Test void localQueryFindsAnEnormousRingWithoutWalkingPrecedingRings() {
        var rings = new LogicalStrongholdRings(19, SPACE, List.of());
        BigInteger k = BigInteger.TEN.pow(100), q = k.add(BigInteger.valueOf(3));
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
            for (BigInteger i : List.of(BigInteger.ZERO, q.subtract(BigInteger.ONE), q, q.multiply(BigInteger.TWO), rings.count(k).subtract(BigInteger.ONE))) {
                var candidate = rings.candidate(k, i);
                var found = rings.query(candidate, 1);
                assertTrue(found.contains(candidate), "local query must find the candidate it is centered on");
                assertTrue(found.size() < 16, "a small query must stay local");
            }
        });
    }

    @Test void localQueriesMatchExhaustiveSmallOuterRings() {
        var rings = new LogicalStrongholdRings(741, SPACE, List.of());
        var all = new ArrayList<LogicalChunkKey>();
        for (int k = 8; k <= 14; k++) {
            BigInteger ring = BigInteger.valueOf(k);
            for (int i = 0; i < 4 * (k + 3); i++) all.add(rings.candidate(ring, BigInteger.valueOf(i)));
        }
        for (int j = 0; j < all.size(); j += 17) {
            var center = all.get(j);
            int radius = 30;
            var expected = all.stream().filter(p -> p.x().subtract(center.x()).abs().compareTo(BigInteger.valueOf(radius)) <= 0
                    && p.z().subtract(center.z()).abs().compareTo(BigInteger.valueOf(radius)) <= 0).sorted(StrongholdRingTest::compare).toList();
            var actual = rings.query(center, radius).stream().sorted(StrongholdRingTest::compare).toList();
            assertEquals(expected, actual);
        }
    }

    @Test void widerQueriesCrossQuadrantsAndNeighbouringRingsWithoutMissingCandidates() {
        var rings = new LogicalStrongholdRings(42, SPACE, List.of());
        var all = new ArrayList<LogicalChunkKey>();
        for (int k = 8; k <= 17; k++) {
            for (int i = 0; i < 4 * (k + 3); i++) all.add(rings.candidate(BigInteger.valueOf(k), BigInteger.valueOf(i)));
        }
        for (int i = 0; i < 60; i += 3) {
            var c = rings.candidate(BigInteger.valueOf(12), BigInteger.valueOf(i));
            var center = new LogicalChunkKey(SPACE, c.x().add(BigInteger.valueOf(150)), c.z().subtract(BigInteger.valueOf(100)));
            int radius = 250;
            var expected = all.stream().filter(p -> p.x().subtract(center.x()).abs().compareTo(BigInteger.valueOf(radius)) <= 0
                    && p.z().subtract(center.z()).abs().compareTo(BigInteger.valueOf(radius)) <= 0).sorted(StrongholdRingTest::compare).toList();
            assertEquals(expected, rings.query(center, radius).stream().sorted(StrongholdRingTest::compare).toList());
        }
    }

    @Test void vanillaCandidatesAreKeptExactlyAndInputsAreChecked() {
        var legacy = new ArrayList<LogicalChunkKey>();
        for (int i = 0; i < 128; i++) legacy.add(new LogicalChunkKey(SPACE, BigInteger.valueOf(i), BigInteger.valueOf(-i)));
        var rings = new LogicalStrongholdRings(1, SPACE, legacy);
        legacy.clear();
        var center = new LogicalChunkKey(SPACE, BigInteger.ZERO, BigInteger.ZERO);
        assertEquals(128, rings.query(center, 128).size());
        assertThrows(IllegalArgumentException.class, () -> rings.count(BigInteger.valueOf(7)));
        assertThrows(IllegalArgumentException.class, () -> rings.candidate(BigInteger.valueOf(8), BigInteger.valueOf(-1)));
        assertThrows(IllegalArgumentException.class, () -> rings.candidate(BigInteger.valueOf(8), rings.count(BigInteger.valueOf(8))));
        assertThrows(IllegalArgumentException.class, () -> rings.query(center, -1));
    }

    @Test void squareFaceRoundingMatchesAnIndependentDenseRationalOracle() {
        var rings=new LogicalStrongholdRings(77,SPACE,List.of());
        for(int k:new int[]{8,9,37,1024}) {
            BigInteger ring=BigInteger.valueOf(k),q=ring.add(BigInteger.valueOf(3));
            int rotation=(int)((GenerationSeed.hash("unbound-stronghold-rotation-v1",77,SPACE,1,ring)>>>16)&3);
            for(int i=0;i<4*(k+3);i++) {
                BigInteger index=BigInteger.valueOf(i),radius=rings.radius(ring,index);
                BigInteger s=index.remainder(q).shiftLeft(1).subtract(q),numerator=radius.multiply(s);
                BigInteger secondary=numerator.abs().shiftLeft(1).add(q).divide(q.shiftLeft(1));
                if(numerator.signum()<0)secondary=secondary.negate();
                BigInteger x=radius,z=secondary;
                for(int turn=0;turn<((i/(k+3)+rotation)&3);turn++){BigInteger old=x;x=z.negate();z=old;}
                assertEquals(new LogicalChunkKey(SPACE,x,z),rings.candidate(ring,index));
            }
        }
    }

    @Test void repeatedCornerQueriesReuseOnlyTheCurrentOriginsExactChunkBases() {
        var p = ExactInteger.pow2(ExactInteger.TEN.pow(100));
        var sector = p.floorDivRem(FrameConstants.SECTOR_CHUNKS)[0];
        var first = new SimulationOrigin(SPACE, sector, sector.negate());
        var second = first.shifted(FrameConstants.SECTOR_BLOCKS, -FrameConstants.SECTOR_BLOCKS);
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        var pos = GenerationChunkPosition.query(-23, 47);
        var expected = new LogicalChunkKey(SPACE, p.subtract(ExactInteger.of(23)), p.negate().add(ExactInteger.of(47)));
        assertEquals(expected, pos.logical(first));
        assertEquals(pos, GenerationChunkPosition.project(first, expected));
        var other = new SimulationOrigin(new SpaceId("foreign:other"), sector, sector.negate());
        assertNotEquals(expected, pos.logical(other));
        assertThrows(IllegalArgumentException.class, () -> GenerationChunkPosition.project(other, expected));
        var neighbor = new GenerationChunkPosition(-23 - FrameConstants.SECTOR_CHUNKS, 47 + FrameConstants.SECTOR_CHUNKS);
        assertEquals(expected, neighbor.logical(second));
        assertEquals(expected, pos.logical(first));
        long start = bean.getCurrentThreadAllocatedBytes();
        LogicalChunkKey key = null;
        for (int i = 0; i < 16; i++) key = GenerationChunkPosition.query(i - 38, 62 - i).logical(first);
        long bytes = bean.getCurrentThreadAllocatedBytes() - start;
        assertEquals(expected, key);
        System.out.println("UNBOUND_CORNER_COLUMNS bytes=" + bytes);
        assertTrue(bytes < 8L * 1024 * 1024, "repeated sector projection allocated " + bytes);
    }

    @Test void periodicFaceBasesKeepSharedPagesDuringSmallShifts() {
        var ring = ExactInteger.pow2(ExactInteger.TEN.pow(100)).floorDivRem(192)[0];
        var q = ring.add(ExactInteger.of(3));
        var bean = assertInstanceOf(com.sun.management.ThreadMXBean.class, ManagementFactory.getThreadMXBean());
        assertTrue(bean.isThreadAllocatedMemoryEnabled());
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        var twice = q.shiftLeft(1);
        long bytes = bean.getThreadAllocatedBytes(id) - before;
        long sumStart = bean.getThreadAllocatedBytes(id);
        var sum = q.add(q);
        long sumBytes = bean.getThreadAllocatedBytes(id) - sumStart;
        assertEquals(sum, twice);
        var last = twice.subtract(ExactInteger.ONE);
        long trimStart = bean.getThreadAllocatedBytes(id);
        var offset = last.subtract(q);
        long trimBytes = bean.getThreadAllocatedBytes(id) - trimStart;
        assertEquals(q.subtract(ExactInteger.ONE), offset);
        System.out.println("UNBOUND_FACE_TRIM bytes=" + trimBytes);
        assertTrue(trimBytes < 1536L * 1024, "periodic face subtraction allocated " + trimBytes);
        System.out.println("UNBOUND_FACE_SUM bytes=" + sumBytes);
        assertTrue(sumBytes < 4L * 1024 * 1024, "periodic face addition allocated " + sumBytes);
        System.out.println("UNBOUND_FACE_SHIFT bytes=" + bytes);
        assertTrue(bytes < 16L * 1024 * 1024, "periodic face shift allocated " + bytes);
        var rings = new LogicalStrongholdRings(19, SPACE, List.of());
        assertEquals(twice.add(twice), rings.count(ring));
        assertEquals(twice.negate(), q.negate().shiftLeft(1));
    }

    @Test void signedPageShiftsMatchIndependentDenseResultsAcrossCarryWidths() {
        var random = new java.util.Random(741);
        for (int bits : new int[]{4097, 8191, 8192, 8193, 65537}) {
            var top = BigInteger.ONE.shiftLeft(bits - 1);
            for (var n : List.of(top, top.add(BigInteger.ONE), top.shiftLeft(1).subtract(BigInteger.ONE),
                    new BigInteger(bits, random).or(top))) {
                for (var signed : List.of(n, n.negate())) {
                    var value = ExactInteger.of(signed);
                    for (int shift : new int[]{0, 1, 2, 9, 17, 30, 31}) {
                        var expected = ExactInteger.of(signed.shiftLeft(shift));
                        var actual = value.shiftLeft(shift);
                        assertEquals(expected, actual);
                        assertEquals(expected.hashCode(), actual.hashCode());
                        assertEquals(value, actual.shiftRight(shift));
                    }
                }
            }
        }
    }

    @Test void hugeDiagonalChartsQueryCornersWithoutDenseRootsOrMissingLocalCandidates() {
        var rings=new LogicalStrongholdRings(19,SPACE,List.of());
        ExactInteger huge=ExactInteger.pow2(ExactInteger.TEN.pow(100));
        ExactInteger anchor=huge.floorDivRem(192)[0];
        var localCandidates=new ArrayList<LogicalChunkKey>();
        // At these corner windows, even4 face steps exceed the complete query reach.
        // Enumerate independently around all four corners and seven adjacent rings.
        for(int dk=-3;dk<=3;dk++) {
            ExactInteger ring=anchor.add(ExactInteger.of(dk)),q=ring.add(ExactInteger.of(3));
            for(int face=0;face<4;face++) {
                ExactInteger base=q.multiply(ExactInteger.of(face));
                for(int j=0;j<4;j++) {
                    ExactInteger offset=ExactInteger.of(j);
                    localCandidates.add(rings.candidate(ring,base.add(offset)));
                    localCandidates.add(rings.candidate(ring,base.add(q).subtract(ExactInteger.ONE).subtract(offset)));
                }
            }
        }
        for(int sx:new int[]{-1,1})for(int sz:new int[]{-1,1})for(int offset:new int[]{-127,37,127}) {
            var center=new LogicalChunkKey(SPACE,huge.multiply(ExactInteger.of(sx)).add(ExactInteger.of(offset)),huge.multiply(ExactInteger.of(sz)).subtract(ExactInteger.of(offset)));
            var expected=localCandidates.stream().filter(p->p.x().subtract(center.x()).abs().compareTo(ExactInteger.of(128))<=0&&p.z().subtract(center.z()).abs().compareTo(ExactInteger.of(128))<=0).distinct().sorted(StrongholdRingTest::compare).toList();
            assertEquals(expected,rings.query(center,128).stream().sorted(StrongholdRingTest::compare).toList());
            var chart=GenerationChunkGeometry.chart(SimulationOrigin.zero(SPACE),SPACE,center);
            var shifted=chart.origin().shifted(FrameConstants.SECTOR_BLOCKS,-FrameConstants.SECTOR_BLOCKS);
            var physical=GenerationChunkGeometry.physical(shifted,SPACE,center);
            var translated=GenerationChunkGeometry.logical(shifted,SPACE,physical.x(),physical.z());
            assertEquals(rings.query(center,128),rings.query(translated,128));
        }
        var corner=rings.candidate(anchor,ExactInteger.ZERO);
        assertTrue(rings.query(corner,0).contains(corner));
    }

    private static int compare(LogicalChunkKey a, LogicalChunkKey b) {
        int x = a.x().compareTo(b.x());
        return x == 0 ? a.z().compareTo(b.z()) : x;
    }
}
