package dev.kyoki.unbound.spatial;

import java.util.HashMap;
import java.util.Map;

/** Independently seeded island bodies and open atmosphere at exact logical addresses. */
public final class SkyIslands {
    public static final int CELL_BLOCKS = 256;
    public static final int BASE_Y = 320;
    private static final ExactInteger SECTOR = ExactInteger.of(FrameConstants.SECTOR_BLOCKS);
    private static final ExactInteger BASE = ExactInteger.of(BASE_Y);

    private SkyIslands() { }

    public static Context map(long seed, SimulationOrigin horizontal, VerticalOrigin vertical, int x, int y, int z) {
        return at(seed, horizontal.space(), horizontal.sectorX().multiply(SECTOR).add(ExactInteger.of(x)),
                vertical.originBlock().add(ExactInteger.of(y)), horizontal.sectorZ().multiply(SECTOR).add(ExactInteger.of(z)));
    }

    public static Context at(long seed, SpaceId space, ExactInteger x, ExactInteger y, ExactInteger z) {
        return new Context(seed, space, GridMath.split(x, CELL_BLOCKS), GridMath.split(y.subtract(BASE), CELL_BLOCKS),
                GridMath.split(z, CELL_BLOCKS));
    }

    /** Heights are expressed relative to the captured Y. The exposed surface is inclusive. */
    public record Column(int bottom, int surface, boolean shore, double climate) {
        public boolean contains(int y) { return y >= bottom && y <= surface; }
    }

    private record Cell(int x, int y, int z) { }
    private record Island(long seed, int x, int y, int z, int radiusX, int radiusZ, int depth) { }

    public static final class Context {
        private final long seed;
        private final SpaceId space;
        private final GridMath.ExactCell x, y, z;
        private final Map<Cell, Island> islands = new HashMap<>();

        private Context(long seed, SpaceId space, GridMath.ExactCell x, GridMath.ExactCell y, GridMath.ExactCell z) {
            this.seed = seed;
            this.space = space;
            this.x = x; this.y = y; this.z = z;
        }

        public int groupBottom(int dy) {
            return dy - Math.floorMod(y.offset() + dy, CELL_BLOCKS);
        }

        public Column column(int dx, int dy, int dz) {
            int tx = x.offset() + dx, ty = y.offset() + dy, tz = z.offset() + dz;
            int lx = Math.floorMod(tx, CELL_BLOCKS), lz = Math.floorMod(tz, CELL_BLOCKS);
            Island island = islandAt(tx, ty, tz);
            double climate = VerticalTerrain.noise(island.seed() ^ 0x8ccc2701ad083935L, lx, 0, lz, 96);
            if (island.depth() == 0) return new Column(1, 0, false, climate);

            // Warp the shoreline in two directions. The maximum radius and warp always
            // fit within the cell, so a neighboring independently seeded chart can never clip it.
            double dxWarp = 17 * VerticalTerrain.noise(island.seed() ^ 0x5ae23a8151c4db79L, lx, 0, lz, 40);
            double dzWarp = 17 * VerticalTerrain.noise(island.seed() ^ 0x3bb38fb0f86fce51L, lx, 0, lz, 40);
            double u = (lx - island.x() + dxWarp) / island.radiusX();
            double v = (lz - island.z() + dzWarp) / island.radiusZ();
            double radius = Math.sqrt(u * u + v * v);
            if (radius >= 1) return new Column(1, 0, false, climate);

            double inland = (1 - radius) * Math.min(island.radiusX(), island.radiusZ());
            double shoreWidth = 9 + part(island.seed(), 46, 6);
            double shelf = Math.min(1, inland / shoreWidth);
            double ramp = VerticalTerrain.smooth(Math.min(1, Math.max(0, (inland - shoreWidth) / 29)));
            double hills = 20 * VerticalTerrain.noise(island.seed(), lx, 0, lz, 48)
                    + 9 * VerticalTerrain.noise(island.seed() ^ 0xaef17502108ef2d9L, lx, 0, lz, 16);
            int shoreLevel = groupBottom(dy) + island.y();
            int surface = shoreLevel - (int)Math.ceil(4 * (1 - shelf)) + (int)Math.floor((32 + hills) * ramp);
            int floor = Math.min(surface - 1, shoreLevel - (int)Math.floor(island.depth() * Math.sqrt(1 - radius)));
            return new Column(floor, surface, inland <= shoreWidth, climate);
        }

        private Island islandAt(int tx, int ty, int tz) {
            var address = new Cell(Math.floorDiv(tx, CELL_BLOCKS), Math.floorDiv(ty, CELL_BLOCKS), Math.floorDiv(tz, CELL_BLOCKS));
            return islands.computeIfAbsent(address, this::island);
        }

        private Island island(Cell address) {
            long value = GenerationSeed.hash("unbound-amplified-sky-island-v1", seed, space, 1,
                    x.index().add(ExactInteger.of(address.x())), y.index().add(ExactInteger.of(address.y())),
                    z.index().add(ExactInteger.of(address.z())));
            return new Island(value, 96 + part(value, 0, 65), 94 + part(value, 7, 69),
                    96 + part(value, 14, 65), 51 + part(value, 21, 28), 51 + part(value, 28, 28),
                    (value >>> 52 & 7) == 0 ? 0 : 40 + part(value, 35, 37));
        }

        private static int part(long value, int shift, int bound) {
            return Math.floorMod(value >>> shift, bound);
        }
    }
}
