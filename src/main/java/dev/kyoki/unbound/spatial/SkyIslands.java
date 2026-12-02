package dev.kyoki.unbound.spatial;

import java.util.HashMap;
import java.util.Map;

/** Logical landmasses in separated atmosphere groups, sampled in bounded local charts. */
public final class SkyIslands {
    public static final int CELL_BLOCKS = 256;
    public static final int BASE_Y = 320;
    private static final int HORIZONTAL_CELL = 512;
    private static final int PLACEMENT_BAND = 2 * CELL_BLOCKS;
    private static final int MAX_REACH = 448;
    private static final ExactInteger SECTOR = ExactInteger.of(FrameConstants.SECTOR_BLOCKS);
    private static final ExactInteger BASE = ExactInteger.of(BASE_Y);

    private SkyIslands() { }

    public static Context map(long seed, SimulationOrigin horizontal, VerticalOrigin vertical, int x, int y, int z) {
        return at(seed, horizontal.space(), horizontal.sectorX().multiply(SECTOR).add(ExactInteger.of(x)),
                vertical.originBlock().add(ExactInteger.of(y)), horizontal.sectorZ().multiply(SECTOR).add(ExactInteger.of(z)));
    }

    public static Context at(long seed, SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z) {
        return new Context(seed, space, GridMath.split(x, HORIZONTAL_CELL), GridMath.split(y.subtract(BASE), PLACEMENT_BAND),
                GridMath.split(z, HORIZONTAL_CELL));
    }

    public enum Biome { PLAINS, FOREST, BIRCH_FOREST, TAIGA, GROVE, MEADOW, MUSHROOM_FIELDS }

    /** Heights are relative to the chart's captured Y. The exposed surface is inclusive. */
    public record Column(int bottom, int surface, Biome biome, boolean podzol) {
        public boolean contains(int y) { return y >= bottom && y <= surface; }
    }

    private static final Column AIR = new Column(1, 0, Biome.PLAINS, false);
    private record Cell(int x, int y, int z) { }
    private record Lobe(int x, int z, int radiusX, int radiusZ) {
        double distance(int px, int pz) {
            double u = (px - x) / (double)radiusX;
            double v = (pz - z) / (double)radiusZ;
            return Math.sqrt(u * u + v * v);
        }
    }
    private record Island(long seed, int x, int z, int layer, int elevation, int relief, int depth,
                          Lobe mainland, Lobe arm, Lobe satellite, Lobe secondSatellite, boolean fungal, double temperature) { }

    public static final class Context {
        private final long seed;
        private final SpaceId space;
        private final GridMath.ExactCell x, y, z;
        private final Map<Cell, Island> islands = new HashMap<>();

        private Context(long seed, SpaceId space, GridMath.ExactCell x, GridMath.ExactCell y, GridMath.ExactCell z) {
            this.seed = seed;
            this.space = space;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public int groupBottom(int dy) {
            return dy - Math.floorMod(y.offset() + dy, CELL_BLOCKS);
        }

        public Column column(int dx, int dy, int dz) {
            int tx = x.offset() + dx, ty = y.offset() + dy, tz = z.offset() + dz;
            int band = Math.floorDiv(ty, PLACEMENT_BAND);
            int layer = Math.floorMod(ty, PLACEMENT_BAND) / CELL_BLOCKS;
            int base = groupBottom(dy);
            Column best = AIR;
            for (int cz = Math.floorDiv(tz - MAX_REACH, HORIZONTAL_CELL); cz <= Math.floorDiv(tz + MAX_REACH, HORIZONTAL_CELL); cz++) {
                for (int cx = Math.floorDiv(tx - MAX_REACH, HORIZONTAL_CELL); cx <= Math.floorDiv(tx + MAX_REACH, HORIZONTAL_CELL); cx++) {
                    var island = islands.computeIfAbsent(new Cell(cx, band, cz), this::island);
                    if (island.layer() != layer) continue;
                    int px = tx - cx * HORIZONTAL_CELL - island.x();
                    int pz = tz - cz * HORIZONTAL_CELL - island.z();
                    var candidate = sample(island, px, pz, base);
                    if (candidate == AIR) continue;
                    if (best == AIR) best = candidate;
                    else {
                        // Landmasses in the same atmosphere group can meet to form one continuous terrain column.
                        var surface = candidate.surface() > best.surface() ? candidate : best;
                        best = new Column(Math.min(best.bottom(), candidate.bottom()), surface.surface(), surface.biome(), surface.podzol());
                    }
                }
            }
            return best;
        }

        private Island island(Cell cell) {
            var band = y.index().add(ExactInteger.of(cell.y()));
            long key = GenerationSeed.hash("unbound-amplified-sky-terrain-v2", seed, space, 1,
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

    private static Column sample(Island island, int x, int z, int base) {
        // This bounds the lobes even after all coastline noise terms have been applied.
        if (Math.abs(x) > MAX_REACH || Math.abs(z) > MAX_REACH) return AIR;
        double outline = Math.min(island.mainland().distance(x, z), Math.min(island.arm().distance(x, z), island.satellite().distance(x, z)));
        if (island.secondSatellite() != null) outline = Math.min(outline, island.secondSatellite().distance(x, z));
        if (outline >= 1.36) return AIR;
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
        Biome biome = biome(island, x, z, hills);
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
