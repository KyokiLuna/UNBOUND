package dev.kyoki.unbound.worldgen;

import dev.kyoki.unbound.spatial.ExactInteger;
import dev.kyoki.unbound.spatial.GridMath;
import dev.kyoki.unbound.spatial.GenerationAtlas;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.Set;
import java.util.stream.Stream;
import java.util.function.Supplier;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.Fluids;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.math.random.Xoroshiro128PlusPlusRandom;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.FeaturePlacementContext;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.PlacedFeature;
import net.minecraft.world.gen.feature.util.PlacedFeatureIndexer;
import net.minecraft.world.gen.placementmodifier.PlacementModifier;
import net.minecraft.world.gen.placementmodifier.PlacementModifierType;

/** Verified native features evaluated once per exact extension column/source-band owner. */
final class ExtensionOreGeneration {
    static final String MISSING_KEY = "missing stable placement key";
    private static final long SALT = 0x657874656e646f72L;
    // ChunkStatus.FEATURES permits writes into the eight adjacent chunks. Geometry is
    // private, so we can accept and replay those writes without asking live holders.
    private static final int WRITE_NEIGHBORS = 1;
    static final int SECTION_HALO = 16;
    private static final long CACHE_BYTES = 12L << 20;
    private static final int CACHE_ENTRIES = 2048;
    private static final BlockState AIR = Blocks.AIR.getDefaultState();

    private final ServerWorld world;
    private final LogicalChunkGenerator generator;
    private final Registry<Biome> biomes;
    private final int sourceBottom, sourceHeight;
    private final List<Recipe> recipes;
    private final boolean writesAir, vines, checkSupport;
    private final Map<Owner, CompletableFuture<OreContribution>> building = new java.util.HashMap<>();
    private final Map<Owner, OreContribution> completed = new LinkedHashMap<>(16, .75f, true);
    private long retainedBytes;

    ExtensionOreGeneration(ServerWorld world, LogicalChunkGenerator generator) {
        this.world = world;
        this.generator = generator;
        this.biomes = world.getRegistryManager().get(RegistryKeys.BIOME);
        var shape = generator.sourceShape();
        sourceBottom = shape.minimumY();
        sourceHeight = shape.height();
        recipes = discover(generator, generator.extensionBiomes(biomes), reason ->
                dev.kyoki.unbound.Unbound.LOGGER.warn("Unsupported extension placement in {}: {}",
                        world.getRegistryKey().getValue(), reason));
        vines = recipes.stream().anyMatch(Recipe::vines);
        writesAir = recipes.stream().anyMatch(Recipe::writesAir);
        checkSupport = generator.extensionSupport() && recipes.stream().anyMatch(recipe ->
                recipe.plant() == Plant.ROOTS || recipe.plant() == Plant.LAYER
                || NetherSimplePatch.ground(recipe.placed()) != null);
    }

    enum Plant { NONE, MUSHROOM, ROOTS, LAYER, FUNGUS }
    record Recipe(PlacedFeature placed, long salt, boolean biomeFilter, int step, Identifier id, Plant plant) {
        boolean vines() {
            var configured = placed.feature().value();
            return configured.feature() == Feature.WEEPING_VINES || configured.feature() == Feature.TWISTING_VINES
                    || plant == Plant.FUNGUS
                    && ((net.minecraft.world.gen.feature.HugeFungusFeatureConfig)configured.config()).hatState.isOf(Blocks.NETHER_WART_BLOCK);
        }
        boolean pool() { return placed.feature().value().feature() == Feature.DELTA_FEATURE; }
        boolean deltaLayers() { return pool() || placed.feature().value().feature() == Feature.BASALT_COLUMNS; }
        boolean writesAir() {
            var feature = placed.feature().value().feature();
            return feature == Feature.GLOWSTONE_BLOB || feature == Feature.SPRING_FEATURE
                    || feature == Feature.BASALT_PILLAR || deltaLayers() || vines() || plant != Plant.NONE || NetherSimplePatch.ground(placed) != null;
        }
        boolean mushroom() { return plant == Plant.MUSHROOM; }
        boolean scansSurface() { return deltaLayers() || mushroom() || plant == Plant.LAYER || plant == Plant.FUNGUS; }
    }

    record Rejection(int step, PlacedFeature placed, Identifier id, String reason) {
        @Override public String toString() {
            return "step " + step + " " + id + " ("
                    + net.minecraft.registry.Registries.FEATURE.getId(placed.feature().value().feature()) + "): " + reason;
        }
    }

    ExtensionInventory inventory() {
        if (!world.getServer().isOnThread()) throw new IllegalStateException("Inspect extension assignments on the server thread");
        return ExtensionInventory.capture(world.getRegistryKey().getValue().toString(), generator,
                generator.extensionBiomes(biomes), world.getRegistryManager().get(RegistryKeys.PLACED_FEATURE)
                        .streamEntries().toList(), recipes);
    }

    List<LogicalChunkGenerator.ExtensionPlacement> placements() {
        return recipes.stream().map(recipe -> new LogicalChunkGenerator.ExtensionPlacement(
                recipe.step(), java.util.Optional.ofNullable(recipe.id()), recipe.biomeFilter())).toList();
    }

    static List<Recipe> discover(LogicalChunkGenerator generator, Collection<? extends RegistryEntry<Biome>> biomeEntries) {
        return discover(generator, biomeEntries, reason -> dev.kyoki.unbound.Unbound.LOGGER.warn("{}", reason));
    }

    static List<Recipe> discover(LogicalChunkGenerator generator, Collection<? extends RegistryEntry<Biome>> biomeEntries,
                                 java.util.function.Consumer<Rejection> unsupported) {
        List<RegistryEntry<Biome>> entries = List.copyOf(biomeEntries);
        var index = PlacedFeatureIndexer.collectIndexedFeatures(entries, biome -> generator.getGenerationSettings(biome).getFeatures(), true);
        var identifiers = new java.util.HashMap<PlacedFeature, Identifier>();
        for (var biome : entries) for (var step : generator.getGenerationSettings(biome).getFeatures()) for (var reference : step)
            reference.getKey().ifPresent(key -> identifiers.putIfAbsent(reference.value(), key.getValue()));
        var result = new ArrayList<Recipe>();
        var shape = generator.sourceShape();
        int oreOrdinal = 0;
        for (int step = 0; step < index.size(); step++) for (var placed : index.get(step).features()) {
            var configured = placed.feature().value();
            Identifier id = identifiers.get(placed);
            long seed;
            var plant = Plant.NONE;
            if (configured.config() instanceof OreFeatureConfig
                    && (configured.feature() == Feature.ORE || configured.feature() == Feature.SCATTERED_ORE)) {
                // Preserve legacy inline ore streams even if patches precede them in the step.
                seed = id == null ? SALT ^ oreOrdinal : featureSalt(id);
                oreOrdinal++;
            } else {
                boolean delta = generator.extensionDeltas() && NetherDeltas.handles(configured.feature());
                boolean twisting = generator.extensionTwisting() && configured.feature() == Feature.TWISTING_VINES;
                boolean vine = generator.extensionVines() && configured.feature() == Feature.WEEPING_VINES;
                boolean pillar = generator.extensionPillars() && configured.feature() == Feature.BASALT_PILLAR;
                boolean blob = generator.extensionGlowstone() && configured.feature() == Feature.GLOWSTONE_BLOB;
                boolean spring = generator.extensionSprings() && configured.feature() == Feature.SPRING_FEATURE;
                boolean fire = generator.extensionFire() && NetherSimplePatch.ground(placed) != null;
                if (generator.extensionMushrooms() && NetherSimplePatch.mushroom(placed)) plant = Plant.MUSHROOM;
                else if (generator.extensionFlora() && NetherFlora.roots(placed)) plant = Plant.ROOTS;
                else if (generator.extensionFlora() && configured.feature() == Feature.NETHER_FOREST_VEGETATION) plant = Plant.LAYER;
                else if (generator.extensionFungi() && configured.feature() == Feature.HUGE_FUNGUS) plant = Plant.FUNGUS;
                if (!delta && !twisting && !vine && !pillar && !blob && !spring && !fire && plant == Plant.NONE && !generator.authoredExtensionBiomes()) continue;
                String rejection = id == null ? MISSING_KEY : switch (plant) {
                    case MUSHROOM -> BoundedNetherPlacement.unsupportedMushroom(placed, shape.minimumY(), shape.height(), generator.hasSkyLight());
                    case ROOTS -> NetherFlora.unsupportedRoots(placed, shape.minimumY(), shape.height());
                    case FUNGUS -> NetherFlora.unsupportedFungus(placed, shape.minimumY(), shape.height());
                    case LAYER -> NetherFlora.unsupportedLayer(placed, shape.height());
                    case NONE -> delta ? NetherDeltas.unsupported(placed, shape.minimumY(), shape.height())
                            : twisting ? BoundedNetherPlacement.unsupportedTwisting(placed, shape.minimumY(), shape.height())
                            : vine ? BoundedNetherPlacement.unsupportedVines(placed, shape.minimumY(), shape.height())
                            : pillar ? BoundedNetherPlacement.unsupportedPillar(placed, shape.minimumY(), shape.height())
                            : blob || spring || fire ? BoundedNetherPlacement.unsupported(placed, shape.minimumY(), shape.height())
                            : BoundedPatch.unsupported(placed);
                };
                if (rejection != null) {
                    unsupported.accept(new Rejection(step, placed, id, rejection));
                    continue;
                }
                seed = featureSalt(id);
            }
            long salt = seed ^ (step * 0x9e3779b97f4a7c15L);
            boolean filter = placed.placementModifiers().stream().anyMatch(m -> m.getType() == PlacementModifierType.BIOME);
            result.add(new Recipe(placed, salt, filter, step, id, plant));
        }
        return List.copyOf(result);
    }

    private static long featureSalt(Identifier key) {
        String id = key.toString();
        long h = SALT;
        for (int i = 0; i < id.length(); i++) h = (h ^ id.charAt(i)) * 0x100000001b3L;
        return h;
    }

    /**
     * Take only the bounded remainder. Named addresses use their established chart-local
     * offset, not a claim about the unknown actual digits of TREE(3).
     */
    static int bandOffset(ExactInteger y, int sourceBottom, int sourceHeight) {
        return Math.floorMod(GridMath.floorOffset(y, sourceHeight) - Math.floorMod(sourceBottom, sourceHeight), sourceHeight);
    }

    static Stream<BlockPos> positions(PlacementModifier modifier, FeaturePlacementContext context, Random random,
                                      BlockPos pos, int chartX, int chartZ) {
        var type = modifier.getType();
        if (type == PlacementModifierType.NOISE_BASED_COUNT || type == PlacementModifierType.NOISE_THRESHOLD_COUNT) {
            // AbstractCount only samples X/Z and repeats the given position. Let it see
            // the exact atlas chart, but keep actual actions in the private owner coordinates.
            return modifier.getPositions(context, random, pos.add(chartX, 0, chartZ)).map(ignored -> pos);
        }
        return modifier.getPositions(context, random, pos);
    }

    record Owner(ExactInteger x, ExactInteger y, ExactInteger z) { }
    static Owner owner(GenerationContext context, int x, ExactInteger y, int z) {
        var origin = context.chunkOrigin();
        return new Owner(origin.x().add(ExactInteger.of(x)), y, origin.z().add(ExactInteger.of(z)));
    }

    static int firstBand(int aligned, int height, int claimBottom) {
        while (aligned + SECTION_HALO > claimBottom) aligned -= height;
        return aligned;
    }

    void apply(GenerationContext context, Chunk target, VerticalTerrain.Window window) {
        if (recipes.isEmpty()) return;
        int bottom = target.getBottomY(), top = target.getTopY();
        ExactInteger y0 = context.originYBlocks();
        int remainder = Math.floorMod(bandOffset(y0, sourceBottom, sourceHeight) + bottom, sourceHeight);
        // A visible plant may depend on a hidden floor or an unseen part of its strand.
        int claimBottom = vines ? bottom - (NetherVines.LENGTH - 1) : checkSupport ? bottom - 1 : bottom;
        int below = vines ? NetherVines.BELOW : SECTION_HALO;
        int first = firstBand(bottom - remainder, sourceHeight, claimBottom);
        var pos = target.getPos();
        record Band(int start, int min, int max, ExactInteger logical, OreContribution[] prepared) { }
        var bands = new ArrayList<Band>();
        var builds = new ArrayList<Runnable>();
        for (int band = first; band < top + below; band += sourceHeight) {
            int min = Math.max(claimBottom, band - below), max = Math.min(top, band + sourceHeight + SECTION_HALO);
            if (min >= max || !window.terrain(min) && !window.terrain(max - 1)) continue;
            // The native-only band's placement stage has already executed.
            var originBand = context.terrainWindow(band, band + sourceHeight);
            if (!originBand.terrain(band) && !originBand.terrain(band + sourceHeight - 1)) continue;
            // No earlier band can touch an entire section above its last writable halo row.
            // A host confined to that halo must be checked after earlier writes instead.
            int stableMin = Math.max(bottom, (band + SECTION_HALO + 15) & ~15);
            // Glowstone can enter an all-air recipient from an adjacent ceiling, including
            // across the top of this window. Never use the ore-only empty-section shortcut.
            boolean independent = writesAir || stableMin < max && hasHost(target, window, stableMin, max);
            var work = new Band(band, min, max, y0.add(ExactInteger.of(band)), independent ? new OreContribution[9] : null);
            bands.add(work);
            if (independent) builds.add(() -> {
                var geometry = geometry(context, pos, work.start());
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
                    work.prepared()[OreContribution.column(dx, dz)] = contribution(context, target,
                            pos.x + dx, work.start(), work.logical(), pos.z + dz, geometry);
            });
        }
        OreBandWork.run(context, net.minecraft.util.Util.getMainWorkerExecutor(), builds);
        NetherFlora.Support support = null;
        if (checkSupport) {
            support = new NetherFlora.Support(bottom, top);
            // Invert both offsets to select the recipient's column within each owner's 3x3 grid.
            for (var work : bands) for (int i = 0; i < 9; i++)
                support.watch(work.prepared()[i], 8 - i, work.start());
            for (var work : bands) for (int i = 0; i < 9; i++)
                support.collect(work.prepared()[i], 8 - i, work.start());
        }
        NetherVines strands = null;
        if (vines) {
            outer: for (var work : bands) for (int i = 0; i < 9; i++) {
                if (work.prepared()[i].hasVines(8 - i)) {
                    strands = new NetherVines(bottom, top, window::terrain,
                            (x, y, z) -> target.getSection((y - bottom) >> 4).getBlockState(x, y & 15, z),
                            (x, y, z, state) -> target.getSection((y - bottom) >> 4).setBlockState(x, y & 15, z, state, false));
                    break outer;
                }
            }
        }
        long tickOrder = 0;
        for (var work : bands) {
            if (work.prepared() == null && !hasHost(target, window, work.min(), work.max())) continue;
            int band = work.start();
            var geometry = work.prepared() == null ? geometry(context, pos, band) : null;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                var contribution = work.prepared() != null ? work.prepared()[OreContribution.column(dx, dz)]
                        : contribution(context, target, pos.x + dx, band, work.logical(), pos.z + dz, geometry);
                int column = OreContribution.column(-dx, -dz);
                for (int i = contribution.start(column); i < contribution.end(column); i++) {
                    if (strands != null && contribution.vine(i)) {
                        i = strands.publish(contribution, column, band, i) - 1;
                        continue;
                    }
                    int y = band + contribution.y(i);
                    if (y < bottom || y >= top || !window.terrain(y)) continue;
                    if (support != null && !support.allows(contribution.x(i), y, contribution.z(i), contribution.state(i)))
                        continue;
                    var section = target.getSection((y - bottom) >> 4);
                    if (section.getBlockState(contribution.x(i), y & 15, contribution.z(i)) == contribution.host(i)) {
                        if (contribution.delta(i)) {
                            NetherDeltas.publish(target, contribution.x(i), y, contribution.z(i), contribution.state(i));
                            continue;
                        }
                        section.setBlockState(contribution.x(i), y & 15, contribution.z(i), contribution.state(i), false);
                        if (contribution.spring(i)) {
                            var at = new BlockPos(pos.getStartX() + contribution.x(i), y, pos.getStartZ() + contribution.z(i));
                            target.getFluidTickScheduler().scheduleTick(new OrderedTick<>(Fluids.LAVA, at, 0L, tickOrder++));
                        }
                    }
                }
                if (strands != null) strands.reserve(contribution, column, band);
            }
        }
    }

    private OreBandGeometry geometry(GenerationContext context, ChunkPos pos, int band) {
        int margin = SECTION_HALO + VerticalTerrain.GRID_STEP;
        return new OreBandGeometry(context, biomes, pos.x, pos.z, band - margin, band + sourceHeight + margin);
    }

    private OreContribution contribution(GenerationContext context, Chunk target, int x, int band, ExactInteger logicalBand,
                                         int z, OreBandGeometry geometry) {
        return get(owner(context, x, logicalBand, z), () -> build(context, target, x, band, z, geometry));
    }

    private static boolean hasHost(Chunk target, VerticalTerrain.Window window, int bottom, int top) {
        int start = target.getBottomY();
        for (int section = (bottom - start) >> 4; section < (top - start + 15) >> 4; section++) {
            int y = start + (section << 4);
            if ((window.terrain(y) || window.terrain(y + 15)) && !target.getSection(section).isEmpty()) return true;
        }
        return false;
    }

    /** No dependencies await sibling jobs. Only the current native worker constructs an absent payload. */
    private OreContribution get(Owner key, Supplier<OreContribution> build) {
        CompletableFuture<OreContribution> work;
        boolean leader;
        synchronized (completed) {
            var cached = completed.get(key);
            if (cached != null) return cached;
            work = building.get(key);
            leader = work == null;
            if (leader) {
                work = new CompletableFuture<>();
                building.put(key, work);
            }
        }
        if (!leader) return work.join();
        try {
            var value = build.get();
            synchronized (completed) {
                if (value.bytes() <= CACHE_BYTES) {
                    var eldest = completed.entrySet().iterator();
                    while (!completed.isEmpty() && (completed.size() >= CACHE_ENTRIES || retainedBytes > CACHE_BYTES - value.bytes())) {
                        retainedBytes -= eldest.next().getValue().bytes();
                        eldest.remove();
                    }
                    completed.put(key, value);
                    retainedBytes += value.bytes();
                }
            }
            work.complete(value);
            return value;
        } catch (RuntimeException | Error failure) {
            work.completeExceptionally(failure);
            throw failure;
        } finally {
            synchronized (completed) { building.remove(key, work); }
        }
    }

    private OreContribution build(GenerationContext context, Chunk anchor, int x, int band, int z, OreBandGeometry geometry) {
        int worldX = x << 4, worldZ = z << 4;
        long populationSeed = context.withPhysicalY(() -> context.seed(context.worldSeed(), SALT, worldX, band, worldZ));
        // Native placement height providers see the original bounded source chart. The region
        // translates only terrain/biome accesses; native math never sees an enormous coordinate.
        return GenerationContext.raw(() -> {
            var region = new OreRegion(context, anchor, worldX, band - sourceBottom, worldZ, populationSeed, geometry);
            if (region.openSkyWithoutHost()) return OreContribution.EMPTY;
            var origin = new BlockPos(0, sourceBottom, 0);
            for (var recipe : recipes) {
                if (!recipe.biomeFilter() && !region.containsRegistration(recipe.placed())) continue;
                var random = new Xoroshiro128PlusPlusRandom(populationSeed ^ recipe.salt());
                var placement = recipe.scansSurface()
                        ? new SourceBandPlacement(region, generator, recipe.placed(), sourceBottom, sourceHeight)
                        : new FeaturePlacementContext(region, generator, java.util.Optional.of(recipe.placed()));
                var candidates = java.util.stream.Stream.of(origin);
                for (var modifier : recipe.placed().placementModifiers())
                    candidates = candidates.flatMap(pos -> positions(modifier, placement, random, pos, region.chartX, region.chartZ));
                candidates.forEachOrdered(pos -> {
                    int end = sourceBottom + sourceHeight;
                    if (pos.getY() < sourceBottom || pos.getY() > end || pos.getY() == end && !recipe.scansSurface()
                            || !region.isValidForSetBlock(pos)) return;
                    region.preLightMushroom = recipe.mushroom();
                    region.vine = recipe.vines();
                    region.deltaPool = recipe.pool();
                    var nativeFeature = recipe.placed().feature().value().feature();
                    region.sourceLimits = NetherDeltas.handles(nativeFeature) || nativeFeature == Feature.TWISTING_VINES;
                    try {
                        recipe.placed().feature().value().generate(region, generator, random, pos);
                    } finally {
                        region.preLightMushroom = region.vine = region.deltaPool = region.sourceLimits = false;
                    }
                });
            }
            return region.finish();
        });
    }

    final class OreRegion extends ChunkRegion implements PrivatePatchRegion {
        private final GenerationContext context;
        private final int realX, realY, realZ;
        private final OreBandGeometry terrain;
        private final int chartX, chartZ;
        private final int bottom = sourceBottom - SECTION_HALO;
        private final int top = sourceBottom + sourceHeight + SECTION_HALO;
        private final VerticalTerrain.Window window;
        private Set<PlacedFeature> registered;
        private final VerticalTerrainGeneration.OreGeometry[] nearby = new VerticalTerrainGeneration.OreGeometry[9];
        private Map<Long, VerticalTerrainGeneration.OreGeometry> distant;
        private final Map<Long, OreChunk> chunks = new java.util.HashMap<>();
        private final OreWrites writes = new OreWrites(this::base);
        private final Map<Heightmap.Type, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap> heights = new java.util.EnumMap<>(Heightmap.Type.class);
        private final BiomeAccess actualBiomes;
        private final BlockPos.Mutable cursor = new BlockPos.Mutable();
        private final Random random;
        private boolean preLightMushroom, vine, deltaPool, sourceLimits;

        // The existing eight-block geometry margin covers the six extra rows. Do not
        // change the section view, pillar stop height or other recipes' allowed writes.
        private int placementBottom() { return vine ? sourceBottom - NetherVines.BELOW : bottom; }

        @Override public int getBaseLightLevel(BlockPos pos, int ambientDarkness) {
            // The no-sky private FEATURES pass precedes INITIALIZE_LIGHT and LIGHT.
            // Never query live light at a position relative to this source column.
            if (preLightMushroom && ambientDarkness == 0) return 0;
            throw new IllegalStateException("Unverified light query in a private extension");
        }

        OreRegion(GenerationContext context, Chunk anchor, int realX, int realY, int realZ, long seed, OreBandGeometry terrain) {
            super(world, List.of(anchor), ChunkStatus.FEATURES, WRITE_NEIGHBORS);
            this.context = context;
            this.realX = realX;
            this.realY = realY;
            this.realZ = realZ;
            this.terrain = terrain;
            var chart = context.address().address();
            chartX = Math.floorMod(chart.localX() + realX, GenerationAtlas.TILE_BLOCKS);
            chartZ = Math.floorMod(chart.localZ() + realZ, GenerationAtlas.TILE_BLOCKS);
            window = context.terrainWindow(realY + bottom, realY + top);
            this.random = new Xoroshiro128PlusPlusRandom(seed);
            this.actualBiomes = new BiomeAccess((x, y, z) -> geometry((x << 2) - realX, (z << 2) - realZ)
                    .biome(x << 2, y << 2, z << 2), BiomeAccess.hashSeed(world.getSeed()));
        }

        private VerticalTerrainGeneration.OreGeometry geometry(int localX, int localZ) {
            int x = localX >> 4, z = localZ >> 4;
            if (x >= -1 && x <= 1 && z >= -1 && z <= 1) {
                int slot = OreContribution.column(x, z);
                if (nearby[slot] == null) nearby[slot] = createGeometry(x, z);
                return nearby[slot];
            }
            // Wider read-only queries, including biome jitter beyond the write neighborhood.
            if (distant == null) distant = new java.util.HashMap<>();
            return distant.computeIfAbsent(ChunkPos.toLong(x, z), unused -> createGeometry(x, z));
        }

        private VerticalTerrainGeneration.OreGeometry createGeometry(int x, int z) {
            return terrain.column((realX >> 4) + x, (realZ >> 4) + z);
        }

        private boolean openSkyWithoutHost() {
            if (!window.skyIslands(realY + bottom)) return false;
            for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
                if (geometry(x << 4, z << 4).hasSkyHost(realY + bottom, realY + top)) return false;
            }
            return true;
        }

        private boolean containsRegistration(PlacedFeature placed) {
            // Vanilla admits a recipe from any biome in the 3×3 source neighborhood.
            // Only modifiers which omit the local BIOME filter need this union.
            if (registered == null) {
                var settings = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<net.minecraft.world.biome.GenerationSettings, Boolean>());
                for (int y = sourceBottom; y < sourceBottom + sourceHeight; y += 4)
                    for (int z = -16; z < 32; z += 4) for (int x = -16; x < 32; x += 4)
                        if (window.terrain(realY + y))
                            settings.add(generator.getGenerationSettings(getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2)));
                registered = new java.util.HashSet<>();
                for (var biome : settings) for (var step : biome.getFeatures())
                    for (var entry : step) registered.add(entry.value());
            }
            return registered.contains(placed);
        }

        // Bound native column and blob searches to this owner. Reads and writes from
        // the resulting shape still extend into the ordinary one-section halo.
        @Override public int getBottomY() { return sourceLimits ? sourceBottom : bottom; }
        @Override public int getHeight() { return sourceLimits ? sourceHeight : top - bottom; }
        @Override public ChunkPos getCenterPos() { return new ChunkPos(0, 0); }
        @Override public Random getRandom() { return random; }
        @Override public boolean isChunkLoaded(int x, int z) { return Math.abs(x) <= 8 && Math.abs(z) <= 8; }
        @Override public Chunk getChunk(int x, int z) { return getChunk(x, z, ChunkStatus.FEATURES, true); }
        @Override public Chunk getChunk(int x, int z, ChunkStatus min, boolean create) {
            if (!isChunkLoaded(x, z)) {
                if (!create) return null;
                throw new IllegalArgumentException("Ore feature read outside the native feature neighborhood");
            }
            return chunks.computeIfAbsent(ChunkPos.toLong(x, z), key -> new OreChunk(x, z));
        }

        @Override public RegistryEntry<Biome> getBiome(BlockPos p) {
            return context.call(() -> context.withPhysicalY(() -> actualBiomes.getBiome(cursor.set(realX + p.getX(), realY + p.getY(), realZ + p.getZ()))));
        }
        @Override public RegistryEntry<Biome> getBiomeForNoiseGen(int x, int y, int z) {
            int lx = x << 2, lz = z << 2;
            return geometry(lx, lz).biome(realX + lx, realY + (y << 2), realZ + lz);
        }

        @Override public boolean isValidForSetBlock(BlockPos p) { return writable(p.getX(), p.getY(), p.getZ()); }
        private boolean writable(int x, int y, int z) {
            return y >= placementBottom() && y < top && Math.abs(x >> 4) <= WRITE_NEIGHBORS && Math.abs(z >> 4) <= WRITE_NEIGHBORS
                    && window.terrain(realY + y);
        }

        @Override public int getTopY(Heightmap.Type type, int x, int z) {
            // In the native ore pass solidity is queried repeatedly before any write. Memoize
            // deterministic source geometry, not world state or a live recipient heightmap.
            var cached = heights.computeIfAbsent(type, ignored -> new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap());
            return cached.computeIfAbsent(ChunkPos.toLong(x, z), key ->
                    geometry(x, z).top(type, realX + x, realZ + z, realY + sourceBottom,
                            realY + sourceBottom + sourceHeight) - realY);
        }

        private BlockState base(int x, int y, int z) {
            if (y < placementBottom() || y >= top) return AIR;
            return geometry(x, z).block(realX + x, realY + y, realZ + z);
        }
        @Override public BlockState getBlockState(BlockPos p) {
            return p.getY() < placementBottom() ? AIR : writes.read(p.getX(), p.getY(), p.getZ());
        }
        @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override public boolean setBlockState(BlockPos p, BlockState state, int flags, int depth) {
            if (!isValidForSetBlock(p)) return false;
            if (deltaPool) writes.setDelta(p.getX(), p.getY(), p.getZ(), state);
            else writes.setFeature(p.getX(), p.getY(), p.getZ(), state, vine);
            return true;
        }

        // Never ask ChunkRegion to resolve a live scheduler from a private owner.
        @Override public void scheduleFluidTick(BlockPos pos, Fluid fluid, int delay) {
            if (fluid != Fluids.LAVA || delay != 0 || !isValidForSetBlock(pos))
                throw new IllegalStateException("Unexpected extension fluid tick");
            writes.scheduleSpring(pos.getX(), pos.getY(), pos.getZ());
        }

        OreContribution finish() {
            return writes.freeze(sourceBottom);
        }

        private final class OreChunk extends ProtoChunk {
            // Native ChunkSectionCache needs getSection only. Keep unrelated native section
            // arrays absent; individual section views read/write the owner's sparse overlay.
            private final ChunkSection[] views = new ChunkSection[(top - bottom) / 16];
            private final int x0, z0;

            OreChunk(int x, int z) {
                super(new ChunkPos(x, z), UpgradeData.NO_UPGRADE_DATA, HeightLimitView.create(0, 16), biomes, null);
                x0 = x << 4;
                z0 = z << 4;
            }
            @Override public BlockState getBlockState(BlockPos p) { return OreRegion.this.getBlockState(p); }
            @Override public ChunkSection getSection(int i) {
                var section = views[i];
                if (section != null) return section;
                int y0 = bottom + (i << 4);
                return views[i] = new ChunkSection(biomes) {
                    @Override public BlockState getBlockState(int x, int y, int z) { return writes.read(x0 + x, y0 + y, z0 + z); }
                    @Override public BlockState setBlockState(int x, int y, int z, BlockState state, boolean lock) {
                        int bx = x0 + x, by = y0 + y, bz = z0 + z;
                        return writable(bx, by, bz) ? writes.set(bx, by, bz, state) : writes.read(bx, by, bz);
                    }
                    @Override public void lock() { }
                    @Override public void unlock() { }
                };
            }
        }
    }
}
