package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.GenerationSettings;
import net.minecraft.world.biome.SpawnSettings;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.feature.ConfiguredFeature;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.util.FeatureContext;
import net.minecraft.world.gen.structure.Structure;
import org.junit.jupiter.api.Test;

class FeatureBiomeEnumerationTest {
    @Test void actualNativeFeatureEntryEnumeratesNineBiomeViewsAndOnlyRealFeatureReadsGenerateNoise() {
        var sampling = new WorldgenSampling(0x42494f4d4553L);
        var center = new ChunkPos(-3, 2); var neighbor = new ChunkPos(-2, 2);
        var biomeRequests = new AtomicInteger(); var noiseStages = new AtomicInteger(); var features = new AtomicInteger();
        Map<Long, ProtoChunk> columns = new HashMap<>();
        var feature = new Feature<DefaultFeatureConfig>(DefaultFeatureConfig.CODEC) {
            @Override public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
                assertEquals(9, biomeRequests.get(), "the real native entry must enumerate its complete 3x3 biome neighborhood");
                assertEquals(1, noiseStages.get(), "enumeration must not run NOISE beyond the already-ready center");
                Chunk terrain = context.getWorld().getChunk(neighbor.x, neighbor.z);
                assertSame(ChunkStatus.CARVERS, terrain.getStatus());
                var marker = neighbor.getBlockPos(1, 70, 1);
                assertTrue(terrain.getBlockState(marker).isOf(Blocks.DIAMOND_BLOCK), "a real feature read must see terrain, never the biome view's AIR");
                terrain.setBlockState(marker, Blocks.GOLD_BLOCK.getDefaultState(), false);
                features.incrementAndGet();
                return true;
            }
        };
        var configured = new ConfiguredFeature<>(feature, DefaultFeatureConfig.INSTANCE);
        var placed = new PlacedFeature(RegistryEntry.of(configured), List.of());
        var settings = new GenerationSettings.Builder().feature(GenerationStep.Feature.RAW_GENERATION, RegistryEntry.of(placed)).build();
        var plains = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value();
        var biome = new Biome.Builder().temperature(.5f).downfall(.4f).effects(plains.getEffects())
                .spawnSettings(SpawnSettings.INSTANCE).generationSettings(settings).build();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        Registry.register(biomes, BiomeKeys.PLAINS, biome);
        var placedRegistry = new SimpleRegistry<PlacedFeature>(RegistryKeys.PLACED_FEATURE, Lifecycle.stable());
        Registry.register(placedRegistry, new Identifier("unbound", "biome_enumeration_probe"), placed);
        var registries = new DynamicRegistryManager.ImmutableImpl(List.of(
                new SimpleRegistry<Structure>(RegistryKeys.STRUCTURE, Lifecycle.stable()), placedRegistry));
        var generator = new NoiseChunkGenerator(new FixedBiomeSource(biomes.entryOf(BiomeKeys.PLAINS)), sampling.settings);
        var structures = new StructureAccessor(null, null, null) {
            @Override public boolean shouldGenerateStructures() { return false; }
            @Override public List<StructureStart> getStructureStarts(ChunkPos pos, java.util.function.Predicate<Structure> predicate) { return List.of(); }
        };
        java.util.function.BiFunction<Integer, Integer, ProtoChunk> biomeView = (x, z) -> columns.computeIfAbsent(ChunkPos.toLong(x, z), ignored -> {
            var chunk = chunk(new ChunkPos(x, z), biomes);
            GenerationRawSource.isolated(() -> generator.populateBiomes(Runnable::run, sampling.vanillaNoise, Blender.getNoBlending(), structures, chunk).join());
            chunk.setStatus(ChunkStatus.BIOMES);
            return chunk;
        });
        java.util.function.BiFunction<Integer, Integer, ProtoChunk> terrain = (x, z) -> {
            var chunk = biomeView.apply(x, z);
            if (chunk.getStatus() == ChunkStatus.BIOMES) {
                noiseStages.incrementAndGet();
                GenerationRawSource.isolated(() -> generator.populateNoise(Runnable::run, Blender.getNoBlending(), sampling.vanillaNoise, structures, chunk).join());
                chunk.setStatus(ChunkStatus.CARVERS);
                chunk.setBlockState(chunk.getPos().getBlockPos(1, 70, 1), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            }
            return chunk;
        };
        var readyCenter = terrain.apply(center.x, center.z);
        var world = (StructureWorldAccess)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class, FeatureBiomeView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "featureBiomes": biomeRequests.incrementAndGet(); return biomeView.apply((int)args[0], (int)args[1]);
                        case "getChunk": return terrain.apply((int)args[0], (int)args[1]);
                        case "getRegistryManager": return registries;
                        case "getBottomY": return -64;
                        case "getHeight": return 384;
                        case "getSeed": return sampling.seed;
                        case "setCurrentlyGeneratingStructureName": return null;
                        case "isValidForSetBlock": return true;
                    }
                    if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                    throw new UnsupportedOperationException("Unexpected native feature dependency: " + method);
                });
        generator.generateFeatures(world, readyCenter, structures);
        assertEquals(1, features.get()); assertEquals(9, biomeRequests.get()); assertEquals(2, noiseStages.get());
        assertEquals(9, columns.size());
        assertEquals(7, columns.values().stream().filter(chunk -> chunk.getStatus() == ChunkStatus.BIOMES).count(),
                "the seven unused neighbors must remain BIOMES, with no native terrain generation");
        assertTrue(columns.get(neighbor.toLong()).getBlockState(neighbor.getBlockPos(1, 70, 1)).isOf(Blocks.GOLD_BLOCK));
    }

    @Test void actualNativeEnumerationKeepsEveryBiomeEncounterInOrderAndVanillaUsesItsNormalChunks() throws Exception {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        var values = biomes.streamEntries().limit(12).toList();
        var center = new ChunkPos(-3, -5);
        Map<Long, ProtoChunk> full = new HashMap<>(), views = new HashMap<>();
        for (var pos : ChunkPos.stream(center, 1).toList()) {
            var source = chunk(pos, biomes);
            source.populateBiomes((x, y, z, ignored) -> values.get(Math.floorMod(3*x + 5*y + 7*z, values.size())), null);
            source.setStatus(ChunkStatus.BIOMES);
            var view = chunk(pos, biomes);
            new GenerationRawSource.BiomeSnapshot(source).projectTo(view, 0, biomes);
            view.setStatus(ChunkStatus.BIOMES);
            source.setBlockState(pos.getBlockPos(1, 70, 1), Blocks.STONE.getDefaultState(), false);
            source.setStatus(ChunkStatus.CARVERS);
            full.put(pos.toLong(), source); views.put(pos.toLong(), view);
        }
        var nativeReads = new AtomicInteger(); var biomeReads = new AtomicInteger();
        var vanilla = world(full, views, false, nativeReads, biomeReads);
        var optimized = world(full, views, true, nativeReads, biomeReads);
        var nativeOrder = new RecordingSet(); var viewOrder = new RecordingSet();
        var enumerate = ChunkGenerator.class.getDeclaredMethod("method_39787", StructureWorldAccess.class, Set.class, ChunkPos.class);
        enumerate.setAccessible(true);
        for (var pos : ChunkPos.stream(center, 1).toList()) enumerate.invoke(null, vanilla, nativeOrder, pos);
        assertEquals(9, nativeReads.get()); assertEquals(0, biomeReads.get());
        for (var pos : ChunkPos.stream(center, 1).toList()) enumerate.invoke(null, optimized, viewOrder, pos);
        assertEquals(9, nativeReads.get(), "only the exact enumeration hook may request the lightweight view");
        assertEquals(9, biomeReads.get());
        assertEquals(nativeOrder.encounters, viewOrder.encounters, "all section-level encounters, including repeats, retain native order");
        assertEquals(new ArrayList<>(nativeOrder), new ArrayList<>(viewOrder));
        assertSame(full.get(center.toLong()), optimized.getChunk(center.x, center.z), "ordinary terrain access must retain the real CARVERS chunk");
        assertEquals(10, nativeReads.get());
        assertTrue(views.values().stream().flatMap(chunk -> java.util.Arrays.stream(chunk.getSectionArray())).allMatch(ChunkSection::isEmpty));
    }

    @Test void actualNativeBiomeAccessKeepsVoronoiChoicesWithoutRequestingCarverTerrain() {
        var lookup = WorldgenSampling.registries().getWrapperOrThrow(RegistryKeys.BIOME);
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable());
        lookup.streamEntries().forEach(entry -> Registry.register(biomes, entry.registryKey(), entry.value()));
        var values = biomes.streamEntries().limit(12).toList();
        var center = new ChunkPos(-3, -5);
        Map<Long, ProtoChunk> full = new HashMap<>(), views = new HashMap<>();
        for (var pos : ChunkPos.stream(center, 1).toList()) {
            var source = chunk(pos, biomes);
            source.populateBiomes((x, y, z, ignored) -> values.get(Math.floorMod(3*x + 5*y + 7*z, values.size())), null);
            source.setStatus(ChunkStatus.BIOMES);
            var view = chunk(pos, biomes);
            new GenerationRawSource.BiomeSnapshot(source).projectTo(view, 0, biomes);
            view.setStatus(ChunkStatus.BIOMES);
            source.setBlockState(pos.getBlockPos(1, 70, 1), Blocks.DIAMOND_BLOCK.getDefaultState(), false);
            source.setStatus(ChunkStatus.CARVERS);
            full.put(pos.toLong(), source); views.put(pos.toLong(), view);
        }
        var nativeReads = new AtomicInteger(); var biomeReads = new AtomicInteger();
        var vanilla = world(full, views, false, nativeReads, biomeReads);
        var optimized = world(full, views, true, nativeReads, biomeReads);
        var actual = new ArrayList<RegistryEntry<Biome>>(); var expected = new ArrayList<RegistryEntry<Biome>>();
        for (int y : new int[]{-257, -64, -1, 0, 63, 319, 511})
            for (int dz : new int[]{-1, 0, 15, 16}) for (int dx : new int[]{-1, 0, 15, 16}) {
                var pos = new BlockPos(center.getStartX() + dx, y, center.getStartZ() + dz);
                expected.add(vanilla.getBiome(pos)); actual.add(optimized.getBiome(pos));
            }
        assertEquals(expected, actual, "native biome jitter, negative boundaries and vertical clamping retain every biome choice");
        assertEquals(expected.size(), nativeReads.get(), "only the vanilla oracle requests terrain during biome lookups");
        assertEquals(actual.size(), biomeReads.get(), "private biome lookups read their BIOMES view directly");
        int before = nativeReads.get();
        assertEquals(vanilla.getBiomeForNoiseGen(4096, -32, -4096), optimized.getBiomeForNoiseGen(4096, -32, -4096));
        assertEquals(before + 1, nativeReads.get(), "outside the private region uses the native noncreating fallback");
        assertSame(full.get(center.toLong()), optimized.getChunk(center.x, center.z));
        assertTrue(optimized.getChunk(center.x, center.z).getBlockState(center.getBlockPos(1, 70, 1)).isOf(Blocks.DIAMOND_BLOCK),
                "ordinary feature terrain access still sees the real CARVERS geometry");
    }

    private static StructureWorldAccess world(Map<Long, ProtoChunk> full, Map<Long, ProtoChunk> views, boolean optimized,
            AtomicInteger nativeReads, AtomicInteger biomeReads) {
        Class<?>[] interfaces = optimized ? new Class<?>[]{StructureWorldAccess.class, FeatureBiomeView.class} : new Class<?>[]{StructureWorldAccess.class};
        return (StructureWorldAccess)Proxy.newProxyInstance(FeatureBiomeEnumerationTest.class.getClassLoader(), interfaces, (proxy, method, args) -> {
            if (method.getName().equals("featureBiomes")) { biomeReads.incrementAndGet(); return views.get(ChunkPos.toLong((int)args[0], (int)args[1])); }
            if (method.getName().equals("getChunk")) { nativeReads.incrementAndGet(); return full.get(ChunkPos.toLong((int)args[0], (int)args[1])); }
            if (method.getName().equals("getBiomeAccess")) return new BiomeAccess((BiomeAccess.Storage)proxy, BiomeAccess.hashSeed(71));
            if (method.getName().equals("isChunkLoaded")) return views.containsKey(ChunkPos.toLong((int)args[0], (int)args[1]));
            if (method.getName().equals("getGeneratorStoredBiome")) return full.values().iterator().next().getBiomeForNoiseGen((int)args[0], (int)args[1], (int)args[2]);
            if (method.getName().equals("getBiomeForNoiseGen") && optimized)
                return FeatureBiomeView.biomeForNoiseGen((StructureWorldAccess)proxy, (int)args[0], (int)args[1], (int)args[2]);
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            throw new UnsupportedOperationException(method.toString());
        });
    }

    private static ProtoChunk chunk(ChunkPos pos, Registry<Biome> biomes) {
        return new ProtoChunk(pos, UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
    }

    private static final class RecordingSet extends LinkedHashSet<RegistryEntry<Biome>> {
        final List<RegistryEntry<Biome>> encounters = new ArrayList<>();
        @Override public boolean add(RegistryEntry<Biome> biome) { encounters.add(biome); return super.add(biome); }
    }
}
