package dev.kyoki.unbound.worldgen;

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
    private VerticalTerrainGeneration() { }

    static CompletableFuture<VerticalTerrain.Sample[]> prepare(GenerationContext context, Chunk chunk, MinecraftServer server) {
        var generator = context.generator();
        int bottom = chunk.getBottomY(), top = chunk.getTopY();
        var window = VerticalTerrain.window(generator.verticalProfile(), context.frame().verticalOrigin(), bottom, top);
        if (!window.terrain(bottom) && !window.terrain(top - 1)) return CompletableFuture.completedFuture(null);
        int x = chunk.getPos().getStartX(), z = chunk.getPos().getStartZ(), rows = chunk.getHeight() / STEP + 2;
        return GpuTerrainQueue.sample(server, () -> generator.verticalTerrain().map(context.frame().origin(),
                context.frame().verticalOrigin(), x, bottom, z).grid(0, rows));
    }

    public static void apply(GenerationContext context, Chunk chunk, Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler) {
        apply(context, chunk, biomes, sampler, null);
    }

    static void apply(GenerationContext context, Chunk chunk, Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler,
                      VerticalTerrain.Sample[] prepared) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        var window = VerticalTerrain.window(profile, context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY());
        if (!rebuildsHeightmaps(context, chunk, window)) return;
        int x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ(), bottom = chunk.getBottomY();
        Field field = window.terrain(bottom) || window.terrain(chunk.getTopY() - 1)
                ? new Field(generator.verticalTerrain().map(context.frame().origin(), context.frame().verticalOrigin(), x0, bottom, z0),
                        chunk.getHeight(), prepared) : null;
        var band = generator.nativeStratum().physicalBand(context.frame().verticalOrigin(), bottom, chunk.getTopY());
        int nativeBottom = band.map(b -> b.minY()).orElse(bottom), nativeTop = band.map(b -> b.maxYExclusive()).orElse(bottom);
        BlockState replacement = bedrockReplacement(profile);
        SectionPalette palette = null;
        for (int section = 0; section < chunk.getSectionArray().length; section++) {
            var target = chunk.getSection(section);
            int baseY = bottom + section * 16;
            boolean extensionSection = window.terrain(baseY) || window.terrain(baseY + 15);
            boolean bedrock = target.hasAny(state -> state.isOf(Blocks.BEDROCK));
            boolean visit = extensionSection || bedrock;
            if (extensionSection && !bedrock && !target.hasAny(state -> state != Blocks.AIR.getDefaultState())
                    && field.airOnly(profile, window, baseY, baseY - bottom)) visit = false;
            if (visit && !bedrock && ownsSection(chunk, target, window, baseY, nativeBottom, nativeTop)) {
                if (palette == null) palette = new SectionPalette();
                palette.reset();
                fillOwnedSection(profile, window, field, baseY, bottom, palette);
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
                        after = block(profile, field, x, physicalY - bottom, z, below, join);
                    if (before != after) target.setBlockState(x, y, z, after, false);
                }
            }
            // Native section biomes are preserved inside the original band. Extension sections use
            // the same immutable 3D field; no noise router ever sees distant logical Y.
            populateBiomes(profile, window, field, target, biomes, sampler, x0, baseY, z0, bottom);
        }
        LogicalDebugTerrain.apply(context, chunk);
        for (Heightmap.Type type : Heightmap.Type.values())
            chunk.setHeightmap(type, new long[chunk.getHeightmap(type).asLongArray().length]);
        Heightmap.populateHeightmaps(chunk, EnumSet.allOf(Heightmap.Type.class));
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

    private static void fillOwnedSection(VerticalTerrain.Profile profile, VerticalTerrain.Window window, Field field,
            int baseY, int bottom, SectionPalette palette) {
        for (int startY = 0; startY < 16; startY += STEP) {
            int firstY = baseY + startY, lastY = firstY + STEP - 1;
            boolean below = window.below(firstY);
            // Each join is monotone inside its extension strip and equals one at or beyond its plateau.
            boolean fullJoin = below == window.below(lastY) && window.join(firstY) == 1 && window.join(lastY) == 1;
            for (int startZ = 0; startZ < 16; startZ += STEP) for (int startX = 0; startX < 16; startX += STEP) {
                BlockState uniform = fullJoin ? field.uniformBlock(profile, below, startX, firstY - bottom, startZ) : null;
                if (uniform != null) {
                    palette.fillCell(startX, startY, startZ, uniform);
                    continue;
                }
                for (int dy = startY; dy < startY + STEP; dy++) {
                    int y = baseY + dy;
                    boolean rowBelow = window.below(y);
                    double join = fullJoin ? 1 : window.join(y);
                    for (int z = startZ; z < startZ + STEP; z++) for (int x = startX; x < startX + STEP; x++)
                        palette.add((dy << 8) | (z << 4) | x, block(profile, field, x, y - bottom, z, rowBelow, join));
                }
            }
        }
    }

    /** One apply-local scratch buffer; the native packed constructor copies its indices. */
    private static final class SectionPalette {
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
            return new PalettedContainer<>(Block.STATE_IDS, provider, configuration, storage, entries);
        }
    }

    /** Projection may defer its derived maps only when this exact vertical pass reaches the final rebuild. */
    static boolean rebuildsHeightmaps(GenerationContext context, Chunk chunk) {
        var window = VerticalTerrain.window(context.generator().verticalProfile(), context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY());
        return rebuildsHeightmaps(context, chunk, window);
    }

    private static boolean rebuildsHeightmaps(GenerationContext context, Chunk chunk, VerticalTerrain.Window window) {
        return context.generator().nativeStratum().physicalBand(context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY()).isPresent()
                || window.terrain(chunk.getBottomY()) || window.terrain(chunk.getTopY() - 1);
    }

    /** Completes extension biome palettes at BIOMES without sampling or mutating block terrain. */
    public static void populateBiomes(GenerationContext context, Chunk chunk, Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        int bottom = chunk.getBottomY(), x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ();
        var window = VerticalTerrain.window(profile, context.frame().verticalOrigin(), bottom, chunk.getTopY());
        if (!window.terrain(bottom) && !window.terrain(chunk.getTopY() - 1)) return;
        var field = new Field(generator.verticalTerrain().map(context.frame().origin(), context.frame().verticalOrigin(), x0, bottom, z0), chunk.getHeight());
        for (int section = 0; section < chunk.getSectionArray().length; section++)
            populateBiomes(profile, window, field, chunk.getSection(section), biomes, sampler, x0, bottom + section * 16, z0, bottom);
    }

    /** A runtime quart-cell lookup uses the same aligned eight-corner field as generated palettes. */
    static RegistryEntry<Biome> extensionBiome(GenerationContext context, int x, int y, int z, Registry<Biome> biomes) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        var window = VerticalTerrain.window(profile, context.frame().verticalOrigin(), y, Math.addExact(y, 1));
        if (!window.terrain(y)) return null;
        int baseX = Math.floorDiv(x, STEP) * STEP, baseY = Math.floorDiv(y, STEP) * STEP, baseZ = Math.floorDiv(z, STEP) * STEP;
        var field = new Field(generator.verticalTerrain().map(context.frame().origin(), context.frame().verticalOrigin(), baseX, baseY, baseZ), STEP);
        return biome(profile, field.material(x - baseX, y - baseY, z - baseZ), biomes);
    }

    private static void populateBiomes(VerticalTerrain.Profile profile, VerticalTerrain.Window window, Field field, ChunkSection target,
            Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler, int x0, int baseY, int z0, int bottom) {
        if (!window.terrain(baseY) && !window.terrain(baseY + 15)) return;
        target.populateBiomes((bx, by, bz, ignored) -> {
            int py = by * 4;
            if (!window.terrain(py)) return target.getBiome(bx & 3, by & 3, bz & 3);
            return biome(profile, field.material(bx * 4 - x0, py - bottom, bz * 4 - z0), biomes);
        }, sampler, x0 / 4, baseY / 4, z0 / 4);
    }

    public static VerticalBlockSample column(GenerationContext context, int x, int z, HeightLimitView view, VerticalBlockSample nativeColumn) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        var window = VerticalTerrain.window(profile, context.frame().verticalOrigin(), view.getBottomY(), view.getTopY());
        var field = window.terrain(view.getBottomY()) || window.terrain(view.getTopY() - 1)
                ? new Field(generator.verticalTerrain().map(context.frame().origin(), context.frame().verticalOrigin(), x, view.getBottomY(), z), view.getHeight()) : null;
        BlockState[] states = new BlockState[view.getHeight()];
        for (int y = view.getBottomY(); y < view.getTopY(); y++) {
            var state = nativeColumn == null ? Blocks.AIR.getDefaultState() : nativeColumn.getState(y);
            if (state.isOf(Blocks.BEDROCK)) state = bedrockReplacement(profile);
            else if (window.terrain(y) && state.isAir()) state = block(profile, field, 0, y - view.getBottomY(), 0, window.below(y), window.join(y));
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

    static BlockState bedrockReplacement(VerticalTerrain.Profile profile) {
        return (profile == VerticalTerrain.Profile.NETHER ? Blocks.NETHERRACK : profile == VerticalTerrain.Profile.END ? Blocks.OBSIDIAN : Blocks.DEEPSLATE).getDefaultState();
    }

    private static RegistryEntry<Biome> biome(VerticalTerrain.Profile profile, double material, Registry<Biome> biomes) {
        if (profile == VerticalTerrain.Profile.NETHER)
            return biomes.entryOf(material > 0.22 ? BiomeKeys.BASALT_DELTAS : material < -0.22 ? BiomeKeys.SOUL_SAND_VALLEY : BiomeKeys.NETHER_WASTES);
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
        // AIR and exposed soil need no mineral/material interpolation. Restore the
        // original cell after the surface probes before evaluating these components.
        field.evaluate(x, y, z, Field.MATERIAL | Field.MINERAL);
        return solidBlock(profile, below, field.material, field.mineral);
    }

    private static BlockState solidBlock(VerticalTerrain.Profile profile, boolean below, double material, double mineral) {
        if (profile == VerticalTerrain.Profile.NETHER) {
            if (mineral > 0.54) return Blocks.NETHER_QUARTZ_ORE.getDefaultState();
            if (mineral < -0.58) return Blocks.NETHER_GOLD_ORE.getDefaultState();
            return (material > 0.28 ? Blocks.BASALT : material < -0.28 ? Blocks.BLACKSTONE : Blocks.NETHERRACK).getDefaultState();
        }
        if (mineral > 0.68) return (below ? Blocks.DEEPSLATE_DIAMOND_ORE : Blocks.EMERALD_ORE).getDefaultState();
        if (mineral > 0.50) return (below ? Blocks.DEEPSLATE_IRON_ORE : Blocks.IRON_ORE).getDefaultState();
        if (mineral < -0.60) return (below ? Blocks.DEEPSLATE_GOLD_ORE : Blocks.COAL_ORE).getDefaultState();
        return (material > 0.30 ? Blocks.TUFF : material < -0.30 ? Blocks.CALCITE : below ? Blocks.DEEPSLATE : Blocks.STONE).getDefaultState();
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

    /** An aligned density grid, shared by all blocks in a chunk and independent of the physical chart. */
    private static final class Field {
        private static final int UNDERGROUND = 1, LANDMASS = 2, MATERIAL = 4, MINERAL = 8;
        private static final double[] WEIGHTS = weights();
        private final VerticalTerrain.Context context;
        private final VerticalTerrain.Sample[] points;
        private int cellX = -1, cellY = -1, cellZ = -1;
        private VerticalTerrain.Sample p0, p1, p2, p3, p4, p5, p6, p7;
        private double underground, landmass, material, mineral;
        Field(VerticalTerrain.Context context, int height) {
            this(context, height, null);
        }

        Field(VerticalTerrain.Context context, int height, VerticalTerrain.Sample[] prepared) {
            this.context = context;
            int count = (height / STEP + 2) * 9;
            if (prepared != null && prepared.length != count) throw new IllegalArgumentException("Terrain grid has another column height");
            points = prepared == null ? new VerticalTerrain.Sample[count] : prepared;
        }
        private VerticalTerrain.Sample point(int x, int y, int z) {
            int index = (y * 3 + z) * 3 + x;
            var sample = points[index];
            if (sample == null) points[index] = sample = context.sample(x * STEP, y * STEP, z * STEP);
            return sample;
        }
        double landmass(int x, int y, int z) { evaluate(x, y, z, LANDMASS); return landmass; }
        double material(int x, int y, int z) { evaluate(x, y, z, MATERIAL); return material; }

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
            var mineral = bounds(VerticalTerrain.Sample::mineral);
            if (nether ? !mineral.avoids(0.54) || !mineral.avoids(-0.58)
                    : !mineral.avoids(0.68) || !mineral.avoids(0.50) || !mineral.avoids(-0.60)) return null;
            var material = bounds(VerticalTerrain.Sample::material);
            double cutoff = nether ? 0.28 : 0.30;
            if (!material.avoids(cutoff) || !material.avoids(-cutoff)) return null;
            return solidBlock(profile, below, material.min(), mineral.min());
        }

        private void evaluate(int x, int y, int z, int components) {
            selectCell(x, y, z);
            int offset = (((y & 7) * STEP + (z & 7)) * STEP + (x & 7)) * 8;
            if ((components & UNDERGROUND) != 0) underground = blend(offset, p0.undergroundDensity(), p1.undergroundDensity(), p2.undergroundDensity(), p3.undergroundDensity(), p4.undergroundDensity(), p5.undergroundDensity(), p6.undergroundDensity(), p7.undergroundDensity());
            if ((components & LANDMASS) != 0) landmass = blend(offset, p0.landmassDensity(), p1.landmassDensity(), p2.landmassDensity(), p3.landmassDensity(), p4.landmassDensity(), p5.landmassDensity(), p6.landmassDensity(), p7.landmassDensity());
            if ((components & MATERIAL) != 0) material = blend(offset, p0.material(), p1.material(), p2.material(), p3.material(), p4.material(), p5.material(), p6.material(), p7.material());
            if ((components & MINERAL) != 0) mineral = blend(offset, p0.mineral(), p1.mineral(), p2.mineral(), p3.mineral(), p4.mineral(), p5.mineral(), p6.mineral(), p7.mineral());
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
