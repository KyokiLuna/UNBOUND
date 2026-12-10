package dev.kyoki.unbound.spatial;

import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Vanilla's first128 candidates plus exact square (L-infinity) outer rings. Ring k>=8 has
 * 4(k+3) candidates and radius128+192k+jitter[-40,40] chunks. Each face uses rational
 * directions; a seeded quarter-turn preserves the square norm. Both forward placement
 * and a local inverse query use small divisors and bounded corrections, even when the
 * ring's bit length itself exceeds Java's primitive indexes.
 */
public final class LogicalStrongholdRings {
    private static final ExactInteger FIRST_OUTER=ExactInteger.of(8);
    private static final ExactInteger STEP=ExactInteger.of(192);
    private static final ExactInteger BASE=ExactInteger.of(128);
    private static final ExactInteger THREE=ExactInteger.of(3);
    private static final ExactInteger FACE_OFFSET=ExactInteger.of(448);
    private static final ExactInteger JITTER=ExactInteger.of(40);
    private static final int CORRECTION_BOUND=488;
    private final long worldSeed;
    private final SpaceId dimension;
    private final CoordinateIdentity coordinateIdentity;
    private final List<LogicalChunkKey> vanilla;
    private final LinkedHashMap<ExactInteger,Ring> charts=new LinkedHashMap<>(16,.75f,true);
    private final LinkedHashMap<CandidateKey,LogicalChunkKey> rawCandidates=new LinkedHashMap<>(64,.75f,true);

    /** Supply the complete128 native positions, or an empty list for only the extension. */
    public LogicalStrongholdRings(long worldSeed, SpaceId dimension, List<LogicalChunkKey> vanillaFirst128) {
        this(worldSeed, dimension, vanillaFirst128, CoordinateIdentity.LEGACY);
    }

    public LogicalStrongholdRings(long worldSeed, SpaceId dimension, List<LogicalChunkKey> vanillaFirst128,
                                  CoordinateIdentity coordinateIdentity) {
        this.worldSeed=worldSeed;this.dimension=Objects.requireNonNull(dimension,"dimension");
        this.coordinateIdentity = Objects.requireNonNull(coordinateIdentity);
        vanilla=List.copyOf(vanillaFirst128);
        if(!vanilla.isEmpty()&&vanilla.size()!=128)throw new IllegalArgumentException("Vanilla adapter must supply all128 candidates");
        if(vanilla.stream().anyMatch(p->!dimension.equals(p.space())))throw new IllegalArgumentException("Cross-dimension vanilla candidates");
    }

    public java.math.BigInteger count(java.math.BigInteger ring){return count(ExactInteger.of(ring)).toBigIntegerExact();}
    public java.math.BigInteger radius(java.math.BigInteger ring,java.math.BigInteger index){return radius(ExactInteger.of(ring),ExactInteger.of(index)).toBigIntegerExact();}
    public LogicalChunkKey candidate(java.math.BigInteger ring,java.math.BigInteger index){return candidate(ExactInteger.of(ring),ExactInteger.of(index));}
    public ExactInteger count(ExactInteger ring){requireRing(ring);return ring.add(THREE).shiftLeft(2);}
    public ExactInteger radius(ExactInteger ring,ExactInteger index){requireIndex(ring,index);return nominal(ring).add(ExactInteger.of(jitter(ring,index)));}
    public LogicalChunkKey candidate(ExactInteger ring,ExactInteger index){
        requireIndex(ring,index);Ring chart=chart(ring);int face=0;ExactInteger j=index;
        while(j.compareTo(chart.q)>=0){j=j.subtract(chart.q);face++;}
        return candidate(ring,face,j,chart);
    }

    public long biomeSeed(LogicalChunkKey candidate) {
        if(!dimension.equals(candidate.space()))throw new IllegalArgumentException("Cross-dimension stronghold candidate");
        return GenerationSeed.hash("unbound-stronghold-biome-v1", worldSeed, dimension, 1, coordinateIdentity,
                candidate.x(), candidate.z());
    }

    public List<LogicalChunkKey> query(LogicalChunkKey center,int radiusChunks){return query(center,radiusChunks,0);}
    /** Inclusive local square, including a separate finite biome-adjustment margin. */
    public List<LogicalChunkKey> query(LogicalChunkKey center,int radiusChunks,int adjustmentMargin) {
        Objects.requireNonNull(center,"center");
        if(!dimension.equals(center.space()))throw new IllegalArgumentException("Cross-dimension stronghold query");
        if(radiusChunks<0||adjustmentMargin<0)throw new IllegalArgumentException("Negative query radius");
        long boundedReach=(long)radiusChunks+adjustmentMargin;
        ExactInteger reach=ExactInteger.of(boundedReach),largest=center.x().abs().max(center.z().abs());
        var found=new LinkedHashSet<LogicalChunkKey>();
        for(var p:vanilla)if(inside(p,center,reach))found.add(p);

        ExactInteger firstNumerator=largest.subtract(reach).subtract(BASE).subtract(JITTER);
        ExactInteger first=(firstNumerator.signum()<=0?FIRST_OUTER:ceil(firstNumerator,STEP)).max(FIRST_OUTER);
        ExactInteger last=largest.add(reach).subtract(BASE).add(JITTER).divide(STEP);
        // secondary=192(2j-q)+correction, |correction|<=488. This inverse
        // window includes every possible jitter and exact rounding outcome.
        int neighbours=Math.toIntExact((boundedReach+CORRECTION_BOUND)/384+2);
        ExactInteger spread=ExactInteger.of(neighbours),inclusive=spread.add(ExactInteger.ONE);
        for(ExactInteger ring=first;ring.compareTo(last)<=0;ring=ring.add(ExactInteger.ONE)) {
            Ring chart=chart(ring);
            for(int face=0;face<4;face++) {
                Vector local=turn(center.x(),center.z(),(4-((face+chart.rotation)&3))&3);
                if(local.x.subtract(chart.nominal).abs().compareTo(reach.add(JITTER))>0)continue;
                ExactInteger estimate=local.z.add(chart.nominal).add(FACE_OFFSET).floorDivRem(384)[0];
                ExactInteger start=estimate.subtract(spread).max(ExactInteger.ZERO),end=estimate.add(inclusive).min(chart.q);
                for(ExactInteger j=start;j.compareTo(end)<0;j=j.add(ExactInteger.ONE)) {
                    var p=candidate(ring,face,j,chart);
                    if(inside(p,center,reach))found.add(p);
                }
            }
        }
        return List.copyOf(found);
    }

    private record CandidateKey(ExactInteger ring,int face,ExactInteger j){}
    private LogicalChunkKey candidate(ExactInteger ring,int face,ExactInteger j,Ring chart) {
        CandidateKey key=new CandidateKey(ring,face,j);
        synchronized(rawCandidates) {
            LogicalChunkKey known=rawCandidates.get(key);if(known!=null)return known;
            // Query the immutable identity before reconstructing a huge face index.
            LogicalChunkKey created=generateCandidate(ring,chart.faceBases.get(face).add(j),face,j,chart);
            rawCandidates.put(key,created);if(rawCandidates.size()>256)rawCandidates.remove(rawCandidates.keySet().iterator().next());
            return created;
        }
    }
    private LogicalChunkKey generateCandidate(ExactInteger ring,ExactInteger index,int face,ExactInteger j,Ring chart) {
        ExactInteger fromEnd=chart.q.subtract(j);
        ExactInteger s=j.compareTo(fromEnd)<=0?j.shiftLeft(1).subtract(chart.q):chart.q.subtract(fromEnd.shiftLeft(1));
        int jitter=Math.toIntExact(jitter(ring,index)),factor=448-jitter;
        ExactInteger radius=chart.nominal.add(ExactInteger.of(jitter));
        ExactInteger magnitude=s.abs(),edge=chart.q.subtract(magnitude),secondary;
        if(magnitude.compareTo(edge)<=0) {
            // Within half a correction unit of the face midpoint, correction rounds to zero.
            boolean midpoint=magnitude.multiply(ExactInteger.of(2L*factor)).compareTo(chart.q)<=0;
            secondary=s.multiply(STEP).add(ExactInteger.of(midpoint?0:roundedCorrection(s,chart.q,-factor)));
        } else if(edge.multiply(ExactInteger.of(2L*factor)).compareTo(chart.q)<0) {
            // Near a corner the fractional correction is exactly +/-factor. Expanding
            // 192s would realign a huge periodic quotient; cancel the shared radius first.
            secondary=radius.subtract(edge.multiply(STEP));if(s.signum()<0)secondary=secondary.negate();
        } else secondary=s.multiply(STEP).add(ExactInteger.of(roundedCorrection(s,chart.q,-factor)));
        Vector placed=turn(radius,secondary,(face+chart.rotation)&3);
        return new LogicalChunkKey(dimension,placed.x,placed.z);
    }

    private static int roundedCorrection(ExactInteger s,ExactInteger q,int factor) {
        if(s.signum()==0)return 0;
        ExactInteger numerator=s.abs().multiply(ExactInteger.of(-factor));
        int low=0,high=CORRECTION_BOUND+1;
        while(high-low>1){int mid=(low+high)>>>1;if(numerator.compareTo(q.multiply(ExactInteger.of(mid)))>=0)low=mid;else high=mid;}
        ExactInteger remainder=numerator.subtract(q.multiply(ExactInteger.of(low)));
        if(remainder.shiftLeft(1).compareTo(q)>0)low++;
        return s.signum()>0?-low:low;
    }
    private long jitter(ExactInteger ring, ExactInteger index) {
        return Math.floorMod(GenerationSeed.hash("unbound-stronghold-radius-v1", worldSeed, dimension, 1, coordinateIdentity,
                ring, index), 81) - 40;
    }
    private static ExactInteger nominal(ExactInteger ring){return ring.multiply(STEP).add(BASE);}
    private Ring chart(ExactInteger ring) {
        synchronized(charts) {
            Ring existing=charts.get(ring);if(existing!=null)return existing;
            long seed=GenerationSeed.hash("unbound-stronghold-rotation-v1", worldSeed, dimension, 1, coordinateIdentity, ring);
            ExactInteger q=ring.add(THREE),twice=q.shiftLeft(1);
            Ring created=new Ring(q,nominal(ring),(int)((seed>>>16)&3),List.of(ExactInteger.ZERO,q,twice,twice.add(q)));
            charts.put(ring,created);if(charts.size()>64)charts.remove(charts.keySet().iterator().next());
            return created;
        }
    }
    private record Ring(ExactInteger q,ExactInteger nominal,int rotation,List<ExactInteger> faceBases){}
    private record Vector(ExactInteger x,ExactInteger z){}
    private static Vector turn(ExactInteger x,ExactInteger z,int quarterTurns) {
        return switch(quarterTurns){case 0->new Vector(x,z);case 1->new Vector(z.negate(),x);case 2->new Vector(x.negate(),z.negate());case 3->new Vector(z,x.negate());default->throw new IllegalArgumentException("Invalid quarter-turn");};
    }
    private static boolean inside(LogicalChunkKey p,LogicalChunkKey center,ExactInteger reach){return p.x().subtract(center.x()).abs().compareTo(reach)<=0&&p.z().subtract(center.z()).abs().compareTo(reach)<=0;}
    private static ExactInteger ceil(ExactInteger positive,ExactInteger denominator){return positive.add(denominator).subtract(ExactInteger.ONE).divide(denominator);}
    private static void requireRing(ExactInteger ring){Objects.requireNonNull(ring,"ring");if(ring.compareTo(FIRST_OUTER)<0)throw new IllegalArgumentException("Vanilla owns rings before k=8");}
    private void requireIndex(ExactInteger ring,ExactInteger index){
        Objects.requireNonNull(index,"index");requireRing(ring);
        if(index.signum()<0)throw new IllegalArgumentException("Candidate index outside ring");
        ExactInteger q=ring.add(THREE),remaining=index;
        // Four bounded comparisons prove index<4q without aligning a huge count merely to validate it.
        for(int face=0;face<4;face++){if(remaining.compareTo(q)<0)return;remaining=remaining.subtract(q);}
        throw new IllegalArgumentException("Candidate index outside ring");
    }
}
