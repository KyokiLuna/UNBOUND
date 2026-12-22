package dev.kyoki.unbound.spatial;


import java.util.ArrayList;
import java.util.LinkedHashMap;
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
    private static final ExactInteger SECTOR_BLOCKS = ExactInteger.of(FrameConstants.SECTOR_BLOCKS);
    private final long worldSeed;
    private final SpaceId dimension;
    private final int version;
    private final CoordinateIdentity coordinateIdentity;
    private final GenerationSeed.Positions positionStream;

    public GenerationAtlas(long worldSeed, SpaceId baseDimension, int generatorVersion) {
        this(worldSeed, baseDimension, generatorVersion, CoordinateIdentity.LEGACY);
    }

    public GenerationAtlas(long worldSeed, SpaceId baseDimension, int generatorVersion, CoordinateIdentity coordinateIdentity) {
        this.worldSeed = worldSeed;
        this.dimension = Objects.requireNonNull(baseDimension, "baseDimension");
        if (generatorVersion < 0) throw new IllegalArgumentException("Negative generator version");
        this.version = generatorVersion;
        this.coordinateIdentity = Objects.requireNonNull(coordinateIdentity);
        this.positionStream = new GenerationSeed.Positions(worldSeed, dimension, generatorVersion, coordinateIdentity);
    }

    public GenerationAddress address(java.math.BigInteger x,java.math.BigInteger z,java.math.BigInteger y) { return address(ExactInteger.of(x),ExactInteger.of(z),ExactInteger.of(y)); }
    public GenerationAddress address(ExactInteger logicalX, ExactInteger logicalZ, ExactInteger ySector) {
        return address(logicalX, logicalZ, new VerticalOrigin(ySector));
    }

    public GenerationAddress address(ExactInteger logicalX, ExactInteger logicalZ, VerticalOrigin vertical) {
        var x = GridMath.split(logicalX, TILE_BLOCKS);
        var z = GridMath.split(logicalZ, TILE_BLOCKS);
        return new GenerationAddress(x.index(), z.index(), x.offset(), z.offset(), vertical.sector(), vertical.pageOffset());
    }

    /** Capture once on the server thread; the resulting context never consults mutable live-frame state. */
    public Context map(SimulationOrigin origin,java.math.BigInteger y,int x,int z) { return map(origin,ExactInteger.of(y),x,z); }
    public Context map(SimulationOrigin origin, ExactInteger ySector, int physicalX, int physicalZ) {
        return map(origin, new VerticalOrigin(ySector), physicalX, physicalZ);
    }

    public Context map(SimulationOrigin origin, VerticalOrigin vertical, int physicalX, int physicalZ) {
        requireSpace(origin);
        return new Context(address(origin.sectorX().multiply(SECTOR_BLOCKS).add(ExactInteger.of(physicalX)),
                origin.sectorZ().multiply(SECTOR_BLOCKS).add(ExactInteger.of(physicalZ)), vertical));
    }

    public Context map(SimulationOrigin origin, int physicalX, int physicalZ) {
        return map(origin, ExactInteger.ZERO, physicalX, physicalZ);
    }

    /** Feature/cell reseeding. Logical coordinates are hashed canonically and are never truncated into primitive coordinate values. */
    public long seed(SimulationOrigin origin,java.math.BigInteger y,long seed,long salt,int x,int physicalY,int z) { return seed(origin,ExactInteger.of(y),seed,salt,x,physicalY,z); }
    public long seed(SimulationOrigin origin, ExactInteger ySector, long seed, long salt, int physicalX, int physicalY, int physicalZ) {
        return seed(origin, new VerticalOrigin(ySector), seed, salt, physicalX, physicalY, physicalZ);
    }

    public long seed(SimulationOrigin origin, VerticalOrigin vertical, long seed, long salt, int physicalX, int physicalY, int physicalZ) {
        requireSpace(origin);
        return positionStream.hash(seed, salt,
                origin.sectorX().multiply(SECTOR_BLOCKS).add(ExactInteger.of(physicalX)),
                vertical.originBlock().add(ExactInteger.of(physicalY)),
                origin.sectorZ().multiply(SECTOR_BLOCKS).add(ExactInteger.of(physicalZ)));
    }

    /** Capture exact bases once; each worker may reuse bounded local addresses without repeating sparse arithmetic. */
    public PositionSeeds positionSeeds(SimulationOrigin origin, ExactInteger ySector) {
        return positionSeeds(origin, new VerticalOrigin(ySector));
    }

    public PositionSeeds positionSeeds(SimulationOrigin origin, VerticalOrigin vertical) {
        requireSpace(origin);
        Objects.requireNonNull(vertical, "vertical");
        return new PositionSeeds(origin.sectorX().multiply(SECTOR_BLOCKS), vertical.originBlock(),
                origin.sectorZ().multiply(SECTOR_BLOCKS));
    }

    public PositionSeeds positionSeeds(SimulationOrigin origin, java.math.BigInteger ySector) {
        return positionSeeds(origin, ExactInteger.of(ySector));
    }

    /**
     * The same position-derived stream as {@link #seed(SimulationOrigin, ExactInteger, long, long, int, int, int)}.
     * Cache capacity bounds retained work only: every primitive offset remains a valid exact address.
     */
    public final class PositionSeeds {
        private final OffsetAxis x;
        private final OffsetAxis y;
        private final OffsetAxis z;
        private final boolean zeroOrigin;

        private PositionSeeds(ExactInteger baseX, ExactInteger baseY, ExactInteger baseZ) {
            zeroOrigin = baseX.signum() == 0 && baseY.signum() == 0 && baseZ.signum() == 0;
            x = new OffsetAxis(baseX);
            y = new OffsetAxis(baseY);
            z = new OffsetAxis(baseZ);
        }

        public long seed(long sourceSeed, long salt, int physicalX, int physicalY, int physicalZ) {
            // All three inputs already are the full signed coordinates in this frame.
            // A nonzero origin always goes through exact addition and canonical encoding.
            if (zeroOrigin) return positionStream.hashOffsets(sourceSeed, salt, physicalX, physicalY, physicalZ);
            return positionStream.hash(sourceSeed, salt, x.at(physicalX), y.at(physicalY), z.at(physicalZ));
        }
    }

    private static final class OffsetAxis {
        private static final int RETAINED_OFFSETS = 512;
        private final ExactInteger base;
        private final LinkedHashMap<Integer, ExactInteger> offsets;

        private OffsetAxis(ExactInteger base) {
            this.base = base;
            // Ordinary coordinates keep their existing fast add without a cache lookup or lock.
            offsets = base.isDense() ? null : new LinkedHashMap<>(RETAINED_OFFSETS, .75f, true);
        }

        private ExactInteger at(int offset) {
            if (offsets == null) return base.add(ExactInteger.of(offset));
            synchronized (offsets) {
                ExactInteger address = offsets.get(offset);
                if (address == null) {
                    address = base.add(ExactInteger.of(offset));
                    offsets.put(offset, address);
                    if (offsets.size() > RETAINED_OFFSETS) offsets.remove(offsets.keySet().iterator().next());
                }
                return address;
            }
        }
    }

    public long tileSeed(java.math.BigInteger x,java.math.BigInteger z) { return tileSeed(ExactInteger.of(x),ExactInteger.of(z)); }
    public long tileSeed(ExactInteger tileX, ExactInteger tileZ) {
        return GenerationSeed.hash("unbound-atlas-v1", worldSeed, dimension, version, coordinateIdentity, tileX, tileZ);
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

    @FunctionalInterface
    public interface Noise3D {
        double sample(int x, int y, int z);
    }

    public final class Context {
        private final GenerationAddress address;
        private final long centerSeed;
        private final ConcurrentHashMap<TileOffset, Long> seeds = new ConcurrentHashMap<>();

        private Context(GenerationAddress address) {
            this.address = address;
            this.centerSeed = tileSeed(address.tileX(), address.tileZ());
        }
        public GenerationAddress address() { return address; }

        /** Same ordered weighted sum as samples(), with primitive contributors and no per-sample containers. */
        public double blend(int deltaX, int y, int deltaZ, Noise3D sampler) {
            int totalX = Math.addExact(address.localX(), deltaX), totalZ = Math.addExact(address.localZ(), deltaZ);
            int tx = Math.floorDiv(totalX, TILE_BLOCKS), tz = Math.floorDiv(totalZ, TILE_BLOCKS);
            int lx = Math.floorMod(totalX, TILE_BLOCKS), lz = Math.floorMod(totalZ, TILE_BLOCKS);
            if (lx >= BLEND_HALF_WIDTH && lx <= TILE_BLOCKS - BLEND_HALF_WIDTH
                    && lz >= BLEND_HALF_WIDTH && lz <= TILE_BLOCKS - BLEND_HALF_WIDTH) {
                long seed = seed(tx, tz);
                return 0.0 + 1.0 * sampler.sample(Math.addExact(lx, Sample.translation(seed)), y,
                        Math.addExact(lz, Sample.translation(seed >>> Sample.TRANSLATION_BITS)));
            }
            int xCount = 1, xTile0 = tx, xSample0 = lx, xTile1 = tx, xSample1 = lx;
            double xWeight0 = 1, xWeight1 = 0;
            if (lx < BLEND_HALF_WIDTH) {
                double weight = smooth((lx + BLEND_HALF_WIDTH) / (2.0 * BLEND_HALF_WIDTH));
                xCount = 2; xTile0 = tx - 1; xSample0 = lx + TILE_BLOCKS;
                xWeight0 = 1 - weight; xWeight1 = weight;
            } else if (lx > TILE_BLOCKS - BLEND_HALF_WIDTH) {
                double weight = smooth((lx - TILE_BLOCKS + BLEND_HALF_WIDTH) / (2.0 * BLEND_HALF_WIDTH));
                xCount = 2; xTile1 = tx + 1; xSample1 = lx - TILE_BLOCKS;
                xWeight0 = 1 - weight; xWeight1 = weight;
            }
            int zCount = 1, zTile0 = tz, zSample0 = lz, zTile1 = tz, zSample1 = lz;
            double zWeight0 = 1, zWeight1 = 0;
            if (lz < BLEND_HALF_WIDTH) {
                double weight = smooth((lz + BLEND_HALF_WIDTH) / (2.0 * BLEND_HALF_WIDTH));
                zCount = 2; zTile0 = tz - 1; zSample0 = lz + TILE_BLOCKS;
                zWeight0 = 1 - weight; zWeight1 = weight;
            } else if (lz > TILE_BLOCKS - BLEND_HALF_WIDTH) {
                double weight = smooth((lz - TILE_BLOCKS + BLEND_HALF_WIDTH) / (2.0 * BLEND_HALF_WIDTH));
                zCount = 2; zTile1 = tz + 1; zSample1 = lz - TILE_BLOCKS;
                zWeight0 = 1 - weight; zWeight1 = weight;
            }
            double result = 0;
            for (int xi = 0; xi < xCount; xi++) {
                int tileX = xi == 0 ? xTile0 : xTile1, sampleX = xi == 0 ? xSample0 : xSample1;
                double weightX = xi == 0 ? xWeight0 : xWeight1;
                for (int zi = 0; zi < zCount; zi++) {
                    int tileZ = zi == 0 ? zTile0 : zTile1, sampleZ = zi == 0 ? zSample0 : zSample1;
                    double weightZ = zi == 0 ? zWeight0 : zWeight1;
                    long seed = seed(tileX, tileZ);
                    double value = sampler.sample(Math.addExact(sampleX, Sample.translation(seed)), y,
                            Math.addExact(sampleZ, Sample.translation(seed >>> Sample.TRANSLATION_BITS)));
                    result += weightX * weightZ * value;
                }
            }
            return result;
        }

        private long seed(int tileX, int tileZ) {
            if (tileX == 0 && tileZ == 0) return centerSeed;
            return seeds.computeIfAbsent(new TileOffset(tileX, tileZ), p -> tileSeed(
                    address.tileX().add(ExactInteger.of(p.x())), address.tileZ().add(ExactInteger.of(p.z()))));
        }

        /** Offsets are relative to this context's captured block address. After a tile is cached this path performs no ExactInteger work. */
        public List<Sample> samples(int deltaX, int deltaZ) {
            Axis[] xs = axes(Math.addExact(address.localX(), deltaX));
            Axis[] zs = axes(Math.addExact(address.localZ(), deltaZ));
            var result = new ArrayList<Sample>(xs.length * zs.length);
            for (Axis x : xs) for (Axis z : zs) {
                long seed = seeds.computeIfAbsent(new TileOffset(x.tile(), z.tile()), p -> tileSeed(
                        address.tileX().add(ExactInteger.of(p.x())), address.tileZ().add(ExactInteger.of(p.z()))));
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
