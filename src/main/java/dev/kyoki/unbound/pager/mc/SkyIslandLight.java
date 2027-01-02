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
import net.minecraft.world.chunk.ChunkNibbleArray;
import net.minecraft.world.chunk.light.ChunkLightProvider;
import net.minecraft.world.chunk.light.ChunkSkyLight;
import net.minecraft.world.chunk.light.SkyLightStorage;

/** Native SKY sources partitioned by logical atmosphere groups, independent of the window. */
public final class SkyIslandLight {
    private static final int GROUP = SkyIslands.CELL_BLOCKS;
    private static final int STRIDE = IslandLightGrid.STRIDE;
    private static final int ACTIVE_ROWS = IslandLightGrid.ACTIVE_ROWS;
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
        var terrain = context.terrainWindow(target.getBottomY(), top);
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

    // Only borrow the row while preparing one group on this lighting writer.
    // A missing profile or group has the same open floor as floor() above.
    private static int[] islandRow(ChunkSkyLight sky, int y) {
        if (sky == null) return null;
        Profile profile = ((Tracked)sky).unbound$islandSky();
        if (profile == null) return null;
        int group = profile.group(y);
        return group < 0 || group >= profile.floors.length ? null : profile.floors[group];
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
        // One row and column on each side for the four neighboring faces.
        // Diagonal corners are never sampled.
        int[] floors = null;
        int previousGroup = Integer.MIN_VALUE;
        int highest = Integer.MIN_VALUE;
        int lowestSource = Integer.MAX_VALUE;
        for (int section = storage.getTopSectionForColumn(column) - 1; section >= storage.getMinSectionY(); section--) {
            int y = section * 16;
            if (!domain.light(y)) continue;
            long key = ChunkSectionPos.asLong(pos.x, section, pos.z);
            int group = domain.island(y) ? groupBottom(y) : Integer.MIN_VALUE + 1;
            if (group != previousGroup) {
                if (!storage.hasSection(key)) continue;
                previousGroup = group;
                if (domain.island(y)) {
                    int[] row = islandRow(center, y);
                    lowestSource = IslandLightGrid.lowest(row, group);
                    // We descend from the highest present section. With no source
                    // here, the entire remaining group is below all direct cutoffs.
                    if (lowestSource > y + 15) continue;
                    int[] n = islandRow(north, y), s = islandRow(south, y);
                    int[] w = islandRow(west, y), e = islandRow(east, y);
                    highest = IslandLightGrid.highest(group, row, n, s, w, e);
                    floors = IslandLightGrid.stage(floors, group, highest, row, n, s, w, e);
                } else {
                    if (floors == null) floors = new int[ACTIVE_ROWS + 16];
                    Arrays.fill(floors, ACTIVE_ROWS, floors.length, 0xffff);
                    highest = Integer.MIN_VALUE;
                    lowestSource = Integer.MAX_VALUE;
                    for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                        int value = center.get(x, z);
                        floors[(z + 1) * STRIDE + x + 1] = value;
                        lowestSource = Math.min(lowestSource, value);
                        highest = Math.max(highest, value);
                    }
                    for (int i = 0; i < 16; i++) {
                        int n = north == null ? Integer.MIN_VALUE : north.get(i, 15);
                        int s = south == null ? Integer.MIN_VALUE : south.get(i, 0);
                        int w = west == null ? Integer.MIN_VALUE : west.get(15, i);
                        int e = east == null ? Integer.MIN_VALUE : east.get(0, i);
                        floors[i + 1] = n;
                        floors[17 * STRIDE + i + 1] = s;
                        floors[(i + 1) * STRIDE] = w;
                        floors[(i + 1) * STRIDE + 17] = e;
                        highest = Math.max(highest, Math.max(Math.max(n, s), Math.max(w, e)));
                    }
                }
            }
            // No direct source reaches this section. Leave indirect light intact
            // and avoid asking the storage for a writable copy of a published row.
            if (lowestSource > y + 15) continue;
            var output = storage.method_51547(key);
            if (output == null) continue;
            // At the group floor equality also fills every voxel. No downward
            // event may cross the floor and no neighbor is darker here.
            if (highest < y || (highest == y && y == group)) {
                output.clear(15);
                continue;
            }
            emitMixed(provider, pos, output, floors, group, y);
        }
        return true;
    }

    private static void emitMixed(ChunkLightProvider<?, ?> provider, ChunkPos pos, ChunkNibbleArray output,
                                  int[] floors, int group, int y) {
        int top = y + 15;
        // Descending within this group, a blocked column can never reopen.
        // Consume low bits first to preserve the native Z, X, descending Y order.
        for (int z = 0; z < 16; z++) {
            int active = floors[ACTIVE_ROWS + z];
            for (int bits = active; bits != 0; bits &= bits - 1) {
                int x = Integer.numberOfTrailingZeros(bits);
                int cell = (z + 1) * STRIDE + x + 1, source = floors[cell];
                if (source > top) {
                    active &= ~(1 << x);
                    continue;
                }
                int north = floors[cell - STRIDE], south = floors[cell + STRIDE];
                int west = floors[cell - 1], east = floors[cell + 1];
                int bottom = Math.max(y, source);
                for (int blockY = top; blockY >= bottom; blockY--) {
                    output.set(x, blockY & 15, z, 15);
                    boolean down = blockY == source && blockY > group;
                    boolean n = blockY < north, s = blockY < south;
                    boolean w = blockY < west, e = blockY < east;
                    if (down || n || s || w || e)
                        provider.method_51566(BlockPos.asLong(pos.getStartX() + x, blockY, pos.getStartZ() + z),
                                ChunkLightProvider.class_8531.method_51578(down, n, s, w, e));
                }
            }
            floors[ACTIVE_ROWS + z] = active;
        }
    }

    private static ChunkSkyLight source(ChunkProvider chunks, int x, int z) {
        var chunk = chunks.getChunk(x, z);
        return chunk == null ? null : chunk.getChunkSkyLight();
    }

    private static int index(int x, int z) { return (z & 15) * 16 + (x & 15); }
}
