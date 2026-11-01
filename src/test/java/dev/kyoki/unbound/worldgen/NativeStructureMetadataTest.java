package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import com.mojang.datafixers.util.Either;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.SimpleRegistry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.entry.RegistryEntryList;
import net.minecraft.structure.StructurePiecesList;
import net.minecraft.structure.StructureStart;
import net.minecraft.structure.MineshaftGenerator;
import net.minecraft.structure.pool.SinglePoolElement;
import net.minecraft.structure.pool.StructurePool;
import net.minecraft.structure.pool.StructurePoolElement;
import net.minecraft.structure.processor.StructureProcessorList;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.intprovider.IntProvider;
import net.minecraft.util.math.intprovider.IntProviderType;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.biome.GenerationSettings;
import net.minecraft.world.biome.SpawnSettings;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.blockpredicate.BlockPredicate;
import net.minecraft.world.gen.blockpredicate.BlockPredicateType;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.feature.ConfiguredFeature;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.RandomPatchFeatureConfig;
import net.minecraft.world.gen.feature.TreeFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import net.minecraft.world.gen.placementmodifier.BlockFilterPlacementModifier;
import net.minecraft.world.gen.placementmodifier.CountPlacementModifier;
import net.minecraft.world.gen.structure.MineshaftStructure;
import net.minecraft.world.gen.structure.Structure;
import net.minecraft.world.gen.structure.StructureKeys;
import net.minecraft.world.gen.StructureTerrainAdaptation;
import net.minecraft.world.gen.treedecorator.TreeDecorator;
import net.minecraft.world.gen.treedecorator.TreeDecoratorType;
import org.junit.jupiter.api.Test;

class NativeStructureMetadataTest {
    @Test void completeNativeGraphsPassButActualInlineCallbacksAndForeignStructuresFailClosed() {
        var lookup = WorldgenSampling.registries();
        var placed = lookup.getWrapperOrThrow(RegistryKeys.PLACED_FEATURE).streamEntries().map(RegistryEntry::value).toList();
        assertTrue(NativeStructureMetadata.supportsFeatures(placed), "the installed vanilla graph must remain eligible");
        var structures = lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).streamEntries().map(RegistryEntry::value).toList();
        assertTrue(NativeStructureMetadata.supportsStructures(structures));
        var pools = lookup.getWrapperOrThrow(RegistryKeys.TEMPLATE_POOL).streamEntries().map(RegistryEntry::value).toList();
        assertTrue(NativeStructureMetadata.supportsPools(pools), "all vanilla pools, including non-root template references, must remain eligible");
        var processors = RegistryEntry.of(new StructureProcessorList(List.of()));
        var customPoolElement = new SinglePoolElement(Either.left(new Identifier("minecraft", "village/plains/houses/plains_small_house_1")),
                processors, StructurePool.Projection.RIGID) { };
        var foreignPool = new StructurePool(RegistryEntry.of(pools.get(0)),
                List.of(Pair.<StructurePoolElement, Integer>of(customPoolElement, 1)));
        var allPools = new ArrayList<>(pools); allPools.add(foreignPool);
        assertFalse(NativeStructureMetadata.supportsPools(allPools),
                "an inline pool callback can use an existing native element type without belonging to a structure's root pool graph");

        var tree = (TreeFeatureConfig)placed.stream().flatMap(PlacedFeature::getDecoratedFeatures)
                .filter(feature -> feature.feature() == Feature.TREE).findFirst().orElseThrow().config();
        var decorator = new TreeDecorator() {
            @Override protected TreeDecoratorType<?> getType() { return TreeDecoratorType.LEAVE_VINE; }
            @Override public void generate(Generator generator) { }
        };
        var modified = new TreeFeatureConfig.Builder(tree.trunkProvider, tree.trunkPlacer, tree.foliageProvider,
                tree.foliagePlacer, tree.rootPlacer, tree.minimumSize).dirtProvider(tree.dirtProvider).decorators(List.of(decorator)).build();
        assertFalse(NativeStructureMetadata.supportsFeatures(List.of(new PlacedFeature(
                RegistryEntry.of(new ConfiguredFeature<>(Feature.TREE, modified)), List.of()))),
                "a custom inline decorator can use an existing native type without registering anything");
        var provider = new IntProvider() {
            @Override public int get(Random random) { return 1; }
            @Override public int getMin() { return 1; }
            @Override public int getMax() { return 1; }
            @Override public IntProviderType<?> getType() { return IntProviderType.CONSTANT; }
        };
        var inner = new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.NO_OP, DefaultFeatureConfig.INSTANCE)),
                List.of(CountPlacementModifier.of(provider)));
        var outer = new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(Feature.RANDOM_PATCH,
                new RandomPatchFeatureConfig(1, 1, 1, RegistryEntry.of(inner)))), List.of());
        assertFalse(NativeStructureMetadata.supportsFeatures(List.of(outer)), "nested inline placements must retain their provider graph");
        var predicate = new BlockPredicate() {
            @Override public boolean test(StructureWorldAccess world, BlockPos position) { return true; }
            @Override public BlockPredicateType<?> getType() { return BlockPredicateType.TRUE; }
        };
        var filtered = new PlacedFeature(inner.feature(), List.of(BlockFilterPlacementModifier.of(predicate)));
        assertFalse(NativeStructureMetadata.supportsFeatures(List.of(filtered)));

        var config = new Structure.Config(RegistryEntryList.of(lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS)),
                Map.of(), GenerationStep.Feature.UNDERGROUND_STRUCTURES, StructureTerrainAdaptation.NONE);
        var foreign = new MineshaftStructure(config, MineshaftStructure.Type.NORMAL) { };
        assertFalse(NativeStructureMetadata.supportsStructures(List.of(foreign)), "a foreign postPlace can mutate another referenced native start");
    }

    @Test void nativeRawBiomePalettesPassButInlineCarverAndSurfaceCallbacksFailClosed() {
        var lookup = WorldgenSampling.registries();
        var allBiomes = lookup.getWrapperOrThrow(RegistryKeys.BIOME).streamEntries().map(RegistryEntry::value).toList();
        var settings = lookup.getWrapperOrThrow(RegistryKeys.CHUNK_GENERATOR_SETTINGS);
        for (var key : List.of(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.OVERWORLD,
                net.minecraft.world.gen.chunk.ChunkGeneratorSettings.AMPLIFIED,
                net.minecraft.world.gen.chunk.ChunkGeneratorSettings.NETHER,
                net.minecraft.world.gen.chunk.ChunkGeneratorSettings.END))
            assertTrue(NativeStructureMetadata.supportsRawBiomePalettes(settings.getOrThrow(key).value(), allBiomes),
                    "native source callbacks must remain eligible: " + key);

        var original = settings.getOrThrow(net.minecraft.world.gen.chunk.ChunkGeneratorSettings.OVERWORLD).value();
        var caveConfig = lookup.getWrapperOrThrow(RegistryKeys.CONFIGURED_CARVER).streamEntries()
                .map(entry -> entry.value().config()).filter(net.minecraft.world.gen.carver.CaveCarverConfig.class::isInstance)
                .map(net.minecraft.world.gen.carver.CaveCarverConfig.class::cast).findFirst().orElseThrow();
        var inlineCarver = new net.minecraft.world.gen.carver.CaveCarver(net.minecraft.world.gen.carver.CaveCarverConfig.CAVE_CODEC) { };
        var generation = new GenerationSettings.Builder().carver(GenerationStep.Carver.AIR,
                RegistryEntry.of(inlineCarver.configure(caveConfig))).build();
        var plains = lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value();
        var changed = new Biome.Builder().temperature(.5f).downfall(.4f).effects(plains.getEffects())
                .spawnSettings(SpawnSettings.INSTANCE).generationSettings(generation).build();
        assertFalse(NativeStructureMetadata.supportsRawBiomePalettes(original, List.of(changed)),
                "an unregistered inline carver callback can receive the private raw chunk without changing the native type registry");

        var condition = (net.minecraft.world.gen.surfacebuilder.MaterialRules.MaterialCondition)Proxy.newProxyInstance(
                NativeStructureMetadataTest.class.getClassLoader(),
                new Class<?>[]{net.minecraft.world.gen.surfacebuilder.MaterialRules.MaterialCondition.class},
                (proxy, method, args) -> { throw new AssertionError("the guard must inspect, never execute a custom surface callback"); });
        var surface = net.minecraft.world.gen.surfacebuilder.MaterialRules.condition(condition, original.surfaceRule());
        var modified = new net.minecraft.world.gen.chunk.ChunkGeneratorSettings(original.generationShapeConfig(), original.defaultBlock(),
                original.defaultFluid(), original.noiseRouter(), surface, original.spawnTarget(), original.seaLevel(),
                original.mobGenerationDisabled(), original.hasAquifers(), original.oreVeins(), original.usesLegacyRandom());
        assertFalse(NativeStructureMetadata.supportsRawBiomePalettes(modified, allBiomes),
                "a nested custom material condition receives the source context before FEATURES and must retain merged reads");
    }

    @Test void installedNativeLoopPreservesEarlierFeaturesStructureOrderAndRandomness() {
        var sampling = new WorldgenSampling(0);
        var full = fixture(sampling); var prefix = fixture(sampling);
        GenerationContext context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        context.run(() -> full.generator.generateFeatures(full.world, full.chunk, full.structures));
        int end = NativeStructureMetadata.end(prefix.chunk);
        assertEquals(4, end, "unreferenced later registered structures cannot extend this owner's prefix");
        context.run(() -> NativeStructureMetadata.prefix(context, prefix.generator, prefix.world, end, () -> {
            prefix.generator.generateFeatures(prefix.world, prefix.chunk, prefix.structures); return null;
        }));
        assertEquals(6, full.trace.size()); assertEquals(full.trace.subList(0, 4), prefix.trace);
        assertTrue(prefix.trace.get(2).startsWith("structure:"));
        assertTrue(prefix.chunk.getBlockState(prefix.marker).isOf(Blocks.GOLD_BLOCK));
        assertTrue(full.chunk.getBlockState(full.marker).isOf(Blocks.EMERALD_BLOCK));
        assertFalse(NativeStructureMetadata.supportsFeatures(prefix.placed), "the test exercises the exact hook directly; production rejects its custom callbacks");
        assertEquals(11, NativeStructureMetadata.limit(prefix.generator, prefix.world, 11));
    }

    @Test void prefixIsConfinedToItsCapturedContextWorldAndGeneratorAndAlwaysRestores() {
        var sampling = new WorldgenSampling(0); var fixture = fixture(sampling); var other = fixture(sampling);
        var context = sampling.logical.context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var foreign = sampling.newLogicalGenerator().context(WorldgenSampling.tileFrame(BigInteger.ZERO, BigInteger.ZERO));
        var failure = new IllegalStateException("native prefix failed");
        context.run(() -> assertSame(failure, assertThrows(IllegalStateException.class, () ->
                NativeStructureMetadata.prefix(context, fixture.generator, fixture.world, 4, () -> {
                    assertEquals(4, NativeStructureMetadata.limit(fixture.generator, fixture.world, 11));
                    assertEquals(11, NativeStructureMetadata.limit(other.generator, fixture.world, 11));
                    assertEquals(11, NativeStructureMetadata.limit(fixture.generator, other.world, 11));
                    foreign.run(() -> assertEquals(11, NativeStructureMetadata.limit(fixture.generator, fixture.world, 11)));
                    NativeStructureMetadata.prefix(context, fixture.generator, fixture.world, 2, () -> {
                        assertEquals(2, NativeStructureMetadata.limit(fixture.generator, fixture.world, 11)); return null;
                    });
                    assertEquals(4, NativeStructureMetadata.limit(fixture.generator, fixture.world, 11));
                    throw failure;
                }))));
        context.run(() -> assertEquals(11, NativeStructureMetadata.limit(fixture.generator, fixture.world, 11)));
    }

    private record Fixture(NoiseChunkGenerator generator, StructureWorldAccess world, ProtoChunk chunk,
                           StructureAccessor structures, BlockPos marker, List<String> trace, List<PlacedFeature> placed) { }

    private static Fixture fixture(WorldgenSampling sampling) {
        var center = new ChunkPos(-3, 2); var marker = center.getBlockPos(1, 70, 1);
        var trace = new ArrayList<String>(); var placed = new ArrayList<PlacedFeature>();
        var settings = new GenerationSettings.Builder();
        var stages = new GenerationStep.Feature[]{GenerationStep.Feature.RAW_GENERATION, GenerationStep.Feature.LOCAL_MODIFICATIONS,
                GenerationStep.Feature.UNDERGROUND_STRUCTURES, GenerationStep.Feature.UNDERGROUND_ORES, GenerationStep.Feature.VEGETAL_DECORATION};
        for (int i = 0; i < stages.length; i++) {
            int ordinal = i;
            var feature = new Feature<DefaultFeatureConfig>(DefaultFeatureConfig.CODEC) {
                @Override public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
                    trace.add("feature" + ordinal + ":" + context.getRandom().nextLong());
                    var block = ordinal < 2 ? Blocks.DIAMOND_BLOCK : ordinal == 2 ? Blocks.GOLD_BLOCK : Blocks.EMERALD_BLOCK;
                    context.getWorld().getChunk(center.x, center.z).setBlockState(marker, block.getDefaultState(), false);
                    return true;
                }
            };
            var value = new PlacedFeature(RegistryEntry.of(new ConfiguredFeature<>(feature, DefaultFeatureConfig.INSTANCE)), List.of());
            placed.add(value); settings.feature(stages[i], RegistryEntry.of(value));
        }
        var plains = sampling.lookup.getWrapperOrThrow(RegistryKeys.BIOME).getOrThrow(BiomeKeys.PLAINS).value();
        var biome = new Biome.Builder().temperature(.5f).downfall(.4f).effects(plains.getEffects())
                .spawnSettings(SpawnSettings.INSTANCE).generationSettings(settings.build()).build();
        var biomes = new SimpleRegistry<Biome>(RegistryKeys.BIOME, Lifecycle.stable()); Registry.register(biomes, BiomeKeys.PLAINS, biome);
        var chunk = new ProtoChunk(center, UpgradeData.NO_UPGRADE_DATA, WorldgenSampling.HEIGHT, biomes, null);
        var structure = sampling.lookup.getWrapperOrThrow(RegistryKeys.STRUCTURE).getOrThrow(StructureKeys.MINESHAFT).value();
        chunk.setStructureReferences(Map.of(structure, new LongOpenHashSet(new long[]{center.toLong()})));
        var piece = new MineshaftGenerator.MineshaftCorridor(0, Random.create(19),
                new BlockBox(center.getStartX() + 1, 70, center.getStartZ() + 1,
                        center.getStartX() + 3, 72, center.getStartZ() + 14), Direction.SOUTH, MineshaftStructure.Type.NORMAL) {
            @Override public void generate(StructureWorldAccess world, StructureAccessor structures, ChunkGenerator generator,
                    Random random, BlockBox box, ChunkPos position, BlockPos pivot) {
                assertTrue(chunk.getBlockState(marker).isOf(Blocks.DIAMOND_BLOCK), "earlier configured features must execute before the structure");
                trace.add("structure:" + random.nextLong());
            }
        };
        var start = new StructureStart(structure, center, 0, new StructurePiecesList(List.of(piece)));
        var structures = new StructureAccessor(null, null, null) {
            @Override public boolean shouldGenerateStructures() { return true; }
            @Override public List<StructureStart> getStructureStarts(net.minecraft.util.math.ChunkSectionPos position, Structure requested) {
                return requested == structure ? List.of(start) : List.of();
            }
        };
        var structureRegistry = new SimpleRegistry<Structure>(RegistryKeys.STRUCTURE, Lifecycle.stable());
        Registry.register(structureRegistry, StructureKeys.MINESHAFT, structure);
        var placedRegistry = new SimpleRegistry<PlacedFeature>(RegistryKeys.PLACED_FEATURE, Lifecycle.stable());
        for (int i = 0; i < placed.size(); i++) Registry.register(placedRegistry, new Identifier("unbound", "metadata_step_" + i), placed.get(i));
        var registries = new DynamicRegistryManager.ImmutableImpl(List.of(structureRegistry, placedRegistry));
        var world = (StructureWorldAccess)Proxy.newProxyInstance(NativeStructureMetadataTest.class.getClassLoader(),
                new Class<?>[]{StructureWorldAccess.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getChunk": return chunk;
                        case "getRegistryManager": return registries;
                        case "getSeed": return sampling.seed;
                        case "getBottomY": return -64;
                        case "getHeight": return 384;
                        case "setCurrentlyGeneratingStructureName": return null;
                        case "isValidForSetBlock": return true;
                    }
                    if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                    throw new UnsupportedOperationException("Unexpected native prefix dependency: " + method);
                });
        return new Fixture(new NoiseChunkGenerator(new FixedBiomeSource(biomes.entryOf(BiomeKeys.PLAINS)), sampling.settings),
                world, chunk, structures, marker, trace, placed);
    }
}
