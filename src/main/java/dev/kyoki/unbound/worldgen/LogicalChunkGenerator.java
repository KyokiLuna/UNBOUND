package dev.kyoki.unbound.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kyoki.unbound.frame.FrameState;
import dev.kyoki.unbound.frame.RebaseEngine;
import dev.kyoki.unbound.spatial.CoordinateIdentity;
import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GenerationProjection;
import dev.kyoki.unbound.spatial.FrameConstants;
import dev.kyoki.unbound.spatial.Stratum;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.SpaceId;
import dev.kyoki.unbound.pager.mc.PristineVoidChunk;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Stream;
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
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.noise.DoublePerlinNoiseSampler;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.FixedBiomeSource;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.ChunkGeneratorSettings;
import net.minecraft.world.gen.chunk.GenerationShapeConfig;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.chunk.VerticalBlockSample;
import net.minecraft.world.gen.chunk.placement.StructurePlacementCalculator;
import net.minecraft.world.gen.noise.NoiseConfig;
import net.minecraft.world.gen.noise.NoiseRouter;

/** Vanilla generation stages, with exact logical identity captured before each stage starts. */
public final class LogicalChunkGenerator extends ChunkGenerator {
    /** Content/pager revision, including exact vertical extension terrain and breakable bedrock replacements. */
    public static final int WORLDGEN_VERSION = 11;
    /** Preserve Phase 4's accepted terrain and position-derived random streams across content-only fixes. */
    public static final int ATLAS_SEED_VERSION = 2;
    private static final String IDENTITY_FIELD = "coordinate_identity";
    // DFU 6's optionalFieldOf also defaults malformed values. Only absence may select legacy here.
    private static final MapCodec<CoordinateIdentity> IDENTITY_CODEC = new MapCodec<>() {
        @Override public <T> Stream<T> keys(DynamicOps<T> ops) {
            return Stream.of(ops.createString(IDENTITY_FIELD));
        }

        @Override public <T> DataResult<CoordinateIdentity> decode(DynamicOps<T> ops, MapLike<T> input) {
            T encoded = input.get(IDENTITY_FIELD);
            if (encoded == null) return DataResult.success(CoordinateIdentity.LEGACY);
            return ops.getStringValue(encoded).flatMap(name -> {
                try {
                    return DataResult.success(CoordinateIdentity.fromName(name));
                } catch (IllegalArgumentException invalid) {
                    return DataResult.error(invalid::getMessage);
                }
            });
        }

        @Override public <T> RecordBuilder<T> encode(CoordinateIdentity identity, DynamicOps<T> ops, RecordBuilder<T> output) {
            return identity == CoordinateIdentity.LEGACY ? output : output.add(IDENTITY_FIELD, ops.createString(identity.serializedName()));
        }
    };
    // An omitted content version keeps existing save behavior. DFU optionalFieldOf also
    // swallows malformed input, which would silently change the generation algorithm.
    private static MapCodec<Boolean> version(String field, String supported) {
        return new MapCodec<>() {
            @Override public <T> Stream<T> keys(DynamicOps<T> ops) { return Stream.of(ops.createString(field)); }
            @Override public <T> DataResult<Boolean> decode(DynamicOps<T> ops, MapLike<T> input) {
                T value = input.get(field);
                if (value == null) return DataResult.success(false);
                return ops.getStringValue(value).flatMap(name -> name.equals(supported)
                        ? DataResult.success(true) : DataResult.error(() -> "Unsupported " + field + ": " + name));
            }
            @Override public <T> RecordBuilder<T> encode(Boolean enabled, DynamicOps<T> ops, RecordBuilder<T> output) {
                return enabled ? output.add(field, ops.createString(supported)) : output;
            }
        };
    }

    // Dispatch expects an inline MapCodec. Keep validation inside it to preserve saved world shapes.
    public static final Codec<LogicalChunkGenerator> CODEC = RecordCodecBuilder.<LogicalChunkGenerator>mapCodec(instance -> instance.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(LogicalChunkGenerator::serializedBiomeSource),
            ChunkGeneratorSettings.REGISTRY_CODEC.fieldOf("settings").forGetter(LogicalChunkGenerator::settings),
            Identifier.CODEC.optionalFieldOf("logical_dimension", new Identifier("unbound", "overworld")).forGetter(LogicalChunkGenerator::logicalDimension),
            Codec.STRING.optionalFieldOf("preset", "").forGetter(LogicalChunkGenerator::preset),
            Codec.BOOL.optionalFieldOf("paged_sections", false).forGetter(LogicalChunkGenerator::pagedSections),
            IDENTITY_CODEC.forGetter(LogicalChunkGenerator::coordinateIdentity),
            version("extension_generation", "fixed_v1").forGetter(generator -> generator.fixedExtensions),
            version("feature_merge", "ore_hosts_v1").forGetter(generator -> generator.checkOreHosts),
            version("checkerboard_generation", "quart_v1").forGetter(generator -> generator.checkerboardExtensions),
            SuperflatTerrain.CODEC.forGetter(generator -> Optional.ofNullable(generator.superflat)),
            version("island_biomes", "authored_v1").forGetter(LogicalChunkGenerator::authoredIslands),
            version("end_biomes", "native_v1").forGetter(generator -> generator.authoredEnd)
    ).apply(instance, LogicalChunkGenerator::new)).flatXmap(generator -> {
        if (generator.superflat != null && (!generator.preset.equals("flat") || generator.fixedExtensions
                || generator.checkerboardExtensions || generator.fixedBiome == null
                || !generator.settings.matchesKey(SuperflatTerrain.FLAT)
                || !generator.fixedBiome.equals(generator.superflat.nativeGenerator.getConfig().getBiome())))
            return DataResult.error(() -> "Superflat layers need a matching flat preset, biome and settings");
        if (generator.authoredEnd && !generator.validEndSource())
            return DataResult.error(() -> "native_v1 needs End settings and a registered fixed or direct checkerboard source without extensions");
        var islandError = generator.islandBiomeError();
        if (islandError != null) return DataResult.error(() -> islandError);
        boolean compatible = generator.verticalProfile == VerticalTerrain.Profile.OVERWORLD
                || generator.verticalProfile == VerticalTerrain.Profile.NETHER || generator.authoredIslands;
        if (generator.checkerboardExtensions && (generator.checkerboard() == null || generator.fixedExtensions
                || !compatible
                || generator.preset.equals("flat") || generator.preset.equals("debug_all_block_states")))
            return DataResult.error(() -> "quart_v1 needs a direct checkerboard and compatible terrain");
        if (generator.fixedExtensions && (generator.fixedBiome == null
                || !compatible
                || generator.preset.equals("flat") || generator.preset.equals("debug_all_block_states")))
            return DataResult.error(() -> "fixed_v1 needs a vanilla fixed biome source and compatible terrain");
        return DataResult.success(generator);
    }, DataResult::success).codec();

    private final RegistryEntry<ChunkGeneratorSettings> settings;
    private final Identifier logicalDimension;
    private final boolean packagedV11Density;
    private final NetherExtensions extensions;
    private final NetherClimate netherClimate;
    private final String preset;
    private final boolean pagedSections;
    private final CoordinateIdentity coordinateIdentity;
    private final SuperflatTerrain superflat;
    private final boolean fixedExtensions;
    private final boolean checkerboardExtensions;
    private final boolean authoredIslands;
    private final boolean authoredEnd;
    private final boolean checkOreHosts;
    private final RegistryEntry<Biome> fixedBiome;
    private final Stratum stratum;
    private final Stratum nativeStratum;
    private final VerticalTerrain.Profile verticalProfile;
    private VerticalTerrain verticalTerrain;
    private final HeightLimitView generationBand;
    private final NoiseChunkGenerator vanilla;
    private final Map<Long, LogicalNoise.Tile> tiles = new LinkedHashMap<>(16, 0.75f, true);
    private volatile ServerWorld world;
    private volatile boolean dryNativeBand;
    private volatile Bound bound;
    private volatile Placements placements;
    private volatile Features features;
    private volatile GenerationSourceRepository sourceRepository;
    private volatile GenerationContext capturedFrameContext;
    private volatile ExtensionOreGeneration extensionOres;
    private GenerationAtlas atlas;
    private RegistryWrapper<StructureSet> structureSets;
    private RegistryEntryLookup<DoublePerlinNoiseSampler.NoiseParameters> noiseParameters;
    private long generationSeed;
    private volatile Object samplingIdentity = new Object();

    private record Bound(FrameState frame, NoiseConfig noise, NoiseChunkGenerator delegate) { }
    private record Placements(FrameState frame, StructurePlacementCalculator calculator) { }
    private record Features(FrameState frame, FeatureIsolation isolation) { }

    public LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension) {
        this(source, settings, logicalDimension, "");
    }

    public LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension, String preset) {
        this(source, settings, logicalDimension, preset, false);
    }

    public LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension, String preset, boolean pagedSections) {
        this(source, settings, logicalDimension, preset, pagedSections, CoordinateIdentity.LEGACY, false, false, false);
    }

    LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension,
                                  String preset, boolean pagedSections, CoordinateIdentity coordinateIdentity,
                                  boolean fixedExtensions, boolean checkOreHosts, boolean checkerboardExtensions) {
        this(source, settings, logicalDimension, preset, pagedSections, coordinateIdentity,
                fixedExtensions, checkOreHosts, checkerboardExtensions, Optional.empty());
    }

    LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension,
                          String preset, boolean pagedSections, CoordinateIdentity coordinateIdentity, boolean fixedExtensions,
                          boolean checkOreHosts, boolean checkerboardExtensions, Optional<SuperflatTerrain> flat) {
        this(source, settings, logicalDimension, preset, pagedSections, coordinateIdentity, fixedExtensions,
                checkOreHosts, checkerboardExtensions, flat, false, false);
    }

    LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension,
                          String preset, boolean pagedSections, CoordinateIdentity coordinateIdentity, boolean fixedExtensions,
                          boolean checkOreHosts, boolean checkerboardExtensions, Optional<SuperflatTerrain> flat,
                          boolean authoredIslands, boolean authoredEnd) {
        this(source, settings, logicalDimension, preset, pagedSections, coordinateIdentity, fixedExtensions,
                checkOreHosts, checkerboardExtensions, flat, authoredIslands, authoredEnd, false, NetherExtensions.LEGACY);
    }

    private LogicalChunkGenerator(BiomeSource source, RegistryEntry<ChunkGeneratorSettings> settings, Identifier logicalDimension,
                          String preset, boolean pagedSections, CoordinateIdentity coordinateIdentity, boolean fixedExtensions,
                          boolean checkOreHosts, boolean checkerboardExtensions, Optional<SuperflatTerrain> flat,
                          boolean authoredIslands, boolean authoredEnd, boolean packagedV11Density, NetherExtensions extensions) {
        super(logicalBiomes(source, checkerboardExtensions || authoredEnd), flat.isPresent() ? flat.get()::features
                : biome -> preset.equals("flat") || preset.equals("debug_all_block_states")
                ? new net.minecraft.world.biome.GenerationSettings.Builder().build() : biome.value().getGenerationSettings());
        this.preset = preset;
        this.pagedSections = pagedSections;
        this.coordinateIdentity = coordinateIdentity;
        this.superflat = flat.orElse(null);
        this.fixedExtensions = fixedExtensions;
        this.checkerboardExtensions = checkerboardExtensions;
        this.authoredIslands = authoredIslands;
        this.authoredEnd = authoredEnd;
        this.checkOreHosts = checkOreHosts;
        this.fixedBiome = (fixedExtensions || authoredEnd || superflat != null) && source.getClass() == FixedBiomeSource.class
                ? ((FixedBiomeSource)source).getBiomeForNoiseGen(0, 0, 0) : null;
        this.settings = settings;
        this.logicalDimension = logicalDimension;
        this.packagedV11Density = packagedV11Density;
        this.extensions = java.util.Objects.requireNonNull(extensions);
        this.netherClimate = extensionForests() && !authoredExtensionBiomes()
                ? NetherClimate.capture(source) : null;
        var shape = sourceShape();
        // Vanilla Nether/End worlds are 256 blocks tall although their density/noise shape is only
        // 128. FEATURES must retain the whole native build window, including upper End-city pieces.
        int sourceHeight = settings.matchesKey(ChunkGeneratorSettings.NETHER) || settings.matchesKey(ChunkGeneratorSettings.END) ? 256 : shape.height();
        this.generationBand = HeightLimitView.create(shape.minimumY(), sourceHeight);
        this.nativeStratum = new Stratum.Band(java.math.BigInteger.valueOf(generationBand.getBottomY()), java.math.BigInteger.valueOf(generationBand.getTopY()));
        this.verticalProfile = superflat != null && superflat.empty() ? VerticalTerrain.Profile.NATIVE
                : settings.matchesKey(ChunkGeneratorSettings.END) ? VerticalTerrain.Profile.END
                : settings.matchesKey(ChunkGeneratorSettings.NETHER) ? VerticalTerrain.Profile.NETHER
                : settings.matchesKey(ChunkGeneratorSettings.AMPLIFIED) ? VerticalTerrain.Profile.AMPLIFIED
                : settings.matchesKey(ChunkGeneratorSettings.OVERWORLD) && preset.equals("normal") ? VerticalTerrain.Profile.NORMAL
                : settings.matchesKey(ChunkGeneratorSettings.OVERWORLD) || settings.matchesKey(ChunkGeneratorSettings.LARGE_BIOMES)
                        || preset.equals("flat") || preset.equals("debug_all_block_states")
                        ? VerticalTerrain.Profile.OVERWORLD : VerticalTerrain.Profile.NATIVE;
        this.stratum = verticalProfile == VerticalTerrain.Profile.NATIVE ? nativeStratum
                : superflat != null ? new Stratum.Below(java.math.BigInteger.valueOf(generationBand.getTopY()))
                : verticalProfile.stratum();
        this.vanilla = new NoiseChunkGenerator(getBiomeSource(), settings);
    }

    private static BiomeSource logicalBiomes(BiomeSource source, boolean checkerboard) {
        if (checkerboard) {
            if (source instanceof LogicalCheckerboardSource) return source;
            var adapted = LogicalCheckerboardSource.snapshot(source, false);
            return adapted == null ? source : adapted;
        }
        return source instanceof net.minecraft.world.biome.source.TheEndBiomeSource end ? new LogicalEndBiomeSource(end) : source;
    }

    private BiomeSource serializedBiomeSource() {
        return getBiomeSource() instanceof LogicalEndBiomeSource end ? end.source() : getBiomeSource();
    }

    /** Storage selects this before world construction. Never mutate a live generator or its worker caches. */
    public LogicalChunkGenerator forPackagedV11Density(boolean requested) {
        return forStorage(requested, requested ? NetherExtensions.LEGACY : extensions);
    }

    public boolean extensionGlowstone() { return extensions != NetherExtensions.LEGACY; }
    public boolean extensionSprings() { return extensions == NetherExtensions.SPRINGS || extensionFire(); }
    public boolean extensionFire() { return extensions == NetherExtensions.FIRE || extensionMushrooms(); }
    public boolean extensionMushrooms() { return extensions == NetherExtensions.MUSHROOMS || extensionFlora(); }
    public boolean extensionFlora() { return extensions == NetherExtensions.FLORA || extensionPillars(); }
    public boolean extensionPillars() { return extensions == NetherExtensions.PILLARS || extensionVines(); }
    public boolean extensionVines() { return extensions == NetherExtensions.VINES || extensionFungi(); }
    public boolean extensionFungi() { return extensions == NetherExtensions.FUNGI || extensionDeltas(); }
    public boolean extensionDeltas() { return extensions == NetherExtensions.DELTAS || extensionTwisting(); }
    public boolean extensionTwisting() { return extensions == NetherExtensions.TWISTING || extensionForests(); }
    private boolean extensionForests() { return extensions == NetherExtensions.FORESTS || extensionSupport(); }
    public boolean extensionSupport() { return extensions == NetherExtensions.SUPPORT; }
    NetherClimate netherClimate() { return netherClimate; }

    public LogicalChunkGenerator forStorage(boolean requested, NetherExtensions revision) {
        if (revision != NetherExtensions.LEGACY && (requested || verticalProfile != VerticalTerrain.Profile.NETHER))
            throw new IllegalArgumentException("Nether extensions require current Nether generation");
        if (packagedV11Density == requested && extensions == revision) return this;
        return new LogicalChunkGenerator(serializedBiomeSource(), settings, logicalDimension, preset, pagedSections,
                coordinateIdentity, fixedExtensions, checkOreHosts, checkerboardExtensions, Optional.ofNullable(superflat),
                authoredIslands, authoredEnd, requested, revision);
    }

    boolean packagedV11Density() { return packagedV11Density; }

    public static void register() {
        Registry.register(Registries.CHUNK_GENERATOR, new Identifier("unbound", "logical"), CODEC);
        Registry.register(Registries.BIOME_SOURCE, new Identifier("unbound", "logical_end"), LogicalEndBiomeSource.CODEC);
        ServerWorldEvents.LOAD.register((server, world) -> {
            if (world.getChunkManager().getChunkGenerator() instanceof LogicalChunkGenerator generator) generator.bind(world);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) LogicalCheckerboardSource.checkReload(server);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(GenerationSourceRepository::close);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(GpuTerrainQueue::retire);
    }

    public synchronized void bind(ServerWorld world) {
        if (this.world != null && this.world != world) throw new IllegalStateException("Generator shared by different live worlds");
        this.world = world;
        initializeSampling(world.getRegistryManager().getWrapperOrThrow(RegistryKeys.NOISE_PARAMETERS), world.getSeed());
        dryNativeBand = dryNativeBand(world);
        if (authoredExtensionBiomes()) extensionOres = new ExtensionOreGeneration(world, this);
        PristineVoidChunk.registerGenerator(RebaseEngine.of(world.getServer()).frameOf(world),
                WORLDGEN_VERSION, world.getBottomY(), world.getTopY(), stratum);
    }

    /** The live generator and the statistical checks use the same registry-backed sampling kernel. */
    public synchronized void initializeSampling(RegistryEntryLookup<DoublePerlinNoiseSampler.NoiseParameters> parameters, long seed) {
        this.noiseParameters = parameters;
        this.generationSeed = seed;
        var space = new SpaceId(logicalDimension.toString());
        this.atlas = new GenerationAtlas(seed, space, ATLAS_SEED_VERSION, coordinateIdentity);
        this.verticalTerrain = new VerticalTerrain(seed, space, 1, coordinateIdentity);
        this.samplingIdentity = new Object();
        this.dryNativeBand = false;
        this.capturedFrameContext = null;
        this.extensionOres = null;
        this.features = null;
        this.sourceRepository = null;
        this.bound = null;
        this.placements = null;
        this.tiles.clear();
    }

    public RegistryEntry<ChunkGeneratorSettings> settings() { return settings; }
    public Identifier logicalDimension() { return logicalDimension; }
    public String preset() { return preset; }
    public boolean pagedSections() { return pagedSections; }
    public CoordinateIdentity coordinateIdentity() { return coordinateIdentity; }
    public Stratum stratum() { return stratum; }
    public Stratum nativeStratum() { return nativeStratum; }
    SuperflatTerrain superflat() { return superflat; }
    boolean checkOreHosts() { return checkOreHosts; }
    LogicalCheckerboardSource checkerboard() {
        return getBiomeSource() instanceof LogicalCheckerboardSource source ? source : null;
    }
    boolean authoredIslands() { return authoredIslands; }

    String islandBiomeError() {
        if (!authoredIslands) return null;
        if (verticalProfile != VerticalTerrain.Profile.AMPLIFIED || superflat != null
                || fixedExtensions == checkerboardExtensions
                || (fixedExtensions ? fixedBiome == null : checkerboard() == null))
            return "authored_v1 needs Amplified terrain with a fixed or checkerboard source";
        var entries = fixedExtensions ? List.of(fixedBiome) : checkerboard().distinctBiomes();
        for (var biome : entries) {
            if (biome.getKey().isEmpty()) return "Island biome has no registered key";
            if (VerticalTerrainGeneration.islandBiome(biome) == null)
                return "No island surface and decoration adapter for " + biome.getKey().orElseThrow().getValue();
        }
        return null;
    }

    private boolean validEndSource() {
        if (verticalProfile != VerticalTerrain.Profile.END || superflat != null || !preset.isEmpty()
                || authoredIslands || fixedExtensions || checkerboardExtensions) return false;
        return checkerboard() != null || fixedBiome != null && fixedBiome.getKey().isPresent()
                && !fixedBiome.matchesKey(net.minecraft.world.biome.BiomeKeys.THE_VOID);
    }

    boolean authoredColumnBiomes() { return fixedExtensions || checkerboardExtensions || authoredEnd; }
    boolean authoredExtensionBiomes() { return !authoredEnd && (fixedBiome != null || checkerboardExtensions); }

    /** The placement key used for seeding is absent for an inline ore. */
    public record ExtensionPlacement(int step, Optional<Identifier> key, boolean biomeFilter) { }

    /** Inspect the actual extension recipes without triggering discovery or retaining another copy.
     * An absent plan has not been built. A present empty list means discovery selected no features. */
    public Optional<List<ExtensionPlacement>> extensionPlacements() {
        return Optional.ofNullable(extensionOres).map(ExtensionOreGeneration::placements);
    }

    /** Explicit server-thread diagnostic. Never starts generation or builds a missing plan. */
    public synchronized Optional<ExtensionInventory> extensionInventory() {
        return Optional.ofNullable(extensionOres).map(ExtensionOreGeneration::inventory);
    }

    RegistryEntry<Biome> authoredBiome(GenerationContext context, int quartX, int quartZ) {
        return fixedBiome != null ? fixedBiome : checkerboard().sample(context, quartX, quartZ);
    }
    List<RegistryEntry<Biome>> extensionBiomes(net.minecraft.registry.Registry<Biome> registry) {
        if (authoredEnd) return List.of();
        if (netherClimate != null) return netherClimate.biomes(registry);
        if (checkerboardExtensions) return checkerboard().distinctBiomes();
        return fixedBiome == null ? VerticalTerrainGeneration.oreBiomes(verticalProfile, registry)
                : List.of(fixedBiome);
    }

    public VerticalTerrain.Profile verticalProfile() { return verticalProfile; }
    GenerationShapeConfig sourceShape() {
        return superflat != null && superflat.source != null ? superflat.source : settings.value().generationShapeConfig();
    }
    VerticalTerrain.ProjectedBand projectTerrain(ExactInteger origin) {
        return new VerticalTerrain.ProjectedBand(verticalProfile, origin,
                superflat == null ? verticalProfile.nativeBottom() : generationBand.getBottomY(),
                superflat == null ? verticalProfile.nativeTop() : generationBand.getTopY());
    }

    public VerticalTerrain.Window terrainWindow(FrameState frame, int bottom, int top) {
        return superflat == null ? VerticalTerrain.window(verticalProfile, frame.verticalOrigin(), bottom, top)
                : VerticalTerrain.window(verticalProfile, frame.verticalOrigin(), bottom, top,
                        generationBand.getBottomY(), generationBand.getTopY());
    }
    public VerticalTerrain verticalTerrain() { return verticalTerrain; }
    /** Extended terrain has no live pristine-elision proof. Only an unprojected, dry source
     * with no decoration or population can join the existing End path. */
    boolean dryNativeBand(HeightLimitView view) {
        if (verticalProfile != VerticalTerrain.Profile.NATIVE || superflat != null || pagedSections
                || view.getBottomY() != generationBand.getBottomY() || view.getTopY() != generationBand.getTopY()
                || getBiomeSource().getClass() != FixedBiomeSource.class) return false;
        var noise = settings.value();
        if (!noise.mobGenerationDisabled() || noise.hasAquifers() || noise.oreVeins()
                || noise.defaultFluid() != Blocks.AIR.getDefaultState() || noise.defaultBlock() != Blocks.STONE.getDefaultState()
                || noise.seaLevel() > view.getBottomY()) return false;
        var biome = ((FixedBiomeSource)getBiomeSource()).getBiomeForNoiseGen(0, 0, 0).value();
        var generation = biome.getGenerationSettings();
        if (!generation.getFeatures().isEmpty()) return false;
        for (var step : GenerationStep.Carver.values())
            if (generation.getCarversForStep(step).iterator().hasNext()) return false;
        return NativeStructureMetadata.supportsRawBiomePalettes(noise, List.of(biome));
    }

    public boolean pristineRegenerationProven(Chunk source) {
        // The stock End proof does not cover a new biome source's decoration or persistent data.
        return verticalProfile == VerticalTerrain.Profile.END && !authoredEnd
                || dryNativeBand && source.getStructureStarts().isEmpty() && !source.hasStructureReferences();
    }
    public HeightLimitView generationBand() { return generationBand; }
    public boolean hasSkyLight() {
        ServerWorld boundWorld = world;
        return boundWorld != null ? boundWorld.getDimension().hasSkyLight()
                : !settings.matchesKey(ChunkGeneratorSettings.NETHER) && !settings.matchesKey(ChunkGeneratorSettings.END);
    }
    public long worldSeed() { return generationSeed; }
    Object samplingIdentity() { return samplingIdentity; }
    public boolean owns(net.minecraft.world.World candidate) { return candidate != null && world == candidate; }
    @Override protected Codec<? extends ChunkGenerator> getCodec() { return CODEC; }

    private ServerWorld requireWorld() {
        ServerWorld result = world;
        if (result == null) throw new IllegalStateException("Logical generator has not been bound to its ServerWorld");
        return result;
    }

    public GenerationContext capture() {
        GenerationContext active = GenerationContext.current();
        if (active != null && active.generator() == this) return active;
        ServerWorld w = requireWorld();
        var frame = RebaseEngine.of(w.getServer()).frameOf(w);
        if (frame == null) throw new IllegalStateException("Logical generation started before frame recovery");
        return context(frame.state());
    }

    public GenerationContext context() { return capture(); }
    public GenerationContext context(FrameState frame) {
        var captured = capturedFrameContext;
        if (captured != null && captured.frame().equals(frame)) return captured;
        synchronized (this) {
            captured = capturedFrameContext;
            if (captured == null || !captured.frame().equals(frame)) {
                captured = new GenerationContext(this, frame, atlas);
                capturedFrameContext = captured;
            }
            return captured;
        }
    }

    @Override public StructurePlacementCalculator createStructurePlacementCalculator(RegistryWrapper<StructureSet> structures, NoiseConfig noise, long seed) {
        this.structureSets = structures;
        var calculator = superflat != null
                ? superflat.nativeGenerator.createStructurePlacementCalculator(structures, noise, seed)
                : super.createStructurePlacementCalculator(structures, noise, seed);
        if (calculator instanceof NativeRingSearch.Access nativeSearch) nativeSearch.unbound$deferRings();
        return calculator;
    }

    private StructurePlacementCalculator placements(GenerationContext context) {
        Placements result = placements;
        if (result != null && result.frame().equals(context.frame())) return result.calculator();
        synchronized (this) {
            result = placements;
            if (result == null || !result.frame().equals(context.frame())) {
                StructurePlacementCalculator calculator;
                if (superflat != null) {
                    calculator = superflat.nativeGenerator.createStructurePlacementCalculator(structureSets, noise(context), worldSeed());
                } else if (preset.equals("flat")) {
                    var sets = structureSets.streamEntries().filter(entry -> entry.matchesKey(net.minecraft.structure.StructureSetKeys.STRONGHOLDS)
                            || entry.matchesKey(net.minecraft.structure.StructureSetKeys.VILLAGES)).<RegistryEntry<StructureSet>>map(entry -> entry);
                    calculator = StructurePlacementCalculator.create(noise(context), worldSeed(), getBiomeSource(), sets);
                } else calculator = StructurePlacementCalculator.create(noise(context), worldSeed(), getBiomeSource(), structureSets);
                result = new Placements(context.frame(), calculator);
                placements = result;
            }
        }
        return result.calculator();
    }

    public int logicalY(FrameState frame, int physicalY) {
        return GenerationProjection.sampleY(frame.verticalOrigin(), physicalY);
    }

    private boolean voidStratum(GenerationContext context) {
        return voidStratum(context, requireWorld());
    }

    private boolean voidStratum(GenerationContext context, HeightLimitView view) {
        return !context.hasNativeBand(view.getBottomY(), view.getTopY());
    }

    private boolean sourceProjection(GenerationContext context, HeightLimitView view) {
        return CanonicalLighting.needsProjection(context, view)
                || view.getBottomY() != generationBand.getBottomY() || view.getHeight() != generationBand.getHeight();
    }

    public boolean projectedBiomes(GenerationContext context, Chunk chunk) {
        return chunk.getBlendingData() == null && !chunk.hasBelowZeroRetrogen() && projectedWindow(context, chunk);
    }

    boolean projectedWindow(GenerationContext context, HeightLimitView window) {
        return !GenerationRawSource.active() && (sourceProjection(context, window) || CanonicalLighting.extensionTerrain(context, window));
    }

    private NoiseConfig createNoise(long seed) {
        return GenerationContext.raw(() -> NoiseConfig.create(settings.value(), noiseParameters, seed));
    }

    NoiseConfig createBoundNoise(NoiseRouter router, FrameState frame) {
        ChunkGeneratorSettings runtime = shiftedSettings(router, frame);
        return GenerationContext.raw(() -> NoiseConfig.create(runtime, noiseParameters, generationSeed));
    }

    private ChunkGeneratorSettings shiftedSettings(NoiseRouter router, FrameState frame) {
        ChunkGeneratorSettings s = settings.value();
        GenerationShapeConfig shape = s.generationShapeConfig();
        int offset = GenerationProjection.verticalOffset(frame.verticalOrigin());
        // Runtime records are deliberately constructed directly: the full finite source band can extend
        // beyond the physical window and is clipped only when vanilla writes an actual chunk.
        GenerationShapeConfig shifted = new GenerationShapeConfig(shape.minimumY() - offset, shape.height(), shape.horizontalSize(), shape.verticalSize());
        return new ChunkGeneratorSettings(shifted, s.defaultBlock(), s.defaultFluid(), router,
                s.surfaceRule(), s.spawnTarget(), s.seaLevel() - offset, s.mobGenerationDisabled(), s.hasAquifers(), s.oreVeins(), s.usesLegacyRandom());
    }

    private NoiseChunkGenerator delegate(GenerationContext context) {
        noise(context);
        Bound result = bound;
        if (result.frame().equals(context.frame())) return result.delegate();
        return new NoiseChunkGenerator(getBiomeSource(), RegistryEntry.of(shiftedSettings(settings.value().noiseRouter(), context.frame())));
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
                result = new Bound(context.frame(), LogicalNoise.bind(createNoise(worldSeed()), context),
                        new NoiseChunkGenerator(getBiomeSource(), RegistryEntry.of(shiftedSettings(settings.value().noiseRouter(), context.frame()))));
                bound = result;
            }
        }
        return result.noise();
    }

    /** Admission checks may inspect a captured router without rebuilding or replacing the live cache slot. */
    boolean hasBoundRouter(GenerationContext context, NoiseRouter router) {
        Bound present = bound;
        return context.generator() == this && context.samplingIdentity() == samplingIdentity
                && present != null && present.frame().equals(context.frame())
                && present.noise().getNoiseRouter() == router;
    }

    @Override public CompletableFuture<Chunk> populateBiomes(Executor executor, NoiseConfig ignored, Blender blender, StructureAccessor structures, Chunk chunk) {
        GenerationContext context = capture();
        if (projectedBiomes(context, chunk)) {
            return CompletableFuture.supplyAsync(() -> context.call(() -> {
                isolation(context).populateBiomes(chunk, ignored.getMultiNoiseSampler());
                return chunk;
            }), context.executor(executor));
        }
        if (voidStratum(context)) {
            chunk.populateBiomes((x, y, z, sampler) -> requireWorld().getRegistryManager().get(RegistryKeys.BIOME).entryOf(net.minecraft.world.biome.BiomeKeys.THE_VOID), ignored.getMultiNoiseSampler());
            return CompletableFuture.completedFuture(chunk);
        }
        return context.call(() -> delegate(context).populateBiomes(context.executor(executor), noise(context), blender, structures, chunk));
    }

    @Override public CompletableFuture<Chunk> populateNoise(Executor executor, Blender blender, NoiseConfig ignored, StructureAccessor structures, Chunk chunk) {
        GenerationContext context = capture();
        if (projectedBiomes(context, chunk) && context.hasNativeBand(chunk.getBottomY(), chunk.getTopY())) {
            // Only this native root may wait asynchronously for an optional density grid.
            // Private children still descend inline under their existing single-flight keys.
            GenerationRawSource source = sourceRepository(context).source(requireWorld());
            return source.prepareOwnNoise(chunk, context.executor(Util.getMainWorkerExecutor()));
        }
        if (superflat != null) {
            // FlatChunkGenerator anchors layers to chunk bottom. Only the complete, untranslated
            // source band may run it. Public windows receive the same projected FEATURES as noise worlds.
            if (sourceProjection(context, chunk) || projectedBiomes(context, chunk)) return CompletableFuture.completedFuture(chunk);
            return context.call(() -> superflat.nativeGenerator.populateNoise(executor, blender, ignored, structures, chunk));
        }
        if (voidStratum(context) || sourceProjection(context, chunk) || projectedBiomes(context, chunk)) return CompletableFuture.completedFuture(chunk);
        return context.call(() -> delegate(context).populateNoise(context.executor(executor), blender, noise(context), structures, chunk));
    }

    @Override public void buildSurface(ChunkRegion region, StructureAccessor structures, NoiseConfig ignored, Chunk chunk) {
        if (superflat != null) return;
        GenerationContext context = capture();
        if (!voidStratum(context) && !sourceProjection(context, chunk) && !projectedBiomes(context, chunk)) context.run(() -> delegate(context).buildSurface(region, structures, noise(context), chunk));
    }

    @Override public void carve(ChunkRegion region, long seed, NoiseConfig ignored, BiomeAccess biomes, StructureAccessor structures, Chunk chunk, GenerationStep.Carver step) {
        if (superflat != null) return;
        GenerationContext context = capture();
        if (!voidStratum(context) && !sourceProjection(context, chunk) && !projectedBiomes(context, chunk)) {
            context.run(() -> delegate(context).carve(region, seed, noise(context), biomes, structures, chunk, step));
            if (!GenerationRawSource.active() && chunk instanceof net.minecraft.world.chunk.ProtoChunk proto) isolation(context).remember(proto);
        }
    }

    @Override public void generateFeatures(StructureWorldAccess access, Chunk chunk, StructureAccessor structures) {
        GenerationContext context = capture();
        if (!voidStratum(context)) context.run(() -> isolation(context).generate(chunk));
    }

    @Override public void addStructureReferences(StructureWorldAccess access, StructureAccessor structures, Chunk chunk) {
        GenerationContext context = capture();
        context.run(() -> {
            if (projectedBiomes(context, chunk)) isolation(context).projectStructureReferences(chunk);
            else super.addStructureReferences(access, structures, chunk);
        });
    }

    private FeatureIsolation isolation(GenerationContext context) {
        if (context.samplingIdentity() != samplingIdentity)
            throw new IllegalArgumentException("Feature context belongs to an earlier sampling lifetime");
        Features result = features;
        if (result != null && result.frame().equals(context.frame())) return result.isolation();
        synchronized (this) {
            result = features;
            if (result == null || !result.frame().equals(context.frame())) {
                result = new Features(context.frame(), new FeatureIsolation(this, requireWorld(), context));
                features = result;
            }
        }
        return result.isolation();
    }

    GenerationSourceRepository sourceRepository(GenerationContext context) {
        if (context.samplingIdentity() != samplingIdentity)
            throw new IllegalArgumentException("Source context belongs to an earlier sampling lifetime");
        GenerationSourceRepository result = sourceRepository;
        if (result != null && result.matches(context)) return result;
        synchronized (this) {
            result = sourceRepository;
            if (result == null || !result.matches(context)) {
                result = new GenerationSourceRepository(this, context);
                sourceRepository = result;
            }
        }
        return result;
    }

    void runNativeFeatures(GenerationContext context, ChunkRegion region, Chunk chunk) {
        GenerationRegion.run(region, () -> EntityGeneration.run(context, EntityGeneration.Stage.FEATURES, chunk.getPos().x, chunk.getPos().z,
                () -> super.generateFeatures(region, chunk, requireWorld().getStructureAccessor().forRegion(region))));
    }

    /** The native light initializer first completes this recipient from its private immutable recipes. */
    public void finalizeFeatures(Chunk center) {
        GenerationContext context = capture();
        finishFeatureProjection(context, center);
        finishFeatureTerrain(context, center, null);
    }

    void finishFeatureProjection(GenerationContext context, Chunk center) {
        if (!voidStratum(context)) context.run(() -> isolation(context).finish(center));
    }

    void finishFeatureTerrain(GenerationContext context, Chunk center, VerticalTerrain.Sample[] prepared) {
        finishVerticalTerrain(context, center, prepared);
        dev.kyoki.unbound.pager.mc.CanonicalSkyBoundary.prepare(requireWorld(), context, center);
    }

    /** A fresh, private destination; no live chunk future, POI publication, or entity admission occurs here. */
    public net.minecraft.world.chunk.ProtoChunk unpublishedWindow(FrameState frame, net.minecraft.util.math.ChunkPos pos, HeightLimitView height) {
        GenerationContext captured = context(frame);
        return captured.call(() -> {
            var result = unpublishedGeometry(frame, pos, height);
            if (!voidStratum(captured, height)) for (var entity : isolation(captured).population(pos.x, pos.z)) {
                var shifted = GenerationNbtProjection.entity(entity, Math.negateExact(captured.yOffset()));
                double y = shifted.getList("Pos", net.minecraft.nbt.NbtElement.DOUBLE_TYPE).getDouble(1);
                if (y >= result.getBottomY() && y < result.getTopY()) result.addEntity(shifted);
            }
            return result;
        });
    }

    /** Private geometry only: boundary preparation never starts creature population or a light solve. */
    public net.minecraft.world.chunk.ProtoChunk unpublishedGeometry(FrameState frame, net.minecraft.util.math.ChunkPos pos, HeightLimitView height) {
        GenerationContext captured = context(frame);
        return captured.call(() -> {
            var w = requireWorld();
            var biomes = w.getRegistryManager().get(RegistryKeys.BIOME);
            var result = new net.minecraft.world.chunk.ProtoChunk(pos, net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA, height, biomes, null);
            result.populateBiomes((x, y, z, sampler) -> biomes.entryOf(net.minecraft.world.biome.BiomeKeys.THE_VOID),
                    w.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
            if (!voidStratum(captured, height)) isolation(captured).finishUnpublished(result);
            finishVerticalTerrain(captured, result);
            result.setStatus(net.minecraft.world.chunk.ChunkStatus.FEATURES);
            result.setLightOn(false);
            return result;
        });
    }

    void finishVerticalTerrain(GenerationContext context, Chunk target) {
        finishVerticalTerrain(context, target, null);
    }

    private void finishVerticalTerrain(GenerationContext context, Chunk target, VerticalTerrain.Sample[] prepared) {
        var w = requireWorld();
        VerticalTerrainGeneration.apply(context, target, w.getRegistryManager().get(RegistryKeys.BIOME),
                w.getChunkManager().getNoiseConfig().getMultiNoiseSampler(), prepared);
    }

    void applyExtensionOres(GenerationContext context, Chunk chunk, VerticalTerrain.Window window) {
        // Preset/statistical samplers have no live world or finalized Fabric biome registry.
        ServerWorld boundWorld = world;
        if (boundWorld == null || !window.terrain(chunk.getBottomY()) && !window.terrain(chunk.getTopY() - 1)) return;
        var ores = extensionOres;
        if (ores == null) synchronized (this) {
            ores = extensionOres;
            if (ores == null) extensionOres = ores = new ExtensionOreGeneration(boundWorld, this);
        }
        ores.apply(context, chunk, window);
    }

    /** Private complete source columns for the real native light solve; no live neighbor state is read. */
    public Map<Long, net.minecraft.world.chunk.ProtoChunk> canonicalFeatures(int cx, int cz) {
        return isolation(capture()).canonicalNeighborhood(cx, cz);
    }

    /** Immutable source LIGHT shared with the later private population stage. */
    public CanonicalLighting.Snapshot canonicalLighting(int cx, int cz) {
        return isolation(capture()).lighting(cx, cz);
    }

    void runNativePopulation(GenerationContext context, ChunkRegion region) {
        if (superflat != null) return;
        GenerationRegion.run(region, () -> EntityGeneration.run(context, EntityGeneration.Stage.POPULATION, region.getCenterPos().x, region.getCenterPos().z,
                () -> delegate(context).populateEntities(region)));
    }

    @Override public void populateEntities(ChunkRegion region) {
        if (superflat != null) return;
        GenerationContext context = capture();
        if (voidStratum(context)) return;
        if (sourceProjection(context, region)) {
            var center = region.getCenterPos();
            Chunk target = region.getChunk(center.x, center.z);
            if (!(target instanceof net.minecraft.world.chunk.ProtoChunk proto)) throw new IllegalStateException("Population projection must precede FULL");
            for (var entity : isolation(context).population(center.x, center.z)) {
                var shifted = GenerationNbtProjection.entity(entity, -context.yOffset());
                double y = shifted.getList("Pos", net.minecraft.nbt.NbtElement.DOUBLE_TYPE).getDouble(1);
                if (y >= target.getBottomY() && y < target.getTopY()) proto.addEntity(shifted);
            }
        } else runNativePopulation(context, region);
    }

    @Override public void setStructureStarts(DynamicRegistryManager registries, StructurePlacementCalculator placement, StructureAccessor structures, Chunk chunk, StructureTemplateManager templates) {
        GenerationContext context = capture();
        if (voidStratum(context)) return;
        context.run(() -> {
            if (sourceProjection(context, chunk)) isolation(context).projectStructureStarts(chunk);
            else {
                StructurePlacementCalculator logical = placements(context);
                GenerationHeightMemo.run(context, () -> super.setStructureStarts(registries, logical, structures, chunk, templates));
            }
        });
    }

    @Override public int getHeight(int x, int z, Heightmap.Type type, HeightLimitView view, NoiseConfig ignored) {
        GenerationContext context = GenerationContext.current();
        if (context == null) context = capture();
        if (!GenerationRawSource.active()) {
            VerticalBlockSample column = getColumnSample(x, z, view, ignored);
            for (int y = view.getTopY() - 1; y >= view.getBottomY(); y--)
                if (type.getBlockPredicate().test(column.getState(y))) return y + 1;
            return view.getBottomY();
        }
        if (voidStratum(context, view)) return view.getBottomY();
        GenerationContext captured = context;
        return captured.call(() -> {
            GenerationShapeConfig shape = sourceShape();
            int bottom = GenerationProjection.physicalY(captured.frame().verticalOrigin(), shape.minimumY());
            HeightLimitView fullSourceBand = HeightLimitView.create(bottom, shape.height());
            if (superflat != null) return superflat.nativeGenerator.getHeight(x, z, type, fullSourceBand, ignored);
            var nativeGenerator = delegate(captured);
            var actualNoise = noise(captured);
            return GenerationHeightMemo.height(captured, x, z, type, view, fullSourceBand, ignored, actualNoise,
                    () -> nativeGenerator.getHeight(x, z, type, fullSourceBand, actualNoise));
        });
    }

    @Override public VerticalBlockSample getColumnSample(int x, int z, HeightLimitView view, NoiseConfig ignored) {
        GenerationContext context = GenerationContext.current();
        if (context == null) context = capture();
        GenerationContext captured = context;
        VerticalBlockSample nativeColumn = voidStratum(context, view) ? null
                : captured.call(() -> {
                    if (superflat != null) {
                        int bottom = GenerationProjection.physicalY(captured.frame().verticalOrigin(), generationBand.getBottomY());
                        return superflat.nativeGenerator.getColumnSample(x, z, HeightLimitView.create(bottom, generationBand.getHeight()), ignored);
                    }
                    var nativeGenerator = delegate(captured);
                    var actualNoise = noise(captured);
                    if (!GenerationHeightMemo.active(captured)) return nativeGenerator.getColumnSample(x, z, view, actualNoise);
                    var shape = nativeGenerator.getSettings().value().generationShapeConfig().trimHeight(view);
                    return GenerationHeightMemo.column(captured, x, z, view, shape.minimumY(), shape.height(), ignored, actualNoise,
                            () -> nativeGenerator.getColumnSample(x, z, view, actualNoise));
                });
        if (!GenerationRawSource.active()) return VerticalTerrainGeneration.column(context, x, z, view, nativeColumn);
        if (nativeColumn != null) return nativeColumn;
        BlockState[] air = new BlockState[view.getHeight()];
        java.util.Arrays.fill(air, Blocks.AIR.getDefaultState());
        return new VerticalBlockSample(view.getBottomY(), air);
    }

    @Override public void getDebugHudText(List<String> text, NoiseConfig config, BlockPos pos) { text.add("UNBOUND logical atlas v" + ATLAS_SEED_VERSION + " / content v" + WORLDGEN_VERSION); }
    @Override public int getWorldHeight() { return vanilla.getWorldHeight(); }
    // HeightContext bounds the native generator by the authored source view, never the expanded world.
    public int featureMinimumY() {
        if (superflat == null) return getMinimumY();
        int floor = Math.max(generationBand.getBottomY(), superflat.nativeGenerator.getMinimumY());
        return generationHeight(floor, floor);
    }
    public int featureHeight() {
        return superflat == null ? sourceShape().height()
                : Math.min(generationBand.getHeight(), superflat.nativeGenerator.getWorldHeight());
    }
    @Override public int getSpawnHeight(HeightLimitView world) {
        if (superflat == null) return super.getSpawnHeight(world);
        int height = superflat.nativeGenerator.getSpawnHeight(generationBand);
        return generationHeight(height, height);
    }
    @Override public int getSeaLevel() {
        if (superflat != null) {
            int sea = superflat.nativeGenerator.getSeaLevel();
            return generationHeight(sea, sea);
        }
        return generationHeight(settings.value().seaLevel(), vanilla.getSeaLevel());
    }
    @Override public int getMinimumY() {
        if (superflat != null) {
            int minimum = superflat.nativeGenerator.getMinimumY();
            return generationHeight(minimum, minimum);
        }
        return generationHeight(settings.value().generationShapeConfig().minimumY(), vanilla.getMinimumY());
    }

    private int generationHeight(int sourceY, int ordinary) {
        GenerationContext context = GenerationContext.current();
        if (context == null || context.generator() != this) return ordinary;
        if (context.canonicalY()) return sourceY;
        ServerWorld w = world;
        int bottom = w == null ? -FrameConstants.Y_WINDOW_HALF_BLOCKS : w.getBottomY();
        int top = w == null ? FrameConstants.Y_WINDOW_HALF_BLOCKS : w.getTopY();
        return context.physicalGenerationHeight(sourceY, bottom, top);
    }
}
