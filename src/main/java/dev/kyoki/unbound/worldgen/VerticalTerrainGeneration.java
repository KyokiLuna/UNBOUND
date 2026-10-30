package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.util.EnumSet;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.source.util.MultiNoiseUtil;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.chunk.VerticalBlockSample;

/** Adds bounded three-dimensional extension terrain after immutable native FEATURES are projected. */
public final class VerticalTerrainGeneration {
    private static final int STEP = 8;
    private VerticalTerrainGeneration() { }

    public static void apply(GenerationContext context, Chunk chunk, Registry<Biome> biomes, MultiNoiseUtil.MultiNoiseSampler sampler) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        var window = VerticalTerrain.window(profile, context.frame().ySector(), chunk.getBottomY(), chunk.getTopY());
        if (generator.nativeStratum().physicalBand(context.frame().ySector(), chunk.getBottomY(), chunk.getTopY()).isEmpty()
                && !window.terrain(chunk.getBottomY()) && !window.terrain(chunk.getTopY() - 1)) return;
        int x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ(), bottom = chunk.getBottomY();
        Field field = new Field(generator.verticalTerrain().map(context.frame().origin(), context.frame().ySector(), x0, bottom, z0), chunk.getHeight());
        var band = generator.nativeStratum().physicalBand(context.frame().ySector(), bottom, chunk.getTopY());
        int nativeBottom = band.map(b -> b.minY()).orElse(bottom), nativeTop = band.map(b -> b.maxYExclusive()).orElse(bottom);
        for (int section = 0; section < chunk.getSectionArray().length; section++) {
            var target = chunk.getSection(section);
            int baseY = bottom + section * 16;
            for (int y = 0; y < 16; y++) {
                int physicalY = baseY + y;
                boolean extension = window.terrain(physicalY);
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    BlockState before = target.getBlockState(x, y, z), after = before;
                    if (before.isOf(Blocks.BEDROCK)) after = bedrockReplacement(profile);
                    else if (extension && (physicalY < nativeBottom || physicalY >= nativeTop || before.isAir()))
                        after = block(profile, window, field, x, physicalY - bottom, z, physicalY);
                    if (before != after) target.setBlockState(x, y, z, after, false);
                }
            }
            // Native section biomes are preserved inside the original band. Extension sections use
            // the same immutable 3D field; no noise router ever sees distant logical Y.
            if (window.terrain(baseY) || window.terrain(baseY + 15)) target.populateBiomes((bx, by, bz, ignored) -> {
                int py = by * 4;
                if (!window.terrain(py)) return target.getBiome(bx & 3, by & 3, bz & 3);
                var sample = field.sample((bx * 4) - x0, py - bottom, (bz * 4) - z0);
                return biome(profile, sample.material(), biomes);
            }, sampler, x0 / 4, baseY / 4, z0 / 4);
        }
        LogicalDebugTerrain.apply(context, chunk);
        for (Heightmap.Type type : Heightmap.Type.values())
            chunk.setHeightmap(type, new long[chunk.getHeightmap(type).asLongArray().length]);
        Heightmap.populateHeightmaps(chunk, EnumSet.allOf(Heightmap.Type.class));
        chunk.setNeedsSaving(true);
    }

    public static VerticalBlockSample column(GenerationContext context, int x, int z, HeightLimitView view, VerticalBlockSample nativeColumn) {
        var generator = context.generator();
        var profile = generator.verticalProfile();
        var window = VerticalTerrain.window(profile, context.frame().ySector(), view.getBottomY(), view.getTopY());
        var field = new Field(generator.verticalTerrain().map(context.frame().origin(), context.frame().ySector(), x, view.getBottomY(), z), view.getHeight());
        BlockState[] states = new BlockState[view.getHeight()];
        for (int y = view.getBottomY(); y < view.getTopY(); y++) {
            var state = nativeColumn == null ? Blocks.AIR.getDefaultState() : nativeColumn.getState(y);
            if (state.isOf(Blocks.BEDROCK)) state = bedrockReplacement(profile);
            else if (window.terrain(y) && state.isAir()) state = block(profile, window, field, 0, y - view.getBottomY(), 0, y);
            if (generator.preset().equals("debug_all_block_states")) {
                var floor = dev.kyoki.unbound.spatial.DebugGalleryAddress.row(context.frame().ySector(), 60, view.getBottomY(), view.getTopY());
                var gallery = dev.kyoki.unbound.spatial.DebugGalleryAddress.row(context.frame().ySector(), 70, view.getBottomY(), view.getTopY());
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

    private static BlockState block(VerticalTerrain.Profile profile, VerticalTerrain.Window window, Field field, int x, int y, int z, int physicalY) {
        var sample = field.sample(x, y, z);
        boolean below = window.below(physicalY);
        double density = below || profile == VerticalTerrain.Profile.NETHER ? sample.undergroundDensity() : sample.landmassDensity();
        // Native floor/roof joins are solid; all distant terrain uses the full coherent field.
        double join = window.join(physicalY);
        if (below || profile == VerticalTerrain.Profile.NETHER) density = 0.8 * (1 - join) + density * join;
        else density *= join;
        if (density <= 0) return Blocks.AIR.getDefaultState();
        if (profile == VerticalTerrain.Profile.NETHER) {
            if (sample.mineral() > 0.54) return Blocks.NETHER_QUARTZ_ORE.getDefaultState();
            if (sample.mineral() < -0.58) return Blocks.NETHER_GOLD_ORE.getDefaultState();
            return (sample.material() > 0.28 ? Blocks.BASALT : sample.material() < -0.28 ? Blocks.BLACKSTONE : Blocks.NETHERRACK).getDefaultState();
        }
        if (!below) {
            if (field.sample(x, y + 1, z).landmassDensity() <= 0) return Blocks.GRASS_BLOCK.getDefaultState();
            if (field.sample(x, y + 3, z).landmassDensity() <= 0) return Blocks.DIRT.getDefaultState();
        }
        if (sample.mineral() > 0.68) return (below ? Blocks.DEEPSLATE_DIAMOND_ORE : Blocks.EMERALD_ORE).getDefaultState();
        if (sample.mineral() > 0.50) return (below ? Blocks.DEEPSLATE_IRON_ORE : Blocks.IRON_ORE).getDefaultState();
        if (sample.mineral() < -0.60) return (below ? Blocks.DEEPSLATE_GOLD_ORE : Blocks.COAL_ORE).getDefaultState();
        return (sample.material() > 0.30 ? Blocks.TUFF : sample.material() < -0.30 ? Blocks.CALCITE : below ? Blocks.DEEPSLATE : Blocks.STONE).getDefaultState();
    }

    /** An aligned density grid, shared by all blocks in a chunk and independent of the physical chart. */
    private static final class Field {
        private final VerticalTerrain.Context context;
        private final VerticalTerrain.Sample[][][] points;
        Field(VerticalTerrain.Context context, int height) {
            this.context = context;
            points = new VerticalTerrain.Sample[3][height / STEP + 2][3];
        }
        private VerticalTerrain.Sample point(int x, int y, int z) {
            var sample = points[x][y][z];
            if (sample == null) points[x][y][z] = sample = context.sample(x * STEP, y * STEP, z * STEP);
            return sample;
        }
        VerticalTerrain.Sample sample(int x, int y, int z) {
            int ix = Math.floorDiv(x, STEP), iy = Math.floorDiv(y, STEP), iz = Math.floorDiv(z, STEP);
            double fx = Math.floorMod(x, STEP) / (double)STEP, fy = Math.floorMod(y, STEP) / (double)STEP, fz = Math.floorMod(z, STEP) / (double)STEP;
            double underground = 0, landmass = 0, material = 0, mineral = 0;
            for (int dy = 0; dy <= 1; dy++) for (int dz = 0; dz <= 1; dz++) for (int dx = 0; dx <= 1; dx++) {
                double weight = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
                var p = point(ix + dx, iy + dy, iz + dz);
                underground += p.undergroundDensity() * weight; landmass += p.landmassDensity() * weight;
                material += p.material() * weight; mineral += p.mineral() * weight;
            }
            return new VerticalTerrain.Sample(underground, landmass, material, mineral);
        }
    }
}
