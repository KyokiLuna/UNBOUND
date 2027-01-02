package dev.kyoki.unbound.worldgen;

import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.Function;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.Fluid;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.structure.rule.RuleTest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.feature.OreFeatureConfig;
import net.minecraft.world.gen.feature.util.FeatureContext;
import net.minecraft.world.tick.Tick;

/**
 * Configured-feature owners read private CARVERS worlds. Their completed contributions are applied in
 * (Z,X) owner order after the nine owners finish, before lighting. Neither scheduling nor edited live
 * neighbors can become an input to regeneration. The native feature implementations remain unchanged.
 */
public final class FeatureIsolation {
    private final LogicalChunkGenerator generator;
    private final ServerWorld world;
    private final GenerationContext context;
    private final GenerationRawSource source;
    private final boolean retainNativeCenters;
    private final RecipeCache recipes;
    private final CompletedCache completed;
    private final boolean metadataPrefix;
    private final boolean stablePopulationBiomes;
    private final Map<Chunk, CompletableFuture<Void>> finalized = new java.util.WeakHashMap<>();

    FeatureIsolation(LogicalChunkGenerator generator, ServerWorld world, GenerationContext context) {
        this.generator = generator; this.world = world; this.context = context;
        var repository = generator.sourceRepository(context);
        repository.requireCompatible(context);
        recipes = repository.recipes(); completed = repository.completed();
        source = repository.source(world);
        var band = generator.generationBand();
        // Native-height carve admission can remember unspilled inputs; projected sources always spill first.
        retainNativeCenters = world.getBottomY() == band.getBottomY() && world.getHeight() == band.getHeight();
        metadataPrefix = source.supportsNativeFeatures();
        stablePopulationBiomes = metadataPrefix && source.supportsRawBiomePalettes();
    }

    void remember(ProtoChunk chunk) {
        var band = generator.generationBand();
        if (context.frame().originYBlocks().signum() != 0
                || chunk.getBottomY() != band.getBottomY() || chunk.getHeight() != band.getHeight()) return;
        chunk.setStatus(ChunkStatus.CARVERS);
        source.remember(chunk.getPos().x, chunk.getPos().z, GenerationChunkSnapshot.capture(chunk,
                world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME), net.minecraft.structure.StructureContext.from(world)));
    }

    /** Publish canonical metadata at vanilla's real STARTS barrier, before locate can query this target. */
    void projectStructureStarts(Chunk target) {
        ProtoChunk header = source.structures(target.getPos().x, target.getPos().z);
        var registries = net.minecraft.structure.StructureContext.from(world);
        Map<net.minecraft.world.gen.structure.Structure, net.minecraft.structure.StructureStart> projected = new HashMap<>();
        int dy = Math.negateExact(context.yOffset());
        header.getStructureStarts().forEach((structure, start) -> {
            var copy = GenerationStructureClone.copy(start, registries, source.context(), 0, dy, 0);
            var existing = target.getStructureStart(structure);
            if (copy.hasChildren() && existing != null && existing.hasChildren()
                    && existing.getStructure() == structure && existing.getPos().equals(copy.getPos()))
                copy = new net.minecraft.structure.StructureStart(structure, copy.getPos(), existing.getReferences(),
                        new net.minecraft.structure.StructurePiecesList(copy.getChildren()));
            projected.put(structure, copy);
        });
        target.setStructureStarts(projected);
    }

    void projectStructureReferences(Chunk target) { source.projectStructureReferences(context, target); }

    void generate(Chunk owner) {
        // Projected recipients acquire all owner recipes at their actual merge barrier.
        // Warming an unowned cache entry here publishes no state and may be evicted before then.
        if (!generator.projectedBiomes(context, owner)) recipe(owner.getPos().x, owner.getPos().z);
    }

    private Recipe recipe(int cx, int cz) {
        long key = ChunkPos.toLong(cx, cz);
        return recipes.compute(key, () -> buildRecipe(cx, cz));
    }

    private Recipe buildRecipe(int cx, int cz) {
        IsolatedRegion region = new IsolatedRegion(cx, cz);
        ProtoChunk center = region.raw(cx, cz);
        region.centerSource.primePristineFeatureHeights(center, stablePopulationBiomes);
        source.context().withPhysicalY(() -> source.context().call(() -> region.writes.call(() -> {
            generator.runNativeFeatures(source.context(), region, center); return null;
        })));
        Map<Long, Contribution> results = new HashMap<>();
        for (var entry : region.chunks.entrySet()) {
            ProtoChunk after = entry.getValue();
            Contribution.Before before = region.before.get(entry.getKey());
            if (before == null) throw new IllegalStateException("A feature chunk has no initial metadata");
            Contribution changes = Contribution.between(before, after, region.writes.freeze(entry.getKey()));
            if (!changes.empty()) results.put(entry.getKey(), changes);
        }
        return new Recipe(Map.copyOf(results), metadata(region), retainNativeCenters ? region.centerSource : null);
    }

    /** Stock OreFeature only needs one sufficiently high column in its native search rectangle. */
    public static Integer oreFloor(StructureWorldAccess world, Heightmap.Type type,
            FeatureContext<OreFeatureConfig> placement, int x, int z) {
        if (!(world instanceof IsolatedRegion region) || type != Heightmap.Type.OCEAN_FLOOR_WG) return null;
        if (!OreFeatureHooks.canReplace()) return null;
        Integer witness = region.oreFloorWitness(placement, x, z);
        if (witness != null) return witness;
        var snapshot = region.unopenedTerrain(x >> 4, z >> 4);
        return snapshot == null ? null : snapshot.primedTopY(type, x, z);
    }

    public static BlockState completedDungeonBlock(StructureWorldAccess world, BlockPos at) {
        if (!(world instanceof IsolatedRegion region)) return null;
        var snapshot = region.unopenedTerrain(at.getX() >> 4, at.getZ() >> 4);
        return snapshot == null ? null : snapshot.blockState(at);
    }

    // OreFeature.generate in Yarn 1.20.1 uses ceil(size/8) plus a
    // padding of ceil((size/8 + 1)/2). Both inputs are exact binary
    // fractions for every codec size. Only the first column may borrow
    // an in-bounds witness. Other calls retain their own native result.
    private static int orePadding(int size) { return (size + 23) / 16; }
    static int oreRadius(int size) { return (size + 7) / 8 + orePadding(size); }
    static int oreMinimum(BlockPos origin, int size) { return origin.getY() - 2 - orePadding(size); }
    static boolean firstOreColumn(BlockPos origin, int size, int x, int z) {
        if (size < 0 || size > 64 || origin.getClass() != BlockPos.class) return false;
        int radius = oreRadius(size);
        return (long)origin.getX() - radius == x && (long)origin.getZ() - radius == z;
    }

    static boolean cachedOreFloorWitness(Map<Long, ProtoChunk> chunks, int centerX, int centerZ,
            BlockPos origin, int minX, int minY, int minZ, int maxX, int maxZ) {
        int centerStartX = centerX << 4, centerStartZ = centerZ << 4;
        int sampleX = Math.max(centerStartX, Math.min(centerStartX + 15, origin.getX()));
        int sampleZ = Math.max(centerStartZ, Math.min(centerStartZ + 15, origin.getZ()));
        if (sampleX >= minX && sampleX <= maxX && sampleZ >= minZ && sampleZ <= maxZ
                && primedOreFloor(chunks.get(ChunkPos.toLong(centerX, centerZ)), sampleX, minY, sampleZ)) return true;
        int originX = origin.getX(), originZ = origin.getZ();
        return (originX >> 4 != centerX || originZ >> 4 != centerZ)
                && originX >= minX && originX <= maxX && originZ >= minZ && originZ <= maxZ
                && primedOreFloor(chunks.get(ChunkPos.toLong(originX >> 4, originZ >> 4)), originX, minY, originZ);
    }

    private static boolean primedOreFloor(ProtoChunk chunk, int x, int minimum, int z) {
        var type = Heightmap.Type.OCEAN_FLOOR_WG;
        // The native region's getTopY adds one. Sampling an unprimed map would build it.
        return chunk != null && chunk.getClass() == ProtoChunk.class && chunk.hasHeightmap(type)
                && chunk.sampleHeightmap(type, x & 15, z & 15) + 1 >= minimum;
    }

    private Map<Long, StructureMetadata.Patch> metadata(int cx, int cz) {
        long key = ChunkPos.toLong(cx, cz);
        if (!metadataPrefix) return recipe(cx, cz).metadata();
        return recipes.metadata(key, () -> buildMetadata(cx, cz));
    }

    private Map<Long, StructureMetadata.Patch> buildMetadata(int cx, int cz) {
        IsolatedRegion region = new IsolatedRegion(cx, cz);
        ProtoChunk center = region.raw(cx, cz);
        int end = NativeStructureMetadata.end(center);
        if (end == 0) return Map.of();
        region.centerSource.primePristineFeatureHeights(center, stablePopulationBiomes);
        source.context().withPhysicalY(() -> source.context().call(() -> region.writes.call(() -> {
            NativeStructureMetadata.prefix(source.context(), generator, region, end, () -> {
                generator.runNativeFeatures(source.context(), region, center); return null;
            });
            return null;
        })));
        return metadata(region);
    }

    private Map<Long, StructureMetadata.Patch> metadata(IsolatedRegion region) {
        // A referenced start may have been fetched only as a STRUCTURE_STARTS header, without reading its terrain.
        Map<Long, ProtoChunk> changedHeaders = new HashMap<>(region.structures);
        changedHeaders.putAll(region.chunks);
        Map<Long, StructureMetadata.Patch> metadata = new HashMap<>();
        var structureContext = net.minecraft.structure.StructureContext.from(world);
        changedHeaders.forEach((pos, after) -> {
            ProtoChunk before = source.structures(after.getPos().x, after.getPos().z);
            var patch = StructureMetadata.compare(before.getStructureStarts(), after.getStructureStarts(), structureContext);
            if (!patch.empty()) metadata.put(pos, patch);
        });
        return Map.copyOf(metadata);
    }

    void finish(Chunk target) {
        CompletableFuture<Void> completion;
        boolean owner;
        synchronized (finalized) {
            completion = finalized.get(target);
            owner = completion == null;
            if (owner) { completion = new CompletableFuture<>(); finalized.put(target, completion); }
        }
        if (!owner) {
            try { completion.join(); }
            catch (CompletionException completed) {
                if (completed.getCause() instanceof RuntimeException failure) throw failure;
                if (completed.getCause() instanceof Error failure) throw failure;
                throw completed;
            }
            return;
        }
        try { finishRecipient(target); completion.complete(null); }
        catch (RuntimeException | Error failure) {
            // A recipient may already have applied some native state. Keep its failure
            // visible rather than retrying and duplicating entities or pending queues.
            completion.completeExceptionally(failure);
            throw failure;
        }
    }

    /** A private incoming window reuses completed immutable recipes without publishing POI or recipient state. */
    void finishUnpublished(ProtoChunk target) {
        project(target, null);
    }

    private void project(ProtoChunk target, GenerationChunkProjection.BlockChange publishPoi) {
        var band = generator.generationBand();
        merged(target.getPos().x, target.getPos().z).project(
                Math.negateExact(context.yOffset()), band.getBottomY(), band.getTopY(), target, publishPoi,
                !VerticalTerrainGeneration.rebuildsHeightmaps(context, target));
    }

    private void finishRecipient(Chunk target) {
        if (generator.projectedBiomes(context, target) || CanonicalLighting.needsProjection(context, target)
                || target.getBottomY() != generator.generationBand().getBottomY()
                || target.getHeight() != generator.generationBand().getHeight()) {
            if (!(target instanceof ProtoChunk proto)) throw new IllegalStateException("Source projection must precede FULL");
            project(proto, world::onBlockChanged);
            return;
        }
        ChunkPos pos = target.getPos();
        for (int z = pos.z - 1; z <= pos.z + 1; z++) for (int x = pos.x - 1; x <= pos.x + 1; x++) {
            Contribution contribution = recipe(x, z).chunks().get(pos.toLong());
            if (contribution != null) contribution.apply(world, target);
        }
        finishStructureMetadata(target);
        target.setNeedsSaving(true);
    }

    /** Complete native source columns, including all neighboring owners, before a physical slab clips their state. */
    Map<Long, ProtoChunk> canonicalNeighborhood(int cx, int cz) {
        Map<Long, ProtoChunk> result = new LinkedHashMap<>();
        for (int z = cz - 1; z <= cz + 1; z++) for (int x = cx - 1; x <= cx + 1; x++)
            result.put(ChunkPos.toLong(x, z), canonical(x, z));
        return result;
    }

    List<NbtCompound> population(int cx, int cz) {
        return completed.population(ChunkPos.toLong(cx, cz), source.context(), () -> source.context().withPhysicalY(() -> source.context().call(() -> {
            ProtoChunk middle = merged(cx, cz).featureView();
            return CanonicalPopulation.generateNativeSource(generator, world, source.context(), middle,
                    key -> merged(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key)).featureView(), stablePopulationBiomes,
                    key -> {
                        var biomes = world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME);
                        var view = new ProtoChunk(new ChunkPos(key), net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA,
                                generator.generationBand(), biomes, null);
                        source.populateBiomes(source.context(), view);
                        view.setStatus(ChunkStatus.BIOMES);
                        return view;
                    }, () -> completedLight(cx, cz).populationLighting());
        })));
    }

    CanonicalLighting.Snapshot lighting(int cx, int cz) {
        var light = completedLight(cx, cz);
        // Complete the next private stage while this exact engine is available. Native SPAWN
        // still admits entities later; a LIGHT-only recipient only prepares disposable NBT.
        completed.preparePopulation(ChunkPos.toLong(cx, cz), source.context(), light,
                ready -> CanonicalPopulation.generate(generator, world, source.context(), ready));
        return light.projection();
    }

    void populateBiomes(Chunk target, net.minecraft.world.biome.source.util.MultiNoiseUtil.MultiNoiseSampler sampler) {
        source.populateBiomes(context, target);
        VerticalTerrainGeneration.populateBiomes(context, target, world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME), sampler);
    }

    private CanonicalLighting.Completed completedLight(int cx, int cz) {
        return completed.light(ChunkPos.toLong(cx, cz), () -> {
            Map<Long, GenerationChunkSnapshot> terrain = new LinkedHashMap<>();
            for (int z = cz - 1; z <= cz + 1; z++) for (int x = cx - 1; x <= cx + 1; x++)
                terrain.put(ChunkPos.toLong(x, z), merged(x, z));
            return CanonicalLighting.complete(new ChunkPos(cx, cz), terrain, generator.hasSkyLight());
        });
    }

    private ProtoChunk canonical(int cx, int cz) {
        return merged(cx, cz).instantiate();
    }

    private GenerationChunkSnapshot merged(int cx, int cz) {
        return completed.column(ChunkPos.toLong(cx, cz), () -> source.context().withPhysicalY(() -> source.context().call(() -> {
            try (var hardware = source.prepareMergeNoise(cx, cz, key -> recipes.get(key) == null)) {
                var pristine = source.snapshot(cx, cz);
                ProtoChunk target = pristine.featureView();
                pristine.primePristineFeatureHeights(target, stablePopulationBiomes);
                Consumer<Recipe> apply = owner -> {
                    Contribution contribution = owner.chunks().get(target.getPos().toLong());
                    if (contribution != null) contribution.apply(null, target);
                };
                if (source.provenDemand() != null) {
                    recipes.visitNeighborhood(cx, cz, this::buildRecipe, apply);
                } else {
                    // Opaque callbacks and native-height centers keep their original evaluation order.
                    for (int z = cz - 1; z <= cz + 1; z++) for (int x = cx - 1; x <= cx + 1; x++)
                        apply.accept(recipe(x, z));
                }
                finishStructureMetadata(target);
                target.setStatus(ChunkStatus.FEATURES);
                generator.finishVerticalTerrain(source.context(), target);
                return GenerationChunkSnapshot.capture(target, world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME),
                        net.minecraft.structure.StructureContext.from(world));
            }
        })));
    }

    private void finishStructureMetadata(Chunk target) {
        if (!(target instanceof ProtoChunk proto)) throw new IllegalStateException("Structure metadata must precede FULL");
        ChunkPos startPos = target.getPos();
        var base = source.structures(startPos.x, startPos.z);
        java.util.Set<ChunkPos> owners = new java.util.TreeSet<>(java.util.Comparator.comparingInt((ChunkPos p) -> p.z).thenComparingInt(p -> p.x));
        var structureContext = net.minecraft.structure.StructureContext.from(world);
        // ChunkGenerator.addStructureReferences:453-474 admits a start only within eight chunks and its XZ box.
        // Resolve every admitted owner now, so serialized piece state never depends on neighboring ticket order.
        for (var start : base.getStructureStarts().values()) {
            if (!start.hasChildren()) continue;
            for (var box : NativeStructureMetadataOwners.boxes(start, metadataPrefix, structureContext)) {
                int minX = Math.max(startPos.x - 8, Math.floorDiv(box.getMinX(), 16));
                int maxX = Math.min(startPos.x + 8, Math.floorDiv(box.getMaxX(), 16));
                int minZ = Math.max(startPos.z - 8, Math.floorDiv(box.getMinZ(), 16));
                int maxZ = Math.min(startPos.z + 8, Math.floorDiv(box.getMaxZ(), 16));
                for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) owners.add(new ChunkPos(x, z));
            }
        }
        for (ChunkPos owner : owners) {
            var patch = metadata(owner.x, owner.z).get(startPos.toLong());
            if (patch != null) StructureMetadata.apply(patch, proto, structureContext);
        }
    }

    record Recipe(Map<Long, Contribution> chunks, Map<Long, StructureMetadata.Patch> metadata, GenerationChunkSnapshot center) {
        Recipe(Map<Long, Contribution> chunks, Map<Long, StructureMetadata.Patch> metadata) { this(chunks, metadata, null); }
        long retainedBytes() {
            long bytes = 64 + mapBytes(chunks.size()) + mapBytes(metadata.size());
            if (center != null) bytes = StructureMetadata.retainedSum(bytes, center.retainedBytes());
            for (var contribution : chunks.values()) bytes = StructureMetadata.retainedSum(bytes, contribution.retainedBytes());
            for (var patch : metadata.values()) bytes = StructureMetadata.retainedSum(bytes, patch.retainedBytes());
            return bytes;
        }
    }

    /** A cache miss recomputes the same immutable owner; capacity can never alter the generation recipe. */
    static final class RecipeCache {
        private record Key(long chunk, GenerationStageWork.Stage stage) { }
        private record Metadata(Map<Long, StructureMetadata.Patch> patches) {
            Metadata { patches = Map.copyOf(patches); }
            long retainedBytes() {
                long bytes = 64 + mapBytes(patches.size());
                for (var patch : patches.values()) bytes = StructureMetadata.retainedSum(bytes, patch.retainedBytes());
                return bytes;
            }
        }
        private record Cached(Object value, long bytes) { }
        private final int maximumEntries;
        private final long maximumBytes;
        private final GenerationStageWork stages;
        private final Map<Key, Cached> values = new LinkedHashMap<>(64, .75f, true);
        private long retained;
        RecipeCache(int maximumEntries, long maximumBytes) {
            this(maximumEntries, maximumBytes, new GenerationStageWork());
        }
        RecipeCache(int maximumEntries, long maximumBytes, GenerationStageWork stages) {
            if (maximumEntries < 1 || maximumBytes < 0) throw new IllegalArgumentException("Invalid feature recipe cache capacity");
            this.maximumEntries = maximumEntries; this.maximumBytes = maximumBytes;
            this.stages = stages;
        }
        synchronized Recipe get(long key) {
            var cached = values.get(new Key(key, GenerationStageWork.Stage.FEATURES));
            return cached == null ? null : (Recipe)cached.value();
        }
        synchronized GenerationChunkSnapshot center(long key) {
            var recipe = get(key);
            return recipe == null ? null : recipe.center();
        }
        @FunctionalInterface
        interface RecipeBuilder { Recipe build(int x, int z); }

        /**
         * A sibling may already be building one owner for its own merge. Keep that exact
         * attempt and use this worker for the other independent owners before joining it.
         * Only the private recipient is mutated, always in the original (Z,X) order.
         */
        void visitNeighborhood(int cx, int cz, RecipeBuilder build, Consumer<Recipe> apply) {
            var pending = new ArrayList<Supplier<Recipe>>(9);
            Consumer<Supplier<Recipe>> defer = pending::add;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                int x = cx + dx, z = cz + dz;
                var ready = compute(ChunkPos.toLong(x, z), () -> build.build(x, z), defer);
                if (ready == null) continue;
                if (pending.isEmpty()) apply.accept(ready);
                else pending.add(() -> ready);
            }
            for (var owner : pending) apply.accept(owner.get());
        }

        Recipe compute(long key, Supplier<Recipe> build) {
            return compute(key, build, null);
        }

        private Recipe compute(long key, Supplier<Recipe> build, Consumer<Supplier<Recipe>> defer) {
            var cached = get(key);
            if (cached != null) return cached;
            return stages.getOrDefer(GenerationStageWork.Stage.FEATURES, key, () -> {
                var present = get(key);
                if (present != null) return present;
                var result = build.get(); put(key, result); return result;
            }, defer);
        }
        Map<Long, StructureMetadata.Patch> metadata(long key, Supplier<Map<Long, StructureMetadata.Patch>> build) {
            var known = getMetadata(key);
            if (known != null) return known;
            return stages.get(GenerationStageWork.Stage.METADATA, key, () -> {
                var present = getMetadata(key);
                if (present != null) return present;
                var result = new Metadata(build.get());
                put(new Key(key, GenerationStageWork.Stage.METADATA), result,
                        StructureMetadata.retainedSum(128, result.retainedBytes()));
                return result.patches();
            });
        }
        private synchronized Map<Long, StructureMetadata.Patch> getMetadata(long key) {
            var recipe = get(key);
            if (recipe != null) return recipe.metadata();
            var cached = values.get(new Key(key, GenerationStageWork.Stage.METADATA));
            return cached == null ? null : ((Metadata)cached.value()).patches();
        }
        static long entryBytes(Recipe recipe) {
            // Boxed key, LinkedHashMap entry/table share and Cached wrapper, conservatively rounded upward.
            return StructureMetadata.retainedSum(128, recipe.retainedBytes());
        }
        void put(long key, Recipe recipe) {
            if (recipe.center() != null && recipe.center().pos().toLong() != key)
                throw new IllegalArgumentException("Recipe center belongs to another owner");
            long bytes = entryBytes(recipe);
            put(new Key(key, GenerationStageWork.Stage.FEATURES), recipe, bytes);
        }
        private synchronized void put(Key key, Object value, long bytes) {
            if (key.stage() == GenerationStageWork.Stage.METADATA
                    && values.containsKey(new Key(key.chunk(), GenerationStageWork.Stage.FEATURES))) return;
            var previous = values.remove(key);
            if (previous != null) retained -= previous.bytes();
            if (bytes > maximumBytes) return; // Keep an oversized result for its caller, not in the cache.
            if (key.stage() == GenerationStageWork.Stage.FEATURES) {
                var metadata = values.remove(new Key(key.chunk(), GenerationStageWork.Stage.METADATA));
                if (metadata != null) retained -= metadata.bytes();
            }
            var eldest = values.entrySet().iterator();
            while (!values.isEmpty() && (values.size() >= maximumEntries || retained > maximumBytes - bytes)) {
                var removed = eldest.next(); retained -= removed.getValue().bytes(); eldest.remove();
            }
            values.put(key, new Cached(value, bytes)); retained += bytes;
        }
        synchronized int size() { return values.size(); }
        synchronized long retainedBytes() { return retained; }
    }

    private static long mapBytes(int count) { return 64L + 96L * count; }

    /**
     * Completed stages belong to one immutable native-Y source/horizontal-frame identity.
     * Physical keys therefore name one exact logical column within this cache only.
     * Only map access holds this cache's monitor; stage work and dependencies run outside it.
     */
    static final class CompletedCache {
        private record Key(long chunk, GenerationStageWork.Stage stage) { }
        /** Entity NBT is mutable natively; only this private owned copy may be retained. */
        private static final class Population {
            private final List<NbtCompound> entities;
            private final long retainedBytes;

            Population(List<NbtCompound> generated) {
                entities = generated.stream().map(NbtCompound::copy).toList();
                long bytes = 64 + 8L * entities.size();
                for (var entity : entities)
                    bytes = StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(entity));
                retainedBytes = bytes;
            }

            List<NbtCompound> independentCopies() { return entities.stream().map(NbtCompound::copy).toList(); }
        }
        private final GenerationStageWork stages;
        private final Supplier<DerivedGenerationStore> store;
        private final Supplier<GenerationDemandPins> demand;
        private final GenerationPayloadCache<Key, Object> values;

        CompletedCache(int maximumEntries, long maximumBytes) {
            this(maximumEntries, maximumBytes, new GenerationStageWork());
        }

        CompletedCache(int maximumEntries, long maximumBytes, GenerationStageWork stages) {
            this(maximumEntries, maximumBytes, stages, () -> null);
        }

        CompletedCache(int maximumEntries, long maximumBytes, GenerationStageWork stages,
                       Supplier<DerivedGenerationStore> store) {
            this(maximumEntries, maximumBytes, stages, store, () -> null);
        }

        CompletedCache(int maximumEntries, long maximumBytes, GenerationStageWork stages,
                       Supplier<DerivedGenerationStore> store, Supplier<GenerationDemandPins> demand) {
            this.stages = stages;
            this.store = java.util.Objects.requireNonNull(store);
            this.demand = java.util.Objects.requireNonNull(demand);
            values = new GenerationPayloadCache<>(maximumEntries, maximumBytes, 128, CompletedCache::payloadBytes);
        }

        GenerationChunkSnapshot column(long key, Supplier<GenerationChunkSnapshot> build) {
            var stage = new Key(key, GenerationStageWork.Stage.MERGED);
            var cached = values.get(stage);
            if (cached != null) return (GenerationChunkSnapshot)cached;
            return stages.get(GenerationStageWork.Stage.MERGED, key, () -> {
                var present = values.get(stage);
                if (present != null) return (GenerationChunkSnapshot)present;
                var disk = store.get();
                var pins = demand.get();
                var pos = new ChunkPos(key);
                var saved = disk == null ? null : disk.read(ChunkStatus.FEATURES, pos.x, pos.z);
                if (saved != null) {
                    retainEvictable(stage, saved, pins);
                    return saved;
                }
                var result = build.get();
                if (disk != null && pins != null) {
                    if (result.status() != ChunkStatus.FEATURES || !result.pos().equals(pos))
                        throw new IllegalArgumentException("Merged stage belongs to another column or status");
                    // Use the same captured source fence even when no spill is needed.
                    disk.requirePopulationOwner(result.sourceContext());
                    pins.publish(values, stage, result, Key::chunk, GenerationDemandPins.MERGED_REACH,
                            owner -> disk.write(ChunkStatus.FEATURES, owner));
                } else {
                    if (disk != null) disk.write(ChunkStatus.FEATURES, result);
                    retainEvictable(stage, result, pins);
                }
                return result;
            });
        }

        CanonicalLighting.Completed light(long key, Supplier<CanonicalLighting.Completed> build) {
            var stage = new Key(key, GenerationStageWork.Stage.LIGHT);
            var cached = values.get(stage);
            if (cached != null) return (CanonicalLighting.Completed)cached;
            return stages.get(GenerationStageWork.Stage.LIGHT, key, () -> {
                var present = values.get(stage);
                if (present != null) return (CanonicalLighting.Completed)present;
                var result = build.get();
                // A caller can still consume the solved engine when protected terrain leaves no space.
                retainEvictable(stage, result, demand.get());
                return result;
            });
        }

        List<NbtCompound> population(long key, Supplier<List<NbtCompound>> build) {
            return population(key, null, build);
        }

        List<NbtCompound> population(long key, GenerationContext owner, Supplier<List<NbtCompound>> build) {
            return populationValue(key, owner, build).independentCopies();
        }

        void preparePopulation(long key, GenerationContext owner, CanonicalLighting.Completed light,
                Function<CanonicalLighting.Completed, List<NbtCompound>> build) {
            if (light.center().toLong() != key) throw new IllegalArgumentException("Population LIGHT belongs to another column");
            populationValue(key, owner, () -> build.apply(light));
        }

        private Population populationValue(long key, GenerationContext owner, Supplier<List<NbtCompound>> build) {
            var disk = store.get();
            if (disk != null) disk.requirePopulationOwner(owner);
            var stage = new Key(key, GenerationStageWork.Stage.POPULATION);
            var cached = values.get(stage);
            Population result;
            if (cached != null) result = (Population)cached;
            else result = stages.get(GenerationStageWork.Stage.POPULATION, key, () -> {
                var present = values.get(stage);
                if (present != null) return (Population)present;
                var pos = new ChunkPos(key);
                var stored = disk == null ? null : disk.readPopulation(owner, pos.x, pos.z);
                var generated = new Population(stored == null ? build.get() : stored);
                if (stored == null && disk != null) disk.writePopulation(owner, pos.x, pos.z, generated.entities);
                retainEvictable(stage, generated, demand.get());
                return generated;
            });
            return result;
        }

        private void retainEvictable(Key key, Object value, GenerationDemandPins pins) {
            if (pins == null) values.put(key, value);
            else pins.retainEvictable(values, key, value, Key::chunk, GenerationDemandPins.MERGED_REACH);
        }

        private static long payloadBytes(Object value) {
            if (value instanceof GenerationChunkSnapshot column) return column.retainedBytes();
            if (value instanceof CanonicalLighting.Completed light) return light.retainedBytes();
            return ((Population)value).retainedBytes;
        }

        int size() { return values.size(); }
        long retainedBytes() { return values.retainedBytes(); }
    }

    record Change(BlockPos pos, BlockState state, RuleTest host) {
        Change(BlockPos pos, BlockState state) { this(pos, state, null); }
    }
    private record Post(int section, short packed) { }
    record Contribution(List<Change> blocks, Map<BlockPos, NbtCompound> blockEntities, List<BlockPos> removedBlockEntities,
                                List<NbtCompound> entities, List<Tick<Block>> blockTicks, List<Tick<Fluid>> fluidTicks, List<Post> post) {
        boolean empty() { return blocks.isEmpty() && blockEntities.isEmpty() && removedBlockEntities.isEmpty() && entities.isEmpty()
                && blockTicks.isEmpty() && fluidTicks.isEmpty() && post.isEmpty(); }

        long retainedBytes() {
            // Packed writes own their arrays; ordinary caller lists also retain Change + BlockPos objects.
            // Include the remaining list arrays, native Tick positions and post records.
            // BlockState/Block/Fluid values are registry-owned and are not retained uniquely by this cache.
            long blockBytes = blocks instanceof PackedFeatureChanges packed ? packed.retainedBytes() : 64L + 96L * blocks.size();
            long bytes = 128 + 5L * 64 + mapBytes(blockEntities.size()) + blockBytes
                    + 40L * removedBlockEntities.size() + 8L * entities.size()
                    + 128L * (blockTicks.size() + (long) fluidTicks.size()) + 48L * post.size();
            for (var nbt : blockEntities.values()) bytes = StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(nbt));
            for (var nbt : entities) bytes = StructureMetadata.retainedSum(bytes, StructureMetadata.retainedNbtBytes(nbt));
            return bytes;
        }

        static Contribution between(ProtoChunk before, ProtoChunk after, Map<BlockPos, BlockState> intent) {
            return between(Before.capture(before), after, intent);
        }

        /** Native writes already carry the final ordered intent, including explicit same-state clears. */
        static Contribution between(Before before, ProtoChunk after, Map<BlockPos, BlockState> intent) {
            return between(before, after, PackedFeatureChanges.copyOf(intent));
        }

        static Contribution between(Before before, ProtoChunk after, PackedFeatureChanges blocks) {
            Map<BlockPos, NbtCompound> changed = new HashMap<>(); List<BlockPos> removed = new ArrayList<>();
            for (BlockPos pos : after.getBlockEntityPositions()) {
                NbtCompound value = after.getPackedBlockEntityNbt(pos), old = before.blockEntities.get(pos);
                if (value == null) throw new IllegalStateException("Generated block entity is not serializable at " + pos);
                if (!value.equals(old)) changed.put(pos.toImmutable(), value.copy());
            }
            for (BlockPos pos : before.blockEntities.keySet()) if (!after.getBlockEntityPositions().contains(pos)) removed.add(pos.toImmutable());
            List<NbtCompound> entities = additions(before.entities, after.getEntities()).stream().map(NbtCompound::copy).toList();
            List<Tick<Block>> blockTicks = additions(before.blockTicks, ticks(after, true));
            List<Tick<Fluid>> fluidTicks = additions(before.fluidTicks, ticks(after, false));
            List<Post> post = new ArrayList<>();
            for (int i = 0; i < after.getPostProcessingLists().length; i++) {
                var a = before.post[i]; var b = after.getPostProcessingLists()[i];
                int retained = a == null ? 0 : a.length;
                boolean appended = b == null ? retained == 0
                        : b.getClass() == ShortArrayList.class && b.size() >= retained;
                for (int j = 0; appended && j < retained; j++) appended = b.getShort(j) == a[j];
                if (appended) {
                    // Native ProtoChunk only appends to exact ShortArrayList owners; preserve unknown list callbacks.
                    if (b != null) for (int j = retained; j < b.size(); j++) post.add(new Post(i, b.getShort(j)));
                    continue;
                }
                // Preserve multiset matching and removal failures for callbacks that reorder the source list.
                List<Short> old = new ArrayList<>(); if (a != null) for (short v : a) old.add(v);
                if (b != null) for (short v : b) if (!old.remove(Short.valueOf(v))) post.add(new Post(i, v));
                if (!old.isEmpty()) throw new IllegalStateException("Feature removed a pre-existing post-processing update");
            }
            return new Contribution(blocks, Map.copyOf(changed), List.copyOf(removed), entities, blockTicks, fluidTicks, List.copyOf(post));
        }

        /** Metadata only: owner comparisons never clone or scan source terrain a second time. */
        static final class Before {
            private final Map<BlockPos, NbtCompound> blockEntities = new LinkedHashMap<>();
            private final List<NbtCompound> entities;
            private final List<Tick<Block>> blockTicks;
            private final List<Tick<Fluid>> fluidTicks;
            private final short[][] post;

            private Before(ProtoChunk chunk) {
                for (BlockPos pos : chunk.getBlockEntityPositions()) {
                    var nbt = chunk.getPackedBlockEntityNbt(pos);
                    if (nbt == null) throw new IllegalStateException("Source block entity is not serializable at " + pos);
                    blockEntities.put(pos.toImmutable(), nbt.copy());
                }
                entities = chunk.getEntities().stream().map(NbtCompound::copy).toList();
                blockTicks = ticks(chunk, true); fluidTicks = ticks(chunk, false);
                post = new short[chunk.getPostProcessingLists().length][];
                for (int i = 0; i < post.length; i++) {
                    var list = chunk.getPostProcessingLists()[i];
                    if (list != null) post[i] = list.toShortArray();
                }
            }

            static Before capture(ProtoChunk chunk) { return new Before(chunk); }
        }

        @SuppressWarnings("unchecked")
        private static <T> List<Tick<T>> ticks(ProtoChunk chunk, boolean blocks) {
            NbtList nbt = blocks ? (NbtList)chunk.getTickSchedulers().blocks().toNbt(0, block -> Registries.BLOCK.getId(block).toString())
                    : (NbtList)chunk.getTickSchedulers().fluids().toNbt(0, fluid -> Registries.FLUID.getId(fluid).toString());
            List<Tick<T>> result = new ArrayList<>();
            if (blocks) Tick.tick(nbt, id -> Registries.BLOCK.getOrEmpty(new net.minecraft.util.Identifier(id)), chunk.getPos(), t -> result.add((Tick<T>)t));
            else Tick.tick(nbt, id -> Registries.FLUID.getOrEmpty(new net.minecraft.util.Identifier(id)), chunk.getPos(), t -> result.add((Tick<T>)t));
            return List.copyOf(result);
        }

        private static <T> List<T> additions(List<T> before, List<T> after) {
            List<T> remaining = new ArrayList<>(before), added = new ArrayList<>();
            for (T item : after) if (!remaining.remove(item)) added.add(item);
            if (!remaining.isEmpty()) throw new IllegalStateException("Feature removed pre-existing generated state");
            return List.copyOf(added);
        }

        void apply(ServerWorld world, Chunk target) {
            if (!(target instanceof ProtoChunk proto)) throw new IllegalStateException("Feature merge must precede FULL");
            // Only build a rejection set when this contribution carries positional metadata.
            boolean metadata = !removedBlockEntities.isEmpty() || !blockEntities.isEmpty()
                    || !blockTicks.isEmpty() || !fluidTicks.isEmpty() || !post.isEmpty();
            HashSet<BlockPos> rejected = null;
            for (Change change : blocks) {
                if (change.host() != null && !change.host().test(target.getBlockState(change.pos()), null)) {
                    if (metadata) {
                        if (rejected == null) rejected = new HashSet<>();
                        rejected.add(change.pos());
                    }
                    continue;
                }
                BlockState old = target.setBlockState(change.pos(), change.state(), false);
                if (old != null && old.hasBlockEntity() && !change.state().hasBlockEntity()) target.removeBlockEntity(change.pos());
                if (world != null && old != null && old != change.state()) world.onBlockChanged(change.pos(), old, change.state());
            }
            for (BlockPos pos : removedBlockEntities)
                if (rejected == null || !rejected.contains(pos)) target.removeBlockEntity(pos);
            for (var entry : blockEntities.entrySet())
                if (rejected == null || !rejected.contains(entry.getKey())) target.addPendingBlockEntityNbt(entry.getValue().copy());
            for (NbtCompound entity : entities) proto.addEntity(entity.copy());
            long order = 0;
            for (Tick<Block> tick : blockTicks)
                if (rejected == null || !rejected.contains(tick.pos())) target.getBlockTickScheduler().scheduleTick(tick.createOrderedTick(0, order++));
            for (Tick<Fluid> tick : fluidTicks)
                if (rejected == null || !rejected.contains(tick.pos())) target.getFluidTickScheduler().scheduleTick(tick.createOrderedTick(0, order++));
            for (Post value : post) {
                if (rejected != null && rejected.contains(ProtoChunk.joinBlockPos(value.packed(),
                        target.sectionIndexToCoord(value.section()), target.getPos()))) continue;
                Chunk.getList(target.getPostProcessingLists(), value.section()).add(value.packed());
            }
        }
    }

    /** The constructor retains native bounds/seed metadata; every state lookup returns a private deterministic input. */
    private final class IsolatedRegion extends ChunkRegion implements FeatureBiomeView {
        private final int centerX, centerZ;
        private final Map<Long, ProtoChunk> chunks = new HashMap<>();
        private final Map<Long, Chunk> biomeViews = new HashMap<>();
        private final Map<Long, Contribution.Before> before = new HashMap<>();
        private final Map<Long, ProtoChunk> structures = new HashMap<>();
        private final GenerationWrites writes = new GenerationWrites(generator.checkOreHosts());
        private GenerationChunkSnapshot centerSource;
        IsolatedRegion(int x, int z) {
            super(FeatureIsolation.this.world, List.of(FeatureIsolation.this.source.structures(x, z)), ChunkStatus.FEATURES, 1);
            centerX = x; centerZ = z;
        }
        @Override public int getBottomY() { return generator.generationBand().getBottomY(); }
        @Override public int getHeight() { return generator.generationBand().getHeight(); }
        @Override public net.minecraft.world.LocalDifficulty getLocalDifficulty(BlockPos pos) { return GenerationEnvironment.difficulty(getDifficulty()); }
        @Override public float getMoonSize() { return GenerationEnvironment.moonSize(); }
        @Override public net.minecraft.registry.entry.RegistryEntry<net.minecraft.world.biome.Biome> getBiomeForNoiseGen(int x, int y, int z) {
            return FeatureBiomeView.biomeForNoiseGen(this, x, y, z);
        }
        @Override public Chunk featureBiomes(int x, int z) {
            if (!isChunkLoaded(x, z)) throw new IllegalStateException("Feature biome lookup is outside the native region");
            ProtoChunk ready = chunks.get(ChunkPos.toLong(x, z));
            if (ready != null) return ready;
            // ChunkGenerator.method_39787 only enumerates biome palettes. Noise, surfaces and carvers
            // leave these palettes unchanged; actual feature reads still use raw() below.
            return biomeViews.computeIfAbsent(ChunkPos.toLong(x, z), ignored -> {
                var biomes = FeatureIsolation.this.world.getRegistryManager().get(net.minecraft.registry.RegistryKeys.BIOME);
                var view = new ProtoChunk(new ChunkPos(x, z), net.minecraft.world.chunk.UpgradeData.NO_UPGRADE_DATA,
                        generator.generationBand(), biomes, null);
                source.populateBiomes(source.context(), view);
                view.setStatus(ChunkStatus.BIOMES);
                return view; // One owner's short-lived palettes; no mutable chunk enters a stage cache.
            });
        }
        ProtoChunk raw(int x, int z) {
            return chunks.computeIfAbsent(ChunkPos.toLong(x, z), ignored -> {
                GenerationChunkSnapshot snapshot = source.snapshot(x, z);
                if (x == centerX && z == centerZ) centerSource = snapshot;
                ProtoChunk chunk = snapshot.featureView();
                ProtoChunk header = structures.get(ChunkPos.toLong(x, z));
                if (header != null) chunk.setStructureStarts(header.getStructureStarts());
                before.put(ChunkPos.toLong(x, z), Contribution.Before.capture(chunk));
                writes.register(chunk);
                return chunk;
            });
        }
        @Override public boolean isChunkLoaded(int x, int z) { return Math.abs(x - centerX) <= 8 && Math.abs(z - centerZ) <= 8; }

        private GenerationChunkSnapshot unopenedTerrain(int x, int z) {
            if (!stablePopulationBiomes || GenerationContext.current() != source.context() || !isChunkLoaded(x, z))
                return null;
            long key = ChunkPos.toLong(x, z);
            // A recipe can already have changed these blocks or lazily primed a heightmap.
            // In that case the recipe's native read must take precedence over pristine terrain.
            return chunks.containsKey(key) ? null : source.cachedSnapshot(key);
        }

        Integer oreFloorWitness(FeatureContext<OreFeatureConfig> placement, int x, int z) {
            if (!stablePopulationBiomes || GenerationContext.current() != source.context()
                    || placement.getClass() != FeatureContext.class || placement.getGenerator() != generator
                    || placement.getWorld() != this || placement.getConfig().getClass() != OreFeatureConfig.class)
                return null;
            var origin = placement.getOrigin();
            int size = placement.getConfig().size;
            if (!firstOreColumn(origin, size, x, z)) return null;
            int startX = x >> 4, startZ = z >> 4;
            if (chunks.containsKey(ChunkPos.toLong(startX, startZ))) return null;
            int radius = oreRadius(size);
            int maxX = x + 2 * radius, maxZ = z + 2 * radius;
            if (maxX < x || maxZ < z || !isChunkLoaded(startX, startZ) || !isChunkLoaded(maxX >> 4, maxZ >> 4))
                return null;
            int minY = oreMinimum(origin, size);
            return cachedOreFloorWitness(chunks, centerX, centerZ, origin, x, minY, z, maxX, maxZ) ? minY : null;
        }

        @Override public Chunk getChunk(int x, int z) { return getChunk(x, z, ChunkStatus.EMPTY, true); }
        @Override public Chunk getChunk(int x, int z, ChunkStatus minimum, boolean create) {
            if (!isChunkLoaded(x, z)) {
                if (!create) return null;
                throw new IllegalStateException("Configured feature requested outside native 17x17 region: " + x + "," + z);
            }
            long key = ChunkPos.toLong(x, z);
            if (minimum == ChunkStatus.STRUCTURE_STARTS && !chunks.containsKey(key))
                return structures.computeIfAbsent(key, ignored -> source.structures(x, z));
            return raw(x, z);
        }
        @Override public boolean needsBlending(ChunkPos pos, int radius) { return false; }
        // FEATURES precedes lighting. Never let an edited or already-lit live neighbor influence freeze/snow decisions.
        @Override public int getLightLevel(LightType type, BlockPos pos) { return 0; }
        @Override public boolean setBlockState(BlockPos pos, BlockState state, int flags, int depth) {
            if (!isValidForSetBlock(pos)) return false;
            Chunk chunk = getChunk(pos);
            // ProtoChunk can return early for AIR in an empty section. That is still an owner's explicit clear.
            if (pos.getY() >= chunk.getBottomY() && pos.getY() < chunk.getTopY()) {
                var section = chunk.getSectionArray()[(pos.getY() - chunk.getBottomY()) / 16];
                if (section.isEmpty() && state.isOf(net.minecraft.block.Blocks.AIR))
                    GenerationWrites.record(section, pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state);
            }
            BlockState old = chunk.setBlockState(pos, state, false);
            if (state.hasBlockEntity()) {
                NbtCompound nbt = new NbtCompound(); nbt.putInt("x", pos.getX()); nbt.putInt("y", pos.getY()); nbt.putInt("z", pos.getZ()); nbt.putString("id", "DUMMY");
                chunk.addPendingBlockEntityNbt(nbt);
            } else if (old != null && old.hasBlockEntity()) chunk.removeBlockEntity(pos);
            if (state.shouldPostProcess(this, pos)) chunk.markBlockForPostProcessing(pos);
            return true;
        }
    }
}
