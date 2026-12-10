package dev.kyoki.unbound.pager.mc;

import dev.kyoki.unbound.spatial.SkyIslands;
import dev.kyoki.unbound.worldgen.GenerationContext;
import java.util.Arrays;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLight;
import net.minecraft.world.chunk.light.SkyLightStorage;

/** Native SKY sources partitioned by logical atmosphere groups, independent of the window. */
public final class SkyIslandLight {
    private static final int GROUP = SkyIslands.CELL_BLOCKS;
    private static final BlockState AIR = Blocks.AIR.getDefaultState();
    private SkyIslandLight() { }

    public interface Tracked {
        Profile unbound$islandSky();
        void unbound$islandSky(Profile profile);
        int[] unbound$excludedIslandRoof();
        void unbound$excludedIslandRoof(int[] roof);
    }

    public static int groupBottom(int physicalY) {
        // Every admitted vertical origin is a multiple of 256, while the first island group starts at 320.
        return physicalY - Math.floorMod(physicalY - SkyIslands.BASE_Y, GROUP);
    }

    public static int groupTop(int physicalY) { return groupBottom(physicalY) + GROUP; }

    /** Prepare one shared strip for the native light halo and the rest of the clipped island group. */
    static Chunk upperGeometry(GenerationContext context, Chunk target) {
        int top = target.getTopY();
        var terrain = dev.kyoki.unbound.spatial.VerticalTerrain.window(context.generator().verticalProfile(),
                context.frame().verticalOrigin(), target.getBottomY(), top);
        int end = terrain.skyIslands(top - 1) ? groupTop(top - 1) : top;
        if (end == top)
            return context.generator().unpublishedGeometry(context.frame(), target.getPos(), HeightLimitView.create(top, 16));
        int pages = Math.floorDiv(top, GROUP), shift = pages * GROUP;
        var outside = context.generator().unpublishedGeometry(context.frame().movedPages(pages), target.getPos(),
                HeightLimitView.create(top - shift, end - top));
        int[] roof = new int[256];
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
            roof[index(x, z)] = cutoff(outside, x, z, top - shift, end - shift) + shift;
        ((Tracked)target.getChunkSkyLight()).unbound$excludedIslandRoof(roof);
        return outside;
    }

    static boolean openUpperGuard(Chunk chunk) {
        int top = chunk.getTopY(), groupEnd = groupTop(top - 1);
        if (groupEnd < top + 32) return false;
        int[] roof = ((Tracked)chunk.getChunkSkyLight()).unbound$excludedIslandRoof();
        if (roof == null) return false;
        for (int floor : roof) if (floor > top) return false;
        return true;
    }

    static int[] excluded(Chunk source, CanonicalSkyDomain.Domain domain, int windowTop) {
        int[] floors = new int[256];
        java.util.Arrays.fill(floors, Integer.MIN_VALUE);
        if (domain == null || !domain.island(windowTop - 1)) return floors;
        int groupEnd = groupTop(windowTop - 1);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int floor = cutoff(source, x, z, windowTop, groupEnd);
            if (floor > windowTop) floors[index(x, z)] = floor;
        }
        return floors;
    }

    static void installExcluded(Chunk chunk, int[] roof) {
        var light = chunk.getChunkSkyLight();
        ((Tracked)light).unbound$excludedIslandRoof(roof);
        var domain = CanonicalSkyDomain.of(light);
        if (domain != null && domain.layered()) refresh(light, chunk, domain);
    }

    static void refresh(ChunkSkyLight sky, Chunk chunk, CanonicalSkyDomain.Domain domain) {
        int bottom = chunk.getBottomY(), top = chunk.getTopY();
        int first = groupBottom(Math.max(bottom, domain.islandStart()));
        int count = Math.max(0, Math.floorDiv(top - first + GROUP - 1, GROUP));
        var owner = (Tracked)sky;
        var profile = new Profile(bottom, top, first, new int[count][256], owner.unbound$excludedIslandRoof());
        profile.initialize(chunk);
        owner.unbound$islandSky(profile);
    }

    public static final class Profile {
        private final int bottom, top, first;
        private final int[][] floors;
        private final int[] excluded;

        private Profile(int bottom, int top, int first, int[][] floors, int[] excluded) {
            this.bottom = bottom;
            this.top = top;
            this.first = first;
            this.floors = floors;
            this.excluded = excluded;
        }

        private void initialize(Chunk chunk) {
            for (int group = 0; group < floors.length; group++) {
                int base = first + group * GROUP;
                int low = Math.max(base, bottom), high = Math.min(base + GROUP, top);
                // A leading empty section sets the scanner's previous block to AIR. Trim
                // that shared prefix once, rather than rechecking its sections per column.
                while (high > low && (high & 15) == 0 && chunk.getSection(chunk.getSectionIndex(high - 1)).isEmpty())
                    high = Math.max(low, high - 16);
                int[] row = floors[group];
                int[] outside = group == floors.length - 1 ? excluded : null;
                if (high == low) {
                    Arrays.fill(row, low);
                    if (outside != null) for (int cell = 0; cell < row.length; cell++)
                        if (outside[cell] > top) row[cell] = outside[cell];
                } else {
                    for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        int cell = index(x, z);
                        row[cell] = outside != null && outside[cell] > top ? outside[cell] : cutoff(chunk, x, z, low, high);
                    }
                }
            }
        }

        private int scan(BlockView view, int group, int x, int z) {
            int base = first + group * GROUP, cell = index(x, z);
            if (group == floors.length - 1 && excluded != null && excluded[cell] > top) return excluded[cell];
            return cutoff(view, x, z, Math.max(base, bottom), Math.min(base + GROUP, top));
        }

        private int group(int y) { return Math.floorDiv(y - first, GROUP); }

        int get(int x, int y, int z) {
            int group = group(y);
            return group >= 0 && group < floors.length ? floors[group][index(x, z)] : groupBottom(y);
        }

        boolean update(BlockView view, int x, int y, int z) {
            int group = group(y);
            if (group < 0 || group >= floors.length) return false;
            int cell = index(x, z), before = floors[group][cell], after = scan(view, group, x, z);
            floors[group][cell] = after;
            return after != before;
        }
    }

    public static boolean update(ChunkSkyLight light, BlockView view, int x, int y, int z) {
        Profile profile = ((Tracked)light).unbound$islandSky();
        return profile != null && profile.update(view, x, y, z);
    }

    private static int cutoff(BlockView view, int x, int z, int bottom, int top) {
        var higher = new BlockPos.Mutable(x, top, z);
        var lower = new BlockPos.Mutable();
        BlockState previous = AIR;
        for (int y = top - 1; y >= bottom; y--) {
            if (view instanceof Chunk chunk && (y & 15) == 15 && chunk.getSection(chunk.getSectionIndex(y)).isEmpty()) {
                previous = AIR;
                y -= 15;
                continue;
            }
            var here = view.getBlockState(lower.set(x, y, z));
            if (here != AIR || previous != AIR) {
                if (ChunkSkyLight.faceBlocksLight(view, higher.set(x, y + 1, z), previous, lower, here)) return y + 1;
            }
            previous = here;
        }
        return bottom;
    }

    public static int floor(ChunkSkyLight sky, CanonicalSkyDomain.Domain domain, int x, int y, int z, int missing) {
        if (sky == null) return missing;
        if (!domain.island(y)) return sky.get(x, z);
        Profile profile = ((Tracked)sky).unbound$islandSky();
        return profile == null ? missing : profile.get(x, y, z);
    }

    /** The stock source sweep stops below a topmost roof. Independent groups restart the sweep. */
    public static boolean propagate(ChunkProvider chunks, SkyLightStorage storage, ChunkLightProvider<?, ?> provider,
                                    CanonicalSkyDomain.Domain domain, ChunkPos pos) {
        if (domain == null || !domain.layered()) return false;
        var center = source(chunks, pos.x, pos.z);
        if (center == null || ((Tracked)center).unbound$islandSky() == null) return false;
        long column = ChunkSectionPos.withZeroY(pos.x, pos.z);
        storage.setColumnEnabled(column, true);
        var north = source(chunks, pos.x, pos.z - 1);
        var south = source(chunks, pos.x, pos.z + 1);
        var west = source(chunks, pos.x - 1, pos.z);
        var east = source(chunks, pos.x + 1, pos.z);
        int[] own = new int[256], adjacent = new int[4 * 256];
        int previousGroup = Integer.MIN_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int section = storage.getTopSectionForColumn(column) - 1; section >= storage.getMinSectionY(); section--) {
            int y = section * 16;
            if (!domain.light(y)) continue;
            var output = storage.method_51547(ChunkSectionPos.asLong(pos.x, section, pos.z));
            if (output == null) continue;
            int group = domain.island(y) ? groupBottom(y) : Integer.MIN_VALUE + 1;
            if (group != previousGroup) {
                previousGroup = group;
                int defaultFloor = domain.island(y) ? group : Integer.MIN_VALUE;
                highest = Integer.MIN_VALUE;
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int cell = index(x, z);
                    own[cell] = floor(center, domain, x, y, z, defaultFloor);
                    adjacent[cell * 4] = floor(z == 0 ? north : center, domain, x, y, (z - 1) & 15, defaultFloor);
                    adjacent[cell * 4 + 1] = floor(z == 15 ? south : center, domain, x, y, (z + 1) & 15, defaultFloor);
                    adjacent[cell * 4 + 2] = floor(x == 0 ? west : center, domain, (x - 1) & 15, y, z, defaultFloor);
                    adjacent[cell * 4 + 3] = floor(x == 15 ? east : center, domain, (x + 1) & 15, y, z, defaultFloor);
                    highest = Math.max(highest, Math.max(own[cell], Math.max(Math.max(adjacent[cell * 4], adjacent[cell * 4 + 1]),
                            Math.max(adjacent[cell * 4 + 2], adjacent[cell * 4 + 3]))));
                }
            }
            if (highest < y) {
                output.clear(15);
                continue;
            }
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int cell = index(x, z), a = cell * 4, source = own[cell];
                for (int blockY = y + 15; blockY >= Math.max(y, source); blockY--) {
                    output.set(x, blockY & 15, z, 15);
                    boolean down = blockY == source && blockY > group;
                    boolean n = blockY < adjacent[a], s = blockY < adjacent[a + 1];
                    boolean w = blockY < adjacent[a + 2], e = blockY < adjacent[a + 3];
                    if (down || n || s || w || e)
                        provider.method_51566(BlockPos.asLong(pos.getStartX() + x, blockY, pos.getStartZ() + z),
                                ChunkLightProvider.class_8531.method_51578(down, n, s, w, e));
                }
            }
        }
        return true;
    }

    private static ChunkSkyLight source(ChunkProvider chunks, int x, int z) {
        var chunk = chunks.getChunk(x, z);
        return chunk == null ? null : chunk.getChunkSkyLight();
    }

    private static int index(int x, int z) { return (z & 15) * 16 + (x & 15); }
}
