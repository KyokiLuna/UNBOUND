package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class VerticalTerrainInterpolationTest {
    @Test void completeBlocksBiomesAndHeightmapsMatchTheAcceptedScalarPassAcrossJoinsAndPages() {
        var biomes = biomes();
        for (String dimension : new String[]{"overworld", "amplified", "nether", "end"}) {
            var generator = generator(dimension);
            var origin = FrameState.zero(new SpaceId(generator.logicalDimension().toString())).origin();
            for (FrameState frame : new FrameState[]{new FrameState(origin, BigInteger.ZERO),
                    new FrameState(origin, BigInteger.ZERO, -1),
                    new FrameState(origin, dimension.equals("overworld") ? BigInteger.TEN.pow(100).negate() : BigInteger.TEN.pow(100))}) {
                var context = generator.context(frame);
                var sampler = generator.noise(generator.context(new FrameState(origin, BigInteger.ZERO))).getMultiNoiseSampler();
                for (boolean markers : new boolean[]{false, true}) {
                    var actual = source(biomes, markers); var expected = source(biomes, markers);
                    referenceApply(context, expected, biomes, sampler);
                    VerticalTerrainGeneration.apply(context, actual, biomes, sampler);
                    for (int section = 0; section < actual.getSectionArray().length; section++) {
                        var a = actual.getSection(section); var e = expected.getSection(section);
                        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                            assertEquals(e.getBlockState(x, y, z), a.getBlockState(x, y, z), "complete scalar block field for " + dimension);
                        for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
                            assertEquals(e.getBiome(x, y, z), a.getBiome(x, y, z), "complete scalar biome field for " + dimension);
                    }
                    for (Heightmap.Type type : Heightmap.Type.values())
                        assertArrayEquals(expected.getHeightmap(type).asLongArray(), actual.getHeightmap(type).asLongArray(), dimension + " " + type);
                }
            }
        }
    }

    @Test void unchangedNativeAirSectionsDoNotVisitEveryBlock() {
        var generator = DimensionGenerationProfileTest.generator("overworld");
        var context = generator.context(FrameState.zero(new SpaceId("unbound:overworld")));
        var biomes = biomes();
        var view = HeightLimitView.create(-64, 384);
        var sections = new CountingSection[view.countVerticalSections()];
        for (int i = 0; i < sections.length; i++) sections[i] = new CountingSection(biomes);
        var chunk = new ProtoChunk(new ChunkPos(-2, -1), UpgradeData.NO_UPGRADE_DATA, sections,
                new net.minecraft.world.tick.SimpleTickScheduler<>(), new net.minecraft.world.tick.SimpleTickScheduler<>(), view, biomes, null);
        VerticalTerrainGeneration.apply(context, chunk, biomes, generator.noise(context).getMultiNoiseSampler());
        int visits = 0;
        for (var section : sections) { visits += section.visits; assertTrue(section.isEmpty()); }
        assertEquals(0, visits, "native AIR without extension terrain or bedrock needs no section voxel scan");
    }

    @Test void optimizedInterpolationRetainsEveryReferenceDoubleIncludingNegativeTileCorners() throws Exception {
        var terrain = new VerticalTerrain(0x71ca1L, new SpaceId("unbound:overworld"), 1);
        var type = Class.forName(VerticalTerrainGeneration.class.getName() + "$Field");
        var constructor = type.getDeclaredConstructor(VerticalTerrain.Context.class, int.class);
        var evaluate = type.getDeclaredMethod("evaluate", int.class, int.class, int.class, int.class);
        var underground = type.getDeclaredField("underground"); var landmass = type.getDeclaredField("landmass");
        var material = type.getDeclaredField("material"); var mineral = type.getDeclaredField("mineral");
        constructor.setAccessible(true); evaluate.setAccessible(true);
        underground.setAccessible(true); landmass.setAccessible(true); material.setAccessible(true); mineral.setAccessible(true);
        BigInteger far = BigInteger.TEN.pow(100).multiply(BigInteger.valueOf(VerticalTerrain.TILE_BLOCKS));
        for (BigInteger base : new BigInteger[]{BigInteger.valueOf(-16), BigInteger.ZERO, far.negate(), far}) {
            var context = terrain.at(base.subtract(BigInteger.valueOf(8)), base.add(BigInteger.valueOf(7)), base.subtract(BigInteger.ONE));
            var field = constructor.newInstance(context, 64);
            var reference = new Reference(context);
            for (int y = 0; y < 67; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                evaluate.invoke(field, x, y, z, 15);
                var actual = new VerticalTerrain.Sample(underground.getDouble(field), landmass.getDouble(field), material.getDouble(field), mineral.getDouble(field));
                assertEquals(reference.sample(x, y, z), actual, "exact accepted eight-corner arithmetic");
            }
        }
    }

    private static Registry<Biome> biomes() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var registry = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(registry, entry.registryKey(), entry.value()));
        return registry;
    }

    private static LogicalChunkGenerator generator(String dimension) {
        if (!dimension.equals("amplified")) return DimensionGenerationProfileTest.generator(dimension);
        var lookup = WorldgenSampling.registries();
        var source = DimensionGenerationProfileTest.generator("overworld");
        var result = new LogicalChunkGenerator(source.getBiomeSource(),
                lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS).getOrThrow(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.AMPLIFIED),
                source.logicalDimension());
        result.initializeSampling(lookup.getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), 0x71ca1L);
        return result;
    }

    private static ProtoChunk source(Registry<Biome> biomes, boolean markers) {
        var chunk = new ProtoChunk(new ChunkPos(-3, 2), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(-128, 512), biomes, null);
        if (markers) for (int y = chunk.getBottomY(); y < chunk.getTopY(); y += 16) {
            chunk.setBlockState(chunk.getPos().getBlockPos(3, y + 1, 4), Blocks.STONE.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(4, y + 2, 5), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(5, y + 3, 6), Blocks.CAVE_AIR.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(6, y + 4, 7), Blocks.BEDROCK.getDefaultState(), false);
            chunk.setBlockState(chunk.getPos().getBlockPos(7, y + 5, 8), Blocks.WATER.getDefaultState(), false);
        }
        return chunk;
    }

    private static void referenceApply(GenerationContext context, ProtoChunk chunk, Registry<Biome> biomes,
            net.minecraft.world.biome.source.util.MultiNoiseUtil.MultiNoiseSampler sampler) {
        var generator = context.generator(); var profile = generator.verticalProfile();
        var window = VerticalTerrain.window(profile, context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY());
        var band = generator.nativeStratum().physicalBand(context.frame().verticalOrigin(), chunk.getBottomY(), chunk.getTopY());
        if (band.isEmpty() && !window.terrain(chunk.getBottomY()) && !window.terrain(chunk.getTopY() - 1)) return;
        int x0 = chunk.getPos().getStartX(), z0 = chunk.getPos().getStartZ(), bottom = chunk.getBottomY();
        var field = new Reference(generator.verticalTerrain().map(context.frame().origin(), context.frame().verticalOrigin(), x0, bottom, z0));
        int nativeBottom = band.map(b -> b.minY()).orElse(bottom), nativeTop = band.map(b -> b.maxYExclusive()).orElse(bottom);
        for (int section = 0; section < chunk.getSectionArray().length; section++) {
            var target = chunk.getSection(section); int baseY = bottom + section * 16;
            for (int y = 0; y < 16; y++) {
                int py = baseY + y;
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var before = target.getBlockState(x, y, z); var after = before;
                    if (before.isOf(Blocks.BEDROCK)) after = (profile == VerticalTerrain.Profile.NETHER ? Blocks.NETHERRACK
                            : profile == VerticalTerrain.Profile.END ? Blocks.OBSIDIAN : Blocks.DEEPSLATE).getDefaultState();
                    else if (window.terrain(py) && (py < nativeBottom || py >= nativeTop || before.isAir()))
                        after = field.block(profile, window, x, py - bottom, z, py);
                    if (before != after) target.setBlockState(x, y, z, after, false);
                }
            }
            if (window.terrain(baseY) || window.terrain(baseY + 15)) target.populateBiomes((bx, by, bz, ignored) -> {
                int py = by * 4;
                if (!window.terrain(py)) return target.getBiome(bx & 3, by & 3, bz & 3);
                double material = field.sample(bx * 4 - x0, py - bottom, bz * 4 - z0).material();
                return biomes.entryOf(profile == VerticalTerrain.Profile.NETHER
                        ? material > 0.22 ? BiomeKeys.BASALT_DELTAS : material < -0.22 ? BiomeKeys.SOUL_SAND_VALLEY : BiomeKeys.NETHER_WASTES
                        : material > 0.24 ? BiomeKeys.LUSH_CAVES : material < -0.24 ? BiomeKeys.DRIPSTONE_CAVES : BiomeKeys.DEEP_DARK);
            }, sampler, x0 / 4, baseY / 4, z0 / 4);
        }
        for (Heightmap.Type type : Heightmap.Type.values()) chunk.setHeightmap(type, new long[chunk.getHeightmap(type).asLongArray().length]);
        Heightmap.populateHeightmaps(chunk, java.util.EnumSet.allOf(Heightmap.Type.class));
    }

    private static final class CountingSection extends ChunkSection {
        int visits;
        CountingSection(Registry<Biome> biomes) { super(biomes); }
        @Override public BlockState getBlockState(int x, int y, int z) { visits++; return super.getBlockState(x, y, z); }
    }

    /** The accepted scalar interpolation, retained independently of the production fast path. */
    private static final class Reference {
        private record Point(int x, int y, int z) { }
        private final VerticalTerrain.Context context;
        private final Map<Point, VerticalTerrain.Sample> points = new HashMap<>();
        Reference(VerticalTerrain.Context context) { this.context = context; }
        private VerticalTerrain.Sample point(int x, int y, int z) {
            return points.computeIfAbsent(new Point(x, y, z), p -> context.sample(p.x() * 8, p.y() * 8, p.z() * 8));
        }
        VerticalTerrain.Sample sample(int x, int y, int z) {
            int ix = Math.floorDiv(x, 8), iy = Math.floorDiv(y, 8), iz = Math.floorDiv(z, 8);
            double fx = Math.floorMod(x, 8) / 8.0, fy = Math.floorMod(y, 8) / 8.0, fz = Math.floorMod(z, 8) / 8.0;
            double underground = 0, landmass = 0, material = 0, mineral = 0;
            for (int dy = 0; dy <= 1; dy++) for (int dz = 0; dz <= 1; dz++) for (int dx = 0; dx <= 1; dx++) {
                double weight = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
                var p = point(ix + dx, iy + dy, iz + dz);
                underground += p.undergroundDensity() * weight; landmass += p.landmassDensity() * weight;
                material += p.material() * weight; mineral += p.mineral() * weight;
            }
            return new VerticalTerrain.Sample(underground, landmass, material, mineral);
        }

        BlockState block(VerticalTerrain.Profile profile, VerticalTerrain.Window window, int x, int y, int z, int physicalY) {
            var sample = sample(x, y, z); boolean below = window.below(physicalY);
            double density = below || profile == VerticalTerrain.Profile.NETHER ? sample.undergroundDensity() : sample.landmassDensity();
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
                if (sample(x, y + 1, z).landmassDensity() <= 0) return Blocks.GRASS_BLOCK.getDefaultState();
                if (sample(x, y + 3, z).landmassDensity() <= 0) return Blocks.DIRT.getDefaultState();
            }
            if (sample.mineral() > 0.68) return (below ? Blocks.DEEPSLATE_DIAMOND_ORE : Blocks.EMERALD_ORE).getDefaultState();
            if (sample.mineral() > 0.50) return (below ? Blocks.DEEPSLATE_IRON_ORE : Blocks.IRON_ORE).getDefaultState();
            if (sample.mineral() < -0.60) return (below ? Blocks.DEEPSLATE_GOLD_ORE : Blocks.COAL_ORE).getDefaultState();
            return (sample.material() > 0.30 ? Blocks.TUFF : sample.material() < -0.30 ? Blocks.CALCITE : below ? Blocks.DEEPSLATE : Blocks.STONE).getDefaultState();
        }
    }
}
