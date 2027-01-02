package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.SimulationOrigin;
import dev.kyoki.unbound.spatial.SkyIslands;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToDoubleFunction;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.collection.EmptyPaletteStorage;
import net.minecraft.util.collection.PackedIntegerArray;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.chunk.VerticalBlockSample;

/** Adds bounded three-dimensional extension terrain after immutable native FEATURES are projected. */
public final class VerticalTerrainGeneration {
    private static final int STEP = VerticalTerrain.GRID_STEP;
    private static final int POINTS_PER_ROW = VerticalTerrain.GRID_WIDTH * VerticalTerrain.GRID_WIDTH;
    private static final double NETHER_VALLEY = -0.22;
    private static final double NETHER_HOST_CUTOFF = 0.28;
    private VerticalTerrainGeneration() { }

    static CompletableFuture<VerticalTerrain.Sample[]> prepare(GenerationContext context, Chunk chunk, MinecraftServer server) {
        var generator = context.generator();
        int bottom = chunk.getBottomY(), top = chunk.getTopY();
        var window = context.terrainWindow(bottom, top);
        var rows = gridRows(window, bottom, top);
        if (rows == null) return CompletableFuture.completedFuture(null);
        int x = chunk.getPos().getStartX(), z = chunk.getPos().getStartZ();
        int fullRows = chunk.getHeight() / STEP + 2;
        var prepared = GpuTerrainQueue.sample(server, () -> context.extensionTerrain(x, bottom, z).grid(rows));
        if (rows.first() == 0 && rows.count() == fullRows) return prepared;
        return prepared.thenApply(points -> scatterGrid(rows, fullRows, points));
    }

    static VerticalTerrain.GridRows gridRows(VerticalTerrain.Window window, int bottom, int top) {
        int full = (top - bottom) / STEP + 2;
        boolean lower = window.terrain(bottom) && window.below(bottom);
        boolean upper = window.terrain(top - 1) && !window.below(top - 1);
        if (!lower && !upper) return null;
        // Two lattice corners support each cell below the native band. The upper strip
        // retains the original top lookahead. None of the middle native rows are needed.
        int lowerEnd = lower ? Math.min(full, (Math.min(top, window.nativeBottom()) - 1 - bottom) / STEP + 2) : 0;
        int upperStart = upper ? Math.max(0, (window.nativeTop() - bottom) / STEP) : full;
        if (lower && upper && lowerEnd >= upperStart) return new VerticalTerrain.GridRows(0, full, full, 0);
        if (lower && upper) return new VerticalTerrain.GridRows(0, lowerEnd + full - upperStart, lowerEnd, upperStart - lowerEnd);
        if (lower) return new VerticalTerrain.GridRows(0, lowerEnd, lowerEnd, 0);
        return new VerticalTerrain.GridRows(upperStart, full - upperStart, full - upperStart, 0);
    }

    static VerticalTerrain.Sample[] scatterGrid(VerticalTerrain.GridRows rows, int fullRows, VerticalTerrain.Sample[] points) {
        if (points == null) return null; // Device fallback still performs exact lazy CPU sampling.
        var full = new VerticalTerrain.Sample[fullRows * POINTS_PER_ROW];
        int lower = rows.beforeGap() * POINTS_PER_ROW;
        System.arraycopy(points, 0, full, rows.first() * POINTS_PER_ROW, lower);
        if (lower < points.length) System.arraycopy(points, lower, full,
                lower + (rows.first() + rows.gap()) * POINTS_PER_ROW, points.length - lower);
        return full;
    }

    public static void apply(GenerationContext context, Chunk chunk, Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler) {
        apply(context, chunk, biomes, sampler, null);
    }

    static void apply(GenerationContext context, Chunk chunk, Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler,
                      VerticalTerrain.Sample[] prepared) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        var window = context.terrainWindow(chunk.getBottomY(), chunk.getTopY());
        if (!rebuildsHeightmaps(context, chunk, window)) return;
        int x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ(), bottom = chunk.getBottomY();
        Field field = window.terrain(bottom) || window.terrain(chunk.getTopY() - 1)
                ? new Field(context, window, x0, bottom, z0, chunk.getHeight(), prepared) : null;
        UpperColumns upper = upper(context, window, x0, bottom, z0, chunk.getTopY());
        var band = generator.nativeStratum().physicalBand(context.frame().verticalOrigin(), bottom, chunk.getTopY());
        int nativeBottom = band.map(b -> b.minY()).orElse(bottom), nativeTop = band.map(b -> b.maxYExclusive()).orElse(bottom);
        BlockState replacement = bedrockReplacement(profile);
        SectionPalette palette = null;
        for (int section = 0; section < chunk.getSectionArray().length; section++) {
            var target = chunk.getSection(section);
            int baseY = bottom + section * 16;
            boolean extensionSection = window.terrain(baseY) || window.terrain(baseY + 15);
            boolean upperSection = upper != null && window.terrain(baseY) && !window.below(baseY);
            boolean bedrock = target.hasAny(state -> state.isOf(Blocks.BEDROCK));
            boolean visit = extensionSection || bedrock;
            if (extensionSection && !bedrock && !target.hasAny(state -> state != Blocks.AIR.getDefaultState())
                    && (upperSection ? upper.airOnly(baseY - bottom) : field.airOnly(profile, window, baseY, baseY - bottom))) visit = false;
            if (visit && !bedrock && ownsSection(chunk, target, window, baseY, nativeBottom, nativeTop)) {
                if (palette == null) palette = new SectionPalette();
                palette.reset();
                fillOwnedSection(profile, window, field, upperSection ? upper : null, baseY, bottom, palette);
                target = new ChunkSection(palette.build(), target.getBiomeContainer());
                chunk.getSectionArray()[section] = target;
                visit = false;
            }
            for (int y = 0; visit && y < 16; y++) {
                int physicalY = baseY + y;
                boolean extension = window.terrain(physicalY);
                boolean below = window.below(physicalY);
                double join = extension ? window.join(physicalY) : 0;
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    BlockState before = target.getBlockState(x, y, z), after = before;
                    if (before.isOf(Blocks.BEDROCK)) after = replacement;
                    else if (extension && (physicalY < nativeBottom || physicalY >= nativeTop || before.isAir()))
                        after = upper != null && !below ? upper.block(field, x, physicalY - bottom, z)
                                : block(profile, field, x, physicalY - bottom, z, below, join);
                    if (before != after) target.setBlockState(x, y, z, after, false);
                }
            }
            // Native section biomes are preserved inside the original band. Extension sections use
            // the same immutable 3D field; no noise router ever sees distant logical Y.
            populateBiomes(context, window, field, upper, target, biomes, sampler, x0, baseY, z0, bottom);
        }
        generator.applyExtensionOres(context, chunk, window);
        if (upper != null) upper.decorate(context, window, chunk);
        LogicalDebugTerrain.apply(context, chunk);
        for (Heightmap.Type type : Heightmap.Type.values())
            chunk.setHeightmap(type, new long[chunk.getHeightmap(type).asLongArray().length]);
        Heightmap.populateHeightmaps(chunk, EnumSet.allOf(Heightmap.Type.class));
        // Only fresh extension palettes created here, after ore and decoration writes.
        if (palette != null) palette.compactOwned();
        chunk.setNeedsSaving(true);
    }

    private static boolean ownsSection(Chunk chunk, ChunkSection section, VerticalTerrain.Window window,
            int baseY, int nativeBottom, int nativeTop) {
        // Never replace live/custom sections or lose a registered native feature-write identity.
        return chunk.getClass() == ProtoChunk.class && !chunk.getStatus().isAtLeast(ChunkStatus.INITIALIZE_LIGHT)
                && section.getClass() == ChunkSection.class
                && section.getBlockStateContainer().getClass() == PalettedContainer.class
                && !((GenerationWrites.Section)section).unbound$hasFeatureWrites()
                && window.terrain(baseY) && window.terrain(baseY + 15)
                && (baseY + 16 <= nativeBottom || baseY >= nativeTop);
    }

    private static void fillOwnedSection(VerticalTerrain.Profile profile, VerticalTerrain.Window window, Field field, UpperColumns upper,
            int baseY, int bottom, SectionPalette palette) {
        for (int startY = 0; startY < 16; startY += STEP) {
            int firstY = baseY + startY, lastY = firstY + STEP - 1;
            boolean below = window.below(firstY);
            // Each join is monotone inside its extension strip and equals one at or beyond its plateau.
            boolean fullJoin = below == window.below(lastY) && window.join(firstY) == 1 && window.join(lastY) == 1;
            for (int startZ = 0; startZ < 16; startZ += STEP) for (int startX = 0; startX < 16; startX += STEP) {
                BlockState uniform = upper == null && fullJoin ? field.uniformBlock(profile, below, startX, firstY - bottom, startZ) : null;
                if (uniform != null) {
                    palette.fillCell(startX, startY, startZ, uniform);
                    continue;
                }
                for (int dy = startY; dy < startY + STEP; dy++) {
                    int y = baseY + dy;
                    boolean rowBelow = window.below(y);
                    double join = fullJoin ? 1 : window.join(y);
                    for (int z = startZ; z < startZ + STEP; z++) for (int x = startX; x < startX + STEP; x++)
                        palette.add((dy << 8) | (z << 4) | x, upper != null ? upper.block(field, x, y - bottom, z)
                                : block(profile, field, x, y - bottom, z, rowBelow, join));
                }
            }
        }
    }

    /** One apply-local scratch buffer; the native packed constructor copies its indices. */
    private static final class SectionPalette {
        private final List<PalettedContainer<BlockState>> owned = new ArrayList<>();
        private final int[] indices = new int[4096];
        private final Reference2IntOpenHashMap<BlockState> ids = new Reference2IntOpenHashMap<>();
        private final List<BlockState> entries = new ArrayList<>();

        SectionPalette() { ids.defaultReturnValue(-1); }
        void reset() { ids.clear(); entries.clear(); }
        void add(int index, BlockState state) { indices[index] = id(state); }
        void fillCell(int x, int y, int z, BlockState state) {
            int id = id(state);
            for (int dy = y; dy < y + STEP; dy++) for (int dz = z; dz < z + STEP; dz++) {
                int start = (dy << 8) | (dz << 4) | x;
                Arrays.fill(indices, start, start + STEP, id);
            }
        }
        private int id(BlockState state) {
            int id = ids.getInt(state);
            if (id == -1) {
                id = entries.size();
                ids.put(state, id);
                entries.add(state);
            }
            return id;
        }
        PalettedContainer<BlockState> build() {
            var provider = PalettedContainer.PaletteProvider.BLOCK_STATE;
            int bits = MathHelper.ceilLog2(entries.size());
            var configuration = provider.createDataProvider(Block.STATE_IDS, bits);
            // The native BLOCK_STATE policy uses global registry IDs above its eight-bit local palette.
            if (bits > 8) for (int i = 0; i < indices.length; i++)
                indices[i] = Block.STATE_IDS.getRawId(entries.get(indices[i]));
            var storage = configuration.bits() == 0 ? new EmptyPaletteStorage(indices.length)
                    : new PackedIntegerArray(configuration.bits(), indices.length, indices);
            var blocks = new PalettedContainer<>(Block.STATE_IDS, provider, configuration, storage, entries);
            if (configuration.bits() == 4) owned.add(blocks);
            return blocks;
        }
        void compactOwned() {
            for (var blocks : owned) ((GenerationPaletteAccess<?>)blocks).unbound$compactOwned();
        }
    }

    /** Projection may defer its derived maps only when this exact vertical pass reaches the final rebuild. */
    static boolean rebuildsHeightmaps(GenerationContext context, Chunk chunk) {
        var window = context.terrainWindow(chunk.getBottomY(), chunk.getTopY());
        return rebuildsHeightmaps(context, chunk, window);
    }

    private static boolean rebuildsHeightmaps(GenerationContext context, Chunk chunk, VerticalTerrain.Window window) {
        return context.hasNativeBand(chunk.getBottomY(), chunk.getTopY())
                || window.terrain(chunk.getBottomY()) || window.terrain(chunk.getTopY() - 1);
    }

    /** Completes extension biome palettes at BIOMES without sampling or mutating block terrain. */
    public static void populateBiomes(GenerationContext context, Chunk chunk, Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler) {
        var generator = context.generator();
        int bottom = chunk.getBottomY(), x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ();
        var window = context.terrainWindow(bottom, chunk.getTopY());
        int top = chunk.getTopY() - 1;
        if (!window.terrain(bottom) && !window.terrain(top)) return;
        boolean usesMaterial = !generator.authoredExtensionBiomes() && (window.terrain(bottom) && !window.skyIslands(bottom)
                || window.terrain(top) && !window.skyIslands(top));
        var field = usesMaterial ? new MaterialField(context.extensionTerrain(x0, bottom, z0), chunk.getHeight()) : null;
        var upper = generator.authoredExtensionBiomes() ? null : upper(context, window, x0, bottom, z0, chunk.getTopY());
        for (int section = 0; section < chunk.getSectionArray().length; section++)
            populateBiomes(context, window, field, upper, chunk.getSection(section), biomes, sampler, x0, bottom + section * 16, z0, bottom);
    }

    /** A runtime quart-cell lookup uses the same aligned eight-corner field as generated palettes. */
    static RegistryEntry<Biome> extensionBiome(GenerationContext context, int x, int y, int z, Registry<Biome> biomes) {
        var generator = context.generator();
        var window = context.terrainWindow(y, Math.addExact(y, 1));
        if (!window.terrain(y)) return null;
        if (generator.authoredExtensionBiomes()) return generator.authoredBiome(context, x >> 2, z >> 2);
        if (window.skyIslands(y)) {
            var islands = skyIslands(context, x, y, z);
            return biomes.entryOf(upperBiome(islands.column(0, 0, 0).biome()));
        }
        if (generator.netherClimate() != null) {
            // Runtime queries already use block coordinates at the start of a biome quart.
            var terrain = context.extensionTerrain(x & ~3, y & ~3, z & ~3);
            return biomes.entryOf(generator.netherClimate().biome(terrain, 0, 0, 0));
        }
        int baseX = Math.floorDiv(x, STEP) * STEP, baseY = Math.floorDiv(y, STEP) * STEP, baseZ = Math.floorDiv(z, STEP) * STEP;
        var field = new MaterialField(context.extensionTerrain(baseX, baseY, baseZ), STEP);
        return biome(generator, field, x - baseX, y - baseY, z - baseZ, biomes);
    }

    private static void populateBiomes(GenerationContext context, VerticalTerrain.Window window, MaterialSampler field, UpperColumns upper, ChunkSection target,
            Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler, int x0, int baseY, int z0, int bottom) {
        if (!window.terrain(baseY) && !window.terrain(baseY + 15)) return;
        var generator = context.generator();
        target.populateBiomes((bx, by, bz, ignored) -> {
            int py = by * 4;
            if (!window.terrain(py)) return target.getBiome(bx & 3, by & 3, bz & 3);
            if (generator.authoredExtensionBiomes()) return generator.authoredBiome(context, bx, bz);
            if (upper != null && !window.below(py)) {
                int x = bx * 4 - x0, y = py - bottom, z = bz * 4 - z0;
                return biomes.entryOf(upperBiome(upper.column(x, y, z).biome()));
            }
            return biome(generator, field, bx * 4 - x0, py - bottom, bz * 4 - z0, biomes);
        }, sampler, x0 / 4, baseY / 4, z0 / 4);
    }

    public static VerticalBlockSample column(GenerationContext context, int x, int z, HeightLimitView view, VerticalBlockSample nativeColumn) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        var window = context.terrainWindow(view.getBottomY(), view.getTopY());
        // New Nether columns sample the same aligned lattice as chunk and private feature owners.
        // Earlier owners retain their original column coordinates.
        int dx = generator.extensionFlora() ? x & 15 : 0, dz = generator.extensionFlora() ? z & 15 : 0;
        int start = generator.extensionFlora() ? view.getBottomY() & -STEP : view.getBottomY();
        var field = window.terrain(view.getBottomY()) || window.terrain(view.getTopY() - 1)
                ? new Field(context, window, x - dx, start, z - dz, view.getTopY() - start, null) : null;
        var upper = upper(context, window, x, view.getBottomY(), z, view.getTopY());
        BlockState[] states = new BlockState[view.getHeight()];
        for (int y = view.getBottomY(); y < view.getTopY(); y++) {
            var state = nativeColumn == null ? Blocks.AIR.getDefaultState() : nativeColumn.getState(y);
            if (state.isOf(Blocks.BEDROCK)) state = bedrockReplacement(profile);
            else if (window.terrain(y) && state.isAir()) state = upper != null && !window.below(y)
                    ? upper.block(field, 0, y - view.getBottomY(), 0)
                    : block(profile, field, dx, y - start, dz, window.below(y), window.join(y));
            if (generator.preset().equals("debug_all_block_states")) {
                var floor = dev.kyoki.unbound.spatial.DebugGalleryAddress.row(context.frame().verticalOrigin(), 60, view.getBottomY(), view.getTopY());
                var gallery = dev.kyoki.unbound.spatial.DebugGalleryAddress.row(context.frame().verticalOrigin(), 70, view.getBottomY(), view.getTopY());
                if (floor.isPresent() && y == floor.getAsInt()) state = Blocks.GLASS.getDefaultState();
                if (gallery.isPresent() && y == gallery.getAsInt()) state = LogicalDebugTerrain.galleryState(context.frame().origin(), x, z);
            }
            states[y - view.getBottomY()] = state;
        }
        return new VerticalBlockSample(view.getBottomY(), states);
    }

    static SkyIslands.Context skyIslands(GenerationContext context, int x, int y, int z) {
        var frame = context.frame();
        var origin = new SimulationOrigin(new SpaceId(context.generator().logicalDimension().toString()),
                frame.origin().sectorX(), frame.origin().sectorZ());
        var generator = context.generator();
        return SkyIslands.map(context.worldSeed(), origin, frame.verticalOrigin(), x, y, z, context.coordinateIdentity(),
                generator.authoredIslands() ? (dx, dz) -> islandBiome(generator.authoredBiome(context,
                        (x + dx) >> 2, (z + dz) >> 2)) : null);
    }

    private static UpperColumns upper(GenerationContext context, VerticalTerrain.Window window, int x, int bottom, int z, int top) {
        return window.skyIslands(top - 1)
                ? new UpperColumns(skyIslands(context, x, bottom, z), top - bottom) : null;
    }

    private static net.minecraft.registry.RegistryKey<Biome> upperBiome(SkyIslands.Biome biome) {
        return switch (biome) {
            case PLAINS -> BiomeKeys.PLAINS;
            case FOREST -> BiomeKeys.FOREST;
            case BIRCH_FOREST -> BiomeKeys.BIRCH_FOREST;
            case TAIGA -> BiomeKeys.TAIGA;
            case GROVE -> BiomeKeys.GROVE;
            case MEADOW -> BiomeKeys.MEADOW;
            case MUSHROOM_FIELDS -> BiomeKeys.MUSHROOM_FIELDS;
        };
    }

    private static final java.util.Map<net.minecraft.registry.RegistryKey<Biome>, SkyIslands.Biome> ISLAND_BIOMES =
            Arrays.stream(SkyIslands.Biome.values()).collect(java.util.stream.Collectors.toUnmodifiableMap(
                    VerticalTerrainGeneration::upperBiome, biome -> biome));

    static SkyIslands.Biome islandBiome(RegistryEntry<Biome> entry) {
        return ISLAND_BIOMES.get(entry.getKey().orElseThrow());
    }

    /** One height range per horizontal column and logical island group. */
    static final class UpperColumns {
        private static final SkyIslands.Column[] EMPTY_GROUP = new SkyIslands.Column[0];
        private final SkyIslands.Context islands;
        private final int firstGroup;
        private final SkyIslands.Column[][] columns;

        UpperColumns(SkyIslands.Context islands, int height) {
            this.islands = islands;
            // Include both partial groups. Ore scans can query the group start below local Y zero.
            firstGroup = islands.groupBottom(0);
            columns = new SkyIslands.Column[1 + (height - 1 - firstGroup) / SkyIslands.CELL_BLOCKS][];
        }

        private SkyIslands.Column[] group(int y) {
            int slot = (y - firstGroup) / SkyIslands.CELL_BLOCKS;
            var group = columns[slot];
            if (group == null) columns[slot] = group = islands.excludesChunk(y) ? EMPTY_GROUP : new SkyIslands.Column[256];
            return group;
        }

        SkyIslands.Column column(int x, int y, int z) {
            var group = group(y);
            if (group == EMPTY_GROUP) return SkyIslands.AIR;
            int index = z * 16 + x;
            var result = group[index];
            if (result == null) group[index] = result = islands.column(x, y, z);
            return result;
        }

        private boolean airOnly(int y) {
            if (group(y) == EMPTY_GROUP) return true;
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                var c = column(x, y, z);
                if (c.bottom() <= c.surface() && c.bottom() < y + 16 && c.surface() >= y) return false;
            }
            return true;
        }

        private BlockState block(Field field, int x, int y, int z) {
            var shape = column(x, y, z);
            if (!shape.contains(y)) return Blocks.AIR.getDefaultState();
            return inside(shape, field, x, y, z);
        }

        private static BlockState inside(SkyIslands.Column shape, Field field, int x, int y, int z) {
            int cover = shape.surface() - y;
            if (cover == 0) return switch (shape.biome()) {
                case MUSHROOM_FIELDS -> Blocks.MYCELIUM.getDefaultState();
                case TAIGA -> (shape.podzol() ? Blocks.PODZOL : Blocks.GRASS_BLOCK).getDefaultState();
                case GROVE -> Blocks.SNOW_BLOCK.getDefaultState();
                default -> Blocks.GRASS_BLOCK.getDefaultState();
            };
            if (cover < 4) return Blocks.DIRT.getDefaultState();
            // Tunnels may open inside a thick body. They never define the exterior silhouette.
            if (cover >= 12 && y - shape.bottom() >= 12) {
                field.evaluate(x, y, z, Field.UNDERGROUND);
                if (field.underground < -0.10) return Blocks.AIR.getDefaultState();
            }
            return hostBlock(VerticalTerrain.Profile.AMPLIFIED, false, field.material(x, y, z));
        }

        private void decorate(GenerationContext context, VerticalTerrain.Window window, Chunk chunk) {
            int bottom = chunk.getBottomY(), x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ();
            int first = Math.max(bottom, window.nativeTop()) - bottom;
            int last = chunk.getTopY() - bottom;
            var at = new BlockPos.Mutable();
            for (int group = islands.groupBottom(first); group < last; group += SkyIslands.CELL_BLOCKS) {
                int groupY = group + bottom;
                for (int iz = -8; iz < 24; iz += 8) for (int ix = -8; ix < 24; ix += 8) {
                    long seed = context.seed(context.worldSeed(), 0x486467ec4771a6eeL, x0 + ix, groupY, z0 + iz);
                    int x = ix + 2 + (int)((seed >>> 3) & 3), z = iz + 2 + (int)((seed >>> 5) & 3);
                    var shape = islands.column(x, group, z);
                    if (shape.surface() - shape.bottom() < 6) continue;
                    int surface = shape.surface() + bottom;
                    if (surface + 12 < bottom || surface >= chunk.getTopY()) continue;
                    int density = switch (shape.biome()) {
                        case PLAINS, MEADOW -> 1;
                        case FOREST, BIRCH_FOREST, MUSHROOM_FIELDS -> 4;
                        case TAIGA, GROVE -> 5;
                    };
                    if ((seed & 7) >= density) continue;
                    if (shape.biome() == SkyIslands.Biome.MUSHROOM_FIELDS) {
                        mushroom(chunk, at, x, surface, z, seed);
                    } else {
                        tree(chunk, at, x, surface, z, seed, shape.biome());
                    }
                }
            }
        }

        private static void tree(Chunk chunk, BlockPos.Mutable at, int x, int surface, int z, long seed, SkyIslands.Biome biome) {
            boolean conifer = biome == SkyIslands.Biome.TAIGA || biome == SkyIslands.Biome.GROVE;
            boolean birch = biome == SkyIslands.Biome.BIRCH_FOREST;
            var log = conifer ? Blocks.SPRUCE_LOG : birch ? Blocks.BIRCH_LOG : Blocks.OAK_LOG;
            var leaves = conifer ? Blocks.SPRUCE_LEAVES : birch ? Blocks.BIRCH_LEAVES : Blocks.OAK_LEAVES;
            int height = (conifer ? 6 : 4) + (int)((seed >>> 7) & 3);
            int crown = height - (conifer ? 4 : 2);
            for (int dy = crown; dy <= height + 1; dy++) {
                int radius = dy > height ? 0 : conifer ? (height - dy) / 2 + 1 : dy == height ? 1 : 2;
                for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++) {
                    int distance = Math.abs(dx) + Math.abs(dz);
                    if (distance > radius + 1) continue;
                    var leaf = leaves.getDefaultState().with(net.minecraft.block.LeavesBlock.DISTANCE, Math.max(1, distance + Math.max(0, dy - height)));
                    placeDecoration(chunk, at, x + dx, surface + dy, z + dz, leaf, false);
                }
            }
            for (int dy = 1; dy <= height; dy++) {
                placeDecoration(chunk, at, x, surface + dy, z, log.getDefaultState(), true);
            }
        }

        private static void mushroom(Chunk chunk, BlockPos.Mutable at, int x, int surface, int z, long seed) {
            int height = 3 + (int)((seed >>> 7) & 3);
            boolean brown = (seed & 256) != 0;
            BlockState cap = (brown ? Blocks.BROWN_MUSHROOM_BLOCK : Blocks.RED_MUSHROOM_BLOCK).getDefaultState();
            BlockState stem = Blocks.MUSHROOM_STEM.getDefaultState();
            for (int dy = 1; dy < height; dy++) {
                placeDecoration(chunk, at, x, surface + dy, z, stem, true);
            }
            for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
                if (Math.abs(dx) + Math.abs(dz) > 3) continue;
                placeDecoration(chunk, at, x + dx, surface + height, z + dz, cap, false);
                if (!brown && (Math.abs(dx) == 2 || Math.abs(dz) == 2))
                    placeDecoration(chunk, at, x + dx, surface + height - 1, z + dz, cap, false);
            }
        }

        private static void placeDecoration(Chunk chunk, BlockPos.Mutable at, int x, int y, int z, BlockState state, boolean trunk) {
            if (x < 0 || x >= 16 || z < 0 || z >= 16 || chunk.isOutOfHeightLimit(y)) return;
            at.set(chunk.getPos().getStartX() + x, y, chunk.getPos().getStartZ() + z);
            var current = chunk.getBlockState(at);
            if (current.isAir() || trunk && current.isIn(net.minecraft.registry.tag.BlockTags.LEAVES)) chunk.setBlockState(at, state, false);
        }
    }

    static BlockState bedrockReplacement(VerticalTerrain.Profile profile) {
        return switch (profile) {
            case NETHER -> Blocks.NETHERRACK.getDefaultState();
            case END -> Blocks.OBSIDIAN.getDefaultState();
            case NATIVE -> Blocks.BEDROCK.getDefaultState();
            default -> Blocks.DEEPSLATE.getDefaultState();
        };
    }

    private static RegistryEntry<Biome> biome(LogicalChunkGenerator generator, MaterialSampler field,
            int x, int y, int z, Registry<Biome> biomes) {
        var climate = generator.netherClimate();
        if (climate != null) return biomes.entryOf(climate.biome(field.terrain(), x, y, z));
        var profile = generator.verticalProfile();
        double material = field.material(x, y, z);
        if (profile == VerticalTerrain.Profile.NETHER)
            return biomes.entryOf(material > 0.22 ? BiomeKeys.BASALT_DELTAS : material < NETHER_VALLEY ? BiomeKeys.SOUL_SAND_VALLEY : BiomeKeys.NETHER_WASTES);
        return biomes.entryOf(material > 0.24 ? BiomeKeys.LUSH_CAVES : material < -0.24 ? BiomeKeys.DRIPSTONE_CAVES : BiomeKeys.DEEP_DARK);
    }

    private static BlockState block(VerticalTerrain.Profile profile, Field field, int x, int y, int z, boolean below, double join) {
        boolean underground = below || profile == VerticalTerrain.Profile.NETHER;
        field.evaluate(x, y, z, underground ? Field.UNDERGROUND : Field.LANDMASS);
        double density = underground ? field.underground : field.landmass;
        // Native floor/roof joins are solid; all distant terrain uses the full coherent field.
        if (underground) density = 0.8 * (1 - join) + density * join;
        else density *= join;
        if (density <= 0) return Blocks.AIR.getDefaultState();
        if (profile != VerticalTerrain.Profile.NETHER && !below) {
            if (field.landmass(x, y + 1, z) <= 0) return Blocks.GRASS_BLOCK.getDefaultState();
            if (field.landmass(x, y + 3, z) <= 0) return Blocks.DIRT.getDefaultState();
        }
        // Restore the original cell after probing the surface.
        var host = hostBlock(profile, below, field.material(x, y, z));
        if (field.floors != null && host.isOf(Blocks.NETHERRACK))
            return field.floors.surface(field, x, y, z, host);
        return host;
    }

    private static BlockState hostBlock(VerticalTerrain.Profile profile, boolean below, double material) {
        if (profile == VerticalTerrain.Profile.NETHER)
            return (material > NETHER_HOST_CUTOFF ? Blocks.BASALT : material < -NETHER_HOST_CUTOFF ? Blocks.BLACKSTONE : Blocks.NETHERRACK).getDefaultState();
        return (material > 0.30 ? Blocks.TUFF : material < -0.30 ? Blocks.CALCITE : below ? Blocks.DEEPSLATE : Blocks.STONE).getDefaultState();
    }

    static List<RegistryEntry<Biome>> oreBiomes(VerticalTerrain.Profile profile, Registry<Biome> biomes) {
        if (profile == VerticalTerrain.Profile.END || profile == VerticalTerrain.Profile.NATIVE) return List.of();
        var keys = profile == VerticalTerrain.Profile.NETHER ? List.of(BiomeKeys.BASALT_DELTAS, BiomeKeys.SOUL_SAND_VALLEY, BiomeKeys.NETHER_WASTES)
                : List.of(BiomeKeys.LUSH_CAVES, BiomeKeys.DRIPSTONE_CAVES, BiomeKeys.DEEP_DARK);
        var result = new ArrayList<RegistryEntry<Biome>>();
        keys.forEach(key -> result.add(biomes.entryOf(key)));
        if (profile.hasSkyIslands()) for (var sky : SkyIslands.Biome.values()) result.add(biomes.entryOf(upperBiome(sky)));
        return List.copyOf(result);
    }

    /** The exact same extension host and biome sampler, without neighbor chunks or finalized ores. */
    static final class OreGeometry {
        private final Registry<Biome> biomes;
        private final GenerationContext context;
        private final VerticalTerrain.Profile profile;
        private final VerticalTerrain.Window window;
        private final int x0, y0, z0, end;
        private Field field;
        private final UpperColumns upper;

        OreGeometry(GenerationContext context, Registry<Biome> biomes, int x0, int y0, int z0, int end) {
            this(context, biomes, x0, y0, z0, end, false);
        }

        OreGeometry(GenerationContext context, Registry<Biome> biomes, int x0, int y0, int z0, int end, boolean band) {
            this.biomes = biomes;
            this.context = context;
            this.x0 = x0;
            this.y0 = y0;
            this.z0 = z0;
            this.end = end;
            var generator = context.generator();
            profile = generator.verticalProfile();
            window = context.terrainWindow(y0, end);
            upper = upper(context, window, x0, y0, z0, end);
            // A private island column can finish after just a shape or biome
            // query. Keep the shared band and mixed windows on their eager path.
            if (band || !window.skyIslands(y0))
                field = new Field(context, window, x0, y0, z0, end - y0, null, band);
        }

        BlockState block(int x, int y, int z) {
            if (!window.terrain(y)) {
                // The extension join is solid at the source band's former closed bedrock face.
                // No write may target this sentinel or replace existing native data.
                if (profile == VerticalTerrain.Profile.NETHER || y == window.nativeBottom())
                    return bedrockReplacement(profile);
                return Blocks.AIR.getDefaultState();
            }
            if (window.skyIslands(y)) {
                var shape = upper.column(x - x0, y - y0, z - z0);
                if (!shape.contains(y - y0)) return Blocks.AIR.getDefaultState();
                // Like the shape table, the mutable interpolation cursor belongs
                // only to this worker's column in this captured frame.
                if (field == null) field = new Field(context, window, x0, y0, z0, end - y0, null);
                return UpperColumns.inside(shape, field, x - x0, y - y0, z - z0);
            }
            return VerticalTerrainGeneration.block(profile, field, x - x0, y - y0, z - z0, window.below(y), window.join(y));
        }

        RegistryEntry<Biome> biome(int x, int y, int z) {
            if (y < y0 || y >= end || !window.terrain(y)) return biomes.entryOf(BiomeKeys.THE_VOID);
            if (context.generator().authoredExtensionBiomes()) return context.generator().authoredBiome(context, x >> 2, z >> 2);
            return window.skyIslands(y) ? biomes.entryOf(upperBiome(upper.column(x - x0, y - y0, z - z0).biome()))
                    : VerticalTerrainGeneration.biome(context.generator(), field, x - x0, y - y0, z - z0, biomes);
        }

        boolean hasSkyHost(int bottom, int top) {
            for (int y = upper.islands.groupBottom(bottom - y0); y < top - y0; y += SkyIslands.CELL_BLOCKS) {
                if (outsideHosts(y, bottom, top)) continue;
                if (upper.group(y) == UpperColumns.EMPTY_GROUP) continue;
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var shape = upper.column(x, y, z);
                    if (shape.bottom() <= shape.surface() && shape.bottom() < top - y0 && shape.surface() >= bottom - y0) return true;
                }
            }
            return false;
        }

        private boolean outsideHosts(int group, int min, int max) {
            int base = y0 + group;
            return max <= base + SkyIslands.HOST_MARGIN
                    || min >= base + SkyIslands.CELL_BLOCKS - SkyIslands.HOST_MARGIN;
        }

        int top(Heightmap.Type type, int x, int z, int min, int max) {
            var predicate = type.getBlockPredicate();
            if (upper != null && window.skyIslands(min)) {
                // Skip hundreds of empty Y samples when the source chart crosses an open atmosphere group.
                for (int y = upper.islands.groupBottom(max - 1 - y0); y + SkyIslands.CELL_BLOCKS > min - y0; y -= SkyIslands.CELL_BLOCKS) {
                    if (outsideHosts(y, min, max)) continue;
                    var shape = upper.column(x - x0, y, z - z0);
                    int surface = Math.min(shape.surface() + y0, max - 1);
                    for (int at = surface; at >= Math.max(shape.bottom() + y0, min); at--)
                        if (predicate.test(block(x, at, z))) return at + 1;
                }
                return min;
            }
            for (int y = max - 1; y >= min; y--) if (predicate.test(block(x, y, z))) return y + 1;
            return min;
        }
    }

    record InterpolationBounds(double min, double max) {
        static InterpolationBounds enclose(double min, double max) {
            // The eight stored weights are exact nonnegative dyadics summing to one. Widen their
            // convex hull for the eight products and eight additions in the native scalar order.
            double error = 16 * Math.ulp(Math.max(Math.abs(min), Math.abs(max)));
            return new InterpolationBounds(Math.nextDown(min - error), Math.nextUp(max + error));
        }

        boolean avoids(double threshold) { return min > threshold || max < threshold; }
    }

    /** One exposed layer in extension terrain. Native bands keep their complete native surface rules. */
    private record NetherFloors(GenerationContext context, VerticalTerrain.Window window, int x0, int y0, int z0) {
        BlockState surface(Field field, int x, int y, int z, BlockState host) {
            int above = y0 + y + 1;
            if (!window.terrain(above)) return host;
            field.evaluate(x, y + 1, z, Field.UNDERGROUND);
            double join = window.join(above);
            if (0.8 * (1 - join) + field.underground * join > 0) return host;
            var generator = context.generator();
            net.minecraft.registry.RegistryKey<Biome> key;
            if (generator.netherClimate() != null) {
                key = generator.netherClimate().biome(field.terrain(), x, y, z);
            } else if (generator.authoredExtensionBiomes()) {
                key = generator.authoredBiome(context, (x0 + x) >> 2, (z0 + z) >> 2).getKey().orElse(null);
            } else {
                // Earlier standard owners select the valley from rock material at the quart origin.
                return field.material(x & ~3, y & ~3, z & ~3) < NETHER_VALLEY ? Blocks.SOUL_SOIL.getDefaultState() : host;
            }
            if (key == BiomeKeys.SOUL_SAND_VALLEY) return Blocks.SOUL_SOIL.getDefaultState();
            if (key == BiomeKeys.CRIMSON_FOREST) return Blocks.CRIMSON_NYLIUM.getDefaultState();
            if (key == BiomeKeys.WARPED_FOREST) return Blocks.WARPED_NYLIUM.getDefaultState();
            return host;
        }
    }

    private interface MaterialSampler {
        VerticalTerrain.Context terrain();
        double material(int x, int y, int z);
    }

    /** A biome-only grid, with no density evaluation or combined sample allocation. */
    private static final class MaterialField implements MaterialSampler {
        private final VerticalTerrain.Context context;
        private final double[] points;

        MaterialField(VerticalTerrain.Context context, int height) {
            this.context = context;
            points = new double[(height / STEP + 2) * POINTS_PER_ROW];
            Arrays.fill(points, Double.NaN); // Normalized material always has a finite value.
        }

        private double point(int x, int y, int z) {
            int index = (y * 3 + z) * 3 + x;
            double value = points[index];
            if (Double.isNaN(value)) points[index] = value = context.material(x * STEP, y * STEP, z * STEP);
            return value;
        }

        @Override public VerticalTerrain.Context terrain() { return context; }
        @Override public double material(int x, int y, int z) {
            int ix = x >> 3, iy = y >> 3, iz = z >> 3;
            return Field.blend(Field.weightOffset(x, y, z),
                    point(ix, iy, iz), point(ix + 1, iy, iz),
                    point(ix, iy, iz + 1), point(ix + 1, iy, iz + 1),
                    point(ix, iy + 1, iz), point(ix + 1, iy + 1, iz),
                    point(ix, iy + 1, iz + 1), point(ix + 1, iy + 1, iz + 1));
        }
    }

    /** An aligned density grid, shared by all blocks in a chunk and independent of the physical chart. */
    private static final class Field implements MaterialSampler {
        private static final int UNDERGROUND = 1, LANDMASS = 2, MATERIAL = 4;
        private static final double[] WEIGHTS = weights();
        private final VerticalTerrain.Context context;
        private final VerticalTerrain.Sample[] points;
        private final VerticalTerrain.Sample[][] columns;
        private final int rows;
        private final NetherFloors floors;
        private int cellX = -1, cellY = -1, cellZ = -1;
        private VerticalTerrain.Sample p0, p1, p2, p3, p4, p5, p6, p7;
        private double underground, landmass, material;
        Field(VerticalTerrain.Context context, int height) {
            this(context, height, null, null, false);
        }

        Field(GenerationContext context, VerticalTerrain.Window window, int x, int y, int z, int height, VerticalTerrain.Sample[] prepared) {
            this(context, window, x, y, z, height, prepared, false);
        }

        private Field(GenerationContext context, VerticalTerrain.Window window, int x, int y, int z, int height,
                      VerticalTerrain.Sample[] prepared, boolean band) {
            this(context.extensionTerrain(x, y, z), height, prepared,
                    context.generator().extensionFlora() ? new NetherFloors(context, window, x, y, z) : null, band);
        }

        private Field(VerticalTerrain.Context context, int height, VerticalTerrain.Sample[] prepared, NetherFloors floors, boolean band) {
            this.context = context;
            this.floors = floors;
            rows = height / STEP + 2;
            // Most private regions read only some columns. A band owns just the
            // vertical strips it touches. Prepared GPU data remains chunk-local.
            if (band) {
                if (prepared != null) throw new IllegalArgumentException("Cannot use a chunk grid for a feature band");
                columns = new VerticalTerrain.Sample[OreBandGeometry.GRID_WIDTH * OreBandGeometry.GRID_WIDTH][];
                points = null;
                return;
            }
            columns = null;
            int count = rows * POINTS_PER_ROW;
            if (prepared != null && prepared.length != count) throw new IllegalArgumentException("Terrain grid has another column height");
            points = prepared == null ? new VerticalTerrain.Sample[count] : prepared;
        }
        private VerticalTerrain.Sample point(int x, int y, int z) {
            var samples = points;
            int index = (y * 3 + z) * 3 + x;
            if (columns != null) {
                int slot = z * OreBandGeometry.GRID_WIDTH + x;
                samples = columns[slot];
                if (samples == null) columns[slot] = samples = new VerticalTerrain.Sample[rows];
                index = y;
            }
            var sample = samples[index];
            if (sample == null) samples[index] = sample = context.sample(x * STEP, y * STEP, z * STEP);
            return sample;
        }
        double landmass(int x, int y, int z) { evaluate(x, y, z, LANDMASS); return landmass; }
        @Override public VerticalTerrain.Context terrain() { return context; }
        @Override public double material(int x, int y, int z) { evaluate(x, y, z, MATERIAL); return material; }

        private void selectCell(int x, int y, int z) {
            int ix = x >> 3, iy = y >> 3, iz = z >> 3;
            if (ix != cellX || iy != cellY || iz != cellZ) {
                p0 = point(ix, iy, iz); p1 = point(ix + 1, iy, iz);
                p2 = point(ix, iy, iz + 1); p3 = point(ix + 1, iy, iz + 1);
                p4 = point(ix, iy + 1, iz); p5 = point(ix + 1, iy + 1, iz);
                p6 = point(ix, iy + 1, iz + 1); p7 = point(ix + 1, iy + 1, iz + 1);
                cellX = ix; cellY = iy; cellZ = iz;
            }
        }

        private InterpolationBounds bounds(ToDoubleFunction<VerticalTerrain.Sample> component) {
            double a = component.applyAsDouble(p0), b = component.applyAsDouble(p1), c = component.applyAsDouble(p2), d = component.applyAsDouble(p3);
            double e = component.applyAsDouble(p4), f = component.applyAsDouble(p5), g = component.applyAsDouble(p6), h = component.applyAsDouble(p7);
            return InterpolationBounds.enclose(Math.min(Math.min(Math.min(a, b), Math.min(c, d)), Math.min(Math.min(e, f), Math.min(g, h))),
                    Math.max(Math.max(Math.max(a, b), Math.max(c, d)), Math.max(Math.max(e, f), Math.max(g, h))));
        }

        BlockState uniformBlock(VerticalTerrain.Profile profile, boolean below, int x, int y, int z) {
            selectCell(x, y, z);
            boolean nether = profile == VerticalTerrain.Profile.NETHER;
            var density = below || nether ? bounds(VerticalTerrain.Sample::undergroundDensity) : bounds(VerticalTerrain.Sample::landmassDensity);
            if (density.max() <= 0) return Blocks.AIR.getDefaultState();
            if (!(density.min() > 0)) return null;
            if (!below && !nether) {
                // Upper terrain looks three blocks ahead for exposed soil. The next cell must
                // prove those samples solid as well, even at the top of the destination window.
                selectCell(x, y + STEP, z);
                if (!(bounds(VerticalTerrain.Sample::landmassDensity).min() > 0)) return null;
                selectCell(x, y, z);
            }
            var material = bounds(VerticalTerrain.Sample::material);
            double cutoff = nether ? NETHER_HOST_CUTOFF : 0.30;
            if (!material.avoids(cutoff) || !material.avoids(-cutoff)) return null;
            var host = hostBlock(profile, below, material.min());
            if (floors != null && host.isOf(Blocks.NETHERRACK)) {
                // A solid cell can still expose its last row to air in the next cell.
                selectCell(x, y + STEP, z);
                if (!(bounds(VerticalTerrain.Sample::undergroundDensity).min() > 0)) return null;
            }
            return host;
        }

        private void evaluate(int x, int y, int z, int components) {
            selectCell(x, y, z);
            int offset = weightOffset(x, y, z);
            if ((components & UNDERGROUND) != 0) underground = blend(offset, p0.undergroundDensity(), p1.undergroundDensity(), p2.undergroundDensity(), p3.undergroundDensity(), p4.undergroundDensity(), p5.undergroundDensity(), p6.undergroundDensity(), p7.undergroundDensity());
            if ((components & LANDMASS) != 0) landmass = blend(offset, p0.landmassDensity(), p1.landmassDensity(), p2.landmassDensity(), p3.landmassDensity(), p4.landmassDensity(), p5.landmassDensity(), p6.landmassDensity(), p7.landmassDensity());
            if ((components & MATERIAL) != 0) material = blend(offset, p0.material(), p1.material(), p2.material(), p3.material(), p4.material(), p5.material(), p6.material(), p7.material());
        }

        private boolean airOnly(VerticalTerrain.Profile profile, VerticalTerrain.Window window, int physicalY, int localY) {
            if (!window.terrain(physicalY) || !window.terrain(physicalY + 15)) return false;
            boolean underground = window.below(physicalY) || profile == VerticalTerrain.Profile.NETHER;
            if (underground && (window.join(physicalY) != 1 || window.join(physicalY + 15) != 1)) return false;
            // Trilinear weights are nonnegative. If all bounding corners are <=0,
            // every block is AIR; native biome population still visits this section.
            for (int y = localY >> 3; y <= ((localY + 15) >> 3) + 1; y++)
                for (int z = 0; z < 3; z++) for (int x = 0; x < 3; x++) {
                    var p = point(x, y, z);
                    if (!((underground ? p.undergroundDensity() : p.landmassDensity()) <= 0)) return false;
                }
            return true;
        }

        private static int weightOffset(int x, int y, int z) {
            return (((y & 7) * STEP + (z & 7)) * STEP + (x & 7)) * 8;
        }

        private static double blend(int offset, double a, double b, double c, double d, double e, double f, double g, double h) {
            // Keep all eight scalar additions in their accepted (dy,dz,dx) order.
            double value = 0;
            value += a * WEIGHTS[offset]; value += b * WEIGHTS[offset + 1];
            value += c * WEIGHTS[offset + 2]; value += d * WEIGHTS[offset + 3];
            value += e * WEIGHTS[offset + 4]; value += f * WEIGHTS[offset + 5];
            value += g * WEIGHTS[offset + 6]; value += h * WEIGHTS[offset + 7];
            return value;
        }

        private static double[] weights() {
            double[] values = new double[STEP * STEP * STEP * 8];
            int at = 0;
            for (int y = 0; y < STEP; y++) for (int z = 0; z < STEP; z++) for (int x = 0; x < STEP; x++) {
                double fx = x / (double)STEP, fy = y / (double)STEP, fz = z / (double)STEP;
                for (int dy = 0; dy <= 1; dy++) for (int dz = 0; dz <= 1; dz++) for (int dx = 0; dx <= 1; dx++)
                    values[at++] = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
            }
            return values;
        }
    }
}
