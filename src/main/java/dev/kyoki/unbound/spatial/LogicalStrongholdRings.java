package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Lazy unbounded stronghold candidates. Vanilla supplies its first 128 positions unchanged. For outer ring k >= 8:
 * count = 4(k+3), radius = 128+192k+jitter[-40,40] chunks. A quadrant uses the exact rational circle parametrization
 * ((q²-j²)/(q²+j²), 2qj/(q²+j²)), q=k+3, followed by a seeded rational rotation. No absolute coordinate becomes a double.
 * Candidate chunk rounding changes the radius by less than one chunk. A local query searches radial/bearing intervals,
 * so a query at 10^100 never enumerates the intervening rings or the full circumference.
 */
public final class LogicalStrongholdRings {
    private static final BigInteger FIRST_OUTER = BigInteger.valueOf(8);
    private static final BigInteger STEP = BigInteger.valueOf(192);
    private static final BigInteger BASE = BigInteger.valueOf(128);
    private static final BigInteger THREE = BigInteger.valueOf(3);
    private static final BigInteger FOUR = BigInteger.valueOf(4);
    private static final BigInteger RADIAL_MARGIN = BigInteger.valueOf(42);
    private final long worldSeed;
    private final SpaceId dimension;
    private final List<LogicalChunkKey> vanilla;

    /** Pass the adapter's complete 128-position vanilla list, or an empty list when querying only the outer extension. */
    public LogicalStrongholdRings(long worldSeed, SpaceId dimension, List<LogicalChunkKey> vanillaFirst128) {
        this.worldSeed = worldSeed;
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.vanilla = List.copyOf(vanillaFirst128);
        if (!vanilla.isEmpty() && vanilla.size() != 128) throw new IllegalArgumentException("Vanilla adapter must supply all 128 candidates");
        if (vanilla.stream().anyMatch(p -> !dimension.equals(p.space()))) throw new IllegalArgumentException("Cross-dimension vanilla candidates");
    }

    public BigInteger count(BigInteger ring) {
        requireRing(ring);
        return ring.add(THREE).multiply(FOUR);
    }

    public BigInteger radius(BigInteger ring, BigInteger index) {
        requireIndex(ring, index);
        long jitter = Math.floorMod(GenerationSeed.hash("unbound-stronghold-radius-v1", worldSeed, dimension, 1, ring, index), 81) - 40;
        return ring.multiply(STEP).add(BASE).add(BigInteger.valueOf(jitter));
    }

    public LogicalChunkKey candidate(BigInteger ring, BigInteger index) {
        requireIndex(ring, index);
        return candidate(ring, index, rotation(ring));
    }

    /** Reservoir-search identity is the canonical raw candidate, independent of its temporary physical chart. */
    public long biomeSeed(LogicalChunkKey candidate) {
        if (!dimension.equals(candidate.space())) throw new IllegalArgumentException("Cross-dimension stronghold candidate");
        return GenerationSeed.hash("unbound-stronghold-biome-v1", worldSeed, dimension, 1, candidate.x(), candidate.z());
    }

    /** All candidates in an inclusive square around a logical chunk, with work bounded by query size and log(coordinate magnitude). */
    public List<LogicalChunkKey> query(LogicalChunkKey center, int radiusChunks) {
        return query(center, radiusChunks, 0);
    }

    /** The separate finite margin includes candidates whose bounded biome adjustment can enter the requested square. */
    public List<LogicalChunkKey> query(LogicalChunkKey center, int radiusChunks, int adjustmentMargin) {
        Objects.requireNonNull(center, "center");
        if (!dimension.equals(center.space())) throw new IllegalArgumentException("Cross-dimension stronghold query");
        if (radiusChunks < 0 || adjustmentMargin < 0) throw new IllegalArgumentException("Negative query radius");
        long boundedReach = (long) radiusChunks + adjustmentMargin;
        BigInteger reach = BigInteger.valueOf(boundedReach);
        var found = new LinkedHashSet<LogicalChunkKey>();
        for (var p : vanilla) if (inside(p, center, reach)) found.add(p);

        BigInteger minX = center.x().abs().subtract(reach).max(BigInteger.ZERO);
        BigInteger minZ = center.z().abs().subtract(reach).max(BigInteger.ZERO);
        BigInteger maxX = center.x().abs().add(reach), maxZ = center.z().abs().add(reach);
        BigInteger near = minX.pow(2).add(minZ.pow(2)).sqrt();
        BigInteger farSquared = maxX.pow(2).add(maxZ.pow(2));
        BigInteger far = farSquared.sqrt();
        if (!far.pow(2).equals(farSquared)) far = far.add(BigInteger.ONE);
        BigInteger lowerNumerator = near.subtract(BASE).subtract(RADIAL_MARGIN);
        BigInteger first = (lowerNumerator.signum() <= 0 ? FIRST_OUTER : ceil(lowerNumerator, STEP)).max(FIRST_OUTER);
        BigInteger last = far.subtract(BASE).add(RADIAL_MARGIN).divide(STEP);

        // In the smallest outer ring, distance along the rational arc per index is >= 147 chunks; the chord bound is >= 93.
        // radius/32 + 16 neighbours on each side safely covers a square's diagonal, radius jitter, and index rounding.
        int neighbours = Math.toIntExact(boundedReach / 32 + 16);
        BigInteger span = BigInteger.valueOf(2L * neighbours + 1);
        for (BigInteger ring = first; ring.compareTo(last) <= 0; ring = ring.add(BigInteger.ONE)) {
            BigInteger count = count(ring);
            Rotation rotation = rotation(ring);
            BigInteger start, end;
            if (count.compareTo(span) <= 0) { start = BigInteger.ZERO; end = count; }
            else {
                start = bearingIndex(ring, center.x(), center.z(), rotation).subtract(BigInteger.valueOf(neighbours));
                end = start.add(span);
            }
            for (BigInteger index = start; index.compareTo(end) < 0; index = index.add(BigInteger.ONE)) {
                var p = candidate(ring, index.mod(count), rotation);
                if (inside(p, center, reach)) found.add(p);
            }
        }
        return List.copyOf(found);
    }

    private LogicalChunkKey candidate(BigInteger ring, BigInteger index, Rotation rotation) {
        BigInteger q = ring.add(THREE);
        BigInteger[] quadrant = index.divideAndRemainder(q);
        int turn = quadrant[0].intValueExact(); // quotient is in [0, 4), checked by requireIndex or index.mod(count)
        BigInteger j = quadrant[1], denominator = q.pow(2).add(j.pow(2));
        Vector direction = turn(q.pow(2).subtract(j.pow(2)), q.multiply(j).shiftLeft(1), turn);
        BigInteger x = direction.x().multiply(rotation.x()).subtract(direction.z().multiply(rotation.z()));
        BigInteger z = direction.x().multiply(rotation.z()).add(direction.z().multiply(rotation.x()));
        BigInteger r = radius(ring, index), d = denominator.multiply(rotation.denominator());
        return new LogicalChunkKey(dimension, round(x.multiply(r), d), round(z.multiply(r), d));
    }

    /** Find the first direction at/after this bearing by exact cross products, in logarithmic time in the ring index. */
    private static BigInteger bearingIndex(BigInteger ring, BigInteger x, BigInteger z, Rotation rotation) {
        BigInteger ux = x.multiply(rotation.x()).add(z.multiply(rotation.z()));
        BigInteger uz = z.multiply(rotation.x()).subtract(x.multiply(rotation.z()));
        int quadrant = ux.signum() >= 0 ? (uz.signum() >= 0 ? 0 : 3) : (uz.signum() >= 0 ? 1 : 2);
        Vector local = turn(ux, uz, (4 - quadrant) % 4);
        BigInteger q = ring.add(THREE), q2 = q.pow(2), low = BigInteger.ZERO, high = q;
        while (low.compareTo(high) < 0) {
            BigInteger mid = low.add(high).shiftRight(1);
            BigInteger dx = q2.subtract(mid.pow(2)), dz = q.multiply(mid).shiftLeft(1);
            if (dz.multiply(local.x()).compareTo(dx.multiply(local.z())) >= 0) high = mid;
            else low = mid.add(BigInteger.ONE);
        }
        return q.multiply(BigInteger.valueOf(quadrant)).add(low).mod(q.multiply(FOUR));
    }

    private Rotation rotation(BigInteger ring) {
        long seed = GenerationSeed.hash("unbound-stronghold-rotation-v1", worldSeed, dimension, 1, ring);
        BigInteger d = BigInteger.valueOf(65536), n = BigInteger.valueOf(seed & 65535);
        Vector v = turn(d.pow(2).subtract(n.pow(2)), d.multiply(n).shiftLeft(1), (int) ((seed >>> 16) & 3));
        return new Rotation(v.x(), v.z(), d.pow(2).add(n.pow(2)));
    }

    private static Vector turn(BigInteger x, BigInteger z, int quarterTurns) {
        return switch (quarterTurns) {
            case 0 -> new Vector(x, z);
            case 1 -> new Vector(z.negate(), x);
            case 2 -> new Vector(x.negate(), z.negate());
            case 3 -> new Vector(z, x.negate());
            default -> throw new IllegalArgumentException("Invalid quarter-turn");
        };
    }

    private static boolean inside(LogicalChunkKey p, LogicalChunkKey center, BigInteger reach) {
        return p.x().subtract(center.x()).abs().compareTo(reach) <= 0 && p.z().subtract(center.z()).abs().compareTo(reach) <= 0;
    }

    private static BigInteger round(BigInteger numerator, BigInteger denominator) {
        BigInteger rounded = numerator.abs().shiftLeft(1).add(denominator).divide(denominator.shiftLeft(1));
        return numerator.signum() < 0 ? rounded.negate() : rounded;
    }

    private static BigInteger ceil(BigInteger positive, BigInteger denominator) {
        return positive.add(denominator).subtract(BigInteger.ONE).divide(denominator);
    }

    private static void requireRing(BigInteger ring) {
        Objects.requireNonNull(ring, "ring");
        if (ring.compareTo(FIRST_OUTER) < 0) throw new IllegalArgumentException("Vanilla owns rings before k=8");
    }

    private void requireIndex(BigInteger ring, BigInteger index) {
        Objects.requireNonNull(index, "index");
        if (index.signum() < 0 || index.compareTo(count(ring)) >= 0) throw new IllegalArgumentException("Candidate index outside ring");
    }

    private record Rotation(BigInteger x, BigInteger z, BigInteger denominator) { }
    private record Vector(BigInteger x, BigInteger z) { }
}
