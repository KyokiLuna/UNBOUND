package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A frame-independent atlas of bounded vanilla sampling domains. Every 2^20-block tile has a hashed identity and bounded noise
 * translation, blended smoothly over 2,048 blocks on each side of a boundary. The world-seed graph retains its vertical phases.
 * Only tile identities are unbounded; vanilla receives small domain-local samples.
 */
public final class GenerationAtlas {
    public static final int TILE_BLOCKS = 1 << 20;
    public static final int BLEND_HALF_WIDTH = 2048;
    private static final BigInteger SECTOR_BLOCKS = BigInteger.valueOf(FrameConstants.SECTOR_BLOCKS);
    private final long worldSeed;
    private final SpaceId dimension;
    private final int version;

    public GenerationAtlas(long worldSeed, SpaceId baseDimension, int generatorVersion) {
        this.worldSeed = worldSeed;
        this.dimension = Objects.requireNonNull(baseDimension, "baseDimension");
        if (generatorVersion < 0) throw new IllegalArgumentException("Negative generator version");
        this.version = generatorVersion;
    }

    public GenerationAddress address(BigInteger logicalX, BigInteger logicalZ, BigInteger ySector) {
        var x = GridMath.split(logicalX, TILE_BLOCKS);
        var z = GridMath.split(logicalZ, TILE_BLOCKS);
        return new GenerationAddress(x.index(), z.index(), x.offset(), z.offset(), ySector);
    }

    /** Capture once on the server thread; the resulting context never consults mutable live-frame state. */
    public Context map(SimulationOrigin origin, BigInteger ySector, int physicalX, int physicalZ) {
        requireSpace(origin);
        return new Context(address(origin.sectorX().multiply(SECTOR_BLOCKS).add(BigInteger.valueOf(physicalX)),
                origin.sectorZ().multiply(SECTOR_BLOCKS).add(BigInteger.valueOf(physicalZ)), ySector));
    }

    public Context map(SimulationOrigin origin, int physicalX, int physicalZ) {
        return map(origin, BigInteger.ZERO, physicalX, physicalZ);
    }

    /** Feature/cell reseeding. Logical coordinates are hashed canonically and are never truncated into primitive coordinate values. */
    public long seed(SimulationOrigin origin, BigInteger ySector, long seed, long salt, int physicalX, int physicalY, int physicalZ) {
        requireSpace(origin);
        return GenerationSeed.hash("unbound-position-v1", worldSeed, dimension, version,
                BigInteger.valueOf(seed), BigInteger.valueOf(salt),
                origin.sectorX().multiply(SECTOR_BLOCKS).add(BigInteger.valueOf(physicalX)),
                ySector.multiply(BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS)).add(BigInteger.valueOf(physicalY)),
                origin.sectorZ().multiply(SECTOR_BLOCKS).add(BigInteger.valueOf(physicalZ)));
    }

    public long tileSeed(BigInteger tileX, BigInteger tileZ) {
        return GenerationSeed.hash("unbound-atlas-v1", worldSeed, dimension, version, tileX, tileZ);
    }

    private void requireSpace(SimulationOrigin origin) {
        Objects.requireNonNull(origin, "origin");
        if (!dimension.equals(origin.space())) throw new IllegalArgumentException("Generation context belongs to another dimension");
    }

    /** The seed and bounded sample coordinates to give one vanilla noise domain. */
    public record Sample(long seed, int sampleX, int sampleZ, double weight) {
        // The density router's coarsest coordinate unit is 64 blocks (lava noise). Align before division.
        private static final int TRANSLATION_ALIGNMENT = 64;
        private static final int TRANSLATION_COUNT = TILE_BLOCKS / TRANSLATION_ALIGNMENT;
        private static final int TRANSLATION_BITS = Integer.numberOfTrailingZeros(TRANSLATION_COUNT);

        /** Translate a fixed world-seed noise graph instead of changing its seed-specific vertical phase. */
        public int noiseX() { return Math.addExact(sampleX, translation(seed)); }
        public int noiseZ() { return Math.addExact(sampleZ, translation(seed >>> TRANSLATION_BITS)); }

        private static int translation(long bits) {
            return Math.toIntExact(bits & (TRANSLATION_COUNT - 1L)) * TRANSLATION_ALIGNMENT;
        }
    }

    private record TileOffset(int x, int z) { }
    private record Axis(int tile, int sample, double weight) { }

    public final class Context {
        private final GenerationAddress address;
        private final ConcurrentHashMap<TileOffset, Long> seeds = new ConcurrentHashMap<>();

        private Context(GenerationAddress address) { this.address = address; }
        public GenerationAddress address() { return address; }

        /** Offsets are relative to this context's captured block address. After a tile is cached this path performs no BigInteger work. */
        public List<Sample> samples(int deltaX, int deltaZ) {
            Axis[] xs = axes(Math.addExact(address.localX(), deltaX));
            Axis[] zs = axes(Math.addExact(address.localZ(), deltaZ));
            var result = new ArrayList<Sample>(xs.length * zs.length);
            for (Axis x : xs) for (Axis z : zs) {
                long seed = seeds.computeIfAbsent(new TileOffset(x.tile(), z.tile()), p -> tileSeed(
                        address.tileX().add(BigInteger.valueOf(p.x())), address.tileZ().add(BigInteger.valueOf(p.z()))));
                result.add(new Sample(seed, x.sample(), z.sample(), x.weight() * z.weight()));
            }
            return List.copyOf(result);
        }
    }

    private static Axis[] axes(int total) {
        int tile = Math.floorDiv(total, TILE_BLOCKS), local = Math.floorMod(total, TILE_BLOCKS);
        if (local < BLEND_HALF_WIDTH) {
            double weight = smooth((local + BLEND_HALF_WIDTH) / (2.0 * BLEND_HALF_WIDTH));
            return new Axis[]{new Axis(tile - 1, local + TILE_BLOCKS, 1 - weight), new Axis(tile, local, weight)};
        }
        if (local > TILE_BLOCKS - BLEND_HALF_WIDTH) {
            double weight = smooth((local - TILE_BLOCKS + BLEND_HALF_WIDTH) / (2.0 * BLEND_HALF_WIDTH));
            return new Axis[]{new Axis(tile, local, 1 - weight), new Axis(tile + 1, local - TILE_BLOCKS, weight)};
        }
        return new Axis[]{new Axis(tile, local, 1)};
    }

    private static double smooth(double t) { return t * t * t * (10 + t * (-15 + 6 * t)); }
}
