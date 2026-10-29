package dev.kyoki.unbound.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kyoki.unbound.frame.FrameRegistry;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.pager.mc.PristineVoidChunk;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryEntryLookup;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.StructureSet;
import net.minecraft.structure.StructureTemplateManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.VerticalBlockSample;
import net.minecraft.world.gen.chunk.placement.StructurePlacementCalculator;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;

/** Vanilla generation stages, with exact logical identity captured before each stage starts. */
public final class LogicalChunkGenerator extends ChunkGenerator {
    public static final int WORLDGEN_VERSION = 2;
    public static final Codec<LogicalChunkGenerator> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(LogicalChunkGenerator::getBiomeSource),
            ChunkGeneratorSettings.REGISTRY_CODEC.fieldOf("settings").forGetter(LogicalChunkGenerator::settings),
            Identifier.CODEC.optionalFieldOf("logical_dimension", new Identifier("unbound", "overworld")).forGetter(LogicalChunkGenerator::logicalDimension)
    ).apply(instance, LogicalChunkGenerator::new));

    private final RegistryEntry<ChunkGeneratorSettings> settings;
    private final Identifier logicalDimension;
    private final NoiseChunkGenerator vanilla;
    private final Map<Long, LogicalNoise.Tile> tiles = new LinkedHashMap<>(16, 0.75f, true);
    private volatile ServerWorld world;
    private volatile Bound bound;
    private volatile Placements placements;
    private GenerationAtlas atlas;
    private RegistryWrapper<StructureSet> structureSets;
    private RegistryEntryLookup<DoublePerlinNoiseSampler.NoiseParameters> noiseParameters;
    private long generationSeed;

    private record Bound(FrameState frame, NoiseConfig noise) { }
    private record Placements(FrameState frame, StructurePlacementCalculator calculator) { }

    public LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension) {
        super(source);
        this.settings = settings;
        this.logicalDimension = logicalDimension;
        this.vanilla = new NoiseChunkGenerator(source, settings);
    }

    public static void register() {
        Registry.register(Registries.CHUNK_GENERATOR, new Identifier("unbound", "logical"), CODEC);
        ServerWorldEvents.LOAD.register((server, world) -> {
            if (world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator) generator.bind(world);
        });
    }

    public synchronized void bind(ServerWorld world) {
        if (this.world != null && this.world != world) throw new IllegalStateException("Generator shared by different live worlds");
        this.world = world;
        initializeSampling(world.getRegistryManager().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), world.getSeed());
        PristineVoidChunk.registerGenerator(FrameRegistry.existing(RebaseEngine.dimensionDir(world.getServer(), world.getRegistryKey())),
                WORLDGEN_VERSION, world.getBottomY(), world.getTopY());
    }

    /** The live generator and the statistical checks use the same registry-backed sampling kernel. */
    public synchronized void initializeSampling(RegistryEntryLookup<DoublePerlinNoiseSampler.NoiseParameters> parameters, long seed) {
        this.noiseParameters = parameters;
        this.generationSeed = seed;
        this.atlas = new GenerationAtlas(seed, new SpaceId(logicalDimension.toString()), WORLDGEN_VERSION);
    }

    public RegistryEntry<ChunkGeneratorSettings> settings() { return settings; }
    public Identifier logicalDimension() { return logicalDimension; }
    public long worldSeed() { return generationSeed; }
    @Override protected Codec<? extends ChunkGenerator> getCodec() { return CODEC; }

    private ServerWorld requireWorld() {
        ServerWorld result = world;
        if (result == null) throw new IllegalStateException("Logical generator has not been bound to its ServerWorld");
        return result;
    }

    public GenerationContext capture() {
        ServerWorld w = requireWorld();
        var frame = FrameRegistry.existing(RebaseEngine.dimensionDir(w.getServer(), w.getRegistryKey()));
        if (frame == null) throw new IllegalStateException("Logical generation started before frame recovery");
        return new GenerationContext(this, frame.state(), atlas);
    }

    public GenerationContext context() { return capture(); }
    public GenerationContext context(FrameState frame) { return new GenerationContext(this, frame, atlas); }

    @Override public StructurePlacementCalculator createStructurePlacementCalculator(RegistryWrapper<StructureSet> structures, NoiseConfig noise, long seed) {
        this.structureSets = structures;
        return super.createStructurePlacementCalculator(structures, noise, seed);
    }

    private StructurePlacementCalculator placements(GenerationContext context) {
        Placements result = placements;
        if (result != null && result.frame().equals(context.frame())) return result.calculator();
        synchronized (this) {
            result = placements;
            if (result == null || !result.frame().equals(context.frame())) {
                result = new Placements(context.frame(), StructurePlacementCalculator.create(noise(context), worldSeed(), getBiomeSource(), structureSets));
                placements = result;
            }
        }
        return result.calculator();
    }

    public int logicalY(FrameState frame, int physicalY) {
        return frame.ySector().multiply(BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS)).add(BigInteger.valueOf(physicalY)).intValueExact();
    }

    private boolean voidStratum(GenerationContext context) {
        return voidStratum(context, requireWorld());
    }

    private boolean voidStratum(GenerationContext context, HeightLimitView view) {
        BigInteger offset = context.frame().ySector().multiply(BigInteger.valueOf(FrameConstants.Y_SECTOR_BLOCKS));
        return offset.add(BigInteger.valueOf(view.getBottomY())).compareTo(BigInteger.valueOf(320)) >= 0
                || offset.add(BigInteger.valueOf(view.getTopY())).compareTo(BigInteger.valueOf(-64)) <= 0;
    }

    private NoiseConfig createNoise(long seed) {
        return GenerationContext.raw(() -> NoiseConfig.create(settings.value(), noiseParameters, seed));
    }

    NoiseConfig createBoundNoise(NoiseRouter router) {
        ChunkGeneratorSettings s = settings.value();
        ChunkGeneratorSettings runtime = new ChunkGeneratorSettings(s.generationShapeConfig(), s.defaultBlock(), s.defaultFluid(), router,
                s.surfaceRule(), s.spawnTarget(), s.seaLevel(), s.mobGenerationDisabled(), s.hasAquifers(), s.oreVeins(), s.usesLegacyRandom());
        return GenerationContext.raw(() -> NoiseConfig.create(runtime, noiseParameters, generationSeed));
    }

    synchronized LogicalNoise.Tile tile(long seed) {
        LogicalNoise.Tile tile = tiles.get(seed);
        if (tile == null) {
            tile = LogicalNoise.tile(createNoise(seed));
            tiles.put(seed, tile);
            if (tiles.size() > 16) tiles.remove(tiles.keySet().iterator().next());
        }
        return tile;
    }

    public NoiseConfig noise(GenerationContext context) {
        Bound result = bound;
        if (result != null && result.frame().equals(context.frame())) return result.noise();
        synchronized (this) {
            result = bound;
            if (result == null || !result.frame().equals(context.frame())) {
                result = new Bound(context.frame(), LogicalNoise.bind(createNoise(worldSeed()), context));
                bound = result;
            }
        }
        return result.noise();
    }

    @Override public CompletableFuture<Chunk> populateBiomes(Executor executor, NoiseConfig ignored, Blender blender, StructureAccessor structures, Chunk chunk) {
        GenerationContext context = capture();
        if (voidStratum(context)) {
            chunk.populateBiomes((x, y, z, sampler) -> requireWorld().getRegistryManager().get(RegistryKeys.BIOME).entryOf(net.minecraft.world.biome.BiomeKeys.THE_VOID), ignored.getMultiNoiseSampler());
            return CompletableFuture.completedFuture(chunk);
        }
        return context.call(() -> vanilla.populateBiomes(context.executor(executor), noise(context), blender, structures, chunk));
    }

    @Override public CompletableFuture<Chunk> populateNoise(Executor executor, Blender blender, NoiseConfig ignored, StructureAccessor structures, Chunk chunk) {
        GenerationContext context = capture();
        if (voidStratum(context)) return CompletableFuture.completedFuture(chunk);
        return context.call(() -> vanilla.populateNoise(context.executor(executor), blender, noise(context), structures, chunk));
    }

    @Override public void buildSurface(ChunkRegion region, StructureAccessor structures, NoiseConfig ignored, Chunk chunk) {
        GenerationContext context = capture();
        if (!voidStratum(context)) context.run(() -> vanilla.buildSurface(region, structures, noise(context), chunk));
    }

    @Override public void carve(ChunkRegion region, long seed, NoiseConfig ignored, BiomeAccess biomes, StructureAccessor structures, Chunk chunk, GenerationStep.Carver step) {
        GenerationContext context = capture();
        if (!voidStratum(context)) context.run(() -> vanilla.carve(region, seed, noise(context), biomes, structures, chunk, step));
    }

    @Override public void generateFeatures(StructureWorldAccess access, Chunk chunk, StructureAccessor structures) {
        GenerationContext context = capture();
        if (!voidStratum(context)) EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, chunk.getPos().x, chunk.getPos().z,
                () -> super.generateFeatures(access, chunk, structures));
    }

    @Override public void populateEntities(ChunkRegion region) {
        GenerationContext context = capture();
        if (!voidStratum(context)) EntityGeneration.run(context, EntityGeneration.Stage.POPULATION, region.getCenterPos().x, region.getCenterPos().z,
                () -> vanilla.populateEntities(region));
    }

    @Override public void setStructureStarts(DynamicRegistryManager registries, StructurePlacementCalculator placement, StructureAccessor structures, Chunk chunk, StructureTemplateManager templates) {
        GenerationContext context = capture();
        if (!voidStratum(context)) context.run(() -> {
            StructurePlacementCalculator logical = placements(context);
            super.setStructureStarts(registries, logical, structures, chunk, templates);
        });
    }

    @Override public int getHeight(int x, int z, Heightmap.Type type, HeightLimitView view, NoiseConfig ignored) {
        GenerationContext context = GenerationContext.current();
        if (context == null) context = capture();
        if (voidStratum(context, view)) return view.getBottomY();
        GenerationContext captured = context;
        return captured.call(() -> vanilla.getHeight(x, z, type, view, noise(captured)));
    }

    @Override public VerticalBlockSample getColumnSample(int x, int z, HeightLimitView view, NoiseConfig ignored) {
        GenerationContext context = GenerationContext.current();
        if (context == null) context = capture();
        if (voidStratum(context, view)) {
            BlockState[] air = new BlockState[view.getHeight()];
            java.util.Arrays.fill(air, Blocks.AIR.getDefaultState());
            return new VerticalBlockSample(view.getBottomY(), air);
        }
        GenerationContext captured = context;
        return captured.call(() -> vanilla.getColumnSample(x, z, view, noise(captured)));
    }

    @Override public void getDebugHudText(List<String> text, NoiseConfig config, BlockPos pos) { text.add("UNBOUND logical atlas v" + WORLDGEN_VERSION); }
    @Override public int getWorldHeight() { return vanilla.getWorldHeight(); }
    @Override public int getSeaLevel() { return vanilla.getSeaLevel(); }
    @Override public int getMinimumY() { return vanilla.getMinimumY(); }
}
