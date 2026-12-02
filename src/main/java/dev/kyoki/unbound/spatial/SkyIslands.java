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
    public record Column(int bottom, int surface) {
        public boolean contains(int y) { return y >= bottom && y <= surface; }
    }

    private record Cell(int x, int y, int z) { }
    private record Island(long seed, int x, int y, int z, int radiusX, int radiusZ, int depth) { }

    public static final class Context {
        private static final Column EMPTY = new Column(1, 0);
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
            double u = (lx - island.x()) / (double)island.radiusX(), v = (lz - island.z()) / (double)island.radiusZ();
            double edge = 1 - u * u - v * v;
            if (island.depth() == 0 || edge <= 0) return EMPTY;
            double shell = Math.sqrt(edge);
            double hills = 14 * VerticalTerrain.noise(island.seed(), lx, 0, lz, 48)
                    + 6 * VerticalTerrain.noise(island.seed() ^ 0xaef17502108ef2d9L, lx, 0, lz, 16);
            int center = groupBottom(dy) + island.y();
            int floor = center - (int)Math.floor(island.depth() * shell);
            int surface = center + (int)Math.floor((24 + hills) * shell);
            return new Column(floor, surface);
        }

        public double climate(int dx, int dy, int dz) {
            int tx = x.offset() + dx, ty = y.offset() + dy, tz = z.offset() + dz;
            return VerticalTerrain.noise(islandAt(tx, ty, tz).seed() ^ 0x8ccc2701ad083935L,
                    Math.floorMod(tx, CELL_BLOCKS), 0, Math.floorMod(tz, CELL_BLOCKS), 96);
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
                    96 + part(value, 14, 65), 56 + part(value, 21, 37), 56 + part(value, 28, 37),
                    (value >>> 52 & 7) == 0 ? 0 : 40 + part(value, 35, 37));
        }

        private static int part(long value, int shift, int bound) {
            return Math.floorMod(value >>> shift, bound);
        }
    }
}
