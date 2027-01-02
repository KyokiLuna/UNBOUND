package dev.kyoki.unbound.spatial;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Logical landmasses in separated atmosphere groups, sampled in bounded local charts. */
public final class SkyIslands {
    public static final int CELL_BLOCKS = 256;
    // Relative to a group base, elevation is 92..131 and depth at most
    // 56. Even full depth starts at 92 - 2 - 56 = 34. Relief <= 72,
    // hills/local in [-1,1] and ridges in [0,1] put surfaces well
    // inside 32..223, including the surface - 1 bottom constraint.
    // Only for the solid shape. Biomes can extend into the air.
    public static final int HOST_MARGIN = 32;
    public static final int BASE_Y = 320;
    private static final int HORIZONTAL_CELL = 512;
    private static final int PLACEMENT_BAND = 2 * CELL_BLOCKS;
    private static final int MAX_REACH = 448;
    private static final double OUTLINE_LIMIT = 1.36;
    private static final ExactInteger SECTOR = ExactInteger.of(FrameConstants.SECTOR_BLOCKS);
    private static final ExactInteger BASE = ExactInteger.of(BASE_Y);

    private SkyIslands() { }

    public static Context map(long seed, SimulationOrigin horizontal, VerticalOrigin vertical, int x, int y, int z) {
        return map(seed, horizontal, vertical, x, y, z, CoordinateIdentity.LEGACY);
    }

    public static Context map(long seed, SimulationOrigin horizontal, VerticalOrigin vertical, int x, int y, int z,
                              CoordinateIdentity coordinateIdentity) {
        return map(seed, horizontal, vertical, x, y, z, coordinateIdentity, null);
    }

    /** Sample relative block offsets in the captured chart, including neighboring decoration anchors. */
    @FunctionalInterface public interface Biomes { Biome at(int dx, int dz); }

    public static Context map(long seed, SimulationOrigin horizontal, VerticalOrigin vertical, int x, int y, int z,
                              CoordinateIdentity coordinateIdentity, Biomes biomes) {
        return at(seed, horizontal.space(), horizontal.sectorX().multiply(SECTOR).add(ExactInteger.of(x)),
                vertical.originBlock().add(ExactInteger.of(y)), horizontal.sectorZ().multiply(SECTOR).add(ExactInteger.of(z)),
                coordinateIdentity, biomes);
    }

    public static Context at(long seed, SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z) {
        return at(seed, space, x, y, z, CoordinateIdentity.LEGACY);
    }

    public static Context at(long seed, SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z,
                             CoordinateIdentity coordinateIdentity) {
        return at(seed, space, x, y, z, coordinateIdentity, null);
    }

    private static Context at(long seed, SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z,
                              CoordinateIdentity coordinateIdentity, Biomes biomes) {
        return new Context(seed, space, coordinateIdentity, biomes, GridMath.split(x, HORIZONTAL_CELL),
                GridMath.split(y.subtract(BASE), PLACEMENT_BAND), GridMath.split(z, HORIZONTAL_CELL));
    }

    public enum Biome { PLAINS, FOREST, BIRCH_FOREST, TAIGA, GROVE, MEADOW, MUSHROOM_FIELDS }

    /** Heights are relative to the chart's captured Y. The exposed surface is inclusive. */
    public record Column(int bottom, int surface, Biome biome, boolean podzol) {
        public boolean contains(int y) { return y >= bottom && y <= surface; }
    }

    public static final Column AIR = new Column(1, 0, Biome.PLAINS, false);
    private record Cell(int x, int y, int z) { }
    private record Lobe(int x, int z, int radiusX, int radiusZ) {
        // The closest integer point minimizes both nonnegative terms in distanceSquared.
        boolean missesChunk(int x0, int z0) {
            int px = Math.max(x0, Math.min(x0 + 15, x)), pz = Math.max(z0, Math.min(z0 + 15, z));
            return Math.sqrt(distanceSquared(px, pz)) >= OUTLINE_LIMIT;
        }

        double distanceSquared(int px, int pz) {
            double u = (px - x) / (double)radiusX;
            double v = (pz - z) / (double)radiusZ;
            return u * u + v * v;
        }
    }
    private record Island(long seed, int x, int z, int layer, int elevation, int relief, int depth,
                          Lobe mainland, Lobe arm, Lobe satellite, Lobe secondSatellite, boolean fungal, double temperature) { }
    private record Candidate(Island island, int x, int z) { }

    public static final class Context {
        private final long seed;
        private final SpaceId space;
        private final CoordinateIdentity coordinateIdentity;
        private final Biomes biomes;
        private final GridMath.ExactCell x, y, z;
        private final Map<Cell, Island> islands = new HashMap<>();
        // A local search spans less than two horizontal cells per axis, hence at most 3 × 3.
        private final Candidate[] candidates = new Candidate[9];
        private int candidateCount, minX, maxX, minZ, maxZ, candidateGroup = Integer.MIN_VALUE;
        private boolean groupHasIslands;

        private Context(long seed, SpaceId space, CoordinateIdentity coordinateIdentity, Biomes biomes,
                        GridMath.ExactCell x, GridMath.ExactCell y, GridMath.ExactCell z) {
            this.seed = seed;
            this.space = space;
            this.coordinateIdentity = Objects.requireNonNull(coordinateIdentity);
            this.biomes = biomes;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public int groupBottom(int dy) {
            return dy - Math.floorMod(y.offset() + dy, CELL_BLOCKS);
        }

        public Column column(int dx, int dy, int dz) {
            int tx = x.offset() + dx, ty = y.offset() + dy, tz = z.offset() + dz;
            int base = groupBottom(dy);
            selectCandidates(Math.floorDiv(ty, CELL_BLOCKS), tx, tz);
            Biome authored = biomes != null && candidateCount > 0 ? Objects.requireNonNull(biomes.at(dx, dz)) : null;
            Column best = AIR;
            for (int i = 0; i < candidateCount; i++) {
                var owner = candidates[i];
                var candidate = sample(owner.island(), tx - owner.x(), tz - owner.z(), base, authored);
                if (candidate == AIR) continue;
                if (best == AIR) best = candidate;
                else {
                    // Landmasses in the same atmosphere group can meet to form one continuous terrain column.
                    var surface = candidate.surface() > best.surface() ? candidate : best;
                    best = new Column(Math.min(best.bottom(), candidate.bottom()), surface.surface(), surface.biome(), surface.podzol());
                }
            }
            return best;
        }

        /** True only when all offsets 0..15 on both axes miss every possible lobe in this group. */
        public boolean excludesChunk(int dy) {
            int tx = x.offset(), tz = z.offset();
            selectCandidates(Math.floorDiv(y.offset() + dy, CELL_BLOCKS), tx, tz);
            if (!groupHasIslands) return true;
            // The candidate interval moves monotonically. Fall back if it changes inside the square.
            if (Math.floorDiv(tx + 15 - MAX_REACH, HORIZONTAL_CELL) != minX
                    || Math.floorDiv(tx + 15 + MAX_REACH, HORIZONTAL_CELL) != maxX
                    || Math.floorDiv(tz + 15 - MAX_REACH, HORIZONTAL_CELL) != minZ
                    || Math.floorDiv(tz + 15 + MAX_REACH, HORIZONTAL_CELL) != maxZ) return false;
            for (int i = 0; i < candidateCount; i++) {
                var owner = candidates[i];
                int x0 = tx - owner.x(), z0 = tz - owner.z();
                var island = owner.island();
                if (!island.mainland().missesChunk(x0, z0) || !island.arm().missesChunk(x0, z0)
                        || !island.satellite().missesChunk(x0, z0)
                        || island.secondSatellite() != null && !island.secondSatellite().missesChunk(x0, z0))
                    return false;
            }
            return true;
        }

        private void selectCandidates(int group, int tx, int tz) {
            int x0 = Math.floorDiv(tx - MAX_REACH, HORIZONTAL_CELL), x1 = Math.floorDiv(tx + MAX_REACH, HORIZONTAL_CELL);
            int z0 = Math.floorDiv(tz - MAX_REACH, HORIZONTAL_CELL), z1 = Math.floorDiv(tz + MAX_REACH, HORIZONTAL_CELL);
            if (candidateGroup == group && minX == x0 && maxX == x1 && minZ == z0 && maxZ == z1) return;
            int band = Math.floorDiv(group, 2), layer = Math.floorMod(group, 2);
            if (candidateGroup != group) {
                int sign = y.index().compareTo(ExactInteger.of(-band));
                // No island can own a group below the source band or the first open atmosphere.
                groupHasIslands = sign > 0 || sign == 0 && layer == 1;
            }
            candidateGroup = group;
            minX = x0; maxX = x1; minZ = z0; maxZ = z1;
            candidateCount = 0;
            if (!groupHasIslands) return;
            for (int cz = z0; cz <= z1; cz++) for (int cx = x0; cx <= x1; cx++) {
                var island = islands.computeIfAbsent(new Cell(cx, band, cz), this::island);
                if (island.layer() == layer)
                    candidates[candidateCount++] = new Candidate(island, cx * HORIZONTAL_CELL + island.x(), cz * HORIZONTAL_CELL + island.z());
            }
        }

        private Island island(Cell cell) {
            var band = y.index().add(ExactInteger.of(cell.y()));
            long key = GenerationSeed.hash("unbound-amplified-sky-terrain-v2", seed, space, 1, coordinateIdentity,
                    x.index().add(ExactInteger.of(cell.x())), band, z.index().add(ExactInteger.of(cell.z())));
            int size = part(key, 0, 16);
            int radius = size < 3 ? 64 + part(key, 4, 40)
                    : size == 15 ? 173 + part(key, 4, 46) : 112 + part(key, 4, 54);
            int rx = radius * (75 + part(key, 12, 26)) / 100;
            int rz = radius * (75 + part(key, 17, 26)) / 100;
            int directionX = (key & (1L << 22)) == 0 ? -1 : 1;
            int directionZ = (key & (1L << 23)) == 0 ? -1 : 1;
            var mainland = new Lobe(0, 0, rx, rz);
            var arm = new Lobe(directionX * rx * (49 + part(key, 24, 57)) / 100,
                    directionZ * rz * (28 + part(key, 30, 53)) / 100, rx / 2, rz * 2 / 3);
            var satellite = new Lobe(-directionX * (rx + 52 + part(key, 36, 47)),
                    directionZ * rz / 2, 20 + part(key, 43, 31), 19 + part(key, 49, 30));
            var secondSatellite = (key & (1L << 56)) == 0 ? null
                    : new Lobe(directionX * rx / 3, -directionZ * (rz + 57 + part(key, 41, 38)),
                            18 + part(key, 50, 26), 20 + part(key, 10, 25));
            int layer = band.signum() < 0 ? -1 : band.signum() == 0 ? 1 : part(key, 55, 2);
            double temperature = VerticalTerrain.noise(key ^ 0x763d22ab38f0fa13L, 0, 0, 0, 1);
            return new Island(key, 88 + part(key, 10, 336), 88 + part(key, 29, 336), layer,
                    92 + part(key, 51, 40), 20 + part(key, 32, 53), 30 + part(key, 21, 27),
                    mainland, arm, satellite, secondSatellite, size != 15 && part(key, 40, 24) == 0, temperature);
        }
    }

    private static Column sample(Island island, int x, int z, int base, Biome authored) {
        // This bounds the lobes even after all coastline noise terms have been applied.
        if (Math.abs(x) > MAX_REACH || Math.abs(z) > MAX_REACH) return AIR;
        double distance = Math.min(island.mainland().distanceSquared(x, z),
                Math.min(island.arm().distanceSquared(x, z), island.satellite().distanceSquared(x, z)));
        if (island.secondSatellite() != null) distance = Math.min(distance, island.secondSatellite().distanceSquared(x, z));
        double outline = Math.sqrt(distance); // Square root is monotonic for these finite nonnegative distances.
        if (outline >= OUTLINE_LIMIT) return AIR;
        long key = island.seed();
        double coast = outline + 0.22 * VerticalTerrain.noise2D(key ^ 0x5ae23a8151c4db79L, x, z, 94)
                + 0.10 * VerticalTerrain.noise2D(key ^ 0x3bb38fb0f86fce51L, x, z, 37)
                + 0.04 * VerticalTerrain.noise2D(key ^ 0xbfc12e2ce8d97a83L, x, z, 15);
        if (coast >= 1) return AIR;

        double ramp = VerticalTerrain.smooth(Math.min(1, (1 - coast) * 4.5));
        double hills = VerticalTerrain.noise2D(key, x, z, 88);
        double ridges = 1 - Math.abs(VerticalTerrain.noise2D(key ^ 0xaef17502108ef2d9L, x, z, 43));
        double local = VerticalTerrain.noise2D(key ^ 0x975ddb3d5844c807L, x, z, 21);
        int surface = base + island.elevation() + (int)Math.floor(ramp * (island.relief() * (0.32 * hills + 0.68 * ridges) + 8 * local));
        int bottom = Math.min(surface - 1,
                base + island.elevation() - 2 - (int)Math.floor(island.depth() * Math.sqrt(Math.min(1, 1 - coast))));
        Biome biome = authored == null ? biome(island, x, z, hills) : authored;
        boolean podzol = biome == Biome.TAIGA && VerticalTerrain.noise2D(key ^ 0x71f7e5b639b7e35dL, x, z, 26) > 0.18;
        return new Column(bottom, surface, biome, podzol);
    }

    private static Biome biome(Island island, int x, int z, double hills) {
        if (island.fungal()) return Biome.MUSHROOM_FIELDS;
        long key = island.seed();
        double temperature = island.temperature() * 0.62 + 0.55 * VerticalTerrain.noise2D(key ^ 0x2acdbe6e515a6d5fL, x, z, 163);
        double moisture = VerticalTerrain.noise2D(key ^ 0x8ccc2701ad083935L, x, z, 127);
        if (temperature < -0.54 && hills > 0.15) return Biome.GROVE;
        if (temperature < -0.22) return Biome.TAIGA;
        if (moisture > 0.19) return temperature > 0.2 ? Biome.BIRCH_FOREST : Biome.FOREST;
        if (hills > 0.28) return Biome.MEADOW;
        return moisture > -0.32 ? Biome.FOREST : Biome.PLAINS;
    }

    private static int part(long value, int shift, int bound) {
        return Math.floorMod(value >>> shift, bound);
    }
}
