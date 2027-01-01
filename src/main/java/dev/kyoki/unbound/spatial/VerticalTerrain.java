package dev.kyoki.unbound.spatial;


import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Exact three-dimensional addresses feeding bounded, smoothly joined extension terrain charts. */
public final class VerticalTerrain {
    public static final int TILE_BLOCKS = GenerationAtlas.TILE_BLOCKS;
    public static final int GRID_STEP = 8;
    public static final int GRID_WIDTH = 3;
    private static final int BORDER = 2048;
    private final long seed;
    private final SpaceId dimension;
    private final int version;
    private final CoordinateIdentity coordinateIdentity;

    public enum Profile {
        OVERWORLD(-64, 320, false, true), AMPLIFIED(-64, 320, true, true),
        NETHER(0, 128, true, true), END(0, 256, false, false), NATIVE(0, 0, false, false),
        NORMAL(-64, 320, true, true);
        private final int bottom, top;
        private final boolean above, below;
        Profile(int bottom, int top, boolean above, boolean below) {
            this.bottom = bottom; this.top = top; this.above = above; this.below = below;
        }
        public int nativeBottom() { return bottom; }
        public int nativeTop() { return top; }
        public boolean hasSkyIslands() { return this == NORMAL || this == AMPLIFIED; }
        public boolean extendsAt(java.math.BigInteger y) { return extendsAt(ExactInteger.of(y)); }
        public boolean extendsAt(ExactInteger y) {
            return below && y.compareTo(ExactInteger.of(bottom)) < 0 || above && y.compareTo(ExactInteger.of(top)) >= 0;
        }
        public Stratum stratum() {
            if (this == NATIVE) return Stratum.VOID;
            if (above && below) return Stratum.ALL;
            if (below) return new Stratum.Below(ExactInteger.of(top));
            return new Stratum.Band(ExactInteger.of(bottom), ExactInteger.of(top));
        }
    }

    public VerticalTerrain(long worldSeed, SpaceId dimension, int version) {
        this(worldSeed, dimension, version, CoordinateIdentity.LEGACY);
    }

    public VerticalTerrain(long worldSeed, SpaceId dimension, int version, CoordinateIdentity coordinateIdentity) {
        this.seed = worldSeed;
        this.dimension = Objects.requireNonNull(dimension);
        this.version = version;
        this.coordinateIdentity = Objects.requireNonNull(coordinateIdentity);
    }

    /** Capture once for a chunk/column; all subsequent coordinates are checked local offsets. */
    public Context at(java.math.BigInteger x,java.math.BigInteger y,java.math.BigInteger z) { return at(ExactInteger.of(x),ExactInteger.of(y),ExactInteger.of(z)); }
    public Context at(ExactInteger x, ExactInteger y, ExactInteger z) {
        return new Context(GridMath.split(x, TILE_BLOCKS), GridMath.split(y, TILE_BLOCKS), GridMath.split(z, TILE_BLOCKS), null);
    }

    public Context map(SimulationOrigin origin,java.math.BigInteger y,int x,int physicalY,int z) { return map(origin,ExactInteger.of(y),x,physicalY,z); }
    public Context map(SimulationOrigin origin, ExactInteger ySector, int physicalX, int physicalY, int physicalZ) {
        return map(origin, new VerticalOrigin(ySector), physicalX, physicalY, physicalZ);
    }

    public Context map(SimulationOrigin origin, VerticalOrigin vertical, int physicalX, int physicalY, int physicalZ) {
        return at(origin.sectorX().multiply(ExactInteger.of(FrameConstants.SECTOR_BLOCKS)).add(ExactInteger.of(physicalX)),
                vertical.originBlock().add(ExactInteger.of(physicalY)),
                origin.sectorZ().multiply(ExactInteger.of(FrameConstants.SECTOR_BLOCKS)).add(ExactInteger.of(physicalZ)));
    }

    /** Use the already-split atlas X/Z origin. Each async grid/query takes only local offsets. */
    public FrameMapping frameMapping(GenerationAddress captured) {
        return new FrameMapping(captured);
    }

    public final class FrameMapping {
        private final GenerationAddress captured;
        private final TileAxis x, z;
        private volatile TileAxis y;
        // Keep the mapped base tile and its blend offset separate, preserving
        // the exact addition order of both coordinate identity formats.
        private final AtomicReferenceArray<AtomicReferenceArray<Long>> neighborhoods = new AtomicReferenceArray<>(27);

        private FrameMapping(GenerationAddress captured) {
            this.captured = captured;
            x = new TileAxis(new GridMath.ExactCell(captured.tileX(), captured.localX()));
            z = new TileAxis(new GridMath.ExactCell(captured.tileZ(), captured.localZ()));
        }

        public Context map(int physicalX, int physicalY, int physicalZ) {
            var vertical = vertical();
            int tx = x.delta(physicalX), ty = vertical.delta(physicalY), tz = z.delta(physicalZ);
            int slot = neighbor(tx, ty, tz);
            return new Context(x.at(physicalX, tx), vertical.at(physicalY, ty), z.at(physicalZ, tz),
                    slot < 0 ? null : neighborhood(slot));
        }

        private AtomicReferenceArray<Long> neighborhood(int slot) {
            var selected = neighborhoods.get(slot);
            if (selected != null) return selected;
            var created = new AtomicReferenceArray<Long>(27);
            return neighborhoods.compareAndSet(slot, null, created) ? created : neighborhoods.get(slot);
        }

        private TileAxis vertical() {
            TileAxis selected = y;
            if (selected == null) synchronized (this) {
                selected = y;
                if (selected == null) y = selected = new TileAxis(GridMath.split(captured.verticalOrigin().originBlock(), TILE_BLOCKS));
            }
            return selected;
        }
    }

    /** Only two seam-neighbor identities are retained. A larger local offset remains valid. */
    private static final class TileAxis {
        private final GridMath.ExactCell origin;
        private volatile ExactInteger previous, next;

        TileAxis(GridMath.ExactCell origin) { this.origin = origin; }

        int delta(int physical) {
            return Math.toIntExact(Math.floorDiv((long) origin.offset() + physical, TILE_BLOCKS));
        }

        GridMath.ExactCell at(int physical, int delta) {
            if (physical == 0) return origin;
            long local = (long) origin.offset() + physical;
            ExactInteger tile = switch (delta) {
                case 0 -> origin.index();
                case -1, 1 -> adjacent(delta);
                default -> origin.index().add(ExactInteger.of(delta));
            };
            return new GridMath.ExactCell(tile, Math.floorMod(local, TILE_BLOCKS));
        }

        private ExactInteger adjacent(int delta) {
            ExactInteger selected = delta < 0 ? previous : next;
            if (selected == null) synchronized (this) {
                selected = delta < 0 ? previous : next;
                if (selected == null) {
                    selected = origin.index().add(ExactInteger.of(delta));
                    if (delta < 0) previous = selected; else next = selected;
                }
            }
            return selected;
        }
    }

    public static Window window(Profile profile,java.math.BigInteger y,int bottom,int top) { return window(profile,ExactInteger.of(y),bottom,top); }
    public static Window window(Profile profile, ExactInteger ySector, int bottom, int top) {
        return window(profile, new VerticalOrigin(ySector), bottom, top);
    }

    public static Window window(Profile profile, VerticalOrigin vertical, int bottom, int top) {
        return window(profile, vertical, bottom, top, profile.bottom, profile.top);
    }

    /** Flat dimensions anchor their layers to the authored type before the runtime window expands. */
    public static Window window(Profile profile, VerticalOrigin vertical, int bottom, int top, int sourceBottom, int sourceTop) {
        if (bottom >= top) throw new IllegalArgumentException("Empty terrain window");
        ExactInteger origin = vertical.originBlock();
        int lo = haloBottom(bottom), hi = haloTop(top);
        int nativeBottom = clipped(ExactInteger.of(sourceBottom).subtract(origin), lo, hi);
        int nativeTop = clipped(ExactInteger.of(sourceTop).subtract(origin), lo, hi);
        return new Window(profile, nativeBottom, nativeTop);
    }

    private static int haloBottom(int bottom) { return Math.max(bottom, Integer.MIN_VALUE + 64) - 64; }
    private static int haloTop(int top) { return Math.min(top, Integer.MAX_VALUE - 64) + 64; }

    private static int clipped(ExactInteger value, int bottom, int top) {
        return value.max(ExactInteger.of(bottom)).min(ExactInteger.of(top)).intValueExact();
    }

    /**
     * Project the two source faces once for this frame. The first clip contains
     * every physical query interval, so clipping again to a window and its
     * 64-block halo is identical to clipping the exact difference directly.
     * These endpoints are only for terrain selection, never storage or seeding.
     */
    public static final class ProjectedBand {
        private final Profile profile;
        private final int lower, upper;

        public ProjectedBand(Profile profile, ExactInteger origin, int sourceBottom, int sourceTop) {
            this.profile = profile;
            lower = clipped(ExactInteger.of(sourceBottom).subtract(origin), Integer.MIN_VALUE, Integer.MAX_VALUE);
            upper = clipped(ExactInteger.of(sourceTop).subtract(origin), Integer.MIN_VALUE, Integer.MAX_VALUE);
        }

        public boolean intersects(int bottom, int top) {
            if (bottom >= top) throw new IllegalArgumentException("Empty physical window");
            return lower < upper && bottom < upper && top > lower;
        }

        public boolean terrain(int y) {
            return profile.below && y < lower || profile.above && y >= upper;
        }

        public Window window(int bottom, int top) {
            if (bottom >= top) throw new IllegalArgumentException("Empty terrain window");
            int lo = haloBottom(bottom), hi = haloTop(top);
            return new Window(profile, Math.max(lo, Math.min(hi, lower)), Math.max(lo, Math.min(hi, upper)));
        }
    }

    public record Window(Profile profile, int nativeBottom, int nativeTop) {
        public boolean terrain(int y) { return profile.below && y < nativeBottom || profile.above && y >= nativeTop; }
        public boolean below(int y) { return y < nativeBottom; }
        public boolean skyIslands(int y) { return profile.hasSkyIslands() && y >= nativeTop; }
        /** Connect the former bedrock face to solid rock before opening into varied terrain. */
        public double join(int y) {
            int distance = below(y) ? nativeBottom - y : y - nativeTop;
            return smooth(Math.max(0, Math.min(1, distance / 48.0)));
        }
    }

    /** Bounded climate values for a single logical Nether biome cell. */
    public record Climate(float temperature, float humidity) { }

    public record Sample(double undergroundDensity, double landmassDensity, double material) { }

    /** Grid rows to compute, with a possible hole occupied by the separately generated native band. */
    public record GridRows(int first, int count, int beforeGap, int gap) {
        public GridRows {
            if (first < 0 || count <= 0 || beforeGap < 0 || beforeGap > count || gap < 0
                    || gap != 0 && (beforeGap == 0 || beforeGap == count)
                    || (long) first + count + gap > Integer.MAX_VALUE)
                throw new IllegalArgumentException("Invalid terrain grid rows");
        }

        public int physical(int row) {
            if (row < 0 || row >= count) throw new IndexOutOfBoundsException(row);
            return first + row + (row >= beforeGap ? gap : 0);
        }
    }

    /** Only bounded offsets and already-hashed tile identities may enter a terrain compute device. */
    public static final class Grid {
        private final int x, y, z;
        private final GridRows rows;
        private final long[] seeds;

        private Grid(int x, int y, int z, GridRows rows, long[] seeds) {
            this.x = x; this.y = y; this.z = z; this.rows = rows;
            this.seeds = seeds;
        }

        public int x() { return x; }
        public int y() { return y; }
        public int z() { return z; }
        public int firstRow() { return rows.first(); }
        public int rows() { return rows.count(); }
        public int rowsBeforeGap() { return rows.beforeGap(); }
        public int gapRows() { return rows.gap(); }
        public int physicalRow(int index) { return rows.physical(index); }
        public int points() { return Math.multiplyExact(rows.count(), GRID_WIDTH * GRID_WIDTH); }
        public int seedCount() { return seeds.length; }
        public long seed(int index) { return seeds[index]; }
    }

    private record Offset(int x, int y, int z) { }

    private static int neighbor(int x, int y, int z) {
        if (x < -1 || x > 1 || y < -1 || y > 1 || z < -1 || z > 1) return -1;
        return (x + 1) * 9 + (y + 1) * 3 + z + 1;
    }

    public final class Context {
        private final GridMath.ExactCell x, y, z;
        private final AtomicReferenceArray<Long> nearby;
        private Map<Offset, Long> seeds;
        private boolean centerSeedReady;
        private long centerSeed;
        private Context(GridMath.ExactCell x, GridMath.ExactCell y, GridMath.ExactCell z, AtomicReferenceArray<Long> nearby) {
            this.x = x; this.y = y; this.z = z; this.nearby = nearby;
        }

        public Grid grid(int firstRow, int rows) {
            return grid(new GridRows(firstRow, rows, rows, 0));
        }

        public Grid grid(GridRows rows) {
            if ((long)rows.first() + rows.count() + rows.gap() > (TILE_BLOCKS - BORDER) / GRID_STEP)
                throw new IllegalArgumentException("Terrain grid must fit inside the source tile and its immediate neighbors");
            long[] tileSeeds = new long[27];
            int minX = firstTile(x.offset());
            int maxX = lastTile(x.offset() + (GRID_WIDTH - 1) * GRID_STEP);
            int minY = firstTile(y.offset() + rows.first() * GRID_STEP);
            int maxY = lastTile(y.offset() + rows.physical(rows.count() - 1) * GRID_STEP);
            int minZ = firstTile(z.offset());
            int maxZ = lastTile(z.offset() + (GRID_WIDTH - 1) * GRID_STEP);
            for (int tx = minX; tx <= maxX; tx++) {
                for (int ty = minY; ty <= maxY; ty++) {
                    for (int tz = minZ; tz <= maxZ; tz++) {
                        tileSeeds[(tx + 1) * 9 + (ty + 1) * 3 + tz + 1] = tileSeed(tx, ty, tz);
                    }
                }
            }
            return new Grid(x.offset(), y.offset(), z.offset(), rows, tileSeeds);
        }

        private long tileSeed(int tx, int ty, int tz) {
            int slot = nearby == null ? -1 : neighbor(tx, ty, tz);
            if (slot < 0) {
                // Standalone samplers and wider offsets keep their own exact keys.
                if (seeds == null) seeds = new HashMap<>();
                return seeds.computeIfAbsent(new Offset(tx, ty, tz), o -> derive(o.x, o.y, o.z));
            }
            Long cached = nearby.get(slot);
            if (cached != null) return cached;
            // A concurrent first lookup may derive the same seed. No worker
            // publishes an address, mutable digest or partially computed value.
            long value = derive(tx, ty, tz);
            nearby.compareAndSet(slot, null, value);
            return value;
        }

        private long derive(int tx, int ty, int tz) {
            return GenerationSeed.hash("unbound-vertical-terrain-v1", seed, dimension, version, coordinateIdentity,
                    x.index().add(ExactInteger.of(tx)), y.index().add(ExactInteger.of(ty)), z.index().add(ExactInteger.of(tz)));
        }

        public Sample sample(int dx, int dy, int dz) {
            int px = Math.addExact(x.offset(), dx), py = Math.addExact(y.offset(), dy), pz = Math.addExact(z.offset(), dz);
            if (inTileInterior(px) && inTileInterior(py) && inTileInterior(pz)) {
                // Same single contributor as the loop below. Retain the zero additions
                // at the accumulator boundary so signed zero is identical.
                long s = centerSeed();
                return normalize(0.0 + noise(s, px, py, pz, 256), 0.0 + noise(s ^ 0x643681d75a6e59a1L, px, py, pz, 64),
                        0.0 + noise(s ^ 0x139dbaa3476b2c31L, px, py, pz, 32), 0.0 + noise(s ^ 0x71aba7f3b45b213dL, px, py, pz, 64),
                        0.0 + materialNoise(s, px, py, pz), 1.0);
            }
            int tx = firstTile(px), ty = firstTile(py), tz = firstTile(pz);
            int lx = firstLocal(px), ly = firstLocal(py), lz = firstLocal(pz);
            double coarseSum = 0, detailSum = 0, tunnelASum = 0, tunnelBSum = 0, material = 0, weightSquares = 0;
            for (int ix = 0; ix < count(lx); ix++) for (int iy = 0; iy < count(ly); iy++) for (int iz = 0; iz < count(lz); iz++) {
                int sx = lx - ix * TILE_BLOCKS, sy = ly - iy * TILE_BLOCKS, sz = lz - iz * TILE_BLOCKS;
                long tileSeed = tileSeed(tx + ix, ty + iy, tz + iz);
                double weight = weight(sx) * weight(sy) * weight(sz);
                double coarse = noise(tileSeed, sx, sy, sz, 256);
                double detail = noise(tileSeed ^ 0x643681d75a6e59a1L, sx, sy, sz, 64);
                double tunnelA = noise(tileSeed ^ 0x139dbaa3476b2c31L, sx, sy, sz, 32);
                double tunnelB = noise(tileSeed ^ 0x71aba7f3b45b213dL, sx, sy, sz, 64);
                coarseSum += weight * coarse;
                detailSum += weight * detail;
                tunnelASum += weight * tunnelA;
                tunnelBSum += weight * tunnelB;
                weightSquares += weight * weight;
                material += weight * materialNoise(tileSeed, sx, sy, sz);
            }
            return normalize(coarseSum, detailSum, tunnelASum, tunnelBSum, material, weightSquares);
        }

        /** Both channels share exact tile addresses and seam weights, independent of rock type. */
        public Climate netherClimate(int dx, int dy, int dz) {
            int px = Math.addExact(x.offset(), dx), py = Math.addExact(y.offset(), dy), pz = Math.addExact(z.offset(), dz);
            final long heat = 0x3d89085e69fc172bL, moisture = 0x21adf658fc1d2943L;
            if (inTileInterior(px) && inTileInterior(py) && inTileInterior(pz)) {
                long s = centerSeed();
                return new Climate((float)(0.0 + noise(s ^ heat, px, py, pz, 128)),
                        (float)(0.0 + noise(s ^ moisture, px, py, pz, 128)));
            }
            int tx = firstTile(px), ty = firstTile(py), tz = firstTile(pz);
            int lx = firstLocal(px), ly = firstLocal(py), lz = firstLocal(pz);
            double t = 0, h = 0, weightSquares = 0;
            for (int ix = 0; ix < count(lx); ix++) for (int iy = 0; iy < count(ly); iy++) for (int iz = 0; iz < count(lz); iz++) {
                int sx = lx - ix * TILE_BLOCKS, sy = ly - iy * TILE_BLOCKS, sz = lz - iz * TILE_BLOCKS;
                long s = tileSeed(tx + ix, ty + iy, tz + iz);
                double weight = weight(sx) * weight(sy) * weight(sz);
                weightSquares += weight * weight;
                t += weight * noise(s ^ heat, sx, sy, sz, 128);
                h += weight * noise(s ^ moisture, sx, sy, sz, 128);
            }
            double scale = 1 / Math.sqrt(weightSquares);
            return new Climate((float)(t * scale), (float)(h * scale));
        }

        /** Biome queries need only the material component of the same normalized chart. */
        public double material(int dx, int dy, int dz) {
            int px = Math.addExact(x.offset(), dx), py = Math.addExact(y.offset(), dy), pz = Math.addExact(z.offset(), dz);
            if (inTileInterior(px) && inTileInterior(py) && inTileInterior(pz))
                return 0.0 + materialNoise(centerSeed(), px, py, pz);
            int tx = firstTile(px), ty = firstTile(py), tz = firstTile(pz);
            int lx = firstLocal(px), ly = firstLocal(py), lz = firstLocal(pz);
            double material = 0, weightSquares = 0;
            for (int ix = 0; ix < count(lx); ix++) for (int iy = 0; iy < count(ly); iy++) for (int iz = 0; iz < count(lz); iz++) {
                int sx = lx - ix * TILE_BLOCKS, sy = ly - iy * TILE_BLOCKS, sz = lz - iz * TILE_BLOCKS;
                long seed = tileSeed(tx + ix, ty + iy, tz + iz);
                double weight = weight(sx) * weight(sy) * weight(sz);
                weightSquares += weight * weight;
                material += weight * materialNoise(seed, sx, sy, sz);
            }
            return material * (1 / Math.sqrt(weightSquares));
        }

        private long centerSeed() {
            if (!centerSeedReady) {
                centerSeed = tileSeed(0, 0, 0);
                centerSeedReady = true;
            }
            return centerSeed;
        }
    }

    private static double materialNoise(long seed, int x, int y, int z) {
        return noise(seed ^ 0x781a826fdc41c4efL, x, y, z, 128);
    }

    private static boolean inTileInterior(int local) {
        return local >= BORDER && local <= TILE_BLOCKS - BORDER;
    }

    /** The CPU and GPU grid paths share the precise Java square root and final density transform. */
    public static Sample normalize(double coarseSum, double detailSum, double tunnelASum, double tunnelBSum,
                                   double material, double weightSquares) {
        // Blend coherent fields before applying a cave mask. Averaging already-masked densities
        // closes caves at corners; variance compensation also avoids artificial solid seam pillars.
        double normalizer = 1 / Math.sqrt(weightSquares);
        double coarse = coarseSum * normalizer, detail = detailSum * normalizer;
        double tunnel = Math.max(Math.abs(tunnelASum * normalizer) - 0.075, Math.abs(tunnelBSum * normalizer) - 0.10);
        double underground = Math.min(0.30 + 0.72 * detail + 0.42 * coarse, tunnel * 4);
        double landmass = -0.12 + 0.95 * coarse + 0.50 * detail;
        return new Sample(underground, landmass, material * normalizer);
    }

    // Express a seam in the lower contributor's local coordinates first.
    // Split before shifting so even MIN_VALUE and MAX_VALUE stay exact.
    private static int firstTile(int total) {
        return Math.floorDiv(total, TILE_BLOCKS) - (Math.floorMod(total, TILE_BLOCKS) < BORDER ? 1 : 0);
    }

    private static int firstLocal(int total) {
        int local = Math.floorMod(total, TILE_BLOCKS);
        return local < BORDER ? local + TILE_BLOCKS : local;
    }

    private static int count(int firstLocal) {
        return firstLocal > TILE_BLOCKS - BORDER ? 2 : 1;
    }

    private static int lastTile(int total) {
        return firstTile(total) + count(firstLocal(total)) - 1;
    }

    // All integer offsets, including off-grid biome queries. The outer endpoints
    // have one contributor. Keep the original subtraction for its lower neighbor.
    private static final double[] SEAM_WEIGHTS = seamWeights();

    private static double[] seamWeights() {
        double[] weights = new double[2 * BORDER];
        for (int i = 0; i < weights.length; i++) weights[i] = smooth(i / (2.0 * BORDER));
        return weights;
    }

    private static double weight(int local) {
        if (local < BORDER) return SEAM_WEIGHTS[local + BORDER];
        if (local > TILE_BLOCKS - BORDER) return 1 - SEAM_WEIGHTS[local - TILE_BLOCKS + BORDER];
        return 1;
    }

    /** Each lattice and its interpolation use only bounded chart coordinates. */
    // The five 3D fields use widths 32, 64, 128 and 256. Every local
    // fraction on these grids is an exact multiple of 1/256.
    private static final double[] GRID_WEIGHTS = gridWeights();

    private static double[] gridWeights() {
        double[] weights = new double[256];
        for (int i = 0; i < weights.length; i++) weights[i] = smooth(i / 256.0);
        return weights;
    }

    static double noise(long seed, int x, int y, int z, int scale) {
        int mask = scale - 1;
        if (scale > 0 && scale <= 256 && (scale & mask) == 0) {
            // Arithmetic shift and low bits are floorDiv and floorMod even
            // for negative local coordinates on the other side of a tile.
            int bits = Integer.numberOfTrailingZeros(scale);
            int shift = 8 - bits;
            return interpolate(seed, x >> bits, y >> bits, z >> bits,
                    GRID_WEIGHTS[(x & mask) << shift], GRID_WEIGHTS[(y & mask) << shift], GRID_WEIGHTS[(z & mask) << shift]);
        }
        int ix = Math.floorDiv(x, scale), iy = Math.floorDiv(y, scale), iz = Math.floorDiv(z, scale);
        double fx = smooth(Math.floorMod(x, scale) / (double) scale);
        double fy = smooth(Math.floorMod(y, scale) / (double) scale);
        double fz = smooth(Math.floorMod(z, scale) / (double) scale);
        return interpolate(seed, ix, iy, iz, fx, fy, fz);
    }

    private static double interpolate(long seed, int ix, int iy, int iz, double fx, double fy, double fz) {
        double a = lerp(fx, value(seed, ix, iy, iz), value(seed, ix + 1, iy, iz));
        double b = lerp(fx, value(seed, ix, iy + 1, iz), value(seed, ix + 1, iy + 1, iz));
        double c = lerp(fx, value(seed, ix, iy, iz + 1), value(seed, ix + 1, iy, iz + 1));
        double d = lerp(fx, value(seed, ix, iy + 1, iz + 1), value(seed, ix + 1, iy + 1, iz + 1));
        return lerp(fz, lerp(fy, a, b), lerp(fy, c, d));
    }

    static double noise2D(long seed, int x, int z, int scale) {
        int ix = Math.floorDiv(x, scale), iz = Math.floorDiv(z, scale);
        double fx = smooth(Math.floorMod(x, scale) / (double)scale);
        double fz = smooth(Math.floorMod(z, scale) / (double)scale);
        double north = lerp(fx, value(seed, ix, 0, iz), value(seed, ix + 1, 0, iz));
        double south = lerp(fx, value(seed, ix, 0, iz + 1), value(seed, ix + 1, 0, iz + 1));
        return lerp(fz, north, south);
    }

    private static double value(long seed, int x, int y, int z) {
        long bits = seed ^ (x * 0x632be59bd9b4e019L) ^ (y * 0x9e3779b97f4a7c15L) ^ (z * 0x85157af5d66d2797L);
        bits = (bits ^ bits >>> 30) * 0xbf58476d1ce4e5b9L;
        bits = (bits ^ bits >>> 27) * 0x94d049bb133111ebL;
        bits ^= bits >>> 31;
        return (bits >>> 11) * 0x1.0p-52 - 1;
    }

    private static double lerp(double t, double a, double b) { return a + t * (b - a); }
    static double smooth(double t) { return t * t * t * (10 + t * (-15 + 6 * t)); }
}
